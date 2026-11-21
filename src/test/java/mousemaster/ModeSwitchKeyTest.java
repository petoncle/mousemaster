package mousemaster;

import mousemaster.platform.KeyboardController;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ModeSwitchKeyTest {

    private final Instant now = Instant.parse("2020-01-01T00:00:00Z");
    private final List<Command> ranCommands = new ArrayList<>();
    private KeyboardManager keyboardManager;

    private void load(String... lines) {
        Configuration configuration = ConfigurationParser.parse(List.of(lines),
                KeyboardLayout.keyboardLayoutByShortName.get("us-qwerty"));
        ModeMap modeMap = configuration.modeMap();
        Set<Key> pressedPreconditionKeys = new HashSet<>();
        for (Mode mode : modeMap.modes())
            for (Combo combo : mode.comboMap().commandsByCombo().keySet())
                pressedPreconditionKeys.addAll(combo.precondition()
                                                    .keyPrecondition()
                                                    .pressedKeyPrecondition()
                                                    .allKeys());
        ComboWatcher[] comboWatcher = new ComboWatcher[1];
        CommandRunner commandRunner = new CommandRunner(null, null, null) {
            @Override
            public boolean mouseJumping() {
                return false;
            }

            @Override
            public void run(Command command, Key eventKey) {
                ranCommands.add(command);
                if (command instanceof Command.SwitchMode switchMode)
                    comboWatcher[0].modeChanged(modeMap.get(switchMode.modeName()));
            }
        };
        comboWatcher[0] = new ComboWatcher(commandRunner, null,
                () -> new App("test.exe"), null, () -> now, Set.of(), pressedPreconditionKeys,
                new KeyRedactor(KeyRedaction.NONE), modeMap,
                configuration.initiallySetVariables(), configuration.virtualKeys(),
                configuration.initiallyPressedVirtualKeys(),
                configuration.activeKeyboardLayout());
        comboWatcher[0].setModeListeners(List.of());
        comboWatcher[0].modeChanged(modeMap.get(Mode.IDLE_MODE_NAME));
        KeyboardController keyboard = (KeyboardController) Proxy.newProxyInstance(
                KeyboardController.class.getClassLoader(),
                new Class<?>[] {KeyboardController.class}, (proxy, method, args) -> null);
        keyboardManager = new KeyboardManager(comboWatcher[0], null,
                new KeyRegurgitator(keyboard, new KeyRedactor(KeyRedaction.NONE)), () -> now);
        MacroPlayer macroPlayer = new MacroPlayer(() -> now, comboWatcher[0], keyboardManager,
                keyboard, new KeyRedactor(KeyRedaction.NONE),
                configuration.activeKeyboardLayout());
        keyboardManager.setMacroPlayer(macroPlayer);
        keyboardManager.update(0);
        ranCommands.clear();
    }

    private void press(String keyName) {
        keyboardManager.keyEvent(new KeyEvent.PressKeyEvent(now, Key.ofName(keyName)));
    }

    private void release(String keyName) {
        keyboardManager.keyEvent(new KeyEvent.ReleaseKeyEvent(now, Key.ofName(keyName)));
    }

    private void tap(String keyName) {
        press(keyName);
        release(keyName);
    }

    @Test
    void isenteringmodeRunsOnceAtEachSwitchToTheModeBeforeItsFirstKeyEvent() {
        load("idle-mode.to.other-mode=+f8", "other-mode.to.idle-mode=+f9",
                "other-mode.press.middle=+isenteringmode", "other-mode.press.left=+a");
        tap("f8");
        tap("a");
        tap("a");
        assertEquals(List.of(new Command.SwitchMode("other-mode"), new Command.PressMiddle(),
                new Command.PressLeft(), new Command.PressLeft()), ranCommands);
        ranCommands.clear();
        tap("f9");
        tap("f8");
        assertEquals(List.of(new Command.SwitchMode(Mode.IDLE_MODE_NAME),
                new Command.SwitchMode("other-mode"), new Command.PressMiddle()), ranCommands);
    }

    /** As at a key event: the other commands run in the mode entered. */
    @Test
    void theSwitchOfAnIsenteringmodeComboRunsAfterTheOtherCommands() {
        load("idle-mode.to.other-mode=+f8", "other-mode.to.idle-mode=+isenteringmode",
                "other-mode.press.left=+isenteringmode");
        tap("f8");
        assertEquals(List.of(new Command.SwitchMode("other-mode"), new Command.PressLeft(),
                new Command.SwitchMode(Mode.IDLE_MODE_NAME)), ranCommands);
    }

    @Test
    void isleavingmodeRunsInTheModeThatEndsBeforeTheModeEntered() {
        load("idle-mode.to.other-mode=+f8", "other-mode.to.idle-mode=+f9",
                "other-mode.press.left=+isleavingmode",
                "idle-mode.press.right=+isenteringmode");
        tap("f8");
        ranCommands.clear();
        tap("f9");
        assertEquals(List.of(new Command.SwitchMode(Mode.IDLE_MODE_NAME),
                new Command.PressLeft(), new Command.PressRight()), ranCommands);
    }

    @Test
    void aBreakOnIsleavingmodeKeepsTheKeyOfTheSwitchFromTheNextMode() {
        String toOtherMode = "idle-mode.to.other-mode=+f8";
        String otherModeCombos = "other-mode.press.left=+f8 | -f8";
        load(toOtherMode, otherModeCombos);
        tap("f8");
        assertEquals(List.of(new Command.SwitchMode("other-mode"), new Command.PressLeft(),
                new Command.PressLeft()), ranCommands);
        load(toOtherMode, otherModeCombos, "idle-mode.break-combo-preparation=+isleavingmode");
        tap("f8");
        assertEquals(List.of(new Command.SwitchMode("other-mode"),
                new Command.BreakComboPreparation()), ranCommands);
    }

    @Test
    void theCombosOfIsleavingmodeTakeTheirPreconditions() {
        load("idle-mode.to.other-mode=+f8", "other-mode.to.idle-mode=+f9",
                "other-mode.press.left=_{leftshift} +isleavingmode");
        tap("f8");
        tap("f9");
        assertFalse(ranCommands.contains(new Command.PressLeft()));
        tap("f8");
        press("leftshift");
        tap("f9");
        assertTrue(ranCommands.contains(new Command.PressLeft()));
    }

    @Test
    void eachModeSwitchKeyIsAloneInItsComboAndAModeThatEndsCannotSwitch() {
        for (String line : List.of("other-mode.press.left=+isleavingmode +a",
                "other-mode.press.left=+a +isenteringmode",
                "other-mode.press.left=_{isenteringmode} +a",
                "other-mode.press.left=^{isleavingmode} +a",
                "other-mode.to.idle-mode=+f9 | +isleavingmode"))
            assertThrows(IllegalArgumentException.class, () -> load(
                    "idle-mode.to.other-mode=+f8", "other-mode.to.idle-mode=+f9", line), line);
        load("idle-mode.to.other-mode=+f8", "other-mode.to.idle-mode=+f9 | +isenteringmode");
    }
}
