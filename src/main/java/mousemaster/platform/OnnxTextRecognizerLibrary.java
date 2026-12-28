package mousemaster.platform;

import com.sun.jna.Callback;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.PointerByReference;
import mousemaster.HintMeshType.OcrEngine;
import mousemaster.MousemasterApplication;
import mousemaster.Os;
import mousemaster.Rectangle;
import mousemaster.RecognizedText;
import mousemaster.TextBlock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Reads text with OnnxTextRecognizer in its library built for x86-64-v3,
 * OnnxTextRecognizerEntryPoints. An executable built for any x86-64 processor reads text there.
 * On a processor without x86-64-v3, the isolate of the library does not start, or Linux does not
 * load the library. textRecognizer then gives an OnnxTextRecognizer in the process.
 */
public class OnnxTextRecognizerLibrary implements TextRecognizer {

    private static final Logger logger =
            LoggerFactory.getLogger(OnnxTextRecognizerLibrary.class);

    private final EntryPoints entryPoints;
    private final Pointer isolate;
    /** A field: JNA frees the native function of a collected callback. */
    private final ResourceRequest resourceRequest = this::addResource;

    public static TextRecognizer textRecognizer(Path libraryPath) {
        if (!OnnxModel.vectorApiCompiled) {
            try {
                EntryPoints entryPoints =
                        Native.load(libraryPath.toString(), EntryPoints.class);
                PointerByReference isolate = new PointerByReference();
                PointerByReference thread = new PointerByReference();
                if (entryPoints.graal_create_isolate(null, isolate, thread) == 0)
                    return new OnnxTextRecognizerLibrary(entryPoints, isolate.getValue(),
                            thread.getValue());
            }
            catch (UnsatisfiedLinkError e) {
                if (Os.windows)
                    throw e;
                // Linux does not load a library built for a newer processor.
                logger.info("Reading text without " + libraryPath + ": " + e.getMessage());
            }
        }
        return new OnnxTextRecognizer(MousemasterApplication::resourceStream);
    }

    interface EntryPoints extends com.sun.jna.Library {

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

    private OnnxTextRecognizerLibrary(EntryPoints entryPoints, Pointer isolate,
                                      Pointer thread) {
        this.entryPoints = entryPoints;
        this.isolate = isolate;
        entryPoints.set_resource_request(thread, resourceRequest);
    }

    private void addResource(Pointer thread, String resourcePath) {
        try (InputStream stream = MousemasterApplication.resourceStream(resourcePath)) {
            byte[] resource = stream.readAllBytes();
            entryPoints.add_resource(thread, resourcePath, resource, resource.length);
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public RecognizedText recognize(List<DesktopCapture> captures, Locale language,
                                    OcrEngine engine) {
        PointerByReference thread = new PointerByReference();
        entryPoints.graal_attach_thread(isolate, thread);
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
        Pointer result = entryPoints.read_blocks(thread.getValue(), buffer.array(),
                capturesLength, language == null ? null : language.toLanguageTag(),
                engine.ordinal(), resultLength);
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
        entryPoints.copy_result(thread, result, bytes);
        if (bytes[0] == 0)
            throw new IllegalStateException(
                    new String(bytes, 1, resultLength - 1, StandardCharsets.UTF_8));
        return new DataInputStream(new ByteArrayInputStream(bytes, 1, resultLength - 1));
    }

}
