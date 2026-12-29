package mousemaster.ocr;

import mousemaster.ocr.TextRecognizer.Word;
import mousemaster.platform.DesktopCapture;
import mousemaster.screen.Rectangle;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextBlockTest {

    /** The background of a code span in a Markdown preview: close to the white page. */
    private static final Color codeBackgroundColor = new Color(0xF4, 0xF7, 0xF9);
    private final BufferedImage image = new BufferedImage(300, 300, BufferedImage.TYPE_INT_RGB);
    private final Graphics2D graphics = image.createGraphics();

    TextBlockTest() {
        fill(Color.WHITE, 0, 0, 300, 300);
    }

    @Test
    void wordsOfARowWithAGapOf4CharactersAtMostAreOneBlock() {
        assertEquals(List.of("aaa bbb", "ccc"), blockTexts(
                List.of(word("aaa", 0, 0), word("bbb", 70, 0), word("ccc", 141, 0))));
    }

    @Test
    void wordsOfTwoLinesWithAGapOfMoreThan2WordGapsAreTwoBlocks() {
        assertEquals(List.of("aa bb cc dd", "ee ff gg hh"), blockTexts(
                List.of(word("aa", 0, 0), word("bb", 30, 0), word("cc", 60, 0),
                        word("dd", 90, 0)),
                List.of(word("ee", 140, 0), word("ff", 170, 0), word("gg", 200, 0),
                        word("hh", 230, 0))));
    }

    @Test
    void aLineJoinsTheLineAboveItIfItIsNotTallerThan1Point5Times() {
        assertEquals(List.of("aaaa / bbbb", "CCCC / dddd"), blockTexts(
                List.of(word("aaaa", 0, 0)), List.of(word("bbbb", 0, 50)),
                List.of(new Word("CCCC", new Rectangle(0, 100, 80, 40), List.of())),
                List.of(word("dddd", 0, 170))));
    }

    @Test
    void wordsOnTwoBackgroundsAreTwoBlocks() {
        fill(Color.LIGHT_GRAY, 40, 0, 260, 300);
        assertEquals(List.of("aaa", "bbb"),
                blockTexts(List.of(word("aaa", 0, 0), word("bbb", 50, 0))));
    }

    /** Each pixel has its own color, as behind a blur. */
    @Test
    void wordsOnABlurAreOneBlockWhenTheInkOfOneTouchesItsEdges() {
        for (int y = 0; y < 300; y++)
            for (int x = 0; x < 300; x++)
                image.setRGB(x, y, (0xE8 + x % 16) << 16 | (0xE8 + y % 16) << 8 |
                                   0xE8 + (x / 16 + y / 16) % 16);
        for (int letterIndex = 0; letterIndex < 3; letterIndex++)
            fill(Color.BLACK, 52 + 10 * letterIndex, 9, 4, 22);
        assertEquals(List.of("aaa bbb"),
                blockTexts(List.of(word("aaa", 10, 10), word("bbb", 50, 10))));
    }

    @Test
    void aBorderBetweenTwoLinesMakesTwoBlocks() {
        fill(Color.BLACK, 0, 25, 300, 1);
        assertEquals(List.of("aaaa", "bbbb"),
                blockTexts(List.of(word("aaaa", 0, 0)), List.of(word("bbbb", 0, 30))));
    }

    @Test
    void aSpellingMarkRightUnderAWordIsNoBorder() {
        fill(Color.BLACK, 22, 4, 36, 16);
        fill(Color.RED, 20, 21, 40, 2);
        assertEquals(List.of("aaaa / bbbb"),
                blockTexts(List.of(word("aaaa", 20, 0)), List.of(word("bbbb", 20, 40))));
    }

    /** The edge of a field. */
    @Test
    void aLineAsWideAsAWordBelowItsPaddingIsABorder() {
        fill(Color.BLACK, 22, 4, 36, 16);
        fill(Color.GRAY, 20, 27, 40, 1);
        assertEquals(List.of("aaaa", "bbbb"),
                blockTexts(List.of(word("aaaa", 20, 0)), List.of(word("bbbb", 20, 40))));
    }

    /** The edge of a chip. */
    @Test
    void aLineRightUnderAWordThatGoesOnPastItIsABorder() {
        fill(Color.BLACK, 22, 4, 36, 16);
        fill(Color.GRAY, 14, 21, 52, 1);
        assertEquals(List.of("aaaa", "bbbb"),
                blockTexts(List.of(word("aaaa", 20, 0)), List.of(word("bbbb", 20, 40))));
    }

    /** The outline of a button. */
    @Test
    void theEdgeOfABoxRightAroundAWordIsABorder() {
        fill(Color.BLACK, 22, 14, 36, 16);
        graphics.setColor(Color.GRAY);
        graphics.drawRect(16, 7, 47, 25);
        assertEquals(List.of("aaaa", "bbbb"),
                blockTexts(List.of(word("aaaa", 20, 10)), List.of(word("bbbb", 20, 50))));
    }

    /** The bar of the current tab on the line under a tab bar. */
    @Test
    void aBarUnderAWordOnALineOfAnotherColorIsABorder() {
        fill(Color.BLACK, 22, 4, 36, 16);
        fill(Color.GRAY, 0, 21, 300, 1);
        fill(Color.BLUE, 20, 21, 40, 1);
        assertEquals(List.of("aaaa", "bbbb"),
                blockTexts(List.of(word("aaaa", 20, 0)), List.of(word("bbbb", 20, 40))));
    }

    @Test
    void aColumnBorderBetweenTwoLinesOfARowMakesTwoBlocks() {
        fill(Color.BLACK, 45, 0, 1, 300);
        assertEquals(List.of("aaa", "bbb"),
                blockTexts(List.of(word("aaa", 0, 0)), List.of(word("bbb", 50, 0))));
    }

    @Test
    void aHighlightedListItemJoinsTheItemsAboveAndBelowIt() {
        fill(Color.LIGHT_GRAY, 0, 25, 300, 30);
        assertEquals(List.of("aaa / bbb / ccc"), blockTexts(List.of(word("aaa", 0, 0)),
                List.of(word("bbb", 0, 30)), List.of(word("ccc", 0, 60))));
    }

    @Test
    void lineNumbersAreABlockOfTheirOwn() {
        assertEquals(List.of("1 / 2 / 3", "foo / bar / baz"), blockTexts(
                List.of(word("1", 0, 0), word("foo", 30, 0)),
                List.of(word("2", 0, 30), word("bar", 30, 30)),
                List.of(word("3", 0, 60), word("baz", 30, 60))));
    }

    @Test
    void inlineCodeOnItsOwnBackgroundIsInTheBlockOfItsParagraph() {
        fill(Color.LIGHT_GRAY, 46, 26, 48, 28);
        assertEquals(List.of("aaaa bbbb cccc / dddd code eeee / ffff gggg hhhh"), blockTexts(
                List.of(word("aaaa", 0, 0), word("bbbb", 50, 0), word("cccc", 100, 0)),
                List.of(word("dddd", 0, 30), word("code", 50, 30), word("eeee", 100, 30)),
                List.of(word("ffff", 0, 60), word("gggg", 50, 60), word("hhhh", 100, 60))));
    }

    /** The gap from dd to code is more than 2 word gaps. */
    @Test
    void theLinesOfARowThatEndAtAnInlineBoxAreOneBlock() {
        fill(codeBackgroundColor, 124, 34, 56, 32);
        assertEquals(List.of("aa bb cc dd code ee ff gg"), blockTexts(
                List.of(word("aa", 0, 40), word("bb", 30, 40), word("cc", 60, 40),
                        word("dd", 90, 40)),
                List.of(word("code", 134, 40), word("ee", 190, 40), word("ff", 220, 40),
                        word("gg", 250, 40))));
    }

    /** The recognizer reads the edges of the buttons as a ". */
    @Test
    void theTextsOfTwoButtonsSideBySideAreTwoBlocks() {
        Color buttonBorderColor = new Color(0xD0, 0xD7, 0xDE);
        for (int buttonX : new int[]{0, 70}) {
            graphics.setColor(buttonBorderColor);
            graphics.fillRoundRect(buttonX, 34, 60, 32, 10, 10);
            graphics.setColor(codeBackgroundColor);
            graphics.fillRoundRect(buttonX + 1, 35, 58, 30, 8, 8);
        }
        assertEquals(List.of("aaaa", "\" bbbb"), blockTexts(
                List.of(word("aaaa", 10, 36)),
                List.of(new Word("\"", new Rectangle(62, 34, 10, 32), List.of()),
                        word("bbbb", 80, 36))));
    }

    /** The recognizer reads the icon as an x. */
    @Test
    void anIconBetweenTwoLinesOfARowJoinsNeither() {
        fill(codeBackgroundColor, 130, 44, 14, 12);
        assertEquals(List.of("aa bb cc dd", "x", "ee ff gg hh"), blockTexts(
                List.of(word("aa", 0, 40), word("bb", 30, 40), word("cc", 60, 40),
                        word("dd", 90, 40)),
                List.of(new Word("x", new Rectangle(132, 46, 8, 8), List.of())),
                List.of(word("ee", 162, 40), word("ff", 192, 40), word("gg", 222, 40),
                        word("hh", 252, 40))));
    }

    @Test
    void theLinesOfARowOnAPanelAndBesideItAreTwoBlocks() {
        fill(codeBackgroundColor, 124, 0, 176, 300);
        assertEquals(List.of("aa bb cc dd", "code ee ff gg"), blockTexts(
                List.of(word("aa", 0, 40), word("bb", 30, 40), word("cc", 60, 40),
                        word("dd", 90, 40)),
                List.of(word("code", 134, 40), word("ee", 190, 40), word("ff", 220, 40),
                        word("gg", 250, 40))));
    }

    @Test
    void aColumnIsBeforeTheColumnOnItsRight() {
        assertEquals(List.of("abcdefghijklmnopqrstuvwxyz", "aaaa", "bbbb", "cccc / dddd / eeee"),
                blockTexts(List.of(word("eeee", 200, 180)), List.of(word("dddd", 200, 150)),
                        List.of(word("cccc", 200, 120)), List.of(word("bbbb", 0, 190)),
                        List.of(word("aaaa", 0, 120)),
                        List.of(word("abcdefghijklmnopqrstuvwxyz", 0, 0))));
    }

    @Test
    void blocksThatTheTextGoesAroundAreAfterTheText() {
        fill(Color.LIGHT_GRAY, 140, 26, 130, 34);
        assertEquals(List.of("abcdefghijklmnopqrstuvwxyz / aaaaaaaaaa / bbbbbbbbbb", "ccc", "ddd"),
                blockTexts(List.of(word("abcdefghijklmnopqrstuvwxyz", 0, 0)),
                        List.of(word("aaaaaaaaaa", 0, 30), word("ccc", 150, 34),
                                word("ddd", 230, 30)),
                        List.of(word("bbbbbbbbbb", 0, 60))));
    }

    @Test
    void theBlocksOfARowAreFromLeftToRightWhateverTheirTops() {
        assertEquals(List.of("aaa", "bbb", "ccc"), blockTexts(
                List.of(word("ccc", 200, 8)), List.of(word("bbb", 100, 0)),
                List.of(word("aaa", 0, 4))));
    }

    @Test
    void aWordAsTallAsTwoLinesDoesNotJoinThem() {
        assertEquals(List.of("@ aaa / bbb"), blockTexts(
                List.of(word("aaa", 40, 4)),
                List.of(new Word("@", new Rectangle(0, 0, 30, 40), List.of())),
                List.of(word("bbb", 40, 26))));
        assertEquals(List.of("aaa / @ bbb"), blockTexts(
                List.of(word("aaa", 40, 4)),
                List.of(new Word("@", new Rectangle(0, 10, 30, 40), List.of())),
                List.of(word("bbb", 40, 26))));
    }

    @Test
    void aWordIsInTheLineWhoseSpanHasItsCenter() {
        assertEquals(List.of("aaa (b) / ccc"), blockTexts(
                List.of(word("aaa", 0, 0)),
                List.of(new Word("(b)", new Rectangle(40, 8, 30, 20), List.of())),
                List.of(word("ccc", 0, 30))));
    }

    @Test
    void aWordIsDividedIntoItsCharactersAtTheGapsInItsInk() {
        fill(Color.BLACK, 0, 2, 18, 16);
        fill(Color.BLACK, 22, 2, 4, 16);
        fill(Color.BLACK, 30, 2, 4, 16);
        assertEquals(List.of(new Rectangle(0, 0, 20, 20), new Rectangle(20, 0, 8, 20),
                        new Rectangle(28, 0, 6, 20)),
                characterRectangles(new Word("mil", new Rectangle(0, 0, 34, 20), List.of())));
    }

    /** The gray middle of the n is a gap in its ink, wider than the white gap between P and e. */
    @Test
    void aGapWithInkIsJoinedBeforeAGapWithoutInk() {
        fill(Color.BLACK, 0, 2, 18, 16);
        fill(Color.BLACK, 19, 2, 9, 16);
        fill(Color.BLACK, 30, 2, 2, 16);
        fill(Color.GRAY, 32, 2, 2, 3);
        fill(Color.BLACK, 34, 2, 4, 16);
        assertEquals(List.of(new Rectangle(0, 0, 19, 20), new Rectangle(19, 0, 10, 20),
                        new Rectangle(29, 0, 9, 20)),
                characterRectangles(new Word("Pen", new Rectangle(0, 0, 38, 20), List.of())));
    }

    /** The key of a line in gray, and its value in black, with no space between them. */
    @Test
    void lettersOfTwoColorsAreDividedAtTheGapsBetweenThem() {
        fill(Color.GRAY, 0, 2, 6, 16);
        fill(Color.GRAY, 10, 2, 6, 16);
        fill(Color.BLACK, 20, 2, 6, 16);
        fill(Color.BLACK, 30, 2, 6, 16);
        assertEquals(List.of(new Rectangle(0, 0, 8, 20), new Rectangle(8, 0, 10, 20),
                        new Rectangle(18, 0, 10, 20), new Rectangle(28, 0, 8, 20)),
                characterRectangles(new Word("abcd", new Rectangle(0, 0, 36, 20), List.of())));
    }

    /** An i read with the width of an average letter, up to the ink of the words on each side. */
    @Test
    void aNarrowLetterHasTheRectangleOfItsInk() {
        fill(Color.BLACK, 0, 2, 47, 16);
        fill(Color.BLACK, 50, 2, 3, 16);
        fill(Color.BLACK, 57, 2, 40, 16);
        Word word = blockWord(new Word("i", new Rectangle(46, 0, 12, 20),
                List.of(new Rectangle(50, 0, 3, 20))));
        assertEquals(new Rectangle(50, 0, 3, 20), word.rectangle());
    }

    @Test
    void aLetterThatTouchesTheNextWordStaysInTheWord() {
        fill(Color.BLACK, 10, 2, 6, 16);
        fill(Color.BLACK, 20, 2, 40, 16);
        Rectangle wordRectangle = blockWord(new Word("ab", new Rectangle(10, 0, 18, 20),
                List.of(new Rectangle(10, 0, 6, 20), new Rectangle(20, 0, 6, 20)))).rectangle();
        assertTrue(wordRectangle.x() + wordRectangle.width() >= 26, wordRectangle.toString());
    }

    /** The faint edge of the next glyph, just after the word. */
    @Test
    void theFaintEdgeOfTheNextGlyphIsNoInkOfTheWord() {
        fill(Color.BLACK, 0, 2, 6, 16);
        fill(Color.BLACK, 8, 2, 6, 16);
        fill(Color.BLACK, 16, 2, 6, 16);
        fill(new Color(192, 192, 192), 26, 2, 1, 16);
        Word word = blockWord(new Word("abc", new Rectangle(0, 0, 26, 20), List.of()));
        assertEquals(new Rectangle(0, 0, 22, 20), word.rectangle());
        assertEquals(new Rectangle(15, 0, 7, 20), word.characterRectangles().getLast());
    }

    /**
     * An icon read as X_, then De: the model read _ in the background between the icon and the D,
     * and X at the edge of that background.
     */
    @Test
    void aCharacterReadInABackgroundGapHasTheGapAsItsCell() {
        fill(Color.BLACK, 0, 2, 3, 16);
        fill(Color.BLACK, 10, 2, 6, 16);
        fill(Color.BLACK, 18, 2, 5, 16);
        assertEquals(List.of(new Rectangle(0, 0, 3, 20), new Rectangle(3, 0, 7, 20),
                        new Rectangle(10, 0, 7, 20), new Rectangle(17, 0, 6, 20)),
                characterRectangles(new Word("X_De", new Rectangle(0, 0, 24, 20),
                        List.of(new Rectangle(2, 0, 2, 20), new Rectangle(6, 0, 1, 20),
                                new Rectangle(12, 0, 2, 20), new Rectangle(20, 0, 1, 20)))));
    }

    @Test
    void charactersWhoseInkTouchesDivideItInEqualParts() {
        fill(Color.BLACK, 0, 2, 36, 16);
        fill(Color.BLACK, 40, 2, 4, 16);
        assertEquals(List.of(new Rectangle(0, 0, 19, 20), new Rectangle(19, 0, 19, 20),
                        new Rectangle(38, 0, 6, 20)),
                characterRectangles(new Word("mmi", new Rectangle(0, 0, 44, 20), List.of())));
    }

    @Test
    void aWordReachesTheInkOfTheFirstAndLastCharactersThatItsRectangleCuts() {
        fill(Color.BLACK, 20, 2, 20, 16);
        fill(Color.BLACK, 44, 2, 6, 16);
        fill(Color.BLACK, 54, 2, 20, 16);
        Word word = blockWord(new Word("WiW", new Rectangle(30, 0, 34, 20), List.of()));
        assertEquals(new Rectangle(20, 0, 54, 20), word.rectangle());
        assertEquals(List.of(new Rectangle(20, 0, 22, 20), new Rectangle(42, 0, 10, 20),
                new Rectangle(52, 0, 22, 20)), word.characterRectangles());
    }

    @Test
    void wordsWhoseInkTouchesReachTheMiddleOfTheGapBetweenTheirRectangles() {
        fill(Color.BLACK, 0, 2, 44, 16);
        assertEquals(List.of(new Rectangle(0, 0, 22, 20), new Rectangle(22, 0, 22, 20)),
                TextBlock.blocks(List.of(List.of(word("ab", 0, 0), word("cd", 24, 0))),
                                 capture())
                         .getFirst().lines().getFirst().stream().map(Word::rectangle).toList());
    }

    /** 149 pixels are 75 at half the resolution, and 149 * (75.0 / 149) is more than 75. */
    @Test
    void aWordCanEndAtTheLastPixelOfTheCapture() {
        DesktopCapture capture = new DesktopCapture(new Rectangle(0, 0, 149, 149),
                new byte[75 * 75 * DesktopCapture.bytesPerPixel], 75, 75);
        Word word = new Word("a", capture.desktopRectangle(55, 55, 75, 75), List.of());
        assertEquals(word.rectangle(), TextBlock.blocks(List.of(List.of(word)), capture)
                                                .getFirst().lines().getFirst().getFirst()
                                                .rectangle());
    }

    /** A faint gray column is blank, and a column with one dark pixel in its last row is not. */
    @Test
    void aColumnIsBlankWhenAllItsPixelsHaveTheBackgroundColor() {
        fill(Color.BLACK, 2, 5, 2, 10);
        fill(new Color(0xF0, 0xF0, 0xF0), 6, 5, 1, 10);
        fill(new Color(0xC0, 0xC0, 0xC0), 8, 5, 1, 10);
        fill(Color.BLACK, 12, 19, 1, 1);
        assertArrayEquals(new boolean[]{true, true, false, false, true, true, true, true, false,
                        true, true, true, false, true},
                TextBlock.blankColumns(capture(), new Rectangle(0, 0, 14, 20)));
    }

    @Test
    void theColumnsStartAtTheLeftOfTheRectangle() {
        fill(Color.BLACK, 9, 4, 1, 4);
        assertArrayEquals(new boolean[]{true, false, true},
                TextBlock.blankColumns(capture(), new Rectangle(8, 2, 3, 10)));
    }

    private void fill(Color color, int x, int y, int width, int height) {
        graphics.setColor(color);
        graphics.fillRect(x, y, width, height);
    }

    private static Word word(String text, int x, int y) {
        return new Word(text, new Rectangle(x, y, 10 * text.length(), 20), List.of());
    }

    private List<Rectangle> characterRectangles(Word word) {
        return blockWord(word).characterRectangles();
    }

    private Word blockWord(Word word) {
        return TextBlock.blocks(List.of(List.of(word)), capture())
                        .getFirst().lines().getFirst().getFirst();
    }

    private DesktopCapture capture() {
        byte[] rgb = new byte[image.getWidth() * image.getHeight() * 3];
        for (int y = 0, i = 0; y < image.getHeight(); y++)
            for (int x = 0; x < image.getWidth(); x++) {
                int pixel = image.getRGB(x, y);
                rgb[i++] = (byte) (pixel >> 16);
                rgb[i++] = (byte) (pixel >> 8);
                rgb[i++] = (byte) pixel;
            }
        return new DesktopCapture(new Rectangle(0, 0, image.getWidth(), image.getHeight()), rgb,
                image.getWidth(), image.getHeight());
    }

    @SafeVarargs
    private List<String> blockTexts(List<Word>... ocrLines) {
        List<String> blockTexts = new ArrayList<>();
        for (TextBlock block : TextBlock.blocks(List.of(ocrLines), capture()))
            blockTexts.add(String.join(" / ", block.lines()
                                                           .stream()
                                                           .map(line -> String.join(" ",
                                                                   line.stream()
                                                                       .map(Word::text)
                                                                       .toList()))
                                                           .toList()));
        return blockTexts;
    }

}
