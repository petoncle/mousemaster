package mousemaster;

import mousemaster.keyboard.BuiltInVirtualKey;
import mousemaster.keyboard.Key;
import mousemaster.macro.MacroMoveDestination;
import mousemaster.macro.ResolvedKeyMacroMove;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A nudge of the mouse moves one pixel, so the distance of a nudge is its multiplier. */
class MultiplierTest {

    private static MousemasterHarness open(String... lines) throws IOException {
        List<String> configuration = new ArrayList<>(List.of(
                "key-alias.digit=0 1 2 3 4 5 6 7 8 9",
                "idle-mode.write.multiplier=+digit",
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
    void theReleaseOfADigitSeesTheMultiplierOfItsPress() throws IOException {
        MousemasterHarness harness = open("idle-mode.nudge.right=+l",
                "idle-mode.clear.multiplier=^{ismultiplying} -digit");
        assertEquals(3, nudgedDistance(harness, "3 l"));
    }

    @Test
    void digitsOneAfterTheOtherMakeOneNumber() throws IOException {
        assertEquals(12, nudgedDistance(open("idle-mode.nudge.right=+l"), "1 2 l"));
    }

    @Test
    void aKeyThatRunsOtherCommandsStartsANewNumberAndTheMultiplierIsTheProduct()
            throws IOException {
        MousemasterHarness harness = open("idle-mode.to.other-mode=+o",
                "other-mode.write.multiplier=+digit",
                "other-mode.nudge.right=+l");
        assertEquals(60, nudgedDistance(harness, "2 o 0 3 0 l"));
    }

    @Test
    void aVirtualKeyBetweenTwoDigitsDoesNotEndTheNumber() throws IOException {
        MousemasterHarness harness = open("virtual-key.multiplying=released",
                "idle-mode.macro.multiplying=+ismultiplying -> #multiplying",
                "idle-mode.nudge.right=+l");
        assertEquals(12, nudgedDistance(harness, "1 2 l"));
    }

    @Test
    void aKeyThatOnlyRunsANoopDoesNotEndTheNumber() throws IOException {
        MousemasterHarness harness = open("idle-mode.noop.eat=+leftshift",
                "idle-mode.nudge.right=+l");
        assertEquals(12, nudgedDistance(harness, "1 leftshift 2 l"));
    }

    @Test
    void aMacroWritesTheDigitOfTheKeyThatStartedItAfterATap() throws IOException {
        MousemasterHarness harness = open("virtual-key.tapped=released",
                "idle-mode.to.other-mode=+o",
                "other-mode.macro.write=+digit -> tapped @write.multiplier",
                "other-mode.noop.tapped=+tapped",
                "other-mode.nudge.right=+l");
        assertEquals(3, nudgedDistance(harness, "o 3 l"));
    }

    @Test
    void theFirstCommandThatTakesTheMultiplierRemovesIt() throws IOException {
        MousemasterHarness harness = open("idle-mode.nudge.right=+l");
        assertEquals(3, nudgedDistance(harness, "3 l"));
        assertEquals(1, nudgedDistance(harness, "l"));
    }

    @Test
    void aDigitThatMakesTheMultiplierLargerThanAnIntIsLeftOut() throws IOException {
        MousemasterHarness harness = open("idle-mode.nudge.left=+h");
        harness.keys("2 1 4 7 4 8 3 6 4 7 9 h");
        assertEquals(0, harness.mouse().x());
    }

    @Test
    void ismultiplyingIsPressedWhileThereIsAMultiplier() throws IOException {
        MousemasterHarness harness = open("idle-mode.nudge.right=+l");
        harness.keys("3");
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_MULTIPLYING));
        harness.keys("l");
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_MULTIPLYING));
    }

    @Test
    void theMultiplierPlaceholderShowsTheMultiplier() throws IOException {
        MousemasterHarness harness = open("idle-mode.indicator.text=x{multiplier}",
                "idle-mode.nudge.right=+l");
        harness.keys("1 2");
        assertEquals("x12", harness.drawnIndicator().layerByName().get("indicator").text());
        harness.keys("l");
        assertEquals("x", harness.drawnIndicator().layerByName().get("indicator").text());
    }

    @Test
    void clearMultiplierRemovesTheMultiplierOfTheOtherCommandsOfTheSameKey() throws IOException {
        MousemasterHarness harness = open("idle-mode.nudge.right=+l | +n",
                "idle-mode.clear.multiplier=+c | +n");
        assertEquals(1, nudgedDistance(harness, "3 n"));
        assertEquals(1, nudgedDistance(harness, "3 c l"));
    }

    @Test
    void aModeSwitchLeavesTheMultiplierToTheNextMode() throws IOException {
        MousemasterHarness harness = open("idle-mode.to.other-mode=+o",
                "other-mode.nudge.right=+l");
        assertEquals(3, nudgedDistance(harness, "3 o l"));
    }

    @Test
    void aCommandOfAModeStartTakesTheMultiplier() throws IOException {
        MousemasterHarness harness = open("idle-mode.to.other-mode=+o",
                "other-mode.nudge.right=#{*}-0");
        assertEquals(3, nudgedDistance(harness, "3 o"));
    }

    @Test
    void aCommandThatDoesNotTakeTheMultiplierLeavesIt() throws IOException {
        MousemasterHarness harness = open("idle-mode.nudge.right=+l", "idle-mode.scan=+s");
        assertEquals(3, nudgedDistance(harness, "3 s l"));
    }

    @Test
    void theCommandOfAKeyThatAMacroPressesTakesTheMultiplier() throws IOException {
        MousemasterHarness harness = open("virtual-key.tap=released",
                "idle-mode.macro.tap=+m -> tap",
                "idle-mode.nudge.right=+tap");
        assertEquals(3, nudgedDistance(harness, "3 m wait-16"));
    }

    @Test
    void theDigitOfAKeyIsItsIndexInTheMultiplierKeysModulo10() throws IOException {
        MousemasterHarness harness =
                open("key-alias.multiplierkey=p q w e r t y u i o 0 1 2 3 4 5 6 7 8 9",
                "idle-mode.to.other-mode=+n",
                "other-mode.multiplier-keys=multiplierkey",
                "other-mode.write.multiplier=+multiplierkey",
                "other-mode.nudge.right=+l");
        assertEquals(10, nudgedDistance(harness, "n q p l"));
        assertEquals(12, nudgedDistance(harness, "1 2 l"));
    }

    @Test
    void theNumpadWritesTheMultiplierByDefault() throws IOException {
        MousemasterHarness harness = open("idle-mode.to.other-mode=+n",
                "other-mode.write.multiplier=+numpad1 | +numpad2",
                "other-mode.nudge.right=+l");
        assertEquals(12, nudgedDistance(harness, "n numpad1 numpad2 l"));
    }

    private static int zPressCount(MousemasterHarness harness) {
        return Collections.frequency(harness.sentMacroMoves(),
                new ResolvedKeyMacroMove(Key.ofName("z"), true, MacroMoveDestination.OS));
    }

    @Test
    void aMacroThatSendsKeysOnlyToTheOsPlaysTheMultiplierTimes() throws IOException {
        MousemasterHarness harness =
                open("idle-mode.macro.undo=+u -> +leftctrl +z -z -leftctrl");
        harness.keys("3 u wait-100");
        assertEquals(3, zPressCount(harness));
    }

    @Test
    void aMacroOfCommandsThatDoNotTakeTheMultiplierPlaysTheMultiplierTimes() throws IOException {
        MousemasterHarness harness =
                open("idle-mode.macro.click=+c -> @press.left @release.left");
        harness.keys("3 c wait-64");
        assertEquals(3, harness.leftReleaseCount());
    }

    /** The nudge takes the multiplier: the macro plays one time. */
    @Test
    void aMacroWithACommandThatTakesTheMultiplierPlaysOneTime() throws IOException {
        MousemasterHarness harness = open(
                "idle-mode.macro.click=+c -> @nudge.right @press.left @release.left",
                "idle-mode.mouse.nudge-distance=1");
        assertEquals(3, nudgedDistance(harness, "3 c wait-64"));
        assertEquals(1, harness.leftReleaseCount());
    }

    @Test
    void stopMacrosStopsTheMacrosThatRun() throws IOException {
        MousemasterHarness harness =
                open("idle-mode.macro.undo=+u -> +leftctrl +z -z -leftctrl",
                        "idle-mode.stop.macros=+s");
        harness.keys("9 9 u wait-48");
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_MACRO_RUNNING));
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_COMMAND_RUNNING));
        harness.keys("s");
        int zPressCount = zPressCount(harness);
        harness.keys("wait-48");
        assertTrue(zPressCount < 99);
        assertEquals(zPressCount, zPressCount(harness));
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_MACRO_RUNNING));
    }

    @Test
    void stopCommandsStopsTheMovesAndReleasesTheMouseButtons() throws IOException {
        MousemasterHarness harness = open("idle-mode.start-move.right=+m",
                "idle-mode.press.left=+p",
                "idle-mode.stop.commands=+s");
        harness.keys("+m +p wait-48");
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_COMMAND_RUNNING));
        harness.keys("s");
        double x = harness.mouse().x();
        harness.keys("wait-48");
        assertEquals(x, harness.mouse().x());
        assertEquals(1, harness.leftReleaseCount());
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_COMMAND_RUNNING));
    }

}
