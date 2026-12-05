package mousemaster;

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
    private static final List<String> code = List.of(
            "if (a) {",
            "    call(b);",
            "}");

    @Test
    void vAndTwoLsSelectThreeCharacters() throws IOException {
        MousemasterHarness harness = open(1, 5);
        harness.keys("v l l");
        assertEquals("vim-visual-mode", harness.modeName());
        assertEquals(List.of(new Rectangle(40, 0, 30, 20)), rangeRectangles(harness));
    }

    @Test
    void vAndTwoHsSelectFromTheTargetToThePlaceOfV() throws IOException {
        MousemasterHarness harness = open(1, 7);
        harness.keys("v h h");
        assertEquals(List.of(new Rectangle(40, 0, 30, 20)), rangeRectangles(harness));
    }

    @Test
    void vAndJSelectToTheSameColumnOfTheNextLine() throws IOException {
        MousemasterHarness harness = open(1, 5);
        harness.keys("v j");
        assertEquals(List.of(new Rectangle(40, 0, 400, 20), new Rectangle(0, 20, 50, 20)),
                rangeRectangles(harness));
    }

    @Test
    void capitalVAndJSelectTwoFullLines() throws IOException {
        MousemasterHarness harness = open(1, 5);
        harness.keys("+leftshift v -leftshift j");
        assertEquals("vim-visual-line-mode", harness.modeName());
        assertEquals(List.of(new Rectangle(0, 0, 440, 20), new Rectangle(0, 20, 420, 20)),
                rangeRectangles(harness));
    }

    @Test
    void ctrlVAndJLSelectARectangle() throws IOException {
        MousemasterHarness harness = open(1, 5);
        harness.keys("+leftctrl v -leftctrl j l");
        assertEquals("vim-visual-rectangle-mode", harness.modeName());
        assertEquals(List.of(new Rectangle(40, 0, 20, 20), new Rectangle(40, 20, 20, 20)),
                rangeRectangles(harness));
    }

    @Test
    void oGoesToTheOtherEnd() throws IOException {
        MousemasterHarness harness = open(1, 6);
        harness.keys("v l l o");
        assertEquals(new Point(55, 10), harness.target());
        assertEquals(List.of(new Rectangle(50, 0, 30, 20)), rangeRectangles(harness));
        harness.keys("h");
        assertEquals(List.of(new Rectangle(40, 0, 40, 20)), rangeRectangles(harness));
    }

    @Test
    void capitalOGoesToTheOtherCornerOfTheLineOfTheTarget() throws IOException {
        MousemasterHarness harness = open(2, 1);
        harness.keys("+leftctrl v -leftctrl j l +leftshift o -leftshift");
        assertEquals(new Point(5, 50), harness.target());
        assertEquals(List.of(new Rectangle(0, 20, 20, 20), new Rectangle(0, 40, 20, 20)),
                rangeRectangles(harness));
    }

    @Test
    void capitalOAfterVGoesToTheOtherEnd() throws IOException {
        MousemasterHarness harness = open(1, 5);
        harness.keys("v j l +leftshift o -leftshift");
        assertEquals(new Point(45, 10), harness.target());
        assertEquals(List.of(new Rectangle(40, 0, 400, 20), new Rectangle(0, 20, 60, 20)),
                rangeRectangles(harness));
    }

    @Test
    void aSwitchBetweenTwoKindsKeepsTheOtherEnd() throws IOException {
        MousemasterHarness harness = open(1, 5);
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
        MousemasterHarness harness = open(1, 5);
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
        MousemasterHarness harness = open(1, 6);
        harness.keys("v l esc l v");
        assertEquals(List.of(new Rectangle(70, 0, 10, 20)), rangeRectangles(harness));
    }

    /** Line 27, where v was pressed, is the 26th line of the screen after Ctrl+E. */
    @Test
    void aScrollKeepsTheOtherEndOnItsText() throws IOException {
        MousemasterHarness harness = new MousemasterHarness(
                Path.of("src/test/resources/vim-only.properties"), List.of());
        harness.showPage(IntStream.rangeClosed(1, 200).mapToObj(number -> "line " + number)
                                  .toList(), 300, false);
        harness.moveMouse(55, 530);
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl wait-100 " +
                     "v j +leftctrl e -leftctrl wait-600");
        assertEquals(20, harness.pageOffset());
        assertEquals(List.of(new Rectangle(50, 500, 20, 20), new Rectangle(0, 520, 60, 20)),
                rangeRectangles(harness));
    }

    @Test
    void fInAVisualModeGoesBackToItAndGrowsTheRange() throws IOException {
        MousemasterHarness harness = open(1, 5);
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

    @Test
    void aSearchInAVisualModeGrowsTheRangeToTheMatch() throws IOException {
        MousemasterHarness harness = open(1, 5);
        harness.keys("v / f o x enter");
        assertEquals("vim-visual-mode", harness.modeName());
        assertEquals(new Point(165, 10), harness.target());
        assertEquals(List.of(new Rectangle(40, 0, 130, 20)), rangeRectangles(harness));
    }

    @Test
    void yCopiesTheRangeAndGoesToItsStart() throws IOException {
        MousemasterHarness harness = open(1, 6);
        harness.keys("v l l y");
        assertEquals("uic", harness.clipboardText());
        assertEquals("vim-mode", harness.modeName());
        assertEquals(new Point(55, 10), harness.target());
    }

    @Test
    void aCopyOfTwoLinesHasTheEndOfTheFirstAndTheStartOfTheSecond() throws IOException {
        MousemasterHarness harness = open(1, 36);
        harness.keys("v j y");
        assertEquals("lazy dog.\nIt was the best of times, it was the", harness.clipboardText());
    }

    @Test
    void aCopyOfTwoLinesKeepsTheIndentationOfTheSecond() throws IOException {
        MousemasterHarness harness = open(code, 1, 1);
        harness.keys("v j y");
        assertEquals("if (a) {\n    c", harness.clipboardText());
    }

    @Test
    void aCopyOfFullLinesKeepsTheirIndentation() throws IOException {
        MousemasterHarness harness = open(code, 2, 5);
        harness.keys("+leftshift v -leftshift j y");
        assertEquals("    call(b);\n}\n", harness.clipboardText());
        harness.keys("v j +leftshift y -leftshift");
        assertEquals("    call(b);\n}\n", harness.clipboardText());
    }

    @Test
    void aCopyOfARectangleHasALineForEachOfItsLines() throws IOException {
        MousemasterHarness harness = open(1, 5);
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
    void copyRangeWithoutAUiOcrOverlayCopiesNothing() throws IOException {
        MousemasterHarness harness = openWithLine("idle-mode.copy.range=+f12");
        harness.keys("esc f12");
        assertEquals("idle-mode", harness.modeName());
        assertEquals("", harness.clipboardText());
    }

    private static MousemasterHarness openWithLine(String line) throws IOException {
        Path configurationPath = Files.createTempFile("vim", ".properties");
        Files.writeString(configurationPath,
                Files.readString(Path.of("src/test/resources/vim-only.properties")) +
                "\n" + line + "\n");
        MousemasterHarness harness = new MousemasterHarness(configurationPath,
                List.of(MousemasterHarness.block(0, 0, prose.toArray(String[]::new))));
        harness.moveMouse(55, 10);
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl");
        return harness;
    }

    @Test
    void theStatusBarShowsTheSizeOfTheCopyUntilTheNextKey() throws IOException {
        MousemasterHarness harness = open(code, 2, 5);
        harness.keys("v l l y");
        assertTrue(statusText(harness).contains("copied 3 characters"));
        harness.keys("+leftshift v -leftshift j y");
        assertTrue(statusText(harness).contains("copied 2 lines"));
        harness.keys("l");
        assertFalse(statusText(harness).contains("copied"));
    }

    @Test
    void theCopiedTextFlashes() throws IOException {
        MousemasterHarness harness = open(1, 6);
        harness.keys("v l l y wait-100");
        IndicatorLayerConfiguration layer =
                harness.drawnIndicator().layerByName().get("copy-indicator");
        assertTrue(layer.enabled());
        assertEquals(List.of(new Rectangle(50, 0, 30, 20)),
                harness.drawnRectanglesByArea().get(layer.area()));
        harness.keys("wait-400");
        assertFalse(harness.drawnIndicator().layerByName().get("copy-indicator").enabled());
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

    private static MousemasterHarness open(int lineNumber, int characterNumber)
            throws IOException {
        return open(prose, lineNumber, characterNumber);
    }

    private static MousemasterHarness open(List<String> lines, int lineNumber,
                                           int characterNumber) throws IOException {
        MousemasterHarness harness = new MousemasterHarness(
                Path.of("src/test/resources/vim-only.properties"),
                List.of(MousemasterHarness.block(0, 0, lines.toArray(String[]::new))));
        harness.moveMouse(MousemasterHarness.columnWidth * (characterNumber - 1) +
                          MousemasterHarness.columnWidth / 2,
                MousemasterHarness.lineHeight * (lineNumber - 1) +
                MousemasterHarness.lineHeight / 2);
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl");
        return harness;
    }

}
