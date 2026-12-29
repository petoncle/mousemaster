package mousemaster;

import mousemaster.combo.Combo;
import mousemaster.combo.ComboWatcher;
import mousemaster.command.Command;
import mousemaster.command.CommandRunner;
import mousemaster.configuration.Configuration;
import mousemaster.configuration.ConfigurationParser;
import mousemaster.hint.HintManager;
import mousemaster.keyboard.AliasResolution;
import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyEvent;
import mousemaster.keyboard.KeyEventClock;
import mousemaster.keyboard.KeyRedaction;
import mousemaster.keyboard.KeyRedactor;
import mousemaster.keyboard.KeyRegurgitator;
import mousemaster.keyboard.KeyRepeat;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.keyboard.KeyboardManager;
import mousemaster.macro.Macro;
import mousemaster.macro.MacroMoveDestination;
import mousemaster.macro.MacroPlayer;
import mousemaster.macro.ResolvedKeyMacroMove;
import mousemaster.macro.ResolvedMacroMove;
import mousemaster.mode.Mode;
import mousemaster.mode.ModeMap;
import mousemaster.platform.App;
import mousemaster.platform.KeyboardController;
import mousemaster.platform.MouseController;
import mousemaster.platform.Overlay;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The modifier key of a key typed with it, as shift for ? on us-qwerty, is passed through
 * without breaking the combo, and a macro presses it to type the key.
 */
class TypedKeyKeyboardTest {

    private final Instant now = Instant.parse("2020-01-01T00:00:00Z");
    private final List<Command> ranCommands = new ArrayList<>();
    private final List<ResolvedMacroMove> sentMoves = new ArrayList<>();
    private KeyboardManager keyboardManager;
    private MacroPlayer macroPlayer;
    private ModeMap modeMap;

    private void load(String... lines) {
        List<String> allLines = new ArrayList<>(List.of(lines));
        allLines.add("idle-mode.stop.commands=none");
        Configuration configuration = ConfigurationParser.parse(allLines,
                KeyboardLayout.keyboardLayoutByShortName.get("us-qwerty"));
        modeMap = configuration.modeMap();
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
        KeyboardController keyboard = new KeyboardController() {
            @Override
            public void update(double delta) {
            }

            @Override
            public void reset() {
            }

            @Override
            public void sendMovesInOrder(List<ResolvedMacroMove> moves, boolean startRepeat) {
                sentMoves.addAll(moves);
            }

            @Override
            public boolean keyEventsForOsPending() {
                return false;
            }

            @Override
            public void keyPressedNotEaten(Key key) {
            }

            @Override
            public void keyReleasedNotEaten(Key key) {
            }

            @Override
            public void recordEarlyReleaseForQueuedPress(Key key) {
            }

            @Override
            public void clearEarlyReleaseForQueuedPress(Key key) {
            }

            @Override
            public Duration keyRepeatDelay() {
                return null;
            }

            @Override
            public Duration keyRepeatInterval() {
                return null;
            }
        };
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
        macroPlayer = new MacroPlayer(() -> now, comboWatcher, hintManager,
                keyboardManager, keyboard,
                new KeyRedactor(KeyRedaction.NONE), configuration.activeKeyboardLayout());
        keyboardManager.setMacroPlayer(macroPlayer);
        keyboardManager.update(0);
    }

    private boolean press(String keyName) {
        return keyboardManager.keyEvent(new KeyEvent.PressKeyEvent(now, Key.ofName(keyName)));
    }

    private boolean release(String keyName) {
        return keyboardManager.keyEvent(new KeyEvent.ReleaseKeyEvent(now, Key.ofName(keyName)));
    }

    @Test
    void shiftIsPassedThroughWithoutRegurgitatingTheKeyBeforeIt() {
        load("idle-mode.press.middle=+a +questionmark");
        assertTrue(press("a"));
        assertFalse(press("leftshift"));
        assertEquals(List.of(), sentMoves);
        assertTrue(press("/"));
        assertEquals(List.of(new Command.PressMiddle()), ranCommands);
    }

    @Test
    void shiftAloneIsNotAnUnhandledKey() {
        load("idle-mode.press.middle=+questionmark");
        press("leftshift");
        assertFalse(keyboardManager.pressingUnhandledKeyInCurrentMode());
    }

    @Test
    void theKeyAloneIsAnUnhandledKeyForAPrecondition() {
        load("idle-mode.press.middle=_{questionmark} +b");
        press("/");
        assertTrue(keyboardManager.pressingUnhandledKeyInCurrentMode());
    }

    /** On the macOS layout U.S., Shift+Option+2 types €. */
    @Test
    void aComboOnACharacterTypedWithShiftAndAltgrCompletesOnTheKeyPressedWithBoth() {
        load("forced-active-keyboard-layout=en-t-k0-osx", "idle-mode.press.middle=+€");
        press("leftshift");
        press("leftalt");
        assertTrue(press("2"));
        assertEquals(List.of(new Command.PressMiddle()), ranCommands);
    }

    @Test
    void aKeyPressedWithShiftAndAltgrIsTheCharacterForAPrecondition() {
        load("forced-active-keyboard-layout=en-t-k0-osx", "idle-mode.press.middle=_{€} +b");
        press("leftshift");
        press("leftalt");
        press("2");
        press("b");
        assertEquals(List.of(new Command.PressMiddle()), ranCommands);
    }

    @Test
    void theCharacterIsNotAnUnhandledKeyForAPrecondition() {
        load("idle-mode.press.middle=_{questionmark} +b");
        press("leftshift");
        press("/");
        assertFalse(keyboardManager.pressingUnhandledKeyInCurrentMode());
    }

    @Test
    void anotherKeyRegurgitatesTheKeyBeforeIt() {
        load("idle-mode.press.middle=+a +questionmark");
        press("a");
        press("b");
        assertEquals(List.of(new ResolvedKeyMacroMove(Key.ofName("a"), true,
                MacroMoveDestination.OS)), sentMoves);
    }

    /** A key event that is not eaten reaches the OS before the regurgitated keys. */
    @Test
    void aRegurgitatedKeyGoesToTheOsBeforeItsRelease() {
        load("idle-mode.press.middle=+leftwin +a");
        assertTrue(press("leftwin"));
        assertTrue(release("leftwin"));
        assertEquals("[+leftwin, -leftwin]", sentMoves.toString());
    }

    @Test
    void aMacroTypesTheCharacterWithShift() {
        load("idle-mode.macro.question=+f1 -> +questionmark -questionmark");
        assertEquals("[+leftshift, +/, -/, -leftshift]", sentMovesOfTheMacro());
    }

    @Test
    void aMacroTypesTheCharacterWithShiftAndAltgr() {
        load("forced-active-keyboard-layout=en-t-k0-osx", "idle-mode.macro.euro=+f1 -> +€ -€");
        assertEquals("[+leftshift, +rightalt, +2, -2, -rightalt, -leftshift]",
                sentMovesOfTheMacro());
    }

    /** The moves that the macro of idle-mode sends. */
    private String sentMovesOfTheMacro() {
        Macro macro = modeMap.get(Mode.IDLE_MODE_NAME)
                             .comboMap()
                             .commandsByCombo()
                             .values()
                             .stream()
                             .flatMap(List::stream)
                             .map(command -> ((Command.MacroCommand) command).macro())
                             .findFirst()
                             .orElseThrow();
        macroPlayer.submit(macro.resolve(new AliasResolution(Map.of())), null, 1);
        for (int updateIndex = 0; updateIndex < 5; updateIndex++)
            macroPlayer.update();
        return sentMoves.toString();
    }

}
