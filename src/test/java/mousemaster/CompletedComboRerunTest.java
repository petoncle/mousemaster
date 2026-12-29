package mousemaster;

import mousemaster.combo.Combo;
import mousemaster.combo.ComboWatcher;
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
import mousemaster.platform.ActiveAppFinder;
import mousemaster.platform.App;
import mousemaster.platform.KeyboardController;
import mousemaster.platform.MouseController;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A combo runs its command once for the events it matched. The preparation keeps those events
 * for a while, so the evaluations that are not driven by a key event, a mode switch and a
 * precondition refresh, must not run the command again.
 */
class CompletedComboRerunTest {

    private static final List<Command> TAP =
            List.of(new Command.PressMiddle(), new Command.ReleaseMiddle());

    private final List<Command> ranCommands = new ArrayList<>();
    private Instant now = Instant.parse("2026-01-01T00:00:00Z");
    private ModeMap modeMap;
    private ComboWatcher comboWatcher;

    private void load(String... lines) {
        Configuration configuration = ConfigurationParser.parse(List.of(lines),
                KeyboardLayout.keyboardLayoutFromName("00000409"));
        modeMap = configuration.modeMap();
        ActiveAppFinder noApp = () -> new App("test.exe");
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
                if (command instanceof Command.SwitchMode switchMode)
                    comboWatcher.modeChanged(modeMap.get(switchMode.modeName()));
            }
        };
        KeyboardController keyboard = (KeyboardController) Proxy.newProxyInstance(
                KeyboardController.class.getClassLoader(),
                new Class<?>[] {KeyboardController.class}, (proxy, method, args) ->
                        method.getReturnType() == boolean.class ? false : null);
        MouseController mouseController = (MouseController) Proxy.newProxyInstance(
                MouseController.class.getClassLoader(), new Class<?>[] {MouseController.class},
                (proxy, method, args) -> method.getReturnType() == boolean.class ? false : null);
        comboWatcher = new ComboWatcher(commandRunner, null, noApp, keyboard, mouseController, null,
                new KeyEventClock(() -> now),
                unpressedPreconditionKeys, pressedPreconditionKeys,
                new KeyRedactor(KeyRedaction.NONE), modeMap, configuration.initiallySetVariables(),
                configuration.virtualKeys(), configuration.initiallyPressedVirtualKeys(),
                configuration.activeKeyboardLayout());
        comboWatcher.setModeListeners(List.of());
        comboWatcher.modeChanged(modeMap.get(Mode.IDLE_MODE_NAME));
        ranCommands.clear();
    }

    private void tap(String keyName) {
        Key key = Key.ofName(keyName);
        comboWatcher.keyEvent(new KeyEvent.PressKeyEvent(now, key));
        now = now.plusMillis(50);
        comboWatcher.keyEvent(new KeyEvent.ReleaseKeyEvent(now, key));
    }

    private void tick(long millis) {
        now = now.plusMillis(millis);
        comboWatcher.update(millis / 1000d);
    }

    private List<Command> middleButtonCommands() {
        return ranCommands.stream()
                          .filter(command -> command instanceof Command.PressMiddle ||
                                             command instanceof Command.ReleaseMiddle)
                          .toList();
    }

    /** normal-mode inherits the combos that idle-mode already ran, so switching to it must not
     *  press the button again: the release ends with a wait, so it would not follow. */
    @Test
    void aModeSwitchDoesNotRerunACompletedCombo() {
        load("idle-mode.press.middle=+a-0-150 -a",
                "idle-mode.release.middle=+a-0-150 -a-1",
                "normal-mode.press.middle=+a-0-150 -a",
                "normal-mode.release.middle=+a-0-150 -a-1",
                "idle-mode.to.normal-mode=wait-1000");
        tap("a");
        tick(10);
        assertEquals(TAP, middleButtonCommands());

        tick(1000);
        assertEquals(modeMap.get("normal-mode"), comboWatcher.getMutatedMode());
        assertEquals(TAP, middleButtonCommands(), "the button stays pressed");
    }

    @Test
    void aPreconditionRefreshDoesNotRerunACompletedCombo() {
        load("idle-mode.press.middle=+a-0-150 -a",
                "idle-mode.release.middle=+a-0-150 -a-1",
                "idle-mode.noop.onidling=^{isidling}");
        tap("a");
        tick(10);
        assertEquals(TAP, middleButtonCommands());

        comboWatcher.setVirtualKeyPressed(BuiltInVirtualKey.IS_IDLING, true);
        tick(10);
        assertEquals(TAP, middleButtonCommands(), "the button stays pressed");
    }

    /** The key event that switches the mode still runs the combo the new mode shares with the
     *  old one, on its second pass: only an evaluation without a key event is held back. */
    @Test
    void theSecondPassInTheNewModeStillRunsTheCombo() {
        load("idle-mode.press.middle=+a-0-150 -a",
                "idle-mode.to.normal-mode=+a-0-150 -a",
                "normal-mode.press.middle=+a-0-150 -a");
        tap("a");
        assertEquals(modeMap.get("normal-mode"), comboWatcher.getMutatedMode());
        assertEquals(List.of(new Command.PressMiddle(), new Command.PressMiddle()),
                middleButtonCommands());
    }

    /** The press switches to a mode with the same hold combo: the hold completes there. */
    @Test
    void aHoldCompletesInTheModeThatItsPressSwitchesTo() {
        load("idle-mode.to.normal-mode=+f8",
                "_hold-mode.press.middle=+k-250",
                "normal-mode=_hold-mode",
                "normal-mode.to.other-mode=+k",
                "other-mode=_hold-mode");
        tap("f8");
        comboWatcher.keyEvent(new KeyEvent.PressKeyEvent(now, Key.ofName("k")));
        assertEquals(modeMap.get("other-mode"), comboWatcher.getMutatedMode());
        tick(300);
        assertEquals(List.of(new Command.PressMiddle()), middleButtonCommands());
    }

    /** The next tap presses the button again: the block is lifted by its key events. */
    @Test
    void theNextTapRunsTheComboAgain() {
        load("idle-mode.press.middle=+a-0-150 -a",
                "idle-mode.release.middle=+a-0-150 -a-1");
        tap("a");
        tick(10);
        tap("a");
        tick(10);
        List<Command> twoTaps = new ArrayList<>(TAP);
        twoTaps.addAll(TAP);
        assertEquals(twoTaps, middleButtonCommands());
    }

    /** A wait that ignores every key runs once per entry into its mode: no key starts it again. */
    @Test
    void aWaitIgnoringEveryKeyRunsOncePerModeEntry() {
        load("idle-mode.to.normal-mode=+e",
                "normal-mode.to.idle-mode=+q",
                "normal-mode.press.middle=#{*}-0",
                "normal-mode.release.middle=+j");
        tap("e");
        tick(10);
        tap("j");
        tick(10);
        tap("k");
        tick(10);
        assertEquals(TAP, middleButtonCommands());

        tap("q");
        tick(10);
        tap("e");
        tick(10);
        assertEquals(List.of(new Command.PressMiddle(), new Command.ReleaseMiddle(),
                new Command.PressMiddle()), middleButtonCommands());
    }
}
