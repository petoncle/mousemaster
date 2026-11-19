package mousemaster.platform.windows;

import com.sun.jna.Memory;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.Guid;
import com.sun.jna.ptr.IntByReference;
import mousemaster.Rectangle;
import mousemaster.RecognizedText;
import mousemaster.TextContainer;
import mousemaster.platform.DesktopCapture;
import mousemaster.platform.TextRecognizer;
import mousemaster.platform.windows.WindowsGraphicsCapture.Combase;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.locks.LockSupport;

import static mousemaster.platform.windows.WindowsDesktopDuplication.call;
import static mousemaster.platform.windows.WindowsDesktopDuplication.check;
import static mousemaster.platform.windows.WindowsDesktopDuplication.out;
import static mousemaster.platform.windows.WindowsDesktopDuplication.queryInterface;
import static mousemaster.platform.windows.WindowsDesktopDuplication.release;
import static mousemaster.platform.windows.WindowsDesktopFrameCapture.onCaptureThread;
import static mousemaster.platform.windows.WindowsGraphicsCapture.factory;
import static mousemaster.platform.windows.WindowsGraphicsCapture.string;

public class WindowsTextRecognizer implements TextRecognizer {

    private static final Logger logger = LoggerFactory.getLogger(WindowsTextRecognizer.class);

    private static final String OCR_ENGINE = "Windows.Media.Ocr.OcrEngine";
    private static final String SOFTWARE_BITMAP = "Windows.Graphics.Imaging.SoftwareBitmap";
    private static final String BUFFER = "Windows.Storage.Streams.Buffer";
    private static final String LANGUAGE = "Windows.Globalization.Language";

    private static final Guid.IID IID_IOcrEngineStatics =
            new Guid.IID("5bffa85a-3384-3540-9940-699120d428a8");
    private static final Guid.IID IID_ISoftwareBitmapFactory =
            new Guid.IID("c99feb69-2d62-4d47-a6b3-4fdb6a07fdf8");
    private static final Guid.IID IID_IBufferFactory =
            new Guid.IID("71af914d-c10f-484b-bc50-14bc623b3a27");
    private static final Guid.IID IID_IBufferByteAccess =
            new Guid.IID("905a0fef-bc53-11df-8c49-001e4fc686da");
    private static final Guid.IID IID_ILanguageFactory =
            new Guid.IID("9b0252ac-0c27-44f8-b792-9793fb66c63e");
    private static final Guid.IID IID_IAsyncInfo =
            new Guid.IID("00000036-0000-0000-c000-000000000046");

    // Vtable indices. IInspectable: 3 GetIids, 4 GetRuntimeClassName, 5 GetTrustLevel.
    private static final int IOCRENGINESTATICS_GET_MAXIMAGEDIMENSION = 6;
    private static final int IOCRENGINESTATICS_TRYCREATEFROMLANGUAGE = 9;
    private static final int IOCRENGINESTATICS_TRYCREATEFROMUSERPROFILELANGUAGES = 10;
    private static final int ILANGUAGEFACTORY_CREATELANGUAGE = 6;
    private static final int IOCRENGINE_RECOGNIZEASYNC = 6;
    private static final int IOCRRESULT_GET_LINES = 6;
    private static final int IOCRLINE_GET_WORDS = 6;
    private static final int IOCRWORD_GET_BOUNDINGRECT = 6;
    private static final int IOCRWORD_GET_TEXT = 7;
    private static final int IVECTORVIEW_GETAT = 6;
    private static final int IVECTORVIEW_GET_SIZE = 7;
    private static final int ISOFTWAREBITMAPFACTORY_CREATE = 6;
    private static final int ISOFTWAREBITMAP_COPYFROMBUFFER = 17;
    private static final int IBUFFERFACTORY_CREATE = 6;
    private static final int IBUFFER_PUT_LENGTH = 8;
    private static final int IBUFFERBYTEACCESS_BUFFER = 3;
    private static final int IASYNCINFO_GET_STATUS = 7;
    private static final int IASYNCINFO_GET_ERRORCODE = 8;
    private static final int IASYNCINFO_CLOSE = 10;
    private static final int IASYNCOPERATION_GETRESULTS = 8;

    private static final int BITMAPPIXELFORMAT_BGRA8 = 87;
    private static final int ASYNCSTATUS_STARTED = 0;
    private static final int ASYNCSTATUS_COMPLETED = 1;

