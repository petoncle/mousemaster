package mousemaster;

import mousemaster.indicator.IndicatorLayerConfiguration;
import mousemaster.ocr.TextBlock;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * v, V and Ctrl+V of the vim mode: the range from the place of the key to the target, with a
 * rectangle on each of its lines. Each character has a cell of 10 by 20 pixels. The expected
 * ranges are those of vim 9.2.
 */
class VisualSequenceTest {

    private static final List<String> prose = List.of(
            "The quick brown fox jumps over the lazy dog.",
            "It was the best of times, it was the worst",
            "of times.");
    private static final List<String> page =
            IntStream.rangeClosed(1, 200).mapToObj(number -> "line " + number).toList();
    private static final List<String> code = List.of(
            "if (a) {",
            "    call(b);",
            "}");

    @Test
    void theStatusShowsTheSizeOfTheSelection() throws IOException {
        MousemasterHarness harness = open(0, 4);
        harness.keys("+leftshift v -leftshift");
        assertEquals("<table cellpadding=3><tr><td>1 line</table>", statusText(harness));
        harness.keys("+leftshift v -leftshift v");
        assertEquals("<table cellpadding=3><tr><td>1 character</table>", statusText(harness));
        harness.keys("l l");
        assertEquals("<table cellpadding=3><tr><td>3 characters</table>", statusText(harness));
        harness.keys("j");
        assertEquals("<table cellpadding=3><tr><td>2 lines</table>", statusText(harness));
        harness.keys("+leftctrl v -leftctrl");
        assertEquals("<table cellpadding=3><tr><td>2 lines, 3 columns</table>",
                statusText(harness));
        harness.keys("h h");
        assertEquals("<table cellpadding=3><tr><td>2 lines, 1 column</table>",
                statusText(harness));
        harness.keys("+leftshift v -leftshift");
        assertEquals("<table cellpadding=3><tr><td>2 lines</table>", statusText(harness));
        harness.keys("5");
        assertEquals("<table cellpadding=3><tr><td>5</table>", statusText(harness));
        harness.keys("i");
        assertEquals("<table cellpadding=3><tr><td>5i</table>", statusText(harness));
    }

    /** The rectangle has 5 columns of the first block and 4 of the second. */
    @Test
    void theStatusShowsTheRowsOfARectangleOfTwoBlocks() throws IOException {
        MousemasterHarness harness = openTwo("+leftctrl v -leftctrl $ l e j");
        assertEquals("<table cellpadding=3><tr><td>2 lines, 9 columns</table>",
                statusText(harness));
    }

    @Test
    void theStatusCountsTheLinesThatAScrollMovedOutOfTheWindow() throws IOException {
        MousemasterHarness harness = openPage(4, 5);
        harness.keys("v +leftctrl d -leftctrl wait-600 +leftctrl d -leftctrl wait-600");
        String status = statusText(harness);
        harness.keys("y");
        assertEquals("<table cellpadding=3><tr><td>" +
                     harness.clipboardText().lines().count() + " lines</table>", status);
    }

    @Test
    void vAndTwoLsSelectThreeCharacters() throws IOException {
        MousemasterHarness harness = open(0, 4);
        harness.keys("v l l");
        assertEquals("vim-visual-mode", harness.modeName());
        assertEquals(List.of(new Rectangle(40, 0, 30, 20)), rangeRectangles(harness));
    }

    @Test
    void vAndTwoHsSelectFromTheTargetToThePlaceOfV() throws IOException {
        MousemasterHarness harness = open(0, 6);
        harness.keys("v h h");
        assertEquals(List.of(new Rectangle(40, 0, 30, 20)), rangeRectangles(harness));
    }

    @Test
    void vAndJSelectToTheSameColumnOfTheNextLine() throws IOException {
        MousemasterHarness harness = open(0, 4);
        harness.keys("v j");
        assertEquals(List.of(new Rectangle(40, 0, 400, 20), new Rectangle(0, 20, 50, 20)),
                rangeRectangles(harness));
    }

