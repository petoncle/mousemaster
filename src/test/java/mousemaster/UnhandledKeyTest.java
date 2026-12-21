package mousemaster;

import mousemaster.platform.KeyboardController;
import mousemaster.platform.Overlay;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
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
        ComboWatcher comboWatcher = new ComboWatcher(commandRunner, null,
                () -> new App("test.exe"), null, new KeyEventClock(() -> now), Set.of(), pressedPreconditionKeys,
                new KeyRedactor(KeyRedaction.NONE), modeMap,
                configuration.initiallySetVariables(), configuration.virtualKeys(),
                configuration.initiallyPressedVirtualKeys(),
                configuration.activeKeyboardLayout());
        comboWatcher.setModeListeners(List.of());
        comboWatcher.modeChanged(modeMap.get(Mode.IDLE_MODE_NAME));
        KeyboardController keyboard = (KeyboardController) Proxy.newProxyInstance(
                KeyboardController.class.getClassLoader(),
                new Class<?>[] {KeyboardController.class}, (proxy, method, args) -> null);
        Overlay overlay = (Overlay) Proxy.newProxyInstance(Overlay.class.getClassLoader(),
                new Class<?>[] {Overlay.class}, (proxy, method, args) ->
                        method.getReturnType() == boolean.class ? false : null);
        HintManager hintManager = new HintManager(
                configuration.positionHistoryConfigurationByName(),
                configuration.fieldHistoryConfigurationByName(),
                configuration.registerConfigurationByName(),
                configuration.patternConfigurationByName(),
                null, null, overlay, null, null,
                null, null, Instant::now, new AnimationPlayer(Map.of()));
        keyboardManager = new KeyboardManager(comboWatcher, hintManager,
                new KeyRegurgitator(keyboard, new KeyRedactor(KeyRedaction.NONE), true),
                new KeyRepeat(comboWatcher, commandRunner, null, keyboard, () -> now),
                new KeyEventClock(() -> now));
        MacroPlayer macroPlayer = new MacroPlayer(() -> now, comboWatcher, hintManager,
                keyboardManager,
                keyboard, new KeyRedactor(KeyRedaction.NONE),
                configuration.activeKeyboardLayout());
        keyboardManager.setMacroPlayer(macroPlayer);
        keyboardManager.update(0);
    }

    private void press(String keyName) {
        keyboardManager.keyEvent(new KeyEvent.PressKeyEvent(now, Key.ofName(keyName)));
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
}
