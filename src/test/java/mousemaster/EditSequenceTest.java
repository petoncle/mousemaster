package mousemaster;

import mousemaster.command.Command;
import mousemaster.indicator.IndicatorConfiguration;
import mousemaster.indicator.IndicatorLayerConfiguration;
import mousemaster.keyboard.BuiltInVirtualKey;
import mousemaster.keyboard.Key;
import mousemaster.macro.MacroMoveDestination;
import mousemaster.macro.ResolvedKeyMacroMove;
import mousemaster.screen.AreaSizeSource;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The keys of the vim mode that edit a text field: the insert keys, after which the keys go to
 * the app until Escape, put, and undo and redo.
 */
class EditSequenceTest {

    private static final List<String> lines = List.of(
            "The quick brown fox",
            "jumps over the dog");
    private static final List<String> indentedLines = List.of(
            "The quick brown fox",
            "    jumps over the dog",
            "and the cat");
    /** An undo changes one line of the page. That is a small change, so no key waits. */
    private static final List<String> page = List.of(
            "The quick brown fox",
            "jumps over the dog",
            "and the cat sleeps",
            "on the warm mat now",
            "while the bird sings",
            "a song in the tree",
            "near the old house",
            "by the long road",
            "under the blue sky",
            "of a summer day",
            "that ends in rain",
            "over the green hill");
    private static final String greaterThan = "+leftshift . -leftshift";
    private static final String lessThan = "+leftshift , -leftshift";
    private static final String colon = "+leftshift ; -leftshift";
    private static final String percent = "+leftshift 5 -leftshift";
    private static final String ampersand = "+leftshift 7 -leftshift";
    private static final List<String> foxes = List.of("one fox, two fox", "red fox", "Fox");
    private static final String undoKeys =
            Os.macos ? "+leftwin +z -z -leftwin" : "+leftctrl +z -z -leftctrl";
    private static final String redoKeys =
            Os.macos ? "+leftwin +leftshift +z -z -leftshift -leftwin" :
                    "+leftctrl +y -y -leftctrl";

