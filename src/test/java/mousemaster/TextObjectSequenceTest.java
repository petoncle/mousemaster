package mousemaster;

import mousemaster.ocr.TextBlock;
import mousemaster.screen.Point;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The text objects of the visual modes of the vim mode, from a character of fixed lines of text.
 * The expected texts are the registers of vim 9.2 after y. vim has no il, al, ic and ac.
 */
class TextObjectSequenceTest {

    private static final List<String> page = List.of(
            "The quick brown fox. It jumps over the dog! A cat sleeps.",
            "Second line of the first paragraph.",
            "",
            "Next paragraph starts here.",
            "",
            "",
            "Last paragraph here.");
    private static final String firstParagraph =
            "The quick brown fox. It jumps over the dog! A cat sleeps.\n" +
            "Second line of the first paragraph.\n";
    private static final List<String> pairs = List.of(
            "Call f(a, g(b, c), \"x y\") and [1, 2] or {k: v} <p>",
            "say \"hello world\" and 'it is' then `code here` <b>bold <i>it</i> text</b> end",
            "note \"a \\\"b\\\" c\" </q> 'end'");
    /** us-qwerty: the keys that type (, ), {, <, > and " with Shift. */
    private static final String openingParenthesis = "+leftshift 9 -leftshift";
    private static final String closingParenthesis = "+leftshift 0 -leftshift";
    private static final String openingBrace = "+leftshift [ -leftshift";
    private static final String lessThan = "+leftshift , -leftshift";
    private static final String greaterThan = "+leftshift . -leftshift";
    private static final String doubleQuote = "+leftshift ' -leftshift";
    private static final List<String> code = List.of(
            "if (a) {",
            "    call(b);",
            "}");

    @Test
    void iwTakesTheWordAndAwTheBlankAfterIt() throws IOException {
        assertEquals("quick", copied(page, 0, 5, "v i w"));
        assertEquals("quick ", copied(page, 0, 5, "v a w"));
        assertEquals("quick", copied(page, 0, 5, "v i +leftshift w -leftshift"));
        assertEquals("fox. ", copied(page, 0, 18, "v a +leftshift w -leftshift"));
    }

    @Test
    void awTakesTheBlankBeforeAWordThatNoBlankFollows() throws IOException {
        assertEquals(" fox", copied(page, 0, 18, "v a w"));
    }

    @Test
    void onABlankIwTakesTheBlankAndAwTheWordAfterIt() throws IOException {
        assertEquals(" ", copied(page, 0, 9, "v i w"));
        assertEquals(" brown", copied(page, 0, 9, "v a w"));
    }

    /** The range of one character cannot show that an object made it: v and viw are alike. */
    @Test
    void theSameObjectAgainKeepsAnObjectOfOneCharacter() throws IOException {
        assertEquals(" ", copied(page, 0, 9, "v i w i w"));
        assertEquals(" brown", copied(page, 0, 9, "v 2 i w"));
    }

    @Test
    void theSameObjectAgainOrACountTakesTheNextObjectsWithTheBlankAsOne() throws IOException {
        assertEquals("quick ", copied(page, 0, 5, "v i w i w"));
        assertEquals("quick brown", copied(page, 0, 5, "v 3 i w"));
        assertEquals("quick brown ", copied(page, 0, 5, "v 2 a w"));
        assertEquals("quick brown ", copied(page, 0, 5, "v a w a w"));
    }

    @Test
    void theKeyAfterTheObjectIsAMotionAndTheCountIsUsed() throws IOException {
        assertEquals("quick b", copied(page, 0, 5, "v i w w"));
        assertEquals("quick brown ", copied(page, 0, 5, "v 3 i w l"));
        assertEquals("a, g(b, c), \"x y\")",
                copied(pairs, 0, 11, "v 2 i " + openingParenthesis + " l"));
        assertEquals("\"hello world\" ", copied(pairs, 1, 6, "v 2 i " + doubleQuote + " l"));
        assertEquals("bold <i>it</i> text<", copied(pairs, 1, 58, "v 2 i t l"));
    }

