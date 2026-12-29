package mousemaster.configuration;

import mousemaster.combo.ComboWatcher;
import mousemaster.keyboard.BuiltInVirtualKey;
import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyEventClock;
import mousemaster.keyboard.KeyRedaction;
import mousemaster.keyboard.KeyRedactor;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.mode.Mode;
import mousemaster.mode.ModeListener;
import mousemaster.platform.App;
import mousemaster.style.Color;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** The deprecated indicator states are rewritten as mutation branches. */
class DeprecatedIndicatorStateTest {

    private static Configuration parse(String... lines) {
        List<String> allLines = new ArrayList<>(List.of(lines));
        allLines.add("idle-mode.stop.commands=none");
        return ConfigurationParser.parse(allLines,
                KeyboardLayout.keyboardLayoutFromName("00000409"));
    }

    private static Color color(String... lines) {
        return parse(lines).modeMap().get(Mode.IDLE_MODE_NAME).indicator().layerByName().get("indicator").fillColor();
    }

    /** Presses the keys the runtime would press together, then reads the mutated color. */
    private static Color mutatedColor(Set<Key> pressedKeys, String... lines) {
        Configuration configuration = parse(lines);
        ComboWatcher comboWatcher =
                new ComboWatcher(null, null, () -> new App("test.exe"), null, null, null,
                        new KeyEventClock(Instant::now), Set.of(), Set.of(), new KeyRedactor(KeyRedaction.NONE),
                        configuration.modeMap(), configuration.initiallySetVariables(),
                        configuration.virtualKeys(),
                        configuration.initiallyPressedVirtualKeys(),
                        configuration.activeKeyboardLayout());
        comboWatcher.setModeListeners(List.of(new ModeListener() {
            @Override
            public void modeChanged(Mode newMode) {
            }

            @Override
            public void modeTimedOut() {
            }
        }));
        comboWatcher.modeChanged(configuration.modeMap().get(Mode.IDLE_MODE_NAME));
        for (Key pressedKey : pressedKeys)
            comboWatcher.setVirtualKeyPressed(pressedKey, true);
        comboWatcher.update(0.01);
        return comboWatcher.getMutatedMode().indicator().layerByName().get("indicator").fillColor();
    }

    @Test
    void anIdleStateBecomesThePropertyItself() {
        assertEquals(Color.parse("#00FF00"), color("idle-mode.indicator.idle.fill-color=#00FF00"));
    }

    /** An idle value keeps its own branches, since it is the default they mutate. */
    @Test
    void anIdleStateKeepsItsBranches() {
        assertEquals(Color.parse("#00FF00"), color(
                "idle-mode.indicator.idle.fill-color=#00FF00 | _{leftshift} -> #FF0000"));
    }

    @Test
    void aMouseStateBecomesABranchOnThatStatesKey() {
        String[] lines = {"idle-mode.indicator.idle.fill-color=#FF0000",
                "idle-mode.indicator.wheel.fill-color=#FFFF00"};
        assertEquals(Color.parse("#FF0000"), color(lines));
        assertEquals(Color.parse("#FFFF00"),
                mutatedColor(Set.of(BuiltInVirtualKey.IS_WHEELING), lines));
    }

    /** Without an idle state there is no default, so the inherited one is left alone. */
    @Test
    void aMouseStateAloneOnlyAddsABranch() {
        String[] lines = {"idle-mode.indicator.wheel.fill-color=#FFFF00"};
        assertEquals(Color.parse("#FF0000"), color(lines));
        assertEquals(Color.parse("#FFFF00"),
                mutatedColor(Set.of(BuiltInVirtualKey.IS_WHEELING), lines));
    }

    /** mouse-press used to feed the three buttons, so a button state has to win over it. */
    @Test
    void aButtonStateWinsOverMousePress() {
        String[] lines = {"idle-mode.indicator.mouse-press.fill-color=#00FF00",
                "idle-mode.indicator.left-mouse-press.fill-color=#0000FF"};
        assertEquals(Color.parse("#00FF00"), mutatedColor(
                Set.of(BuiltInVirtualKey.IS_MOUSE_PRESSED,
                        BuiltInVirtualKey.IS_MIDDLE_MOUSE_PRESSED), lines));
        assertEquals(Color.parse("#0000FF"), mutatedColor(
                Set.of(BuiltInVirtualKey.IS_MOUSE_PRESSED,
                        BuiltInVirtualKey.IS_LEFT_MOUSE_PRESSED), lines));
    }

    @Test
    void theSamePropertyCannotBeGivenWithAndWithoutAState() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> color("idle-mode.indicator.fill-color=#FF0000",
                        "idle-mode.indicator.wheel.fill-color=#FFFF00"));
        assertTrue(e.getMessage().contains("both with and without a state"),
                e.getMessage());
    }

    @Test
    void aStateCannotBeGivenTwice() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> color("idle-mode.indicator.wheel.fill-color=#FFFF00",
                        "idle-mode.indicator.wheel.fill-color=#00FF00"));
        assertTrue(e.getMessage().contains("defined twice"), e.getMessage());
    }

    @Test
    void aMouseStateCannotCarryBranches() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> color("idle-mode.indicator.idle.fill-color=#FF0000",
                        "idle-mode.indicator.wheel.fill-color=#FFFF00 | _{leftshift} -> #FF00FF"));
        assertTrue(e.getMessage().contains("cannot carry branches"), e.getMessage());
    }

    @Test
    void anUnknownStateIsStillRejected() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> color("idle-mode.indicator.hover.fill-color=#FFFF00"));
        assertTrue(e.getMessage().contains("Invalid indicator property key"),
                e.getMessage());
    }
}
