package mousemaster.platform;

import mousemaster.Rectangle;
import mousemaster.RecognizedText;

import java.util.List;
import java.util.Locale;

public interface TextRecognizer {

    /** A null language lets the engine choose; empty if the engine cannot read the language. */
    RecognizedText recognize(List<DesktopCapture> captures, Locale language);

    int allowedCaptureWidthAndHeight();

    record Word(String text, Rectangle rectangle, List<Rectangle> characterRectangles) {
    }

}
