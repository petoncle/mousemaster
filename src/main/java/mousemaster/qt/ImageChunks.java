package mousemaster.qt;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import io.qt.gui.QImage;
import io.qt.gui.QPainter;
import mousemaster.screen.Rectangle;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;

/** An image worked on across cores, in chunks of rows, square chunks or ranges of any of its
 *  units. */
public final class ImageChunks {

    /** Fewer pixels than this per thread cost more to hand over than to process. */
    private static final int CHUNK_PIXELS = 1 << 16;
    /** A line crosses about as many square chunks in any direction. */
    private static final int CHUNK_SIDE = (int) Math.sqrt(CHUNK_PIXELS);
    /** Images of square chunks that no thread paints now. QtJambi serializes creating and disposing
     *  its objects, so the threads reuse them. */
    private static final Deque<QImage> freeChunkImages = new ConcurrentLinkedDeque<>();
    private static final ThreadLocal<QPainter> chunkImagePainter =
            ThreadLocal.withInitial(QPainter::new);

    private static final int pagePixelCount = 4096 / Integer.BYTES;

    private static final int threadCount = Runtime.getRuntime().availableProcessors();

    /** The threads that paint the chunks of rows of new images. Qt keeps the glyphs that each
     *  thread painted, so the limit saves memory. On a PC with 32 threads, 16 were also faster. */
    private static final int rowPaintingThreadCount = Math.min(16, threadCount);

    private static final ExecutorService rowPaintingPool = pool(rowPaintingThreadCount);
    /** The other threads, for work in more chunks, such as a blur. In one pool with all the
     *  threads, each thread would paint rows at some time, and Qt would keep its glyphs. */
    private static final ExecutorService otherThreadsPool =
            pool(Math.max(1, threadCount - rowPaintingThreadCount));

    private ImageChunks() {
    }

    private static ExecutorService pool(int threadCount) {
        return Executors.newFixedThreadPool(threadCount, runnable -> {
            Thread thread = new Thread(runnable, "image-chunks");
            thread.setDaemon(true);
            return thread;
        });
    }

    /** The rows a thread paints of an image: each chunk but the last has this many, an even number
     *  so it starts where a row of the halved image does. */
    static int chunkHeight(int width, int height) {
        int chunkCount =
                Math.max(1, chunkCount((long) width * height, rowPaintingThreadCount));
        int chunkHeight = (height + chunkCount - 1) / chunkCount;
        return chunkHeight + chunkHeight % 2;
    }

    private static int chunkCount(long pixelCount, int maxChunkCount) {
        return (int) Math.min(maxChunkCount, pixelCount / CHUNK_PIXELS);
    }

    public interface Range {
        void run(int from, int to);
    }

    public static void overRange(int count, int pixelsPerUnit, Range range) {
        int chunkCount =
                chunkCount((long) count * pixelsPerUnit, Math.min(count, threadCount));
        if (chunkCount <= 1) {
            range.run(0, count);
            return;
        }
        List<Future<?>> startedChunks = new ArrayList<>(chunkCount);
        for (int chunk = 0; chunk < chunkCount; chunk++) {
            int from = chunk * count / chunkCount, to = (chunk + 1) * count / chunkCount;
            ExecutorService pool =
                    chunk < rowPaintingThreadCount ? rowPaintingPool : otherThreadsPool;
            startedChunks.add(pool.submit(() -> range.run(from, to)));
        }
        try {
            for (Future<?> startedChunk : startedChunks)
                startedChunk.get();
        } catch (Exception e) {
            throw new IllegalStateException("Failed on the image chunk threads", e);
        }
    }

    /** The pixels of an image of 32 bits a pixel. QtJambi gives a read-only buffer. */
    public static IntBuffer pixels(QImage image) {
        ByteBuffer bits = image.bits();
        return Native.getDirectBufferPointer(bits)
                     .getByteBuffer(0, bits.capacity())
                     .order(ByteOrder.nativeOrder())
                     .asIntBuffer();
    }

    /** Makes the system give a new image its memory, which it does at the first write to each
     *  page. */
    static void writePages(QImage image) {
        IntBuffer pixels = pixels(image);
        int width = image.width();
        overRange(image.height(), width, (from, to) -> {
            for (int position = from * width; position < to * width; position += pagePixelCount)
                pixels.put(position, 0);
        });
    }

