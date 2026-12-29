package mousemaster;

import mousemaster.keyboard.BuiltInVirtualKey;
import mousemaster.keyboard.Key;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecordingWaitTest {

    @Test
    void aWaitInWhichNothingHappenedIsLeftOut() throws IOException {
        MousemasterHarness harness = open();
        harness.keys("f20 f21 a wait-500 b f22");
        assertEquals("a b", recordingText(harness));
    }

    /** 528 ms: the harness turn of a (16 ms), then wait-500 in whole turns of 16 ms (512 ms). */
    @Test
    void withIdleWaitsKeptAWaitIsAsLongAsRecorded() throws IOException {
        MousemasterHarness harness = open("test-mode.keep-idle-waits-in-recording=true");
        harness.keys("f20 f21 a wait-500 b f22");
        assertEquals(528, waitMillis(harness, "a wait-(\\d+) b"));
    }

    @Test
    void aHoldKeepsTheMaximumTimeOfACombo() throws IOException {
        MousemasterHarness harness = open("test-mode.macro.quick=+f13-0-200 -f13 -> +x -x");
        harness.keys("f20 f21 +f13 wait-500 -f13 f22");
        int holdMillis = waitMillis(harness, "f13-(\\d+)");
        assertTrue(holdMillis > 200 && holdMillis < 500, recordingText(harness));
        harness.appKeyPresses().clear();
        harness.keys("f23 wait-600");
        assertEquals(List.of(Key.ofName("f13")), harness.appKeyPresses());
    }

    @Test
    void aHoldKeepsTheMinimumTimeOfACombo() throws IOException {
        MousemasterHarness harness = open("test-mode.macro.held=+f13-200 -f13 -> +x -x");
        harness.keys("f20 f21 +f13 wait-500 -f13 f22");
        int holdMillis = waitMillis(harness, "f13-(\\d+)");
        assertTrue(holdMillis >= 200 && holdMillis < 500, recordingText(harness));
        harness.appKeyPresses().clear();
        harness.keys("f23 wait-600");
        assertEquals(List.of(Key.ofName("x")), harness.appKeyPresses());
    }

    @Test
    void aWaitKeepsTheTimeOfALeadingWait() throws IOException {
        MousemasterHarness harness = open("test-mode.macro.paused=wait-300 +b -> +x -x");
        harness.keys("f20 f21 a wait-500 b f22");
        int waitMillis = waitMillis(harness, "a wait-(\\d+) b");
        assertTrue(waitMillis >= 300 && waitMillis < 500, recordingText(harness));
        harness.appKeyPresses().clear();
        harness.keys("f23 wait-600");
        assertEquals(List.of(Key.ofName("a"), Key.ofName("x")), harness.appKeyPresses());
    }

    /** The wait of the combo began at a: b continues the combo and does not begin it again. */
    @Test
    void aLeadingWaitKeepsOnlyTheTimeFromItsBegin() throws IOException {
        MousemasterHarness harness = open("test-mode.macro.paused=wait-300 +b +c -> +x -x");
        harness.keys("f20 f21 a wait-500 +b wait-500 +c -b -c f22");
        assertTrue(recordingText(harness).contains("#b #c"), recordingText(harness));
    }

    @Test
    void aWaitKeepsTheTimeToTheWaitAtTheEndOfACombo() throws IOException {
        MousemasterHarness harness = open("test-mode.macro.trailing=+a -a wait-300 -> +x -x");
        harness.keys("f20 f21 a wait-500 b f22");
        int waitMillis = waitMillis(harness, "a wait-(\\d+) b");
        assertTrue(waitMillis >= 300 && waitMillis < 500, recordingText(harness));
        harness.appKeyPresses().clear();
        harness.keys("f23 wait-600");
        assertEquals(List.of(Key.ofName("x"), Key.ofName("b")), harness.appKeyPresses());
    }

    @Test
    void aWaitKeepsTheTimeOfAnAnimationThatAComboReads() throws IOException {
        MousemasterHarness harness = open("flash-animation.duration-millis=300",
                "test-mode.start.flash-animation=+a",
                "test-mode.macro.flashed=-flashanimation -> +x -x");
        harness.keys("f20 f21 a wait-500 b f22");
        int waitMillis = waitMillis(harness, "a wait-(\\d+) b");
        assertTrue(waitMillis >= 300 && waitMillis < 500, recordingText(harness));
        harness.appKeyPresses().clear();
        harness.keys("f23 wait-600");
        assertEquals(List.of(Key.ofName("x"), Key.ofName("b")), harness.appKeyPresses());
    }

    @Test
    void aWaitLeavesOutAnAnimationThatNoComboReads() throws IOException {
        MousemasterHarness harness = open("flash-animation.duration-millis=300",
                "test-mode.start.flash-animation=+a");
        harness.keys("f20 f21 a wait-500 b f22");
        assertEquals("a b", recordingText(harness));
    }

    @Test
    void aWaitKeepsTheTimeToAWaitComboThatCompleted() throws IOException {
        MousemasterHarness harness = open("test-mode.macro.later=wait-300 -> +x -x");
        harness.keys("f20 f21 a wait-500 b f22");
        int waitMillis = waitMillis(harness, "a wait-(\\d+) b");
        assertTrue(waitMillis >= 300 && waitMillis < 500, recordingText(harness));
        assertAppGetsAXB(harness);
    }

    @Test
    void aWaitKeepsTheTimeOfAMacro() throws IOException {
        MousemasterHarness harness = open("test-mode.macro.slow=+a -> +a -a wait-200 +x -x");
        harness.keys("f20 f21 a wait-500 b f22");
        int waitMillis = waitMillis(harness, "a wait-(\\d+) b");
        assertTrue(waitMillis >= 200 && waitMillis < 500, recordingText(harness));
        assertAppGetsAXB(harness);
    }

    @Test
    void aWaitKeepsTheTimeToAModeTimeout() throws IOException {
        MousemasterHarness harness = open("test-mode.to.timer-mode=+c",
                "timer-mode.timeout.duration-millis=300", "timer-mode.timeout.mode=other-mode",
                "other-mode.macro.typex=+b -> +x -x", "other-mode.to.test-mode=+f20",
                "other-mode.stop-recording.macro-register=+f22");
        harness.keys("f20 f21 c wait-500 b f22");
        int waitMillis = waitMillis(harness, "c wait-(\\d+) b");
        assertTrue(waitMillis >= 300 && waitMillis < 500, recordingText(harness));
        harness.appKeyPresses().clear();
        harness.keys("f20 f23 wait-600");
        assertEquals(List.of(Key.ofName("x")), harness.appKeyPresses());
    }

    /** wait-400 is 400 ms in turns of 16 ms, and the release takes one more turn. The play turns
     *  every 7 ms. */
    @Test
    void aHoldKeepsTheTimeOfTheMoveThatItRuns() throws IOException {
        MousemasterHarness harness = open("test-mode.start-move.down=+f14",
                "test-mode.stop-move.down=-f14");
        harness.moveMouse(100, 0);
        harness.keys("f20 f21 +f14 wait-400 -f14 wait-1000 f22");
        double distance = harness.mouse().y();
        assertEquals(416, waitMillis(harness, "f14-(\\d+)"));
        harness.setTurnDuration(Duration.ofMillis(7));
        harness.moveMouse(100, 0);
        harness.keys("f23 wait-2000");
        assertEquals(distance, harness.mouse().y());
    }

    /** The jump to the hint takes 550 ms, a comes up 48 ms after its press, the screen changes
     *  during the jump, and the click leads to after-mode 300 ms after the jump. The play starts
     *  at the same mouse position: the harness reports a mouse move at the end of an update. */
    @Test
    void aPlayOfAHintClickClicksAndGoesOnInTheModeAfterTheClick() throws IOException {
        MousemasterHarness harness = open("test-mode.to.pick-mode=+h",
                "pick-mode.mouse.smooth-jump-velocity=1000",
                "pick-mode.overlay.selection-keys=a b c d",
                "pick-mode.overlay.grid-cell-sizing=fit",
                "pick-mode.overlay.grid-max-row-count=2",
                "pick-mode.overlay.grid-max-column-count=2",
                "pick-mode.press.left=+a", "pick-mode.release.left=+a-0-200 -a",
                "pick-mode.to.after-mode=-isleftmousepressed wait-300",
                "after-mode.macro.typex=+b -> +x -x", "after-mode.to.test-mode=+f20");
        harness.keys("f20 f21 h +a wait-32 -a wait-200");
        harness.setBlocks(List.of(MousemasterHarness.block(100, 100, "Loading")));
        harness.keys("wait-1300 b f20 f22");
        harness.moveMouse(960, 540);
        harness.keys("wait-16 f23 wait-3000");
        assertEquals(2, harness.leftReleaseCount(), recordingText(harness));
        assertEquals(List.of(Key.ofName("x"), Key.ofName("x")), harness.appKeyPresses(),
                recordingText(harness));
    }

    /** l is released 5 ms after its move starts. The recording turns every millisecond, and the
     *  play every 16 ms. */
    @Test
    void aTimedHoldMovesTheMouseAsFarInThePlay() throws IOException {
        MousemasterHarness harness = open("test-mode.start-move.right=+l-500",
                "test-mode.stop-move.right=-l", "test-mode.mouse.deceleration=0");
        harness.moveMouse(0, 500);
        harness.setTurnDuration(Duration.ofMillis(1));
        harness.keys("f20 f21 +l wait-504 -l f22");
        assertEquals(5, harness.mouse().x());
        harness.setTurnDuration(Duration.ofMillis(16));
        harness.moveMouse(0, 500);
        harness.keys("f23 wait-1000");
        assertEquals(5, harness.mouse().x());
    }

    @Test
    void aWaitAfterAScreenChangeSettles() throws IOException {
        MousemasterHarness harness = open();
        harness.keys("f20 f21 a wait-100");
        harness.showApp(List.of("text"));
        harness.keys("wait-400 b f22");
        assertTrue(recordingText(harness).matches("a settle-\\d+ b"), recordingText(harness));
    }

    /** As a page that is blank for 600 ms before it loads. */
    @Test
    void aSettleKeepsTheTimeToTheLastChangeOfTheScreen() throws IOException {
        MousemasterHarness harness = open();
        harness.keys("f20 f21 a wait-100");
        harness.showApp(List.of("blank"));
        harness.keys("wait-600");
        harness.showApp(List.of("page"));
        harness.keys("wait-1000 b f22");
        int minMillis = waitMillis(harness, "a settle-(\\d+)-\\d+ b");
        assertTrue(minMillis >= 700 && minMillis < 820, recordingText(harness));
    }

    @Test
    void changesWithoutAStillScreenBetweenThemKeepNoMinimumTime() throws IOException {
        MousemasterHarness harness = open();
        harness.keys("f20 f21 a wait-100");
        harness.showApp(List.of("blank"));
        harness.keys("wait-40");
        harness.showApp(List.of("page"));
        harness.keys("wait-1000 b f22");
        assertTrue(recordingText(harness).matches("a settle-\\d+ b"), recordingText(harness));
    }

    @Test
    void aChangeWhileYouWaitDoesNotSettleTheNextKey() throws IOException {
        MousemasterHarness harness = open();
        harness.keys("f20 f21 a wait-1000");
        harness.showApp(List.of("text"));
        harness.keys("wait-1000 b wait-500 c f22");
        assertEquals("a b c", recordingText(harness));
    }

    @Test
    void aScreenChangeBeforeTheFirstKeyDoesNotSettle() throws IOException {
        MousemasterHarness harness = open();
        harness.keys("f20 f21 wait-100");
        harness.showApp(List.of("text"));
        harness.keys("wait-100 f13 wait-500 f14 f22");
        assertEquals("f13 f14", recordingText(harness));
    }

    @Test
    void aRegisterThatKeepsNoSettlesDoesNotWatchTheScreen() throws IOException {
        MousemasterHarness harness = open("macro-register.keep-settles-in-recording=false");
        harness.keys("f20 f21 a wait-100");
        harness.showApp(List.of("text"));
        int captureCount = harness.asynchronousCaptureCount();
        harness.keys("wait-400 b f22");
        assertEquals(captureCount, harness.asynchronousCaptureCount());
        assertEquals("a b", recordingText(harness));
    }

    /** The two recordings watch the screen with the same captures. */
    @Test
    void twoRecordingsShareTheirCapturesOfTheScreen() throws IOException {
        int captureCount = watchCaptureCount(open());
        assertTrue(captureCount > 0);
        assertEquals(captureCount,
                watchCaptureCount(open("test-mode.start-recording.other-register=+f24")));
    }

    /** The captures in the 400 ms after a change of the screen. */
    private static int watchCaptureCount(MousemasterHarness harness) {
        harness.keys("f20 f21 f24 a wait-100");
        harness.showApp(List.of("text"));
        int captureCount = harness.asynchronousCaptureCount();
        harness.keys("wait-400");
        return harness.asynchronousCaptureCount() - captureCount;
    }

    /** The recording cannot see whether a changed the screen: the play waits for the screen. */
    @Test
    void aWaitWithAFailedCaptureSettles() throws IOException {
        MousemasterHarness harness = open();
        harness.setCapturesFail(true);
        harness.keys("f20 f21 a wait-500 b f22");
        assertTrue(recordingText(harness).matches("a settle-\\d+ b"), recordingText(harness));
    }

    @Test
    void aSettleWaitsUntilTheScreenIsStillAfterItsChange() throws IOException {
        MousemasterHarness harness = open("test-mode.macro.ab=+f15 -> +a -a settle-1000 +b -b");
        harness.showApp(List.of("text"));
        harness.keys("f20 f15 wait-90");
        assertEquals(List.of(Key.ofName("a")), harness.appKeyPresses());
        harness.keys("wait-300");
        assertEquals(List.of(Key.ofName("a"), Key.ofName("b")), harness.appKeyPresses());
    }

    /** The capture of the screen before a starts at the wait before it, and ends 50 ms after a
     *  is due. The settle compares the screen with that capture. */
    @Test
    void aLateCaptureBeforeASettleDoesNotDelayItsMoves() throws IOException {
        MousemasterHarness harness = open("test-mode.macro.ab=+f15 -> wait-50 a settle-1000 b");
        harness.setCaptureDuration(Duration.ofMillis(100));
        harness.keys("f20 f15 wait-40");
        harness.showApp(List.of("text"));
        harness.keys("wait-20");
        assertEquals(List.of(Key.ofName("a")), harness.appKeyPresses());
        harness.keys("wait-600");
        assertEquals(List.of(Key.ofName("a"), Key.ofName("b")), harness.appKeyPresses());
        assertEquals(0, harness.synchronousCaptureCount());
    }

    @Test
    void aSettleLooksForAChangeOnlyInItsFirst500Milliseconds() throws IOException {
        MousemasterHarness harness = open("test-mode.macro.ab=+f15 -> +a -a settle-1000 +b -b");
        harness.keys("f20 f15 wait-700");
        harness.showApp(List.of("text"));
        harness.keys("wait-200");
        assertFalse(harness.appKeyPresses().contains(Key.ofName("b")));
        harness.keys("wait-200");
        assertTrue(harness.appKeyPresses().contains(Key.ofName("b")));
    }

    @Test
    void aSettleLooksForAChangeAfterTheEndOfAnAnimation() throws IOException {
        MousemasterHarness harness = open("flash-animation.duration-millis=600",
                "test-mode.start.flash-animation=+f16",
                "test-mode.indicator.enabled=true",
                "test-mode.indicator.size=10 | _{flashanimation} -> 0% 10; 100% 20",
                "test-mode.macro.ab=+f15 -> f16 settle-1500 b");
        harness.keys("f20 f15 wait-650");
        harness.showApp(List.of("text"));
        harness.keys("wait-300");
        assertTrue(harness.appKeyPresses().contains(Key.ofName("b")));
    }

    @Test
    void aSettleWaitsAtLeastItsMinimumTime() throws IOException {
        MousemasterHarness harness = open("test-mode.macro.ab=+f15 -> a settle-1000-3000 b");
        harness.keys("f20 f15 wait-100");
        harness.showApp(List.of("blank"));
        harness.keys("wait-500");
        assertFalse(harness.appKeyPresses().contains(Key.ofName("b")));
        harness.showApp(List.of("page"));
        harness.keys("wait-300");
        assertFalse(harness.appKeyPresses().contains(Key.ofName("b")));
        harness.keys("wait-200");
        assertTrue(harness.appKeyPresses().contains(Key.ofName("b")));
    }

    @Test
    void aSettleWithoutAChangeWaitsItsLongestTime() throws IOException {
        MousemasterHarness harness = open("test-mode.macro.ab=+f15 -> +a -a settle-1000 +b -b");
        harness.keys("f20 f15 wait-900");
        assertFalse(harness.appKeyPresses().contains(Key.ofName("b")));
        harness.keys("wait-200");
        assertTrue(harness.appKeyPresses().contains(Key.ofName("b")));
    }

    private static void assertAppGetsAXB(MousemasterHarness harness) {
        harness.appKeyPresses().clear();
        harness.keys("f23 wait-600");
        assertEquals(List.of(Key.ofName("a"), Key.ofName("x"), Key.ofName("b")),
                harness.appKeyPresses().subList(0, 3));
    }

    private static int waitMillis(MousemasterHarness harness, String regex) {
        Matcher matcher = Pattern.compile(regex).matcher(recordingText(harness));
        assertTrue(matcher.matches(), recordingText(harness));
        return Integer.parseInt(matcher.group(1));
    }

    @Test
    void eachRegisterRecordsOnItsOwn() throws IOException {
        MousemasterHarness harness = open("test-mode.start-recording.other-register=+f24",
                "test-mode.stop-recording.other-register=+f19");
        harness.keys("f20 f21 a f24 b f22 c f19");
        assertEquals("a f24 b", recordingText(harness));
        assertEquals("b f22 c", harness.registerText("other-register", null));
    }

    @Test
    void cancelRecordingKeepsTheTextOfTheRegister() throws IOException {
        MousemasterHarness harness =
                open("test-mode.cancel-recording.macro-register=+f24");
        harness.keys("f20 f21 a f22 f21 b f24");
        assertEquals("a", recordingText(harness));
    }

    @Test
    void theKeyOfARegisterIsPressedWhileItRecords() throws IOException {
        MousemasterHarness harness = open(
                "test-mode.macro.recordingx=_{ismacroregisterrecording} +f24 -> +x -x");
        Key recordingKey = BuiltInVirtualKey.registerIsRecordingKey("macro-register");
        harness.keys("f20 f21");
        assertTrue(harness.pressedKeys().contains(recordingKey));
        harness.keys("f22");
        assertFalse(harness.pressedKeys().contains(recordingKey));
    }

    @Test
    void theKeyOfARegisterIsPressedWhileItPlays() throws IOException {
        MousemasterHarness harness = open("macro-register.text=x wait-400 y",
                "test-mode.macro.playingx=_{ismacroregisterplaying} +f24 -> +x -x");
        Key playingKey = BuiltInVirtualKey.registerIsPlayingKey("macro-register");
        harness.keys("f20 f23 wait-100");
        assertTrue(harness.pressedKeys().contains(playingKey));
        harness.keys("wait-600");
        assertFalse(harness.pressedKeys().contains(playingKey));
    }

    /** The held f23 holds back its play: a comes before the play starts. */
    @Test
    void aKeyBeforeAPlayStartsStopsIt() throws IOException {
        MousemasterHarness harness = open("macro-register.text=b");
        harness.keys("f20 +f23 a -f23 wait-500");
        assertEquals(List.of(), harness.appKeyPresses());
    }

    /** The second +f23 is a repeat of the OS: f23 is still down. */
    @Test
    void aRepeatOfTheKeyThatAsksForAPlayDoesNotStopIt() throws IOException {
        MousemasterHarness harness = open("macro-register.text=b");
        harness.keys("f20 +f23 wait-500 +f23 wait-100 -f23 wait-500");
        assertEquals(List.of(Key.ofName("b")), harness.appKeyPresses());
        assertFalse(harness.pressedKeys().contains(Key.ofName("f23")));
    }

    @Test
    void aKeyThatAPlaySendsWaitsWhileAMacroSettles() throws IOException {
        MousemasterHarness harness = open("macro-register.text=f15 x",
                "test-mode.macro.switch=+f15 -> settle-200 @to.other-mode",
                "other-mode.macro.z=+x -> +z -z");
        harness.keys("f20 f23 wait-600");
        assertEquals(List.of(Key.ofName("z")), harness.appKeyPresses());
    }

    private static String recordingText(MousemasterHarness harness) {
        return harness.registerText("macro-register", null);
    }

    private static MousemasterHarness open(String... properties) throws IOException {
        List<String> lines = new ArrayList<>(List.of(
                "idle-mode.to.test-mode=+f20",
                "test-mode.start-recording.macro-register=+f21",
                "test-mode.stop-recording.macro-register=+f22",
                "test-mode.play.macro-register=+f23"));
        lines.addAll(List.of(properties));
        return new MousemasterHarness(MousemasterHarness.configurationFile(lines), List.of());
    }

}