    @Test
    void aWiderRangeGrowsAtTheTarget() throws IOException {
        assertEquals("uick", copied(page, 0, 5, "v l l i w"));
        assertEquals("quic", copied(page, 0, 7, "v h h i w"));
    }

    @Test
    void isTakesTheSentenceAndAsTheBlankNextToIt() throws IOException {
        assertEquals("It jumps over the dog!", copied(page, 0, 21, "v i s"));
        assertEquals("It jumps over the dog! ", copied(page, 0, 21, "v a s"));
        assertEquals(" A cat sleeps.", copied(page, 0, 49, "v a s"));
        assertEquals("It jumps over the dog! ", copied(page, 0, 21, "v i s i s"));
        assertEquals("It jumps over the dog! A cat sleeps.", copied(page, 0, 21, "v a s a s"));
    }

    @Test
    void ipAndApTakeFullLines() throws IOException {
        MousemasterHarness harness = open(page, 0, 5);
        harness.keys("v i p");
        assertEquals("vim-visual-line-mode", harness.modeName());
        harness.keys("y");
        assertEquals(firstParagraph, harness.clipboardText());
        assertEquals(firstParagraph + "\n", copied(page, 0, 5, "v a p"));
        assertEquals(firstParagraph + "\n", copied(page, 0, 5, "v i p i p"));
        assertEquals(firstParagraph + "\nNext paragraph starts here.\n",
                copied(page, 0, 5, "v 3 i p"));
        assertEquals(firstParagraph + "\nNext paragraph starts here.\n\n\n",
                copied(page, 0, 5, "v a p a p"));
        assertEquals("Next paragraph starts here.\n\n\n", copied(page, 3, 2, "v i p i p"));
        assertEquals(firstParagraph, copied(page, 1, 5, "v l l i p"));
    }

    @Test
    void onAnEmptyLineIpTakesTheGapAndApTheParagraphAfterIt() throws IOException {
        assertEquals("\n", copied(page, 2, 0, "v i p"));
        assertEquals("\nNext paragraph starts here.\n", copied(page, 2, 0, "v a p"));
        assertEquals("\n\n", copied(page, 4, 0, "v i p"));
    }

    @Test
    void apTakesTheGapBeforeTheLastParagraph() throws IOException {
        assertEquals("Next paragraph starts here.\n\n\n", copied(page, 3, 2, "v a p"));
        assertEquals("\n\nLast paragraph here.\n", copied(page, 6, 2, "v a p"));
    }

    /** vim keeps the characters of v when ip grows a range: the selection here has full lines. */
    @Test
    void ipGrowsARangeOfTwoLinesFromTheEndOfTheLineOfTheTarget() throws IOException {
        assertEquals(firstParagraph + "\n", copied(page, 0, 5, "v j i p"));
        MousemasterHarness harness = open(page, 1, 5);
        harness.keys("v k i p");
        assertEquals(new Point(5, 10), harness.target());
    }

    @Test
    void anObjectOfCharactersTurnsAVLineOrACtrlVSelectionIntoCharacters() throws IOException {
        MousemasterHarness harness = open(page, 0, 5);
        harness.keys("+leftshift v -leftshift i w");
        assertEquals("vim-visual-mode", harness.modeName());
        harness.keys("y");
        assertEquals("quick", harness.clipboardText());
        harness = open(page, 0, 5);
        harness.keys("+leftctrl v -leftctrl a w");
        assertEquals("vim-visual-mode", harness.modeName());
        harness.keys("y");
        assertEquals("quick ", harness.clipboardText());
        harness = open(page, 0, 5);
        harness.keys("+leftshift v -leftshift i l");
        assertEquals("vim-visual-mode", harness.modeName());
    }

    /** The page has no parentheses. */
    @Test
    void withNoSuchObjectTheSelectionKeepsItsKind() throws IOException {
        MousemasterHarness harness = open(page, 0, 5);
        harness.keys("+leftshift v -leftshift i " + openingParenthesis);
        assertEquals("vim-visual-line-mode", harness.modeName());
        harness.keys("y");
        assertEquals(page.getFirst() + "\n", harness.clipboardText());
    }

