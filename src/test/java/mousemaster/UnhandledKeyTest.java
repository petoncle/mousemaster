package mousemaster;

import mousemaster.combo.Combo;
import mousemaster.combo.ComboWatcher;
import mousemaster.command.Command;
import mousemaster.command.CommandRunner;
import mousemaster.configuration.Configuration;
import mousemaster.configuration.ConfigurationParser;
import mousemaster.hint.HintManager;
import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyEvent;
import mousemaster.keyboard.KeyEventClock;
import mousemaster.keyboard.KeyRedaction;
import mousemaster.keyboard.KeyRedactor;
import mousemaster.keyboard.KeyRegurgitator;
import mousemaster.keyboard.KeyRepeat;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.keyboard.KeyboardManager;
import mousemaster.macro.MacroPlayer;
import mousemaster.mode.Mode;
import mousemaster.mode.ModeMap;
import mousemaster.platform.App;
import mousemaster.platform.KeyboardController;
import mousemaster.platform.MouseController;
import mousemaster.platform.Overlay;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class UnhandledKeyTest {

    private final Instant now = Instant.parse("2020-01-01T00:00:00Z");
    private final List<Command> ranCommands = new ArrayList<>();
    private KeyboardManager keyboardManager;

    private void load(String... lines) {
        List<String> allLines = new ArrayList<>(List.of(lines));
        allLines.add("idle-mode.stop.commands=none");
        Configuration configuration = ConfigurationParser.parse(allLines,
                KeyboardLayout.keyboardLayoutByShortName.get("us-qwerty"));
        ModeMap modeMap = configuration.modeMap();
        Set<Key> pressedPreconditionKeys = new HashSet<>();
        for (Mode mode : modeMap.modes())
            for (Combo combo : mode.comboMap().commandsByCombo().keySet())
                pressedPreconditionKeys.addAll(combo.precondition()
                                                    .keyPrecondition()
                                                    .pressedKeyPrecondition()
                                                    .allKeys());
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
        ComboWatcher comboWatcher = new ComboWatcher(commandRunner, null,
                () -> new App("test.exe"), keyboard, mouseController, null,
                new KeyEventClock(() -> now), Set.of(),
                pressedPreconditionKeys,
                new KeyRedactor(KeyRedaction.NONE), modeMap,
                configuration.initiallySetVariables(), configuration.virtualKeys(),
                configuration.initiallyPressedVirtualKeys(),
                configuration.activeKeyboardLayout());
        comboWatcher.setModeListeners(List.of());
        comboWatcher.modeChanged(modeMap.get(Mode.IDLE_MODE_NAME));
        Overlay overlay = (Overlay) Proxy.newProxyInstance(Overlay.class.getClassLoader(),
                new Class<?>[] {Overlay.class}, (proxy, method, args) ->
                        method.getReturnType() == boolean.class ? false : null);
        HintManager hintManager = new HintManager(
                configuration.positionHistoryConfigurationByName(),
                configuration.fieldHistoryConfigurationByName(),
                configuration.registerConfigurationByName(),
                configuration.patternConfigurationByName(),
                null, null, overlay, null, null,
                null, null, Instant::now);
        keyboardManager = new KeyboardManager(comboWatcher, hintManager,
                new KeyRegurgitator(keyboard, new KeyRedactor(KeyRedaction.NONE), true),
                new KeyRepeat(comboWatcher, commandRunner, null, keyboard, () -> now),
                new IdleMemoryReleaser(() -> now, null), new KeyEventClock(() -> now));
        MacroPlayer macroPlayer = new MacroPlayer(() -> now, comboWatcher, hintManager,
                keyboardManager,
                keyboard, new KeyRedactor(KeyRedaction.NONE),
                configuration.activeKeyboardLayout());
        keyboardManager.setMacroPlayer(macroPlayer);
        keyboardManager.update(0);
    }

    /** Returns whether the press is eaten. */
    private boolean press(String keyName) {
        return keyboardManager.keyEvent(new KeyEvent.PressKeyEvent(now, Key.ofName(keyName)));
    }

    private void release(String keyName) {
        keyboardManager.keyEvent(new KeyEvent.ReleaseKeyEvent(now, Key.ofName(keyName)));
    }

    @Test
    void aComboMadeOnlyOfAWaitThatLetsTheKeysThroughUsesNoKey() {
        load("idle-mode.press.middle=#{*}-0");
        press("a");
        assertTrue(keyboardManager.pressingUnhandledKeyInCurrentMode());
        assertEquals(List.of(new Command.PressMiddle()), ranCommands);
    }

    @Test
    void aComboMadeOnlyOfAWaitThatEatsTheKeysUsesThem() {
        load("idle-mode.press.middle=+{*}-0");
        press("a");
        assertFalse(keyboardManager.pressingUnhandledKeyInCurrentMode());
    }

    @Test
    void unhandledkeyIsThePressOfAKeyThatIsPartOfNoOtherCombo() {
        load("idle-mode.press.left=+a", "idle-mode.press.middle=+unhandledkey");
        press("a");
        assertTrue(press("b"));
        assertEquals(List.of(new Command.PressLeft(), new Command.PressMiddle()), ranCommands);
    }

    /** b is a precondition key of other-mode: such a key counts in a pressed precondition
     *  while it is held. */
    @Test
    void theUnhandledKeyDoesNotCountInThePreconditionOfItsCombo() {
        load("idle-mode.press.middle=_{leftalt} +unhandledkey",
                "idle-mode.to.other-mode=+f8", "other-mode.press.left=_{b} +c");
        press("leftalt");
        press("b");
        assertEquals(List.of(new Command.PressMiddle()), ranCommands);
    }

    @Test
    void aKeyIsUnhandledUntilAComboOfUnhandledkeyMatchesIt() {
        load("idle-mode.press.middle=_{leftalt} #unhandledkey");
        press("b");
        assertTrue(keyboardManager.pressingUnhandledKeyInCurrentMode());
        release("b");
        press("leftalt");
        assertFalse(press("b"));
        assertFalse(keyboardManager.pressingUnhandledKeyInCurrentMode());
        assertEquals(List.of(new Command.PressMiddle()), ranCommands);
    }

    /** a is part of a combo of the mode: its release is not a release of unhandledkey. */
    @Test
    void theReleaseOfAnUnhandledPressIsAReleaseOfUnhandledkey() {
        load("idle-mode.press.middle=#unhandledkey -unhandledkey", "idle-mode.press.left=#a");
        press("b");
        release("b");
        press("a");
        release("a");
        assertEquals(List.of(new Command.PressMiddle(), new Command.PressLeft()), ranCommands);
    }
}
