package mousemaster;

import mousemaster.screen.Point;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class MouseMoveTest {

    @Test
    void aHoldMovesTheMouseAsFarAtAnyFrameRate() throws IOException {
        assertEquals(holdEnd(Duration.ofMillis(16)), holdEnd(Duration.ofMillis(5)));
    }

    /** l is held 480 ms: its release takes a turn after the wait. */
    private static Point holdEnd(Duration turnDuration) throws IOException {
        MousemasterHarness harness =
                harness(turnDuration, "idle-mode.mouse.deceleration=10");
        harness.keys("+l wait-" + (480 - turnDuration.toMillis()) + " -l wait-1000");
        return harness.mouse();
    }

    /** l moves the mouse at 2000 px/s: its release leaves 200 px to go. */
    @Test
    void aDecelerationEndsWithItsLastPixel() throws IOException {
        MousemasterHarness harness = decelerationHarness();
        harness.keys("+l wait-1000 -l wait-2000");
        double endX = harness.mouse().x();
        harness = decelerationHarness();
        harness.keys("+l wait-1000 -l");
        while (harness.mouse().x() != endX)
            harness.keys("wait-1");
        harness.keys("f20");
        assertEquals("still-mode", harness.modeName());
    }

    private static MousemasterHarness decelerationHarness() throws IOException {
        return harness(Duration.ofMillis(16), "idle-mode.mouse.deceleration=10",
                "idle-mode.to.still-mode=^{ismoving} +f20", "still-mode.to.idle-mode=+f21");
    }

    @Test
    void aDiagonalMoveMovesEachAxisAsFarAtAnyFrameRate() throws IOException {
        assertEquals(diagonalEnd(Duration.ofMillis(16)), diagonalEnd(Duration.ofMillis(1)));
    }

    /** k is pressed 16 ms before l, and each key takes a turn. */
    private static Point diagonalEnd(Duration turnDuration) throws IOException {
        MousemasterHarness harness = harness(turnDuration, "idle-mode.mouse.acceleration=3000");
        long turnMillis = turnDuration.toMillis();
        harness.keys("+k wait-" + (16 - turnMillis) + " +l wait-" + (192 - turnMillis) +
                     " -k wait-" + (96 - turnMillis) + " -l wait-1000");
        return harness.mouse();
    }

    /** The animation ends 4 ms after the press of l, or at the next turn. */
    @Test
    void aModeChangeKeepsTheSpeedOfAMove() throws IOException {
        assertEquals(animatedMoveEnd(Duration.ofMillis(16)),
                animatedMoveEnd(Duration.ofMillis(1)));
    }

    private static Point animatedMoveEnd(Duration turnDuration) throws IOException {
        MousemasterHarness harness = harness(turnDuration, growAnimationProperties());
        long turnMillis = turnDuration.toMillis();
        harness.keys("f20 wait-" + (96 - turnMillis) + " +l wait-" + (304 - turnMillis) +
                     " -l wait-1000");
        return harness.mouse();
    }

    @Test
    void aJumpStartsAtTheTimeOfItsKey() throws IOException {
        assertSameMouseAt16And1MsTurns(272, "idle-mode.mouse.smooth-jump-velocity=1000",
                "idle-mode.move-to.overlay-center=+c", "idle-mode.macro.jump=+f24 -> wait-5 c");
    }

    @Test
    void aPlayedKeyKeepsItsTimeWhenAnAnimationEndsInItsTurn() throws IOException {
        assertSameMouseAt16And1MsTurns(1296, growAnimationProperties(
                "idle-mode.macro.move=+f24 -> f20 wait-150 #l wait-300 ~l"));
    }

    @Test
    void aPlayedKeyKeepsItsTimeAfterAPlayedKeyThatChangesTheMode() throws IOException {
        assertSameMouseAt16And1MsTurns(1296, "idle-mode.mouse.acceleration=3000",
                "idle-mode.indicator.enabled=true",
                "idle-mode.indicator.fill-color=#FF0000 | _{f19} -> #00FF00",
                "idle-mode.macro.move=+f24 -> wait-5 #f19 wait-1 #l wait-300 ~l ~f19");
    }

    @Test
    void eachWaitThatEndsInATurnCompletesItsComboAtItsEnd() throws IOException {
        assertSameMouseAt16And1MsTurns(496, "idle-mode.macro.right=+f24-100 -> @start-move.right",
                "idle-mode.macro.down=+f24-105 -> @start-move.down");
    }

    @Test
    void aMacroOfAWaitPlaysItsKeysAtTheEndOfTheWait() throws IOException {
        assertSameMouseAt16And1MsTurns(496, "idle-mode.macro.right=+f24-100 -> #l");
    }

    @Test
    void aMacroOfAWaitPlaysItsKeysOnce() throws IOException {
        MousemasterHarness harness = harness(Duration.ofMillis(16), "idle-mode.nudge.right=+a",
                "idle-mode.macro.nudge=+f24-100 -> a");
        harness.keys("+f24 wait-300");
        assertEquals(new Point(1, 500), harness.mouse());
    }

    @Test
    void aModeChangeThatLeavesAHeldKeyUnhandledSwitchesTheModeAtItsTime() throws IOException {
        assertSameMouseAt16And1MsTurns(496, "idle-mode.to.first-mode=_{x} +a",
                "first-mode.mode-after-unhandled-key-press=second-mode",
                "second-mode.mouse=idle-mode.mouse",
                "second-mode.start-move.right=+isenteringmode",
                "idle-mode.macro.play=+f24 -> wait-5 #x wait-1 #a");
    }

    @Test
    void aWaitThatLeavesAHeldKeyUnhandledSwitchesTheModeAtItsEnd() throws IOException {
        assertSameMouseAt16And1MsTurns(496, "idle-mode.to.first-mode=_{x} +a-5",
                "first-mode.mode-after-unhandled-key-press=second-mode",
                "second-mode.mouse=idle-mode.mouse",
                "second-mode.start-move.right=+isenteringmode",
                "idle-mode.macro.play=+f24 -> wait-5 #x wait-1 #a");
    }

    /** The wait of the first mode would end 3 ms after x. */
    @Test
    void anUnhandledKeySwitchesTheModeBeforeALaterWaitEnds() throws IOException {
        MousemasterHarness harness = harness(Duration.ofMillis(16),
                "idle-mode.to.first-mode=+a", "first-mode.nudge.right=wait-5",
                "first-mode.mode-after-unhandled-key-press=second-mode",
                "second-mode.to.idle-mode=+b", "idle-mode.macro.play=+f24 -> a wait-2 #x");
        harness.keys("+f24 wait-300");
        assertEquals("second-mode", harness.modeName());
        assertEquals(new Point(0, 500), harness.mouse());
    }

    @Test
    void aPlayedKeyAfterAnUnhandledKeyRunsInTheModeAfterIt() throws IOException {
        assertSameMouseAt16And1MsTurns(496, "idle-mode.to.first-mode=+a",
                "first-mode.mode-after-unhandled-key-press=second-mode",
                "second-mode.mouse=idle-mode.mouse", "second-mode.start-move.right=+l",
                "idle-mode.macro.play=+f24 -> a wait-5 x wait-1 #l");
    }

    private static void assertSameMouseAt16And1MsTurns(int millis, String... properties)
            throws IOException {
        Point mouse = mouseAt(Duration.ofMillis(16), millis, properties);
        assertNotEquals(new Point(0, 500), mouse);
        assertEquals(mouse, mouseAt(Duration.ofMillis(1), millis, properties));
    }

    /** f24 is pressed at 96 ms, and its press takes a turn. */
    private static Point mouseAt(Duration turnDuration, int millis, String... properties)
            throws IOException {
        MousemasterHarness harness = harness(turnDuration, properties);
        harness.keys("wait-96 +f24 wait-" + (millis - 96 - turnDuration.toMillis()));
        return harness.mouse();
    }

    /** The capture of the screen before ~l ends 100 ms after ~l is due. */
    @Test
    void aKeyBeforeASettleKeepsItsTime() throws IOException {
        assertEquals(settleMoveEnd(Duration.ZERO), settleMoveEnd(Duration.ofMillis(400)));
    }

    private static Point settleMoveEnd(Duration captureDuration) throws IOException {
        MousemasterHarness harness = harness(Duration.ofMillis(16),
                "idle-mode.macro.move=+f24 -> #l wait-300 ~l settle-500");
        harness.setCaptureDuration(captureDuration);
        harness.keys("+f24 wait-1500");
        return harness.mouse();
    }

    private static String[] growAnimationProperties(String... properties) {
        List<String> lines = new ArrayList<>(List.of("idle-mode.mouse.acceleration=3000",
                "grow-animation.duration-millis=100", "idle-mode.start.grow-animation=+f20",
                "idle-mode.indicator.enabled=true",
                "idle-mode.indicator.size=26 | _{growanimation} -> 30"));
        lines.addAll(List.of(properties));
        return lines.toArray(String[]::new);
    }

    private static MousemasterHarness harness(Duration turnDuration, String... properties)
            throws IOException {
        List<String> lines = new ArrayList<>(List.of(
                "idle-mode.start-move.right=+l",
                "idle-mode.stop-move.right=-l",
                "idle-mode.start-move.down=+k",
                "idle-mode.stop-move.down=-k",
                "idle-mode.mouse.initial-velocity=100",
                "idle-mode.mouse.max-velocity=2000"));
        lines.addAll(List.of(properties));
        MousemasterHarness harness = new MousemasterHarness(
                MousemasterHarness.configurationFile(lines), List.of());
        harness.setTurnDuration(turnDuration);
        harness.moveMouse(0, 500);
        return harness;
    }

}
