package mousemaster;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ScrollSequenceTest {

    private static final List<String> numberedLines =
            IntStream.rangeClosed(1, 15).mapToObj(number -> "line " + number).toList();

    @Test
    void theTargetStaysOnItsTextWhenTheTextMoves() throws IOException {
        MousemasterHarness harness = open(numberedLines, 5, 6);
        harness.setBlocks(List.of(block(numberedLines.subList(3, 15))));
        harness.keys("+leftctrl l -leftctrl wait-100");
        assertEquals(center(2, 6), harness.target());
    }

    @Test
    void aTargetWhoseTextLeftTheAreaGoesToTheNearestCharacter() throws IOException {
        MousemasterHarness harness = open(numberedLines, 2, 6);
        harness.setBlocks(List.of(block(numberedLines.subList(3, 15))));
        harness.keys("+leftctrl l -leftctrl wait-100");
        assertEquals(center(1, 6), harness.target());
    }

    @Test
    void theFirstScanOfAModeDoesNotMoveTheTargetWithTheTextOfTheLastTime() throws IOException {
        MousemasterHarness harness = open(numberedLines, 5, 6);
        harness.keys("esc wait-100");
        harness.setBlocks(List.of(block(numberedLines.subList(3, 15))));
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl wait-100");
        assertEquals(center(5, 6), harness.target());
    }

    @Test
    void aTargetOutsideTheAreaStaysWhenTheTextMoves() throws IOException {
        Path configurationPath = Files.createTempFile("scan", ".properties");
        Files.write(configurationPath, List.of(
                "idle-mode.to.text-mode=+t",
                "text-mode.overlay.type=ui-ocr",
                "text-mode.overlay.area=active-window",
                "text-mode.overlay.target-follows=text",
                "text-mode.scan=+s",
                "text-mode.mouse.smooth-jump-enabled=false"));
        MousemasterHarness harness = new MousemasterHarness(configurationPath,
                List.of(MousemasterHarness.block(0, 0, "alpha one", "bravo two", "charlie")));
        harness.activateWindow(new Rectangle(0, 0, 600, 400), 2);
        harness.moveMouse(1000, 500);
        harness.keys("t wait-100");
        harness.setBlocks(List.of(MousemasterHarness.block(0, 0, "bravo two", "charlie")));
        harness.keys("s wait-100");
        assertEquals(new Point(1000, 500), harness.target());
    }

    /** The center of the character at that line and column, from 1. */
    private static Point center(int lineNumber, int characterNumber) {
        return new Point(MousemasterHarness.columnWidth * (characterNumber - 1) +
                         MousemasterHarness.columnWidth / 2,
                MousemasterHarness.lineHeight * (lineNumber - 1) +
                MousemasterHarness.lineHeight / 2);
    }

    private static TextBlock block(List<String> lines) {
        return MousemasterHarness.block(0, 0, lines.toArray(String[]::new));
    }

    private static MousemasterHarness open(List<String> lines, int lineNumber,
                                          int characterNumber) throws IOException {
        MousemasterHarness harness = new MousemasterHarness(
                Path.of("configuration/vim.properties"), List.of(block(lines)));
        harness.moveMouse(center(lineNumber, characterNumber));
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl");
        return harness;
    }

}
