package mousemaster.combo;

import mousemaster.command.Command;
import mousemaster.command.CommandRunner;
import mousemaster.configuration.Configuration;
import mousemaster.configuration.ConfigurationParser;
import mousemaster.keyboard.BuiltInVirtualKey;
import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyEvent;
import mousemaster.keyboard.KeyEventClock;
import mousemaster.keyboard.KeyRedaction;
import mousemaster.keyboard.KeyRedactor;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.mode.Mode;
import mousemaster.mode.ModeMap;
import mousemaster.platform.App;
import mousemaster.platform.KeyboardController;
import mousemaster.platform.MouseController;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A wait does not hide the keys its combo's precondition names.
 */
class ComboWatcherWaitPreconditionTest {

    private static final List<Command> PRESS = List.of(new Command.PressMiddle());

    private final List<Command> ranCommands = new ArrayList<>();
    private Instant now = Instant.parse("2020-01-01T00:00:00Z");
    private ComboWatcher comboWatcher;

    private void load(String... lines) {
        List<String> allLines = new ArrayList<>(List.of(lines));
        allLines.add("idle-mode.stop.commands=none");
        Configuration configuration = ConfigurationParser.parse(allLines,
                KeyboardLayout.keyboardLayoutFromName("00000409"));
        ModeMap modeMap = configuration.modeMap();
        Set<Key> unpressedPreconditionKeys = new HashSet<>();
        Set<Key> pressedPreconditionKeys = new HashSet<>();
        for (Mode mode : modeMap.modes()) {
            for (Combo combo : mode.comboMap().commandsByCombo().keySet()) {
                unpressedPreconditionKeys.addAll(
                        combo.precondition().keyPrecondition().unpressedKeySet());
                pressedPreconditionKeys.addAll(combo.precondition()
                                                    .keyPrecondition()
                                                    .pressedKeyPrecondition()
                                                    .allKeys());
            }
        }
        CommandRunner commandRunner = new CommandRunner(null, null, null) {
            @Override
            public boolean mouseJumping() {
                return false;
            }

            @Override
            public void run(Command command, KeyEvent comboCompletingKeyEvent, int multiplier) {
                ranCommands.add(command);
            }
        };
        KeyboardController keyboard = (KeyboardController) Proxy.newProxyInstance(
                KeyboardController.class.getClassLoader(),
                new Class<?>[] {KeyboardController.class}, (proxy, method, args) ->
                        method.getReturnType() == boolean.class ? false : null);
        MouseController mouseController = (MouseController) Proxy.newProxyInstance(
                MouseController.class.getClassLoader(), new Class<?>[] {MouseController.class},
                (proxy, method, args) -> method.getReturnType() == boolean.class ? false : null);
        comboWatcher = new ComboWatcher(commandRunner, null, () -> new App("test.exe"), keyboard,
                mouseController, null,
                new KeyEventClock(() -> now), unpressedPreconditionKeys, pressedPreconditionKeys,
                new KeyRedactor(KeyRedaction.NONE),
                modeMap, configuration.initiallySetVariables(), configuration.virtualKeys(),
                configuration.initiallyPressedVirtualKeys(),
                configuration.activeKeyboardLayout());
        comboWatcher.setModeListeners(List.of());
        comboWatcher.modeChanged(modeMap.get(Mode.IDLE_MODE_NAME));
    }

    private void press(String keyName) {
        comboWatcher.keyEvent(new KeyEvent.PressKeyEvent(now, Key.ofName(keyName)));
    }

    private void release(String keyName) {
        comboWatcher.keyEvent(new KeyEvent.ReleaseKeyEvent(now, Key.ofName(keyName)));
    }

    private void elapse(long millis) {
        now = now.plus(Duration.ofMillis(millis));
        comboWatcher.update(millis / 1000d);
    }

    @Test
    void aKeyAfterTheWaitRunsWithThePreconditionHeld() {
        load("idle-mode.press.middle=_{leftctrl} #{*}-0-500 +b");
        press("leftctrl");
        press("b");
        elapse(10);
        assertEquals(PRESS, ranCommands);
    }

    @Test
    void aKeyAfterTheWaitDoesNotRunWithoutThePrecondition() {
        load("idle-mode.press.middle=_{leftctrl} #{*}-0-500 +b");
        press("b");
        elapse(10);
        assertEquals(List.of(), ranCommands);
    }

    @Test
    void aWaitAloneRunsOnceThePreconditionIsHeld() {
        load("idle-mode.press.middle=_{leftctrl} #{*}-0");
        elapse(10);
        assertEquals(List.of(), ranCommands);

        press("leftctrl");
        elapse(10);
        assertEquals(PRESS, ranCommands);
    }

    @Test
    void aTrailingWaitRunsWithThePreconditionHeld() {
        load("idle-mode.press.middle=_{leftctrl} +b #{*}-0-500");
        press("leftctrl");
        press("b");
        elapse(10);
        assertEquals(PRESS, ranCommands);
    }

    @Test
    void aTrailingWaitDoesNotRunWithAPreconditionKeyReleasedDuringIt() {
        load("idle-mode.press.middle=_{leftctrl} +b #!{b}-250");
        press("leftctrl");
        press("b");
        release("leftctrl");
        elapse(300);
        assertEquals(List.of(), ranCommands);
    }

    @Test
    void aHeldLastMoveDoesNotRunWithAPreconditionKeyReleasedDuringIt() {
        load("idle-mode.press.middle=_{leftctrl} +b-250");
        press("leftctrl");
        press("b");
        release("leftctrl");
        elapse(300);
        assertEquals(List.of(), ranCommands);
    }

    @Test
    void aTrailingWaitDoesNotRunWithAPreconditionVirtualKeyReleasedDuringIt() {
        load("idle-mode.press.middle=_{ishotspotscentered} +b #!{b}-250");
        comboWatcher.setVirtualKeyPressed(BuiltInVirtualKey.IS_HOTSPOTS_CENTERED, true);
        press("b");
        comboWatcher.setVirtualKeyPressed(BuiltInVirtualKey.IS_HOTSPOTS_CENTERED, false);
        elapse(300);
        assertEquals(List.of(), ranCommands);
    }

    @Test
    void aTrailingWaitDoesNotRunWithAnUnpressedPreconditionKeyPressedDuringIt() {
        load("idle-mode.press.middle=^{leftctrl} +b #!{b}-250");
        press("b");
        press("leftctrl");
        elapse(300);
        assertEquals(List.of(), ranCommands);
    }

    @Test
    void theWaitStillHidesAKeyThePreconditionDoesNotName() {
        load("idle-mode.press.middle=_{leftctrl} #{*}-0-500 +b");
        press("z");
        press("leftctrl");
        press("b");
        elapse(10);
        assertEquals(PRESS, ranCommands, "z is ignored by the wait, so it is not an extra key");
    }
}
