package mousemaster.platform.windows;

import mousemaster.Rectangle;
import mousemaster.platform.DesktopCapture;
import mousemaster.platform.TextRecognizer.Word;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Image;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

class WindowsTextRecognizerTest {

    private final WindowsTextRecognizer recognizer = new WindowsTextRecognizer();

    @Test
    void aWordHasItsBoxInDesktopCoordinates() throws IOException {
        List<Word> firstLine =
                recognizer.recognize(List.of(capture("hn.png")), null).lines().getFirst();
        assertTrue(firstLine.stream().anyMatch(word -> word.text().equals("News") &&
                                                       word.rectangle().contains(624, 61)));
    }

    @Test
    void aLanguageThatIsNotTheFirstOfTheProfileReads() throws IOException {
        assertFalse(recognizer.recognize(List.of(capture("hn.png")), Locale.forLanguageTag("fr-FR"))
                .lines().isEmpty());
    }

    @Test
    void aLanguageWithNoOpticalCharacterRecognitionReadsNothing() throws IOException {
        assertEquals(List.of(),
                recognizer.recognize(List.of(capture("hn.png")), Locale.JAPANESE).lines());
    }

    /** At half resolution, as Vision reads a screen at 300%. */
    private static DesktopCapture capture(String name) throws IOException {
        BufferedImage source = ImageIO.read(new File("src/test/resources/vision/" + name));
        int width = source.getWidth() / 2, height = source.getHeight() / 2;
        BufferedImage scaled = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        scaled.getGraphics().drawImage(
                source.getScaledInstance(width, height, Image.SCALE_AREA_AVERAGING), 0, 0, null);
        byte[] rgb = new byte[width * height * 3];
        for (int y = 0, i = 0; y < height; y++)
            for (int x = 0; x < width; x++) {
                int pixel = scaled.getRGB(x, y);
                rgb[i++] = (byte) (pixel >> 16);
                rgb[i++] = (byte) (pixel >> 8);
                rgb[i++] = (byte) pixel;
            }
        return new DesktopCapture(new Rectangle(0, 0, source.getWidth(), source.getHeight()),
                rgb, width, height);
    }

}