    @Test
    void iTypesBeforeTheCharacterOfTheTarget() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("i x y wait-100");
        assertEquals("The xyquick brown fox", harness.appLines().getFirst());
    }

    /** As in vim: the target goes to the last character. */
    @Test
    void aCountBeforeAnInsertTypesTheTextThatManyTimes() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("3 i x y esc wait-1000");
        assertEquals("The xyxyxyquick brown fox", harness.appLines().getFirst());
        assertEquals(middle(0, 9), harness.target());
        assertEquals("vim-mode", harness.modeName());
        assertEquals("The quickxyxy brown fox", edited(lines, 0, 8, "2 a x y esc wait-1000"));
        assertEquals("The quick brown foxzzz", edited(lines, 0, 4, "3 +leftshift a -leftshift z esc wait-1000"));
        assertEquals("zzzThe quick brown fox", edited(lines, 0, 4, "3 +leftshift i -leftshift z esc wait-1000"));
        assertEquals("The zzzquick brown fox",
                edited(lines, 0, 4, "i esc wait-300 3 g i z esc wait-1000"));
    }

    @Test
    void aLargeCountTypesItsCopiesAtOnce() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("8 0 i x esc wait-1000");
        assertEquals("The " + "x".repeat(80) + "quick brown fox", harness.appLines().getFirst());
    }

    /** o and O open a line before each copy, as in vim. */
    @Test
    void aCountBeforeOOpensThatManyLines() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("3 o x y esc wait-1500");
        assertEquals(List.of("The quick brown fox", "xy", "xy", "xy", "jumps over the dog"),
                harness.appLines());
        harness = open(lines, 1, 4);
        harness.keys("2 +leftshift o -leftshift x esc wait-1500");
        assertEquals(List.of("The quick brown fox", "x", "x", "jumps over the dog"),
                harness.appLines());
    }

    @Test
    void theCopiesOfAnInsertWaitForTheKeysOfCtrlH() throws IOException {
        assertEquals("The yyyquick brown fox",
                edited(lines, 0, 4, "3 i x +leftctrl h -leftctrl y esc wait-1000"));
    }

    @Test
    void aShiftHeldAtEscapeIsInTheCopies() throws IOException {
        assertEquals("The XXXquick brown fox",
                edited(lines, 0, 4, "3 i +leftshift x esc -leftshift wait-1000"));
    }

    @Test
    void aCountBeforeAnInsertWithNoTextChangesNothing() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("i a b esc wait-1000 w 3 i esc wait-1000");
        assertEquals("The abquick brown fox", harness.appLines().getFirst());
    }

    @Test
    void periodRepeatsAnInsertWithItsCount() throws IOException {
        MousemasterHarness harness = open(lines, 1, 6);
        harness.keys("2 i x y esc wait-1000 w wait-300 . wait-1500");
        assertEquals("jumps xyxyover xyxythe dog", harness.appLines().get(1));
    }

    @Test
    void aCountBeforeThePeriodRepeatsAnInsertWithItsCountThatManyTimes() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("2 i x esc wait-1000 j 2 . wait-2000");
        assertEquals("jumpsxxxx over the dog", harness.appLines().get(1));
    }

    @Test
    void aMacroRecordingWithAnInsertWithACountTypesTheTextThatManyTimes() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("q a 2 i x esc wait-1000 l q j +leftshift 2 -leftshift a wait-2000");
        assertEquals("The xxquick brown fox", harness.appLines().get(0));
        assertEquals("jumps xxover the dog", harness.appLines().get(1));
        assertEquals(middle(1, 8), harness.target());
    }

    @Test
    void theKeysOfAPutAfterItsKeyIsReleasedStayOutOfTheNextEdit() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.setClipboardText("xy");
        harness.keys("p wait-1500 x wait-1500");
        assertEquals("x", harness.registerText("vim-edit-register", null));
    }

    @Test
    void aCountBeforeQIsNotACountOfTheRecording() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("3 q a x q wait-1000");
        assertEquals("The uick brown fox", harness.appLines().getFirst());
    }

    /** The left edge of the cell of the character: between it and the character before it. */
    @Test
    void iClicksBeforeTheCharacterOfTheTarget() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("i wait-100");
        assertEquals(List.of(new Point(40, 10), new Point(40, 10)), harness.leftButtonPoints());
        harness = open(lines, 1, 0);
        harness.keys("i wait-100");
        assertEquals(List.of(new Point(0, 30), new Point(0, 30)), harness.leftButtonPoints());
    }

    @Test
    void aKeyTypedRightAfterCapitalIGoesAfterTheKeysOfCapitalI() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("+leftshift i -leftshift z");
        harness.keys("wait-200");
        assertEquals("zThe quick brown fox", harness.appLines().getFirst());
    }

    /** j moves only the target: the caret of the app stays after the y. */
    @Test
    void giTypesWhereTheCaretOfTheAppIs() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("i x y wait-100 esc wait-200 j g i z wait-100");
        assertEquals("The xyzquick brown fox", harness.appLines().getFirst());
        assertEquals(List.of(new Point(40, 10), new Point(40, 10)), harness.leftButtonPoints());
    }

    @Test
    void escapeGoesBackToTheVimModeWithTheTargetOnTheLastTypedCharacter() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("i x y wait-100 esc wait-200");
        assertEquals("vim-mode", harness.modeName());
        assertEquals(middle(0, 5), harness.target());
    }

    /** After the insert, the target is on the x. j puts it on the space after jumps. */
    @Test
    void periodRepeatsTheLastInsert() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("a wait-100 x esc wait-200 j . wait-300");
        assertEquals("jumps xover the dog", harness.appLines().get(1));
    }

    /** gi types at the caret of the app, after the x: . does it again, with the g. */
    @Test
    void periodRepeatsAnInsertThatAPrefixStarted() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("i x wait-100 esc wait-200 j g i y wait-100 esc wait-200 j . wait-300");
        assertEquals("The xyyquick brown fox", harness.appLines().get(0));
        assertEquals("jumps over the dog", harness.appLines().get(1));
    }

    @Test
    void aMacroRecordingAndTheInsertRecordingRunTogether() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("q a i wait-100 x esc wait-200 q");
        assertEquals("i x esc", harness.registerText("vim-recording-register", Key.ofName("a")));
        assertEquals("i x esc", harness.registerText("vim-edit-register", null));
    }

    /** j puts the target on the s of jumps, and each insert leaves it on its x. */
    @Test
    void aCountBeforeThePeriodRepeatsTheInsertThatManyTimes() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("i wait-100 x esc wait-200 j 2 . wait-500");
        assertEquals("jumpxxs over the dog", harness.appLines().get(1));
    }

    @Test
    void escapeWithNoTypedKeyLeavesTheTargetAtTheClick() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("i wait-100 esc wait-200");
        assertEquals(new Point(40, 10), harness.target());
    }

    /** j waits for the scan of Escape, then goes down from the x. */
    @Test
    void jRightAfterEscapeGoesDownFromTheLastTypedCharacter() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("i wait-100 x esc j wait-300");
        assertEquals(middle(1, 4), harness.target());
    }

    /** The app shows another page: its whole text is the change. */
    @Test
    void escapeAfterTheAppReplacedTheTextPutsTheTargetOnTheEndOfTheNewText() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("i wait-100");
        harness.showApp(List.of("Another page"));
        harness.keys("esc wait-200");
        assertEquals(middle(0, 11), harness.target());
    }

    /** a goes after the q: the x ends line 0, and the y starts line 1. */
    @Test
    void escapeAfterALineBreakPutsTheTargetOnTheLastTypedCharacter() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("a wait-100 x enter y wait-100 esc wait-200");
        assertEquals(List.of("The qx", "yuick brown fox"), harness.appLines().subList(0, 2));
        assertEquals(middle(1, 0), harness.target());
    }

    /** Two scans of The quick show no change. Then the scan before shows The quick, and the last
     *  one Thexyz quick. */
    @Test
    void changeStartAndChangeEndGoToTheFirstAndTheLastNewCharacter() throws IOException {
        MousemasterHarness harness = new MousemasterHarness(
                MousemasterHarness.configurationFile(List.of(
                        "idle-mode.to.text-mode=+t",
                        "text-mode.overlay.type=ui-ocr",
                        "text-mode.scan=+s",
                        "text-mode.move-target-to.change-start=+a",
                        "text-mode.move-target-to.change-end=+e")), List.of());
        harness.showApp(List.of("The quick"));
        harness.keys("t wait-100 s wait-100 +e wait-50");
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_COMMAND_FAILED));
        harness.keys("-e");
        harness.showApp(List.of("Thexyz quick"));
        harness.keys("s wait-100 a wait-50");
        assertEquals(middle(0, 3), harness.target());
        harness.keys("e wait-50");
        assertEquals(middle(0, 5), harness.target());
    }

    /** The second scan reads the same screen, as after the overlay scanned the still window. */
    @Test
    void aScanOfTheSameScreenKeepsTheChange() throws IOException {
        MousemasterHarness harness = new MousemasterHarness(
                MousemasterHarness.configurationFile(List.of(
                        "idle-mode.to.text-mode=+t",
                        "text-mode.overlay.type=ui-ocr",
                        "text-mode.scan=+s",
                        "text-mode.move-target-to.change-start=+a")), List.of());
        harness.showApp(List.of("The quick"));
        harness.keys("t wait-100");
        harness.showApp(List.of("Thexyz quick"));
        harness.keys("s wait-100 s wait-100 a wait-50");
        assertEquals(middle(0, 3), harness.target());
    }

    /** The backspaces remove the x and the space before it: the e of The is before them. */
    @Test
    void afterABackspaceTheTargetGoesToTheCharacterBeforeTheRemovedText() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("i x backspace backspace wait-100 esc wait-200");
        assertEquals("Thequick brown fox", harness.appLines().getFirst());
        assertEquals(middle(0, 2), harness.target());
    }

    @Test
    void aKeyRightAfterEscapeWaitsForTheScan() throws IOException {
        MousemasterHarness fastHarness = open(lines, 0, 4);
        fastHarness.keys("i x wait-100 esc j wait-200");
        MousemasterHarness slowHarness = open(lines, 0, 4);
        slowHarness.keys("i x wait-100 esc wait-200 j wait-200");
        assertEquals(slowHarness.target(), fastHarness.target());
    }

    @Test
    void aKeyRightAfterEscapeIsDroppedWhenTheScanFindsNoText() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("i x wait-100");
        harness.setBlocks(List.of());
        harness.keys("esc j wait-200");
        assertEquals("The xquick brown fox", harness.appLines().getFirst());
    }

    @Test
    void aFirstScanWithNoTextKeepsTheModeAndSaysSoUntilAScanFindsText() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("i x wait-100");
        harness.setBlocks(List.of());
        harness.keys("esc wait-200");
        assertEquals("vim-mode", harness.modeName());
        assertEquals("<table cellpadding=3><tr><td>found no text</table>", statusText(harness));
        harness.setBlocks(List.of(MousemasterHarness.block(0, 0, "The xquick brown fox")));
        harness.keys("+leftctrl l -leftctrl wait-200");
        assertEquals("<table cellpadding=3><tr><td></table>", statusText(harness));
    }

    private static String statusText(MousemasterHarness harness) {
        return harness.drawnIndicator().layerByName().get("status-indicator").text();
    }

    /** The mouse is 550 pixels from the cursor: a smooth jump there takes 220 ms. */
    @Test
    void withVimsmoothjumpGhAndAClickJumpSmoothlyAndAnEditPutsTheMouseAtOnce()
            throws IOException {
        List<String> text = List.of("The quick brown fox jumps over the lazy dog and runs away",
                "second line of the text here", "third line");
        for (String keys : List.of("g h", "enter")) {
            MousemasterHarness harness = open(text, 2, 0, "virtual-key.vimsmoothjump=pressed");
            harness.keys("g g $ wait-50");
            harness.mousePoints().clear();
            harness.keys(keys + " wait-500");
            assertTrue(harness.mousePoints().size() > 1, keys);
        }
        MousemasterHarness harness = open(text, 2, 0, "virtual-key.vimsmoothjump=pressed");
        harness.keys("g g $ x wait-20");
        assertEquals("The quick brown fox jumps over the lazy dog and runs awa",
                harness.appLines().getFirst());
        harness.keys("j 0 g h wait-500 g g $ i wait-20");
        assertEquals("vim-insert-mode", harness.modeName());
        harness.keys("esc wait-500 j 0 g h wait-500 g g c w wait-20");
        assertEquals("vim-insert-mode", harness.modeName());
    }

    @Test
    void insertIsI() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("insert x wait-100");
        assertEquals("The xquick brown fox", harness.appLines().getFirst());
    }

    @Test
    void aTypesAfterTheCharacterOfTheTarget() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("a x wait-100");
        assertEquals("The qxuick brown fox", harness.appLines().getFirst());
    }

    @Test
    void aKeyTypedRightAfterAGoesAfterItsClick() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("a x");
        harness.keys("wait-100");
        assertEquals("The qxuick brown fox", harness.appLines().getFirst());
    }

    @Test
    void capitalITypesAtTheLineStartAndCapitalAAtTheLineEnd() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("+leftshift i -leftshift z wait-100 esc wait-200");
        assertEquals("zThe quick brown fox", harness.appLines().getFirst());
        harness.keys("+leftshift a -leftshift z wait-100");
        assertEquals("zThe quick brown foxz", harness.appLines().getFirst());
    }

    @Test
    void oOpensALineBelow() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("o z wait-100");
        assertEquals(List.of("The quick brown fox", "z", "jumps over the dog"),
                harness.appLines());
    }

    @Test
    void capitalOOpensALineAbove() throws IOException {
        MousemasterHarness harness = open(lines, 1, 4);
        harness.keys("+leftshift o -leftshift y wait-100");
        assertEquals(List.of("The quick brown fox", "y", "jumps over the dog"),
                harness.appLines());
    }

    @Test
    void ctrlWDeletesTheWordBeforeTheCaret() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("i f o o space b a r space +leftctrl w -leftctrl z wait-100");
        assertEquals("The foo zquick brown fox", harness.appLines().getFirst());
    }

    @Test
    void ctrlWDeletesTheTextBeforeTheClickToo() throws IOException {
        MousemasterHarness harness = open(lines, 0, 6);
        harness.keys("i +leftctrl w -leftctrl wait-100");
        assertEquals("The ick brown fox", harness.appLines().getFirst());
    }

    @Test
    void ctrlUDeletesTheTextBeforeTheCaretOnTheLine() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("i x y +leftctrl u -leftctrl z wait-100");
        assertEquals("zquick brown fox", harness.appLines().getFirst());
    }

    /** The app gets a Backspace without Ctrl, and the next Ctrl+H too. */
    @Test
    void ctrlHDeletesTheCharacterBeforeTheCaret() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("i x y z +leftctrl h h -leftctrl wait-100");
        assertEquals("The xquick brown fox", harness.appLines().getFirst());
    }

    @Test
    void pPutsTheClipboardAfterTheCharacterOfTheCursorThenScansTheText() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.setClipboardText("xy");
        harness.keys("p wait-200");
        assertEquals("The qxyuick brown fox", harness.appLines().getFirst());
        assertEquals(1, scanCount(harness));
    }

    @Test
    void capitalPPutsTheClipboardBeforeTheCharacterOfTheCursor() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.setClipboardText("xy");
        harness.keys("+leftshift p -leftshift wait-200");
        assertEquals("The xyquick brown fox", harness.appLines().getFirst());
    }

    /** After each paste, the cursor goes to the end of the put text: it ends on the last y. */
    @Test
    void aCountPutsTheClipboardThatManyTimes() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.setClipboardText("xy");
        harness.keys("3 p wait-1500");
        assertEquals("The qxyxyxyuick brown fox", harness.appLines().getFirst());
        assertEquals(middle(0, 10), harness.target());
    }

    /** The target starts below the text, as after a switch from a window with more text. */
    @Test
    void anEditClicksTheMiddleOfTheLineNearestToTheTarget() throws IOException {
        for (String clipboardText : List.of("xy", "new line\n"))
            for (String keys : List.of("i", "a", "o", "p", "+leftshift i -leftshift",
                    "+leftshift a -leftshift", "+leftshift o -leftshift",
                    "+leftshift p -leftshift", colon + " s / o / 0 enter",
                    colon + " " + percent + " y enter", colon + " p u t enter")) {
                MousemasterHarness harness = open(lines, 9, 4);
                harness.setClipboardText(clipboardText);
                harness.keys(keys + " wait-1000");
                assertEquals(middle(1, 4).y(), harness.mouse().y(), keys);
            }
    }

    /** Below the last line too. */
    @Test
    void pPutsLinesBelowTheLineOfTheCursor() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.setClipboardText("new line\n");
        harness.keys("p wait-200");
        assertEquals(List.of("The quick brown fox", "new line", "jumps over the dog"),
                harness.appLines());
        harness = open(lines, 1, 4);
        harness.setClipboardText("new line\n");
        harness.keys("p wait-200");
        assertEquals(List.of("The quick brown fox", "jumps over the dog", "new line"),
                harness.appLines());
    }

    /** Above the first line too. */
    @Test
    void capitalPPutsLinesAboveTheLineOfTheCursor() throws IOException {
        MousemasterHarness harness = open(lines, 1, 4);
        harness.setClipboardText("new line\n");
        harness.keys("+leftshift p -leftshift wait-200");
        assertEquals(List.of("The quick brown fox", "new line", "jumps over the dog"),
                harness.appLines());
        harness = open(lines, 0, 4);
        harness.setClipboardText("new line\n");
        harness.keys("+leftshift p -leftshift wait-200");
        assertEquals(List.of("new line", "The quick brown fox", "jumps over the dog"),
                harness.appLines());
    }

    /** The app gives the new line the indent of the line above: the put line keeps its own. */
    @Test
    void aPutLineReplacesTheIndentThatTheAppAdds() throws IOException {
        MousemasterHarness harness = open(List.of("    indented line", "next"), 0, 6);
        harness.setClipboardText("  put line\n");
        harness.keys("p wait-200");
        assertEquals(List.of("    indented line", "  put line", "next"), harness.appLines());
    }

    /** yy sets the clipboard, and p comes before the platform reports the change. */
    @Test
    void yyThenPPutsTheLineBelow() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("y y p wait-200");
        assertEquals(List.of("The quick brown fox", "The quick brown fox",
                "jumps over the dog"), harness.appLines());
    }

    /** The platform reads the clipboard only for a mode whose combos use isclipboardlines. */
    @Test
    void theVimModeNeedsTheTextOfTheClipboardAndTheIdleModeDoesNot() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        assertTrue(harness.clipboardTextNeeded());
        harness.keys("esc wait-100");
        assertEquals("idle-mode", harness.modeName());
        assertFalse(harness.clipboardTextNeeded());
    }

    @Test
    void uSendsTheUndoKeysOfTheAppThenScansTheText() throws IOException {
        MousemasterHarness harness = openAfterThreePuts();
        int scanCount = scanCount(harness);
        harness.keys("u wait-300");
        assertEquals(osMoves(undoKeys), harness.sentMacroMoves());
        assertEquals("The qxyxyuick brown fox", harness.appLines().getFirst());
        assertEquals(scanCount + 1, scanCount(harness));
    }

    @Test
    void aCountSendsTheUndoKeysThatManyTimesAndScansOnce() throws IOException {
        MousemasterHarness harness = openAfterThreePuts();
        int scanCount = scanCount(harness);
        harness.keys("3 u wait-300");
        assertEquals(osMoves(undoKeys + " " + undoKeys + " " + undoKeys),
                harness.sentMacroMoves());
        assertEquals(page.getFirst(), harness.appLines().getFirst());
        assertEquals(scanCount + 1, scanCount(harness));
    }

    /** The screen is still only after the second undo. */
    @Test
    void twoUndosInARowScanOnce() throws IOException {
        MousemasterHarness harness = openAfterThreePuts();
        int scanCount = scanCount(harness);
        harness.keys("u wait-40 u wait-300");
        assertEquals(scanCount + 1, scanCount(harness));
    }

    /** The wait after the undo ends after 500 ms. */
    @Test
    void anUndoThatChangesNothingInTheAppDoesNotScan() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("u wait-600");
        assertEquals(0, scanCount(harness));
    }

    private static MousemasterHarness openAfterThreePuts() throws IOException {
        MousemasterHarness harness = open(page, 0, 4);
        harness.setClipboardText("xy");
        harness.keys("3 p wait-1500");
        harness.sentMacroMoves().clear();
        return harness;
    }

    @Test
    void ctrlRAndGPlusRedoAndGMinusUndoes() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.sentMacroMoves().clear();
        harness.keys("+leftctrl r -leftctrl wait-200 g plus wait-200 g minus wait-200");
        assertEquals(osMoves(redoKeys + " " + redoKeys + " " + undoKeys),
                harness.sentMacroMoves());
    }

    /** The cursor of vim stays on the q, now the b of brown. */
    @Test
    void dwCutsTheWordAndItsBlank() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("d w wait-300");
        assertEquals(List.of("The brown fox", "jumps over the dog"), harness.appLines());
        assertEquals("quick ", harness.clipboardText());
        assertEquals("vim-mode", harness.modeName());
        assertEquals(middle(0, 4), harness.target());
    }

    /** The click is on the left edge of the q, the Shift+click on the right edge of the blank. */
    @Test
    void anEditClicksTheStartOfTheRangeAndShiftClicksItsEnd() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("d w wait-300");
        assertEquals(List.of(new Point(40, 10), new Point(40, 10), new Point(99, 10),
                new Point(99, 10)), harness.leftButtonPoints());
    }

    /** No word comes after dog: w goes to its g, and d takes it, as in vim. */
    @Test
    void dwOnTheLastWordOfTheTextCutsTheWholeWord() throws IOException {
        assertEquals("jumps over the ", edited(lines, 1, 15, "d w"));
    }

    /** After dw, vim leaves the cursor on a blank that the screen does not show. */
    @Test
    void aCutAtTheEndOfALineLeavesTheTargetOnTheLine() throws IOException {
        MousemasterHarness harness = open(lines, 0, 18);
        harness.keys("x wait-300");
        assertEquals(List.of("The quick brown fo", "jumps over the dog"), harness.appLines());
        assertEquals(middle(0, 17), harness.target());
        harness = open(lines, 0, 16);
        harness.keys("d w wait-300");
        assertEquals(List.of("The quick brown ", "jumps over the dog"), harness.appLines());
        assertEquals(middle(0, 14), harness.target());
    }

    @Test
    void editKeysTypedWithNoPauseEditInTurn() throws IOException {
        assertEquals("The ick brown fox", edited(lines, 0, 4, "x x"));
        assertEquals("The fox", edited(lines, 0, 4, "d w d w"));
    }

    /** zm: the mouse follows the target, but not while d waits, so w keeps its blank. */
    @Test
    void dwCutsTheBlankWhileTheMouseFollowsTheTarget() throws IOException {
        assertEquals("The brown fox", edited(lines, 0, 4, "z m wait-100 d w"));
    }

    @Test
    void ddCutsTheLineWithItsLineBreak() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("d d wait-300");
        assertEquals(List.of("jumps over the dog"), harness.appLines());
        assertEquals("The quick brown fox\n", harness.clipboardText());
        assertEquals(middle(0, 0), harness.target());
    }

    @Test
    void ddCutsTheBlanksAtTheLineStartToo() throws IOException {
        MousemasterHarness harness = open(List.of("one", "    two three", "four"), 1, 8);
        harness.keys("d d wait-300");
        assertEquals(List.of("one", "four"), harness.appLines());
        assertEquals("    two three\n", harness.clipboardText());
    }

    @Test
    void djCutsTwoLines() throws IOException {
        MousemasterHarness harness = open(page, 0, 4);
        harness.keys("d j wait-300");
        assertEquals(page.subList(2, page.size()), harness.appLines());
        assertEquals(page.get(0) + "\n" + page.get(1) + "\n", harness.clipboardText());
    }

    @Test
    void aCountBeforeDdCutsThatManyLines() throws IOException {
        MousemasterHarness harness = open(page, 1, 4);
        harness.keys("3 d d wait-300");
        assertEquals(page.subList(4, page.size()), harness.appLines().subList(1, 9));
        assertEquals(page.get(0), harness.appLines().getFirst());
    }

    @Test
    void xCutsTheCharacterOfTheCursor() throws IOException {
        assertEquals("The uick brown fox", edited(lines, 0, 4, "x"));
        assertEquals("The ck brown fox", edited(lines, 0, 4, "3 x"));
        assertEquals("The uick brown fox", edited(lines, 0, 4, "del"));
    }

    /** As l in vim, the count stops at the end of the line: x does not take the line break. */
    @Test
    void aCountOfXStopsAtTheLineEnd() throws IOException {
        assertEquals("The quick brown f", edited(lines, 0, 17, "3 x"));
    }

    @Test
    void capitalXCutsTheCharacterBeforeTheCursor() throws IOException {
        assertEquals("Thequick brown fox", edited(lines, 0, 4, "+leftshift x -leftshift"));
    }

    /** The target stays on the line, before the blank at its end, as after dw. */
    @Test
    void capitalDCutsToTheLineEnd() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("+leftshift d -leftshift wait-300");
        assertEquals("The ", harness.appLines().getFirst());
        assertEquals(middle(0, 2), harness.target());
    }

    @Test
    void dTakesTextObjects() throws IOException {
        assertEquals("The  brown fox", edited(lines, 0, 4, "d i w"));
        assertEquals("The brown fox", edited(lines, 0, 4, "d a w"));
        assertEquals("The fox", edited(lines, 0, 4, "d 2 w"));
        assertEquals("The  brown fox", edited(lines, 0, 4, "d e"));
    }

    /** il is the text of the line: its line break stays. */
    @Test
    void anOperatorTakesTheTextOfTheLineWithIl() throws IOException {
        assertEquals("", edited(lines, 0, 4, "d i l"));
        assertEquals("ab", edited(lines, 0, 4, "c i l a b esc"));
        assertEquals("THE QUICK BROWN FOX",
                edited(lines, 0, 4, "g +leftshift u -leftshift i l"));
    }

    /** cw is ce: the blank after the word stays. */
    @Test
    void cwChangesToTheEndOfTheWordThenTypes() throws IOException {
        assertEquals("The ab brown fox", edited(lines, 0, 4, "c w a b esc"));
        assertEquals("The ab fox", edited(lines, 0, 4, "c 2 w a b esc"));
    }

    /** On a blank, the word is the blank: cw changes it, as in vim. */
    @Test
    void cwOnABlankChangesTheBlank() throws IOException {
        assertEquals("Thezquick brown fox", edited(lines, 0, 3, "c w z esc"));
    }

    @Test
    void ccChangesTheLineAndKeepsItsLineBreak() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("c c a b esc wait-300");
        assertEquals(List.of("ab", "jumps over the dog"), harness.appLines());
        assertEquals("The quick brown fox", harness.clipboardText());
    }

    @Test
    void capitalCChangesToTheLineEnd() throws IOException {
        assertEquals("The ab", edited(lines, 0, 4, "+leftshift c -leftshift a b esc"));
    }

    @Test
    void capitalSChangesTheLine() throws IOException {
        MousemasterHarness harness = open(page, 0, 4);
        harness.keys("+leftshift s -leftshift a b esc wait-300");
        assertEquals("ab", harness.appLines().getFirst());
        harness = open(page, 0, 4);
        harness.keys("2 +leftshift s -leftshift a b esc wait-300");
        assertEquals(List.of("ab", page.get(2)), harness.appLines().subList(0, 2));
    }

    /** dw from the s of jumps cuts s and the blank, as in vim. */
    @Test
    void periodRepeatsTheLastDelete() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("d w wait-300 j . wait-300");
        assertEquals(List.of("The brown fox", "jumpover the dog"), harness.appLines());
    }

    @Test
    void anEditOfARectangleDoesNothing() throws IOException {
        assertEquals(lines.getFirst(), edited(lines, 0, 4, "d +leftctrl v -leftctrl j"));
    }

    @Test
    void dXAndDelInAVisualModeCutTheSelection() throws IOException {
        assertEquals("The ck brown fox", edited(lines, 0, 4, "v l l d"));
        assertEquals("The ck brown fox", edited(lines, 0, 4, "v l l x"));
        assertEquals("The ck brown fox", edited(lines, 0, 4, "v l l del"));
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("+leftshift v -leftshift d wait-300");
        assertEquals(List.of("jumps over the dog"), harness.appLines());
        assertEquals("The quick brown fox\n", harness.clipboardText());
    }

    /** X takes the full lines of the selection, as V does. */
    @Test
    void capitalXInAVisualModeCutsTheLinesOfTheSelection() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("v +leftshift x -leftshift wait-300");
        assertEquals(List.of("jumps over the dog"), harness.appLines());
    }

    @Test
    void cInAVisualModeChangesTheSelection() throws IOException {
        assertEquals("The abck brown fox", edited(lines, 0, 4, "v l l c a b esc"));
        assertEquals("ab", edited(lines, 0, 4, "v +leftshift c -leftshift a b esc"));
    }

    /** The clipboard keeps its text, as after P in vim. */
    @Test
    void pInAVisualModePutsTheClipboardInPlaceOfTheSelection() throws IOException {
        MousemasterHarness harness = open(lines, 0, 10);
        harness.setClipboardText("quick");
        harness.keys("v i w p wait-300");
        assertEquals("The quick quick fox", harness.appLines().getFirst());
        assertEquals("quick", harness.clipboardText());
    }

    @Test
    void pInVLinePutsLinesInPlaceOfTheLines() throws IOException {
        MousemasterHarness harness = open(lines, 1, 4);
        harness.setClipboardText("The quick brown fox\n");
        harness.keys("+leftshift v -leftshift p wait-300");
        assertEquals(List.of("The quick brown fox", "The quick brown fox"), harness.appLines());
        harness = open(lines, 1, 4);
        harness.setClipboardText("quick");
        harness.keys("+leftshift v -leftshift p wait-300");
        assertEquals(List.of("The quick brown fox", "quick"), harness.appLines());
    }

    /** As in vim, the lines get lines of their own, and the target goes to their start. */
    @Test
    void pOfLinesInASelectionOfCharactersPutsTheLinesOnLinesOfTheirOwn() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.setClipboardText("new\n");
        harness.keys("v i w p wait-300");
        assertEquals(List.of("The ", "new", " brown fox", "jumps over the dog"),
                harness.appLines());
        assertEquals(middle(1, 0), harness.target());
    }

    @Test
    void rReplacesTheCharacterOfTheCursor() throws IOException {
        assertEquals("The xuick brown fox", edited(lines, 0, 4, "r x"));
        assertEquals("The Xuick brown fox", edited(lines, 0, 4, "r +leftshift x -leftshift"));
        assertEquals(lines.getFirst(), edited(lines, 0, 4, "r esc"));
        assertEquals("The zquick brown fox", edited(lines, 0, 4, "r esc g i z esc"));
    }

    /** As in vim: the cursor goes to the last of the replaced characters. */
    @Test
    void aCountBeforeRReplacesThatManyCharacters() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("3 r x wait-1000");
        assertEquals("The xxxck brown fox", harness.appLines().getFirst());
        assertEquals(middle(0, 6), harness.target());
        assertEquals("vim-mode", harness.modeName());
        assertEquals("The XXXck brown fox",
                edited(lines, 0, 4, "3 r +leftshift x -leftshift wait-1000"));
        assertEquals("The zquick brown fox", edited(lines, 0, 4, "3 r esc i z esc"));
        harness = open(lines, 0, 4);
        harness.keys("2 r x wait-1000 w . wait-1000");
        assertEquals("The xxick xxown fox", harness.appLines().getFirst());
    }

    @Test
    void dInARectangleDeletesThePartOfEachLine() throws IOException {
        MousemasterHarness harness = open(indentedLines, 0, 4);
        harness.keys("+leftctrl v -leftctrl j l l d wait-1500");
        assertEquals(List.of("The ck brown fox", "    ps over the dog", "and the cat"),
                harness.appLines());
        assertEquals("vim-mode", harness.modeName());
    }

    @Test
    void dInARectangleLeavesALineWithNoPartInIt() throws IOException {
        List<String> shortMiddleLine = List.of("The quick brown fox", "jumps", "over the lazy dog");
        MousemasterHarness harness = open(shortMiddleLine, 0, 6);
        harness.keys("+leftctrl v -leftctrl j j l l d wait-2000");
        assertEquals(List.of("The qu brown fox", "jumps", "over tlazy dog"), harness.appLines());
    }

    @Test
    void capitalIAndCapitalAInARectangleTypeOnEachLine() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.setKeyEventsForOsDelay(Duration.ofMillis(60));
        harness.keys("+leftctrl v -leftctrl j +leftshift i -leftshift x y esc wait-1500");
        assertEquals(List.of("The xyquick brown fox", "jumpxys over the dog"), harness.appLines());
        assertEquals("vim-mode", harness.modeName());
        harness = open(lines, 0, 4);
        harness.setKeyEventsForOsDelay(Duration.ofMillis(60));
        harness.keys("+leftctrl v -leftctrl j +leftshift a -leftshift z esc wait-1500");
        assertEquals(List.of("The qzuick brown fox", "jumpsz over the dog"), harness.appLines());
    }

    @Test
    void aKeyAfterEscapeActsOnTheTextTypedBeforeEscape() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.setKeyEventsForOsDelay(Duration.ofMillis(60));
        harness.keys("i x y esc x wait-1500");
        assertEquals("The xquick brown fox", harness.appLines().getFirst());
    }

    @Test
    void cInARectangleChangesThePartOfEachLine() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("+leftctrl v -leftctrl j l c z esc wait-1500");
        assertEquals(List.of("The zick brown fox", "jumpzover the dog"), harness.appLines());
        assertEquals("vim-mode", harness.modeName());
    }

    @Test
    void periodRepeatsAnInsertInARectangle() throws IOException {
        MousemasterHarness harness = open(page, 0, 4);
        harness.keys("+leftctrl v -leftctrl j +leftshift i -leftshift x esc wait-1500 j wait-300");
        String editKeys = harness.registerText("vim-edit-register", null);
        assertTrue(editKeys.endsWith(" x esc"), editKeys);
        harness.keys(". wait-2500");
        assertEquals(List.of("and xthe cat sleeps", "on txhe warm mat now"),
                harness.appLines().subList(2, 4));
    }

    @Test
    void periodRepeatsADeleteInARectangle() throws IOException {
        MousemasterHarness harness = open(page, 0, 4);
        harness.keys("+leftctrl v -leftctrl j l l d wait-1500 j wait-300 . wait-2500");
        assertEquals(List.of("and  cat sleeps", "on twarm mat now"), harness.appLines().subList(2, 4));
    }

    /** The app copies the text, and pastes it changed: the clipboard keeps the changed text. */
    @Test
    void gUAndAMotionPutTheTextInCapitals() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("g +leftshift u -leftshift i w wait-300");
        assertEquals("The QUICK brown fox", harness.appLines().getFirst());
        assertEquals("QUICK", harness.clipboardText());
        assertEquals(middle(0, 4), harness.target());
    }

    @Test
    void theCaseOperatorsChangeTheTextOfTheirMotion() throws IOException {
        assertEquals("the quick brown fox", edited(lines, 0, 4, "g u u"));
        assertEquals("The QUICK brown fox",
                edited(lines, 0, 4, "g +leftshift backtick -leftshift w"));
        assertEquals("Gur dhvpx oebja sbk", edited(lines, 0, 4, "g questionmark questionmark"));
        assertEquals("THE QUICK BROWN FOX",
                edited(lines, 0, 4, "g +leftshift u u -leftshift"));
        assertEquals(lines.getFirst(), edited(lines, 0, 4,
                "g +leftshift backtick -leftshift i +leftshift backtick -leftshift esc"));
    }

    /** The x after gUw does not wait for a conversion of the g? that Escape canceled. */
    @Test
    void escapeAfterACaseOperatorLeavesTheNextOneAlone() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("g questionmark esc g +leftshift u -leftshift w wait-300 x wait-300");
        assertEquals("The UICK brown fox", harness.appLines().getFirst());
    }

    @Test
    void periodRepeatsACaseChange() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("g +leftshift u -leftshift i w wait-300 w wait-100 . wait-1000");
        assertEquals("The QUICK BROWN fox", harness.appLines().getFirst());
    }

    /** ~ goes to the character after the change, as in vim. */
    @Test
    void tildeChangesTheCaseOfTheCharacterThenGoesToTheNextOne() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("+leftshift backtick -leftshift wait-300");
        assertEquals("The Quick brown fox", harness.appLines().getFirst());
        assertEquals(middle(0, 5), harness.target());
        harness.keys("3 +leftshift backtick -leftshift wait-300");
        assertEquals("The QUICk brown fox", harness.appLines().getFirst());
        assertEquals(middle(0, 8), harness.target());
    }

    /** As in vim: the first number of each line of the selection. */
    @Test
    void ctrlAInAVisualModeAddsOneToTheFirstNumberOfEachLine() throws IOException {
        List<String> numberLines = List.of("a 1 b 2", "no number", "c 3", "d -4 e");
        MousemasterHarness harness = open(numberLines, 0, 0);
        harness.keys("+leftshift v -leftshift j j j +leftctrl a -leftctrl wait-300");
        assertEquals(List.of("a 2 b 2", "no number", "c 4", "d -3 e"), harness.appLines());
        harness = open(numberLines, 0, 4);
        harness.keys("v j j +leftctrl x -leftctrl wait-300");
        assertEquals(List.of("a 1 b 1", "no number", "c 2", "d -4 e"), harness.appLines());
        harness = open(numberLines, 0, 0);
        harness.keys("+leftshift v -leftshift j j 3 +leftctrl a -leftctrl wait-1000");
        assertEquals(List.of("a 4 b 2", "no number", "c 6", "d -4 e"), harness.appLines());
    }

    /** As in vim: a line with no number takes no step. */
    @Test
    void gCtrlAInAVisualModeAddsOneTwoThreeDownTheLines() throws IOException {
        List<String> numberLines = List.of("item 0", "item 0", "no number", "item 0");
        MousemasterHarness harness = open(numberLines, 0, 0);
        harness.keys("+leftshift v -leftshift j j j g +leftctrl a -leftctrl wait-300");
        assertEquals(List.of("item 1", "item 2", "no number", "item 3"), harness.appLines());
        harness = open(numberLines, 0, 0);
        harness.keys("+leftshift v -leftshift j 3 g +leftctrl a -leftctrl wait-1000");
        assertEquals(List.of("item 3", "item 6", "no number", "item 0"), harness.appLines());
        harness = open(numberLines, 0, 0);
        harness.keys("+leftshift v -leftshift j g +leftctrl x -leftctrl wait-300");
        assertEquals(List.of("item -1", "item -2", "no number", "item 0"), harness.appLines());
    }

    /** As TextEdit on macOS, the app loses a press that comes less than 20 ms after the last. */
    @Test
    void theClicksOfAnEditAreHeldLongEnoughForAnAppThatLosesQuickClicks() throws IOException {
        for (Duration turnDuration : List.of(Duration.ofMillis(16), Duration.ofMillis(1))) {
            MousemasterHarness harness = open(List.of("item 0", "item 0", "item 0"), 0, 0);
            harness.setTurnDuration(turnDuration);
            harness.setMinButtonHoldDuration(Duration.ofMillis(20));
            harness.keys("+leftshift v -leftshift j j g +leftctrl a -leftctrl wait-1000");
            assertEquals(List.of("item 1", "item 2", "item 3"), harness.appLines(),
                    turnDuration.toString());
            harness = open(indentedLines, 0, 4);
            harness.setTurnDuration(turnDuration);
            harness.setMinButtonHoldDuration(Duration.ofMillis(20));
            harness.keys("+leftshift v -leftshift j j +leftshift j -leftshift wait-1000");
            assertEquals(List.of("The quick brown fox jumps over the dog and the cat"),
                    harness.appLines(), turnDuration.toString());
        }
    }

    /** As on macOS: TextEdit selects this way, and the platform holds each click 20 ms. */
    @Test
    void aLineEditTakesEachLineOfAnAppWhoseShiftClickPutsTheCaretAtTheStart() throws IOException {
        record Edit(String keys, String clipboardText, List<String> appLines) {
        }
        String visualLines = "+leftshift v -leftshift j ";
        for (Duration turnDuration : List.of(Duration.ofMillis(16), Duration.ofMillis(1))) {
            for (Edit edit : List.of(new Edit(visualLines + "d", "", List.of("c c")),
                    new Edit(visualLines + "c x esc", "", List.of("x", "c c")),
                    new Edit(visualLines + "p", "y y\n", List.of("y y", "c c")),
                    new Edit(visualLines + "p", "y y", List.of("y y", "c c")),
                    new Edit("2 d d", "", List.of("c c")),
                    new Edit("2 +leftshift s -leftshift x esc", "", List.of("x", "c c")),
                    new Edit("+leftshift j -leftshift", "", List.of("a a b b", "c c")))) {
                MousemasterHarness harness = open(List.of("a a", "b b", "c c"), 0, 0);
                harness.setTurnDuration(turnDuration);
                harness.setMinButtonHoldDuration(Duration.ofMillis(20));
                harness.setAppShiftClickPutsTheCaretAtTheStart(true);
                harness.setClipboardText(edit.clipboardText());
                harness.keys(edit.keys() + " wait-1000");
                assertEquals(edit.appLines(), harness.appLines(), turnDuration + " " + edit);
            }
            MousemasterHarness harness = open(List.of("item 0", "item 0", "item 0"), 0, 0);
            harness.setTurnDuration(turnDuration);
            harness.setMinButtonHoldDuration(Duration.ofMillis(20));
            harness.setAppShiftClickPutsTheCaretAtTheStart(true);
            harness.keys(visualLines + "j g +leftctrl a -leftctrl wait-1000");
            assertEquals(List.of("item 1", "item 2", "item 3"), harness.appLines(),
                    turnDuration.toString());
        }
    }

    /** The app selects as a text area of Firefox. */
    @Test
    void aPutBelowTheLastLineKeepsTheLineAboveInAnAppThatSelectsItFromAnEmptyLastLine()
            throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.setAppLineStartSelectsTheLineAboveFromAnEmptyLastLine(true);
        harness.keys("y y j p wait-1000");
        assertEquals(List.of("The quick brown fox", "jumps over the dog", "The quick brown fox"),
                harness.appLines());
    }

    @Test
    void uAndCapitalUInAVisualModeChangeTheCaseOfTheSelection() throws IOException {
        assertEquals("The QUICK brown fox", edited(lines, 0, 4, "v e +leftshift u -leftshift"));
        assertEquals("the quick brown fox", edited(lines, 0, 4, "+leftshift v -leftshift u"));
        assertEquals("The quICK brown fox", edited(lines, 0, 6, "v e g +leftshift u -leftshift"));
    }

    /** The number at the cursor, or after it on the line, as in vim. */
    @Test
    void ctrlAAndCtrlXAddOneToTheNumberAndSubtractOne() throws IOException {
        List<String> numberLines = List.of("Total 42 items", "at 0x1f now", "no number here");
        assertEquals("Total 43 items", edited(numberLines, 0, 0, "+leftctrl a -leftctrl"));
        assertEquals("Total 43 items", edited(numberLines, 0, 7, "+leftctrl a -leftctrl"));
        assertEquals("at 0x1e now", edited(numberLines, 1, 0, "+leftctrl x -leftctrl"));
        assertEquals("no number here", edited(numberLines, 2, 0, "+leftctrl a -leftctrl"));
        assertEquals("x -0x11 y",
                edited(List.of("x -0x10 y", "next"), 0, 0, "+leftctrl a -leftctrl"));
    }

    /** vim puts the cursor at the line start after gUU, and on the last digit after Ctrl+A. */
    @Test
    void aConversionPutsTheCursorWhereVimPutsIt() throws IOException {
        MousemasterHarness harness = open(lines, 0, 6);
        harness.keys("g +leftshift u u -leftshift wait-1000");
        assertEquals(middle(0, 0), harness.target());
        harness = open(List.of("The Quick brown fox", "jumps over the dog"), 0, 6);
        harness.keys("g +leftshift u -leftshift i w wait-1000");
        assertEquals("The QUICK brown fox", harness.appLines().getFirst());
        assertEquals(middle(0, 4), harness.target());
        harness = open(List.of("Total 49 items", "next"), 0, 0);
        harness.keys("+leftctrl a -leftctrl wait-1000");
        assertEquals("Total 50 items", harness.appLines().getFirst());
        assertEquals(middle(0, 7), harness.target());
    }

    @Test
    void anEditTypedWhileAConversionWaitsForTheCopyOfTheAppWaitsForIt() throws IOException {
        MousemasterHarness harness = openWhileGUiwWaitsForTheCopyOfTheApp();
        harness.keys("x wait-50");
        harness.sendLastAppCopyToClipboard();
        harness.keys("wait-2000");
        assertEquals("The UICK brown fox", harness.appLines().getFirst());
        assertEquals("The UICK brown fox", edited(lines, 0, 4, "g +leftshift u -leftshift i w x"));
    }

    /** w goes to the b of brown. */
    @Test
    void aMotionTypedWhileAConversionWaitsForTheCopyOfTheAppWaitsForIt() throws IOException {
        MousemasterHarness harness = openWhileGUiwWaitsForTheCopyOfTheApp();
        harness.keys("w wait-50");
        harness.sendLastAppCopyToClipboard();
        harness.keys("wait-2000");
        assertEquals("The QUICK brown fox", harness.appLines().getFirst());
        assertEquals(middle(0, 10), harness.target());
    }

    private static MousemasterHarness openWhileGUiwWaitsForTheCopyOfTheApp() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        List<String> appCopies = harness.delayAppCopies();
        harness.keys("g +leftshift u -leftshift i w");
        for (int turn = 0; turn < 1000 && appCopies.isEmpty(); turn++)
            harness.keys("wait-1");
        harness.keys("wait-20");
        return harness;
    }

    /** The scan reads qu1ck, and the copy of the app never comes. */
    @Test
    void aKeyAfterTheTimeoutOfAConversionPastesNothing() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.delayAppCopies();
        harness.setBlocks(List.of(
                MousemasterHarness.block(0, 0, "The qu1ck brown fox", "jumps over the dog")));
        harness.keys("+leftctrl l -leftctrl wait-300");
        harness.keys("g +leftshift u -leftshift i w wait-900");
        for (int turn = 0; turn < 20; turn++)
            harness.keys("leftshift");
        harness.keys("wait-2000");
        assertEquals("qu1ck", harness.clipboardText());
        assertEquals("The quick brown fox", harness.appLines().getFirst());
        assertFalse(harness.sentMacroMoves().contains(
                new ResolvedKeyMacroMove(Key.ofName("v"), true, MacroMoveDestination.OS)));
    }

    /** A copy of another app one second later stays as it is. */
    @Test
    void aConversionWithNoCopyOfTheAppChangesNothing() throws IOException {
        MousemasterHarness harness = new MousemasterHarness(
                Path.of("src/test/resources/vim-only.properties"),
                List.of(MousemasterHarness.block(0, 0, lines.toArray(String[]::new))));
        harness.moveMouse(45, 10);
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl wait-100");
        harness.keys("g +leftshift u -leftshift i w wait-1500");
        assertEquals("vim-mode", harness.modeName());
        assertEquals("quick", harness.clipboardText());
        harness.setClipboardText("later");
        harness.keys("wait-300");
        assertEquals("later", harness.clipboardText());
        assertFalse(harness.sentMacroMoves().contains(
                new ResolvedKeyMacroMove(Key.ofName("v"), true, MacroMoveDestination.OS)));
    }

    @Test
    void anEditOfACharacterOnAnEmptyLineDoesNothing() throws IOException {
        List<String> gapLines = List.of("aa xx", "bb yy", "", "cc zz", "dd ww");
        for (String keys : List.of("x", "del", "+leftshift d -leftshift", "r x")) {
            MousemasterHarness harness = open(gapLines, 2, 0);
            harness.keys(keys + " wait-300");
            assertEquals(gapLines, harness.appLines(), keys);
            assertEquals(List.of(), harness.leftButtonPoints(), keys);
        }
    }

    /** With an empty selection, the app would cut or copy the whole line. */
    @Test
    void aChangeOfAnEmptyLineOnlyStartsTheInsert() throws IOException {
        List<String> gapLines = List.of("aa xx", "bb yy", "", "cc zz", "dd ww");
        for (String keys : List.of("+leftshift c -leftshift", "c c", "+leftshift s -leftshift")) {
            MousemasterHarness harness = open(gapLines, 2, 0);
            harness.keys(keys + " z esc wait-300");
            assertEquals(List.of("aa xx", "bb yy", "z", "cc zz", "dd ww"), harness.appLines(),
                    keys);
        }
    }

    /** As in vim: the count takes the lines after the empty line too. */
    @Test
    void aCountBeforeCapitalCOnAnEmptyLineChangesThatManyLines() throws IOException {
        MousemasterHarness harness = open(List.of("aa xx", "bb yy", "", "cc zz", "dd ww"), 2, 0);
        harness.keys("3 +leftshift c -leftshift z esc wait-300");
        assertEquals(List.of("aa xx", "bb yy", "z"), harness.appLines());
    }

    @Test
    void aConversionOfAnEmptyLineDoesNothing() throws IOException {
        List<String> gapLines = List.of("aa xx", "bb yy", "", "cc zz", "dd ww");
        for (String keys : List.of("g +leftshift u u -leftshift", "g u u",
                "g +leftshift backtick backtick -leftshift", "g questionmark questionmark")) {
            MousemasterHarness harness = open(gapLines, 2, 0);
            harness.keys(keys + " wait-1500");
            assertEquals(gapLines, harness.appLines(), keys);
            assertEquals("vim-mode", harness.modeName(), keys);
        }
    }

    /** As in vim: r takes the next key, and a count goes. */
    @Test
    void rAndACountOnAnEmptyLineTakeNoOtherKey() throws IOException {
        List<String> gapLines = List.of("aa xx", "bb yy", "", "cc zz", "dd ww", "ee vv");
        MousemasterHarness harness = open(gapLines, 2, 0);
        harness.keys("r a wait-300");
        assertEquals("vim-mode", harness.modeName());
        harness = open(gapLines, 2, 0);
        harness.keys("3 x wait-300 j wait-300");
        assertEquals(gapLines, harness.appLines());
        assertEquals(middle(3, 0), harness.target());
    }

    /** The target goes to the blank that replaces the line break. */
    @Test
    void capitalJJoinsTheLineAndTheNextLineWithABlank() throws IOException {
        MousemasterHarness harness = open(indentedLines, 0, 4);
        harness.keys("+leftshift j -leftshift wait-1000");
        assertEquals(List.of("The quick brown fox jumps over the dog", "and the cat"),
                harness.appLines());
        assertEquals(middle(0, 19), harness.target());
    }

    /** The scan reads the four blanks as one: the target goes to its middle. */
    @Test
    void gJJoinsTheNextLineAsItIs() throws IOException {
        MousemasterHarness harness = open(indentedLines, 0, 4);
        harness.keys("g +leftshift j -leftshift wait-1000");
        assertEquals(List.of("The quick brown fox    jumps over the dog", "and the cat"),
                harness.appLines());
        assertEquals(new Point((middle(0, 19).x() + middle(0, 22).x()) / 2, middle(0, 19).y()),
                harness.target());
        harness = open(lines, 0, 4);
        harness.keys("g +leftshift j -leftshift wait-1000");
        assertEquals(List.of("The quick brown foxjumps over the dog"), harness.appLines());
        assertEquals(middle(0, 19), harness.target());
    }

    /** vim puts its cursor on the last join. */
    @Test
    void aCountBeforeCapitalJJoinsThatManyLines() throws IOException {
        MousemasterHarness harness = open(indentedLines, 0, 4);
        harness.keys("3 +leftshift j -leftshift wait-1000");
        assertEquals(List.of("The quick brown fox jumps over the dog and the cat"),
                harness.appLines());
        assertEquals(middle(0, 19), harness.target());
        harness = open(indentedLines, 0, 4);
        harness.keys("3 g +leftshift j -leftshift wait-1000");
        assertEquals(List.of("The quick brown fox    jumps over the dogand the cat"),
                harness.appLines());
    }

    @Test
    void capitalJInAVisualModeJoinsTheLinesOfTheSelection() throws IOException {
        MousemasterHarness harness = open(indentedLines, 0, 4);
        harness.keys("+leftshift v -leftshift j j +leftshift j -leftshift wait-1000");
        assertEquals(List.of("The quick brown fox jumps over the dog and the cat"),
                harness.appLines());
        assertEquals("vim-mode", harness.modeName());
        harness = open(indentedLines, 1, 6);
        harness.keys("v j g +leftshift j -leftshift wait-1000");
        assertEquals(List.of("The quick brown fox", "    jumps over the dogand the cat"),
                harness.appLines());
    }

    @Test
    void greaterThanAndLessThanAddAndRemoveATabAtTheStartOfTheLine() throws IOException {
        MousemasterHarness harness = open(indentedLines, 0, 4);
        harness.keys(greaterThan + " " + greaterThan + " wait-1000");
        assertEquals("\tThe quick brown fox", harness.appLines().getFirst());
        harness = open(indentedLines, 1, 6);
        harness.keys(lessThan + " " + lessThan + " wait-1000");
        assertEquals("jumps over the dog", harness.appLines().get(1));
    }

    /** As in vim: a count of >> takes lines, and a count of > in a visual mode adds indents. */
    @Test
    void greaterThanIndentsTheLinesOfAMotionACountOrASelection() throws IOException {
        String fourSpaces = "_vim-overlay-mode.overlay.indent-character=space\n" +
                            "_vim-overlay-mode.overlay.indent-length=4";
        MousemasterHarness harness = open(indentedLines, 0, 4, fourSpaces);
        harness.keys(greaterThan + " " + greaterThan + " wait-1000");
        assertEquals("    The quick brown fox", harness.appLines().getFirst());
        assertEquals(middle(0, 4), harness.target());
        harness = open(indentedLines, 0, 4, fourSpaces);
        harness.keys("3 " + greaterThan + " " + greaterThan + " wait-1000");
        assertEquals(List.of("    The quick brown fox", "        jumps over the dog",
                "    and the cat"), harness.appLines());
        harness = open(indentedLines, 0, 4, fourSpaces);
        harness.keys(greaterThan + " j wait-1000");
        assertEquals(List.of("    The quick brown fox", "        jumps over the dog",
                "and the cat"), harness.appLines());
        harness = open(indentedLines, 1, 6, fourSpaces);
        harness.keys("+leftshift v -leftshift j 2 " + greaterThan + " wait-1000");
        assertEquals(List.of("The quick brown fox", "            jumps over the dog",
                "        and the cat"), harness.appLines());
    }

    @Test
    void colonSReplacesTheMatchesOfTheLine() throws IOException {
        MousemasterHarness harness = open(foxes, 0, 2);
        harness.keys(colon + " s / f o x / c a t enter wait-1000");
        assertEquals(List.of("one cat, two fox", "red fox", "Fox"), harness.appLines());
        assertEquals("vim-mode", harness.modeName());
        assertEquals(middle(0, 0), harness.target());
        harness = open(foxes, 0, 2);
        harness.keys(colon + " s / f o x / c a t / g enter wait-1000");
        assertEquals(List.of("one cat, two cat", "red fox", "Fox"), harness.appLines());
    }

    /** The case follows the rule of /: a pattern with no capital letter ignores it. */
    @Test
    void colonPercentSReplacesInEachLineAndIAndCapitalIGiveTheCase() throws IOException {
        MousemasterHarness harness = open(foxes, 1, 2);
        harness.keys(colon + " " + percent + " s / f o x / c a t / g enter wait-1000");
        assertEquals(List.of("one cat, two cat", "red cat", "cat"), harness.appLines());
        harness = open(foxes, 1, 2);
        harness.keys(colon + " " + percent + " s / f o x / c a t / +leftshift i -leftshift " +
                     "enter wait-1000");
        assertEquals(List.of("one cat, two fox", "red cat", "Fox"), harness.appLines());
        harness = open(foxes, 1, 2);
        harness.keys(colon + " s / +leftshift f -leftshift o x / c a t / i enter wait-1000");
        assertEquals(List.of("one fox, two fox", "red cat", "Fox"), harness.appLines());
    }

    @Test
    void colonInAVisualModeReplacesInTheLinesOfTheSelection() throws IOException {
        MousemasterHarness harness = open(foxes, 0, 10);
        harness.keys("v j " + colon + " s / f o x / c a t enter wait-1000");
        assertEquals(List.of("one cat, two fox", "red cat", "Fox"), harness.appLines());
        assertEquals("vim-mode", harness.modeName());
    }

    /** The replacement has the syntax of java.util.regex, with \n as a line break. */
    @Test
    void colonSReplacesWithTheGroupsOfTheMatch() throws IOException {
        MousemasterHarness harness = open(foxes, 0, 2);
        harness.keys(colon + " s / +leftshift 9 -leftshift backslash w +leftshift = -leftshift " +
                     "+leftshift 0 -leftshift , space / +leftshift 4 -leftshift 1 backslash n / " +
                     "enter wait-1000");
        assertEquals(List.of("one fox", "two fox", "red fox", "Fox"), harness.appLines());
    }

    @Test
    void colonSReplacesAMatchThatTheSearchFindsWithoutItsDiacritic() throws IOException {
        MousemasterHarness harness = open(List.of("un café noir"), 0, 0);
        harness.keys(colon + " s / c a f e / t e a enter wait-1000");
        assertEquals(List.of("un tea noir"), harness.appLines());
    }

    @Test
    void colonSWithNoMatchLeavesTheText() throws IOException {
        MousemasterHarness harness = open(foxes, 1, 2);
        harness.keys(colon + " s / c a t / d o g enter wait-1000");
        assertEquals(foxes, harness.appLines());
        assertEquals("vim-mode", harness.modeName());
        assertEquals("", harness.appSelection());
    }

    /** As in vim: & takes no flags, and g& takes the last search and the flags. */
    @Test
    void ampersandReplacesAgain() throws IOException {
        MousemasterHarness harness = open(foxes, 0, 2);
        harness.keys(colon + " s / f o x / c a t / g enter wait-1000 " +
                     "j " + ampersand + " wait-1000");
        assertEquals(List.of("one cat, two cat", "red cat", "Fox"), harness.appLines());
        harness = open(List.of("a a", "a a"), 0, 0);
        harness.keys(colon + " s / a / b / g enter wait-1000 j " + colon + " " + ampersand +
                     " " + ampersand + " enter wait-1000");
        assertEquals(List.of("b b", "b b"), harness.appLines());
        harness = open(List.of("a c", "a c"), 0, 0);
        harness.keys(colon + " s / a / b / g enter wait-1000 / c enter wait-300 g " + ampersand +
                     " wait-1000");
        assertEquals(List.of("b b", "a b"), harness.appLines());
    }

    @Test
    void colonSWithAnEmptyPatternTakesTheLastSearch() throws IOException {
        MousemasterHarness harness = open(foxes, 0, 0);
        harness.keys("/ r e d enter wait-300 " + colon + " s / / b l u e enter wait-1000");
        assertEquals(List.of("one fox, two fox", "blue fox", "Fox"), harness.appLines());
    }

    /** As in vim: 2: is :.,.+1, the line of the target and the line below. */
    @Test
    void aCountBeforeColonTakesThatManyLines() throws IOException {
        MousemasterHarness harness = open(List.of("a a", "a a", "a a"), 0, 0);
        harness.keys("2 " + colon + " s / a / b / enter wait-1000");
        assertEquals(List.of("b a", "b a", "a a"), harness.appLines());
        assertEquals("vim-mode", harness.modeName());
    }

    /** A / of the pattern shows as \/. */
    @Test
    void theStatusBarShowsTheLine() throws IOException {
        MousemasterHarness harness = open(List.of("a/b", "a/b"), 0, 0);
        harness.keys(colon + " " + percent + " s / a backslash / b / x wait-300");
        assertTrue(statusText(harness).startsWith("<table cellpadding=3><tr><td>:%s/a\\/b/"),
                statusText(harness));
        harness.keys("enter wait-1000");
        assertEquals(List.of("x", "x"), harness.appLines());
        harness.keys("+leftshift v -leftshift " + colon + " s wait-300");
        assertTrue(statusText(harness).startsWith(
                "<table cellpadding=3><tr><td>:<span class=field>'&lt;,'&gt;s"),
                statusText(harness));
    }

    @Test
    void escapeAndBackspaceLeaveTheCommandLine() throws IOException {
        MousemasterHarness harness = open(foxes, 0, 2);
        harness.keys(colon + " s / f o x / c wait-300");
        assertEquals("vim-substitute-replacement-mode", harness.modeName());
        harness.keys("esc wait-300");
        assertEquals("vim-mode", harness.modeName());
        harness.keys(colon + " s / x backspace backspace backspace backspace wait-300");
        assertEquals("vim-mode", harness.modeName());
        assertEquals(foxes, harness.appLines());
    }

    @Test
    void escapeKeepsTheFlagsOfTheLastReplace() throws IOException {
        MousemasterHarness harness = open(List.of("a a", "a a"), 0, 0);
        harness.keys(colon + " s / a / b / g enter wait-1000 " + colon + " s / c esc wait-300 " +
                     "j " + colon + " " + ampersand + " " + ampersand + " enter wait-1000");
        assertEquals(List.of("b b", "b b"), harness.appLines());
    }

    @Test
    void periodRepeatsAnIndent() throws IOException {
        MousemasterHarness harness = open(indentedLines, 1, 6, """
                _vim-overlay-mode.overlay.indent-character=space
                _vim-overlay-mode.overlay.indent-length=2""");
        harness.keys(lessThan + " " + lessThan + " wait-1000 " +
                     "j wait-300 . wait-1000");
        assertEquals(List.of("The quick brown fox", "  jumps over the dog", "and the cat"),
                harness.appLines());
    }

    @Test
    void capitalJOnTheLastLineDoesNothing() throws IOException {
        MousemasterHarness harness = open(lines, 1, 4);
        harness.keys("+leftshift j -leftshift wait-300");
        assertEquals(lines, harness.appLines());
        assertEquals(middle(1, 4), harness.target());
    }

    @Test
    void bracketSpaceAddsAnEmptyLineBelowOrAbove() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("] space wait-300");
        assertEquals(List.of("The quick brown fox", "", "jumps over the dog"),
                harness.appLines());
        harness = open(lines, 1, 4);
        harness.keys("2 [ space wait-300");
        assertEquals(List.of("The quick brown fox", "", "", "jumps over the dog"),
                harness.appLines());
    }

    /** As :move in vim. The target moves after the scans of the cut and of the paste. */
    @Test
    void bracketEMovesTheLineDownOrUp() throws IOException {
        List<String> threeLines = List.of("aa xx", "bb yy", "cc zz");
        MousemasterHarness harness = open(threeLines, 0, 3);
        harness.keys("] e wait-1000");
        assertEquals(List.of("bb yy", "aa xx", "cc zz"), harness.appLines());
        assertEquals(middle(1, 0), harness.target());
        assertEquals("aa xx\n", harness.clipboardText());
        harness = open(threeLines, 2, 3);
        harness.keys("[ e wait-1000");
        assertEquals(List.of("aa xx", "cc zz", "bb yy"), harness.appLines());
        assertEquals(middle(1, 0), harness.target());
    }

    @Test
    void bracketEAtTheEndOfTheTextDoesNothing() throws IOException {
        List<String> threeLines = List.of("aa xx", "bb yy", "cc zz");
        MousemasterHarness harness = open(threeLines, 2, 3);
        harness.keys("] e wait-300");
        assertEquals(threeLines, harness.appLines());
        harness = open(threeLines, 0, 3);
        harness.keys("[ e wait-300");
        assertEquals(threeLines, harness.appLines());
    }

    /** As in vim with textwidth=20: the cursor goes to the start of the last line. */
    @Test
    void gqJoinsAndBreaksTheLinesOfAParagraph() throws IOException {
        List<String> paragraph = List.of("aa bb cc dd ee ff gg hh ii", "jj kk", "", "zz");
        String width = "_vim-overlay-mode.overlay.text-width=20";
        MousemasterHarness harness = open(paragraph, 0, 4, width);
        harness.keys("g q i p wait-2000");
        assertEquals(List.of("aa bb cc dd ee ff gg", "hh ii jj kk", "", "zz"), harness.appLines());
        assertEquals(middle(1, 0), harness.target());
        harness = open(paragraph, 0, 4, width);
        harness.keys("g q q wait-2000");
        assertEquals(List.of("aa bb cc dd ee ff gg", "hh ii", "jj kk", "", "zz"),
                harness.appLines());
        harness = open(paragraph, 0, 4, width);
        harness.keys("+leftshift v -leftshift j g q wait-2000");
        assertEquals(List.of("aa bb cc dd ee ff gg", "hh ii jj kk", "", "zz"), harness.appLines());
    }

    @Test
    void gwLeavesTheCursorWhereItWas() throws IOException {
        List<String> paragraph = List.of("aa bb cc dd ee ff gg hh ii", "jj kk", "", "zz");
        MousemasterHarness harness = open(paragraph, 0, 4, "_vim-overlay-mode.overlay.text-width=20");
        harness.keys("g w i p wait-2000");
        assertEquals(List.of("aa bb cc dd ee ff gg", "hh ii jj kk", "", "zz"), harness.appLines());
        assertEquals(middle(0, 4), harness.target());
        harness = open(paragraph, 0, 4, "_vim-overlay-mode.overlay.text-width=20");
        harness.keys("g w w wait-2000");
        assertEquals(List.of("aa bb cc dd ee ff gg", "hh ii", "jj kk", "", "zz"),
                harness.appLines());
    }

    @Test
    void colonJJoinsTheLineAndTheNextOneOrTheLinesOfTheRange() throws IOException {
        List<String> threeLines = List.of("aa xx", "  bb yy", "cc zz");
        MousemasterHarness harness = open(threeLines, 0, 1);
        harness.keys(colon + " j enter wait-2000");
        assertEquals(List.of("aa xx bb yy", "cc zz"), harness.appLines());
        harness = open(threeLines, 0, 1);
        harness.keys("+leftshift v -leftshift j j " + colon + " j enter wait-2000");
        assertEquals(List.of("aa xx bb yy cc zz"), harness.appLines());
        harness = open(threeLines, 0, 1);
        harness.keys(colon + " " + percent + " j enter wait-2000");
        assertEquals(List.of("aa xx bb yy cc zz"), harness.appLines());
    }

    @Test
    void colonDAndColonYCutAndCopyTheLinesOfTheRange() throws IOException {
        List<String> threeLines = List.of("aa xx", "bb yy", "cc zz");
        MousemasterHarness harness = open(threeLines, 0, 1);
        harness.keys(colon + " d enter wait-2000");
        assertEquals(List.of("bb yy", "cc zz"), harness.appLines());
        assertEquals("aa xx\n", harness.clipboardText());
        harness = open(threeLines, 0, 1);
        harness.keys("2 " + colon + " d enter wait-2000");
        assertEquals(List.of("cc zz"), harness.appLines());
        harness = open(threeLines, 1, 1);
        harness.keys(colon + " y enter wait-1000");
        assertEquals(threeLines, harness.appLines());
        assertEquals("bb yy\n", harness.clipboardText());
        harness = open(threeLines, 0, 1);
        harness.keys(colon + " " + percent + " y enter wait-1000");
        assertEquals("aa xx\nbb yy\ncc zz", harness.clipboardText());
    }

    @Test
    void aLetterWithCtrlOrShiftIsNotALetterOfTheLineOfColon() throws IOException {
        List<String> threeLines = List.of("aa xx", "bb yy", "cc zz");
        MousemasterHarness harness = open(threeLines, 0, 1);
        harness.keys(colon + " +leftctrl d -leftctrl enter wait-2000");
        assertEquals(threeLines, harness.appLines());
        harness.keys(colon + " +leftshift s -leftshift wait-300");
        assertEquals("", harness.fieldText());
    }

    @Test
    void colonSortSortsTheWholeTextOrTheLinesOfTheRange() throws IOException {
        List<String> unsorted = List.of("b10", "a2", "B3", "a2");
        MousemasterHarness harness = open(unsorted, 0, 0);
        harness.keys(colon + " s o r t enter wait-2000");
        assertEquals(List.of("B3", "a2", "a2", "b10"), harness.appLines());
        harness = open(unsorted, 0, 0);
        harness.keys(colon + " s o r +leftshift 1 -leftshift space n u enter wait-2000");
        assertEquals(List.of("b10", "B3", "a2"), harness.appLines());
        harness = open(unsorted, 0, 0);
        harness.keys("+leftshift v -leftshift j " + colon + " s o r t enter wait-2000");
        assertEquals(List.of("a2", "b10", "B3", "a2"), harness.appLines());
        harness = open(unsorted, 0, 0);
        harness.keys(colon + " s o r space u backspace n enter wait-2000");
        assertEquals(List.of("a2", "a2", "B3", "b10"), harness.appLines());
        harness = open(unsorted, 0, 0);
        harness.keys(colon + " " + percent + " s o r t enter wait-2000");
        assertEquals(List.of("B3", "a2", "a2", "b10"), harness.appLines());
    }

    @Test
    void colonRetabWritesTheBlanksOfTheWholeTextAgain() throws IOException {
        List<String> blanks = List.of("    \tfour", "        eight");
        MousemasterHarness harness = open(blanks, 0, 5);
        harness.keys(colon + " r e t a b enter wait-2000");
        assertEquals(List.of("\tfour", "        eight"), harness.appLines());
        harness = open(blanks, 0, 5);
        harness.keys(colon + " r e t +leftshift 1 -leftshift enter wait-2000");
        assertEquals(List.of("\tfour", "\teight"), harness.appLines());
        harness = open(blanks, 0, 5);
        harness.keys(colon + " " + percent + " r e t a b enter wait-2000");
        assertEquals(List.of("\tfour", "        eight"), harness.appLines());
    }

    @Test
    void colonPutPastesTheClipboardOnALineOfItsOwn() throws IOException {
        List<String> twoLines = List.of("aa xx", "bb yy");
        MousemasterHarness harness = open(twoLines, 0, 1);
        harness.setClipboardText("zz\n");
        harness.keys(colon + " p u t enter wait-1500");
        assertEquals(List.of("aa xx", "zz", "bb yy"), harness.appLines());
        harness = open(twoLines, 0, 1);
        harness.setClipboardText("zz");
        harness.keys(colon + " p u enter wait-1500");
        assertEquals(List.of("aa xx", "zz", "bb yy"), harness.appLines());
        harness = open(twoLines, 1, 1);
        harness.setClipboardText("zz");
        harness.keys(colon + " p u t +leftshift 1 -leftshift enter wait-1500");
        assertEquals(List.of("aa xx", "zz", "bb yy"), harness.appLines());
    }

    @Test
    void aRangeOfLinesGoesBeforeTheNameOfTheCommand() throws IOException {
        List<String> fourLines = List.of("aa xx", "bb yy", "cc zz", "dd ww");
        MousemasterHarness harness = open(fourLines, 0, 1);
        harness.keys(colon + " . , +leftshift = -leftshift 1 d enter wait-2000");
        assertEquals(List.of("cc zz", "dd ww"), harness.appLines());
        harness = open(fourLines, 0, 1);
        harness.keys(colon + " +leftshift = -leftshift 2 d enter wait-2000");
        assertEquals(List.of("aa xx", "bb yy", "dd ww"), harness.appLines());
        harness = open(fourLines, 1, 1);
        harness.keys(colon + " . , +leftshift 4 -leftshift d enter wait-2000");
        assertEquals(List.of("aa xx", ""), harness.appLines());
        harness = open(fourLines, 1, 1);
        harness.keys(colon + " minus 1 , . j enter wait-2000");
        assertEquals(List.of("aa xx bb yy", "cc zz", "dd ww"), harness.appLines());
        harness = open(fourLines, 1, 1);
        harness.keys(colon + " 1 , . d enter wait-2000");
        assertEquals(List.of("cc zz", "dd ww"), harness.appLines());
        harness = open(fourLines, 2, 1);
        harness.keys("m a k k " + colon + " ' a , . d enter wait-2000");
        assertEquals(List.of("dd ww"), harness.appLines());
    }

    @Test
    void aLetterAfterAQuoteInTheLineOfColonIsOnlyAMark() throws IOException {
        List<String> fourLines = List.of("aa xx", "bb yy", "cc zz", "dd ww");
        MousemasterHarness harness = open(fourLines, 2, 1);
        harness.keys("m d k k " + colon + " ' d enter wait-2000");
        assertEquals(fourLines, harness.appLines());
        harness.keys(colon + " ' d d enter wait-2000");
        assertEquals(List.of("aa xx", "bb yy", "dd ww"), harness.appLines());
        harness = open(fourLines, 2, 1);
        harness.keys("m +leftshift a -leftshift k k " + colon +
                     " ' +leftshift a -leftshift d enter wait-2000");
        assertEquals(List.of("aa xx", "bb yy", "dd ww"), harness.appLines());
    }

    @Test
    void aLetterThatIsNoMarkIsNotALineOfTheRange() throws IOException {
        List<String> fourLines = List.of("aa xx", "bb yy", "cc zz", "dd ww");
        MousemasterHarness harness = open(fourLines, 2, 1);
        harness.keys(colon + " ' b wait-300");
        assertEquals("'", harness.fieldText());
        harness.keys("d enter wait-2000");
        assertEquals(fourLines, harness.appLines());
    }

    /** On us-qwerty, > is Shift and the key of ., and < is Shift and the key of the comma. */
    @Test
    void greaterThanAndLessThanAreNotKeysOfARange() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys(colon + " " + greaterThan + " backspace , wait-300");
        assertEquals("", harness.fieldText());
        harness.keys("esc wait-300 " + colon + " . " + lessThan +
                     " backspace +leftshift 4 -leftshift wait-300");
        assertEquals(".", harness.fieldText());
    }

    @Test
    void theStatusBarShowsARangeAsYouTypeIt() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys(colon + " . , +leftshift 4 -leftshift wait-300");
        assertTrue(statusText(harness).startsWith(
                "<table cellpadding=3><tr><td>:<span class=field>.,$"), statusText(harness));
    }

    @Test
    void backspaceInARangeClearsItAndTheLineStaysOpen() throws IOException {
        List<String> fourLines = List.of("aa xx", "bb yy", "cc zz", "dd ww");
        MousemasterHarness harness = open(fourLines, 0, 1);
        harness.keys(colon + " . , +leftshift 4 -leftshift backspace wait-300");
        assertEquals("vim-command-mode", harness.modeName());
        assertEquals("", harness.fieldText());
        harness.keys("d enter wait-2000");
        assertEquals(List.of("bb yy", "cc zz", "dd ww"), harness.appLines());
    }

    @Test
    void colonMMovesTheLinesOfTheRangeBelowTheLineAfterTheName() throws IOException {
        List<String> fourLines = List.of("aa xx", "bb yy", "cc zz", "dd ww");
        MousemasterHarness harness = open(fourLines, 0, 1);
        harness.keys(colon + " m space +leftshift = -leftshift 1 enter wait-3000");
        assertEquals(List.of("bb yy", "aa xx", "cc zz", "dd ww"), harness.appLines());
        harness = open(fourLines, 2, 1);
        harness.keys(colon + " m 0 enter wait-3000");
        assertEquals(List.of("cc zz", "aa xx", "bb yy", "dd ww"), harness.appLines());
        harness = open(fourLines, 0, 1);
        harness.keys(colon + " . , +leftshift = -leftshift 1 m +leftshift 4 -leftshift enter wait-3000");
        assertEquals(List.of("cc zz", "dd ww", "aa xx", "bb yy"), harness.appLines());
        harness = open(fourLines, 2, 1);
        harness.keys("+leftshift v -leftshift j " + colon + " m 0 enter wait-3000");
        assertEquals(List.of("cc zz", "dd ww", "aa xx", "bb yy", ""), harness.appLines());
    }

    /** Three of the four lines around the mark move, and its line has a copy. */
    @Test
    void aMarkStaysOnItsLineWhenMoreOfTheLinesAroundItMove() throws IOException {
        MousemasterHarness harness = open(List.of("aa xx", "bb yy", "cc zz", "dd ww"), 0, 1);
        harness.keys("m a y y j p wait-2000 +leftshift g -leftshift ' a wait-500");
        assertEquals(List.of("aa xx", "bb yy", "aa xx", "cc zz", "dd ww"), harness.appLines());
        assertEquals(middle(0, 0), harness.target());
    }

    @Test
    void colonTCopiesTheLinesOfTheRangeBelowTheLineAfterTheName() throws IOException {
        List<String> fourLines = List.of("aa xx", "  bb yy", "cc zz", "dd ww");
        MousemasterHarness harness = open(fourLines, 0, 1);
        harness.keys(colon + " t . enter wait-3000");
        assertEquals(List.of("aa xx", "aa xx", "  bb yy", "cc zz", "dd ww"), harness.appLines());
        assertEquals(middle(1, 0), harness.target());
        harness = open(fourLines, 0, 1);
        harness.keys(colon + " . , +leftshift = -leftshift 1 t +leftshift 4 -leftshift enter wait-3000");
        assertEquals(List.of("aa xx", "  bb yy", "cc zz", "dd ww", "aa xx", "  bb yy"),
                harness.appLines());
        assertEquals(middle(5, 2), harness.target());
        harness = open(fourLines, 3, 1);
        harness.keys(colon + " t 0 enter wait-3000");
        assertEquals(List.of("dd ww", "aa xx", "  bb yy", "cc zz", "dd ww"), harness.appLines());
        harness = open(fourLines, 3, 1);
        harness.keys(colon + " t 1 enter wait-3000");
        assertEquals(List.of("aa xx", "dd ww", "  bb yy", "cc zz", "dd ww"), harness.appLines());
    }

    /** The text of the command plays: a command pasted in the field plays too. */
    @Test
    void colonGTypesTheTextOfItsCommand() throws IOException {
        MousemasterHarness harness = open(List.of("ax 1", "b 2", "cx 3", "d 4"), 1, 1);
        harness.setClipboardText("d");
        harness.keys(colon + " g / x / +leftctrl v -leftctrl enter wait-5000");
        assertEquals(List.of("b 2", "d 4"), harness.appLines());
        assertFalse(colonGRunning(harness));
    }

    @Test
    void colonGRunsTheCommandOnEachLineWithAMatch() throws IOException {
        List<String> fourLines = List.of("ax 1", "b 2", "cx 3", "d 4");
        MousemasterHarness harness = open(fourLines, 1, 1);
        harness.keys(colon + " g / x / d enter wait-5000");
        assertEquals(List.of("b 2", "d 4"), harness.appLines());
        harness = open(fourLines, 1, 1);
        harness.keys(colon + " v / x / d enter wait-5000");
        assertEquals(List.of("ax 1", "cx 3", ""), harness.appLines());
        harness = open(fourLines, 1, 1);
        harness.keys(colon + " g +leftshift 1 -leftshift / x / d enter wait-5000");
        assertEquals(List.of("ax 1", "cx 3", ""), harness.appLines());
        harness = open(fourLines, 1, 1);
        harness.keys(colon + " g / x / s / space / minus / enter wait-5000");
        assertEquals(List.of("ax-1", "b 2", "cx-3", "d 4"), harness.appLines());
        harness = open(fourLines, 1, 1);
        harness.keys("+leftshift v -leftshift j " + colon + " g / x / d enter wait-5000");
        assertEquals(List.of("ax 1", "d 4"), harness.appLines());
        harness = open(fourLines, 1, 1);
        harness.keys(colon + " g / x / m 0 enter wait-8000");
        assertEquals(List.of("cx 3", "ax 1", "b 2", "d 4"), harness.appLines());
    }

    @Test
    void aCommandOfTheWholeTextTakesARangeOfOneLine() throws IOException {
        MousemasterHarness harness = open(List.of("ax 1", "b 2", "cx 3", "d 4"), 2, 1);
        harness.keys(colon + " . g / x / d enter wait-5000");
        assertEquals(List.of("ax 1", "b 2", "d 4"), harness.appLines());
        List<String> unsorted = List.of("b10", "a2", "B3", "a2");
        harness = open(unsorted, 0, 0);
        harness.keys(colon + " . s o r t enter wait-2000");
        assertEquals(unsorted, harness.appLines());
        harness = open(List.of("    \tfour", "        eight"), 0, 5);
        harness.keys(colon + " . r e t +leftshift 1 -leftshift enter wait-2000");
        assertEquals(List.of("\tfour", "        eight"), harness.appLines());
    }

    /** The text of the field plays: Backspace in the field does not. */
    @Test
    void colonNormalPlaysTheTextOfItsField() throws IOException {
        MousemasterHarness harness = open(List.of("ab cd", "ef gh"), 0, 0);
        harness.keys(colon + " n o r m space d s backspace w enter wait-3000");
        assertEquals(List.of("cd", "ef gh"), harness.appLines());
    }

    /** The field cannot hold Esc: q records it, and :norm @a plays it on each line. */
    @Test
    void colonNormalPlaysARecordingThatHoldsEscape() throws IOException {
        MousemasterHarness harness = open(List.of("ab", "cd", "ef"), 0, 0);
        harness.keys("q a +leftshift a -leftshift y esc 0 x q wait-2000 j " + colon
                     + " . , +leftshift = -leftshift 1 n o r m space +leftshift 2 -leftshift a"
                     + " enter wait-8000");
        assertEquals(List.of("by", "dy", "fy"), harness.appLines());
    }

    @Test
    void colonNormalPlaysTheKeysOnEachLineOfTheRange() throws IOException {
        List<String> fourLines = List.of("ax 1", "b 2", "cx 3", "d 4");
        MousemasterHarness harness = open(fourLines, 1, 1);
        harness.keys(colon + " n o r m space +leftshift a -leftshift y enter wait-3000");
        assertEquals(List.of("ax 1", "b 2y", "cx 3", "d 4"), harness.appLines());
        assertEquals("vim-mode", harness.modeName());
        harness = open(fourLines, 1, 1);
        harness.keys(colon + " . , +leftshift = -leftshift 1 n o r m a l space +leftshift a -leftshift y "
                     + "enter wait-5000");
        assertEquals(List.of("ax 1", "b 2y", "cx 3y", "d 4"), harness.appLines());
        harness = open(fourLines, 0, 1);
        harness.keys("+leftshift v -leftshift j " + colon + " n o r m space x enter wait-5000");
        assertEquals(List.of("x 1", " 2", "cx 3", "d 4"), harness.appLines());
        harness = open(fourLines, 1, 1);
        harness.keys(colon + " g / x / n o r m space +leftshift a -leftshift y enter wait-8000");
        assertEquals(List.of("ax 1y", "b 2", "cx 3y", "d 4"), harness.appLines());
    }

    @Test
    void anEditPlaysAgainAtEachCursorOfQ() throws IOException {
        List<String> fourLines = List.of("ax 1", "b 2", "cx 3", "d 4");
        MousemasterHarness harness = open(fourLines, 0, 1);
        harness.keys("+leftshift q -leftshift j +leftshift q -leftshift j wait-200");
        assertEquals(2, cursorBoxes(harness).size());
        harness.keys("+leftshift a -leftshift y esc wait-5000");
        assertEquals(List.of("ax 1y", "b 2y", "cx 3y", "d 4"), harness.appLines());
    }

    @Test
    void anEditAfterAnEditOfEachLinePlaysOnTheSameCharacters() throws IOException {
        List<String> lines = List.of("foo1 bar", "foo2 bar", "foo3 bar", "foo4 bar", "foo5 bar",
                "foo6 bar", "foo7 bar");
        MousemasterHarness harness = open(lines, 0, 0);
        harness.keys("+leftshift v -leftshift j j j j j j +leftshift q -leftshift wait-200 "
                     + "+leftshift i -leftshift y esc wait-9000");
        assertEquals(lines.stream().map(line -> "y" + line).toList(), harness.appLines());
        harness.keys("x wait-9000");
        assertEquals(lines, harness.appLines());
    }

    @Test
    void anEditAtACursorKeepsTheTargetBeforeItOnItsCharacter() throws IOException {
        MousemasterHarness harness = open(List.of("foo bar baz qux end"), 0, 4);
        harness.keys("w +leftshift q -leftshift b i y esc wait-4000");
        assertEquals(List.of("foo ybar ybaz qux end"), harness.appLines());
        harness.keys("x wait-4000");
        assertEquals(List.of("foo bar baz qux end"), harness.appLines());
    }

    @Test
    void gPAtTheCursorsPastesAtEachOfThem() throws IOException {
        MousemasterHarness harness = open(List.of("foo bar", "foo baz", "foo qux"), 0, 0);
        harness.setClipboardText("Z");
        harness.keys("+leftshift q -leftshift j +leftshift q -leftshift j "
                     + "g +leftshift p -leftshift wait-6000");
        assertEquals(List.of("Zfoo bar", "Zfoo baz", "Zfoo qux"), harness.appLines());
        harness.keys("x wait-6000");
        assertEquals(List.of("Zoo bar", "Zoo baz", "Zoo qux"), harness.appLines());
    }

    @Test
    void gCtrlANumbersTheTargetAndTheCursorsInTheReadingOrder() throws IOException {
        List<String> threeLines = List.of("foo bar", "foo baz", "foo qux");
        MousemasterHarness harness = open(threeLines, 2, 0);
        harness.keys("+leftshift q -leftshift k k +leftshift q -leftshift j "
                     + "g +leftctrl a -leftctrl wait-6000");
        assertEquals(List.of("1foo bar", "2foo baz", "3foo qux"), harness.appLines());
        harness.keys("x wait-5000");
        assertEquals(List.of("1oo bar", "2oo baz", "3oo qux"), harness.appLines());
        harness = open(threeLines, 0, 0);
        harness.keys("+leftshift q -leftshift j +leftshift q -leftshift j "
                     + "5 g +leftctrl a -leftctrl wait-6000");
        assertEquals(List.of("5foo bar", "6foo baz", "7foo qux"), harness.appLines());
    }

    @Test
    void aKeyDuringTheNumbersStopsThem() throws IOException {
        List<String> fiveLines = List.of("a1", "b2", "c3", "d4", "e5");
        for (int escMillis = 0; escMillis <= 400; escMillis += 80) {
            String message = "Esc after " + escMillis + " ms";
            MousemasterHarness harness = open(fiveLines, 0, 0);
            harness.keys("+leftshift q -leftshift j +leftshift q -leftshift j "
                         + "+leftshift q -leftshift j +leftshift q -leftshift j "
                         + "g +leftctrl a -leftctrl wait-" + escMillis + " esc wait-500");
            List<String> stoppedLines = harness.appLines();
            harness.keys("wait-3000");
            assertEquals(stoppedLines, harness.appLines(), message);
            for (int lineIndex = 0; lineIndex < fiveLines.size(); lineIndex++) {
                String line = fiveLines.get(lineIndex);
                List<String> wholeOrNumbered = List.of(line, (lineIndex + 1) + line);
                assertTrue(wholeOrNumbered.contains(stoppedLines.get(lineIndex)),
                        message + ": " + stoppedLines);
            }
            assertEquals("vim-mode", harness.modeName(), message);
            // The cursor of the target went away: x edits each line once at most.
            harness.keys("x wait-6000");
            for (int lineIndex = 0; lineIndex < fiveLines.size(); lineIndex++)
                assertTrue(harness.appLines().get(lineIndex).length() >=
                           stoppedLines.get(lineIndex).length() - 1,
                        message + ": " + harness.appLines());
        }
    }

    /** The target goes to each cursor while the edit plays there: the lens shows none of them. */
    @Test
    void theLensIsOffWhileTheEditPlaysAtTheCursors() throws IOException {
        MousemasterHarness harness = open(List.of("ax 1", "bx 2", "cx 3"), 0, 1);
        harness.keys("+leftshift q -leftshift j +leftshift q -leftshift j wait-200");
        int drawCount = harness.drawnIndicators().size();
        harness.keys("x wait-5000");
        assertEquals(List.of("a 1", "b 2", "c 3"), harness.appLines());
        List<String> lensWords = lensWords(harness, drawCount);
        assertTrue(lensWords.stream().noneMatch(word -> word.startsWith("a") || word.startsWith("b")),
                lensWords.toString());
    }

    /** The words that the lens shows in the draws from drawCount on. */
    private static List<String> lensWords(MousemasterHarness harness, int drawCount) {
        List<IndicatorConfiguration> draws = harness.drawnIndicators();
        return draws.subList(drawCount, draws.size()).stream()
                    .map(indicator -> indicator.layerByName().get("lens-indicator"))
                    .filter(IndicatorLayerConfiguration::enabled)
                    .map(lens -> lens.text().replaceAll("<[^>]*>", ""))
                    .distinct()
                    .toList();
    }

    @Test
    void qInAVisualModePutsACursorOnEachOtherLine() throws IOException {
        MousemasterHarness harness = open(List.of("ax 1", "b 2", "cx 3", "d 4"), 0, 0);
        harness.keys("+leftshift v -leftshift j j +leftshift q -leftshift wait-200 "
                     + "+leftshift i -leftshift y esc wait-5000");
        assertEquals(List.of("yax 1", "yb 2", "ycx 3", "d 4"), harness.appLines());
    }

    @Test
    void ctrlLTakesTheCursorsAwayAndGQPutsThemBack() throws IOException {
        MousemasterHarness harness = open(List.of("ax 1", "b 2", "cx 3", "d 4"), 0, 1);
        harness.keys("+leftshift q -leftshift j j +leftctrl l -leftctrl wait-200 x wait-2000");
        assertEquals(List.of("ax 1", "b 2", "c 3", "d 4"), harness.appLines());
        assertEquals(0, cursorBoxes(harness).size());
        harness.keys("g +leftshift q -leftshift wait-200 x wait-4000");
        assertEquals(List.of("a 1", "b 2", "c3", "d 4"), harness.appLines());
    }

    /** At each time of the edits, the key stops them: no line changes after it, and each line
     *  is whole or edited once. */
    @Test
    void aKeyDuringTheEditsAtTheCursorsStopsThem() throws IOException {
        List<String> sixLines = List.of("ax 1", "bx 2", "cx 3", "dx 4", "ex 5", "fx 6");
        for (int escMillis = 0; escMillis <= 400; escMillis += 40) {
            String message = "Esc after " + escMillis + " ms";
            MousemasterHarness harness = open(sixLines, 0, 1);
            harness.keys("+leftshift q -leftshift j +leftshift q -leftshift j "
                         + "+leftshift q -leftshift j +leftshift q -leftshift j "
                         + "+leftshift q -leftshift j x wait-" + escMillis + " esc wait-500");
            List<String> stoppedLines = harness.appLines();
            harness.keys("wait-3000");
            assertEquals(stoppedLines, harness.appLines(), message);
            for (int lineIndex = 0; lineIndex < sixLines.size(); lineIndex++) {
                String line = sixLines.get(lineIndex);
                List<String> wholeOrEdited = List.of(line, line.replace("x", ""));
                assertTrue(wholeOrEdited.contains(stoppedLines.get(lineIndex)),
                        message + ": " + stoppedLines);
            }
            assertFalse(harness.pressedKeys().stream()
                               .anyMatch(key -> key.name().equals("vimplayingatcursors")), message);
        }
    }

    @Test
    void aKeyDuringThePutsAtTheCursorsStopsThem() throws IOException {
        List<String> sixLines = List.of("ax 1", "bx 2", "cx 3", "dx 4", "ex 5", "fx 6");
        for (int escMillis = 0; escMillis <= 400; escMillis += 40) {
            String message = "Esc after " + escMillis + " ms";
            MousemasterHarness harness = open(sixLines, 0, 1);
            harness.setClipboardText("Z");
            harness.keys("+leftshift q -leftshift j +leftshift q -leftshift j "
                         + "+leftshift q -leftshift j +leftshift q -leftshift j "
                         + "+leftshift q -leftshift j p wait-" + escMillis + " esc wait-500");
            List<String> stoppedLines = harness.appLines();
            harness.keys("wait-3000");
            assertEquals(stoppedLines, harness.appLines(), message);
            for (int lineIndex = 0; lineIndex < sixLines.size(); lineIndex++) {
                String line = sixLines.get(lineIndex);
                List<String> wholeOrPut = List.of(line, line.replace("x", "xZ"));
                assertTrue(wholeOrPut.contains(stoppedLines.get(lineIndex)),
                        message + ": " + stoppedLines);
            }
            assertEquals("vim-mode", harness.modeName(), message);
        }
    }

    @Test
    void ctrlNPutsACursorOnEachMatchAndAChangeOfTheSelectionPlaysOnEach() throws IOException {
        MousemasterHarness harness = open(List.of("foo a", "b foo", "foo c", "foo d"), 0, 1);
        harness.keys("+leftctrl n -leftctrl wait-200 +leftctrl n -leftctrl wait-200 "
                     + "+leftctrl n -leftctrl wait-200");
        assertEquals(2, cursorBoxes(harness).size());
        harness.keys("c b a r esc wait-6000");
        assertEquals(List.of("bar a", "b bar", "bar c", "foo d"), harness.appLines());
        harness.keys(". wait-3000");
        assertEquals(List.of("bar a", "b bar", "bar c", "bar d"), harness.appLines());
    }

    @Test
    void ctrlLRightAfterEscapeScansWithoutASecondWait() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("i a esc wait-150");
        int scanCount = scanCount(harness);
        harness.keys("+leftctrl l -leftctrl wait-70");
        assertEquals(scanCount + 1, scanCount(harness));
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_SCANNING));
    }

    /** A slow app shows the key 100 ms late. */
    @Test
    void theFirstScanOfTheVimModeRightAfterAKeyShowsTheKey() throws IOException {
        MousemasterHarness harness = new MousemasterHarness(
                Path.of("src/test/resources/vim-only.properties"), List.of());
        harness.showApp(List.of("abc"));
        harness.setAppDrawDelay(Duration.ofMillis(100));
        Point start = middle(0, 0);
        harness.moveMouse((int) start.x(), (int) start.y());
        harness.keys("d +leftctrl +leftshift v -leftshift -leftctrl wait-500");
        harness.keys("+leftshift 4 -leftshift wait-100");
        assertEquals(middle(0, 3), harness.target());
    }

    /** As Firefox on macOS, the app shows the keys 30 ms late. */
    @Test
    void aChangeOfACtrlNSelectionPlaysOnEachMatchOfAnAppThatShowsTheKeysLate()
            throws IOException {
        for (Duration turnDuration : List.of(Duration.ofMillis(16), Duration.ofMillis(1))) {
            MousemasterHarness harness =
                    open(List.of("a Tuesday b Tuesday c", "d Tuesday e"), 0, 2);
            harness.setTurnDuration(turnDuration);
            harness.setAppDrawDelay(Duration.ofMillis(30));
            harness.keys("+leftctrl n -leftctrl wait-200 +leftctrl n -leftctrl wait-200 "
                         + "+leftctrl n -leftctrl wait-200");
            harness.keys("c +leftshift t -leftshift h u r s d a y esc wait-6000");
            assertEquals(List.of("a Thursday b Thursday c", "d Thursday e"), harness.appLines(),
                    turnDuration.toString());
        }
    }

    @Test
    void dotChangesTheNextMatchAfterAChangeOfACtrlNSelection() throws IOException {
        MousemasterHarness harness =
                open(List.of("foo a", "foo b", "foo c", "foo d", "foo e"), 0, 1);
        harness.keys("+leftctrl n -leftctrl c b a r esc wait-300 2 . wait-3000");
        assertEquals(List.of("bar a", "bar b", "bar c", "foo d", "foo e"), harness.appLines());
    }

    @Test
    void ctrlNInAVisualModeSearchesTheSelection() throws IOException {
        MousemasterHarness harness = open(List.of("xa b1", "a b2", "a b3"), 0, 1);
        harness.keys("v l l +leftctrl n -leftctrl wait-200 +leftctrl n -leftctrl wait-200 "
                     + "c +leftshift z -leftshift esc wait-6000");
        assertEquals(List.of("xZ1", "Z2", "Z3"), harness.appLines());
    }

    @Test
    void aPlayOfARecordingWithCtrlNPutsCursors() throws IOException {
        MousemasterHarness harness =
                open(List.of("foo a", "foo b", "bar c", "bar d"), 0, 1);
        harness.keys("q a +leftctrl n -leftctrl wait-200 +leftctrl n -leftctrl wait-200 "
                     + "c +leftshift x -leftshift esc wait-6000 q");
        assertEquals(List.of("X a", "X b", "bar c", "bar d"), harness.appLines());
        harness.keys("+leftshift g -leftshift k +leftshift 2 -leftshift a wait-8000");
        assertEquals(List.of("X a", "X b", "X c", "X d"), harness.appLines());
    }

    @Test
    void closingBracketCGoesToTheNextCursorInTheOrderOfTheText() throws IOException {
        MousemasterHarness harness = open(List.of("ab cd", "ef gh", "ij kl"), 0, 1);
        harness.keys("+leftshift q -leftshift j w +leftshift q -leftshift j");
        harness.keys("] +leftshift c -leftshift");
        assertEquals(middle(0, 1), harness.target());
        harness.keys("] +leftshift c -leftshift");
        assertEquals(middle(1, 3), harness.target());
        harness.keys("[ +leftshift c -leftshift");
        assertEquals(middle(0, 1), harness.target());
        harness.keys("+leftctrl l -leftctrl ] +leftshift c -leftshift");
        assertEquals(middle(1, 3), harness.target());
    }

    /** The target goes to each cursor while the motion plays there: the lens shows none of them. */
    @Test
    void theLensIsOffWhileTheMotionPlaysAtTheCursors() throws IOException {
        MousemasterHarness harness = open(List.of("ab cd", "ef gh", "ij kl"), 0, 0);
        harness.keys("+leftshift v -leftshift j j +leftshift q -leftshift wait-3000");
        int drawCount = harness.drawnIndicators().size();
        harness.keys("w wait-3000");
        assertEquals(List.of("kl"), lensWords(harness, drawCount));
    }

    @Test
    void afterQInAVisualModeAMotionMovesEachCursor() throws IOException {
        MousemasterHarness harness = open(List.of("ab cd", "ef gh", "ij kl"), 0, 0);
        harness.keys("+leftshift v -leftshift j j +leftshift q -leftshift w wait-3000");
        assertEquals(List.of(new Rectangle(30, 0, 10, 20), new Rectangle(30, 20, 10, 20)),
                cursorBoxes(harness).stream()
                                    .sorted(Comparator.comparingInt(Rectangle::y))
                                    .toList());
        harness.keys("g g wait-3000");
        assertEquals(2, cursorBoxes(harness).stream().filter(box -> box.x() == 30).count());
        harness.keys("x wait-6000");
        assertEquals(List.of("b d", "ef h", "ij kl"), harness.appLines());
    }

    @Test
    void qEqualTurnsFollowOff() throws IOException {
        MousemasterHarness harness = open(List.of("ab cd", "ef gh", "ij kl"), 0, 0);
        harness.keys("+leftshift v -leftshift j j +leftshift q -leftshift q = w wait-3000 "
                     + "x wait-6000");
        assertEquals(List.of("b cd", "f gh", "ij l"), harness.appLines());
    }

    @Test
    void aCursorThatAMotionTakesToTheTargetGoesAway() throws IOException {
        MousemasterHarness harness = open(List.of("ab", "ab"), 0, 1);
        harness.keys("+leftshift v -leftshift j +leftshift q -leftshift k wait-3000");
        assertEquals(List.of(), cursorBoxes(harness));
        harness.keys("x wait-3000");
        assertEquals(List.of("a", "ab"), harness.appLines());
    }

    /** A recording that goes on watches the screen. */
    @Test
    void noRecordingOfTheVimModesGoesOnInIdleMode() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("j esc wait-100");
        assertEquals("idle-mode", harness.modeName());
        assertTrue(harness.pressedKeys().stream().noneMatch(key -> key.name().equals("isrecording")),
                harness.pressedKeys().toString());
    }

    private static List<Rectangle> cursorBoxes(MousemasterHarness harness) {
        return harness.drawnRectanglesByArea().entrySet().stream()
                .filter(entry -> entry.getKey().size().source() == AreaSizeSource.SAVED_POSITIONS)
                .flatMap(entry -> entry.getValue().stream()).toList();
    }

    private static boolean colonGRunning(MousemasterHarness harness) {
        return harness.pressedKeys().stream().anyMatch(key -> key.name().equals("vimgloballines"));
    }

    @Test
    void escapeStopsColonG() throws IOException {
        List<String> sixLines = List.of("ax 1", "bx 2", "cx 3", "dx 4", "ex 5", "fx 6");
        MousemasterHarness harness = open(sixLines, 0, 1);
        harness.keys(colon + " g / x / d enter wait-400 esc wait-4000");
        List<String> appLines = harness.appLines();
        assertTrue(appLines.size() > 1 && appLines.size() < sixLines.size(), appLines.toString());
        assertFalse(colonGRunning(harness));
    }

    /** As in vim, the line that j joined to the line before is not a line any more. */
    @Test
    void colonGSkipsALineThatTheCommandOfAnEarlierLineJoined() throws IOException {
        MousemasterHarness harness = open(List.of("ax 1", "bx 2", "c 3", "d 4"), 3, 1);
        harness.keys(colon + " g / x / j enter wait-6000");
        assertEquals(List.of("ax 1 bx 2", "c 3", "d 4"), harness.appLines());
        assertFalse(colonGRunning(harness));
    }

    @Test
    void colonGWithNoMatchEndsAndColonGWithNoPatternTakesTheLastSearch() throws IOException {
        List<String> fourLines = List.of("ax 1", "b 2", "cx 3", "d 4");
        MousemasterHarness harness = open(fourLines, 1, 1);
        harness.keys(colon + " g / z z / d enter wait-2000");
        assertEquals(fourLines, harness.appLines());
        assertFalse(colonGRunning(harness));
        harness.keys("x wait-1000");
        assertEquals(List.of("ax 1", "b2", "cx 3", "d 4"), harness.appLines());
        harness = open(fourLines, 1, 1);
        harness.keys("/ x enter wait-500 " + colon + " g / / d enter wait-5000");
        assertEquals(List.of("b 2", "d 4"), harness.appLines());
    }

    @Test
    void escapeInTheLineOfColonPutsTheTargetBack() throws IOException {
        List<String> fourLines = List.of("aa xx", "bb yy", "cc zz", "dd ww");
        MousemasterHarness harness = open(fourLines, 0, 1);
        harness.keys(colon + " . , +leftshift 4 -leftshift esc wait-500");
        assertEquals("vim-mode", harness.modeName());
        assertEquals(middle(0, 1), harness.target());
        assertEquals(fourLines, harness.appLines());
    }

    @Test
    void colonGreaterThanIndentsTheLinesOfTheRange() throws IOException {
        List<String> threeLines = List.of("aa xx", "bb yy", "cc zz");
        assertEquals("\taa xx", edited(threeLines, 0, 1, colon + " " + greaterThan + " enter wait-1500"));
        MousemasterHarness harness = open(threeLines, 0, 1);
        harness.keys("2 " + colon + " " + greaterThan + " enter wait-2000");
        assertEquals(List.of("\taa xx", "\tbb yy", "cc zz"), harness.appLines());
        harness = open(List.of("\taa xx", "bb yy"), 0, 1);
        harness.keys(colon + " " + lessThan + " enter wait-2000");
        assertEquals(List.of("aa xx", "bb yy"), harness.appLines());
    }

    @Test
    void rInAVisualModePutsTheKeyInPlaceOfEachSelectedCharacter() throws IOException {
        assertEquals("The xxxxx brown fox", edited(lines, 0, 4, "v e r x"));
        assertEquals("The XXXXX brown fox", edited(lines, 0, 4, "v e r +leftshift x -leftshift"));
        assertEquals("The $$$$$ brown fox",
                edited(lines, 0, 4, "v e r +leftshift 4 -leftshift"));
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("+leftshift v -leftshift j r z wait-1000");
        assertEquals(List.of("zzzzzzzzzzzzzzzzzzz", "zzzzzzzzzzzzzzzzzz"), harness.appLines());
        harness = open(lines, 0, 4);
        harness.keys("v e r esc wait-300");
        assertEquals("vim-visual-mode", harness.modeName());
        assertEquals(lines, harness.appLines());
    }

    @Test
    void bracketEInAVisualModeMovesTheLinesAndSelectsThemAgain() throws IOException {
        List<String> fourLines = List.of("aa xx", "bb yy", "cc zz", "dd ww");
        MousemasterHarness harness = open(fourLines, 0, 3);
        harness.keys("+leftshift v -leftshift j ] e wait-2500");
        assertEquals(List.of("cc zz", "aa xx", "bb yy", "dd ww"), harness.appLines());
        assertEquals("vim-visual-line-mode", harness.modeName());
        harness.keys("d wait-1500");
        assertEquals(List.of("cc zz", "dd ww"), harness.appLines());
        harness = open(fourLines, 2, 3);
        harness.keys("+leftshift v -leftshift j [ e wait-2500");
        assertEquals(List.of("aa xx", "cc zz", "dd ww", "bb yy"), harness.appLines());
        assertEquals("vim-visual-line-mode", harness.modeName());
        harness.keys("d wait-1500");
        assertEquals(List.of("aa xx", "bb yy"), harness.appLines());
    }

    @Test
    void bracketEInAVisualModeAtTheEndOfTheTextDoesNothing() throws IOException {
        List<String> fourLines = List.of("aa xx", "bb yy", "cc zz", "dd ww");
        MousemasterHarness harness = open(fourLines, 2, 3);
        harness.keys("+leftshift v -leftshift j ] e wait-1000");
        assertEquals(fourLines, harness.appLines());
        harness = open(fourLines, 1, 3);
        harness.keys("+leftshift v -leftshift k [ e wait-1000");
        assertEquals(fourLines, harness.appLines());
    }

    /** x waits for the paste of ]e, which comes after the cut. */
    @Test
    void aKeyTypedRightAfterBracketEWaitsForThePaste() throws IOException {
        MousemasterHarness harness = open(List.of("aa xx", "bb yy", "cc zz", "dd ww"), 0, 1);
        harness.keys("] e x wait-3000");
        assertEquals(List.of("bb yy", "a xx", "cc zz", "dd ww"), harness.appLines());
    }

    @Test
    void periodRepeatsAMoveOfALine() throws IOException {
        MousemasterHarness harness = open(List.of("aa xx", "bb yy", "cc zz", "dd ww"), 0, 3);
        harness.keys("] e wait-1000 . wait-1500");
        assertEquals(List.of("bb yy", "cc zz", "aa xx", "dd ww"), harness.appLines());
        assertEquals(middle(2, 0), harness.target());
    }

    /** With four lines, the new empty line stays a gap of one block in the scan. */
    @Test
    void bracketSpaceLeavesTheTargetAtTheStartOfItsLine() throws IOException {
        List<String> fourLines = List.of("aa xx", "bb yy", "cc zz", "dd ww");
        MousemasterHarness harness = open(fourLines, 0, 1);
        harness.keys("] space wait-300");
        assertEquals(List.of("aa xx", "", "bb yy", "cc zz", "dd ww"), harness.appLines());
        assertEquals(middle(0, 0), harness.target());
        harness = open(fourLines, 2, 1);
        harness.keys("[ space wait-300");
        assertEquals(List.of("aa xx", "bb yy", "", "cc zz", "dd ww"), harness.appLines());
        assertEquals(middle(3, 0), harness.target());
    }

    /** The paste puts the target on the y, and x cuts it. The click of p waits 50 ms. */
    @Test
    void aKeyTypedDuringThePasteOfPWaitsForIt() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.setClipboardText("xy");
        harness.keys("p wait-60 x wait-1000");
        assertEquals("The qxuick brown fox", harness.appLines().getFirst());
    }

    @Test
    void ctrlCStopsTheLaterPastesOfACount() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.setClipboardText("xy");
        harness.keys("9 p wait-500 +leftctrl c -leftctrl wait-5000");
        String line = harness.appLines().getFirst();
        assertTrue(line.length() < lines.getFirst().length() + 9 * 2, line);
        assertEquals("vim-mode", harness.modeName());
    }

    /** A second click on the same point would be a double click. */
    @Test
    void aCountRepeatsTheKeysOfPAfterOneClick() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.setClipboardText("xy");
        harness.keys("3 p wait-450");
        assertEquals(List.of(new Point(40, 10), new Point(40, 10)), harness.leftButtonPoints());
    }

    @Test
    void aCountBeforeAnInsertKeyClicksOneTime() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("3 i x wait-100 esc wait-300 j");
        assertEquals(List.of(new Point(40, 10), new Point(40, 10)), harness.leftButtonPoints());
        assertEquals("The xxxquick brown fox", harness.appLines().getFirst());
    }

    /** As in vim: the first pasted line gets the indent of the line of the cursor. */
    @Test
    void bracketPPutsLinesWithTheIndentOfTheLine() throws IOException {
        List<String> indented = List.of("top", "        target here", "end");
        MousemasterHarness harness = open(indented, 1, 8);
        harness.setClipboardText("  aa\n    bb\n");
        harness.keys("] p wait-3000");
        assertEquals(List.of("top", "        target here", "\taa", "\t  bb", "end"),
                harness.appLines());
        harness = open(indented, 1, 8);
        harness.setClipboardText("  aa\n");
        harness.keys("[ p wait-3000");
        assertEquals(List.of("top", "\taa", "        target here", "end"), harness.appLines());
        harness = open(indented, 1, 8);
        harness.setClipboardText("xy");
        harness.keys("] p wait-1500");
        assertEquals("        txyarget here", harness.appLines().get(1));
    }

    /** As in vim: the cursor goes just after the pasted text, or to the line after the lines. */
    @Test
    void gpPutsTheCursorJustAfterThePastedText() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.setClipboardText("xy");
        harness.keys("g p wait-1500");
        assertEquals("The qxyuick brown fox", harness.appLines().getFirst());
        assertEquals(middle(0, 7), harness.target());
        harness = open(lines, 0, 4);
        harness.setClipboardText("xy");
        harness.keys("g +leftshift p -leftshift wait-1500");
        assertEquals("The xyquick brown fox", harness.appLines().getFirst());
        assertEquals(middle(0, 6), harness.target());
        harness = open(lines, 0, 4);
        harness.setClipboardText("xy\n");
        harness.keys("g p wait-1500");
        assertEquals(List.of("The quick brown fox", "xy", "jumps over the dog"),
                harness.appLines());
        assertEquals(middle(2, 0), harness.target());
        harness = open(lines, 0, 4);
        harness.setClipboardText("xy\n");
        harness.keys("g +leftshift p -leftshift wait-1500");
        assertEquals(middle(1, 0), harness.target());
        harness = open(lines, 0, 4);
        harness.setClipboardText("xy");
        harness.keys("3 g p wait-3000");
        assertEquals("The qxyxyxyuick brown fox", harness.appLines().getFirst());
        assertEquals(middle(0, 11), harness.target());
    }

    @Test
    void periodRepeatsAPut() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.setClipboardText("xy");
        harness.keys("p wait-300 j . wait-300");
        assertEquals("jumps oxyver the dog", harness.appLines().get(1));
    }

    /** As in vim: on the last put character, or on the first put line. */
    @Test
    void pAndCapitalPPutTheCursorOnThePutText() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.setClipboardText("xy");
        harness.keys("p wait-300");
        assertEquals(middle(0, 6), harness.target());
        harness.keys("+leftshift p -leftshift wait-300");
        assertEquals("The qxxyyuick brown fox", harness.appLines().getFirst());
        assertEquals(middle(0, 7), harness.target());
        harness = open(lines, 0, 4);
        harness.setClipboardText("new line\n");
        harness.keys("p wait-300");
        assertEquals(middle(1, 0), harness.target());
    }

    /** Two clicks on one point would be a double click. */
    @Test
    void periodAfterPClicksOnThePutText() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.setClipboardText("xy");
        harness.keys("p wait-300 . wait-300");
        assertEquals(List.of(new Point(40, 10), new Point(40, 10), new Point(60, 10),
                new Point(60, 10)), harness.leftButtonPoints());
        assertEquals("The qxyxyuick brown fox", harness.appLines().getFirst());
    }

    @Test
    void theStatusShowsTheKeysOfADeleteThatWaits() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("2 d");
        assertEquals("<table cellpadding=3><tr><td>d2</table>", statusText(harness));
        harness.keys("t");
        assertEquals("<table cellpadding=3><tr><td>d2t</table>", statusText(harness));
    }

    @Test
    void theStatusShowsTheKeysOfAChangeThatWaits() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("c i");
        assertEquals("<table cellpadding=3><tr><td>ci</table>", statusText(harness));
        harness.keys("esc c f");
        assertEquals("<table cellpadding=3><tr><td>cf</table>", statusText(harness));
    }

    /** On fr-azerty, Shift and & type 1. */
    @Test
    void aDigitThatALayoutTypesWithShiftWritesOneDigitInTheLineOfColon() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4, "forced-active-keyboard-layout=fr-azerty");
        harness.keys(": +leftshift & -leftshift");
        assertEquals("1", harness.fieldText());
    }

    /** On US-International (00020409), ' is a dead key. */
    @Test
    void aDeadKeyWaitsOnlyInAPatternOrAReplacementOfTheLineOfColon() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4, "forced-active-keyboard-layout=00020409");
        harness.keys(": '");
        assertEquals("'", harness.fieldText());
        harness.keys("esc : s / ' a");
        assertEquals("á", harness.fieldText());
        harness.keys("/ x / ' g");
        assertEquals("g", harness.fieldText());
    }

    /** On fr-azerty, Shift and é type 2, and the dead key ^ then e type ê. */
    @Test
    void rReplacesWithTheCharacterThatTheLayoutTypes() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4, "forced-active-keyboard-layout=fr-azerty");
        harness.keys("r +leftshift é -leftshift wait-300");
        assertEquals("The 2uick brown fox", harness.appLines().getFirst());
        harness.keys("r ^ e wait-300");
        assertEquals("The êuick brown fox", harness.appLines().getFirst());
    }

    @Test
    void theStatusShowsTheKeysOfAFormatThatWaits() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("g q");
        assertEquals("<table cellpadding=3><tr><td>gq</table>", statusText(harness));
        harness.keys("esc g w 2 i");
        assertEquals("<table cellpadding=3><tr><td>gw2i</table>", statusText(harness));
    }

    @Test
    void dTakesTheMotionsThatSearch() throws IOException {
        assertEquals("The own fox", edited(lines, 0, 4, "d t o"));
        assertEquals("The wn fox", edited(lines, 0, 4, "d f o"));
        assertEquals("The fox", edited(lines, 0, 4, "d / f o x enter"));
    }

    /** ip takes the lines of the paragraph: dip cuts them with their line break. */
    @Test
    void dipCutsTheLinesOfTheParagraph() throws IOException {
        MousemasterHarness harness = open(List.of("aaa bbb", "ccc ddd", "", "eee fff"), 0, 1);
        harness.keys("d i p wait-300");
        assertEquals(List.of("", "eee fff"), harness.appLines());
        assertEquals("aaa bbb\nccc ddd\n", harness.clipboardText());
    }

    @Test
    void periodRepeatsTheLastChangeWithItsText() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("c w a b esc wait-300 j b . wait-300");
        assertEquals(List.of("The ab brown fox", "ab over the dog"), harness.appLines());
    }

    @Test
    void uUndoesAnEditInTheApp() throws IOException {
        MousemasterHarness harness = open(lines, 0, 4);
        harness.keys("d w wait-300 u wait-300");
        assertEquals(lines, harness.appLines());
    }

    /** vim cannot go left of the first character: X there does nothing. */
    @Test
    void capitalXAtTheLineStartDoesNothing() throws IOException {
        assertEquals(lines.get(1), edited(lines, 1, 0, "+leftshift x -leftshift"));
    }

    private static String edited(List<String> appLines, int lineIndex, int column, String keys)
            throws IOException {
        MousemasterHarness harness = open(appLines, lineIndex, column);
        harness.keys(keys + " wait-300");
        assertEquals("vim-mode", harness.modeName(), keys);
        return harness.appLines().get(lineIndex);
    }

    private static int scanCount(MousemasterHarness harness) {
        return Collections.frequency(harness.ranCommands(), new Command.Scan());
    }

    private static List<ResolvedKeyMacroMove> osMoves(String moves) {
        return Arrays.stream(moves.split(" "))
                     .map(move -> new ResolvedKeyMacroMove(Key.ofName(move.substring(1)),
                             move.startsWith("+"), MacroMoveDestination.OS))
                     .toList();
    }

    @Test
    void dotDeletesOneCharacterWhenTheMacroOfXOutlastsTheRepeatDelay() throws IOException {
        MousemasterHarness harness = open(List.of("abcdefgh ij"), 0, 0,
                "_vim-base-mode.key-repeat.delay-millis=50\n");
        harness.keys("x wait-3000 . wait-6000");
        assertEquals(List.of("cdefgh ij"), harness.appLines());
    }

    private static MousemasterHarness open(List<String> appLines, int lineIndex, int column)
            throws IOException {
        return open(appLines, lineIndex, column, "");
    }

    private static MousemasterHarness open(List<String> appLines, int lineIndex, int column,
                                           String properties) throws IOException {
        MousemasterHarness harness = new MousemasterHarness(MousemasterHarness.configurationFile(
                Files.readString(Path.of("src/test/resources/vim-only.properties")) + "\n" +
                properties), List.of());
        harness.showApp(appLines);
        Point middle = middle(lineIndex, column);
        harness.moveMouse((int) middle.x(), (int) middle.y());
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl wait-100");
        return harness;
    }

    private static Point middle(int lineIndex, int column) {
        return new Point(column * MousemasterHarness.columnWidth +
                         MousemasterHarness.columnWidth / 2,
                lineIndex * MousemasterHarness.lineHeight + MousemasterHarness.lineHeight / 2);
    }

}
