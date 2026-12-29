package mousemaster.ocr;

import mousemaster.NativeImageHeap;
import mousemaster.ocr.TextRecognizer.Word;
import mousemaster.platform.DesktopCapture;
import mousemaster.screen.Rectangle;
import org.graalvm.nativeimage.CurrentIsolate;
import org.graalvm.nativeimage.ImageInfo;
import org.graalvm.nativeimage.IsolateThread;
import org.graalvm.nativeimage.ObjectHandle;
import org.graalvm.nativeimage.ObjectHandles;
import org.graalvm.nativeimage.c.function.CEntryPoint;
import org.graalvm.nativeimage.c.function.CFunctionPointer;
import org.graalvm.nativeimage.c.function.InvokeCFunctionPointer;
import org.graalvm.nativeimage.c.type.CCharPointer;
import org.graalvm.nativeimage.c.type.CIntPointer;
import org.graalvm.nativeimage.c.type.CTypeConversion;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/**
 * The entry points of OnnxTextRecognizer in a shared library built for x86-64-v3, for
 * OnnxTextRecognizerLibrary. A model loads from a resource at its first use. The library then calls
 * the function of set_resource_request with the path of the resource. That function gives the bytes
 * with add_resource, on the same thread. read_blocks gives a result, which copy_result copies: 1
 * then its output, or 0 then the stack trace of its exception. The result holds the stack trace
 * because an exception cannot leave the library. A full collection runs on another thread after
 * each result. The caller does not wait for it.
 */
public class OnnxTextRecognizerEntryPoints {

    private static final Map<String, byte[]> resourceByPath = new ConcurrentHashMap<>();
    private static ResourceRequest resourceRequest;
    private static final Duration heapShrinkDelay = Duration.ofSeconds(30);
    private static final Semaphore copiedResults = new Semaphore(0);
    private static Thread collectionThread;
    private static final OnnxTextRecognizer recognizer = new OnnxTextRecognizer(resourcePath -> {
        try (CTypeConversion.CCharPointerHolder path = CTypeConversion.toCString(resourcePath)) {
            resourceRequest.invoke(CurrentIsolate.getCurrentThread(), path.get());
        }
        return new ByteArrayInputStream(resourceByPath.remove(resourcePath));
    });

    interface ResourceRequest extends CFunctionPointer {
        @InvokeCFunctionPointer
        void invoke(IsolateThread thread, CCharPointer resourcePath);
    }

    private interface Output {
        void write(DataOutputStream outputStream) throws IOException;
    }

    /** Leaves the entry points out of the executables. */
    private static class InSharedLibrary implements BooleanSupplier {
        @Override
        public boolean getAsBoolean() {
            return ImageInfo.isSharedLibrary();
        }
    }

    @CEntryPoint(name = "set_resource_request", include = InSharedLibrary.class)
    static void setResourceRequest(IsolateThread thread, ResourceRequest request) {
        resourceRequest = request;
    }

    @CEntryPoint(name = "add_resource", include = InSharedLibrary.class)
    static void addResource(IsolateThread thread, CCharPointer resourcePath,
                            CCharPointer resource, int resourceLength) {
        byte[] bytes = new byte[resourceLength];
        CTypeConversion.asByteBuffer(resource, resourceLength).get(bytes);
        resourceByPath.put(CTypeConversion.toJavaString(resourcePath), bytes);
    }

    @CEntryPoint(name = "read_blocks", include = InSharedLibrary.class)
    static ObjectHandle readBlocks(IsolateThread thread, CCharPointer captures,
                                   int capturesLength, CCharPointer language, int engineOrdinal,
                                   CIntPointer resultLength) {
        ByteBuffer buffer = CTypeConversion.asByteBuffer(captures, capturesLength)
                                           .order(ByteOrder.BIG_ENDIAN);
        String languageTag = CTypeConversion.toJavaString(language);
        return result(outputStream -> {
            List<DesktopCapture> desktopCaptures = new ArrayList<>();
            for (int captureCount = buffer.getInt(); desktopCaptures.size() < captureCount; ) {
                Rectangle captureRectangle = new Rectangle(buffer.getInt(), buffer.getInt(),
                        buffer.getInt(), buffer.getInt());
                int scaledWidth = buffer.getInt(), scaledHeight = buffer.getInt();
                byte[] scaledRgb = new byte[buffer.getInt()];
                buffer.get(scaledRgb);
                desktopCaptures.add(
                        new DesktopCapture(captureRectangle, scaledRgb, scaledWidth, scaledHeight));
            }
            List<TextBlock> blocks = recognizer.blocks(desktopCaptures,
                    languageTag == null ? null : Locale.forLanguageTag(languageTag),
                    OcrEngine.values()[engineOrdinal]);
            outputStream.writeInt(blocks.size());
            for (TextBlock block : blocks) {
                outputStream.writeInt(block.lines().size());
                for (List<Word> line : block.lines()) {
                    outputStream.writeInt(line.size());
                    for (Word word : line) {
                        outputStream.writeUTF(word.text());
                        writeRectangle(outputStream, word.rectangle());
                        outputStream.writeInt(word.characterRectangles().size());
                        for (Rectangle characterRectangle : word.characterRectangles())
                            writeRectangle(outputStream, characterRectangle);
                    }
                }
            }
        }, resultLength);
    }

    private static ObjectHandle result(Output writeOutput, CIntPointer resultLength) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try {
            bytes.write(1);
            writeOutput.write(new DataOutputStream(bytes));
        }
        catch (Throwable e) {
            bytes.reset();
            bytes.write(0);
            e.printStackTrace(new PrintStream(bytes, true, StandardCharsets.UTF_8));
        }
        resultLength.write(bytes.size());
        return ObjectHandles.getGlobal().create(bytes.toByteArray());
    }

    private static void writeRectangle(DataOutputStream outputStream, Rectangle rectangle)
            throws IOException {
        outputStream.writeInt(rectangle.x());
        outputStream.writeInt(rectangle.y());
        outputStream.writeInt(rectangle.width());
        outputStream.writeInt(rectangle.height());
    }

    @CEntryPoint(name = "copy_result", include = InSharedLibrary.class)
    static void copyResult(IsolateThread thread, ObjectHandle result, CCharPointer buffer) {
        byte[] bytes = ObjectHandles.getGlobal().get(result);
        ObjectHandles.getGlobal().destroy(result);
        CTypeConversion.asByteBuffer(buffer, bytes.length).put(bytes);
        if (collectionThread == null)
            collectionThread = Thread.ofPlatform().daemon().start(
                    OnnxTextRecognizerEntryPoints::collectAfterResults);
        copiedResults.release();
    }

    /** Shrinks the heap when no result follows for a while. */
    private static void collectAfterResults() {
        try {
            while (true) {
                copiedResults.acquire();
                do {
                    copiedResults.drainPermits();
                    System.gc();
                } while (copiedResults.tryAcquire(heapShrinkDelay.toMillis(),
                        TimeUnit.MILLISECONDS));
                NativeImageHeap.shrink();
            }
        }
        catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

}
