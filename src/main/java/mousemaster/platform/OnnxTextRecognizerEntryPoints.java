package mousemaster.platform;

import mousemaster.Rectangle;
import mousemaster.TextBlock;
import mousemaster.platform.TextRecognizer.Word;
import org.graalvm.nativeimage.ImageInfo;
import org.graalvm.nativeimage.IsolateThread;
import org.graalvm.nativeimage.ObjectHandle;
import org.graalvm.nativeimage.ObjectHandles;
import org.graalvm.nativeimage.c.function.CEntryPoint;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * The entry points of OnnxTextRecognizer in a shared library built for x86-64-v3, for
 * WindowsOnnxTextRecognizer. create_recognizer and read_blocks give a result, which
 * copy_result copies: 1 then their output, or 0 then the stack trace of their exception. The
 * result holds the stack trace because an exception cannot leave the library. copy_result then
 * starts a full collection on another thread: the caller does not wait for it.
 */
public class OnnxTextRecognizerEntryPoints {

    private static OnnxTextRecognizer recognizer;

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

    @CEntryPoint(name = "create_recognizer", include = InSharedLibrary.class)
    static ObjectHandle createRecognizer(IsolateThread thread, CCharPointer resources,
                                         int resourcesLength, CIntPointer resultLength) {
        ByteBuffer buffer = CTypeConversion.asByteBuffer(resources, resourcesLength)
                                           .order(ByteOrder.BIG_ENDIAN);
        return result(outputStream -> {
            Map<String, byte[]> bytesByResourcePath = new HashMap<>();
            for (String resourcePath : OnnxTextRecognizer.resourcePaths) {
                byte[] bytes = new byte[buffer.getInt()];
                buffer.get(bytes);
                bytesByResourcePath.put(resourcePath, bytes);
            }
            recognizer = new OnnxTextRecognizer(resourcePath ->
                    new ByteArrayInputStream(bytesByResourcePath.get(resourcePath)));
        }, resultLength);
    }

    @CEntryPoint(name = "read_blocks", include = InSharedLibrary.class)
    static ObjectHandle readBlocks(IsolateThread thread, CCharPointer captures,
                                   int capturesLength, CCharPointer language,
                                   CIntPointer resultLength) {
        ByteBuffer buffer = CTypeConversion.asByteBuffer(captures, capturesLength)
                                           .order(ByteOrder.BIG_ENDIAN);
        String languageTag = CTypeConversion.toJavaString(language);
        return result(outputStream -> {
            List<DesktopCapture> desktopCaptures = new ArrayList<>();
            for (int captureCount = buffer.getInt(); desktopCaptures.size() < captureCount; ) {
                Rectangle bounds = new Rectangle(buffer.getInt(), buffer.getInt(),
                        buffer.getInt(), buffer.getInt());
                int scaledWidth = buffer.getInt(), scaledHeight = buffer.getInt();
                byte[] scaledRgb = new byte[buffer.getInt()];
                buffer.get(scaledRgb);
                desktopCaptures.add(
                        new DesktopCapture(bounds, scaledRgb, scaledWidth, scaledHeight));
            }
            List<TextBlock> blocks = recognizer.blocks(desktopCaptures,
                    languageTag == null ? null : Locale.forLanguageTag(languageTag));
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
        Thread.ofPlatform().start(System::gc);
    }

}