    @Test
    void capitalVAndJSelectTwoFullLines() throws IOException {
        MousemasterHarness harness = open(0, 4);
        harness.keys("+leftshift v -leftshift j");
        assertEquals("vim-visual-line-mode", harness.modeName());
        assertEquals(List.of(new Rectangle(0, 0, 440, 20), new Rectangle(0, 20, 420, 20)),
                rangeRectangles(harness));
    }

    @Test
    void ctrlVAndJLSelectARectangle() throws IOException {
        MousemasterHarness harness = open(0, 4);
        harness.keys("+leftctrl v -leftctrl j l");
        assertEquals("vim-visual-rectangle-mode", harness.modeName());
        assertEquals(List.of(new Rectangle(40, 0, 20, 20), new Rectangle(40, 20, 20, 20)),
                rangeRectangles(harness));
    }

    @Test
    void oGoesToTheOtherEnd() throws IOException {
        MousemasterHarness harness = open(0, 5);
        harness.keys("v l l o");
        assertEquals(new Point(55, 10), harness.target());
        assertEquals(List.of(new Rectangle(50, 0, 30, 20)), rangeRectangles(harness));
        harness.keys("h");
        assertEquals(List.of(new Rectangle(40, 0, 40, 20)), rangeRectangles(harness));
    }

    @Test
    void capitalOGoesToTheOtherCornerOfTheLineOfTheTarget() throws IOException {
        MousemasterHarness harness = open(1, 0);
        harness.keys("+leftctrl v -leftctrl j l +leftshift o -leftshift");
        assertEquals(new Point(5, 50), harness.target());
        assertEquals(List.of(new Rectangle(0, 20, 20, 20), new Rectangle(0, 40, 20, 20)),
                rangeRectangles(harness));
    }

    @Test
    void capitalOAfterVGoesToTheOtherEnd() throws IOException {
        MousemasterHarness harness = open(0, 4);
        harness.keys("v j l +leftshift o -leftshift");
        assertEquals(new Point(45, 10), harness.target());
        assertEquals(List.of(new Rectangle(40, 0, 400, 20), new Rectangle(0, 20, 60, 20)),
                rangeRectangles(harness));
    }

    @Test
    void aSwitchBetweenTwoKindsKeepsTheOtherEnd() throws IOException {
        MousemasterHarness harness = open(0, 4);
        harness.keys("v j +leftshift v -leftshift");
        assertEquals("vim-visual-line-mode", harness.modeName());
        assertEquals(List.of(new Rectangle(0, 0, 440, 20), new Rectangle(0, 20, 420, 20)),
                rangeRectangles(harness));
        harness.keys("v");
        assertEquals("vim-visual-mode", harness.modeName());
        assertEquals(List.of(new Rectangle(40, 0, 400, 20), new Rectangle(0, 20, 50, 20)),
                rangeRectangles(harness));
    }

    @Test
    void escapeAndTheKeyOfTheKindGoBackToTheNormalMode() throws IOException {
        MousemasterHarness harness = open(0, 4);
        harness.keys("v l esc");
        assertEquals("vim-mode", harness.modeName());
        assertEquals(List.of(), rangeRectangles(harness));
        harness.keys("v v");
        assertEquals("vim-mode", harness.modeName());
        harness.keys("+leftshift v v -leftshift");
        assertEquals("vim-mode", harness.modeName());
        harness.keys("+leftctrl v v -leftctrl");
        assertEquals("vim-mode", harness.modeName());
    }

    @Test
    void aNewVStartsTheRangeAtTheTarget() throws IOException {
        MousemasterHarness harness = open(0, 5);
        harness.keys("v l esc l v");
        assertEquals(List.of(new Rectangle(70, 0, 10, 20)), rangeRectangles(harness));
    }

    /** Line 27, where v was pressed, is the 26th line of the screen after Ctrl+E. */
    @Test
    void aScrollKeepsTheOtherEndOnItsText() throws IOException {
        MousemasterHarness harness = openPage(26, 5);
        harness.keys("v j +leftctrl e -leftctrl wait-600");
        assertEquals(20, harness.pageOffset());
        assertEquals(List.of(new Rectangle(50, 500, 20, 20), new Rectangle(0, 520, 60, 20)),
                rangeRectangles(harness));
    }

