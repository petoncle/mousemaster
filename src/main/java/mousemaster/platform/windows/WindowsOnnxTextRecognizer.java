package mousemaster.platform.windows;

import com.sun.jna.Callback;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.PointerByReference;
import mousemaster.HintMeshType.OcrEngine;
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
import java.io.FileInputStream;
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
    /** A field: JNA frees the native function of a collected callback. */
    private final ResourceRequest resourceRequest = this::addResource;

    public static TextRecognizer textRecognizer() {
        if (!OnnxModel.vectorApiCompiled) {
            Path libraryPath = MousemasterApplication.extractPath(libraryResourcePath);
            try {
                if (!Files.exists(libraryPath) || !isLibrary(libraryPath))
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

    /** Files.readAllBytes would keep a native buffer of the size of the file for this thread. */
    private static boolean isLibrary(Path path) throws IOException {
        try (InputStream file = new FileInputStream(path.toFile());
             InputStream library = MousemasterApplication.resourceStream(libraryResourcePath)) {
            return Arrays.equals(file.readAllBytes(), library.readAllBytes());
        }
    }

    interface OnnxTextRecognizerDll extends com.sun.jna.Library {

        int graal_create_isolate(Pointer parameters, PointerByReference isolate,
                                 PointerByReference thread);

        int graal_attach_thread(Pointer isolate, PointerByReference thread);

        void set_resource_request(Pointer thread, ResourceRequest request);

        void add_resource(Pointer thread, String resourcePath, byte[] resource,
                          int resourceLength);

        Pointer read_blocks(Pointer thread, byte[] captures, int capturesLength, String language,
                            int engineOrdinal, int[] resultLength);

        void copy_result(Pointer thread, Pointer result, byte[] buffer);

    }

    interface ResourceRequest extends Callback {
        void callback(Pointer thread, String resourcePath);
    }

    private WindowsOnnxTextRecognizer(OnnxTextRecognizerDll dll, Pointer isolate,
                                      Pointer thread) {
        this.dll = dll;
        this.isolate = isolate;
        dll.set_resource_request(thread, resourceRequest);
    }

    private void addResource(Pointer thread, String resourcePath) {
        try (InputStream stream = MousemasterApplication.resourceStream(resourcePath)) {
            byte[] resource = stream.readAllBytes();
            dll.add_resource(thread, resourcePath, resource, resource.length);
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public RecognizedText recognize(List<DesktopCapture> captures, Locale language,
                                    OcrEngine engine) {
        PointerByReference thread = new PointerByReference();
        dll.graal_attach_thread(isolate, thread);
        int capturesLength = Integer.BYTES;
        for (DesktopCapture capture : captures)
            capturesLength += 7 * Integer.BYTES + capture.scaledRgb().length;
        ByteBuffer buffer = ByteBuffer.allocate(capturesLength).putInt(captures.size());
        for (DesktopCapture capture : captures)
            buffer.putInt(capture.rectangle().x()).putInt(capture.rectangle().y())
                  .putInt(capture.rectangle().width()).putInt(capture.rectangle().height())
                  .putInt(capture.scaledWidth()).putInt(capture.scaledHeight())
                  .putInt(capture.scaledRgb().length).put(capture.scaledRgb());
        int[] resultLength = new int[1];
        Pointer result = dll.read_blocks(thread.getValue(), buffer.array(), capturesLength,
                language == null ? null : language.toLanguageTag(), engine.ordinal(),
                resultLength);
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
