package mousemaster.platform.windows;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.PointerByReference;
import mousemaster.MousemasterApplication;
import mousemaster.Rectangle;
import mousemaster.RecognizedText;
import mousemaster.TextBlock;
import mousemaster.platform.DesktopCapture;
import mousemaster.platform.OnnxModel;
import mousemaster.platform.OnnxTextRecognizer;
import mousemaster.platform.TextRecognizer;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Reads text with OnnxTextRecognizer in its library built for x86-64-v3,
 * OnnxTextRecognizerEntryPoints. An executable built for any x86-64 processor reads text there.
 * When the isolate of the library does not start (no x86-64-v3), textRecognizer gives an
 * OnnxTextRecognizer in the process. The library is written again when its file differs: an
 * executable never loads the library of another build.
 */
public class WindowsOnnxTextRecognizer implements TextRecognizer {

    private static final String libraryResourcePath = "onnx-text-recognizer.dll";

    private final OnnxTextRecognizerDll dll;
    private final Pointer isolate;

    public static TextRecognizer textRecognizer() {
        if (!OnnxModel.vectorApiCompiled) {
            Path libraryPath = MousemasterApplication.extractPath(libraryResourcePath);
            try (InputStream stream = MousemasterApplication.resourceStream(libraryResourcePath)) {
                if (!Files.exists(libraryPath) ||
                    !Arrays.equals(Files.readAllBytes(libraryPath), stream.readAllBytes()))
                    MousemasterApplication.extractResource(libraryResourcePath, libraryPath);
            }
            catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            OnnxTextRecognizerDll dll =
                    Native.load(libraryPath.toString(), OnnxTextRecognizerDll.class);
            PointerByReference isolate = new PointerByReference();
            PointerByReference thread = new PointerByReference();
            if (dll.graal_create_isolate(null, isolate, thread) == 0)
                return new WindowsOnnxTextRecognizer(dll, isolate.getValue(), thread.getValue());
        }
        return new OnnxTextRecognizer(MousemasterApplication::resourceStream);
    }

    interface OnnxTextRecognizerDll extends com.sun.jna.Library {

        int graal_create_isolate(Pointer parameters, PointerByReference isolate,
                                 PointerByReference thread);

        int graal_attach_thread(Pointer isolate, PointerByReference thread);

        Pointer create_recognizer(Pointer thread, byte[] resources, int resourcesLength,
                                  int[] resultLength);

        Pointer read_blocks(Pointer thread, byte[] captures, int capturesLength, String language,
                            int[] resultLength);

        void copy_result(Pointer thread, Pointer result, byte[] buffer);

    }

    private WindowsOnnxTextRecognizer(OnnxTextRecognizerDll dll, Pointer isolate,
                                      Pointer thread) {
        this.dll = dll;
        this.isolate = isolate;
        List<byte[]> resources = new ArrayList<>();
        int resourcesLength = 0;
        for (String resourcePath : OnnxTextRecognizer.resourcePaths) {
            try (InputStream stream = MousemasterApplication.resourceStream(resourcePath)) {
                resources.add(stream.readAllBytes());
            }
            catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            resourcesLength += Integer.BYTES + resources.getLast().length;
        }
        ByteBuffer buffer = ByteBuffer.allocate(resourcesLength);
        for (byte[] resource : resources)
            buffer.putInt(resource.length).put(resource);
        int[] resultLength = new int[1];
        copyOutput(thread, dll.create_recognizer(thread, buffer.array(), resourcesLength,
                resultLength), resultLength[0]);
    }

    @Override
    public RecognizedText recognize(List<DesktopCapture> captures, Locale language) {
        int capturesLength = Integer.BYTES;
        for (DesktopCapture capture : captures)
            capturesLength += 7 * Integer.BYTES + capture.scaledRgb().length;
        ByteBuffer buffer = ByteBuffer.allocate(capturesLength).putInt(captures.size());
        for (DesktopCapture capture : captures)
            buffer.putInt(capture.rectangle().x()).putInt(capture.rectangle().y())
                  .putInt(capture.rectangle().width()).putInt(capture.rectangle().height())
                  .putInt(capture.scaledWidth()).putInt(capture.scaledHeight())
                  .putInt(capture.scaledRgb().length).put(capture.scaledRgb());
        PointerByReference thread = new PointerByReference();
        dll.graal_attach_thread(isolate, thread);
        int[] resultLength = new int[1];
        Pointer result = dll.read_blocks(thread.getValue(), buffer.array(), capturesLength,
                language == null ? null : language.toLanguageTag(), resultLength);
        try (DataInputStream input = copyOutput(thread.getValue(), result, resultLength[0])) {
            List<TextBlock> blocks = new ArrayList<>();
            for (int blockCount = input.readInt(); blocks.size() < blockCount; ) {
                List<List<Word>> lines = new ArrayList<>();
                for (int lineCount = input.readInt(); lines.size() < lineCount; ) {
                    List<Word> line = new ArrayList<>();
                    for (int wordCount = input.readInt(); line.size() < wordCount; ) {
                        String text = input.readUTF();
                        Rectangle rectangle = new Rectangle(input.readInt(), input.readInt(),
                                input.readInt(), input.readInt());
                        List<Rectangle> characterRectangles = new ArrayList<>();
                        for (int characterCount = input.readInt();
                             characterRectangles.size() < characterCount; )
                            characterRectangles.add(new Rectangle(input.readInt(),
                                    input.readInt(), input.readInt(), input.readInt()));
                        line.add(new Word(text, rectangle, characterRectangles));
                    }
                    lines.add(line);
                }
                blocks.add(new TextBlock(lines));
            }
            return new RecognizedText(blocks);
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The output of the result of an entry point, or else throws an exception with the stack
     *  trace of the library. */
    private DataInputStream copyOutput(Pointer thread, Pointer result, int resultLength) {
        byte[] bytes = new byte[resultLength];
        dll.copy_result(thread, result, bytes);
        if (bytes[0] == 0)
            throw new IllegalStateException(
                    new String(bytes, 1, resultLength - 1, StandardCharsets.UTF_8));
        return new DataInputStream(new ByteArrayInputStream(bytes, 1, resultLength - 1));
    }

}