    static void clear(QImage image) {
        Pointer pixels = Native.getDirectBufferPointer(image.bits());
        long rowByteCount = 4L * image.width();
        overRange(image.height(), image.width(), (from, to) -> pixels.setMemory(
                from * rowByteCount, (to - from) * rowByteCount, (byte) 0));
    }

    /**
     * Paints the area in chunks of rows from the top, one per thread, at devicePixelRatio and
     * dotsPerMeter: paintChunk paints each chunk, given the part of the area it covers.
     */
    public static List<QImage> paintChunks(Rectangle area, double devicePixelRatio,
                                           int dotsPerMeter,
                                           BiConsumer<QPainter, Rectangle> paintChunk) {
        int width = (int) Math.round(area.width() * devicePixelRatio);
        int height = (int) Math.round(area.height() * devicePixelRatio);
        int chunkHeight = chunkHeight(width, height);
        QImage[] images = new QImage[(height + chunkHeight - 1) / chunkHeight];
        overRange(images.length, width * chunkHeight, (from, to) -> {
            for (int chunk = from; chunk < to; chunk++) {
                QImage image = new QImage(width,
                        Math.min(chunkHeight, height - chunk * chunkHeight),
                        QImage.Format.Format_ARGB32_Premultiplied);
                image.setDevicePixelRatio(devicePixelRatio);
                image.setDotsPerMeterX(dotsPerMeter);
                image.setDotsPerMeterY(dotsPerMeter);
                image.fill(0);
                Rectangle chunkArea = new Rectangle(area.x(),
                        area.y() + (int) Math.round(chunk * chunkHeight / devicePixelRatio),
                        area.width(), (int) Math.round(image.height() / devicePixelRatio));
                QPainter painter = new QPainter(image);
                painter.translate(-chunkArea.x(), -chunkArea.y());
                paintChunk.accept(painter, chunkArea);
                painter.end();
                painter.dispose();
                images[chunk] = image;
            }
        });
        return List.of(images);
    }

    /**
     * Paints the area of pixels, the premultiplied ARGB of an image width pixels wide, in square
     * chunks that each thread takes one after the other until none is left, so that a thread
     * with little to paint takes more: paintChunk paints each chunk, given the part of the area
     * it covers.
     */
    public static void paintChunks(ByteBuffer pixels, int width, Rectangle area,
                                   BiConsumer<QPainter, Rectangle> paintChunk) {
        List<Rectangle> chunkAreas = new ArrayList<>();
        for (int y = area.y(); y < area.y() + area.height(); y += CHUNK_SIDE)
            for (int x = area.x(); x < area.x() + area.width(); x += CHUNK_SIDE)
                chunkAreas.add(new Rectangle(x, y,
                        Math.min(CHUNK_SIDE, area.x() + area.width() - x),
                        Math.min(CHUNK_SIDE, area.y() + area.height() - y)));
        AtomicInteger nextChunk = new AtomicInteger();
        overRange(chunkAreas.size(), CHUNK_PIXELS, (from, to) -> {
            QImage freeImage = freeChunkImages.pollFirst();
            QImage image = freeImage != null ? freeImage : new QImage(CHUNK_SIDE, CHUNK_SIDE,
                    QImage.Format.Format_ARGB32_Premultiplied);
            QPainter painter = chunkImagePainter.get();
            for (int chunk; (chunk = nextChunk.getAndIncrement()) < chunkAreas.size(); ) {
                Rectangle chunkArea = chunkAreas.get(chunk);
                image.fill(0);
                painter.begin(image);
                painter.translate(-chunkArea.x(), -chunkArea.y());
                paintChunk.accept(painter, chunkArea);
                painter.end();
                ByteBuffer bits = image.bits();
                for (int row = 0; row < chunkArea.height(); row++)
                    pixels.put(4 * ((chunkArea.y() + row) * width + chunkArea.x()), bits,
                            4 * row * CHUNK_SIDE, 4 * chunkArea.width());
            }
            freeChunkImages.addFirst(image);
        });
    }

    public static void disposeFreeChunkImages() {
        for (QImage image; (image = freeChunkImages.pollFirst()) != null; )
            image.dispose();
    }

}