    private Pointer engineStatics;
    private Pointer languageFactory;
    private Pointer bufferFactory;
    private Pointer bitmapFactory;
    private int allowedCaptureWidthAndHeight;
    private final Map<Locale, Pointer> engineByLanguage = new HashMap<>();

    @Override
    public RecognizedText recognize(List<DesktopCapture> captures, Locale language) {
        return onCaptureThread(() -> {
            if (bitmapFactory == null)
                initialize();
            if (!engineByLanguage.containsKey(language))
                engineByLanguage.put(language, engine(language));
            Pointer engine = engineByLanguage.get(language);
            List<TextContainer> containers = new ArrayList<>();
            if (engine == null)
                return new RecognizedText(containers);
            for (DesktopCapture capture : captures) {
                Pointer bitmap = bitmap(capture);
                Pointer result;
                try {
                    result = ocrResult(engine, bitmap);
                }
                finally {
                    release(bitmap);
                }
                try {
                    containers.addAll(TextContainer.containers(ocrLines(result, capture), capture));
                }
                finally {
                    release(result);
                }
            }
            return new RecognizedText(containers);
        });
    }

    @Override
    public int allowedCaptureWidthAndHeight() {
        return onCaptureThread(() -> {
            if (bitmapFactory == null)
                initialize();
            return allowedCaptureWidthAndHeight;
        });
    }

    private void initialize() {
        engineStatics = factory(OCR_ENGINE, IID_IOcrEngineStatics);
        IntByReference widthAndHeight = new IntByReference();
        check(call(engineStatics, IOCRENGINESTATICS_GET_MAXIMAGEDIMENSION, widthAndHeight),
                "get_MaxImageDimension");
        allowedCaptureWidthAndHeight = widthAndHeight.getValue();
        languageFactory = factory(LANGUAGE, IID_ILanguageFactory);
        bufferFactory = factory(BUFFER, IID_IBufferFactory);
        bitmapFactory = factory(SOFTWARE_BITMAP, IID_ISoftwareBitmapFactory);
    }

    private Pointer engine(Locale language) {
        if (language == null) {
            Pointer engine = out(engineStatics,
                    IOCRENGINESTATICS_TRYCREATEFROMUSERPROFILELANGUAGES,
                    "TryCreateFromUserProfileLanguages");
            if (engine == null)
                logger.warn("No language of the user profile has its optical character " +
                            "recognition installed");
            return engine;
        }
        Pointer tag = string(language.toLanguageTag());
        Pointer languageObject;
        try {
            languageObject = out(languageFactory, ILANGUAGEFACTORY_CREATELANGUAGE,
                    "CreateLanguage", tag);
        }
        finally {
            Combase.INSTANCE.WindowsDeleteString(tag);
        }
        try {
            Pointer engine = out(engineStatics, IOCRENGINESTATICS_TRYCREATEFROMLANGUAGE,
                    "TryCreateFromLanguage", languageObject);
            if (engine == null)
                logger.warn("The optical character recognition of " + language +
                            " is not installed");
            return engine;
        }
        finally {
            release(languageObject);
        }
    }

    private Pointer bitmap(DesktopCapture capture) {
        int rowByteCount = capture.scaledWidth() * 4;
        Pointer buffer = out(bufferFactory, IBUFFERFACTORY_CREATE, "Buffer.Create",
                rowByteCount * capture.scaledHeight());
        try {
            Pointer byteAccess = queryInterface(buffer, IID_IBufferByteAccess);
            Pointer bytes;
            try {
                bytes = out(byteAccess, IBUFFERBYTEACCESS_BUFFER, "Buffer");
            }
            finally {
                release(byteAccess);
            }
            byte[] rgb = capture.scaledRgb();
            byte[] bgraRow = new byte[rowByteCount];
            int rgbIndex = 0;
            for (int row = 0; row < capture.scaledHeight(); row++) {
                for (int bgraIndex = 0; bgraIndex < rowByteCount; bgraIndex += 4) {
                    bgraRow[bgraIndex] = rgb[rgbIndex + 2];
                    bgraRow[bgraIndex + 1] = rgb[rgbIndex + 1];
                    bgraRow[bgraIndex + 2] = rgb[rgbIndex];
                    bgraRow[bgraIndex + 3] = (byte) 0xFF;
                    rgbIndex += 3;
                }
                bytes.write((long) row * rowByteCount, bgraRow, 0, rowByteCount);
            }
            check(call(buffer, IBUFFER_PUT_LENGTH, rowByteCount * capture.scaledHeight()),
                    "put_Length");
            Pointer bitmap = out(bitmapFactory, ISOFTWAREBITMAPFACTORY_CREATE,
                    "SoftwareBitmap.Create", BITMAPPIXELFORMAT_BGRA8, capture.scaledWidth(),
                    capture.scaledHeight());
            check(call(bitmap, ISOFTWAREBITMAP_COPYFROMBUFFER, buffer), "CopyFromBuffer");
            return bitmap;
        }
        finally {
            release(buffer);
        }
    }

