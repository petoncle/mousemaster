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

class ScrollSequenceTest {

    private static final List<String> numberedLines =
            IntStream.rangeClosed(1, 15).mapToObj(number -> "line " + number).toList();
    private static final List<String> fixedPage =
            IntStream.rangeClosed(1, 80).mapToObj(number -> "line " + number).toList();

    @Test
    void theFirstScanOfAModeDoesNotMoveTheTargetWithTheTextOfTheLastTime() throws IOException {
        MousemasterHarness harness = open(numberedLines, 5, 6);
        harness.keys("esc wait-100");
        harness.setBlocks(List.of(block(numberedLines.subList(3, 15))));
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl wait-100");
        assertEquals(center(5, 6), harness.target());
    }

    /** The band is below the text: the capture of all the area decides, and it fails. */
    @Test
    void aCaptureOfTheAreaThatFailsScans() throws IOException {
        MousemasterHarness harness = open(numberedLines, 5, 6);
        int scanCount = harness.scanCount();
        harness.setAreaCapturesFail(true);
        harness.wheel();
        harness.keys("wait-600");
        assertEquals(scanCount + 1, harness.scanCount());
    }

    @Test
    void theOverlayScansWhenTheScreenIsStillAfterAWheelEventOfTheUser() throws IOException {
        MousemasterHarness harness = open(fixedPage, 30, 6);
        int scanCount = harness.scanCount();
        harness.wheel();
        harness.keys("wait-100");
        assertEquals(scanCount, harness.scanCount());
        harness.setBlocks(List.of(block(fixedPage.subList(3, 80))));
        harness.keys("wait-200");
        assertEquals(scanCount + 1, harness.scanCount());
        assertEquals(center(27, 6), harness.target());
    }

    @Test
    void theOverlayIsStaleFromAWheelEventToTheEndOfItsScan() throws IOException {
        MousemasterHarness harness = open(fixedPage, 30, 6);
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_OVERLAY_STALE));
        harness.wheel();
        harness.keys("wait-16");
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_OVERLAY_STALE));
        harness.setBlocks(List.of(block(fixedPage.subList(3, 80))));
        harness.keys("wait-200");
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_OVERLAY_STALE));
        harness.keys("+leftctrl l");
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_SCANNING));
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_OVERLAY_STALE));
    }

    @Test
    void aWheelEventInAModeWithoutAnOverlayIsNoStaleOverlay() throws IOException {
        MousemasterHarness harness = new MousemasterHarness(
                Path.of("configuration/vim.properties"), List.of(block(fixedPage)));
        harness.wheel();
        harness.keys("wait-16");
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_OVERLAY_STALE));
    }

    @Test
    void aWheelEventThatMovesNothingScansNothing() throws IOException {
        MousemasterHarness harness = open(fixedPage, 30, 6);
        int scanCount = harness.scanCount();
        harness.wheel();
        harness.keys("wait-600");
        assertEquals(scanCount, harness.scanCount());
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_OVERLAY_STALE));
    }

    /** The screen is still after the first move, but the second wheel event moves it again. */
    @Test
    void aSecondWheelEventStartsTheWaitAgain() throws IOException {
        MousemasterHarness harness = open(fixedPage, 30, 6);
        int scanCount = harness.scanCount();
        harness.wheel();
        harness.keys("wait-30");
        harness.setBlocks(List.of(block(fixedPage.subList(3, 80))));
        harness.keys("wait-50");
        harness.wheel();
        harness.keys("wait-150");
        harness.setBlocks(List.of(block(fixedPage.subList(6, 80))));
        harness.keys("wait-200");
        assertEquals(scanCount + 1, harness.scanCount());
        assertEquals(center(24, 6), harness.target());
    }

    /** The text is above the band, so the overlay compares all its area after 500 ms. */
    @Test
    void aMoveOutsideTheBandIsScannedAfterTheWait() throws IOException {
        MousemasterHarness harness = open(numberedLines, 5, 6);
        int scanCount = harness.scanCount();
        harness.wheel();
        harness.setBlocks(List.of(block(numberedLines.subList(3, 15))));
        harness.keys("wait-300");
        assertEquals(scanCount, harness.scanCount());
        harness.keys("wait-300");
        assertEquals(scanCount + 1, harness.scanCount());
        assertEquals(center(2, 6), harness.target());
    }

    @Test
    void aWheelEventScansAtOnceWhenTheCaptureFails() throws IOException {
        MousemasterHarness harness = open(fixedPage, 30, 6);
        int scanCount = harness.scanCount();
        harness.setCapturesFail(true);
        harness.wheel();
        harness.keys("wait-100");
        assertEquals(scanCount + 1, harness.scanCount());
    }

    /** Without a band of the last scan, the overlay scans when the screen is still. */
    @Test
    void aWheelEventAfterAScanWhoseCaptureFailedScans() throws IOException {
        MousemasterHarness harness = new MousemasterHarness(
                Path.of("configuration/vim.properties"), List.of(block(fixedPage)));
        harness.moveMouse(center(30, 6));
        harness.setCapturesFail(true);
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl wait-100");
        harness.setCapturesFail(false);
        int scanCount = harness.scanCount();
        harness.wheel();
        harness.keys("wait-200");
        assertEquals(scanCount + 1, harness.scanCount());
    }

    @Test
    void theOverlayScansAfterStartWheelWhenTheScreenIsStill() throws IOException {
        Path configurationPath = Files.createTempFile("start-wheel", ".properties");
        Files.write(configurationPath, List.of(
                "idle-mode.to.text-mode=+t",
                "text-mode.overlay.type=ui-ocr",
                "text-mode.start-wheel.down=+n",
                "text-mode.stop-wheel.down=-n",
                "text-mode.mouse.smooth-jump-enabled=false"));
        MousemasterHarness harness =
                new MousemasterHarness(configurationPath, List.of(block(fixedPage)));
        harness.keys("t wait-100");
        int scanCount = harness.scanCount();
        harness.keys("+n wait-50");
        harness.setBlocks(List.of(block(fixedPage.subList(3, 80))));
        harness.keys("wait-600");
        assertEquals(scanCount, harness.scanCount());
        harness.keys("-n wait-700");
        assertEquals(scanCount + 1, harness.scanCount());
    }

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
