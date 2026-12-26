package mousemaster.platform;

import mousemaster.HintMeshType.OcrEngine;
import mousemaster.MousemasterApplication;
import mousemaster.Point;
import mousemaster.RecognizedText;
import mousemaster.Rectangle;
import mousemaster.TextBlock;
import mousemaster.platform.TextRecognizer.Word;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class OnnxTextRecognizerTest {

    private static final Path visionDirectory = Path.of("src/test/resources/vision");

    private final TextRecognizer recognizer =
            new OnnxTextRecognizer(MousemasterApplication::resourceStream);

    @Test
    void eachEngineGivesAWordItsBoxInDesktopCoordinates() throws IOException {
        for (OcrEngine engine : OcrEngine.values())
            assertTrue(recognizer.recognize(
                                       List.of(capture(visionDirectory.resolve("hn.png"), 2)),
                                       null, engine)
                               .blocks()
                               .stream()
                               .flatMap(block -> block.lines().stream())
                               .flatMap(List::stream)
                               .anyMatch(word -> word.text().equals("News") &&
                                                 word.rectangle().contains(624, 61)),
                       engine.name());
    }

    /** The rectangle of a line grows around its text and stops at the edges of the capture. The
     *  bottom edge of this page goes through its last line. */
    @Test
    void eachWordIsInsideItsCapture() throws IOException {
        DesktopCapture capture = capture(visionDirectory.resolve("github.png"), 2);
        for (TextBlock block :
                recognizer.recognize(List.of(capture), null, OcrEngine.ACCURATE).blocks())
            for (List<Word> line : block.lines())
                for (Word word : line)
                    assertEquals(word.rectangle(), word.rectangle().intersection(capture.rectangle()));
    }

    /** The words of a line are in their order on the screen, from the left. */
    @Test
    void eachLineIsReadInItsScript() throws IOException {
        List<String> lines = lines("scripts", 2, OcrEngine.ACCURATE);
        assertEquals(List.of("The quick brown fox jumps over the lazy dog.",
                "我们今天去公园散步，天气很好。", "東京は日本の首都です。ひらがなとカタカナ。",
                "오늘은 날씨가 정말 좋습니다.", "Съешь же ещё этих мягких французских булок.",
                "البسيط الاختبار هذا في بكم مرحبا", "total = sum(a, b) + foo_bar.baz();"), lines);
    }

    private List<String> lines(String page, int downscale, OcrEngine engine) throws IOException {
        DesktopCapture capture = capture(visionDirectory.resolve(page + ".png"), downscale);
        return recognizer.recognize(List.of(capture), null, engine)
                         .blocks()
                         .stream()
                         .flatMap(block -> block.lines().stream())
                         .map(line -> String.join(" ", line.stream().map(Word::text).toList()))
                         .toList();
    }

    private List<String> words(String page, int downscale, OcrEngine engine) throws IOException {
        return recognizer.recognize(
                                 List.of(capture(visionDirectory.resolve(page + ".png"), downscale)),
                                 null, engine)
                         .blocks()
                         .stream()
                         .flatMap(block -> block.lines().stream())
                         .flatMap(List::stream)
                         .map(Word::text)
                         .toList();
    }

    @Test
    void aCodeNameKeepsItsCapitalI() throws IOException {
        for (OcrEngine engine : OcrEngine.values())
            assertTrue(words("code-light-150", 1, engine).contains("lastIndex(List<String>"),
                    engine.name());
    }

    @Test
    void aSignBetweenTwoWordsIsRead() throws IOException {
        for (String page : List.of("code-light-100", "code-dark-150", "code-light-200")) {
            List<String> words = words(page, 1, OcrEngine.FAST);
            assertEquals(2, Collections.frequency(words, "="), page);
            assertEquals(1, Collections.frequency(words, "-"), page);
        }
    }

    /** The FAST Latin model reads a lone brace as a semicolon and the quote mark of a pull quote
     *  as ϵ. */
    @Test
    void anUnsureLatinLineIsReadByTheAccurateLatinModelToo() throws IOException {
        for (String page : List.of("code-dark-200", "code-light-200"))
            assertEquals(3, Collections.frequency(words(page, 1, OcrEngine.FAST), "}"), page);
        for (String page : List.of("article-dark-150", "article-light-150"))
            assertTrue(words(page, 1, OcrEngine.FAST).contains("“"), page);
    }

    /** The font of the page draws I and l the same. */
    @Test
    void theCharactersAroundAnIOrAnLTellThemApart() throws IOException {
        for (OcrEngine engine : OcrEngine.values())
            assertTrue(words("ui-light-200", 1, engine).containsAll(List.of("All", "I've")),
                    engine.name());
    }

    /** The text recognition model reads the first letter of Ім’я as the Latin I. */
    @Test
    void aCyrillicWordKeepsItsCyrillicI() throws IOException {
        assertTrue(words("ukrainian", 1, OcrEngine.ACCURATE).contains("Ім’я"));
    }

    /** A list of files on a screen at 300%. The icon of a file is taller than its name, and the
     *  text detection model puts both in one box. */
    @Test
    void aWordBesideATallIconKeepsItsThinLetters() throws IOException {
        for (OcrEngine engine : OcrEngine.values())
            assertTrue(words("playlist", 2, engine).contains("Blood"), engine.name());
    }

    /** The 。 is small and has a gap before it. */
    @Test
    void aChineseSentenceKeepsItsFullStop() throws IOException {
        for (OcrEngine engine : OcrEngine.values())
            assertTrue(words("scripts-light-150", 1, engine).contains(
                    "我们今天去公园散步，天气很好。"), engine.name());
    }

    /** The script model gives 下書き to Korean. */
    @Test
    void aShortJapaneseLabelIsReadAmongJapaneseLines() throws IOException {
        for (OcrEngine engine : OcrEngine.values())
            assertTrue(words("sidebar", 1, engine).contains("下書き"), engine.name());
    }

    /** The script model gives the line of Talk to another script than Latin. */
    @Test
    void aLatinLineOfAnotherScriptGroupIsReadByTheLatinModel() throws IOException {
        assertTrue(words("article-dark-200", 1, OcrEngine.ACCURATE).contains("Talk"));
    }

    /** The widest lines of the page are English, and the Latin model reads nothing in its Arabic
     *  line. */
    @Test
    void anArabicLineOfALatinPageIsReadInArabic() throws IOException {
        assertTrue(words("mixed-paragraphs", 1, OcrEngine.FAST).contains("كالتمييز"));
    }

    /** The script model gives the widest lines of the clouds to the Chinese and the Arabic
     *  scripts. When their guesses count, 79 words have a letter of another script group. */
    @Test
    void aPictureUnderALatinLineIsNotReadInOtherScripts() throws IOException {
        Set<Character.UnicodeScript> latinCyrillicScripts = Set.of(Character.UnicodeScript.LATIN,
                Character.UnicodeScript.CYRILLIC, Character.UnicodeScript.GREEK);
        assertTrue(words("picture", 1, OcrEngine.FAST)
                .stream()
                .filter(word -> word.codePoints().anyMatch(codePoint ->
                        Character.isLetter(codePoint) && !latinCyrillicScripts.contains(
                                Character.UnicodeScript.of(codePoint))))
                .count() < 10);
    }

    /** GitHub at 100%. The models read an icon as a Cyrillic с, another as a Greek Θ and another
     *  as "ea". Only the FAST model reads a character in the icons that it reads as "&" and as a
     *  backtick. */
    @Test
    void anIconIsNotAWord() throws IOException {
        List<String> words = words("github", 1, OcrEngine.FAST);
        Set<Character.UnicodeScript> iconLetterScripts =
                Set.of(Character.UnicodeScript.CYRILLIC, Character.UnicodeScript.GREEK);
        assertTrue(words.stream()
                        .noneMatch(word -> word.codePoints().anyMatch(codePoint ->
                                iconLetterScripts.contains(Character.UnicodeScript.of(codePoint)))));
        assertTrue(Collections.disjoint(words, List.of("ea", "&", "`")));
    }

    /** The FAST model reads three characters in some clouds of the picture. */
    @Test
    void aShortLineOfAPictureIsNotAWord() throws IOException {
        assertTrue(Collections.disjoint(words("picture", 1, OcrEngine.FAST),
                List.of("Z63", "10#", "¥6%")));
    }

    /** A sidebar in Japanese at 100%. An icon between two labels is as tall as two rows. Its
     *  lower half makes a row with the labels, and the FAST model is not sure of that row. */
    @Test
    void theLinesStayWhenTheModelIsNotSureOfTheRows() throws IOException {
        List<String> lines = lines("sidebar", 1, OcrEngine.FAST);
        assertTrue(lines.containsAll(List.of("新規メッセージ", "返信")), lines.toString());
    }

    /** Urdu menu items in a Nastaliq font at 100%. */
    @Test
    void urduInANastaliqFontIsRead() throws IOException {
        assertTrue(words("urdu-nastaliq", 1, OcrEngine.FAST).containsAll(
                List.of("فائل", "ترمیم", "ونڈو", "پیغامات", "معلومات", "ترتیبات")));
    }

    /** Labels beside icons, and a sentence with a lone letter, at 100%. */
    @Test
    void anIconReadAsALoneLetterIsNotAWord() throws IOException {
        List<String> lines = lines("icons", 1, OcrEngine.FAST);
        assertTrue(!lines.contains("Q") && !lines.contains("v") && lines.contains("Menu") &&
                   lines.contains("Step 2 of 4: pick a file, then press Q to quit"),
                lines.toString());
    }

    /** Lone icons and lone counts at 100%. */
    @Test
    void aLoneIconReadAsASignIsNotAWord() throws IOException {
        List<String> lines = lines("lone-counts", 1, OcrEngine.FAST);
        assertTrue(!lines.contains(".") && !lines.contains("#") && lines.contains("6"),
                lines.toString());
    }

    @Test
    void aLoneCountIsAWord() throws IOException {
        List<String> words = words("lone-counts", 1, OcrEngine.FAST);
        assertTrue(Collections.frequency(words, "3") == 2 && Collections.frequency(words, "4") == 2,
                words.toString());
    }

    /** Lone shapes at 100%. */
    @Test
    void aShapeThatTheModelsReadAsTwoCharactersIsNotAWord() throws IOException {
        List<String> lines = lines("lone-shapes", 1, OcrEngine.FAST);
        assertTrue(!lines.contains("9") && !lines.contains("$") && lines.contains("Shapes"),
                lines.toString());
    }

    /** Russian and Ukrainian weekday names of a calendar at 100%. */
    @Test
    void aShortWordOfTheAccurateEngineIsAWord() throws IOException {
        List<String> words = words("weekdays", 1, OcrEngine.ACCURATE);
        assertEquals(2, Collections.frequency(words, "Пт"), words.toString());
    }

    /** The mail folders of a Greek page at 100%, in a dark theme. */
    @Test
    void aLetterAtAnEndOfALineIsRead() throws IOException {
        List<String> words = words("menu-el", 1, OcrEngine.FAST);
        assertTrue(words.containsAll(List.of("Απεσταλμένα", "Ρυθμίσεις")), words.toString());
    }

    /** Words in four fonts at 100%, each on a line of its own. */
    @Test
    void aLetterAtAnEndOfALineIsReadBetweenColumnsOfTheBackground() throws IOException {
        assertEquals(List.of("Lixo", "Árvíztűrő", "Прозорец", "Pomoč"),
                words("end-letters", 1, OcrEngine.FAST));
    }

    /** Arial at 30 px: the m and the p of implement touch, and the gaps inside them are ink. */
    @Test
    void touchingLettersWithGapsInsideAreNoPane() throws IOException {
        assertEquals(List.of("310 implement simple template imports #7"),
                lines("large-letters", 1, OcrEngine.FAST));
    }

    /** Consolas in dark blue at 300%, read at half size: the thin strokes of a W are paler than
     *  an E. */
    @Test
    void anUnderscoreJoinsTheLettersOnItsTwoSidesWhateverTheirColors() throws IOException {
        assertEquals(List.of("export SITE_PAGE_WEBHOOK_TOKEN=$(cat token)",
                        "export TIME_ZONE_WEEK_START=$(date +%u)",
                        "export STORE_CACHE_KEY_PREFIX=$(hostname)",
                        "export LINE_SIZE_WIDE_MODE=$(tput cols)"),
                lines("code-underscores", 2, OcrEngine.FAST));
    }

    /** A red ring before a black tab title, over the border line of the tabs. */
    @Test
    void aBorderUnderARowIsNoUnderscore() throws IOException {
        assertEquals(List.of("Pull requests - octo-org/tools"),
                lines("tab-border", 1, OcrEngine.FAST));
    }

    /** Segoe UI at 300%, read at half size: the eye of the picture overlaps the title by half. */
    @Test
    void theShapesOfAPictureBesideATitleStayOutOfItsLine() throws IOException {
        assertEquals(List.of("We try a new game today ! The first level...", "Channel"),
                lines("picture-beside-a-title", 2, OcrEngine.FAST));
    }

    /** Consolas at 300%, read at half size: a red line under bake, as Notepad marks a typo. */
    @Test
    void aSpellingMarkIsNoBorderBetweenTwoParagraphs() throws IOException {
        for (OcrEngine engine : OcrEngine.values())
            assertEquals(1, recognizer.recognize(List.of(capture(
                            visionDirectory.resolve("spelling-mark.png"), 2)), null, engine)
                                      .blocks().size(), engine.name());
    }

    /** Verdana bold at 300%, read at half size: a dotted border 10 pixels over two framed icons. */
    @Test
    void aDottedBorderOverIconsIsNotReadWithTheirRow() throws IOException {
        assertEquals(List.of("Kiwi", "Melon", "(2019)", "Plum", "09", "Grape", "Pear", "Lemon",
                "(2021)", "Fig", "14", "Olive"), words("dotted-border", 2, OcrEngine.FAST));
    }

    /** Verdana at 300%, read at half size: the FAST model is surer of an o than the ACCURATE model
     *  is of the 0. */
    @Test
    void aLoneZeroIsNotReadAsALetter() throws IOException {
        assertEquals(List.of("Kiwi", "Melon", "Plum", "Pear", "Lemon", "Fig", "0", "0", "412",
                "275", "Olive", "Grape", "Lime", "0", "96"),
                words("zero-counts", 2, OcrEngine.FAST));
    }

    /** A ring, a chevron or a dot in the text color a few pixels after a word. */
    @Test
    void anIconAfterAWordIsNoLetterOfIt() throws IOException {
        assertEquals(List.of("Xóa", "Koš", "Праўка"),
                words("icons-after-words", 1, OcrEngine.FAST));
    }

    /** A gray chevron, circle or square 1 to 3 pixels beside a word in the text color. */
    @Test
    void aFaintIconBesideAWordIsNoLetterOfIt() throws IOException {
        assertEquals(List.of("Απεσταλμένα", "Помощ", "Výroční", "Edit", "Hjálp"),
                words("faint-icons-beside-words", 1, OcrEngine.FAST));
    }

    /** Icons in the text color after words. */
    @Test
    void aSignBesideAWordIsNoLetterOfIt() throws IOException {
        assertEquals(List.of("Pomoč", "Breyta", "Breyta", "Места"),
                words("signs-beside-words", 1, OcrEngine.FAST).subList(0, 4));
    }

    @Test
    void anUnsureLetterBesideAWordIsNoLetterOfIt() throws IOException {
        assertEquals("Xóa", words("signs-beside-words", 1, OcrEngine.FAST).getLast());
    }

    /** A bar as wide as three letters or more that touches a word. */
    @Test
    void aWideIconBesideAWordIsNoLetterOfIt() throws IOException {
        assertEquals(List.of("Edit", "Απεσταλμένα", "Праўка", "Помощ", "Výroční"),
                words("wide-icons-beside-words", 1, OcrEngine.FAST));
    }

    /** Mở tệp at 100% in two fonts. */
    @Test
    void aLineReadAgainKeepsTheBoxesOfItsCharacters() throws IOException {
        assertEquals(List.of("Mở", "tệp", "Mở", "tệp"), words("two-words", 1, OcrEngine.FAST));
    }

    /** The menu bar of a Vietnamese page at 200%, one pixel to the left. */
    @Test
    void aLineReadAgainKeepsItsSpaces() throws IOException {
        List<String> words = words("menu-vi-shifted", 1, OcrEngine.FAST);
        assertTrue(words.contains("Cửa"), words.toString());
    }

    /** Words at 100% in six fonts. */
    @Test
    void aLetterSpreadOverTwoStepsIsRead() throws IOException {
        assertEquals(List.of("Απεσταλμένα", "Źródło", "Αρχείο", "Gluggi", "Lixo", "Įlinkdama"),
                words("letters-in-words", 1, OcrEngine.FAST));
    }

    /** Two bars of words at 100%. */
    @Test
    void aSignSpreadOverTwoStepsIsNotRead() throws IOException {
        List<String> words = words("signs-before-words", 1, OcrEngine.FAST);
        assertTrue(words.contains("Прозорец") && words.contains("Stærð"), words.toString());
    }

    /** Czech in Georgia, Norwegian in Verdana and Turkish in Calibri at 11 px. */
    @Test
    void aSureLatinLineTakesTheSurerAccurateRead() throws IOException {
        List<String> words = words("sure-latin", 1, OcrEngine.FAST);
        assertTrue(words.containsAll(List.of("název", "tilgjengelige", "yüklü")), words.toString());
    }

    /** Russian dates at 100%: the script model gives a date to Arabic, whose model reads none. */
    @Test
    void aWordThatTheModelOfAnotherScriptRefusesIsLatin() throws IOException {
        assertTrue(words("russian-dates", 1, OcrEngine.FAST).containsAll(
                List.of("с", "27.07.2026", "по", "31.12.2026")));
    }

    /** Arial at 14 px: the FAST model reads the second dot as a hyphen. */
    @Test
    void anUnsureWordOfAnUnsureLineTakesTheAccurateRead() throws IOException {
        assertEquals(List.of("4 min · 17:10 · P4"), lines("radio-times", 1, OcrEngine.FAST));
    }

    /** A Czech line in Times New Roman at 11 px after a bullet, and again before a chevron. */
    @Test
    void aSignThatOnlyTheAccurateModelGluesToAWordIsLeftOut() throws IOException {
        List<String> words = words("glued-sign", 1, OcrEngine.FAST);
        assertEquals(2, Collections.frequency(words, "Díky"), words.toString());
        assertEquals(2, Collections.frequency(words, "jazycích"), words.toString());
    }

    /** A Korean menu bar in Malgun Gothic at 14 px. */
    @Test
    void anUnsureKoreanLineIsReadByTheAccurateKoreanModel() throws IOException {
        List<String> words = words("korean-menu", 1, OcrEngine.FAST);
        assertTrue(words.containsAll(List.of("편집", "윈도우", "즐겨찾기")), words.toString());
    }

    /** Korean menus in Malgun Gothic at 14 and 12 px. */
    @Test
    void anUnsureWordOfASureKoreanLineTakesTheAccurateKoreanRead() throws IOException {
        List<String> words = words("korean-words", 1, OcrEngine.FAST);
        assertTrue(words.containsAll(List.of("윈도우", "작업흐름")), words.toString());
    }

    /** A Persian sentence in Segoe UI at 14 px. */
    @Test
    void aTehMarbutaWithHamzaIsThePersianHeh() throws IOException {
        List<String> words = words("persian-heh", 1, OcrEngine.FAST);
        assertTrue(words.contains("نامهٔ"), words.toString());
    }

    /** Persian in Segoe UI at 16 px: the model reads the heh with hamza of بودجهٔ as its hamza. */
    @Test
    void aPersianHamzaAfterALetterThatCannotCarryItHasItsHeh() throws IOException {
        List<String> words = words("hamza-fa", 1, OcrEngine.FAST);
        assertTrue(words.contains("بودجهٔ"), words.toString());
    }

    /** Persian in Microsoft Sans Serif at 13 px: the model reads the end of دربارهٔ as ة. */
    @Test
    void aPersianWordEndsInHehWithHamzaAndNotInTehMarbuta() throws IOException {
        List<String> words = words("teh-marbuta-fa", 1, OcrEngine.FAST);
        assertTrue(words.contains("دربارهٔ"), words.toString());
    }

    /** Persian in Microsoft Sans Serif at 14 px: the model reads the hamza of دربارهٔ as a
     *  tanwin. */
    @Test
    void aTanwinOnAPersianHehIsItsHamza() throws IOException {
        List<String> words = words("tanwin-fa", 1, OcrEngine.FAST);
        assertTrue(words.contains("دربارهٔ"), words.toString());
    }

    /** A Persian list of languages in Segoe UI at 14 px. */
    @Test
    void anArabicWordWithItsArticleKeepsItsTehMarbutaOnAPersianPage() throws IOException {
        List<String> words = words("languages-fa", 1, OcrEngine.FAST);
        assertTrue(words.stream().anyMatch(word -> word.startsWith("العرب") && word.endsWith("ة")),
                words.toString());
    }

    /** English lines in Arial at 12 px and Tahoma at 11 px. */
    @Test
    void aStraightQuoteThatPairsWithACurlyQuoteOfItsLineIsCurly() throws IOException {
        List<String> words = words("curly-quotes", 1, OcrEngine.FAST);
        assertEquals(2, Collections.frequency(words, "“Meeting"), words.toString());
        assertEquals(2, Collections.frequency(words, "notes”?"), words.toString());
        assertTrue(words.containsAll(List.of("don’t", "it’s", "what’s")), words.toString());
    }

    /** An English sentence in Arial at 12 px, its quotation on two lines. */
    @Test
    void aStraightQuoteThatClosesACurlyQuoteOfTheLineBeforeIsCurly() throws IOException {
        List<String> words = words("quote-lines", 1, OcrEngine.FAST);
        assertTrue(words.containsAll(List.of("“Meeting", "notes”?")), words.toString());
    }

    /** A Czech line in Verdana at 13 px. */
    @Test
    void aStraightQuoteThatClosesALowQuoteTakesTheClosingFormOfTheCapture() throws IOException {
        List<String> words = words("low-quotes", 1, OcrEngine.FAST);
        assertTrue(words.containsAll(List.of("„Ověřit“", "„Opravit“")), words.toString());
    }

    /** An English menu at 100%, each label in a cell of its own. */
    @Test
    void aRunOfCapitalsIsLatinOnALatinPage() throws IOException {
        List<String> words = words("caps-en", 1, OcrEngine.FAST);
        assertTrue(words.containsAll(List.of("BBC", "TOP", "MAX", "KB")), words.toString());
    }

    @Test
    void aRunOfCapitalsWithoutLatinLookAlikesKeepsItsScript() throws IOException {
        List<String> words = words("caps-en", 1, OcrEngine.FAST);
        assertTrue(words.contains("ΦΠΑ") && !words.contains("ФПА"), words.toString());
    }

    /** An English contact list with a Russian alphabet index at 100%. */
    @Test
    void aLoneCapitalKeepsTheScriptThatTheModelRead() throws IOException {
        List<String> words = words("index-ru", 1, OcrEngine.FAST);
        assertTrue(words.contains("В") && !words.contains("B"), words.toString());
    }

    /** A Ukrainian site header at 100%. */
    @Test
    void aRunOfCapitalsKeepsTheScriptThatTheModelReadOnAPageOfAnotherScript() throws IOException {
        List<String> words = words("header-uk", 1, OcrEngine.FAST);
        assertTrue(words.containsAll(List.of("УКР", "РУС", "Новини")), words.toString());
    }

    /** A Russian menu at 100%. */
    @Test
    void aWordOfLookAlikesKeepsTheScriptThatTheModelRead() throws IOException {
        List<String> words = words("alike-ru", 1, OcrEngine.FAST);
        assertTrue(words.containsAll(List.of("Все", "Вс", "Вас", "Главная")), words.toString());
    }

    /** A Macedonian contact list at 100%. */
    @Test
    void aCapitalThatLooksLikeItsLowercaseIsReadByItsHeight() throws IOException {
        List<String> words = words("names-mk", 1, OcrEngine.FAST);
        assertTrue(words.containsAll(List.of("Њата", "Љубица", "њива", "жито", "Зоран")),
                words.toString());
    }

    /** Macedonian names in quotes and Ukrainian words that start with ґ at 100%. */
    @Test
    void aCapitalAfterAQuoteIsReadByItsHeightAndALowercaseGheStays() throws IOException {
        List<String> words = words("quotes-mk", 1, OcrEngine.FAST);
        assertTrue(words.containsAll(List.of("«Њата»", "«Љубица»", "ґанок", "ґудзик")),
                words.toString());
    }

    /** Arial at 20 px, then at 12 px: the model reads lowercase letters of the larger word as
     *  capitals, and its i as İ. */
    @Test
    void aCapitalAsTallAsTheXHeightOfItsWordIsLowercase() throws IOException {
        assertEquals(List.of("Exercises done this week"), lines("two-sizes", 1, OcrEngine.FAST));
    }

    /** Romanian in Arial at 12 px: the comma below Ș is the lowest ink of the letter. */
    @Test
    void aCapitalWithACommaBelowKeepsItsCase() throws IOException {
        assertEquals(List.of("ȘtiriOnline și ȘcoalaOnline"),
                lines("comma-below-ro", 1, OcrEngine.FAST));
    }

    /** Bulgarian in white on black at 100%: the model reads з as 3, and the script of the word
     *  makes it З. */
    @Test
    void aLetterThatTheScriptOfItsWordGivesTakesTheCaseOfItsHeight() throws IOException {
        assertEquals(List.of("Без запазване"), lines("ze-bg", 1, OcrEngine.FAST));
    }

    /** Arial at 12 px: the model reads the lone Key as кeу. */
    @Test
    void aLowercaseLetterAsTallAsACapitalTakesItsCaseBeforeItsScript() throws IOException {
        assertEquals(List.of("Key", "Key Use"), lines("key", 1, OcrEngine.FAST));
    }

    /** Arial at 16 px with its top 5 px out of the page. */
    @Test
    void aLineWhoseTopIsOutOfTheCaptureKeepsItsCapitals() throws IOException {
        assertEquals(List.of("Open macOS and iOS apps in WordPress now."),
                lines("top-out", 1, OcrEngine.FAST));
    }

    @Test
    void aNarrowSpaceThatTheModelDoesNotReadDividesTheWords() throws IOException {
        List<String> words = words("word-gaps", 1, OcrEngine.FAST);
        assertTrue(words.containsAll(
                List.of("36", "KB", "2.4", "MB", "Smart", "TVS", "13", "min")), words.toString());
    }

    @Test
    void aWordOfLetterSpacedCapitalsIsOneWord() throws IOException {
        List<String> words = words("word-gap-guards", 1, OcrEngine.FAST);
        assertTrue(words.containsAll(List.of("DIRECTOR", "WELCOME")), words.toString());
    }

    /** DIRECTOR at 13 px with 0.1 em of letter spacing. */
    @Test
    void aSmallWordOfLetterSpacedCapitalsIsOneWord() throws IOException {
        assertEquals(List.of("DIRECTOR"), words("word-gap-small-capitals", 1, OcrEngine.FAST));
    }

    @Test
    void aWordOfALineWithNarrowSpacesIsOneWord() throws IOException {
        List<String> words = words("word-gap-guards", 1, OcrEngine.FAST);
        assertTrue(words.containsAll(List.of("2.4", "MB", "fifty", "first", "flags")),
                words.toString());
    }

    @Test
    void aNumberIsOneWord() throws IOException {
        List<String> words = words("word-gap-guards", 1, OcrEngine.FAST);
        assertTrue(words.containsAll(List.of("1", "of", "11", "13", "min", "106,930")),
                words.toString());
    }

    @Test
    void aJapaneseWordIsOneWord() throws IOException {
        List<String> words = words("word-gap-guards", 1, OcrEngine.FAST);
        assertTrue(words.containsAll(List.of("ユーティリティ", "アクセスを遮断しました")), words.toString());
    }

    /** Words that end with an ellipsis in four scripts at 12 and 13 px, at 150%. */
    @Test
    void anEllipsisHasThreePeriods() throws IOException {
        List<String> words = words("ellipsis", 1, OcrEngine.FAST);
        assertTrue(words.containsAll(List.of("配置扬声器...", "구성...", "검색...", "Speakers...",
                "Search...", "Načítání...", "динаміки...", "Пошук...")), words.toString());
    }

    /** Abbreviations before a comma in Arial at 12 px, at 150%. */
    @Test
    void aPeriodBeforeACommaStaysOnePeriod() throws IOException {
        List<String> words = words("dots-guard", 1, OcrEngine.FAST);
        assertTrue(words.containsAll(List.of("k.,", "b.,", "enz.,", "usw.,")), words.toString());
    }

    /** Chinese and Japanese labels with a full-width colon, before a value, at 100%. */
    @Test
    void aFullWidthColonAfterALabelIsRead() throws IOException {
        List<String> words = words("colons", 1, OcrEngine.FAST).stream()
                                                .map(word -> Normalizer.normalize(word,
                                                        Normalizer.Form.NFKC))
                                                .toList();
        assertTrue(words.containsAll(List.of("時脈來源:", "格式:", "クロックソース:")),
                words.toString());
    }

    /** Sizes with a decimal comma in Calibri at 13 px, at 150%. */
    @Test
    void aDecimalCommaIsNoPeriod() throws IOException {
        List<String> words = words("commas", 1, OcrEngine.FAST);
        assertTrue(words.containsAll(List.of("2,4", "16,8", "0,3")), words.toString());
    }

    /** Persian sentences with Persian digits at 100%. */
    @Test
    void aPersianLineHasPersianDigits() throws IOException {
        assertTrue(words("persian-digits", 1, OcrEngine.FAST).containsAll(
                List.of("۲۹۰", "۲۶", "۲۵")));
    }

    /** Arabic sentences with Arabic digits at 100%. */
    @Test
    void anArabicLineHasArabicDigits() throws IOException {
        assertTrue(words("arabic-digits", 1, OcrEngine.FAST).containsAll(
                List.of("١٨", "٦٧٨٩", "١٢")));
    }

    /** Notes in a monospace font at 150%. */
    @Test
    void aLineWithASignAboveItsLettersStays() throws IOException {
        assertTrue(words("quotes", 1, OcrEngine.FAST).containsAll(List.of("Thanks", "update.\"")));
    }

    /** Paragraphs at 100% with no space between their rows. A line as tall as two rows reaches
     *  into the row above it, which is a line: that row is read one time only. */
    @Test
    void aRowThatALineHoldsIsReadOneTime() throws IOException {
        assertEquals(1, Collections.frequency(
                words("overlapping-rows", 1, OcrEngine.FAST), "burmistrz"));
    }

    /** A help text at 100%. Its rows are close: letters of a row touch letters of the next row,
     *  at the end of the first three rows and in the middle of the last three. */
    @Test
    void rowsThatTouchAreRead() throws IOException {
        List<String> lines = lines("touching-rows", 1, OcrEngine.FAST);
        assertTrue(lines.containsAll(List.of(
                "akan dilaporkan jika profil tidak sesuai dengan spesifikasi profil ICC. " +
                "Meskipun sebagian kesalahan tidak",
                "berpotensi menyebabkan masalah dengan penggunaan wajar, Anda dianjurkan " +
                "untuk memperbaiki profil",
                "kontrol ColorSync, Anda harus menjalankan utilitas ini untuk " +
                "memperbaikinya.")), lines.toString());
    }

    /** Wikipedia at 100% and Visual Studio Code at 100%. The models read the 4 radio buttons of
     *  the first page as the Cyrillic letter О and an icon in a line of the second page as the
     *  Greek letter ς, each with a confidence under 0.9. */
    @Test
    void anIconReadAsALetterOfAnotherScriptIsNotAWord() throws IOException {
        Set<Character.UnicodeScript> otherScripts =
                Set.of(Character.UnicodeScript.CYRILLIC, Character.UnicodeScript.GREEK);
        for (String page : List.of("wikipedia", "vscode"))
            assertTrue(words(page, 1, OcrEngine.FAST)
                    .stream()
                    .noneMatch(word -> word.codePointCount(0, word.length()) == 1 &&
                                       otherScripts.contains(
                                               Character.UnicodeScript.of(word.codePointAt(0)))),
                    page);
    }

    /** A PDF of justified text at 200%. The model reads _ in some of its wide gaps. */
    @Test
    void aWideGapBetweenWordsIsASpace() throws IOException {
        for (OcrEngine engine : OcrEngine.values())
            assertTrue(words("justified", 1, engine).stream().noneMatch(word -> word.contains("_")),
                    engine.name());
    }

    /** LibreOffice Calc at 200%. The FAST model reads the lone 3 of a row number as a
     *  Cyrillic з. */
    @Test
    void aLoneDigitIsReadAsADigit() throws IOException {
        assertTrue(words("calc", 1, OcrEngine.FAST).containsAll(
                List.of("1", "2", "3", "4", "5", "6", "7", "8", "9", "10")));
    }

    /** An English line with a Russian and a Chinese word, drawn by Java in Dialog at 26 px. */
    @Test
    void aChineseWordInALatinLineIsReadInChinese() throws IOException {
        for (OcrEngine engine : OcrEngine.values())
            assertTrue(words("mixed-scripts", 1, engine).contains("深圳)."), engine.name());
    }

    @Test
    void aCyrillicWordInALatinLineIsReadInCyrillic() throws IOException {
        for (OcrEngine engine : OcrEngine.values())
            assertTrue(words("mixed-scripts", 1, engine).contains("Борис,"), engine.name());
    }

    /** The FAST Latin model reads l1.indexOf("IlO0_1|") as 11.index0f("Il00_1|"): its letters
     *  are sure on average, but not its weakest letter. */
    @Test
    void aWordWithAnUnsureLetterIsReadByTheAccurateLatinModelToo() throws IOException {
        assertTrue(words("code-dark-100", 1, OcrEngine.FAST).contains("l1.indexOf(\"IlO0_1|\")"));
    }

    /** An article at 100%. The FAST model reads a comma after the @ of the address and no colon
     *  after the hours, each with a confidence under 0.9. */
    @Test
    void aWordWithAnUnsureSignIsReadByTheAccurateLatinModelToo() throws IOException {
        assertTrue(words("article-dark-100", 1, OcrEngine.FAST).containsAll(
                List.of("support@example.com", "2026-11-25T08:46:00Z")));
    }

    /** GitHub at 100%. The FAST model is sure of a period between the digits of 233,882. */
    @Test
    void aSignBetweenTwoDigitsIsReadByTheAccurateLatinModelToo() throws IOException {
        assertTrue(words("github", 1, OcrEngine.FAST).contains("233,882"));
    }

    /** In Georgia at 100%, the line of the text detection model ends above the underscores. */
    @Test
    void anUnderscoreBelowItsLineIsKept() throws IOException {
        for (OcrEngine engine : OcrEngine.values())
            assertTrue(words("underscores", 1, engine).containsAll(
                    List.of("user_id", "order_items")), engine.name());
    }

    /** The data-block elements of blocks.html, in their order. */
    private static List<Rectangle> htmlBlocks() throws IOException {
        List<Rectangle> htmlBlocks = new ArrayList<>();
        for (String row : Files.readAllLines(
                visionDirectory.resolve("blocks-blocks.tsv"))) {
            String[] parts = row.split("\t");
            int x = Integer.parseInt(parts[0]), y = Integer.parseInt(parts[1]);
            htmlBlocks.add(new Rectangle(x, y, Integer.parseInt(parts[2]) - x,
                    Integer.parseInt(parts[3]) - y));
        }
        return htmlBlocks;
    }

    @Test
    void theBlocksOfAPageAreItsHtmlBlocksInOrder() throws IOException {
        List<Rectangle> htmlBlocks = htmlBlocks();
        List<Set<Integer>> htmlBlockIndexesOfBlocks = new ArrayList<>();
        for (TextBlock block : recognizer.recognize(
                List.of(capture(visionDirectory.resolve("blocks.png"), 2)), null,
                OcrEngine.ACCURATE).blocks()) {
            Set<Integer> htmlBlockIndexes = new TreeSet<>();
            for (List<Word> line : block.lines())
                for (Word word : line)
                    for (int htmlBlockIndex = 0; htmlBlockIndex < htmlBlocks.size();
                         htmlBlockIndex++)
                        if (htmlBlocks.get(htmlBlockIndex).contains(
                                word.rectangle().center().x(), word.rectangle().center().y()))
                            htmlBlockIndexes.add(htmlBlockIndex);
            if (!htmlBlockIndexes.isEmpty())
                htmlBlockIndexesOfBlocks.add(htmlBlockIndexes);
        }
        assertEquals(IntStream.range(0, htmlBlocks.size()).mapToObj(Set::of).toList(),
                htmlBlockIndexesOfBlocks);
    }

    @Test
    void fewerThan2PercentOfTheCharacterCentersOfThePagesAreOutsideTheirCharacter()
            throws IOException {
        int characterCount = 0, offCharacterCount = 0;
        for (String page : List.of("characters", "blocks")) {
            List<String[]> pageCharacters = Files.readAllLines(
                    visionDirectory.resolve(page + "-characters.tsv")).stream()
                                                 .map(row -> row.split("\t", -1))
                                                 .toList();
            DesktopCapture capture = capture(visionDirectory.resolve(page + ".png"), 2);
            for (TextBlock block :
                    recognizer.recognize(List.of(capture), null, OcrEngine.ACCURATE).blocks()) {
                for (List<Word> line : block.lines()) {
                    for (Word word : line) {
                        List<String[]> wordCharacters = new ArrayList<>();
                        for (String[] pageCharacter : pageCharacters)
                            if (word.rectangle().contains(
                                    (Integer.parseInt(pageCharacter[0]) +
                                     Integer.parseInt(pageCharacter[2])) / 2.0,
                                    (Integer.parseInt(pageCharacter[1]) +
                                     Integer.parseInt(pageCharacter[3])) / 2.0))
                                wordCharacters.add(pageCharacter);
                        wordCharacters.sort(
                                Comparator.comparingInt(wordCharacter -> Integer.parseInt(
                                        wordCharacter[0])));
                        if (!word.text().equals(String.join("", wordCharacters.stream()
                                .map(wordCharacter -> wordCharacter[4]).toList())) ||
                            wordCharacters.size() != word.characterRectangles().size())
                            continue;
                        for (int characterIndex = 0; characterIndex < wordCharacters.size();
                             characterIndex++) {
                            double centerX = word.characterRectangles()
                                                 .get(characterIndex).center().x();
                            String[] wordCharacter = wordCharacters.get(characterIndex);
                            characterCount++;
                            if (centerX < Integer.parseInt(wordCharacter[0]) ||
                                centerX >= Integer.parseInt(wordCharacter[2]))
                                offCharacterCount++;
                        }
                    }
                }
            }
        }
        assertTrue(offCharacterCount * 50 < characterCount,
                offCharacterCount + " of " + characterCount);
    }

    /** Scaled down as Vision does: by 2 for a screen at 300%, not for a screen at 100%. */
    static DesktopCapture capture(Path file, int downscale) throws IOException {
        BufferedImage source = ImageIO.read(file.toFile());
        int width = source.getWidth(), height = source.getHeight();
        int[] argb = source.getRGB(0, 0, width, height, null, 0, width);
        Rectangle rectangle = new Rectangle(0, 0, width, height);
        int scaledWidth = Math.ceilDiv(width, downscale);
        int scaledHeight = Math.ceilDiv(height, downscale);
        byte[] rgb = DesktopCapture.boxDownscaledRgb((x, bandWidth, fromY, toY, band) -> {
            for (int y = fromY, i = 0; y < toY; y++)
                for (int column = x; column < x + bandWidth; column++) {
                    int pixel = argb[y * width + column];
                    band[i++] = (byte) pixel;
                    band[i++] = (byte) (pixel >> 8);
                    band[i++] = (byte) (pixel >> 16);
                    band[i++] = (byte) (pixel >> 24);
                }
        }, rectangle, scaledWidth, scaledHeight);
        return new DesktopCapture(rectangle, rgb, scaledWidth, scaledHeight);
    }

}
