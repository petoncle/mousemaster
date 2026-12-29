package mousemaster;

import mousemaster.keyboard.BuiltInVirtualKey;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A nudge moves one pixel. The harness gives an OS delay of 500 ms, an OS interval of 100 ms and
 * turns of 16 ms.
 */
class KeyRepeatTest {

    private static MousemasterHarness open(String... lines) throws IOException {
        List<String> configuration = new ArrayList<>(List.of(
                "idle-mode.mouse.smooth-jump-enabled=false"));
        configuration.addAll(List.of(lines));
        Path configurationPath = MousemasterHarness.configurationFile(configuration);
        return new MousemasterHarness(configurationPath, List.of());
    }

    private static double nudgedDistance(MousemasterHarness harness, String keys) {
        double x = harness.mouse().x();
        harness.keys(keys);
        return harness.mouse().x() - x;
    }

    @Test
    void aHeldKeyRepeatsAfterTheDelayOfTheOsThenAtItsInterval() throws IOException {
        MousemasterHarness harness = open("idle-mode.key-repeat.enabled=true",
                "idle-mode.nudge.right=+l");
        assertEquals(1, nudgedDistance(harness, "+l wait-400"));
        assertEquals(1, nudgedDistance(harness, "wait-150"));
        assertEquals(3, nudgedDistance(harness, "wait-300"));
        assertEquals(0, nudgedDistance(harness, "-l wait-500"));
    }

    @Test
    void aDelayOrAnIntervalOfTheModeEnablesTheRepeatInsteadOfTheOsValue() throws IOException {
        MousemasterHarness harness = open("idle-mode.key-repeat.delay-millis=200",
                "idle-mode.key-repeat.interval-millis=50", "idle-mode.nudge.right=+l");
        assertEquals(1, nudgedDistance(harness, "+l wait-150"));
        assertEquals(2, nudgedDistance(harness, "wait-100"));
    }

    @Test
    void aKeyDoesNotRepeatInAModeWithoutKeyRepeat() throws IOException {
        MousemasterHarness harness = open("idle-mode.nudge.right=+l");
        assertEquals(1, nudgedDistance(harness, "+l wait-1000"));
    }

    @Test
    void thePressOfAnotherKeyStopsTheRepeat() throws IOException {
        MousemasterHarness harness = open("idle-mode.key-repeat.enabled=true",
                "idle-mode.nudge.right=+l");
        harness.keys("+l wait-600 +k");
        assertEquals(0, nudgedDistance(harness, "wait-500"));
    }

    @Test
    void aMutationOfIskeyrepeatingGivesItsValueToTheFirstRepeat() throws IOException {
        MousemasterHarness harness = open("idle-mode.key-repeat.enabled=true",
                "idle-mode.mouse.nudge-distance=1 | _{iskeyrepeating} -> 10",
                "idle-mode.nudge.right=+l");
        assertEquals(1, nudgedDistance(harness, "+l wait-400"));
        assertEquals(10, nudgedDistance(harness, "wait-150"));
    }

    @Test
    void iskeyrepeatingIsPressedFromTheFirstRepeatUntilTheRelease() throws IOException {
        MousemasterHarness harness = open("idle-mode.key-repeat.enabled=true",
                "idle-mode.nudge.right=+l");
        harness.keys("+l wait-400");
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_KEY_REPEATING));
        harness.keys("wait-200");
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_KEY_REPEATING));
        harness.keys("-l");
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_KEY_REPEATING));
    }

    @Test
    void aComboWithIskeyrepeatingRunsOnlyAtTheFirstPressAndTheRepeatStops() throws IOException {
        MousemasterHarness harness = open("idle-mode.key-repeat.enabled=true",
                "idle-mode.nudge.right=^{iskeyrepeating} +l");
        assertEquals(1, nudgedDistance(harness, "+l wait-1000"));
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_KEY_REPEATING));
    }

    @Test
    void aRepeatWaitsWhileACommandRuns() throws IOException {
        MousemasterHarness harness = open("idle-mode.key-repeat.enabled=true",
                "idle-mode.start-move.right=+l", "idle-mode.stop-move.right=-l");
        harness.keys("+l wait-1000");
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_KEY_REPEATING));
    }

    @Test
    void aRepeatWaitsWhileAMacroRuns() throws IOException {
        MousemasterHarness harness = open("idle-mode.key-repeat.enabled=true",
                "idle-mode.macro.slow=+l -> wait-2000");
        harness.keys("+l wait-1000");
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_KEY_REPEATING));
    }

    /** The macro holds l for 750 ms: l repeats at 500, 600 and 700 ms. */
    @Test
    void aKeyThatAMacroHoldsRepeatsAsAKeyThatYouHold() throws IOException {
        MousemasterHarness harness = open("idle-mode.key-repeat.enabled=true",
                "idle-mode.nudge.right=+l", "idle-mode.macro.hold=+f13 -> #l wait-750 ~l");
        assertEquals(4, nudgedDistance(harness, "f13 wait-1000"));
    }

    /** l repeats at 500 ms, just before its release. The recording turns every millisecond, and
     *  the play every 16 ms. */
    @Test
    void aPlayRepeatsAHeldKeyAsOftenAsItsRecording() throws IOException {
        MousemasterHarness harness = open("idle-mode.key-repeat.enabled=true",
                "idle-mode.nudge.right=+l",
                "idle-mode.start-recording.macro-register=+f21",
                "idle-mode.stop-recording.macro-register=+f22",
                "idle-mode.play.macro-register=+f23");
        harness.setTurnDuration(Duration.ofMillis(1));
        assertEquals(2, nudgedDistance(harness, "f21 +l wait-504 -l f22"));
        harness.setTurnDuration(Duration.ofMillis(16));
        assertEquals(2, nudgedDistance(harness, "f23 wait-1500"));
    }

    @Test
    void aTimedHoldDoesNotCompleteInAModeWithKeyRepeat() throws IOException {
        assertEquals(1, nudgedDistance(open("idle-mode.nudge.right=+l-600"), "+l wait-700"));
        assertEquals(0, nudgedDistance(open("idle-mode.key-repeat.delay-millis=200",
                "idle-mode.nudge.right=+l-600"), "+l wait-2000"));
    }

    @Test
    void aKeyThatGoesToTheAppDoesNotRepeat() throws IOException {
        MousemasterHarness harness = open("idle-mode.key-repeat.enabled=true",
                "idle-mode.nudge.right=+l-0-300 +m");
        harness.keys("+l wait-1000");
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_KEY_REPEATING));
        assertEquals(1, harness.sentMacroMoves().size());
    }

}
