package mousemaster.ocr;

import mousemaster.platform.DesktopCapture;
import mousemaster.screen.Rectangle;

import java.util.List;
import java.util.Locale;

public interface TextRecognizer {

    /**
     * The text of the captures, in desktop coordinates. With a null language, the recognizer
     * chooses the language.
     */
    RecognizedText recognize(List<DesktopCapture> captures, Locale language, OcrEngine engine);

    record Word(String text, Rectangle rectangle, List<Rectangle> characterRectangles) {
    }

}