    /** After Ctrl+D, the range goes from line 5, out of the window, to line 32. */
    @Test
    void aRangeOutOfTheWindowShowsFromTheFirstLineOfTheWindow() throws IOException {
        MousemasterHarness harness = openPage(4, 5);
        harness.keys("v +leftctrl d -leftctrl wait-600");
        assertEquals(540, harness.pageOffset());
        List<Rectangle> rangeRectangles = rangeRectangles(harness);
        assertEquals(new Rectangle(0, 0, 70, 20), rangeRectangles.getFirst());
        assertEquals(new Rectangle(0, 80, 60, 20), rangeRectangles.getLast());
    }

    /** y copies the lines of the three screens: from line 5 to line 59. */
    @Test
    void yCopiesTheLinesThatTheScrollsMovedOutOfTheWindow() throws IOException {
        MousemasterHarness harness = openPage(4, 5);
        harness.keys("v +leftctrl d -leftctrl wait-600 +leftctrl d -leftctrl wait-600 y");
        assertEquals(1080, harness.pageOffset());
        assertEquals("5\n" + String.join("\n", page.subList(5, 58)) + "\nline 5",
                harness.clipboardText());
    }

    /** The first scroll of Ctrl+D is half a notch: the top of the window cuts line 8. */
    @Test
    void aLineThatTheEdgeOfTheWindowCutsIsCopiedOneTime() throws IOException {
        MousemasterHarness harness = openPage(4, 5);
        harness.setCutLinesRead(true);
        harness.keys("v +leftctrl d -leftctrl wait-600 +leftctrl d -leftctrl wait-600 y");
        assertEquals("5\n" + String.join("\n", page.subList(5, 58)) + "\nline 5",
                harness.clipboardText());
    }

    /** A scroll of 30 pixels more: the top of the window cuts line 29, which the range kept. */
    @Test
    void aCutLineThatTheRangeKeptIsNotInItsShownPart() throws IOException {
        MousemasterHarness harness = openPage(4, 5);
        harness.setCutLinesRead(true);
        harness.keys("v +leftctrl d -leftctrl wait-600");
        harness.scrollPageByTheUser(12);
        harness.keys("wait-600 y");
        assertEquals(570, harness.pageOffset());
        assertEquals("5\n" + String.join("\n", page.subList(5, 31)) + "\nline 3",
                harness.clipboardText());
    }

    /** A scroll of the user moves line 56 of the kept lines to the bottom edge of the window. */
    @Test
    void aLineThatTheBottomOfTheWindowCutsStaysInTheRange() throws IOException {
        MousemasterHarness harness = openPage(4, 5);
        harness.keys("+leftctrl d -leftctrl wait-600 +leftctrl d -leftctrl wait-600 v " +
                     "+leftctrl u -leftctrl wait-600 +leftctrl u -leftctrl wait-600");
        harness.scrollPageByTheUser(12);
        harness.keys("wait-600 y");
        assertEquals(30, harness.pageOffset());
        assertEquals("5\n" + String.join("\n", page.subList(5, 58)) + "\nline 5",
                harness.clipboardText());
    }

    @Test
    void aNewRangeHasNoLineOfTheLastOne() throws IOException {
        MousemasterHarness harness = openPage(4, 5);
        harness.keys("v +leftctrl d -leftctrl wait-600 esc v l y");
        assertEquals("32", harness.clipboardText());
    }

    /** The same range from its other end: v on line 59, then two Ctrl+U to line 5. */
    @Test
    void yCopiesTheLinesThatTheScrollsMovedOutOfTheWindowBelow() throws IOException {
        MousemasterHarness harness = openPage(4, 5);
        harness.keys("+leftctrl d -leftctrl wait-600 +leftctrl d -leftctrl wait-600 v " +
                     "+leftctrl u -leftctrl wait-600 +leftctrl u -leftctrl wait-600 y");
        assertEquals(0, harness.pageOffset());
        assertEquals("5\n" + String.join("\n", page.subList(5, 58)) + "\nline 5",
                harness.clipboardText());
    }

