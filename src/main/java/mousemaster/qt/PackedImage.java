package mousemaster.qt;

import io.qt.core.QRect;
import io.qt.gui.QImage;
import io.qt.gui.QPainter;
import io.qt.gui.QRegion;
import io.qt.gui.QTransform;
import mousemaster.Rectangle;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;

/**
 * An image compressed with LZ4. It is split into bands of rows, which threads unpack in
 * parallel: that takes less time than Qt takes to draw the image.
 */
public final class PackedImage {

    private static final int maxBandByteCount = 256 * 1024;

    private final int width;
    private final int height;
    private final double devicePixelRatio;
    private final List<Band> bands;

    private record Band(int top, int height, byte[] compressedPixels) {
    }

    private PackedImage(int width, int height, double devicePixelRatio, List<Band> bands) {
        this.width = width;
        this.height = height;
        this.devicePixelRatio = devicePixelRatio;
        this.bands = bands;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public double devicePixelRatio() {
        return devicePixelRatio;
    }

    /** The images are rows down from the top, in premultiplied ARGB. */
    public static PackedImage pack(List<QImage> rowChunks) {
        int width = rowChunks.getFirst().width();
        int rowByteCount = width * Integer.BYTES;
        int maxBandHeight = Math.max(1, maxBandByteCount / rowByteCount);
        Lz4.Compressor compressor = new Lz4.Compressor(maxBandHeight * rowByteCount);
        List<Band> bands = new ArrayList<>();
        int height = 0;
        for (QImage rowChunk : rowChunks) {
            long address = address(rowChunk);
            for (int row = 0; row < rowChunk.height(); row += maxBandHeight) {
                int bandHeight = Math.min(maxBandHeight, rowChunk.height() - row);
                bands.add(new Band(height + row, bandHeight,
                        compressor.compress(address + (long) row * rowByteCount,
                                bandHeight * rowByteCount)));
            }
            height += rowChunk.height();
        }
        return new PackedImage(width, height, rowChunks.getFirst().devicePixelRatio(), bands);
    }

    /** Whether {@link #paint} replaces the pixels that the painter draws on, instead of drawing
     *  over them. */
    public boolean replacesPixels(QPainter painter) {
        return painter.paintEngine().paintDevice() instanceof QImage image &&
               image.format() == QImage.Format.Format_ARGB32_Premultiplied &&
               painter.deviceTransform().m11() == devicePixelRatio;
    }

    /** Paints the image at (0, 0), in the part of the region that is in the rectangle. */
    public void paint(QPainter painter, QRegion region, QRect rect) {
        Rectangle rectangle = pixelRectangle(rect);
        if (!replacesPixels(painter)) {
            QImage image = new QImage(rectangle.width(), rectangle.height(),
                    QImage.Format.Format_ARGB32_Premultiplied);
            image.fill(0);
            unpack(image, -rectangle.x(), -rectangle.y(),
                    new Rectangle(0, 0, rectangle.width(), rectangle.height()));
            image.setDevicePixelRatio(devicePixelRatio);
            painter.drawImage(rect.x(), rect.y(), image);
            image.dispose();
            return;
        }
        QImage target = (QImage) painter.paintEngine().paintDevice();
        QTransform transform = painter.deviceTransform();
        int x = (int) transform.dx(), y = (int) transform.dy();
        for (QRect regionRect : region) {
            Rectangle area = pixelRectangle(regionRect).intersection(rectangle);
            unpack(target, x, y, new Rectangle(x + area.x(), y + area.y(), area.width(),
                    area.height()));
        }
    }

    private Rectangle pixelRectangle(QRect rect) {
        return new Rectangle(pixelCount(rect.x()), pixelCount(rect.y()), pixelCount(rect.width()),
                pixelCount(rect.height()));
    }

    private int pixelCount(int length) {
        return (int) Math.round(length * devicePixelRatio);
    }

    /** Replaces the pixels of an area of the target, a premultiplied ARGB image, with those of
     *  this image at (x, y). */
    void unpack(QImage target, int x, int y, Rectangle area) {
        Rectangle unpackedArea = area.intersection(new Rectangle(x, y, width, height))
                                     .intersection(new Rectangle(0, 0, target.width(),
                                             target.height()));
        if (unpackedArea.isEmpty())
            return;
        long targetRowByteCount = target.bytesPerLine();
        long areaAddress = address(target) + unpackedArea.y() * targetRowByteCount +
                           (long) unpackedArea.x() * Integer.BYTES;
        int top = unpackedArea.y() - y, bottom = top + unpackedArea.height();
        boolean sameRows = unpackedArea.width() == width &&
                           targetRowByteCount == (long) width * Integer.BYTES;
        List<Band> bandsInArea =
                bands.stream()
                     .filter(band -> band.top < bottom && band.top + band.height > top)
                     .toList();
        ImageChunks.overRange(bandsInArea.size(), maxBandByteCount / Integer.BYTES, (from, to) -> {
            for (Band band : bandsInArea.subList(from, to)) {
                int bandBottom = band.top + band.height;
                if (sameRows && band.top >= top && bandBottom <= bottom)
                    unpack(band, areaAddress + (band.top - top) * targetRowByteCount);
                else
                    unpackRows(band, Math.max(top, band.top), Math.min(bottom, bandBottom),
                            unpackedArea.x() - x, unpackedArea.width(),
                            areaAddress + (Math.max(top, band.top) - top) * targetRowByteCount,
                            targetRowByteCount);
            }
        });
    }

    private void unpack(Band band, long address) {
        Lz4.decompress(band.compressedPixels, address, band.height * width * Integer.BYTES);
    }

    /** Unpacks the pixels from left on, in rows of this image. */
    private void unpackRows(Band band, int top, int bottom, int left, int pixelCount,
                            long address, long targetRowByteCount) {
        try (Arena arena = Arena.ofConfined()) {
            long rowByteCount = (long) width * Integer.BYTES;
            MemorySegment pixels = arena.allocate(band.height * rowByteCount);
            unpack(band, pixels.address());
            long byteCount = (long) pixelCount * Integer.BYTES;
            for (int row = top; row < bottom; row++)
                MemorySegment.copy(pixels,
                        (row - band.top) * rowByteCount + (long) left * Integer.BYTES,
                        MemorySegment.ofAddress(address + (row - top) * targetRowByteCount)
                                     .reinterpret(byteCount), 0, byteCount);
        }
    }

    private static long address(QImage image) {
        return MemorySegment.ofBuffer(ImageChunks.pixels(image)).address();
    }

}
