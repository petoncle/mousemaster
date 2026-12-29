package mousemaster;

import mousemaster.screen.Point;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The operators of the vim mode, y and gs, from a character of fixed lines of text. The expected
 * texts are the registers of vim 9.2 after the same keys, and the expected places its cursor.
 */
class OperatorSequenceTest {

    private static final List<String> prose = List.of(
            "The quick brown fox jumps over the lazy dog.",
            "It was the best of times, it was the worst",
            "of times.",
            "A short line sits between two long lines here.");
    private static final List<String> code = List.of(
            "total = sum(a, b) + foo_bar.baz();",
            "if (total > 10) return;");
    private static final List<String> paragraphs = List.of(
            "aaa bbb", "ccc ddd", "", "eee fff", "ggg hhh", "iii jjj", "", "kkk");
    private static final String shiftV = "+leftshift v -leftshift";

    @Test
    void theStatusKeepsTheOperatorWhileACharacterSearchWaits() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("y f");
        assertEquals("<table cellpadding=3><tr><td>yf</table>", statusText(harness));
        harness.keys("esc g s +leftshift t -leftshift");
        assertEquals("<table cellpadding=3><tr><td>gsT</table>", statusText(harness));
    }

    private static String statusText(MousemasterHarness harness) {
        return harness.drawnIndicator().layerByName().get("status-indicator").text();
    }

    @Test
    void ywCopiesToTheNextWordWithoutItsFirstLetter() throws IOException {
        assertEquals("quick ", copied(prose, 0, 4, "y w"));
        assertEquals("ick ", copied(prose, 0, 6, "y w"));
    }

    /** The next word is on the next line: the copy ends at the end of the line. */
    @Test
    void ywOnTheLastWordOfALineCopiesNoLineBreak() throws IOException {
        assertEquals("rst", copied(prose, 1, 39, "y w"));
    }

    @Test
    void anInclusiveMotionCopiesItsLastCharacter() throws IOException {
        assertEquals("quick", copied(prose, 0, 4, "y e"));
        assertEquals("quick brown fox jumps over the lazy dog.",
                copied(prose, 0, 4, "y +leftshift 4 -leftshift"));
        assertEquals("(a, b)", copied(code, 0, 11, "y +leftshift 5 -leftshift"));
    }

    @Test
    void aMotionBackCopiesAndTheTargetGoesToTheStartOfTheCopy() throws IOException {
        MousemasterHarness harness = open(prose, 0, 6);
        harness.keys("y b");
        assertEquals("qu", harness.clipboardText());
        assertEquals(middle(0, 4), harness.target());
        harness = open(prose, 0, 6);
        harness.keys("y 0");
        assertEquals("The qu", harness.clipboardText());
        assertEquals(middle(0, 0), harness.target());
    }

    @Test
    void aTextObjectIsTheMotion() throws IOException {
        MousemasterHarness harness = open(prose, 0, 6);
        harness.keys("y i w");
        assertEquals("quick", harness.clipboardText());
        assertEquals(middle(0, 4), harness.target());
        assertEquals("quick ", copied(prose, 0, 6, "y a w"));
        assertEquals("a, b", copied(code, 0, 14, "y i +leftshift 9 -leftshift"));
        assertEquals("(a, b)", copied(code, 0, 14, "y a +leftshift 9 -leftshift"));
    }

    /** The target keeps its column: yy and yj do not move it, and yk goes up only. */
    @Test
    void yyYAndALineMotionCopyFullLines() throws IOException {
        MousemasterHarness harness = open(prose, 1, 4);
        harness.keys("y y");
        assertEquals(prose.get(1) + "\n", harness.clipboardText());
        assertEquals(middle(1, 4), harness.target());
        assertEquals(prose.get(1) + "\n", copied(prose, 1, 4, "+leftshift y -leftshift"));
        assertEquals(prose.get(0) + "\n" + prose.get(1) + "\n", copied(prose, 0, 4, "y j"));
        harness = open(prose, 1, 4);
        harness.keys("y k");
        assertEquals(prose.get(0) + "\n" + prose.get(1) + "\n", harness.clipboardText());
        assertEquals(middle(0, 4), harness.target());
    }

    @Test
    void ggAndGCopyFullLines() throws IOException {
        MousemasterHarness harness = open(prose, 1, 4);
        harness.keys("y g g");
        assertEquals(prose.get(0) + "\n" + prose.get(1) + "\n", harness.clipboardText());
        assertEquals(middle(0, 0), harness.target());
        harness = open(prose, 2, 2);
        harness.keys("y +leftshift g -leftshift");
        assertEquals(prose.get(2) + "\n" + prose.get(3) + "\n", harness.clipboardText());
        assertEquals(middle(2, 2), harness.target());
    }

    /** A count before y and a count before the motion multiply. */
    @Test
    void aCountBeforeYOrBeforeTheMotionCopiesMore() throws IOException {
        assertEquals(String.join("\n", prose.subList(0, 3)) + "\n",
                copied(prose, 0, 4, "3 y y"));
        assertEquals(String.join("\n", prose.subList(0, 3)) + "\n",
                copied(prose, 0, 4, "3 +leftshift y -leftshift"));
        assertEquals("quick brown fox ", copied(prose, 0, 4, "y 3 w"));
        assertEquals("The quick brown fox jumps over ", copied(prose, 0, 0, "2 y 3 w"));
    }

    /**
     * vim 9.2 copies nothing: the motion fails, and the operator ends while iscommandfailed is
     * pressed, from the command to the release of its key.
     */
    @Test
    void aMotionThatFailsCopiesNothingAndEndsTheOperator() throws IOException {
        assertCopiesNothing(prose, 3, 4, "y +j wait-50 -j");
        assertCopiesNothing(prose, 1, 0, "y +h wait-50 -h");
    }

    /** l takes the character at the target, also the last character of a line. */
    @Test
    void ylCopiesTheCharacterAtTheTarget() throws IOException {
        assertEquals("q", copied(prose, 0, 4, "y l"));
        assertEquals(".", copied(prose, 2, 8, "y l"));
    }

    @Test
    void vVAfterYChangeTheKindOfTheMotion() throws IOException {
        assertEquals(prose.get(0).substring(4) + "\nIt w", copied(prose, 0, 4, "y v j"));
        assertEquals(prose.get(0) + "\n", copied(prose, 0, 4, "y " + shiftV + " w"));
        assertEquals("quic", copied(prose, 0, 4, "y v e"));
        assertEquals("quick b", copied(prose, 0, 4, "y v w"));
    }

    @Test
    void aSearchIsAnExclusiveMotion() throws IOException {
        assertEquals(prose.get(0).substring(4) + "\nIt was the best of ",
                copied(prose, 0, 4, "y / t i m e s enter"));
    }

    @Test
    void yNCopiesToTheNextMatch() throws IOException {
        MousemasterHarness harness = open(prose, 0, 0);
        harness.keys("/ t h e enter g g 0 y n");
        assertEquals("The quick brown fox jumps over ", harness.clipboardText());
    }

    @Test
    void fAndTTakeTheirCharacterAndShiftFAndShiftTDoNot() throws IOException {
        assertEquals("quick bro", copied(prose, 0, 4, "y f o"));
        assertEquals("quick br", copied(prose, 0, 4, "y t o"));
        MousemasterHarness harness = open(prose, 0, 8);
        harness.keys("y +leftshift f -leftshift q");
        assertEquals("quic", harness.clipboardText());
        assertEquals(middle(0, 4), harness.target());
        harness = open(prose, 0, 8);
        harness.keys("y +leftshift t -leftshift q");
        assertEquals("uic", harness.clipboardText());
        assertEquals(middle(0, 5), harness.target());
    }

    @Test
    void aSubModeThatFindsNothingEndsTheOperator() throws IOException {
        assertCopiesNothing(prose, 0, 4, "y f +7 wait-50 -7");
        assertCopiesNothing(prose, 0, 4, "y / z z z enter");
        assertCopiesNothing(prose, 0, 4, "y / t esc");
    }

    @Test
    void theOperatorWorksAgainAfterACanceledSubMode() throws IOException {
        for (String keys : List.of("y / t esc", "y / backspace", "y / z z z enter", "y s t esc",
                "y f esc")) {
            MousemasterHarness harness = open(prose, 0, 4);
            harness.keys(keys + " wait-100 y w");
            assertEquals("quick ", harness.clipboardText(), keys);
        }
    }

    @Test
    void theChipOfASubModeSaysThatTheOperatorWaits() throws IOException {
        for (String keys : List.of("/", "s", "f")) {
            MousemasterHarness harness = open(prose, 0, 4);
            harness.keys(keys);
            assertFalse(chipText(harness).contains("PENDING"), keys);
            harness = open(prose, 0, 4);
            harness.keys("y " + keys);
            assertTrue(chipText(harness).contains("PENDING"), keys);
        }
    }

    private static String chipText(MousemasterHarness harness) {
        return harness.drawnIndicator().layerByName().get("mode-indicator").text();
    }

    /** From the first character of a line, the paragraph motions take full lines. */
    @Test
    void theParagraphMotionsTakeFullLinesFromALineStart() throws IOException {
        String closingBrace = "+leftshift ] -leftshift";
        String openingBrace = "+leftshift [ -leftshift";
        assertEquals("aaa bbb\nccc ddd\n", copied(paragraphs, 0, 0, "y " + closingBrace));
        assertEquals("a bbb\nccc ddd", copied(paragraphs, 0, 2, "y " + closingBrace));
        MousemasterHarness harness = open(paragraphs, 5, 0);
        harness.keys("y " + openingBrace);
        assertEquals("\neee fff\nggg hhh\n", harness.clipboardText());
        assertEquals(middle(2, 0), harness.target());
        assertEquals("\neee fff\nggg hhh\nii", copied(paragraphs, 5, 2, "y " + openingBrace));
    }

    /** The label of qu is a: the jump is an exclusive motion. */
    @Test
    void aJumpIsAnExclusiveMotion() throws IOException {
        assertEquals("The ", copied(prose, 0, 0, "y s q u a"));
    }

    @Test
    void escapeEndsTheOperator() throws IOException {
        MousemasterHarness harness = open(prose, 0, 4);
        harness.keys("y esc");
        assertEquals("vim-mode", harness.modeName());
        harness.keys("y l");
        assertEquals("q", harness.clipboardText());
    }

    /** j moves the target and not the mouse: the mouse does not go down a line and back. */
    @Test
    void theMouseStaysWhileYWaits() throws IOException {
        MousemasterHarness harness = open(prose, 0, 4);
        harness.mousePoints().clear();
        harness.keys("y j wait-100");
        assertEquals(prose.get(0) + "\n" + prose.get(1) + "\n", harness.clipboardText());
        for (Point mousePoint : harness.mousePoints())
            assertEquals(middle(0, 4), mousePoint);
    }

    /** q starts at pixel 40, and k ends at pixel 89. */
    @Test
    void gsDragsTheMouseAcrossTheTextOfTheMotion() throws IOException {
        MousemasterHarness harness = open(prose, 0, 4);
        harness.keys("g s e wait-300");
        assertEquals(List.of(new Point(40, 10), new Point(89, 10)), harness.leftButtonPoints());
        assertEquals("idle-mode", harness.modeName());
    }

    @Test
    void gsWaitsBetweenThePressTheMoveAndTheRelease() throws IOException {
        MousemasterHarness harness = open(prose, 0, 4);
        harness.keys("g s e wait-30");
        assertEquals(List.of(new Point(40, 10)), harness.leftButtonPoints());
        assertEquals(new Point(40, 10), harness.mouse());
        harness.keys("wait-100");
        assertEquals(new Point(89, 10), harness.mouse());
        assertEquals(List.of(new Point(40, 10)), harness.leftButtonPoints());
        harness.keys("wait-100");
        assertEquals(List.of(new Point(40, 10), new Point(89, 10)), harness.leftButtonPoints());
    }

    /** w is exclusive: the drag ends at the right edge of the blank, not of the b. */
    @Test
    void gsDragsAcrossAnExclusiveMotionWithoutItsLastCharacter() throws IOException {
        MousemasterHarness harness = open(prose, 0, 4);
        harness.keys("g s w wait-300");
        assertEquals(List.of(new Point(40, 10), new Point(99, 10)), harness.leftButtonPoints());
    }

    /** zm: the mouse follows the target, but not while gs waits, so the range stays. */
    @Test
    void gsDragsAcrossAnExclusiveMotionWhileTheMouseFollowsTheTarget() throws IOException {
        MousemasterHarness harness = open(prose, 0, 4);
        harness.keys("z m wait-100 g s w wait-300");
        assertEquals(List.of(new Point(40, 10), new Point(99, 10)), harness.leftButtonPoints());
    }

    /** As in vim: Escape after the i of a text object ends y and its count. */
    @Test
    void escapeAfterAPrefixKeyEndsTheOperatorAndItsCount() throws IOException {
        MousemasterHarness harness = open(prose, 0, 4);
        harness.setClipboardText("clipboard");
        harness.keys("y 3 i esc wait-100");
        assertEquals("vim-mode", harness.modeName());
        harness.keys("y l wait-100");
        assertEquals("q", harness.clipboardText());
    }

    private static void assertCopiesNothing(List<String> lines, int lineIndex, int characterIndex,
                                            String keys) throws IOException {
        MousemasterHarness harness = open(lines, lineIndex, characterIndex);
        harness.setClipboardText("clipboard");
        harness.keys(keys + " wait-100");
        assertEquals("clipboard", harness.clipboardText(), keys);
        assertEquals("vim-mode", harness.modeName(), keys);
    }

    private static String copied(List<String> lines, int lineIndex, int characterIndex,
                                 String keys) throws IOException {
        MousemasterHarness harness = open(lines, lineIndex, characterIndex);
        harness.keys(keys);
        assertEquals("vim-mode", harness.modeName(), keys);
        return harness.clipboardText();
    }

    private static Point middle(int lineIndex, int characterIndex) {
        return new Point(MousemasterHarness.columnWidth * characterIndex +
                         MousemasterHarness.columnWidth / 2,
                MousemasterHarness.lineHeight * lineIndex + MousemasterHarness.lineHeight / 2);
    }

    private static MousemasterHarness open(List<String> lines, int lineIndex,
                                           int characterIndex) throws IOException {
        MousemasterHarness harness = new MousemasterHarness(
                Path.of("src/test/resources/vim-only.properties"),
                List.of(MousemasterHarness.block(0, 0, lines.toArray(String[]::new))));
        Point middle = middle(lineIndex, characterIndex);
        harness.moveMouse((int) middle.x(), (int) middle.y());
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl");
        return harness;
    }

}