    @Test
    void aScanOfAnotherTextLosesTheRange() throws IOException {
        MousemasterHarness harness = open(0, 5);
        harness.keys("v l l");
        harness.setBlocks(List.of(MousemasterHarness.block(0, 0, "Anotherpage")));
        harness.keys("+leftctrl l -leftctrl wait-100");
        assertTrue(statusText(harness).contains("the selection is gone"));
        assertEquals(List.of(new Rectangle(70, 0, 10, 20)), rangeRectangles(harness));
        harness.keys("h");
        assertFalse(statusText(harness).contains("the selection is gone"));
    }

    private static MousemasterHarness openPage(int lineIndex, int characterIndex)
            throws IOException {
        MousemasterHarness harness = new MousemasterHarness(
                Path.of("src/test/resources/vim-only.properties"), List.of());
        harness.showPage(page, 300, false);
        harness.moveMouse(MousemasterHarness.columnWidth * characterIndex +
                          MousemasterHarness.columnWidth / 2,
                MousemasterHarness.lineHeight * lineIndex +
                MousemasterHarness.lineHeight / 2);
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl wait-100");
        return harness;
    }

    /** The selection has all the text between its ends. The rectangle has only the row. */
    @Test
    void aSelectionThatGoesToTheNextColumnCopiesTheTextBetweenAndARectangleItsRow()
            throws IOException {
        assertEquals("two\nthree\nred\ng", copiedFromTwo("v $ l y"));
        assertEquals("two\tg", copiedFromTwo("+leftctrl v -leftctrl $ l y"));
        assertEquals("two\tgree\nthree\tblue",
                copiedFromTwo("+leftctrl v -leftctrl $ l e j y"));
    }

    /** The o of two is in column 3, and green starts in column 1 of its block. */
    @Test
    void aRectangleOfTwoBlocksHasNoSpacesBeforeTheTextOfTheFirst() throws IOException {
        assertEquals("o\tg", copiedFromTwo("l l +leftctrl v -leftctrl l y"));
    }

