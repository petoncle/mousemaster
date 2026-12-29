package mousemaster;

import mousemaster.command.Command;
import mousemaster.keyboard.BuiltInVirtualKey;
import mousemaster.screen.Point;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarkSequenceTest {

    private static final List<String> page = numberedLines("line", 0, 400);
    private static final int barCount = 2;
    private static final Command failure = new Command.StartAnimation("vimfailanimation");
    private static final String pageDown = " +leftctrl f -leftctrl wait-600 ";
    private static final String older = " +leftctrl +o wait-50 -o -leftctrl wait-1500 ";
    private static final String newer = " +leftctrl i -leftctrl wait-1500 ";

    @Test
    void aJumpToAMarkThatIsNotSetSaysSoUntilTheNextKey() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("m a j backtick +a wait-50 -a");
        assertEquals("<table cellpadding=3><tr><td></table>", statusText(harness));
        harness.keys("backtick +b wait-50 -b");
        assertEquals("<table cellpadding=3><tr><td>mark not set</table>", statusText(harness));
        harness.keys("j");
        assertEquals("<table cellpadding=3><tr><td></table>", statusText(harness));
    }

    private static String statusText(MousemasterHarness harness) {
        return harness.drawnIndicator().layerByName().get("status-indicator").text();
    }

    @Test
    void aMarkOnTheScreenIsOneMove() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("m a j j j w backtick a wait-100");
        assertTargetOn(harness, 10, 5);
        assertEquals(List.of(), harness.wheelUnitCounts());
    }

    @Test
    void aMarkOffTheScreenScrollsBackToItsText() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("m a" + pageDown + pageDown + pageDown + "backtick a wait-1500");
        assertTargetOn(harness, 10, 5);
    }

    /** The lines of the mark are also on the screen. */
    @Test
    void aMarkDoesNotGoToACopyOfItsText() throws IOException {
        List<String> lines = new ArrayList<>(page);
        for (int lineIndex = 5; lineIndex < 16; lineIndex++)
            lines.set(lineIndex + 60, lines.get(lineIndex));
        MousemasterHarness harness = open(lines, 10, 5);
        harness.keys("m a" + pageDown + "backtick a wait-1500");
        assertTargetOn(harness, 10, 5);
    }

    /** The recognizer reads a line of signs in another way at each scan. */
    @Test
    void aMarkOnALineAloneGoesBackWhenAScanReadsItInAnotherWay() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.setBlocks(List.of(MousemasterHarness.block(0, 0, "alpha", "bravo"),
                MousemasterHarness.block(0, 80, "***"),
                MousemasterHarness.block(0, 140, "charlie", "delta")));
        harness.moveMouse(new Point(15, 90));
        harness.keys(leaveAndOpen + "m a +leftshift g -leftshift");
        assertEquals(new Point(5, 170), harness.target());
        harness.setBlocks(List.of(MousemasterHarness.block(0, 0, "alpha", "bravo"),
                MousemasterHarness.block(0, 80, "\"\"\""),
                MousemasterHarness.block(0, 140, "charlie", "delta")));
        harness.keys(scan + "backtick a wait-500");
        assertEquals(new Point(15, 90), harness.target());
    }

    /** Each line has 40 words after its number: it is twice as wide as the window. */
    @Test
    void aMarkScrollsBackDownThenAcross() throws IOException {
        List<String> lines = IntStream.range(0, 400)
                .mapToObj(number -> "line " + number + IntStream.range(0, 40)
                        .mapToObj(column -> " w" + number + "c" + column)
                        .collect(Collectors.joining()))
                .toList();
        MousemasterHarness harness = open(lines, 10, 5);
        harness.keys("m a z +leftshift l -leftshift wait-1500 z +leftshift l -leftshift wait-1500" +
                     pageDown + pageDown);
        assertTrue(harness.pageLeftOffset() > 500, String.valueOf(harness.pageLeftOffset()));
        harness.keys("backtick a wait-3000");
        assertEquals(0, harness.pageLeftOffset());
        assertTargetOn(harness, 10, 5);
    }

    @Test
    void quoteAndALetterGoesToTheStartOfTheLineOfTheMark() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("m a" + pageDown + pageDown + "' a wait-1500");
        assertTargetOn(harness, 10, 0);
    }

    @Test
    void aKeyTypedDuringTheScrollOfAMarkRunsAfterTheMark() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("m a" + pageDown + pageDown + "' a j wait-1500");
        assertTargetOn(harness, 11, 0);
    }

    /** The keys do not wait for the scroll here: they change the history during it. */
    @Test
    void aSaveOrAClearDuringTheScrollOfAJumpDoesNotStopIt() throws IOException {
        for (String key : List.of("f8", "f9")) {
            MousemasterHarness harness = open(page, 10, 5, """
                    vim-mode.overlay.buffer-key-events-until-scan=false
                    vim-mode.save.vim-jump-position-history=+f8
                    vim-mode.clear.vim-jump-position-history=+f9
                    """);
            harness.keys("f8" + pageDown + pageDown + pageDown +
                         "+leftctrl +o wait-50 -o -leftctrl " + key + " wait-1500");
            assertTargetOn(harness, 10, 5);
        }
    }

    @Test
    void eachLetterHasItsMarkAndAnUppercaseLetterAnotherOne() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("m a j m b j m +leftshift a -leftshift j backtick a wait-100");
        assertTargetOn(harness, 10, 5);
        harness.keys("backtick b wait-100");
        assertTargetOn(harness, 11, 5);
        harness.keys("backtick +leftshift a -leftshift wait-100");
        assertTargetOn(harness, 12, 5);
    }

    @Test
    void aLetterWithNoMarkFails() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("m a j ' +b wait-50");
        assertTargetOn(harness, 11, 5);
        assertTrue(harness.ranCommands().contains(failure));
    }

    @Test
    void aMarkThatTheUserScrolledOffTheScreenScrollsBack() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("m a");
        for (int scrollIndex = 0; scrollIndex < 3; scrollIndex++) {
            harness.scrollPageByTheUser(240);
            harness.keys("wait-600");
        }
        harness.keys("backtick a wait-1500");
        assertTargetOn(harness, 10, 5);
    }

    private static final String leaveAndOpen =
            " esc wait-100 +leftctrl +leftshift v -leftshift -leftctrl wait-500 ";

    @Test
    void aMarkIsKeptAfterTheVimModeEnds() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("m a" + pageDown + pageDown + leaveAndOpen + "backtick a wait-1500");
        assertTargetOn(harness, 10, 5);
    }

    private static final String scan = " +leftctrl l -leftctrl wait-500 ";

    @Test
    void aMarkIsKeptWhileTheWindowShowsAnotherTab() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("m a" + pageDown + pageDown);
        harness.setPageLines(numberedLines("row", 1000, 400));
        harness.keys(scan + pageDown);
        harness.setPageLines(page);
        harness.scrollPageByTheUser(-368);
        harness.keys("wait-600" + scan + "backtick a wait-1500");
        assertTargetOn(harness, 10, 5);
    }

    /** The first line of the window is at the same point after each Ctrl+F. */
    @Test
    void aMarkSetAgainAtTheSamePointInAnotherTextGoesToTheNewText() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys(pageDown + "m a");
        Point target = harness.target();
        harness.keys("esc");
        harness.setPageLines(numberedLines("row", 1000, 400));
        harness.moveMouse(target);
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl wait-500 m a j " +
                     "backtick +a wait-50 -a");
        assertEquals(target, harness.target());
        assertFalse(harness.ranCommands().contains(failure));
    }

    @Test
    void theJumpsOfTwoTabsAtTheSamePointAreTwoPlaces() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("/ 3 0 enter wait-50");
        harness.setPageLines(numberedLines("line", 1000, 400));
        harness.keys(scan + "/ 1 0 1 0 enter wait-50 / 1 0 3 0 enter wait-50");
        harness.setPageLines(page);
        harness.keys(scan + older + older);
        assertTargetOn(harness, 30, 5);
        harness.keys(older);
        assertTargetOn(harness, 10, 5);
    }

    /** The user scrolls 250 pixels: the two texts have most of their lines in common. */
    @Test
    void aMarkIsKeptWhenTheUserScrollsALittleOutsideTheVimMode() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("m a" + pageDown + pageDown + "esc");
        harness.scrollPageByTheUser(100);
        harness.keys(leaveAndOpen + "backtick a wait-1500");
        assertTargetOn(harness, 10, 5);
    }

    /** Only the bars have text. */
    @Test
    void aMarkOnAPageThatLostItsTextGoesBackToItsPoint() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys(pageDown);
        Point target = harness.target();
        harness.setBlocks(List.of(MousemasterHarness.block(0, 0, "tabs", "address")));
        harness.keys(scan + "m a +leftshift g -leftshift wait-50 backtick a wait-50");
        assertEquals(target, harness.target());
        assertEquals("vim-mode", harness.modeName());
    }

    /** The first copy is read as cody, and the other copy is 41 lines lower. */
    @Test
    void aWordReadInAnotherWayWhenTheVimModeOpensMovesNoMark() throws IOException {
        List<String> lines = new ArrayList<>(page);
        lines.set(95, "copy 95");
        lines.set(136, "copy 136");
        MousemasterHarness harness = open(lines, 10, 5);
        harness.keys("m a" + pageDown + pageDown);
        lines.set(95, "cody 95");
        harness.setPageLines(lines);
        harness.keys(leaveAndOpen + "backtick a wait-1500");
        assertTargetOn(harness, 10, 5);
    }

    /** Four of the seven lines around the mark are in the other tab, 20 lines lower. */
    @Test
    void aMarkFailsInATabWithLinesLikeItsLines() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("m a j");
        List<String> lines = new ArrayList<>(numberedLines("row", 1000, 400));
        for (int lineIndex = 7; lineIndex < 11; lineIndex++)
            lines.set(lineIndex + 20, page.get(lineIndex));
        harness.setPageLines(lines);
        harness.keys(scan + "backtick +a wait-50 -a");
        assertTargetOn(harness, 11, 5);
        assertTrue(harness.ranCommands().contains(failure));
    }

    /** The first three of the seven lines around the mark are the last lines of the other tab. */
    @Test
    void aMarkFailsInATabWithSomeOfItsLinesAtTheEdge() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("m a j");
        List<String> lines = new ArrayList<>(numberedLines("row", 1000, 51));
        for (int lineIndex = 7; lineIndex < 10; lineIndex++)
            lines.set(lineIndex + 41, page.get(lineIndex));
        harness.setPageLines(lines);
        harness.keys(scan);
        Point target = harness.target();
        harness.keys("backtick +a wait-50 -a");
        assertEquals(target, harness.target());
        assertTrue(harness.ranCommands().contains(failure));
    }

    @Test
    void aMarkFailsInAnotherTab() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("m a j");
        harness.setPageLines(numberedLines("row", 1000, 400));
        harness.keys(scan + "backtick +a wait-50");
        assertTargetOn(harness, 11, 5);
        assertTrue(harness.ranCommands().contains(failure));
        assertEquals(List.of(), harness.wheelUnitCounts());
    }

    @Test
    void aMarkGoesToItsTextWhenLinesWereAddedAboveIt() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("m a" + pageDown + pageDown);
        List<String> lines = new ArrayList<>(page);
        lines.addAll(3, numberedLines("new", 2000, 8));
        harness.setPageLines(lines);
        harness.keys(scan + "backtick a wait-1500");
        assertTargetOn(harness, 18, 5);
    }

    @Test
    void aMarkWhoseTextIsGoneFailsAndTheTargetStaysOnTheScreen() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("m a" + pageDown + pageDown);
        List<String> lines = new ArrayList<>(page);
        lines.subList(0, 25).clear();
        lines.addAll(0, numberedLines("changed", 3000, 25));
        harness.setPageLines(lines);
        Point target = harness.target();
        harness.keys("' a wait-1500");
        assertEquals(target, harness.target());
        assertTrue(harness.ranCommands().contains(failure));
    }

    /** Four of the five words are on each line. */
    @Test
    void aMarkInALogGoesToItsLine() throws IOException {
        MousemasterHarness harness =
                open(numberedLines("2026-01-01 INFO server request", 0, 400), 10, 5);
        harness.keys("m a" + pageDown + pageDown + "backtick a wait-1500");
        assertTargetOn(harness, 10, 5);
    }

    @Test
    void ctrlOGoesBackThroughTheJumpsAndCtrlIForward() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("/ 4 5 enter wait-50 / 3 0 enter wait-50");
        assertTargetOn(harness, 30, 5);
        harness.keys(older);
        assertTargetOn(harness, 45, 5);
        harness.keys(older);
        assertTargetOn(harness, 10, 5);
        assertFalse(harness.ranCommands().contains(failure));
        harness.keys(older);
        assertTargetOn(harness, 10, 5);
        assertTrue(harness.ranCommands().contains(failure));
        harness.keys(newer);
        assertTargetOn(harness, 45, 5);
        harness.keys(newer);
        assertTargetOn(harness, 30, 5);
        harness.keys(newer);
        assertTargetOn(harness, 30, 5);
    }

    @Test
    void ctrlOTakesTheMultiplier() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("/ 4 5 enter wait-50 / 3 0 enter wait-50 2" + older);
        assertTargetOn(harness, 10, 5);
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_MULTIPLYING));
    }

    @Test
    void ctrlOScrollsBackToAJump() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("/ 4 5 enter wait-50" + pageDown + pageDown + older);
        assertTargetOn(harness, 10, 5);
        harness.keys(newer);
        assertTargetOn(harness, 92, 0);
    }

    @Test
    void theSameMarkKeyTwiceGoesToThePlaceBeforeTheJumpAndBack() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("/ 4 5 enter wait-50 backtick backtick wait-50");
        assertTargetOn(harness, 10, 5);
        harness.keys("backtick backtick wait-50");
        assertTargetOn(harness, 45, 5);
        harness.keys("' ' wait-50");
        assertTargetOn(harness, 10, 0);
    }

    @Test
    void theSameMarkKeyTwiceGoesBackAfterAMark() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("m a" + pageDown + pageDown + "j j");
        Point target = harness.target();
        harness.keys("backtick a wait-1500 backtick backtick wait-1500");
        assertTargetOn(harness, 94, 0);
        assertEquals(target.x(), harness.target().x());
    }

    /** j and w are not jumps. */
    @Test
    void theKeysThatGoNearSaveNoJump() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("j w j" + older);
        assertTargetOn(harness, 13, 0);
        assertTrue(harness.ranCommands().contains(failure));
    }

    @Test
    void aCanceledSearchSavesNoOtherPlace() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("/ 4 5 enter wait-50 / 3 0 esc wait-50" + older);
        assertTargetOn(harness, 10, 5);
    }

    @Test
    void aMarkIsAMotionOfAnOperator() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("m a j j y ' a wait-100");
        assertEquals("line 10\nline 11\nline 12\n", harness.clipboardText());
        harness.keys("j y backtick a wait-100");
        assertEquals("10", harness.clipboardText());
    }

    /** The scroll goes step by step: each line between the two ends is in a scan. */
    @Test
    void anOperatorCopiesTheTextToAMarkOffTheScreen() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("m a" + pageDown + pageDown + pageDown + "y ' a wait-4000");
        assertEquals(String.join("\n", page.subList(10, 139)) + "\n", harness.clipboardText());
        assertEquals("vim-mode", harness.modeName());
        assertTargetOn(harness, 10, 0);
    }

    @Test
    void anOperatorWithAMarkThatFailsEnds() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("y ' +a wait-50");
        assertEquals("vim-mode", harness.modeName());
        assertEquals("", harness.clipboardText());
    }

    @Test
    void gvSelectsTheLastSelectionAgainInItsKind() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("v j l esc j j g v wait-50");
        assertEquals("vim-visual-mode", harness.modeName());
        assertTargetOn(harness, 11, 6);
        harness.keys("y wait-50");
        assertEquals("10\nline 11", harness.clipboardText());
        harness.keys("+leftshift v -leftshift j esc 5 j g v wait-50");
        assertEquals("vim-visual-line-mode", harness.modeName());
        harness.keys("y wait-50");
        assertEquals("line 10\nline 11\n", harness.clipboardText());
        harness.keys("+leftctrl v -leftctrl l j j esc g v wait-50");
        assertEquals("vim-visual-rectangle-mode", harness.modeName());
        harness.keys("y wait-50");
        assertEquals("li\nli\nli", harness.clipboardText());
    }

    @Test
    void gvAfterACopySelectsTheCopiedText() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("v j y w w g v wait-50");
        assertTargetOn(harness, 11, 5);
        harness.setClipboardText("");
        harness.keys("y wait-50");
        assertEquals("10\nline 1", harness.clipboardText());
    }

    @Test
    void gvScrollsBackToTheSelection() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("v j esc" + pageDown + pageDown + "g v wait-2000 y wait-50");
        assertEquals("10\nline 1", harness.clipboardText());
    }

    @Test
    void theKeyThatLeavesTheVimModeSavesTheSelection() throws IOException {
        MousemasterHarness harness = open(page, 10, 5, "key-alias.vimleavekey=f1\n");
        harness.keys("v j l f1 wait-100");
        assertEquals("idle-mode", harness.modeName());
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl wait-500 g v wait-50 y wait-50");
        assertEquals("10\nline 11", harness.clipboardText());
    }

    /** s, then Enter: the nearest match. */
    @Test
    void sSavesAJump() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("s 3 0 enter wait-50");
        assertTargetOn(harness, 30, 5);
        harness.keys(older);
        assertTargetOn(harness, 10, 5);
    }

    @Test
    void aMarkRemovesTheMultiplier() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("3 m a j 3 backtick a wait-50");
        assertTargetOn(harness, 10, 5);
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_MULTIPLYING));
        harness.keys("3 ' a wait-50");
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_MULTIPLYING));
    }

    @Test
    void theSameMarkKeyTwiceDoesNotUseTheMultiplier() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("/ 4 5 enter wait-50 / 3 0 enter wait-50 2 backtick backtick wait-50");
        assertTargetOn(harness, 45, 5);
        harness.keys("2 ' ' wait-50");
        assertTargetOn(harness, 30, 0);
    }

    /** The search goes 10 pixels away, on the same line. */
    @Test
    void aJumpOnTheLineOfTheLastOneIsTheSamePlace() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("/ 4 5 enter wait-50 l / 3 0 enter wait-50 / 4 5 enter wait-50");
        harness.keys(older + older);
        assertTargetOn(harness, 10, 5);
    }

    @Test
    void aSectionKeyIsAJumpAndAMotion() throws IOException {
        List<String> lines = new ArrayList<>(page);
        lines.set(13, "{ 13");
        MousemasterHarness harness = open(lines, 10, 5);
        harness.keys("y ] ] wait-50");
        assertEquals("10\nline 11\nline 12", harness.clipboardText());
        harness.keys("] ] wait-50");
        assertTargetOn(harness, 13, 0);
        harness.keys(older);
        assertTargetOn(harness, 10, 5);
    }

    /** Line 10 is above the window when the selection ends. */
    @Test
    void gvSelectsFromAnEndThatWasOutOfTheWindow() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("v" + pageDown + pageDown + "esc g v wait-4000 y wait-50");
        assertEquals("10\n" + String.join("\n", page.subList(11, 92)) + "\nl",
                harness.clipboardText());
    }

    @Test
    void gvWithNoSelectionFails() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("g +v wait-50");
        assertEquals("vim-mode", harness.modeName());
        assertTrue(harness.ranCommands().contains(failure));
    }

    /** The page stops at its first line, before that line is at the middle of the window. */
    @Test
    void aMarkAtTheStartOfThePageDoesNotMoveTheOthers() throws IOException {
        MousemasterHarness harness = open(page, 0, 5);
        harness.keys("m a" + pageDown + pageDown + "j m b" + pageDown + pageDown +
                     "backtick a wait-1500 backtick b wait-1500");
        assertTargetOn(harness, 93, 0);
        harness.keys("backtick a wait-1500");
        assertTargetOn(harness, 0, 5);
    }

    /** The scroll between two screens with no text in common is not measured. */
    @Test
    void aMarkOnTheScreenGivesThePlaceOfTheOthersAfterAScrollThatNoScanMeasured()
            throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("m a" + pageDown + pageDown + "m b" + pageDown + pageDown + "esc");
        harness.scrollPageByTheUser(-800);
        harness.keys(leaveAndOpen + "backtick +a wait-50 -a");
        assertTrue(harness.ranCommands().contains(failure));
        harness.keys("backtick b wait-1500 backtick a wait-1500");
        assertTargetOn(harness, 10, 5);
    }

    @Test
    void aMarkOfABarStaysOnItWhenThePageScrollsAndTheMarkOfThePageComesBack()
            throws IOException {
        MousemasterHarness harness = open(page, -1, 0);
        harness.keys("m b j j j m a" + pageDown + pageDown + "backtick b wait-500");
        assertEquals(new Point(5, 30), harness.target());
        harness.keys("backtick a wait-1500");
        assertTargetOn(harness, 2, 0);
    }

    /** The scroll puts the target in the page, then the text of the mark is not there. */
    @Test
    void theTargetGoesBackToTheBarWhenTheTextOfAMarkIsGone() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("m a" + pageDown + pageDown + "/ a d d r e s s enter wait-50");
        Point target = harness.target();
        assertEquals(30, target.y());
        List<String> lines = new ArrayList<>(page);
        lines.subList(0, 25).clear();
        lines.addAll(0, numberedLines("changed", 3000, 25));
        harness.setPageLines(lines);
        harness.keys("backtick a wait-1500");
        assertEquals(target, harness.target());
        assertTrue(harness.ranCommands().contains(failure));
    }

    @Test
    void theTargetStaysWhereItIsUntilTheMarkIsOnTheScreen() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("m a" + pageDown + pageDown + pageDown + "v j j backtick a");
        Point start = harness.target();
        for (int waitIndex = 0; waitIndex < 300 && harness.target().equals(start); waitIndex++)
            harness.keys("wait-10");
        assertTargetOn(harness, 10, 5);
    }

    @Test
    void aMarkScrollsBackInAnAppThatScrollsByWholeNotches() throws IOException {
        MousemasterHarness harness = open(page, 10, 5, 60, true, "");
        harness.keys("m a" + pageDown + pageDown + pageDown + "backtick a wait-2500");
        assertTargetOn(harness, 10, 5);
    }

    @Test
    void theKeysOfARecordingWaitForTheScrollOfAMark() throws IOException {
        MousemasterHarness harness = open(page, 10, 5);
        harness.keys("m b q a ' b j q" + pageDown + pageDown +
                     "+leftshift 2 -leftshift a wait-2500");
        assertTargetOn(harness, 11, 0);
    }

    private static MousemasterHarness open(List<String> lines, int lineIndex, int characterIndex)
            throws IOException {
        return open(lines, lineIndex, characterIndex, "");
    }

    private static MousemasterHarness open(List<String> lines, int lineIndex, int characterIndex,
                                           String properties) throws IOException {
        return open(lines, lineIndex, characterIndex, 300, false, properties);
    }

    private static MousemasterHarness open(List<String> lines, int lineIndex, int characterIndex,
                                           double notchPixelCount, boolean wholeNotches,
                                           String properties) throws IOException {
        MousemasterHarness harness = new MousemasterHarness(MousemasterHarness.configurationFile(
                Files.readString(Path.of("src/test/resources/vim-only.properties")) + "\n" +
                properties), List.of());
        harness.showPage(List.of("tabs", "address"), lines, List.of("status"), notchPixelCount,
                wholeNotches);
        harness.moveMouse(new Point(
                MousemasterHarness.columnWidth * characterIndex +
                MousemasterHarness.columnWidth / 2,
                MousemasterHarness.lineHeight * (lineIndex + barCount) +
                MousemasterHarness.lineHeight / 2));
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl wait-100");
        return harness;
    }

    private static List<String> numberedLines(String words, int firstNumber, int lineCount) {
        return IntStream.range(firstNumber, firstNumber + lineCount)
                        .mapToObj(number -> words + " " + number).toList();
    }

    /** The index of the line in the page and of the character in the line. */
    private static void assertTargetOn(MousemasterHarness harness, int lineIndex,
                                       int characterIndex) {
        Point target = harness.target();
        assertEquals(List.of(lineIndex, characterIndex), List.of(
                Math.floorDiv((int) target.y() + harness.pageOffset(),
                        MousemasterHarness.lineHeight) - barCount,
                (int) target.x() / MousemasterHarness.columnWidth));
        assertTrue(target.y() >= barCount * MousemasterHarness.lineHeight &&
                   target.y() < 1080 - MousemasterHarness.lineHeight, target.toString());
    }

}