    private static Pointer ocrResult(Pointer engine, Pointer bitmap) {
        Pointer operation = out(engine, IOCRENGINE_RECOGNIZEASYNC, "RecognizeAsync", bitmap);
        try {
            Pointer info = queryInterface(operation, IID_IAsyncInfo);
            try {
                IntByReference status = new IntByReference();
                do {
                    LockSupport.parkNanos(1_000_000);
                    check(call(info, IASYNCINFO_GET_STATUS, status), "get_Status");
                } while (status.getValue() == ASYNCSTATUS_STARTED);
                if (status.getValue() != ASYNCSTATUS_COMPLETED) {
                    IntByReference errorCode = new IntByReference();
                    call(info, IASYNCINFO_GET_ERRORCODE, errorCode);
                    throw new IllegalStateException("RecognizeAsync failed: 0x" +
                                                    Integer.toHexString(errorCode.getValue()));
                }
                return out(operation, IASYNCOPERATION_GETRESULTS, "GetResults");
            }
            finally {
                call(info, IASYNCINFO_CLOSE);
                release(info);
            }
        }
        finally {
            release(operation);
        }
    }

    private static List<List<Word>> ocrLines(Pointer result, DesktopCapture capture) {
        List<List<Word>> lines = new ArrayList<>();
        Pointer lineViews = out(result, IOCRRESULT_GET_LINES, "get_Lines");
        try {
            int lineCount = size(lineViews);
            for (int lineIndex = 0; lineIndex < lineCount; lineIndex++) {
                Pointer line = out(lineViews, IVECTORVIEW_GETAT, "GetAt", lineIndex);
                Pointer wordViews;
                try {
                    wordViews = out(line, IOCRLINE_GET_WORDS, "get_Words");
                }
                finally {
                    release(line);
                }
                try {
                    int wordCount = size(wordViews);
                    List<Word> words = new ArrayList<>(wordCount);
                    for (int wordIndex = 0; wordIndex < wordCount; wordIndex++) {
                        Pointer word = out(wordViews, IVECTORVIEW_GETAT, "GetAt", wordIndex);
                        try {
                            words.add(word(word, capture));
                        }
                        finally {
                            release(word);
                        }
                    }
                    lines.add(words);
                }
                finally {
                    release(wordViews);
                }
            }
        }
        finally {
            release(lineViews);
        }
        return lines;
    }

    private static int size(Pointer vectorView) {
        IntByReference size = new IntByReference();
        check(call(vectorView, IVECTORVIEW_GET_SIZE, size), "get_Size");
        return size.getValue();
    }

    private static Word word(Pointer word, DesktopCapture capture) {
        Memory rect = new Memory(16);
        check(call(word, IOCRWORD_GET_BOUNDINGRECT, rect), "get_BoundingRect");
        Pointer string = out(word, IOCRWORD_GET_TEXT, "get_Text");
        String text;
        try {
            IntByReference length = new IntByReference();
            text = new String(Combase.INSTANCE.WindowsGetStringRawBuffer(string, length)
                                              .getCharArray(0, length.getValue()));
        }
        finally {
            Combase.INSTANCE.WindowsDeleteString(string);
        }
        Rectangle bounds = capture.rectangle();
        double xRatio = (double) bounds.width() / capture.scaledWidth();
        double yRatio = (double) bounds.height() / capture.scaledHeight();
        int x = (int) Math.floor(bounds.x() + rect.getFloat(0) * xRatio);
        int y = (int) Math.floor(bounds.y() + rect.getFloat(4) * yRatio);
        int right = (int) Math.ceil(bounds.x() + (rect.getFloat(0) + rect.getFloat(8)) * xRatio);
        int bottom =
                (int) Math.ceil(bounds.y() + (rect.getFloat(4) + rect.getFloat(12)) * yRatio);
        return new Word(text, new Rectangle(x, y, right - x, bottom - y), List.of());
    }

}
