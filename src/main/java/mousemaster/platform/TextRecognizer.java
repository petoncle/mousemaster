package mousemaster.platform;

import mousemaster.Rectangle;

import java.util.List;
import java.util.Locale;

public interface TextRecognizer {

    /**
     * The lines of words of the capture, in desktop coordinates. With a null language, the first
     * language of the user profile that the engine reads. Empty if the engine cannot read the
     * language.
     */
    List<List<Word>> recognize(DesktopCapture capture, Locale language);

    int allowedCaptureWidthAndHeight();

    record Word(String text, Rectangle rectangle) {
    }

}
