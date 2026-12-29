package mousemaster;

import mousemaster.command.Command;
import mousemaster.keyboard.BuiltInVirtualKey;
import mousemaster.keyboard.Key;
import mousemaster.macro.MacroMoveDestination;
import mousemaster.macro.ResolvedKeyMacroMove;
import mousemaster.ocr.TextBlock;
import mousemaster.ocr.TextRecognizer.Word;
import mousemaster.platform.UiAutomation.UiElement;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScrollSequenceTest {

    private static final List<String> numberedLines =
            IntStream.rangeClosed(1, 15).mapToObj(number -> "line " + number).toList();
    private static final List<String> fixedPage =
            IntStream.rangeClosed(1, 80).mapToObj(number -> "line " + number).toList();
    private static final String scanOnIsscreensettled = "ui-hint-mode.scan=+isscreensettled";
    private static final List<String> page =
            IntStream.rangeClosed(1, 200).mapToObj(number -> "line " + number).toList();
    private static final double browserNotchPixelCount = 300;
    private static final double wholeNotchPixelCount = 60;

    /**
     * The first scroll is half a notch at most. Then the rest of the distance, half of the 1080
     * pixels of the area, goes with the ratio of the first scroll.
     */
    @Test
    void theFirstNudgeInAnAppIsHalfANotchThenTheRestOfTheDistance() throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.5");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100 d wait-500");
        assertEquals(List.of(60, 156), harness.wheelUnitCounts());
        assertEquals(540, harness.pageOffset());
    }

    @Test
    void anAppOfWholeNotchesGetsTheRestOfTheNotchThenWholeNotches() throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.45");
        harness.showPage(page, wholeNotchPixelCount, true);
        harness.keys("t wait-100 d wait-1200");
        assertEquals(List.of(60, 60, 840), harness.wheelUnitCounts());
        assertEquals(480, harness.pageOffset());
    }

    @Test
    void theNextNudgeInTheAppGoesWithItsRatio() throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.5");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100 d wait-500 d wait-500");
        assertEquals(List.of(60, 156, 216), harness.wheelUnitCounts());
        assertEquals(1080, harness.pageOffset());
    }

    @Test
    void aNudgeUpScrollsBackWithTheRatioOfTheApp() throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.5");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100 d wait-500 u wait-500");
        assertEquals(List.of(60, 156, -216), harness.wheelUnitCounts());
        assertEquals(0, harness.pageOffset());
    }

    /** Half a notch scrolls 150 pixels: the correction scrolls 50 back. */
    @Test
    void aNudgeThatGoesTooFarComesBack() throws IOException {
        MousemasterHarness harness = nudgeHarness("pixel", "100");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100 d wait-500");
        assertEquals(List.of(60, -20), harness.wheelUnitCounts());
        assertEquals(100, harness.pageOffset());
    }

    /** The page can scroll 120 pixels. */
    @Test
    void theEndOfThePageEndsTheNudge() throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.5");
        harness.showPage(page.subList(0, 60), browserNotchPixelCount, false);
        harness.keys("t wait-100 d wait-1000");
        assertEquals(List.of(60, 210), harness.wheelUnitCounts());
        assertEquals(120, harness.pageOffset());
    }

    @Test
    void aWheelEventOfTheUserEndsTheNudge() throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.5");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100 d");
        harness.wheel();
        harness.keys("wait-1000");
        assertEquals(List.of(60), harness.wheelUnitCounts());
    }

    @Test
    void theTargetDoesNotMoveOnTheScreenAfterANudge() throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.5");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100");
        Point target = harness.target();
        harness.keys("d wait-500");
        assertEquals(target, harness.target());
    }

    /** The text goes up 540 pixels: line 27 goes to the top of the screen. */
    @Test
    void aNudgeKeepsTheTargetOnItsTextWithTargetFollowsText() throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.5",
                "text-mode.target.follows=text");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.moveMouse(center(29, 5));
        harness.keys("t wait-100 d wait-600");
        assertEquals(center(2, 5), harness.target());
    }

    /**
     * The page can scroll 160 pixels of the 540 of the nudge: the target moves down the other
     * 380, from line 6 of the screen to line 25.
     */
    @Test
    void aNudgeNearTheEndOfTheTextMovesTheTargetTheRestWithTargetFollowsWheel()
            throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.5",
                "text-mode.target.follows=wheel");
        harness.showPage(page.subList(0, 62), browserNotchPixelCount, false);
        harness.moveMouse(center(5, 5));
        harness.keys("t wait-100 d wait-1500");
        assertEquals(160, harness.pageOffset());
        assertEquals(center(24, 5), harness.target());
    }

    @Test
    void aNudgeUpAtTheTopOfTheTextMovesTheTargetUpWithTargetFollowsWheel()
            throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.5",
                "text-mode.target.follows=wheel");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.moveMouse(center(39, 5));
        harness.keys("t wait-100 u wait-1500");
        assertEquals(0, harness.pageOffset());
        assertEquals(center(12, 5), harness.target());
    }

    /**
     * The first scroll of one line is 40 units, 100 pixels: line 2 goes above the screen for a
     * moment. The correction brings it to the top, and the target stays on it.
     */
    @Test
    void aFirstScrollThatGoesTooFarKeepsTheTargetOnItsText() throws IOException {
        MousemasterHarness harness = nudgeHarness("cell", "1",
                "text-mode.target.follows=text");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.moveMouse(center(1, 5));
        harness.keys("t wait-100 d wait-1500");
        assertEquals(20, harness.pageOffset());
        assertEquals(center(0, 5), harness.target());
    }

    /** The nudge does not know how far the page went: the target keeps its place. */
    @Test
    void aWheelEventOfTheUserLeavesNoRestToTheTargetWithTargetFollowsWheel()
            throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.5",
                "text-mode.target.follows=wheel");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100");
        Point target = harness.target();
        harness.keys("d");
        harness.wheel();
        harness.keys("wait-1000");
        assertEquals(target, harness.target());
    }

    @Test
    void theOverlayIsStaleUntilTheLastScanOfTheNudge() throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.5");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100 d wait-150");
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_OVERLAY_STALE));
        harness.keys("wait-400");
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_OVERLAY_STALE));
    }

    @Test
    void aNudgeBeforeTheScanOfTheLastOneAddsItsDistance() throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.5");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100 d d wait-600");
        assertEquals(List.of(60, 372), harness.wheelUnitCounts());
        assertEquals(1080, harness.pageOffset());
    }

    /** Three cells of words are three lines of 20 pixels. */
    @Test
    void aNudgeOfCellsScrollsTheDistanceBetweenTheCells() throws IOException {
        MousemasterHarness harness = nudgeHarness("cell", "3");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100 d wait-500");
        assertEquals(List.of(60, -36), harness.wheelUnitCounts());
        assertEquals(60, harness.pageOffset());
    }

    @Test
    void aMultiplierMultipliesTheDistance() throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.5");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100 2 d wait-600");
        assertEquals(List.of(60, 372), harness.wheelUnitCounts());
        assertEquals(1080, harness.pageOffset());
    }

    @Test
    void withoutAnOverlayANudgeMeasuresItsScrollsFromThePixels() throws IOException {
        MousemasterHarness harness = noOverlayNudgeHarness();
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("d wait-600");
        assertEquals(List.of(60, 140), harness.wheelUnitCounts());
        assertEquals(500, harness.pageOffset());
    }

    /** No correction can make 480 pixels nearer to 500: a notch is 60 pixels. */
    @Test
    void withoutAnOverlayAnAppOfWholeNotchesGetsWholeNotches() throws IOException {
        MousemasterHarness harness = noOverlayNudgeHarness();
        harness.showPage(page, wholeNotchPixelCount, true);
        harness.keys("d wait-1500");
        assertEquals(List.of(60, 60, 840), harness.wheelUnitCounts());
        assertEquals(480, harness.pageOffset());
    }

    @Test
    void aNudgeInAUiVisionOverlayMeasuresItsScrollsFromThePixelsThenScans() throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(List.of(
                "idle-mode.to.vision-mode=+t",
                "vision-mode.overlay.type=ui-vision",
                "vision-mode.wheel.nudge-distance=500",
                "vision-mode.nudge-wheel.down=+d",
                "vision-mode.scan=+isscreensettled"));
        MousemasterHarness harness = new MousemasterHarness(configurationPath, List.of());
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-300");
        int detectionCount = harness.detectionCount();
        harness.keys("d wait-1000");
        assertEquals(List.of(60, 140), harness.wheelUnitCounts());
        assertEquals(detectionCount + 1, harness.detectionCount());
    }

    /**
     * The wheel event of the user restarts the wait of the nudge on the active window, which does
     * not move after it. Its band is not compared with the band of the area of the overlay. The
     * wheel event comes after the first capture of the window after the second send.
     */
    @Test
    void aWheelEventDuringANudgeOfAUiVisionOverlayWaitsOnTheWindow() throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(List.of(
                "idle-mode.to.vision-mode=+t",
                "vision-mode.overlay.type=ui-vision",
                "vision-mode.overlay.area=active-screen",
                "vision-mode.wheel.nudge-distance=500",
                "vision-mode.nudge-wheel.down=+d"));
        MousemasterHarness harness = new MousemasterHarness(configurationPath, List.of());
        harness.showPage(page, browserNotchPixelCount, false);
        harness.activateWindow(new Rectangle(0, 0, 960, 1080), 2);
        harness.keys("t wait-300 d wait-130");
        int detectionCount = harness.detectionCount();
        harness.wheel();
        harness.keys("wait-200");
        assertEquals(detectionCount, harness.detectionCount());
    }

    /** The scan error of the text mode does not leave the nudge of the idle mode unmeasured. */
    @Test
    void aScanErrorDoesNotLeaveTheNudgeOfTheNextModeUnmeasured() throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.5", "text-mode.to.idle-mode=+esc",
                "idle-mode.wheel.nudge-distance=500", "idle-mode.nudge-wheel.down=+n");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100");
        harness.setScansFail(true);
        harness.keys("d wait-300 esc n wait-600");
        assertEquals(List.of(60, 60, 140), harness.wheelUnitCounts());
    }

    private static MousemasterHarness noOverlayNudgeHarness() throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(List.of(
                "idle-mode.wheel.nudge-distance=500",
                "idle-mode.nudge-wheel.down=+d"));
        return new MousemasterHarness(configurationPath, List.of());
    }

    @Test
    void hintsOpenWhileAWheelKeyIsHeldBeforeTheFirstScan() throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(List.of(
                "idle-mode.start-wheel.down=+d",
                "idle-mode.to.text-mode=+t",
                "text-mode.overlay.type=ui-ocr",
                "text-mode.stop-wheel.down=-d"));
        MousemasterHarness harness = new MousemasterHarness(configurationPath,
                List.of(MousemasterHarness.block(0, 0, "text")));
        harness.keys("+d wait-100 t wait-100 -d wait-1000");
        assertEquals(1, harness.hintMesh().hints().size());
    }

    @Test
    void aHoldScrollsAsFarAtAnyFrameRate() throws IOException {
        assertEquals(holdUnitCount(Duration.ofMillis(16)), holdUnitCount(Duration.ofMillis(5)));
    }

    /** d is held 480 ms: its release takes a turn after the wait. */
    private static int holdUnitCount(Duration turnDuration) throws IOException {
        MousemasterHarness harness = new MousemasterHarness(
                MousemasterHarness.configurationFile(List.of(
                        "idle-mode.start-wheel.down=+d",
                        "idle-mode.stop-wheel.down=-d",
                        "idle-mode.wheel.initial-velocity=100",
                        "idle-mode.wheel.max-velocity=2000",
                        "idle-mode.wheel.deceleration=10")), List.of());
        harness.setTurnDuration(turnDuration);
        harness.keys("+d wait-" + (480 - turnDuration.toMillis()) + " -d wait-1000");
        return harness.wheelUnitCounts().stream().mapToInt(Integer::intValue).sum();
    }

    @Test
    void aNudgeByAreaWithoutAnOverlaySendsNoWheelEvent() throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(List.of(
                "idle-mode.wheel.nudge-unit=area",
                "idle-mode.nudge-wheel.down=+d"));
        MousemasterHarness harness = new MousemasterHarness(configurationPath, List.of());
        harness.keys("+d wait-100");
        assertEquals(List.of(), harness.wheelUnitCounts());
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_COMMAND_FAILED));
    }

    @Test
    void aNudgeOfTheMouseByAreaMovesItByAFractionOfTheArea() throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.5",
                "text-mode.mouse.nudge-unit=area", "text-mode.mouse.nudge-distance=0.25",
                "text-mode.nudge.down=+j");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100 j");
        assertEquals(new Point(55, 800), harness.mouse());
    }

    /**
     * The scroll of 150 pixels is not a number of lines: on the old text, j would go to the line
     * at 550.
     */
    @Test
    void aKeyDuringTheScrollRunsOnTheTextOfItsScan() throws IOException {
        MousemasterHarness harness = nudgeHarness("pixel", "150",
                "text-mode.overlay.buffer-key-events-until-scan=true",
                "text-mode.mouse.nudge-unit=cell",
                "text-mode.nudge-target.down=+j");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100 d j wait-500");
        assertEquals(new Point(65, 560), harness.target());
    }

    /** As aKeyDuringTheScrollRunsOnTheTextOfItsScan, with the keys of a macro. */
    @Test
    void aMacroKeyAfterTheScrollRunsOnTheTextOfItsScan() throws IOException {
        MousemasterHarness harness = nudgeHarness("pixel", "150",
                "text-mode.overlay.buffer-key-events-until-scan=true",
                "text-mode.mouse.nudge-unit=cell",
                "text-mode.nudge-target.down=+j",
                "text-mode.macro.scrolldown=+f5 -> d j");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100 f5 wait-500");
        assertEquals(new Point(65, 560), harness.target());
    }

    @Test
    void withoutBufferKeyEventsUntilScanAKeyRunsAtOnceOnTheOldText() throws IOException {
        MousemasterHarness harness = nudgeHarness("pixel", "150",
                "text-mode.mouse.nudge-unit=cell", "text-mode.nudge-target.down=+j");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100 d j wait-500");
        assertEquals(new Point(65, 550), harness.target());
    }

    @Test
    void theMovesOfAMacroAfterAScanWaitForItsEnd() throws IOException {
        MousemasterHarness harness = nudgeHarness("pixel", "150",
                "text-mode.macro.scanthenx=+s -> @scan +x -x");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100");
        harness.setScanDuration(Duration.ofMillis(200));
        harness.keys("s wait-100");
        assertEquals(List.of(), harness.sentMacroMoves());
        harness.keys("wait-300");
        assertEquals(List.of(new ResolvedKeyMacroMove(Key.ofName("x"), true,
                        MacroMoveDestination.OS),
                new ResolvedKeyMacroMove(Key.ofName("x"), false, MacroMoveDestination.OS)),
                harness.sentMacroMoves());
    }

    /** The first nudge in the app takes about 500 ms: a scroll, its scan, then the rest. */
    @Test
    void theMovesOfAMacroAfterANudgeOfTheWheelWaitForItsEnd() throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.5",
                "text-mode.macro.nudgethenx=+s -> @nudge-wheel.down +x -x");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100 s wait-100");
        assertEquals(List.of(), harness.sentMacroMoves());
        harness.keys("wait-1000");
        assertEquals(List.of(new ResolvedKeyMacroMove(Key.ofName("x"), true,
                        MacroMoveDestination.OS),
                new ResolvedKeyMacroMove(Key.ofName("x"), false, MacroMoveDestination.OS)),
                harness.sentMacroMoves());
    }

    /** The saved position is two screens up: the cycle scrolls back to it before the x. */
    @Test
    void theMovesOfAMacroAfterACycleThatScrollsWaitForItsEnd() throws IOException {
        MousemasterHarness harness = new MousemasterHarness(
                MousemasterHarness.configurationFile(List.of(
                        "idle-mode.to.text-mode=+t",
                        "text-mode.overlay.type=ui-ocr",
                        "text-mode.mouse.follows=none",
                        "text-mode.wheel.nudge-unit=area",
                        "text-mode.wheel.nudge-distance=2",
                        "text-mode.nudge-wheel.down=+d",
                        "text-mode.save.mark-position-history=+m",
                        "text-mode.macro.cyclethenx=+c -> @cycle-next.mark-position-history +x -x",
                        "mark-position-history.follows=text")), List.of());
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100 m d wait-1500 c wait-100");
        assertEquals(List.of(), harness.sentMacroMoves());
        harness.keys("wait-3000");
        assertEquals(List.of(new ResolvedKeyMacroMove(Key.ofName("x"), true,
                        MacroMoveDestination.OS),
                new ResolvedKeyMacroMove(Key.ofName("x"), false, MacroMoveDestination.OS)),
                harness.sentMacroMoves());
        assertEquals(27, (int) (harness.target().y() + harness.pageOffset()) /
                         MousemasterHarness.lineHeight);
    }

    @Test
    void aKeyForTheOsDuringTheScrollGoesToItAfterTheScan() throws IOException {
        MousemasterHarness harness = nudgeHarness("pixel", "150",
                "text-mode.overlay.buffer-key-events-until-scan=true");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100 d x");
        assertEquals(List.of(), harness.sentMacroMoves());
        harness.keys("wait-500");
        assertEquals(List.of(new ResolvedKeyMacroMove(Key.ofName("x"), true,
                        MacroMoveDestination.OS),
                new ResolvedKeyMacroMove(Key.ofName("x"), false, MacroMoveDestination.OS)),
                harness.sentMacroMoves());
    }

    /**
     * The first nudge in an app of whole notches takes about 750 ms. The repeat at 500 ms waits
     * for it, and the release at 700 ms ends the repeats before the wait ends.
     */
    @Test
    void aRepeatOfAKeyWaitsWhileTheOverlayIsStale() throws IOException {
        MousemasterHarness harness = nudgeHarness("pixel", "150",
                "text-mode.key-repeat.enabled=true");
        harness.showPage(page, wholeNotchPixelCount, true);
        harness.keys("t wait-100 +d wait-700 -d wait-800");
        assertEquals(List.of(60, 60, 240), harness.wheelUnitCounts());
    }

    /**
     * The target is on the last line, 54. The scroll of a third of the area, 358 pixels, keeps
     * it on its text, then it goes to line 55.
     */
    @Test
    void aNudgeAtTheLastCellScrollsThenNudgesFromItsText() throws IOException {
        MousemasterHarness harness = lastCellHarness();
        harness.showPage(page, browserNotchPixelCount, false);
        harness.moveMouse(center(53, 5));
        harness.keys("t wait-100 j wait-600");
        assertEquals(List.of(60, 83), harness.wheelUnitCounts());
        assertEquals(new Point(65, 732), harness.target());
    }

    @Test
    void aNudgeAtTheEndOfTheTextDoesNotMove() throws IOException {
        MousemasterHarness harness = lastCellHarness();
        harness.showPage(page.subList(0, 54), browserNotchPixelCount, false);
        harness.moveMouse(center(53, 5));
        harness.keys("t wait-100 j wait-1500");
        assertEquals(List.of(60, 60), harness.wheelUnitCounts());
        assertEquals(new Point(55, 1070), harness.target());
    }

    /** The page is at its top: the scroll up moves nothing. */
    @Test
    void aNudgeUpAtTheFirstCellScrollsUp() throws IOException {
        MousemasterHarness harness = lastCellHarness();
        harness.showPage(page, browserNotchPixelCount, false);
        harness.moveMouse(center(0, 5));
        harness.keys("t wait-100 k wait-600");
        assertEquals(List.of(-60, -60), harness.wheelUnitCounts());
    }

    @Test
    void aNudgeOnAScreenWithNoTextDoesNotScroll() throws IOException {
        MousemasterHarness harness = lastCellHarness();
        harness.showPage(page, browserNotchPixelCount, false);
        harness.setBlocks(List.of());
        harness.keys("t wait-100 j wait-600");
        assertEquals(List.of(), harness.wheelUnitCounts());
    }

    private static MousemasterHarness lastCellHarness() throws IOException {
        return nudgeHarness("area", "0.33", "text-mode.target.follows=text",
                "text-mode.mouse.nudge-unit=cell",
                "text-mode.mouse.nudge-scrolls-at-last-cell=true", "text-mode.nudge-target.down=+j",
                "text-mode.nudge-target.up=+k", "text-mode.scan=+s");
    }

    @Test
    void aUiVisionOverlayDoesNotScrollAtTheLastCell() throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(List.of(
                "idle-mode.to.vision-mode=+t",
                "vision-mode.overlay.type=ui-vision",
                "vision-mode.wheel.nudge-unit=area",
                "vision-mode.wheel.nudge-distance=0.33",
                "vision-mode.mouse.nudge-unit=cell",
                "vision-mode.mouse.nudge-scrolls-at-last-cell=true",
                "vision-mode.target.follows=text",
                "vision-mode.mouse.smooth-jump-enabled=false",
                "vision-mode.nudge-target.down=+j"));
        MousemasterHarness harness = new MousemasterHarness(configurationPath, List.of());
        harness.showPage(page, browserNotchPixelCount, false);
        harness.moveMouse(center(53, 5));
        harness.keys("t wait-300 j wait-1500");
        assertEquals(List.of(), harness.wheelUnitCounts());
    }

    @Test
    void aNudgeAtTheLastCellDoesNotScrollWithoutTargetFollowsText() throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.33",
                "text-mode.mouse.nudge-unit=cell",
                "text-mode.mouse.nudge-scrolls-at-last-cell=true", "text-mode.nudge.down=+j");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.moveMouse(center(53, 5));
        harness.keys("t wait-100 j wait-1500");
        assertEquals(List.of(), harness.wheelUnitCounts());
    }

    @Test
    void aGridDoesNotScrollAtTheLastCell() throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(List.of(
                "idle-mode.to.grid-mode=+t",
                "grid-mode.overlay.type=grid",
                "grid-mode.wheel.nudge-distance=100",
                "grid-mode.mouse.nudge-unit=cell",
                "grid-mode.mouse.nudge-scrolls-at-last-cell=true",
                "grid-mode.nudge.down=+j"));
        MousemasterHarness harness = new MousemasterHarness(configurationPath, List.of());
        harness.showPage(page, browserNotchPixelCount, false);
        harness.moveMouse(new Point(960, 1075));
        harness.keys("t wait-100 j wait-1500");
        assertEquals(List.of(), harness.wheelUnitCounts());
    }

    /** 27 is the last word of line 27: no word is on its right. */
    @Test
    void aNudgeToTheRightAtTheLastWordOfALineDoesNotScroll() throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.33",
                "text-mode.mouse.nudge-unit=cell",
                "text-mode.mouse.nudge-scrolls-at-last-cell=true",
                "text-mode.target.follows=text", "text-mode.nudge-target.right=+l");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100 l wait-1500");
        assertEquals(List.of(), harness.horizontalWheelUnitCounts());
    }

    @Test
    void aNudgeOfTheWheelAfterTheEndOfTheTextLetsTheNextNudgeScroll() throws IOException {
        MousemasterHarness harness = lastCellHarness();
        harness.showPage(page.subList(0, 54), browserNotchPixelCount, false);
        harness.moveMouse(center(53, 5));
        harness.keys("t wait-100 j wait-1500 u wait-1500 j wait-1500");
        assertEquals(List.of(60, 60, -60, -60, 60, 60), harness.wheelUnitCounts());
    }

    @Test
    void ctrlDScrollsHalfOfTheWindow() throws IOException {
        MousemasterHarness harness = openPage(26, 5, browserNotchPixelCount);
        harness.keys("+leftctrl d -leftctrl wait-600");
        assertEquals(540, harness.pageOffset());
        assertEquals("vim-mode", harness.modeName());
    }

    /**
     * A notch of 290 pixels scrolls 539, which is not a number of lines. The target does not
     * move on the screen, then j goes down one line of the new text.
     */
    @Test
    void ctrlDThenJMovesTheTargetOnTheTextOfTheScan() throws IOException {
        MousemasterHarness harness = openPage(26, 5, 290);
        harness.keys("+leftctrl d -leftctrl j wait-600");
        assertEquals(539, harness.pageOffset());
        assertEquals(new Point(55, 551), harness.target());
    }

    @Test
    void ctrlHeldDThenDScrollsTwoTimes() throws IOException {
        MousemasterHarness harness = openPage(26, 5, browserNotchPixelCount);
        harness.keys("+leftctrl d d -leftctrl wait-1200");
        assertEquals(1080, harness.pageOffset());
    }

    /** The page cannot scroll: the target goes down half of the window, 27 lines. */
    @Test
    void ctrlDAtTheEndOfTheTextMovesTheTargetHalfOfTheWindow() throws IOException {
        MousemasterHarness harness =
                openPage(page.subList(0, 54), 9, 5, browserNotchPixelCount);
        harness.keys("+leftctrl d -leftctrl wait-1500");
        assertEquals(0, harness.pageOffset());
        assertEquals(center(36, 5), harness.target());
    }

    /** 918 pixels: line 47, from 2 to 22, is the first line that the screen shows whole. */
    @Test
    void ctrlFPutsTheTargetOnTheFirstLine() throws IOException {
        MousemasterHarness harness = openPage(26, 5, browserNotchPixelCount);
        harness.keys("+leftctrl f -leftctrl wait-600");
        assertEquals(918, harness.pageOffset());
        assertEquals(new Point(5, 12), harness.target());
    }

    @Test
    void ctrlFPutsTheTargetOnTheFirstLineWhenAScanReadsACutLine() throws IOException {
        MousemasterHarness harness = openPage(26, 5, browserNotchPixelCount);
        harness.setCutLinesRead(true);
        harness.keys("+leftctrl f -leftctrl wait-600");
        assertEquals(918, harness.pageOffset());
        assertEquals(new Point(5, 12), harness.target());
    }

    /** The page stops 1 pixel from its top: line 54, from 1059 to 1079, is the last line. */
    @Test
    void ctrlBPutsTheTargetOnTheLastLine() throws IOException {
        MousemasterHarness harness = openPage(26, 5, browserNotchPixelCount);
        harness.keys("+leftctrl f -leftctrl wait-600 +leftctrl b -leftctrl wait-600");
        assertEquals(1, harness.pageOffset());
        assertEquals(new Point(5, 1069), harness.target());
    }

    /**
     * Two lines of tabs and of an address at the top, and a status line at the bottom: the page
     * shows 51 lines from 40 to 1060 pixels. Ctrl+F does not put the target on the tabs, so the
     * wheel event goes to the page, and the target goes to the first line under the bars.
     */
    @Test
    void ctrlFPutsTheTargetOnTheFirstLineUnderTheBars() throws IOException {
        MousemasterHarness harness = openPageWithBars(page, 26, 5);
        harness.keys("+leftctrl f -leftctrl wait-600");
        assertEquals(918, harness.pageOffset());
        assertEquals(new Point(5, 52), harness.target());
    }

    /**
     * The page stops 1 pixel from its top: line 51 of the page, from 1039 to 1059, is the last
     * line above the status line.
     */
    @Test
    void ctrlBPutsTheTargetOnTheLastLineAboveTheBars() throws IOException {
        MousemasterHarness harness = openPageWithBars(page, 26, 5);
        harness.keys("+leftctrl f -leftctrl wait-600 +leftctrl b -leftctrl wait-600");
        assertEquals(1, harness.pageOffset());
        assertEquals(new Point(5, 1049), harness.target());
    }

    /**
     * The page of 60 lines scrolls 180 pixels at most. The first Ctrl+F scrolls 180, then the
     * second one scrolls nothing and goes to line 60, as vim does. A scroll that moves nothing
     * waits 500 milliseconds for the screen to move.
     */
    @Test
    void ctrlFOnTheLastScreenPutsTheTargetOnTheLastLine() throws IOException {
        MousemasterHarness harness = openPageWithBars(page.subList(0, 60), 26, 5);
        harness.keys("+leftctrl f -leftctrl wait-1500");
        assertEquals(180, harness.pageOffset());
        assertEquals(new Point(5, 50), harness.target());
        harness.keys("+leftctrl f -leftctrl wait-1500");
        assertEquals(new Point(5, 1050), harness.target());
    }

    @Test
    void ctrlBOnTheFirstScreenKeepsTheTarget() throws IOException {
        MousemasterHarness harness = openPageWithViewport();
        Point target = harness.target();
        harness.keys("+leftctrl b -leftctrl wait-1500");
        assertEquals(0, harness.pageOffset());
        assertEquals(target, harness.target());
    }

    /**
     * The page of 60 lines scrolls 180 pixels, and the target moves the rest of the 540 pixels,
     * past the page: it goes to line 60, not to the status line.
     */
    @Test
    void ctrlDAtTheEndOfTheTextStopsAtTheLastLineAboveTheBars() throws IOException {
        MousemasterHarness harness = openPageWithBars(page.subList(0, 60), 49, 5);
        harness.keys("+leftctrl d -leftctrl wait-1500");
        assertEquals(180, harness.pageOffset());
        assertEquals(new Point(55, 1050), harness.target());
    }

    @Test
    void aSelectionOfLinesKeepsItsWholeFirstLineAfterAScroll() throws IOException {
        MousemasterHarness harness = openPage(27, 6, browserNotchPixelCount);
        harness.keys("+leftshift v -leftshift +leftctrl f -leftctrl wait-600 y wait-50");
        assertTrue(harness.clipboardText().startsWith("line "), harness.clipboardText());
    }

    @Test
    void aChangeOfKindAfterAScrollCountsForTheLinesOutOfTheWindow() throws IOException {
        MousemasterHarness harness = openPage(27, 6, browserNotchPixelCount);
        harness.keys("v +leftctrl f -leftctrl wait-600 +leftshift v -leftshift y wait-50");
        assertTrue(harness.clipboardText().startsWith("line "), harness.clipboardText());
    }

    /** The end of the rectangle goes two columns to the right. */
    @Test
    void aRectangleGetsWiderAfterAScrollOnTheLinesOutOfTheWindow() throws IOException {
        MousemasterHarness harness = openPage(27, 1, browserNotchPixelCount);
        harness.keys("+leftctrl v f -leftctrl wait-600 0 l l l y wait-50");
        String[] lines = harness.clipboardText().split("\n");
        assertEquals(lines[lines.length - 1].length(), lines[0].length());
    }

    @Test
    void hMAndLGoToTheLinesOfTheViewport() throws IOException {
        MousemasterHarness harness = openPageWithViewport();
        harness.keys("H wait-100");
        assertEquals(new Point(5, 50), harness.target());
        harness.keys("M wait-100");
        assertEquals(new Point(5, 550), harness.target());
        harness.keys("L wait-100");
        assertEquals(new Point(5, 1050), harness.target());
    }

    /** L goes to the last line of the page, and without the viewport to the status bar. */
    @Test
    void theViewportEndsWhenItsWindowMovesOrChangesItsSize() throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(
                Files.readString(Path.of("src/test/resources/vim-only.properties")) +
                "\nvirtual-key.vimscreenarea=pressed\n");
        Rectangle windowRectangle = new Rectangle(0, 0, 1920, 1080);
        for (Rectangle newWindowRectangle : List.of(windowRectangle,
                new Rectangle(10, 0, 1920, 1080), new Rectangle(0, 0, 1900, 1080))) {
            MousemasterHarness harness = new MousemasterHarness(configurationPath, List.of());
            harness.activateWindow(windowRectangle, 7);
            harness.showPage(List.of("tabs", "address"), page, List.of("status"),
                    browserNotchPixelCount, false);
            harness.moveMouse(5, 570);
            harness.keys("+leftctrl +leftshift v -leftshift -leftctrl wait-100 " +
                         "+leftctrl d -leftctrl wait-600");
            harness.activateWindow(newWindowRectangle, 7);
            harness.keys("L wait-100");
            assertEquals(newWindowRectangle.equals(windowRectangle) ? 1050 : 1070,
                    harness.target().y(), newWindowRectangle.toString());
        }
    }

    /** The page then ends at 680 pixels, and the old viewport at 1060, with no text between them. */
    @Test
    void aScrollAfterItsWindowMovesForgetsTheOldViewport() throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(
                Files.readString(Path.of("src/test/resources/vim-only.properties")) +
                "\nvirtual-key.vimscreenarea=pressed\n");
        MousemasterHarness harness = new MousemasterHarness(configurationPath, List.of());
        harness.activateWindow(new Rectangle(0, 0, 1920, 1080), 7);
        harness.showPage(List.of("tabs", "address"), page, List.of("status"),
                browserNotchPixelCount, false);
        harness.moveMouse(5, 570);
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl wait-100 " +
                     "+leftctrl d -leftctrl wait-600");
        harness.activateWindow(new Rectangle(0, 0, 1920, 1070), 7);
        List<String> emptyLinesAndStatus = new ArrayList<>(Collections.nCopies(19, ""));
        emptyLinesAndStatus.add("status");
        harness.showPage(List.of("tabs", "address"), page, emptyLinesAndStatus,
                browserNotchPixelCount, false);
        harness.keys("+leftctrl l -leftctrl wait-500 +leftctrl d -leftctrl wait-600 " +
                     "+leftctrl d -leftctrl wait-600 H z b wait-1500");
        assertEquals(670, harness.target().y());
    }

    @Test
    void jOnTheLastLineOfTheViewportScrolls() throws IOException {
        MousemasterHarness harness = openPageWithViewport();
        harness.keys("L j wait-600");
        assertEquals(358, harness.pageOffset());
        assertEquals(new Point(5, 712), harness.target());
    }

    /** The scan finds one block, as in a popup with its title close to its text. */
    @Test
    void kOnTheFirstLineOfTheViewportScrollsWithTheBarsInItsBlock() throws IOException {
        MousemasterHarness harness = openPageWithViewport();
        harness.setBarsInPageBlock(true);
        harness.keys("+leftctrl d -leftctrl wait-600 H k wait-600");
        assertEquals(183, harness.pageOffset());
        assertEquals(new Point(5, 387), harness.target());
    }

    /** A notch is 300 pixels. The target stays on line 51, and then goes to line 52. */
    @Test
    void jOnTheLastLineAboveTheBarsFindsTheViewport() throws IOException {
        MousemasterHarness harness = openPageWithBars(page, 50, 5);
        harness.keys("j wait-600");
        assertEquals(List.of(120), harness.wheelUnitCounts());
        assertEquals(new Point(55, 770), harness.target());
        harness.keys("L wait-100");
        assertEquals(1050, harness.target().y());
    }

    /** The scroll on the toolbar moves nothing while a caret makes the box of charlie taller. */
    @Test
    void aWordWithATallerBoxIsNoScrolledText() throws IOException {
        TextBlock toolbar = MousemasterHarness.block(600, 0, "bold");
        TextBlock paragraph = MousemasterHarness.block(0, 100, "alpha", "bravo");
        List<Rectangle> characterRectangles = IntStream.range(0, 7).mapToObj(
                characterIndex -> new Rectangle(characterIndex * 10, 152, 10, 36)).toList();
        MousemasterHarness harness = new MousemasterHarness(
                Path.of("src/test/resources/vim-only.properties"),
                List.of(toolbar, paragraph, MousemasterHarness.block(0, 160, "charlie")));
        harness.moveMouse(605, 10);
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl wait-100 j wait-200");
        harness.setBlocks(List.of(toolbar, paragraph, new TextBlock(List.of(List.of(
                new Word("charlie", new Rectangle(0, 152, 70, 36), characterRectangles))))));
        harness.keys("wait-1500 / c h a r l i e enter wait-100 k wait-600");
        assertEquals(new Point(5, 130), harness.target());
    }

    @Test
    void kOnTheFirstLineUnderTheBarsFindsTheViewport() throws IOException {
        MousemasterHarness harness = openPageWithBars(page, 0, 5);
        harness.keys("esc wait-100");
        harness.scrollPageByTheUser(400);
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl wait-100 k wait-600");
        assertEquals(700, harness.pageOffset());
        assertEquals(new Point(55, 330), harness.target());
    }

    @Test
    void jLeavesAPageThatDoesNotScroll() throws IOException {
        MousemasterHarness harness = openPageWithBars(page.subList(0, 10), 9, 5);
        harness.keys("j wait-600");
        assertEquals(List.of(120), harness.wheelUnitCounts());
        assertEquals(1070, harness.target().y());
    }

    /**
     * Four lines are after the block of three lines. The first active window has the four, the
     * second one has one of them, and the third one is beside the two blocks.
     */
    @Test
    void jLeavesABlockWithMoreLinesAfterItInTheWindow() throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(
                Files.readString(Path.of("src/test/resources/vim-only.properties")) +
                "\nvirtual-key.vimscreenarea=pressed\n");
        for (Rectangle windowRectangle : List.of(new Rectangle(0, 0, 960, 1080),
                new Rectangle(0, 0, 960, 130), new Rectangle(960, 0, 960, 1080))) {
            MousemasterHarness harness = new MousemasterHarness(configurationPath, List.of(
                    MousemasterHarness.block(0, 0, "alpha", "bravo", "charlie"),
                    MousemasterHarness.block(0, 100, "delta", "echo", "golf", "hotel")));
            harness.activateWindow(windowRectangle, 7);
            harness.moveMouse(5, 50);
            harness.keys("+leftctrl +leftshift v -leftshift -leftctrl wait-100 j wait-600");
            assertEquals(windowRectangle.height() == 130 ? List.of(120) : List.of(),
                    harness.wheelUnitCounts(), windowRectangle.toString());
            assertEquals(new Point(5, 110), harness.target());
        }
    }

    @Test
    void jLeavesABlockInTheViewport() throws IOException {
        MousemasterHarness harness = openPageWithViewport();
        int wheelUnitCount = harness.wheelUnitCounts().size();
        harness.setBlocks(List.of(MousemasterHarness.block(0, 100, "alpha", "bravo"),
                MousemasterHarness.block(0, 200, "charlie")));
        harness.keys("+leftctrl l -leftctrl wait-500 / b r a v o enter wait-100 j wait-600");
        assertEquals(new Point(5, 210), harness.target());
        assertEquals(wheelUnitCount, harness.wheelUnitCounts().size());
    }

    @Test
    void jThatFindsTheViewportPutsTheMouseOnTheTargetFirst() throws IOException {
        MousemasterHarness harness = openPageWithBars(page, 50, 5);
        harness.moveMouse(new Point(5, MousemasterHarness.lineHeight / 2));
        harness.keys("j wait-600");
        assertEquals(300, harness.pageOffset());
    }

    @Test
    void aNudgeThatFindsTheViewportIsNoFailedMove() throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.33",
                "text-mode.target.follows=text", "text-mode.mouse.nudge-unit=cell",
                "text-mode.mouse.nudge-scrolls-at-last-cell=true",
                "text-mode.nudge-target.down=+j", "text-mode.to.idle-mode=+iscommandfailed");
        harness.setBlocks(List.of(MousemasterHarness.block(0, 0, "alpha", "bravo"),
                MousemasterHarness.block(0, 100, "charlie")));
        harness.moveMouse(5, 30);
        harness.keys("t wait-100 +j wait-600 -j");
        assertEquals("text-mode", harness.modeName());
        assertEquals(110, harness.target().y());
    }

    @Test
    void aNudgeLeavesABlockWithoutNudgeScrollsAtLastCell() throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.33",
                "text-mode.target.follows=text", "text-mode.mouse.nudge-unit=cell",
                "text-mode.nudge-target.down=+j");
        harness.setBlocks(List.of(MousemasterHarness.block(0, 0, "alpha", "bravo"),
                MousemasterHarness.block(0, 100, "charlie")));
        harness.moveMouse(5, 30);
        harness.keys("t wait-100 j wait-600");
        assertEquals(110, harness.target().y());
        assertEquals(List.of(), harness.wheelUnitCounts());
    }

    /** The scroll on the status bar moves nothing, and the page can still scroll. */
    @Test
    void jOnTheLastLineOfTheViewportScrollsAfterAScrollOfNothingOutsideIt() throws IOException {
        MousemasterHarness harness = openPageWithViewport();
        harness.keys("/ s t a t u s enter wait-100 j wait-3000");
        int pageOffset = harness.pageOffset();
        harness.keys("/ 5 1 enter wait-100 j wait-600");
        assertEquals(pageOffset + 358, harness.pageOffset());
    }

    @Test
    void wOnTheLastWordOfTheViewportGoesToItsEnd() throws IOException {
        MousemasterHarness harness = openPageWithViewport();
        harness.keys("L w w");
        assertEquals(new Point(65, 1050), harness.target());
    }

    /** The status bar does not move with the page, and a search still finds its text. */
    @Test
    void aSearchFindsTheTextOfTheBars() throws IOException {
        MousemasterHarness harness = openPageWithViewport();
        harness.keys("/ s t a t u s enter wait-100");
        assertEquals(new Point(5, 1070), harness.target());
    }

    /**
     * The page has no a. After the a of address comes a d, so d types and is no label: s a d
     * then finds address.
     */
    @Test
    void aJumpFindsTheTextOfTheBars() throws IOException {
        MousemasterHarness harness = openPageWithViewport();
        harness.keys("s a d enter wait-100");
        assertEquals(new Point(5, 30), harness.target());
    }

    /** After two Ctrl+F, the last line of the viewport has three digits, unlike line 51. */
    @Test
    void theMovesAfterAScrollReadTheTextOfTheNewScan() throws IOException {
        MousemasterHarness harness = openPageWithViewport();
        harness.keys("L +leftctrl f -leftctrl wait-600 +leftctrl f -leftctrl wait-600 L e e wait-100");
        assertEquals(new Point(75, 1034), harness.target());
    }

    private static MousemasterHarness openPageWithViewport() throws IOException {
        MousemasterHarness harness = openPageWithBars(page, 26, 5);
        harness.keys("+leftctrl d -leftctrl wait-600 +leftctrl u -leftctrl wait-600");
        return harness;
    }

    private static MousemasterHarness openPageWithBars(List<String> lines, int lineIndex,
                                                       int characterIndex) throws IOException {
        MousemasterHarness harness = new MousemasterHarness(
                Path.of("src/test/resources/vim-only.properties"), List.of());
        harness.showPage(List.of("tabs", "address"), lines, List.of("status"),
                browserNotchPixelCount, false);
        Point center = center(lineIndex, characterIndex);
        harness.moveMouse(new Point(center.x(), center.y() + 2 * MousemasterHarness.lineHeight));
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl wait-100");
        return harness;
    }

    /** The nudge scrolls two screens: the scans before and after it have no text in common. */
    @Test
    void aSavedPositionIsKeptAfterANudgeLongerThanTheScreen() throws IOException {
        MousemasterHarness harness = new MousemasterHarness(
                MousemasterHarness.configurationFile(List.of(
                        "idle-mode.to.text-mode=+t",
                        "text-mode.overlay.type=ui-ocr",
                        "text-mode.mouse.follows=none",
                        "text-mode.wheel.nudge-unit=area",
                        "text-mode.wheel.nudge-distance=2",
                        "text-mode.nudge-wheel.down=+d",
                        "text-mode.save.mark-position-history=+m",
                        "text-mode.cycle-next.mark-position-history=+b",
                        "mark-position-history.follows=text")), List.of());
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100 m d wait-1500");
        assertEquals(2 * 1080, harness.pageOffset());
        harness.keys("b wait-3000");
        assertEquals(27, (int) (harness.target().y() + harness.pageOffset()) /
                         MousemasterHarness.lineHeight);
    }

    /** The middle of the line is 2 pixels over the edge of the page: the line is half hidden. */
    @Test
    void aTargetOnALineCutByTheEdgeOfTheViewportScrolls() throws IOException {
        MousemasterHarness harness = openPageWithBars(page, 1, 5);
        harness.setCutLinesRead(true);
        harness.scrollPageByTheUser(5);
        harness.keys("wait-600 esc");
        harness.moveMouse(new Point(55, 38));
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl wait-100");
        assertEquals(38, harness.target().y());
        harness.keys("+leftctrl d -leftctrl wait-1500");
        assertTrue(harness.pageOffset() > 400);
    }

    /** The mouse is on the tabs, where a wheel event scrolls nothing. */
    @Test
    void aScrollPutsTheMouseOnTheTargetFirst() throws IOException {
        MousemasterHarness harness = openPageWithBars(page, 0, 5);
        Point target = harness.target();
        harness.moveMouse(new Point(5, MousemasterHarness.lineHeight / 2));
        assertEquals(target, harness.target());
        harness.keys("+leftctrl e -leftctrl wait-600");
        assertEquals(target, harness.mouse());
        assertTrue(harness.pageOffset() > 0);
    }

    /** j at the last line scrolls: the wheel event goes to the target. */
    @Test
    void jAtTheLastLinePutsTheMouseOnTheTargetFirst() throws IOException {
        MousemasterHarness harness = openPageWithViewport();
        int pageOffset = harness.pageOffset();
        harness.moveMouse(new Point(5, MousemasterHarness.lineHeight / 2));
        harness.keys("+leftshift l -leftshift j wait-600");
        assertTrue(harness.pageOffset() > pageOffset);
    }

    /** The scroll of the user starts in vim-mode: the target stays on its text. */
    @Test
    void aScrollOfTheUserAfterCtrlDKeepsTheTargetOnItsText() throws IOException {
        MousemasterHarness harness = openPage(26, 5, browserNotchPixelCount);
        harness.keys("+leftctrl d -leftctrl wait-600");
        Point target = harness.target();
        harness.scrollPageByTheUser(40);
        harness.keys("wait-600");
        assertEquals(new Point(target.x(), target.y() - 100), harness.target());
    }

    /** 0.85 of the window. */
    @Test
    void ctrlFScrollsMostOfTheWindow() throws IOException {
        MousemasterHarness harness = openPage(26, 5, browserNotchPixelCount);
        harness.keys("+leftctrl f -leftctrl wait-600");
        assertEquals(918, harness.pageOffset());
    }

    /**
     * The scroll of a third of the window, 358 pixels, keeps the target on line 54, then j goes
     * to line 55.
     */
    /** Line 105 has 8 characters: its end is right of the end of line 50. */
    @Test
    void aSeriesOfJAfterDollarKeepsTheLineEndsAcrossTheScrolls() throws IOException {
        MousemasterHarness harness = openPage(49, 0, browserNotchPixelCount);
        harness.keys("$ 5 5 j wait-3000");
        assertEquals(new Point(75, center(104, 7).y() - harness.pageOffset()),
                harness.target());
    }

    @Test
    void jAtTheLastLineScrollsAThirdOfTheWindow() throws IOException {
        MousemasterHarness harness = openPage(53, 5, browserNotchPixelCount);
        harness.keys("j wait-600");
        assertEquals(358, harness.pageOffset());
        assertEquals(new Point(55, 732), harness.target());
    }

    @Test
    void theStatusBarShowsScanningAndTheBoxOfTheTargetHidesDuringAScroll() throws IOException {
        MousemasterHarness harness = openPage(26, 5, browserNotchPixelCount);
        harness.keys("+leftctrl d -leftctrl wait-50");
        assertTrue(harness.drawnIndicator().layerByName().get("scanning-indicator").enabled());
        assertFalse(harness.drawnIndicator().layerByName().get("target-indicator").enabled());
        harness.keys("wait-600");
        assertFalse(harness.drawnIndicator().layerByName().get("scanning-indicator").enabled());
        assertTrue(harness.drawnIndicator().layerByName().get("target-indicator").enabled());
    }

    @Test
    void twoEnterClicksTwoTimes() throws IOException {
        MousemasterHarness harness = openPage(26, 5, browserNotchPixelCount);
        harness.keys("2 enter wait-200");
        assertEquals(2, harness.leftReleaseCount());
    }

    /** Line 27 of the page is the 26th line of the screen. */
    @Test
    void ctrlEScrollsOneLineAndKeepsTheTargetOnItsText() throws IOException {
        MousemasterHarness harness = openPage(26, 5, browserNotchPixelCount);
        harness.keys("+leftctrl e -leftctrl wait-600");
        assertEquals(20, harness.pageOffset());
        assertEquals(center(25, 5), harness.target());
    }

    @Test
    void aCountOfCtrlEScrollsThatManyLines() throws IOException {
        MousemasterHarness harness = openPage(26, 5, browserNotchPixelCount);
        harness.keys("3 +leftctrl e -leftctrl wait-600");
        assertEquals(60, harness.pageOffset());
        assertEquals(center(23, 5), harness.target());
    }

    @Test
    void ctrlYScrollsBackOneLine() throws IOException {
        MousemasterHarness harness = openPage(26, 5, browserNotchPixelCount);
        harness.keys("3 +leftctrl e -leftctrl wait-600 +leftctrl y -leftctrl wait-600");
        assertEquals(40, harness.pageOffset());
        assertEquals(center(24, 5), harness.target());
    }

    @Test
    void ztPutsTheLineOfTheTargetAtTheTop() throws IOException {
        MousemasterHarness harness = openPage(29, 5, browserNotchPixelCount);
        harness.keys("z t wait-600");
        assertEquals(580, harness.pageOffset());
        assertEquals(center(0, 5), harness.target());
    }

    @Test
    void zzPutsTheLineOfTheTargetAtTheMiddle() throws IOException {
        MousemasterHarness harness = openPage(39, 5, browserNotchPixelCount);
        harness.keys("z z wait-600");
        assertEquals(250, harness.pageOffset());
        assertEquals(new Point(center(39, 5).x(), 540), harness.target());
    }

    /** After Ctrl+D, the target is on line 54 of the page. */
    @Test
    void zbPutsTheLineOfTheTargetAtTheBottom() throws IOException {
        MousemasterHarness harness = openPage(26, 5, browserNotchPixelCount);
        harness.keys("+leftctrl d -leftctrl wait-600 z b wait-600");
        assertEquals(0, harness.pageOffset());
        assertEquals(center(53, 5), harness.target());
    }

    @Test
    void zEnterPutsTheLineAtTheTopAndTheTargetAtItsStart() throws IOException {
        MousemasterHarness harness = openPage(29, 5, browserNotchPixelCount);
        harness.keys("z enter wait-600");
        assertEquals(580, harness.pageOffset());
        assertEquals(center(0, 0), harness.target());
    }

    @Test
    void zDotPutsTheLineAtTheMiddleAndTheTargetAtItsStart() throws IOException {
        MousemasterHarness harness = openPage(39, 5, browserNotchPixelCount);
        harness.keys("z . wait-600");
        assertEquals(250, harness.pageOffset());
        assertEquals(new Point(center(39, 0).x(), 540), harness.target());
    }

    @Test
    void zMinusPutsTheLineAtTheBottomAndTheTargetAtItsStart() throws IOException {
        MousemasterHarness harness = openPage(26, 5, browserNotchPixelCount);
        harness.keys("+leftctrl d -leftctrl wait-600 z minus wait-600");
        assertEquals(0, harness.pageOffset());
        assertEquals(center(53, 0), harness.target());
    }

    /** Line 5 of the viewport goes to the top, and the target keeps its column, as in vim. */
    @Test
    void aCountOfZtPutsThatLineOfTheViewportAtTheTopInTheSameColumn() throws IOException {
        MousemasterHarness harness = openPage(29, 5, browserNotchPixelCount);
        harness.keys("5 z t wait-600");
        assertEquals(80, harness.pageOffset());
        assertEquals(center(0, 5), harness.target());
    }

    /** After Ctrl+E, line 5 of the viewport is line 6 of the page. */
    @Test
    void aCountOfZtAfterAScrollPutsThatLineAtTheTopInTheSameColumn() throws IOException {
        MousemasterHarness harness = openPage(26, 5, browserNotchPixelCount);
        harness.keys("+leftctrl e -leftctrl wait-600 5 z t wait-600");
        assertEquals(100, harness.pageOffset());
        assertEquals(center(0, 5), harness.target());
    }

    /** After Ctrl+E, line 5 of the viewport is line 6 of the page. The target goes to its start. */
    @Test
    void aCountOfZEnterAfterAScrollPutsThatLineAtTheTopAndTheTargetAtItsStart()
            throws IOException {
        MousemasterHarness harness = openPage(26, 5, browserNotchPixelCount);
        harness.keys("+leftctrl e -leftctrl wait-600 5 z enter wait-600");
        assertEquals(100, harness.pageOffset());
        assertEquals(center(0, 0), harness.target());
    }

    /** A count of zt is no count of the next key. */
    @Test
    void ztTakesTheMultiplier() throws IOException {
        MousemasterHarness harness = openPage(29, 5, browserNotchPixelCount);
        harness.keys("5 z t wait-600");
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_MULTIPLYING));
    }

    /** The count goes to the first command of the macro: the line start is that of line 5. */
    @Test
    void aCountOfZEnterPutsThatLineAtTheTopAndTheTargetAtItsStart() throws IOException {
        MousemasterHarness harness = openPage(29, 5, browserNotchPixelCount);
        harness.keys("5 z enter wait-600");
        assertEquals(80, harness.pageOffset());
        assertEquals(center(0, 0), harness.target());
    }

    /**
     * Ctrl+E gives the viewport and 2.5 pixels for a unit. Character 6 is 50 pixels from the left
     * edge.
     */
    @Test
    void zsScrollsTheCharacterOfTheTargetToTheLeftEdge() throws IOException {
        MousemasterHarness harness = openPage(26, 5, browserNotchPixelCount);
        harness.keys("+leftctrl e -leftctrl wait-600 z s wait-600");
        assertEquals(20, harness.horizontalWheelUnitCounts().getFirst());
    }

    /** The longest lines of the viewport end 70 pixels from the left edge. */
    @Test
    void zeScrollsTheCharacterOfTheTargetToTheRightEdge() throws IOException {
        MousemasterHarness harness = openPage(26, 0, browserNotchPixelCount);
        harness.keys("+leftctrl e -leftctrl wait-600 z e wait-600");
        assertEquals(-24, harness.horizontalWheelUnitCounts().getFirst());
    }

    /** Line 30 goes under the bars, to 40 pixels, not to the top of the window. */
    @Test
    void ztPutsTheLineOfTheTargetUnderTheBars() throws IOException {
        MousemasterHarness harness = openPageWithBars(page, 29, 5);
        harness.keys("z t wait-600");
        assertEquals(580, harness.pageOffset());
        assertEquals(new Point(55, 50), harness.target());
    }

    /** After Ctrl+D, the target is on line 54 of the page, and it goes to 1040 pixels. */
    @Test
    void zbPutsTheLineOfTheTargetAboveTheBars() throws IOException {
        MousemasterHarness harness = openPageWithBars(page, 26, 5);
        harness.keys("+leftctrl d -leftctrl wait-600 z b wait-600");
        assertEquals(60, harness.pageOffset());
        assertEquals(new Point(55, 1050), harness.target());
    }

    /**
     * The second Ctrl+U scrolls only the 40 pixels that are left. The last line of the page is
     * then line 51, 1000 pixels from the first one.
     */
    @Test
    void aScrollThatTheStartOfTheTextStopsDoesNotChangeTheNextOne() throws IOException {
        MousemasterHarness harness = openPageWithBars(page, 29, 5);
        harness.keys("z t wait-600");
        assertEquals(580, harness.pageOffset());
        harness.keys("+leftctrl u -leftctrl wait-1500 +leftctrl u -leftctrl wait-1500");
        assertEquals(0, harness.pageOffset());
        harness.keys("L z t wait-600");
        assertEquals(1000, harness.pageOffset());
        assertEquals(new Point(5, 50), harness.target());
    }

    /**
     * Each fourth line is empty, and the line at the top of the first scan of the viewport can
     * be one of them.
     */
    @Test
    void ztPutsTheLineAtTheTopOfAViewportThatStartsWithAnEmptyLine() throws IOException {
        List<String> pageWithEmptyLines = IntStream.rangeClosed(1, 200)
                .mapToObj(number -> number % 4 == 1 ? "" : "line " + number).toList();
        for (int lineIndex = 21; lineIndex <= 27; lineIndex++) {
            if (pageWithEmptyLines.get(lineIndex).isEmpty())
                continue;
            MousemasterHarness harness = openPageWithBars(pageWithEmptyLines, lineIndex, 5);
            harness.keys("z t wait-1500");
            assertEquals(lineIndex * 20, harness.pageOffset());
            int wheelUnitCount = harness.wheelUnitCounts().size();
            harness.keys("z t wait-1500");
            assertEquals(wheelUnitCount, harness.wheelUnitCounts().size());
        }
    }

    /**
     * Each third line is empty, and the first viewport starts one line too low. The scroll of zt
     * shows its real top, and zt then scrolls the line that is left.
     */
    @Test
    void ztChecksTheLineOnceItsScrollShowsTheTopOfTheViewport() throws IOException {
        List<String> pageWithEmptyLines = IntStream.rangeClosed(1, 200)
                .mapToObj(number -> number % 3 == 0 ? "" : "line " + number).toList();
        MousemasterHarness harness = openPageWithBars(pageWithEmptyLines, 10, 5);
        harness.keys("z t wait-1500");
        assertEquals(200, harness.pageOffset());
        harness = openPageWithBars(pageWithEmptyLines, 10, 5);
        harness.keys("+leftctrl e -leftctrl wait-1500 z t wait-1500");
        assertEquals(200, harness.pageOffset());
    }

    /** The first scroll gives the viewport and 2.5 pixels for a unit: 480 pixels are left. */
    @Test
    void theScrollThatFindsTheViewportIsTheFirstOneOfZt() throws IOException {
        MousemasterHarness harness = openPageWithBars(page, 29, 5);
        harness.keys("z t wait-1500");
        assertEquals(List.of(40, 192), harness.wheelUnitCounts());
    }

    /** The page scrolls 180 pixels at most. The user then scrolls back 60 of them. */
    @Test
    void ztThatStopsAtTheEndOfTheTextDoesNotGoOnAfterAWheelEventOfTheUser() throws IOException {
        MousemasterHarness harness = openPageWithBars(page.subList(0, 60), 29, 5);
        harness.keys("+leftctrl e -leftctrl wait-1500 z t wait-3000");
        assertEquals(180, harness.pageOffset());
        harness.scrollPageByTheUser(-24);
        harness.keys("wait-3000");
        assertEquals(120, harness.pageOffset());
    }

    /** The app shows one more bar: the viewport of before has a text that does not move. */
    @Test
    void aNewBarMakesTheViewportSmaller() throws IOException {
        MousemasterHarness harness = openPageWithBars(page, 29, 5);
        harness.keys("z t wait-1500");
        harness.showPage(List.of("tabs", "address", "bookmarks"), page, List.of("status"),
                browserNotchPixelCount, false);
        harness.keys("+leftctrl l -leftctrl wait-500 M z t wait-1500");
        assertEquals(70, harness.target().y());
    }

    /**
     * Lines 101 to 105 are empty and at the top of the viewport: the scan reads no line at the
     * target. zb scrolls the height of the target, 80 pixels from the top of the window, to 1040.
     */
    @Test
    void zbOfATargetWhoseLineTheScanDidNotReadScrollsItsHeight() throws IOException {
        List<String> pageWithEmptyLines = IntStream.rangeClosed(1, 200)
                .mapToObj(number -> number > 100 && number <= 105 ? "" : "line " + number).toList();
        MousemasterHarness harness = openPageWithBars(pageWithEmptyLines, 29, 5);
        harness.keys("z t wait-1500");
        harness.scrollPageByTheUser((int) ((2000 - 580) / (browserNotchPixelCount / 120)));
        harness.keys("wait-1500 esc wait-100");
        assertEquals(2000, harness.pageOffset());
        harness.moveMouse(5, 90);
        int wheelUnitCount = harness.wheelUnitCounts().size();
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl wait-200 z b wait-1500");
        assertEquals(1040, harness.pageOffset());
        assertEquals(wheelUnitCount + 1, harness.wheelUnitCounts().size());
    }

    /** A notch is three lines. Nine notches scroll 540 of the 580 pixels, and ten 600. */
    @Test
    void ztInAnAppOfWholeNotchesKeepsTheLineInTheViewport() throws IOException {
        MousemasterHarness harness = openPageWithBars(page, 29, 5);
        harness.showPage(List.of("tabs", "address"), page, List.of("status"),
                wholeNotchPixelCount, true);
        harness.keys("z t wait-3000");
        assertEquals(540, harness.pageOffset());
        assertEquals(new Point(55, 90), harness.target());
        int wheelUnitCount = harness.wheelUnitCounts().size();
        harness.keys("z t wait-1500");
        assertEquals(wheelUnitCount, harness.wheelUnitCounts().size());
    }

    /**
     * The center of line 29 is 60 pixels under the center of the viewport, and a notch is 40
     * pixels: one notch and two are as near. A second zz keeps the two notches of the first.
     */
    @Test
    void aSecondZzInAnAppOfWholeNotchesScrollsNothing() throws IOException {
        MousemasterHarness harness = openPageWithBars(page, 28, 5);
        harness.showPage(List.of("tabs", "address"), page, List.of("status"), 40, true);
        harness.keys("+leftctrl l -leftctrl wait-500 z z wait-3000");
        assertEquals(80, harness.pageOffset());
        int wheelUnitCount = harness.wheelUnitCounts().size();
        harness.keys("z z wait-3000");
        assertEquals(80, harness.pageOffset());
        assertEquals(wheelUnitCount, harness.wheelUnitCounts().size());
    }

    /** The app shows an empty page, and the viewport of the page before counts. */
    @Test
    void ztInAViewportWithNoTextKeepsTheTarget() throws IOException {
        MousemasterHarness harness = openPageWithViewport();
        harness.showPage(List.of("tabs", "address"), List.of(), List.of("status"),
                browserNotchPixelCount, false);
        harness.keys("+leftctrl l -leftctrl wait-500");
        Point target = harness.target();
        harness.keys("z t wait-3000");
        assertEquals(target, harness.target());
    }

    /** zb of the first line scrolls 1000 of the 1020 pixels: the two screens share one line. */
    @Test
    void zbOfTheFirstLineKeepsTheTargetOnIt() throws IOException {
        MousemasterHarness harness = openPageWithBars(page, 29, 5);
        harness.keys("z t wait-600 L z t wait-600");
        assertEquals(1580, harness.pageOffset());
        assertEquals(new Point(5, 50), harness.target());
        harness.keys("z b wait-1500");
        assertEquals(580, harness.pageOffset());
        assertEquals(new Point(5, 1050), harness.target());
    }

    /**
     * The app scrolls three times as far as before: zt and zb go past the page that shows, and
     * their scans cannot measure it. The next zt measures the app again, and stops 2 pixels from
     * the top: a unit is 7.5 pixels.
     */
    @Test
    void afterTwoScrollsTooLongToMeasureTheNextOneMeasuresTheApp() throws IOException {
        MousemasterHarness harness = openPageWithBars(page, 29, 5);
        harness.keys("z t wait-600");
        harness.showPage(List.of("tabs", "address"), page, List.of("status"),
                3 * browserNotchPixelCount, false);
        harness.keys("+leftctrl l -leftctrl wait-500 L z t wait-1500");
        assertEquals(2980, harness.pageOffset());
        assertEquals(new Point(5, 50), harness.target());
        harness.keys("H z b wait-3000");
        assertEquals(0, harness.pageOffset());
        harness.keys("L z t wait-3000");
        assertEquals(998, harness.pageOffset());
        assertEquals(new Point(5, 52), harness.target());
    }

    /** The lines of the bars are not lines of the viewport: line 5 is line 5 of the page. */
    @Test
    void aCountOfZtCountsTheLinesOfTheViewport() throws IOException {
        MousemasterHarness harness = openPageWithBars(page, 26, 5);
        harness.keys("5 z t wait-600");
        assertEquals(80, harness.pageOffset());
        assertEquals(new Point(55, 50), harness.target());
    }

    /** Line 1 goes under the bars: the target goes to line 2, the nearest line of the page. */
    @Test
    void ctrlEOnTheFirstLineMovesTheTargetToTheNextLine() throws IOException {
        MousemasterHarness harness = openPageWithBars(page, 0, 5);
        harness.keys("+leftctrl e -leftctrl wait-600");
        assertEquals(20, harness.pageOffset());
        assertEquals(new Point(55, 50), harness.target());
    }

    /** A count of zs is no count of the next key. */
    @Test
    void zsRemovesTheMultiplier() throws IOException {
        MousemasterHarness harness = openPage(26, 5, browserNotchPixelCount);
        harness.keys("3 z s wait-600");
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_MULTIPLYING));
    }

    /** Character 7 is 10 pixels from character 6: 20 units of the estimate of the line pitch. */
    @Test
    void zlAndZhScrollOneCharacter() throws IOException {
        MousemasterHarness harness = openPage(26, 6, browserNotchPixelCount);
        harness.keys("z l wait-1500");
        assertEquals(20, harness.horizontalWheelUnitCounts().getFirst());
        harness.keys("z h wait-600");
        assertTrue(harness.horizontalWheelUnitCounts().contains(-20));
    }

    /** Character 6 starts a word, and the blank before it is a character, as in vim. */
    @Test
    void zhFromTheFirstLetterOfAWordScrollsOneCharacter() throws IOException {
        MousemasterHarness harness = openPage(26, 5, browserNotchPixelCount);
        harness.keys("z h wait-600");
        assertEquals(-20, harness.horizontalWheelUnitCounts().getFirst());
    }

    @Test
    void zLAndZHScrollHalfOfTheWindow() throws IOException {
        MousemasterHarness harness = openPage(26, 5, browserNotchPixelCount);
        harness.keys("z +leftshift l -leftshift wait-1500");
        assertEquals(60, harness.horizontalWheelUnitCounts().getFirst());
        harness.keys("z +leftshift h -leftshift wait-600");
        assertTrue(harness.horizontalWheelUnitCounts().contains(-60));
    }

    private static MousemasterHarness openPage(int lineIndex, int characterIndex,
                                               double notchPixelCount) throws IOException {
        return openPage(page, lineIndex, characterIndex, notchPixelCount);
    }

    private static MousemasterHarness openPage(List<String> lines, int lineIndex,
                                               int characterIndex, double notchPixelCount)
            throws IOException {
        MousemasterHarness harness = new MousemasterHarness(
                Path.of("src/test/resources/vim-only.properties"), List.of());
        harness.showPage(lines, notchPixelCount, false);
        harness.moveMouse(center(lineIndex, characterIndex));
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl wait-100");
        return harness;
    }

    @Test
    void theStopOfStartWheelIsNotBuffered() throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.5",
                "text-mode.overlay.buffer-key-events-until-scan=true",
                "text-mode.start-wheel.down=+n",
                "text-mode.stop-wheel.down=-n",
                "text-mode.scan=+isscreensettled");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100 +n wait-200 -n wait-600");
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_OVERLAY_STALE));
    }

    /** n is held 300 ms during the scan: after the scan, it is a hold of 300 ms, not of 0 ms. */
    @Test
    void aKeyHeldDuringTheScanKeepsItsPressAndReleaseTimes() throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.5",
                "text-mode.overlay.buffer-key-events-until-scan=true",
                "text-mode.to.idle-mode=+n-250 -n");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100");
        harness.wheel();
        harness.keys("wait-20 +n wait-300 -n");
        assertEquals("text-mode", harness.modeName());
        harness.keys("wait-1000");
        assertEquals("idle-mode", harness.modeName());
    }

    /** The OS stops the repeat of x in the buffer: one release of x, not one each frame. */
    @Test
    void aKeyThatTheOsStoppedRepeatingInTheBufferIsReleasedOneTime() throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.5",
                "text-mode.overlay.buffer-key-events-until-scan=true");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100 +x +x");
        for (int wheelEvent = 0; wheelEvent < 5; wheelEvent++) {
            harness.wheel();
            harness.keys("wait-300");
        }
        harness.keys("wait-800");
        assertEquals(1, harness.sentMacroMoves().stream()
                                .filter(move -> move.equals(new ResolvedKeyMacroMove(
                                        Key.ofName("x"), false, MacroMoveDestination.OS)))
                                .count());
    }

    /** The text mode starts again before the screen is still: the nudge does not go on. */
    @Test
    void aModeWithoutTheOverlayEndsTheWaitAndTheNudge() throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.5", "text-mode.to.idle-mode=+esc");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100 d esc t wait-600");
        assertEquals(List.of(60), harness.wheelUnitCounts());
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_OVERLAY_STALE));
    }

    /** The next nudge has no text to measure from, and the one after it measures again. */
    @Test
    void aScanErrorEndsTheNudge() throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.5");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100");
        harness.setScansFail(true);
        harness.keys("d wait-300");
        harness.setScansFail(false);
        harness.keys("d wait-500 d wait-500");
        assertEquals(List.of(60, 60, 60, 156), harness.wheelUnitCounts());
    }

    /** The scan of the wheel event finds nothing. Then m waits for a jump, not for a scan. */
    @Test
    void aKeyThatWaitsForAJumpAfterAScanThatFoundNothingIsNotDropped() throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(List.of(
                "idle-mode.to.text-mode=+t",
                "text-mode.overlay.type=ui-ocr",
                "text-mode.overlay.buffer-key-events-until-scan=true",
                "text-mode.mouse.smooth-jump-velocity=1000",
                "text-mode.macro.click=+c -> @move-to.overlay-center @press.left @release.left",
                "text-mode.to.idle-mode=+m",
                "text-mode.scan=+isscreensettled"));
        MousemasterHarness harness = new MousemasterHarness(configurationPath, List.of());
        harness.showPage(page, browserNotchPixelCount, false);
        harness.moveMouse(center(26, 5));
        harness.keys("t wait-100");
        harness.setBlocks(List.of());
        harness.wheel();
        harness.keys("wait-600 c m wait-2000");
        assertEquals(2, harness.leftButtonPoints().size());
        assertEquals("idle-mode", harness.modeName());
    }

    /**
     * The scan of the first wheel event finds nothing. The second wheel event moves nothing, so the
     * last scan is still the one that found nothing.
     */
    @Test
    void aKeyAfterAScrollThatMovesNothingIsDroppedIfTheLastScanFoundNothing() throws IOException {
        MousemasterHarness harness = nudgeHarness("pixel", "150",
                "text-mode.overlay.buffer-key-events-until-scan=true",
                "text-mode.mouse.nudge-unit=cell",
                "text-mode.nudge-target.down=+j");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100");
        harness.setBlocks(List.of());
        harness.wheel();
        harness.keys("wait-600");
        harness.wheel();
        harness.keys("j wait-600");
        assertEquals(center(26, 5), harness.target());
    }

    @Test
    void theFirstScanOfAModeDoesNotMoveTheTargetWithTheTextOfTheLastTime() throws IOException {
        MousemasterHarness harness = open(numberedLines, 4, 5);
        harness.keys("esc wait-100");
        harness.setBlocks(List.of(block(numberedLines.subList(3, 15))));
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl wait-100");
        assertEquals(center(4, 5), harness.target());
    }

    /** The second nudge scrolls up while the first one waits: neither distance is known. */
    @Test
    void aNudgeInTheOtherDirectionHasNoKnownDistance() throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.5");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100 d u wait-800");
        assertEquals(List.of(60, -60), harness.wheelUnitCounts());
    }

    @Test
    void aNudgeOfTheMouseAtTheLastCellScrollsToo() throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.33",
                "text-mode.mouse.nudge-unit=cell",
                "text-mode.mouse.nudge-scrolls-at-last-cell=true",
                "text-mode.target.follows=text", "text-mode.nudge.down=+j");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.moveMouse(center(53, 5));
        harness.keys("t wait-100 j wait-600");
        assertEquals(List.of(60, 83), harness.wheelUnitCounts());
        assertEquals(new Point(65, 732), harness.mouse());
    }

    /** After the scroll, the target goes three lines down from line 54. */
    @Test
    void aNudgeAtTheLastCellNudgesItsCountAfterTheScroll() throws IOException {
        MousemasterHarness harness = lastCellHarness();
        harness.showPage(page, browserNotchPixelCount, false);
        harness.moveMouse(center(53, 5));
        harness.keys("t wait-100 3 j wait-600");
        assertEquals(new Point(65, 772), harness.target());
    }

    @Test
    void aScanThatFindsNothingAfterTheScrollAtTheLastCellDropsItsNudge() throws IOException {
        MousemasterHarness harness = lastCellHarness();
        harness.showPage(page, browserNotchPixelCount, false);
        harness.moveMouse(center(53, 5));
        harness.keys("t wait-100 j");
        harness.setBlocks(List.of());
        harness.keys("wait-600");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.moveMouse(center(26, 5));
        harness.keys("s wait-100");
        assertEquals(new Point(55, 530), harness.target());
    }

    @Test
    void aNudgeOfCellsAtTheLastLineScrollsTheDistanceToTheLineAbove() throws IOException {
        MousemasterHarness harness = nudgeHarness("cell", "3");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.moveMouse(center(53, 5));
        harness.keys("t wait-100 d wait-500");
        assertEquals(60, harness.pageOffset());
    }

    /** A scroll unit of one pixel needs no first scroll of half a notch. */
    @Test
    void aScrollUnitThatIsAPixelSendsTheWholeDistance() throws IOException {
        MousemasterHarness harness = nudgeHarness("pixel", "150");
        harness.setScrollUnitIsPixel(true);
        harness.showPage(page, 120, false);
        harness.keys("t wait-100 d wait-500");
        assertEquals(List.of(150), harness.wheelUnitCounts());
    }

    @Test
    void aNudgeOfTheMouseByAreaWithoutAnOverlayDoesNotMove() throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(List.of(
                "idle-mode.mouse.nudge-unit=area",
                "idle-mode.nudge.down=+j"));
        MousemasterHarness harness = new MousemasterHarness(configurationPath, List.of());
        Point mouse = harness.mouse();
        harness.keys("j wait-100");
        assertEquals(mouse, harness.mouse());
    }

    /**
     * The band is below the text: the capture of all the area decides, and it fails. The area did
     * not change, so the scan takes the text of the last scan.
     */
    @Test
    void aCaptureOfTheAreaThatFailsScans() throws IOException {
        MousemasterHarness harness = open(numberedLines, 4, 5);
        harness.keys("wait-1000");
        int textScanCount = harness.indicatorsAtTextScans().size();
        int detectionCount = harness.detectionCount();
        harness.setAreaCapturesFail(true);
        harness.wheel();
        harness.keys("wait-600");
        assertEquals(textScanCount + 1, harness.indicatorsAtTextScans().size());
        assertEquals(detectionCount, harness.detectionCount());
    }

    /**
     * A background scan reads the moved text, and the next wheel event still finds the move: its
     * scan takes the text of the background scan.
     */
    @Test
    void aMoveThatABackgroundScanReadIsFoundAfterTheNextWheelEvent() throws IOException {
        MousemasterHarness harness = open(numberedLines, 4, 5);
        int detectionCount = harness.detectionCount();
        int textScanCount = harness.indicatorsAtTextScans().size();
        harness.setBlocks(List.of(block(numberedLines.subList(3, 15))));
        harness.keys("wait-1000");
        harness.wheel();
        harness.keys("wait-600");
        assertEquals(center(1, 5), harness.target());
        assertEquals(textScanCount + 2, harness.indicatorsAtTextScans().size());
        assertEquals(detectionCount + 1, harness.detectionCount());
    }

    @Test
    void withoutAnOverlayACaptureThatFailsEndsTheNudge() throws IOException {
        MousemasterHarness harness = noOverlayNudgeHarness();
        harness.showPage(page, browserNotchPixelCount, false);
        harness.setCapturesFail(true);
        harness.keys("d wait-600");
        assertEquals(List.of(60), harness.wheelUnitCounts());
    }

    @Test
    void aCountPastTheLastLineScrollsForTheRest() throws IOException {
        MousemasterHarness harness = lastCellHarness();
        harness.showPage(page, browserNotchPixelCount, false);
        harness.moveMouse(center(51, 5));
        harness.keys("t wait-100 5 j wait-600");
        assertEquals(new Point(65, 772), harness.target());
    }

    @Test
    void aSecondNudgeAtTheEndOfTheTextDoesNotScroll() throws IOException {
        MousemasterHarness harness = lastCellHarness();
        harness.showPage(page.subList(0, 54), browserNotchPixelCount, false);
        harness.moveMouse(center(53, 5));
        harness.keys("t wait-100 j wait-1500 +j wait-100");
        assertEquals(List.of(60, 60), harness.wheelUnitCounts());
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_COMMAND_FAILED));
    }

    @Test
    void aWheelEventAfterTheEndOfTheTextLetsTheNextNudgeScroll() throws IOException {
        MousemasterHarness harness = lastCellHarness();
        harness.showPage(page.subList(0, 54), browserNotchPixelCount, false);
        harness.moveMouse(center(53, 5));
        harness.keys("t wait-100 j wait-1500");
        harness.wheel();
        harness.keys("wait-600 j wait-1500");
        assertEquals(List.of(60, 60, 60, 60), harness.wheelUnitCounts());
    }

    /** The scan finds the page longer: the text goes on. */
    @Test
    void aScanAfterTheEndOfTheTextLetsTheNextNudgeScroll() throws IOException {
        MousemasterHarness harness = lastCellHarness();
        harness.showPage(page.subList(0, 54), browserNotchPixelCount, false);
        harness.moveMouse(center(53, 5));
        harness.keys("t wait-100 j wait-1500");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("s wait-100 j wait-600");
        assertEquals(List.of(60, 60, 60, 83), harness.wheelUnitCounts());
    }

    /** u scrolls up a third of the area: the nudge of j does not run after it. */
    @Test
    void aNudgeOfTheWheelDuringTheScrollAtTheLastCellDropsItsNudge() throws IOException {
        MousemasterHarness harness = lastCellHarness();
        harness.showPage(page, browserNotchPixelCount, false);
        harness.moveMouse(center(53, 5));
        harness.keys("t wait-100 j u wait-1500");
        assertEquals(center(53, 5), harness.target());
    }

    /** The wheel event of the user leaves the scroll unknown: the text may go on. */
    @Test
    void aWheelEventDuringTheScrollAtTheLastCellDoesNotEndTheText() throws IOException {
        MousemasterHarness harness = lastCellHarness();
        harness.showPage(page.subList(0, 54), browserNotchPixelCount, false);
        harness.moveMouse(center(53, 5));
        harness.keys("t wait-100 j");
        harness.wheel();
        harness.keys("wait-1500 j wait-1500");
        assertEquals(List.of(60, 60, 60), harness.wheelUnitCounts());
    }

    @Test
    void aNudgeOfTheTargetAtTheLastCellScrollsWithoutTheMouse() throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.33",
                "text-mode.mouse.follows=none", "text-mode.target.nudge-unit=cell",
                "text-mode.target.nudge-scrolls-at-last-cell=true",
                "text-mode.target.follows=text", "text-mode.nudge-target.down=+j");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.moveMouse(center(53, 5));
        harness.keys("wait-100 t wait-100 j wait-600");
        assertEquals(List.of(60, 83), harness.wheelUnitCounts());
        assertEquals(new Point(65, 732), harness.target());
    }

    /** x was pressed before the wait, and y during it. */
    @Test
    void aScanThatFindsNothingRunsOnlyTheReleaseOfAKeyPressedBeforeTheWait() throws IOException {
        MousemasterHarness harness = nudgeHarness("pixel", "150",
                "text-mode.overlay.buffer-key-events-until-scan=true",
                "text-mode.scan=+isscreensettled");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100 +x");
        harness.setBlocks(List.of());
        harness.wheel();
        harness.keys("-x +y -y wait-600");
        assertEquals(List.of(new ResolvedKeyMacroMove(Key.ofName("x"), false,
                MacroMoveDestination.OS)), harness.sentMacroMoves());
    }

    @Test
    void aNudgeWithoutAnOverlayPressesNoStaleOverlay() throws IOException {
        MousemasterHarness harness = noOverlayNudgeHarness();
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("d wait-50");
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_OVERLAY_STALE));
    }

    @Test
    void aRepeatOfANudgeKeyWithoutAnOverlayWaitsForTheNudge() throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(List.of(
                "idle-mode.wheel.nudge-distance=150",
                "idle-mode.nudge-wheel.down=+d",
                "idle-mode.key-repeat.enabled=true"));
        MousemasterHarness harness = new MousemasterHarness(configurationPath, List.of());
        harness.showPage(page, wholeNotchPixelCount, true);
        harness.keys("+d wait-700 -d wait-800");
        assertEquals(List.of(60, 60, 240), harness.wheelUnitCounts());
    }

    /**
     * The first nudge in an app of whole notches takes about 750 ms, and the three others add
     * their distance to it: 600 pixels, 10 notches of 60 pixels with the half notches that measure
     * the app.
     */
    @Test
    void nudgesWithoutAnOverlayBeforeTheEndOfTheFirstOneAddTheirDistance() throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(List.of(
                "idle-mode.wheel.nudge-distance=150",
                "idle-mode.nudge-wheel.down=+d"));
        MousemasterHarness harness = new MousemasterHarness(configurationPath, List.of());
        harness.showPage(page, wholeNotchPixelCount, true);
        harness.keys("d wait-500 d wait-100 d wait-100 d wait-1500");
        assertEquals(List.of(60, 60, 840, 240), harness.wheelUnitCounts());
        assertEquals(600, harness.pageOffset());
    }

    /** The second nudge goes with the ratio of the first, and the third adds its units. */
    @Test
    void aNudgeInTheSameDirectionAddsItsUnitsAtOnce() throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.5");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100 d wait-800 d d wait-800");
        assertEquals(List.of(60, 156, 216, 216), harness.wheelUnitCounts());
    }

    @Test
    void startWheelDuringANudgeEndsIt() throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.5",
                "text-mode.start-wheel.down=+n", "text-mode.stop-wheel.down=-n");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100 d +n wait-50 -n wait-800");
        assertFalse(harness.wheelUnitCounts().contains(156));
    }

    /** Three lines of 20 pixels for a notch: 0.5 pixel for a unit. */
    @Test
    void theFirstScrollOfAShortNudgeComesFromTheLinePitch() throws IOException {
        MousemasterHarness harness = nudgeHarness("pixel", "20");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100 d wait-800");
        assertEquals(40, harness.wheelUnitCounts().getFirst());
    }

    /** The text of the scan before does not give hints. */
    @Test
    void aScanErrorOfTheFirstScanOfAModeEmptiesTheOverlay() throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.5", "text-mode.to.idle-mode=+esc");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100 esc wait-100");
        harness.setBlocks(List.of(block(page.subList(1, 40))));
        harness.setScansFail(true);
        harness.keys("t wait-100");
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_OVERLAY_EMPTY));
    }

    @Test
    void theHotspotsTakeNoUnitOfACellOrAnAreaAndNoWheel() throws IOException {
        for (String property : List.of("idle-mode.hotspots.nudge-unit=area",
                "idle-mode.hotspots.nudge-unit=cell",
                "idle-mode.hotspots.nudge-scrolls-at-last-cell=true")) {
            Path configurationPath = MousemasterHarness.configurationFile(List.of(property));
            assertThrows(IllegalArgumentException.class,
                    () -> new MousemasterHarness(configurationPath, List.of()));
        }
    }

    @Test
    void ctrlUScrollsBackHalfOfTheWindow() throws IOException {
        MousemasterHarness harness = openPage(26, 5, browserNotchPixelCount);
        harness.keys("+leftctrl d -leftctrl wait-600 +leftctrl u -leftctrl wait-600");
        assertEquals(0, harness.pageOffset());
    }

    /** The scroll back is 367 units of 2.5 pixels: 917.5 pixels. */
    @Test
    void ctrlBScrollsBackMostOfTheWindow() throws IOException {
        MousemasterHarness harness = openPage(26, 5, browserNotchPixelCount);
        harness.keys("+leftctrl f -leftctrl wait-600 +leftctrl b -leftctrl wait-600");
        assertEquals(1, harness.pageOffset());
    }

    /** The scroll back is 367 units of 2.5 pixels: 917.5 pixels. */
    @Test
    void pageDownAndPageUpScrollMostOfTheWindow() throws IOException {
        MousemasterHarness harness = openPage(26, 5, browserNotchPixelCount);
        harness.keys("pagedown wait-600");
        assertEquals(918, harness.pageOffset());
        harness.keys("pageup wait-600");
        assertEquals(1, harness.pageOffset());
    }

    /**
     * After Ctrl+D, 26 k go to line 28, the first line on the screen. The scroll back is 143
     * units of 2.5 pixels: 357.5 pixels.
     */
    @Test
    void kAtTheFirstLineScrollsAThirdOfTheWindowBack() throws IOException {
        MousemasterHarness harness = openPage(26, 5, browserNotchPixelCount);
        harness.keys("+leftctrl d -leftctrl wait-600 2 6 k k wait-600");
        assertEquals(183, harness.pageOffset());
    }

    @Test
    void aModeWithoutTheOverlayReleasesIsScanFailed() throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.5", "text-mode.to.idle-mode=+esc");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100");
        harness.setScansFail(true);
        harness.keys("d wait-300 esc wait-100");
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_SCAN_FAILED));
    }

    /**
     * The user scrolls a notch, 300 pixels, and d comes before the scan of that scroll. The text of
     * the last scan is from before the scroll, so the nudge cannot measure its own scroll.
     */
    @Test
    void aNudgeBeforeTheScanOfAWheelEventSendsOnlyItsFirstScroll() throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.5");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100");
        harness.scrollPageByTheUser(120);
        harness.keys("d wait-1000");
        assertEquals(List.of(60), harness.wheelUnitCounts());
    }

    private static MousemasterHarness wheelToHarness(String place) throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.5",
                "text-mode.target.follows=text", "text-mode.wheel-to." + place + "=+o");
        harness.showPage(page, browserNotchPixelCount, false);
        return harness;
    }

    /** Line 30 starts 580 pixels from the top. */
    @Test
    void wheelToViewportTopScrollsTheLineOfTheTargetToTheTop() throws IOException {
        MousemasterHarness harness = wheelToHarness("viewport-top");
        harness.moveMouse(center(29, 5));
        harness.keys("t wait-100 o wait-600");
        assertEquals(580, harness.pageOffset());
        assertEquals(center(0, 5), harness.target());
    }

    @Test
    void wheelToWithoutTargetFollowsTextKeepsTheTarget() throws IOException {
        MousemasterHarness harness =
                nudgeHarness("area", "0.5", "text-mode.wheel-to.viewport-top=+o");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.moveMouse(center(29, 5));
        harness.keys("t wait-100 o wait-600");
        assertEquals(580, harness.pageOffset());
        assertEquals(center(29, 5), harness.target());
    }

    /** Line 9 ends 5 pixels left of the target, and starts 3 pixels above it. */
    @Test
    void wheelToViewportTopScrollsTheLineBesideTheTargetToTheTop() throws IOException {
        MousemasterHarness harness = wheelToHarness("viewport-top");
        harness.moveMouse(new Point(65, 163));
        harness.keys("t wait-100 o wait-600");
        assertEquals(160, harness.pageOffset());
        assertEquals(new Point(65, 3), harness.target());
    }

    /** The middle of line 40 is 790 pixels from the top, and the middle of the area 540. */
    @Test
    void wheelToViewportCenterScrollsTheLineOfTheTargetToTheMiddle() throws IOException {
        MousemasterHarness harness = wheelToHarness("viewport-center");
        harness.moveMouse(center(39, 5));
        harness.keys("t wait-100 o wait-600");
        assertEquals(250, harness.pageOffset());
        assertEquals(new Point(center(39, 5).x(), 540), harness.target());
    }

    /** After d, line 54 of the page is the 27th line of the screen. */
    @Test
    void wheelToViewportBottomScrollsTheLineOfTheTargetToTheBottom() throws IOException {
        MousemasterHarness harness = wheelToHarness("viewport-bottom");
        harness.moveMouse(center(53, 5));
        harness.keys("t wait-100 d wait-600 o wait-600");
        assertEquals(0, harness.pageOffset());
        assertEquals(center(53, 5), harness.target());
    }

    /**
     * d gives the viewport and 2.5 pixels for a unit. The character is 50 pixels from the left
     * edge.
     */
    @Test
    void wheelToViewportLeftScrollsTheCharacterOfTheTargetToTheLeft() throws IOException {
        MousemasterHarness harness = wheelToHarness("viewport-left");
        harness.keys("t wait-100 d wait-1500 o wait-600");
        assertEquals(20, harness.horizontalWheelUnitCounts().getFirst());
    }

    /** The longest lines of the viewport end 70 pixels from the left edge. */
    @Test
    void wheelToViewportRightScrollsTheCharacterOfTheTargetToTheRight() throws IOException {
        MousemasterHarness harness = wheelToHarness("viewport-right");
        harness.moveMouse(center(26, 0));
        harness.keys("t wait-100 d wait-1500 o wait-600");
        assertEquals(-24, harness.horizontalWheelUnitCounts().getFirst());
    }

    /**
     * The first wheel-to has no viewport: it scrolls one line down, 40 units of the estimate,
     * and the scan of that scroll gives the viewport. A line at the top then needs no scroll.
     */
    @Test
    void wheelToALineAtItsPlaceDoesNotScroll() throws IOException {
        MousemasterHarness harness = wheelToHarness("viewport-top");
        harness.moveMouse(center(29, 5));
        harness.keys("t wait-100 o wait-600");
        assertEquals(40, harness.wheelUnitCounts().getFirst());
        int wheelUnitCount = harness.wheelUnitCounts().size();
        harness.keys("o wait-600");
        assertEquals(wheelUnitCount, harness.wheelUnitCounts().size());
    }

    /** Line 1 goes under nothing: the scroll of one line down comes back. */
    @Test
    void wheelToWithoutAViewportComesBackFromTheScrollThatFindsIt() throws IOException {
        MousemasterHarness harness = wheelToHarness("viewport-top");
        harness.moveMouse(center(0, 5));
        harness.keys("t wait-100 o wait-1500");
        assertEquals(0, harness.pageOffset());
        assertEquals(center(0, 5), harness.target());
    }

    /** The page cannot scroll down: the scroll that finds the viewport moves nothing. */
    @Test
    void wheelToFailsWhenTheScrollThatFindsTheViewportMovesNothing() throws IOException {
        MousemasterHarness harness = wheelToHarness("viewport-top");
        harness.showPage(page.subList(0, 54), browserNotchPixelCount, false);
        harness.moveMouse(center(29, 5));
        harness.keys("t wait-100 o wait-1500");
        assertEquals(0, harness.pageOffset());
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_COMMAND_FAILED));
    }

    /** The grid has an area, and the text of the scan of text-mode is still there. */
    @Test
    void wheelToWithoutAUiOcrOverlayFails() throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.5",
                "text-mode.to.grid-mode=+g", "grid-mode.overlay.type=grid",
                "grid-mode.wheel-to.viewport-top=+o");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.moveMouse(center(29, 5));
        harness.keys("t wait-100 g +o");
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_COMMAND_FAILED));
        assertEquals(List.of(), harness.wheelUnitCounts());
    }

    /**
     * Two lines of tabs and of an address at the top, and a status line at the bottom: the page
     * shows 51 lines from 40 to 1060 pixels.
     */
    private static MousemasterHarness pageWithBarsHarness(List<String> lines, String targetFollows)
            throws IOException {
        MousemasterHarness harness = nudgeHarness("area", "0.5",
                "text-mode.target.follows=" + targetFollows);
        harness.showPage(List.of("tabs", "address"), lines, List.of("status"),
                browserNotchPixelCount, false);
        return harness;
    }

    /** Line 1 goes under the bars: the target goes to line 2, the nearest line of the viewport. */
    @Test
    void aTargetWhoseTextGoesUnderABarGoesToTheNearestLineOfTheViewport() throws IOException {
        MousemasterHarness harness = nudgeHarness("cell", "1",
                "text-mode.target.follows=text");
        harness.showPage(List.of("tabs", "address"), page, List.of("status"),
                browserNotchPixelCount, false);
        harness.moveMouse(new Point(55, 50));
        harness.keys("t wait-100 d wait-600");
        assertEquals(20, harness.pageOffset());
        assertEquals(new Point(55, 50), harness.target());
    }

    /** 540 pixels: line 28 is the first line under the bars. */
    @Test
    void withTargetFollowsPageANudgeDownGoesToTheFirstLineOfTheViewport() throws IOException {
        MousemasterHarness harness = pageWithBarsHarness(page, "page");
        harness.moveMouse(new Point(55, 570));
        harness.keys("t wait-100 d wait-600");
        assertEquals(540, harness.pageOffset());
        assertEquals(new Point(5, 50), harness.target());
    }

    @Test
    void withTargetFollowsPageANudgeUpGoesToTheLastLineOfTheViewport() throws IOException {
        MousemasterHarness harness = pageWithBarsHarness(page, "page");
        harness.moveMouse(new Point(55, 570));
        harness.keys("t wait-100 d wait-600 u wait-600");
        assertEquals(0, harness.pageOffset());
        assertEquals(new Point(5, 1050), harness.target());
    }

    /**
     * The page of 60 lines scrolls 180 pixels at most. The second nudge down moves nothing, and
     * the target goes to the other end of the viewport: line 60.
     */
    @Test
    void withTargetFollowsPageANudgeThatMovesNothingGoesToTheOtherEnd() throws IOException {
        MousemasterHarness harness = pageWithBarsHarness(page.subList(0, 60), "page");
        harness.moveMouse(new Point(55, 570));
        harness.keys("t wait-100 d wait-1500 d wait-1500");
        assertEquals(180, harness.pageOffset());
        assertEquals(new Point(5, 1050), harness.target());
    }

    private static MousemasterHarness nudgeHarness(String unit, String distance,
                                                   String... properties) throws IOException {
        List<String> lines = new ArrayList<>(List.of(
                "key-alias.digit=0 1 2 3 4 5 6 7 8 9",
                "idle-mode.to.text-mode=+t",
                "text-mode.overlay.type=ui-ocr",
                "text-mode.write.multiplier=+digit",
                "text-mode.wheel.nudge-unit=" + unit,
                "text-mode.wheel.nudge-distance=" + distance,
                "text-mode.nudge-wheel.down=+d",
                "text-mode.nudge-wheel.up=+u",
                "text-mode.mouse.smooth-jump-enabled=false"));
        lines.addAll(List.of(properties));
        Path configurationPath = MousemasterHarness.configurationFile(lines);
        MousemasterHarness harness = new MousemasterHarness(configurationPath, List.of());
        harness.moveMouse(center(26, 5));
        return harness;
    }

    @Test
    void theOverlayScansWhenTheScreenIsStillAfterAWheelEventOfTheUser() throws IOException {
        MousemasterHarness harness = open(fixedPage, 29, 5);
        int detectionCount = harness.detectionCount();
        harness.wheel();
        harness.keys("wait-100");
        assertEquals(detectionCount, harness.detectionCount());
        harness.setBlocks(List.of(block(fixedPage.subList(3, 80))));
        harness.keys("wait-200");
        assertEquals(detectionCount + 1, harness.detectionCount());
        assertEquals(center(26, 5), harness.target());
    }

    @Test
    void theOverlayIsStaleFromAWheelEventToTheEndOfItsScan() throws IOException {
        MousemasterHarness harness = open(fixedPage, 29, 5);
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
    void aScanThatFindsNothingKeepsTheHintsOfTheScanBefore() throws IOException {
        MousemasterHarness harness = open(fixedPage, 29, 5);
        harness.setBlocks(List.of());
        harness.keys("+leftctrl l -leftctrl wait-100");
        assertEquals("vim-mode", harness.modeName());
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_SCAN_FAILED));
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_OVERLAY_EMPTY));
        assertTrue(harness.drawnIndicator().layerByName().get("status-indicator").text()
                          .contains("found no text"));
        harness.keys("j");
        assertEquals(center(30, 5), harness.target());
        harness.setBlocks(List.of(block(fixedPage)));
        harness.keys("+leftctrl l -leftctrl wait-100");
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_SCAN_FAILED));
    }

    /** The text before is from the last time that the mode was open. */
    @Test
    void theFirstScanOfAModeThatFindsNothingGivesAnEmptyOverlay() throws IOException {
        MousemasterHarness harness = open(fixedPage, 29, 5);
        harness.keys("esc wait-100");
        harness.setBlocks(List.of());
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl wait-100");
        assertEquals("vim-mode", harness.modeName());
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_OVERLAY_EMPTY));
    }

    @Test
    void aKeyAfterAScrollWhoseScanFindsNothingIsDropped() throws IOException {
        MousemasterHarness harness = nudgeHarness("pixel", "150",
                "text-mode.overlay.buffer-key-events-until-scan=true",
                "text-mode.mouse.nudge-unit=cell",
                "text-mode.nudge-target.down=+j");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.keys("t wait-100 d j");
        harness.setBlocks(List.of());
        harness.keys("wait-500");
        assertEquals(new Point(55, 530), harness.target());
    }

    @Test
    void aWheelEventInAModeWithoutAnOverlayIsNoStaleOverlay() throws IOException {
        MousemasterHarness harness = new MousemasterHarness(
                Path.of("src/test/resources/vim-only.properties"), List.of(block(fixedPage)));
        harness.wheel();
        harness.keys("wait-16");
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_OVERLAY_STALE));
    }

    @Test
    void aWheelEventThatMovesNothingScansNothing() throws IOException {
        MousemasterHarness harness = open(fixedPage, 29, 5);
        int detectionCount = harness.detectionCount();
        harness.wheel();
        harness.keys("wait-600");
        assertEquals(detectionCount, harness.detectionCount());
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_OVERLAY_STALE));
    }

    /** The screen is still after the first move, but the second wheel event moves it again. */
    @Test
    void aSecondWheelEventStartsTheWaitAgain() throws IOException {
        MousemasterHarness harness = open(fixedPage, 29, 5);
        int detectionCount = harness.detectionCount();
        harness.wheel();
        harness.keys("wait-30");
        harness.setBlocks(List.of(block(fixedPage.subList(3, 80))));
        harness.keys("wait-50");
        harness.wheel();
        harness.keys("wait-150");
        harness.setBlocks(List.of(block(fixedPage.subList(6, 80))));
        harness.keys("wait-200");
        assertEquals(detectionCount + 1, harness.detectionCount());
        assertEquals(center(23, 5), harness.target());
    }

    /** The text is above the band, so the overlay compares all its area after 500 ms. */
    @Test
    void aMoveOutsideTheBandIsScannedAfterTheWait() throws IOException {
        MousemasterHarness harness = open(numberedLines, 4, 5);
        int detectionCount = harness.detectionCount();
        harness.wheel();
        harness.setBlocks(List.of(block(numberedLines.subList(3, 15))));
        harness.keys("wait-300");
        assertEquals(detectionCount, harness.detectionCount());
        harness.keys("wait-300");
        assertEquals(detectionCount + 1, harness.detectionCount());
        assertEquals(center(1, 5), harness.target());
    }

    /** Enter clicks the character. The page does not change, so j runs at once. */
    @Test
    void aClickThatChangesNothingDoesNotScan() throws IOException {
        MousemasterHarness harness = open(fixedPage, 29, 5);
        int detectionCount = harness.detectionCount();
        harness.keys("enter wait-20 j");
        assertEquals(center(30, 5), harness.target());
        harness.keys("wait-600");
        assertEquals(detectionCount, harness.detectionCount());
    }

    /** The app shows its new page 300 ms after the click. The scan waits for the new page. */
    @Test
    void aPageThatChangesAfterAClickIsScannedOnceItIsStill() throws IOException {
        MousemasterHarness harness = open(fixedPage, 29, 5);
        int detectionCount = harness.detectionCount();
        harness.keys("enter wait-300");
        harness.setBlocks(List.of(block(fixedPage.subList(3, 80))));
        harness.keys("wait-300");
        assertEquals(detectionCount + 1, harness.detectionCount());
    }

    /** A new page is a big change. The keys wait for the scan of the new page. */
    @Test
    void aBigChangeAfterAClickMakesTheTextStaleUntilTheScanEnds() throws IOException {
        MousemasterHarness harness = open(fixedPage, 29, 5);
        harness.setScanDuration(Duration.ofMillis(200));
        harness.keys("enter wait-100");
        harness.setBlocks(List.of(block(fixedPage.subList(3, 80))));
        harness.keys("wait-50");
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_OVERLAY_STALE));
        harness.keys("wait-150");
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_SCANNING));
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_OVERLAY_STALE));
        harness.keys("wait-300");
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_OVERLAY_STALE));
    }

    @Test
    void aSwitchToAModeWithTheSameOverlayDuringTheScanOfABigChangeKeepsTheTextStale()
            throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(List.of(
                "idle-mode.to.text-mode=+f1",
                "text-mode.overlay.type=ui-ocr",
                "text-mode.scan=+isscreensettled",
                "text-mode.to.other-text-mode=+f2",
                "other-text-mode=text-mode"));
        MousemasterHarness harness =
                new MousemasterHarness(configurationPath, List.of(block(fixedPage)));
        harness.keys("f1 wait-100");
        harness.setScanDuration(Duration.ofMillis(200));
        harness.keys("tab wait-100");
        harness.setBlocks(List.of(block(fixedPage.subList(3, 80))));
        harness.keys("wait-150");
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_SCANNING));
        harness.keys("f2 wait-16");
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_SCANNING));
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_OVERLAY_STALE));
    }

    @Test
    void theWaitAfterAClickStartsOnceTheAnimationOfTheClickEnds() throws IOException {
        MousemasterHarness harness = clickAnimationHarness(300);
        int detectionCount = harness.detectionCount();
        harness.keys("+c -c wait-50");
        harness.setBlocks(List.of(block(fixedPage.subList(3, 80))));
        harness.keys("wait-200");
        assertEquals(detectionCount, harness.detectionCount());
        harness.keys("wait-300");
        assertEquals(detectionCount + 1, harness.detectionCount());
    }

    @Test
    void anAnimationThatRepeatsWithoutEndDoesNotHoldTheWait() throws IOException {
        MousemasterHarness harness = clickAnimationHarness(300, "click-animation.repeat=loop");
        int detectionCount = harness.detectionCount();
        harness.keys("+c -c wait-50");
        harness.setBlocks(List.of(block(fixedPage.subList(3, 80))));
        harness.keys("wait-200");
        assertEquals(detectionCount + 1, harness.detectionCount());
    }

    /** The captures of the wait before a scan would cost frames of the animation. */
    @Test
    void aScanRightAfterAClickWaitsUntilTheAnimationOfTheClickEnds() throws IOException {
        MousemasterHarness harness = clickAnimationHarness(300, "text-mode.macro.rescan=+s -> @scan");
        harness.keys("+c -c s wait-200");
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_SCANNING));
        harness.keys("wait-300");
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_SCANNING));
    }

    /** The 500 ms of the wait start when the animation ends. */
    @Test
    void aChangeAfterALongAnimationOfTheClickIsScanned() throws IOException {
        MousemasterHarness harness = clickAnimationHarness(600);
        int detectionCount = harness.detectionCount();
        harness.keys("+c -c wait-650");
        harness.setBlocks(List.of(block(fixedPage.subList(3, 80))));
        harness.keys("wait-300");
        assertEquals(detectionCount + 1, harness.detectionCount());
    }

    /** The indicator of hidden-mode is hidden, so the animation changes nothing on the
     *  screen. */
    @Test
    void anAnimationOfAHiddenIndicatorDoesNotHoldTheWait() throws IOException {
        MousemasterHarness harness = clickAnimationHarness(300, "text-mode.to.hidden-mode=+h",
                "hidden-mode=text-mode", "hidden-mode.indicator.enabled=false");
        harness.keys("h wait-50");
        int detectionCount = harness.detectionCount();
        harness.keys("+c -c wait-50");
        harness.setBlocks(List.of(block(fixedPage.subList(3, 80))));
        harness.keys("wait-200");
        assertEquals(detectionCount + 1, harness.detectionCount());
    }

    /** The animation starts in text-mode. No property of plain-mode uses it. */
    @Test
    void anAnimationThatTheNewModeDoesNotUseDoesNotHoldTheWait() throws IOException {
        MousemasterHarness harness = clickAnimationHarness(300, "text-mode.to.plain-mode=+p",
                "plain-mode=text-mode", "plain-mode.indicator.size=10");
        int detectionCount = harness.detectionCount();
        harness.keys("+c -c p wait-50");
        harness.setBlocks(List.of(block(fixedPage.subList(3, 80))));
        harness.keys("wait-200");
        assertEquals(detectionCount + 1, harness.detectionCount());
    }

    /** The second click starts the animation again. The animation of the first click still
     *  shows until its end, in plain-mode too. */
    @Test
    void anAnimationThatStillPlaysAfterItStartsAgainHoldsTheWait() throws IOException {
        MousemasterHarness harness = clickAnimationHarness(600,
                "click-animation.overlap=anywhere", "text-mode.to.plain-mode=+p",
                "plain-mode=text-mode", "plain-mode.indicator.size=10");
        int detectionCount = harness.detectionCount();
        harness.keys("+c -c wait-100 +c -c p wait-50");
        harness.setBlocks(List.of(block(fixedPage.subList(3, 80))));
        harness.keys("wait-300");
        assertEquals(detectionCount, harness.detectionCount());
        harness.keys("wait-500");
        assertEquals(detectionCount + 1, harness.detectionCount());
    }

    /** C clicks and starts the animation. The indicator grows during the animation. */
    private static MousemasterHarness clickAnimationHarness(int durationMillis,
                                                            String... properties)
            throws IOException {
        List<String> lines = new ArrayList<>(List.of(
                "idle-mode.to.text-mode=+f1",
                "text-mode.overlay.type=ui-ocr",
                "text-mode.scan=+isscreensettled",
                "text-mode.press.left=+c",
                "text-mode.release.left=-c",
                "click-animation.duration-millis=" + durationMillis,
                "text-mode.start.click-animation=+isleftmousepressed",
                "text-mode.indicator.enabled=true",
                "text-mode.indicator.size=10 | _{clickanimation} -> 0% 10; 100% 20"));
        lines.addAll(List.of(properties));
        MousemasterHarness harness = new MousemasterHarness(
                MousemasterHarness.configurationFile(lines), List.of(block(fixedPage)));
        harness.keys("f1 wait-100");
        return harness;
    }

    /** The main loop, where the keyboard hook runs, does not wait for the captures of a wait. */
    @Test
    void theWaitsAfterAClickAndAfterAWheelEventCaptureInTheBackground() throws IOException {
        MousemasterHarness harness = open(fixedPage, 29, 5);
        int synchronousCaptureCount = harness.synchronousCaptureCount();
        harness.keys("enter wait-50");
        harness.setBlocks(List.of(block(fixedPage.subList(3, 80))));
        harness.keys("wait-300");
        harness.wheel();
        harness.setBlocks(List.of(block(fixedPage.subList(6, 80))));
        harness.keys("wait-300");
        assertTrue(harness.detectionCount() >= 2);
        assertEquals(synchronousCaptureCount, harness.synchronousCaptureCount());
    }

    /** One edited line is a small change. The keys do not wait for its scan. */
    @Test
    void aSmallChangeAfterAClickDoesNotMakeTheTextStaleDuringItsScan() throws IOException {
        MousemasterHarness harness = open(fixedPage, 29, 5);
        harness.setScanDuration(Duration.ofMillis(200));
        harness.keys("enter wait-50");
        List<String> editedPage = new ArrayList<>(fixedPage);
        editedPage.set(2, "line x");
        harness.setBlocks(List.of(block(editedPage)));
        harness.keys("wait-200");
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_SCANNING));
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_OVERLAY_STALE));
    }

    /** The app gets Tab. Tab moves the focus to another place in the window of the app. */
    @Test
    void aKeyThatTheAppGetsAndThatChangesTheScreenScans() throws IOException {
        MousemasterHarness harness = open(fixedPage, 29, 5);
        int detectionCount = harness.detectionCount();
        harness.keys("tab wait-50");
        harness.setBlocks(List.of(block(fixedPage.subList(3, 80))));
        harness.keys("wait-300");
        assertEquals(detectionCount + 1, harness.detectionCount());
    }

    /** A key acts on the app when the key is pressed. The wait after the press of Tab ends
     *  before the release. */
    @Test
    void aKeyReleaseThatTheAppGetsStartsNoWait() throws IOException {
        MousemasterHarness harness = open(fixedPage, 29, 5);
        int detectionCount = harness.detectionCount();
        harness.keys("+tab wait-600");
        harness.setBlocks(List.of(block(fixedPage.subList(3, 80))));
        harness.keys("-tab wait-300");
        assertEquals(detectionCount, harness.detectionCount());
    }

    /** Ctrl+L scans the new page, and ends the wait after the click. Else that wait would find
     *  the change, and scan the page again. */
    @Test
    void aScanEndsTheWaitAfterAClick() throws IOException {
        MousemasterHarness harness = open(fixedPage, 29, 5);
        harness.keys("enter wait-50");
        harness.setBlocks(List.of(block(fixedPage.subList(3, 80))));
        harness.keys("+leftctrl l -leftctrl wait-400");
        assertEquals(1, Collections.frequency(harness.ranCommands(), new Command.Scan()));
    }

    /** The wait after the wheel event scans if the area changed. The band does not move: that wait
     *  lasts 500 ms, longer than a wait after Tab. */
    @Test
    void aKeyDuringTheWaitOfAWheelEventDoesNotPressIsscreensettled() throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(List.of(
                "idle-mode.to.text-mode=+f1",
                "text-mode.overlay.type=ui-ocr",
                "text-mode.scan=+isscreensettled"));
        MousemasterHarness harness =
                new MousemasterHarness(configurationPath, List.of(block(fixedPage)));
        harness.keys("f1 wait-100");
        harness.wheel();
        harness.keys("wait-24 tab wait-26");
        List<String> editedPage = new ArrayList<>(fixedPage);
        editedPage.set(2, "line x");
        harness.setBlocks(List.of(block(editedPage)));
        harness.keys("wait-300");
        assertEquals(0, Collections.frequency(harness.ranCommands(), new Command.Scan()));
    }

    /**
     * line 3 is far above the band. One changed line is much less than a quarter of the area. The
     * search finds line x only in the text of a new scan.
     */
    @Test
    void aSmallChangeOutsideTheBandAfterAWheelEventScans() throws IOException {
        MousemasterHarness harness = open(fixedPage, 29, 5);
        List<String> editedPage = new ArrayList<>(fixedPage);
        editedPage.set(2, "line x");
        harness.setBlocks(List.of(block(editedPage)));
        harness.wheel();
        harness.keys("wait-700 / l i n e space x enter");
        assertEquals(center(2, 0), harness.target());
    }

    @Test
    void aSwitchToAnotherWindowScansItsText() throws IOException {
        MousemasterHarness harness = open(fixedPage, 29, 5);
        int detectionCount = harness.detectionCount();
        harness.activateWindow(new Rectangle(0, 0, 960, 1080), 2);
        harness.setBlocks(List.of(block(fixedPage.subList(3, 80))));
        harness.keys("wait-300");
        assertEquals(detectionCount + 1, harness.detectionCount());
    }

    @Test
    void aSwitchToAWindowAroundTheScannedWindowScansItsText() throws IOException {
        MousemasterHarness harness = new MousemasterHarness(
                Path.of("src/test/resources/vim-only.properties"), List.of(block(fixedPage)));
        harness.activateWindow(new Rectangle(0, 0, 960, 200), 2);
        harness.moveMouse(center(2, 0));
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl wait-100");
        harness.activateWindow(new Rectangle(0, 0, 1920, 1080), 3);
        harness.keys("wait-300 / l i n e space 3 0 enter");
        assertEquals(center(29, 0), harness.target());
    }

    /** With no scan on isscreensettled, the key stays pressed until a scan starts. */
    @Test
    void isscreensettledIsPressedOnceTheAreaChangedAfterAClickUntilAScanStarts()
            throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(List.of(
                "idle-mode.to.text-mode=+f1",
                "text-mode.overlay.type=ui-ocr",
                "text-mode.press.left=+f2",
                "text-mode.release.left=-f2",
                "text-mode.scan=+f3"));
        MousemasterHarness harness =
                new MousemasterHarness(configurationPath, List.of(block(fixedPage)));
        harness.keys("f1 wait-100 f2 wait-50");
        harness.setBlocks(List.of(block(fixedPage.subList(3, 80))));
        harness.keys("wait-200");
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_SCREEN_SETTLED));
        harness.keys("f3");
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_SCREEN_SETTLED));
    }

    @Test
    void anAccessibilityOverlayScansAfterAWheelEventThatMovedTheScreen() throws IOException {
        MousemasterHarness harness = accessibilityHarness(scanOnIsscreensettled);
        int queryCount = harness.uiAutomationQueryCount();
        harness.wheel();
        harness.keys("wait-600");
        assertEquals(queryCount, harness.uiAutomationQueryCount());
        harness.wheel();
        harness.keys("wait-16");
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_OVERLAY_STALE));
        harness.setBlocks(List.of(block(fixedPage.subList(3, 80))));
        harness.keys("wait-300");
        assertEquals(queryCount + 1, harness.uiAutomationQueryCount());
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_OVERLAY_STALE));
    }

    /** The configuration does not scan on isscreensettled. */
    @Test
    void aWheelEventPressesIsscreensettledOnceTheMovedScreenIsStill() throws IOException {
        MousemasterHarness harness = accessibilityHarness();
        int queryCount = harness.uiAutomationQueryCount();
        harness.wheel();
        harness.keys("wait-16");
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_SCREEN_SETTLED));
        harness.setBlocks(List.of(block(fixedPage.subList(3, 80))));
        harness.keys("wait-300");
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_SCREEN_SETTLED));
        assertEquals(queryCount, harness.uiAutomationQueryCount());
        harness.wheel();
        harness.keys("wait-16");
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_SCREEN_SETTLED));
    }

    /** The second nudge scrolls the page again. */
    @Test
    void aWheelNudgeInAnAccessibilityOverlayPressesIsscreensettled() throws IOException {
        MousemasterHarness harness = accessibilityNudgeHarness(page);
        harness.keys("f5 wait-1500");
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_SCREEN_SETTLED));
        harness.keys("f5 wait-16");
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_SCREEN_SETTLED));
        harness.keys("wait-1500");
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_SCREEN_SETTLED));
    }

    /** The page of 20 lines does not scroll. */
    @Test
    void aWheelNudgeThatScrollsNothingPressesNoIsscreensettled() throws IOException {
        MousemasterHarness harness = accessibilityNudgeHarness(page.subList(0, 20));
        harness.keys("f5 wait-1500");
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_SCREEN_SETTLED));
    }

    @Test
    void aModeWithAnotherOverlayReleasesIsscreensettled() throws IOException {
        MousemasterHarness harness = accessibilityHarness("ui-hint-mode.to.grid-mode=+f4",
                "grid-mode.overlay.type=grid", "grid-mode.to.idle-mode=+esc");
        harness.wheel();
        harness.setBlocks(List.of(block(fixedPage.subList(3, 80))));
        harness.keys("wait-300");
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_SCREEN_SETTLED));
        harness.keys("f4 wait-100");
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_SCREEN_SETTLED));
    }

    @Test
    void theTextHintsScanAgainAfterAWheelEventThatMovedTheScreen() throws IOException {
        MousemasterHarness harness = new MousemasterHarness(
                Path.of("src/test/resources/vim-only.properties"), List.of(block(fixedPage)));
        harness.keys("+leftctrl +leftshift t -leftshift -leftctrl wait-300");
        assertEquals("vim-text-hint-mode", harness.modeName());
        int detectionCount = harness.detectionCount();
        harness.wheel();
        harness.setBlocks(List.of(block(fixedPage.subList(3, 80))));
        harness.keys("wait-300");
        assertEquals(detectionCount + 1, harness.detectionCount());
    }

    /** The page shows before the first scan. */
    private static MousemasterHarness accessibilityNudgeHarness(List<String> lines)
            throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(List.of(
                "idle-mode.to.ui-hint-mode=+f1",
                "ui-hint-mode.overlay.type=ui-accessibility",
                "ui-hint-mode.overlay.area=active-window",
                "ui-hint-mode.overlay.selection-keys=a b",
                "ui-hint-mode.wheel.nudge-unit=pixel",
                "ui-hint-mode.wheel.nudge-distance=150",
                "ui-hint-mode.nudge-wheel.down=+f5"));
        MousemasterHarness harness = new MousemasterHarness(configurationPath, List.of());
        harness.showPage(lines, browserNotchPixelCount, false);
        harness.moveMouse(center(5, 5));
        harness.keys("f1 wait-100");
        return harness;
    }

    @Test
    void anAccessibilityOverlayScansAfterAWheelNudge() throws IOException {
        MousemasterHarness harness = accessibilityHarness(scanOnIsscreensettled,
                "ui-hint-mode.wheel.nudge-unit=pixel",
                "ui-hint-mode.wheel.nudge-distance=150", "ui-hint-mode.nudge-wheel.down=+f5");
        harness.showPage(page, browserNotchPixelCount, false);
        harness.moveMouse(center(26, 5));
        int queryCount = harness.uiAutomationQueryCount();
        harness.keys("f5 wait-1500");
        assertEquals(queryCount + 1, harness.uiAutomationQueryCount());
    }

    /** The wait of the wheel event in the window does not scan the screen. */
    @Test
    void anotherAccessibilityQueryDropsTheWaitOfAWheelEvent() throws IOException {
        MousemasterHarness harness = accessibilityHarness(scanOnIsscreensettled,
                "ui-hint-mode.to.screen-hint-mode=+f4",
                "screen-hint-mode.overlay.type=ui-accessibility",
                "screen-hint-mode.overlay.area=active-screen",
                "screen-hint-mode.overlay.selection-keys=a b",
                "screen-hint-mode.to.idle-mode=+esc");
        harness.wheel();
        harness.keys("f4 wait-100");
        int queryCount = harness.uiAutomationQueryCount();
        harness.setBlocks(List.of(block(fixedPage.subList(3, 80))));
        harness.keys("wait-600");
        assertEquals(queryCount, harness.uiAutomationQueryCount());
    }

    @Test
    void anAccessibilityOverlayScansOnIsscreensettledAfterAMoveOfItsArea() throws IOException {
        MousemasterHarness harness = accessibilityHarness(scanOnIsscreensettled);
        int queryCount = harness.uiAutomationQueryCount();
        harness.activateWindow(new Rectangle(0, 0, 960, 1080), 2);
        harness.setBlocks(List.of(block(fixedPage.subList(3, 80))));
        harness.keys("wait-300");
        assertEquals(queryCount + 1, harness.uiAutomationQueryCount());
    }

    /** line 3 is far above the band. */
    @Test
    void anAccessibilityOverlayScansAfterAWheelEventThatChangedTheAreaOutsideTheBand()
            throws IOException {
        MousemasterHarness harness = accessibilityHarness(scanOnIsscreensettled);
        int queryCount = harness.uiAutomationQueryCount();
        List<String> editedPage = new ArrayList<>(fixedPage);
        editedPage.set(2, "line x");
        harness.setBlocks(List.of(block(editedPage)));
        harness.wheel();
        harness.keys("wait-700");
        assertEquals(queryCount + 1, harness.uiAutomationQueryCount());
    }

    /** The first click changes nothing. The scan finds no element: the hint before stays. */
    @Test
    void anAccessibilityOverlayScansOnIsscreensettledAfterAClick() throws IOException {
        MousemasterHarness harness = accessibilityHarness(scanOnIsscreensettled);
        int queryCount = harness.uiAutomationQueryCount();
        harness.setUiAutomationElements(List.of());
        harness.keys("f2 wait-600");
        assertEquals(queryCount, harness.uiAutomationQueryCount());
        harness.keys("f2 wait-50");
        harness.setBlocks(List.of(block(fixedPage.subList(3, 80))));
        harness.keys("wait-300");
        assertEquals(queryCount + 1, harness.uiAutomationQueryCount());
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_SCAN_FAILED));
        assertEquals(1, harness.hintMesh().hints().size());
    }

    private static MousemasterHarness accessibilityHarness(String... properties)
            throws IOException {
        List<String> lines = new ArrayList<>(List.of(
                "idle-mode.to.ui-hint-mode=+f1",
                "ui-hint-mode.overlay.type=ui-accessibility",
                "ui-hint-mode.overlay.area=active-window",
                "ui-hint-mode.overlay.selection-keys=a b",
                "ui-hint-mode.press.left=+f2",
                "ui-hint-mode.release.left=-f2"));
        lines.addAll(List.of(properties));
        Path configurationPath = MousemasterHarness.configurationFile(lines);
        MousemasterHarness harness =
                new MousemasterHarness(configurationPath, List.of(block(fixedPage)));
        harness.setUiAutomationElements(List.of(new UiElement(new Rectangle(10, 10, 40, 20))));
        harness.keys("f1 wait-100");
        return harness;
    }

    @Test
    void aWheelEventScansAtOnceWhenTheCaptureFails() throws IOException {
        MousemasterHarness harness = open(fixedPage, 29, 5);
        int detectionCount = harness.detectionCount();
        harness.setCapturesFail(true);
        harness.setBlocks(List.of(block(fixedPage.subList(3, 80))));
        harness.wheel();
        harness.keys("wait-100");
        assertEquals(detectionCount + 1, harness.detectionCount());
    }

    /** Without a band of the last scan, the overlay scans when the screen is still. */
    @Test
    void aWheelEventAfterAScanWhoseBandCaptureFailedScans() throws IOException {
        MousemasterHarness harness = new MousemasterHarness(
                Path.of("src/test/resources/vim-only.properties"), List.of(block(fixedPage)));
        harness.moveMouse(center(29, 5));
        harness.setBandCapturesFail(true);
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl wait-100");
        harness.setBandCapturesFail(false);
        int textScanCount = harness.indicatorsAtTextScans().size();
        harness.wheel();
        harness.keys("wait-200");
        assertEquals(textScanCount + 1, harness.indicatorsAtTextScans().size());
    }

    @Test
    void theOverlayScansAfterStartWheelWhenTheScreenIsStill() throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(List.of(
                "idle-mode.to.text-mode=+t",
                "text-mode.overlay.type=ui-ocr",
                "text-mode.start-wheel.down=+n",
                "text-mode.stop-wheel.down=-n",
                "text-mode.mouse.smooth-jump-enabled=false",
                "text-mode.scan=+isscreensettled"));
        MousemasterHarness harness =
                new MousemasterHarness(configurationPath, List.of(block(fixedPage)));
        harness.keys("t wait-100");
        int detectionCount = harness.detectionCount();
        harness.keys("+n wait-50");
        harness.setBlocks(List.of(block(fixedPage.subList(3, 80))));
        harness.keys("wait-600");
        assertEquals(detectionCount, harness.detectionCount());
        harness.keys("-n wait-700");
        assertEquals(detectionCount + 1, harness.detectionCount());
    }

    @Test
    void theTargetStaysOnItsTextWhenTheTextMoves() throws IOException {
        MousemasterHarness harness = open(numberedLines, 4, 5);
        harness.setBlocks(List.of(block(numberedLines.subList(3, 15))));
        harness.keys("+leftctrl l -leftctrl wait-100");
        assertEquals(center(1, 5), harness.target());
    }

    @Test
    void aTargetWhoseTextLeftTheAreaGoesToTheNearestCharacter() throws IOException {
        MousemasterHarness harness = open(numberedLines, 1, 5);
        harness.setBlocks(List.of(block(numberedLines.subList(3, 15))));
        harness.keys("+leftctrl l -leftctrl wait-100");
        assertEquals(center(0, 5), harness.target());
    }

    @Test
    void aTargetOutsideTheAreaStaysWhenTheTextMoves() throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(List.of(
                "idle-mode.to.text-mode=+t",
                "text-mode.overlay.type=ui-ocr",
                "text-mode.overlay.area=active-window",
                "text-mode.target.follows=text",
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
    private static Point center(int lineIndex, int characterIndex) {
        return new Point(MousemasterHarness.columnWidth * characterIndex +
                         MousemasterHarness.columnWidth / 2,
                MousemasterHarness.lineHeight * lineIndex +
                MousemasterHarness.lineHeight / 2);
    }

    private static TextBlock block(List<String> lines) {
        return MousemasterHarness.block(0, 0, lines.toArray(String[]::new));
    }

    private static MousemasterHarness open(List<String> lines, int lineIndex,
                                          int characterIndex) throws IOException {
        MousemasterHarness harness = new MousemasterHarness(
                Path.of("src/test/resources/vim-only.properties"), List.of(block(lines)));
        harness.moveMouse(center(lineIndex, characterIndex));
        harness.keys("+leftctrl +leftshift v -leftshift -leftctrl");
        return harness;
    }

}