    @Test
    void ilTakesTheLineWithoutItsIndentationAndAlItsFullLine() throws IOException {
        assertEquals("call(b);", copied(code, 1, 5, "v i l"));
        MousemasterHarness harness = open(code, 1, 5);
        harness.keys("v a l");
        assertEquals("vim-visual-line-mode", harness.modeName());
        harness.keys("y");
        assertEquals("    call(b);\n", harness.clipboardText());
        assertEquals("call(b);\n}", copied(code, 1, 5, "v i l i l"));
    }

    @Test
    void icTakesTheBlockAndTheSameKeyAgainTheNextBlock() throws IOException {
        List<TextBlock> blocks = List.of(MousemasterHarness.block(0, 0, "left one", "left two"),
                MousemasterHarness.block(400, 0, "right one", "right two"));
        MousemasterHarness harness = openBlocks(blocks, 25, 10);
        harness.keys("v i c");
        assertEquals("vim-visual-line-mode", harness.modeName());
        harness.keys("y");
        assertEquals("left one\nleft two\n", harness.clipboardText());
        harness = openBlocks(blocks, 25, 10);
        harness.keys("v a c y");
        assertEquals("left one\nleft two\n", harness.clipboardText());
        harness = openBlocks(blocks, 25, 30);
        harness.keys("v l l i c y");
        assertEquals("left one\nleft two\n", harness.clipboardText());
        harness = openBlocks(blocks, 5, 10);
        harness.keys("v +leftctrl w -leftctrl l i t y");
        assertEquals("left one\nleft two\nr", harness.clipboardText());
        harness = openBlocks(blocks, 25, 10);
        harness.keys("v i c i c y");
        assertEquals("left one\nleft two\nright one\nright two\n", harness.clipboardText());
        harness = openBlocks(blocks, 25, 10);
        harness.keys("v i p y");
        assertEquals("left one\nleft two\n", harness.clipboardText());
    }

    @Test
    void iParenthesisTakesTheTextInTheNearestPairAndAParenthesisThePairToo()
            throws IOException {
        assertEquals("b, c", copied(pairs, 0, 11, "v i " + openingParenthesis));
        assertEquals("b, c", copied(pairs, 0, 16, "v i " + closingParenthesis));
        assertEquals("b, c", copied(pairs, 0, 12, "v i b"));
        assertEquals("(b, c)", copied(pairs, 0, 11, "v a " + openingParenthesis));
        assertEquals("b, c", copied(pairs, 0, 12, "v l l i " + openingParenthesis));
    }

    @Test
    void theSameKeyAgainOrACountTakesThePairAroundIt() throws IOException {
        String outerText = "a, g(b, c), \"x y\"";
        assertEquals(outerText, copied(pairs, 0, 11,
                "v i " + openingParenthesis + " i " + openingParenthesis));
        assertEquals(outerText, copied(pairs, 0, 11, "v 2 i " + openingParenthesis));
        assertEquals("(" + outerText + ")", copied(pairs, 0, 11,
                "v a " + openingParenthesis + " a " + openingParenthesis));
        assertEquals("(b, c)", copied(pairs, 0, 11,
                "v i " + openingParenthesis + " a " + openingParenthesis));
    }

    /** vim 9.2 takes the next pair of the line. */
    @Test
    void outOfAPairTheObjectIsTheNextPairOfTheLine() throws IOException {
        assertEquals("a, g(b, c), \"x y\"", copied(pairs, 0, 1, "v i " + openingParenthesis));
    }

    @Test
    void squareBracketsBracesAndAngleBracketsHaveTheirObjects() throws IOException {
        assertEquals("1, 2", copied(pairs, 0, 31, "v i ["));
        assertEquals("k: v", copied(pairs, 0, 41, "v i " + openingBrace));
        assertEquals("k: v", copied(pairs, 0, 41, "v i +leftshift b -leftshift"));
        assertEquals("p", copied(pairs, 0, 49, "v i " + lessThan));
        assertEquals("<p>", copied(pairs, 0, 48, "v a " + greaterThan));
    }

