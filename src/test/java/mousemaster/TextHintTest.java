package mousemaster;

import mousemaster.platform.DesktopCapture;
import mousemaster.platform.MouseController;
import mousemaster.platform.Overlay;
import mousemaster.platform.TextRecognizer;
import mousemaster.platform.TextRecognizer.Word;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TextHintTest {

    private static final List<Locale> readLanguages = new ArrayList<>();
    private static final List<List<Word>> lines = List.of(
            List.of(new Word("foo.bar(baz)", new Rectangle(0, 0, 120, 20)),
                    new Word("qux", new Rectangle(130, 0, 30, 20))),
            List.of(new Word("next", new Rectangle(0, 30, 40, 20))));

    @Test
    void aWordIsLettersDigitsAndUnderscoresOrOtherCharacters() throws IOException {
        assertEquals(List.of(new Rectangle(0, 0, 30, 20), new Rectangle(30, 0, 10, 20),
                        new Rectangle(40, 0, 30, 20), new Rectangle(70, 0, 10, 20),
                        new Rectangle(80, 0, 30, 20), new Rectangle(110, 0, 10, 20),
                        new Rectangle(130, 0, 30, 20), new Rectangle(0, 30, 40, 20)),
                hintRectangles(Files.readString(Path.of("configuration/vim.properties"))));
    }

    @Test
    void aLongWordIsAWordOfTheReader() throws IOException {
        assertEquals(List.of(new Rectangle(0, 0, 120, 20), new Rectangle(130, 0, 30, 20),
                        new Rectangle(0, 30, 40, 20)),
                hintRectangles(textHintMode("long-word")));
    }

    @Test
    void aLineHasTheWordsOfALineOfTheReader() throws IOException {
        assertEquals(List.of(new Rectangle(0, 0, 160, 20), new Rectangle(0, 30, 40, 20)),
                hintRectangles(textHintMode("line")));
    }

    @Test
    void theReaderReadsTheLanguageOfOcrLanguage() throws IOException {
        readLanguages.clear();
        hintRectangles(textHintMode("word"));
        hintRectangles(textHintMode("word") + "text-hint-mode.overlay.ocr-language=fr-FR\n");
        assertEquals(Arrays.asList(null, Locale.forLanguageTag("fr-FR")), readLanguages);
    }

    @Test
    void aOcrLanguageIsALanguageTag() {
        assertThrows(IllegalArgumentException.class, () -> hintRectangles(
                textHintMode("word") + "text-hint-mode.overlay.ocr-language=fr_FR\n"));
    }

    private static String textHintMode(String ocrUnit) {
        return """
                idle-mode.to.text-hint-mode=+t
                text-hint-mode.to.idle-mode=+esc
                text-hint-mode.overlay.selection-keys=a b c d
                text-hint-mode.overlay.type=ui-ocr
                text-hint-mode.overlay.ocr-unit=""" + ocrUnit + "\n";
    }

    private static List<Rectangle> hintRectangles(String properties) throws IOException {
        Mode mode = ConfigurationParser.parse(
                PropertiesReader.readPropertiesFile(
                        new BufferedReader(new StringReader(properties))),
                KeyboardLayout.keyboardLayoutByShortName.get("us-qwerty")).modeMap().get(
                "text-hint-mode");
        Overlay overlay = (Overlay) Proxy.newProxyInstance(Overlay.class.getClassLoader(),
                new Class<?>[] {Overlay.class}, (proxy, method, args) ->
                        method.getName().equals("activeWindowRectangle") ?
                                new Rectangle(0, 0, 1920, 1080) : null);
        ScreenManager screenManager = new ScreenManager(
                () -> Set.of(new Screen(new Rectangle(0, 0, 1920, 1080), 96, 1)));
        HintManager hintManager = new HintManager(Map.of(), screenManager,
                new MouseManager(screenManager, proxy(MouseController.class)), overlay, null,
                () -> new App("test.exe"), new KeyRedactor(KeyRedaction.NONE),
                new Vision(overlay, new TextRecognizer() {
                    @Override
                    public List<List<Word>> recognize(DesktopCapture capture, Locale language) {
                        readLanguages.add(language);
                        return lines;
                    }

                    @Override
                    public int allowedCaptureWidthAndHeight() {
                        return 10000;
                    }
                }));
        hintManager.modeChanged(mode);
        while (hintManager.hintMesh() == null)
            hintManager.completePendingUiHintQuery();
        List<Rectangle> rectangles = new ArrayList<>();
        for (Hint hint : hintManager.hintMesh().hints())
            rectangles.add(hint.elementRectangle());
        return rectangles;
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
                (proxy, method, args) -> null);
    }

}