    /**
     * Rome has no second cell. Paris is beside the middle of the two lines big and old, and old
     * is below the rectangle.
     */
    @Test
    void aRectangleOfATableHasALineForEachRowAndKeepsTheColumns() throws IOException {
        MousemasterHarness harness = new MousemasterHarness(
                Path.of("src/test/resources/vim-only.properties"), List.of(
                MousemasterHarness.block(0, 0, "Rome"), MousemasterHarness.block(400, 2, "Italy"),
                MousemasterHarness.block(0, 50, "Paris"),
                MousemasterHarness.block(200, 40, "big", "old"),
                MousemasterHarness.block(400, 50, "Franc")));
        harness.moveMouse(5, 10);
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl wait-200 " +
                     "+leftctrl v -leftctrl / o l d enter wait-100 l l l $ y");
        assertEquals("Rome\t\tItaly\n\tbig\nParis\t\tFranc", harness.clipboardText());
    }

    /** The o of two ends at 70 pixels, and three starts at 65. */
    @Test
    void aRectangleKeepsTheTextOfTwoBlocksThatOverlap() throws IOException {
        MousemasterHarness harness = new MousemasterHarness(
                Path.of("src/test/resources/vim-only.properties"), List.of(
                MousemasterHarness.block(0, 0, "one two"),
                MousemasterHarness.block(65, 0, "three")));
        harness.moveMouse(5, 10);
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl wait-200 " +
                     "+leftctrl v -leftctrl / h r e e enter wait-100 $ y");
        assertEquals("one two\nthree", harness.clipboardText());
    }

    @Test
    void theLineEndsOfARectangleAreThoseOfItsBlock() throws IOException {
        assertEquals("two\nthree", copiedFromTwo("+leftctrl v -leftctrl j $ y"));
    }

    private static String copiedFromTwo(String keys) throws IOException {
        return openTwo(keys).clipboardText();
    }

    private static MousemasterHarness openTwo(String keys) throws IOException {
        MousemasterHarness harness = new MousemasterHarness(
                Path.of("src/test/resources/vim-only.properties"), List.of(
                MousemasterHarness.block(0, 0, "one", "two", "three"),
                MousemasterHarness.block(300, 0, "red", "green", "blue")));
        harness.moveMouse(5, 30);
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl wait-200 " + keys);
        return harness;
    }

    @Test
    void fInAVisualModeGoesBackToItAndGrowsTheRange() throws IOException {
        MousemasterHarness harness = open(0, 4);
        harness.keys("v f o");
        assertEquals("vim-visual-mode", harness.modeName());
        assertEquals(List.of(new Rectangle(40, 0, 90, 20)), rangeRectangles(harness));
    }

    @Test
    void ctrlWInAVisualModeGoesBackToItAndGrowsTheRange() throws IOException {
        MousemasterHarness harness = new MousemasterHarness(
                Path.of("src/test/resources/vim-only.properties"),
                List.of(MousemasterHarness.block(0, 0, "ab"),
                        MousemasterHarness.block(0, 100, "cd")));
        harness.moveMouse(5, 10);
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl v +leftctrl w -leftctrl j");
        assertEquals("vim-visual-mode", harness.modeName());
        assertEquals(List.of(new Rectangle(0, 0, 20, 20), new Rectangle(0, 100, 10, 20)),
                rangeRectangles(harness));
    }

    /** u starts at pixel 50, and c ends at pixel 79. */
    @Test
    void enterDragsAcrossTheRangeAndGoesToIdleMode() throws IOException {
        MousemasterHarness harness = open(0, 5);
        harness.passedKeyEvents().clear();
        harness.keys("v l l enter wait-300");
        assertEquals(List.of(new Point(50, 10), new Point(79, 10)), harness.leftButtonPoints());
        assertEquals("idle-mode", harness.modeName());
        assertEquals(List.of(), harness.passedKeyEvents());
    }

    /** Ctrl+D moves the start of the selection out of the window, and Ctrl+U its end. */
    @Test
    void enterDoesNotDragWhenAScrollMovedAnEndOfTheRangeOutOfTheWindow() throws IOException {
        MousemasterHarness harness = openPage(4, 5);
        harness.keys("v +leftctrl d -leftctrl wait-600 enter wait-300");
        assertEquals(List.of(), harness.leftButtonPoints());
        assertEquals("vim-visual-mode", harness.modeName());
        harness = openPage(30, 5);
        harness.keys("+leftctrl d -leftctrl wait-600 v +leftctrl u -leftctrl wait-600 " +
                     "enter wait-300");
        assertEquals(List.of(), harness.leftButtonPoints());
        harness = openPage(4, 5);
        harness.keys("v j enter wait-300");
        assertEquals(2, harness.leftButtonPoints().size());
    }

    /** The burst of a drop, as a configuration draws it. */
    @Test
    void theReleaseOfADragArrivesInTheVimModeBeforeItCloses() throws IOException {
        MousemasterHarness harness = open(prose, 0, 5, "drop-animation.duration-millis=500",
                "_vim-base-mode.start.drop-animation=_{vimdragging} -isleftmousepressed");
        harness.keys("v l l enter wait-300");
        assertEquals("idle-mode", harness.modeName());
        assertTrue(harness.pressedKeys().stream()
                          .anyMatch(key -> key.name().equals("dropanimation")));
    }

    @Test
    void dollarTakesTheRectangleToTheEndOfEachLine() throws IOException {
        MousemasterHarness harness = open(0, 40);
        harness.keys("+leftctrl v -leftctrl j $");
        assertEquals(List.of(new Rectangle(400, 0, 40, 20), new Rectangle(400, 20, 20, 20)),
                rangeRectangles(harness));
        harness.keys("h");
        assertEquals(List.of(new Rectangle(400, 0, 10, 20), new Rectangle(400, 20, 10, 20)),
                rangeRectangles(harness));
    }

    /** 80 k go from line 113 to line 33, and lines 100 to 113 have 8 characters. */
    @Test
    void theKeptLinesOfARectangleAfterDollarGoToTheirEnds() throws IOException {
        MousemasterHarness harness = openPage(4, 0);
        harness.keys("+leftctrl d -leftctrl wait-600 +leftctrl d -leftctrl wait-600 " +
                     "+leftctrl d -leftctrl wait-600 +leftctrl d -leftctrl wait-600 " +
                     "+leftctrl v -leftctrl $ 8 0 k wait-2000 y");
        assertEquals(String.join("\n", page.subList(32, 113)), harness.clipboardText());
    }

    @Test
    void aSearchInAVisualModeGrowsTheRangeToTheMatch() throws IOException {
        MousemasterHarness harness = open(0, 4);
        harness.keys("v / f o x enter");
        assertEquals("vim-visual-mode", harness.modeName());
        assertEquals(new Point(165, 10), harness.target());
        assertEquals(List.of(new Rectangle(40, 0, 130, 20)), rangeRectangles(harness));
    }

    @Test
    void yCopiesTheRangeAndGoesToItsStart() throws IOException {
        MousemasterHarness harness = open(0, 5);
        harness.keys("v l l y");
        assertEquals("uic", harness.clipboardText());
        assertEquals("vim-mode", harness.modeName());
        assertEquals(new Point(55, 10), harness.target());
    }

    @Test
    void aCopyOfTwoLinesHasTheEndOfTheFirstAndTheStartOfTheSecond() throws IOException {
        MousemasterHarness harness = open(0, 35);
        harness.keys("v j y");
        assertEquals("lazy dog.\nIt was the best of times, it was the", harness.clipboardText());
    }

    @Test
    void aCopyOfTwoBlocksSideBySideHasTheirLinesInTheReadingOrder() throws IOException {
        MousemasterHarness harness = new MousemasterHarness(
                Path.of("src/test/resources/vim-only.properties"),
                List.of(MousemasterHarness.block(0, 0, "left one", "left two"),
                        MousemasterHarness.block(400, 0, "right one", "right two")));
        harness.moveMouse(5, 10);
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl " +
                     "v +leftctrl w -leftctrl l y");
        assertEquals("left one\nleft two\nr", harness.clipboardText());
    }

    @Test
    void aCopyOfTwoLinesKeepsTheIndentationOfTheSecond() throws IOException {
        MousemasterHarness harness = open(code, 0, 0);
        harness.keys("v j y");
        assertEquals("if (a) {\n    c", harness.clipboardText());
    }

    @Test
    void aCopyOfFullLinesKeepsTheirIndentation() throws IOException {
        MousemasterHarness harness = open(code, 1, 4);
        harness.keys("+leftshift v -leftshift j y");
        assertEquals("    call(b);\n}\n", harness.clipboardText());
        harness.keys("v j +leftshift y -leftshift");
        assertEquals("    call(b);\n}\n", harness.clipboardText());
    }

    @Test
    void aCopyOfARectangleHasALineForEachOfItsLines() throws IOException {
        MousemasterHarness harness = open(0, 4);
        harness.keys("+leftctrl v -leftctrl j l y");
        assertEquals("qu\nas", harness.clipboardText());
    }

    /** The vim file has no key for range-end: F12 runs it here. */
    @Test
    void rangeEndMovesTheTargetAndKeepsTheRange() throws IOException {
        MousemasterHarness harness =
                openWithLine("vim-visual-mode.move-target-to.range-end=+f12");
        harness.keys("v l l o f12");
        assertEquals(new Point(75, 10), harness.target());
        assertEquals(List.of(new Rectangle(50, 0, 30, 20)), rangeRectangles(harness));
    }

    @Test
    void moveToRangeEndMovesOnlyAMouseThatDoesNotFollowTheTarget() throws IOException {
        MousemasterHarness harness = openWithLine("vim-visual-mode.mouse.follows=none\n" +
                                                  "vim-visual-mode.move-to.range-end=+f12");
        harness.keys("v l l o f12");
        assertEquals(new Point(75, 10), harness.mouse());
        assertEquals(new Point(55, 10), harness.target());
        assertEquals(List.of(new Rectangle(50, 0, 30, 20)), rangeRectangles(harness));
    }

    @Test
    void copyRangeWithoutAUiOcrOverlayCopiesNothing() throws IOException {
        MousemasterHarness harness = openWithLine("idle-mode.copy.range=+f12");
        harness.keys("esc f12");
        assertEquals("idle-mode", harness.modeName());
        assertEquals("", harness.clipboardText());
    }

    private static MousemasterHarness openWithLine(String line) throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(
                Files.readString(Path.of("src/test/resources/vim-only.properties")) +
                "\n" + line + "\n");
        MousemasterHarness harness = new MousemasterHarness(configurationPath,
                List.of(MousemasterHarness.block(0, 0, prose.toArray(String[]::new))));
        harness.moveMouse(55, 10);
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl");
        return harness;
    }

    @Test
    void theStatusBarShowsTheCopiedTextUntilTheNextKey() throws IOException {
        MousemasterHarness harness = open(code, 1, 4);
        harness.keys("v l l y");
        assertTrue(statusText(harness).contains("<td>copied cal</table>"));
        harness.keys("+leftshift v -leftshift j y");
        assertTrue(statusText(harness).contains("<td>copied &nbsp;&nbsp;&nbsp;&nbsp;call(b);&nbsp;}</table>"));
        harness.keys("l");
        assertFalse(statusText(harness).contains("copied"));
    }

    @Test
    void theCopiedTextFlashes() throws IOException {
        MousemasterHarness harness = open(0, 5);
        harness.keys("v l l y wait-100");
        IndicatorLayerConfiguration layer =
                harness.drawnIndicator().layerByName().get("copy-indicator");
        assertTrue(layer.enabled());
        assertEquals(List.of(new Rectangle(50, 0, 30, 20)),
                harness.drawnRectanglesByArea().get(layer.area()));
        harness.keys("wait-400");
        assertFalse(harness.drawnIndicator().layerByName().get("copy-indicator").enabled());
    }

    /** Gaps of 10 between the lines: the cells of two lines meet in the middle of the gap. */
    @Test
    void theLinesOfARangeMeetAndItsFirstAndLastEdgesAreOnTheLetters() throws IOException {
        MousemasterHarness harness = new MousemasterHarness(
                MousemasterHarness.configurationFile(
                        Files.readString(Path.of("src/test/resources/vim-only.properties"))),
                List.of(new TextBlock(List.of(
                        List.of(TextHintTest.word("ab", new Rectangle(0, 0, 20, 20))),
                        List.of(TextHintTest.word("cd", new Rectangle(0, 30, 20, 20))),
                        List.of(TextHintTest.word("ef", new Rectangle(0, 60, 20, 20)))))));
        harness.moveMouse(5, 10);
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl v j");
        assertEquals(List.of(new Rectangle(0, 0, 20, 25), new Rectangle(0, 25, 10, 25)),
                rangeRectangles(harness));
        harness.keys("k");
        assertEquals(List.of(new Rectangle(0, 0, 10, 20)), rangeRectangles(harness));
    }

    private static String statusText(MousemasterHarness harness) {
        return harness.drawnIndicator().layerByName().get("status-indicator").text();
    }

    private static List<Rectangle> rangeRectangles(MousemasterHarness harness) {
        IndicatorLayerConfiguration layer =
                harness.drawnIndicator().layerByName().get("range-indicator");
        return layer.enabled() ?
                harness.drawnRectanglesByArea().getOrDefault(layer.area(), List.of()) :
                List.of();
    }

    private static MousemasterHarness open(int lineIndex, int characterIndex)
            throws IOException {
        return open(prose, lineIndex, characterIndex);
    }

    private static MousemasterHarness open(List<String> lines, int lineIndex,
                                           int characterIndex, String... properties)
            throws IOException {
        MousemasterHarness harness = new MousemasterHarness(
                MousemasterHarness.configurationFile(
                        Files.readString(Path.of("src/test/resources/vim-only.properties")) +
                        "\n" + String.join("\n", properties) + "\n"),
                List.of(MousemasterHarness.block(0, 0, lines.toArray(String[]::new))));
        harness.moveMouse(MousemasterHarness.columnWidth * characterIndex +
                          MousemasterHarness.columnWidth / 2,
                MousemasterHarness.lineHeight * lineIndex +
                MousemasterHarness.lineHeight / 2);
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl");
        return harness;
    }

}