    @Test
    void quotesTakeTheTextBetweenTwoQuotesOfTheLine() throws IOException {
        assertEquals("hello world", copied(pairs, 1, 6, "v i " + doubleQuote));
        assertEquals("hello world", copied(pairs, 1, 16, "v i " + doubleQuote));
        assertEquals("hello world", copied(pairs, 1, 0, "v i " + doubleQuote));
        assertEquals("\"hello world\" ", copied(pairs, 1, 6, "v a " + doubleQuote));
        assertEquals("\"hello world\"",
                copied(pairs, 1, 6, "v i " + doubleQuote + " i " + doubleQuote));
        assertEquals("\"hello world\"", copied(pairs, 1, 6, "v 2 i " + doubleQuote));
        assertEquals("it is", copied(pairs, 1, 24, "v i '"));
        assertEquals("'it is' ", copied(pairs, 1, 24, "v a '"));
        assertEquals("code here", copied(pairs, 1, 37, "v i `"));
        assertEquals("`code here` ", copied(pairs, 1, 37, "v a `"));
        assertEquals("a \\\"b\\\" c", copied(pairs, 2, 6, "v i " + doubleQuote));
        assertEquals(" 'end'", copied(pairs, 2, 24, "v a '"));
    }

    @Test
    void itTakesTheTextBetweenATagAndItsEndTagAndAtTheTagsToo() throws IOException {
        assertEquals("it", copied(pairs, 1, 58, "v i t"));
        assertEquals("<i>it</i>", copied(pairs, 1, 58, "v a t"));
        assertEquals("bold <i>it</i> text", copied(pairs, 1, 49, "v i t"));
    }

    @Test
    void theSameKeyAgainTakesTheTagsThenTheTextOfThePairAround() throws IOException {
        assertEquals("<i>it</i>", copied(pairs, 1, 58, "v i t i t"));
        assertEquals("bold <i>it</i> text", copied(pairs, 1, 58, "v i t i t i t"));
        assertEquals("bold <i>it</i> text", copied(pairs, 1, 58, "v a t i t"));
    }

    @Test
    void aCountTakesTheTagPairThatManyTimesAround() throws IOException {
        assertEquals("bold <i>it</i> text", copied(pairs, 1, 58, "v 2 i t"));
        assertEquals("<b>bold <i>it</i> text</b>", copied(pairs, 1, 58, "v 2 a t"));
    }

    /** A tag with no end tag, as <p>, or an end tag with no tag, as </q>, is in no pair. */
    @Test
    void outOfATagPairItKeepsTheRange() throws IOException {
        assertEquals("s", copied(pairs, 1, 0, "v i t"));
        assertEquals("p", copied(pairs, 0, 48, "v i t"));
        assertEquals("o", copied(pairs, 2, 1, "v i t"));
    }

    private static String copied(List<String> lines, int lineIndex, int characterIndex,
                                 String keys) throws IOException {
        MousemasterHarness harness = open(lines, lineIndex, characterIndex);
        harness.keys(keys + " y");
        return harness.clipboardText();
    }

    private static MousemasterHarness open(List<String> lines, int lineIndex,
                                           int characterIndex) throws IOException {
        return openBlocks(List.of(MousemasterHarness.block(0, 0, lines.toArray(String[]::new))),
                MousemasterHarness.columnWidth * characterIndex +
                MousemasterHarness.columnWidth / 2,
                MousemasterHarness.lineHeight * lineIndex +
                MousemasterHarness.lineHeight / 2);
    }

    private static MousemasterHarness openBlocks(List<TextBlock> blocks, int x, int y)
            throws IOException {
        MousemasterHarness harness =
                new MousemasterHarness(Path.of("src/test/resources/vim-only.properties"), blocks);
        harness.moveMouse(x, y);
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl");
        return harness;
    }

}
