package mousemaster.platform.macos;

import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Pointer;
import mousemaster.ocr.OcrEngine;
import mousemaster.ocr.RecognizedText;
import mousemaster.ocr.TextBlock;
import mousemaster.ocr.TextRecognizer;
import mousemaster.platform.DesktopCapture;
import mousemaster.platform.macos.CoreGraphics.CGRect;
import mousemaster.screen.Rectangle;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MacosTextRecognizer implements TextRecognizer {

    private static final Logger logger = LoggerFactory.getLogger(MacosTextRecognizer.class);

    private static final ObjectiveC objectiveC = ObjectiveC.INSTANCE;
    private static final Pointer alloc = objectiveC.sel_registerName("alloc");
    private static final Pointer init = objectiveC.sel_registerName("init");
    private static final Pointer release = objectiveC.sel_registerName("release");
    private static final Pointer dictionary = objectiveC.sel_registerName("dictionary");
    private static final Pointer arrayWithObject = objectiveC.sel_registerName("arrayWithObject:");
    private static final Pointer initWithCgImageOptions =
            objectiveC.sel_registerName("initWithCGImage:options:");
    private static final Pointer setRecognitionLevel =
            objectiveC.sel_registerName("setRecognitionLevel:");
    private static final Pointer setUsesLanguageCorrection =
            objectiveC.sel_registerName("setUsesLanguageCorrection:");
    private static final Pointer setRecognitionLanguages =
            objectiveC.sel_registerName("setRecognitionLanguages:");
    private static final Pointer setAutomaticallyDetectsLanguage =
            objectiveC.sel_registerName("setAutomaticallyDetectsLanguage:");
    private static final Pointer performRequestsError =
            objectiveC.sel_registerName("performRequests:error:");
    private static final Pointer results = objectiveC.sel_registerName("results");
    private static final Pointer topCandidates = objectiveC.sel_registerName("topCandidates:");
    private static final Pointer firstObject = objectiveC.sel_registerName("firstObject");
    private static final Pointer string = objectiveC.sel_registerName("string");
    private static final Pointer utf8String = objectiveC.sel_registerName("UTF8String");
    private static final Pointer localizedDescription =
            objectiveC.sel_registerName("localizedDescription");
    private static final Pointer boundingBoxForRangeError =
            objectiveC.sel_registerName("boundingBoxForRange:error:");
    private static final Pointer boundingBox = objectiveC.sel_registerName("boundingBox");
    private static final int recognitionLevelAccurate = 0;
    private static final Pattern word = Pattern.compile("\\S+");

    public MacosTextRecognizer() {
        NativeLibrary.getInstance("Vision");
    }

    @Override
    public RecognizedText recognize(List<DesktopCapture> captures, Locale language,
                                    OcrEngine ocrEngine) {
        Pointer pool = objectiveC.objc_autoreleasePoolPush();
        try {
            List<TextBlock> blocks = new ArrayList<>();
            for (DesktopCapture capture : captures)
                blocks.addAll(TextBlock.blocks(lines(capture, language), capture));
            return new RecognizedText(blocks);
        }
        finally {
            objectiveC.objc_autoreleasePoolPop(pool);
        }
    }

    private List<List<Word>> lines(DesktopCapture capture, Locale language) {
        Pointer image = image(capture);
        Pointer request = objectiveC.objc_msgSend(objectiveC.objc_msgSend(
                objectiveC.objc_getClass("VNRecognizeTextRequest"), alloc), init);
        Pointer handler = objectiveC.objc_msgSend(objectiveC.objc_msgSend(
                        objectiveC.objc_getClass("VNImageRequestHandler"), alloc),
                initWithCgImageOptions, image,
                objectiveC.objc_msgSend(objectiveC.objc_getClass("NSDictionary"), dictionary));
        try {
            objectiveC.objc_msgSend(request, setRecognitionLevel, recognitionLevelAccurate);
            objectiveC.objc_msgSend(request, setUsesLanguageCorrection, 0);
            if (language != null) {
                Pointer tag = CoreFoundation.INSTANCE.CFStringCreateWithCString(null,
                        language.toLanguageTag(), CoreFoundation.utf8Encoding);
                objectiveC.objc_msgSend(request, setRecognitionLanguages, array(tag));
                CoreFoundation.INSTANCE.CFRelease(tag);
            }
            else
                objectiveC.objc_msgSend(request, setAutomaticallyDetectsLanguage, 1);
            Memory error = new Memory(Native.POINTER_SIZE);
            error.setPointer(0, null);
            objectiveC.objc_msgSend(handler, performRequestsError, array(request), error);
            Pointer observations = objectiveC.objc_msgSend(request, results);
            if (observations == null) {
                logger.warn("Apple Vision did not read the text: " + text(objectiveC.objc_msgSend(
                        error.getPointer(0), localizedDescription)));
                return List.of();
            }
            List<List<Word>> lines = new ArrayList<>();
            for (long index = 0; index < CoreFoundation.INSTANCE.CFArrayGetCount(observations);
                 index++)
                lines.add(words(CoreFoundation.INSTANCE.CFArrayGetValueAtIndex(observations, index),
                        capture));
            return lines;
        }
        finally {
            objectiveC.objc_msgSend(handler, release);
            objectiveC.objc_msgSend(request, release);
            CoreFoundation.INSTANCE.CFRelease(image);
        }
    }

    private static List<Word> words(Pointer observation, DesktopCapture capture) {
        Pointer candidate = objectiveC.objc_msgSend(
                objectiveC.objc_msgSend(observation, topCandidates, 1), firstObject);
        String text = text(objectiveC.objc_msgSend(candidate, string));
        List<Word> words = new ArrayList<>();
        Matcher matcher = word.matcher(text);
        while (matcher.find()) {
            Pointer box = objectiveC.objc_msgSend(candidate, boundingBoxForRangeError,
                    matcher.start(), matcher.end() - matcher.start(), null);
            if (box == null)
                continue;
            words.add(new Word(matcher.group(),
                    rectangle(ObjectiveC.ReturningRect.INSTANCE.objc_msgSend(box, boundingBox),
                            capture), List.of()));
        }
        return words;
    }

    /** Apple Vision boxes are parts of the image from its bottom left, and can pass its edges. */
    private static Rectangle rectangle(CGRect box, DesktopCapture capture) {
        Rectangle captureRectangle = capture.rectangle();
        int x = (int) Math.floor(captureRectangle.x() + box.x * captureRectangle.width());
        int y = (int) Math.floor(captureRectangle.y() +
                                 (1 - box.y - box.height) * captureRectangle.height());
        int right = (int) Math.ceil(captureRectangle.x() +
                                    (box.x + box.width) * captureRectangle.width());
        int bottom = (int) Math.ceil(captureRectangle.y() +
                                     (1 - box.y) * captureRectangle.height());
        return new Rectangle(x, y, right - x, bottom - y).intersection(captureRectangle);
    }

    private static Pointer image(DesktopCapture capture) {
        byte[] rgb = capture.scaledRgb();
        Pointer data = CoreFoundation.INSTANCE.CFDataCreate(null, rgb, rgb.length);
        Pointer provider = CoreGraphics.INSTANCE.CGDataProviderCreateWithCFData(data);
        Pointer colorSpace = CoreGraphics.INSTANCE.CGColorSpaceCreateDeviceRGB();
        Pointer image = CoreGraphics.INSTANCE.CGImageCreate(capture.scaledWidth(),
                capture.scaledHeight(), 8, 24, capture.scaledWidth() * 3L, colorSpace,
                CoreGraphics.alphaNone, provider, null, false,
                CoreGraphics.renderingIntentDefault);
        CoreGraphics.INSTANCE.CGColorSpaceRelease(colorSpace);
        CoreGraphics.INSTANCE.CGDataProviderRelease(provider);
        CoreFoundation.INSTANCE.CFRelease(data);
        return image;
    }

    private static Pointer array(Pointer object) {
        return objectiveC.objc_msgSend(objectiveC.objc_getClass("NSArray"), arrayWithObject,
                object);
    }

    private static String text(Pointer nsString) {
        return objectiveC.objc_msgSend(nsString, utf8String).getString(0, "UTF-8");
    }

}
