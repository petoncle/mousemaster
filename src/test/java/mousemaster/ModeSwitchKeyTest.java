package mousemaster;

import mousemaster.animation.AnimationPlayer;
import mousemaster.combo.Combo;
import mousemaster.combo.ComboWatcher;
import mousemaster.command.Command;
import mousemaster.command.CommandRunner;
import mousemaster.configuration.Configuration;
import mousemaster.configuration.ConfigurationParser;
import mousemaster.hint.HintManager;
import mousemaster.indicator.IndicatorManager;
import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyEvent;
import mousemaster.keyboard.KeyEventClock;
import mousemaster.keyboard.KeyRedaction;
import mousemaster.keyboard.KeyRedactor;
import mousemaster.keyboard.KeyRegurgitator;
import mousemaster.keyboard.KeyRepeat;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.keyboard.KeyboardManager;
import mousemaster.keyboard.KeyboardState;
import mousemaster.macro.MacroPlayer;
import mousemaster.mode.Mode;
import mousemaster.mode.ModeController;
import mousemaster.mode.ModeMap;
import mousemaster.mouse.MouseManager;
import mousemaster.mouse.MouseState;
import mousemaster.platform.App;
import mousemaster.platform.KeyboardController;
import mousemaster.platform.MouseController;
import mousemaster.platform.Overlay;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;
import mousemaster.screen.ScreenManager;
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
    /** Whether each draw of the indicator shows it. */
    private final List<Boolean> drawnEnabled = new ArrayList<>();
    private KeyboardManager keyboardManager;
    private ModeController modeController;

    private void load(String... lines) {
        List<String> allLines = new ArrayList<>(List.of(lines));
        allLines.add("idle-mode.stop.commands=none");
        Configuration configuration = ConfigurationParser.parse(allLines,
                KeyboardLayout.keyboardLayoutByShortName.get("us-qwerty"));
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
        ScreenManager screenManager = new ScreenManager(
                () -> Set.of(new Screen(new Rectangle(0, 0, 1920, 1080), 96, 1)));
        MouseController mouseController = (MouseController) Proxy.newProxyInstance(
                MouseController.class.getClassLoader(), new Class<?>[] {MouseController.class},
                (proxy, method, args) -> method.getReturnType() == boolean.class ? false : null);
        MouseManager mouseManager = new MouseManager(screenManager, mouseController, () -> now);
        Overlay overlay = (Overlay) Proxy.newProxyInstance(Overlay.class.getClassLoader(),
                new Class<?>[] {Overlay.class}, (proxy, method, args) -> {
                    if (method.getName().equals("setIndicator"))
                        drawnEnabled.add(true);
                    else if (method.getName().equals("hideIndicator"))
                        drawnEnabled.add(false);
                    return method.getReturnType() == boolean.class ? false : null;
                });
        KeyRedactor keyRedactor = new KeyRedactor(KeyRedaction.NONE);
        HintManager hintManager = new HintManager(
                configuration.positionHistoryConfigurationByName(),
                configuration.fieldHistoryConfigurationByName(),
                configuration.registerConfigurationByName(), configuration.patternConfigurationByName(),
                screenManager, mouseManager, overlay, null,
                () -> new App("test.exe"), keyRedactor, null, Instant::now);
        CommandRunner commandRunner = new CommandRunner(mouseManager, hintManager, null) {
            @Override
            public void run(Command command, KeyEvent comboCompletingKeyEvent, int multiplier) {
                ranCommands.add(command);
                super.run(command, comboCompletingKeyEvent, multiplier);
            }
        };
        KeyboardController keyboard = (KeyboardController) Proxy.newProxyInstance(
                KeyboardController.class.getClassLoader(),
                new Class<?>[] {KeyboardController.class}, (proxy, method, args) ->
                        method.getReturnType() == boolean.class ? false : null);
        ComboWatcher comboWatcher = new ComboWatcher(commandRunner, hintManager,
                () -> new App("test.exe"), keyboard, mouseController, screenManager,
                new KeyEventClock(() -> now),
                unpressedPreconditionKeys,
                pressedPreconditionKeys, keyRedactor, modeMap,
                configuration.initiallySetVariables(), configuration.virtualKeys(),
                configuration.initiallyPressedVirtualKeys(),
                configuration.activeKeyboardLayout());
        keyboardManager = new KeyboardManager(comboWatcher, hintManager,
                new KeyRegurgitator(keyboard, keyRedactor, true),
                new KeyRepeat(comboWatcher, commandRunner, hintManager, keyboard, () -> now),
                new IdleMemoryReleaser(() -> now, null), new KeyEventClock(() -> now));
        MacroPlayer macroPlayer = new MacroPlayer(() -> now, comboWatcher, hintManager,
                keyboardManager,
                keyboard, keyRedactor, configuration.activeKeyboardLayout());
        keyboardManager.setMacroPlayer(macroPlayer);
        AnimationPlayer animationPlayer =
                new AnimationPlayer(configuration.animationConfigurationByName());
        IndicatorManager indicatorManager = new IndicatorManager(overlay, animationPlayer,
                hintManager, comboWatcher::lastActiveApp, comboWatcher::multiplier, () -> null,
                () -> null, () -> 0);
        comboWatcher.setModeListeners(List.of(mouseManager, hintManager, indicatorManager));
        comboWatcher.setComboListeners(List.of(indicatorManager));
        modeController = new ModeController(modeMap, mouseManager,
                new MouseState(mouseManager), new KeyboardState(keyboardManager), hintManager,
                comboWatcher, animationPlayer);
        commandRunner.setModeController(modeController);
        commandRunner.setMacroPlayer(macroPlayer);
        commandRunner.setAnimationPlayer(animationPlayer);
        keyboardManager.setModeController(modeController);
        hintManager.setModeController(modeController);
        mouseManager.mouseMoved(100, 100);
        hintManager.mouseMoved(100, 100);
        modeController.switchMode(Mode.IDLE_MODE_NAME);
        modeController.update(0);
        keyboardManager.runEntryCombos();
        ranCommands.clear();
        drawnEnabled.clear();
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

    /** The order of Mousemaster.run: the mode controller switches on an unhandled key. */
    private void tick() {
        keyboardManager.switchModeAfterUnhandledKey();
        keyboardManager.runEntryCombos();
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
    void theModeThatAnIsenteringmodeComboSwitchesToRunsItsOwn() {
        load("idle-mode.to.other-mode=+f8", "other-mode.to.third-mode=+isenteringmode",
                "other-mode.press.left=+isleavingmode",
                "third-mode.press.right=+isenteringmode");
        press("f8");
        assertEquals(List.of(new Command.SwitchMode("other-mode"),
                new Command.SwitchMode("third-mode"), new Command.PressLeft(),
                new Command.PressRight()), ranCommands);
    }

    @Test
    void aModeThatEndsWhenItStartsIsNotDrawn() {
        load("idle-mode.to.other-mode=+f8", "other-mode.to.third-mode=+isenteringmode",
                "virtual-key.started=released",
                "other-mode.macro.start=+isenteringmode -> #started",
                "other-mode.indicator.enabled=true", "third-mode.indicator.enabled=true",
                "third-mode.indicator.size=20");
        tap("f8");
        assertEquals(List.of(true), drawnEnabled);
    }

    @Test
    void twoModesThatSwitchToEachOtherWhenTheyStartDoNotBlockTheKeys() {
        load("idle-mode.to.other-mode=+f8", "other-mode.to.third-mode=+isenteringmode",
                "third-mode.to.other-mode=+isenteringmode",
                "other-mode.press.left=+a", "third-mode.press.left=+a");
        tap("f8");
        tap("a");
        assertTrue(ranCommands.contains(new Command.PressLeft()));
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
        load(toOtherMode, otherModeCombos, "idle-mode.stop.combos=+isleavingmode");
        tap("f8");
        assertEquals(List.of(new Command.SwitchMode("other-mode"),
                new Command.StopCombos()), ranCommands);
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

    /** b, unhandled in other-mode, is still held when idle-mode starts, as after #{*}. */
    @Test
    void aKeyHeldAtTheSwitchCountsInThePreconditionOnlyIfItIsNamed() {
        load("virtual-key.indicating=pressed", "idle-mode.to.other-mode=+f8",
                "idle-mode.press.middle=_{b} +c",
                "other-mode.mode-after-unhandled-key-press=idle-mode",
                "idle-mode.press.left=_{indicating} +isenteringmode");
        tap("f8");
        ranCommands.clear();
        press("b");
        tick();
        assertTrue(ranCommands.contains(new Command.PressLeft()));
    }

    /** The position history is empty in the mode left. The mode entered saves the position
     *  into it when it starts. */
    @Test
    void theCombosOfASwitchSeeTheBuiltInKeysOfTheirMode() {
        load("idle-mode.to.saved-mode=+f8", "idle-mode.save.position-history=+f1",
                "saved-mode.overlay.type=position-history",
                "saved-mode.overlay.selection-keys=a b c d",
                "idle-mode.press.right=_{ispositionhistoryempty} +isleavingmode",
                "saved-mode.press.middle=^{ispositionhistoryempty} +isenteringmode");
        tap("f8");
        assertEquals(List.of(new Command.SwitchMode("saved-mode"), new Command.PressRight(),
                new Command.PressMiddle()), ranCommands);
    }

    @Test
    void theFirstDrawOfAModeSeesItsBuiltInKeys() {
        load("idle-mode.to.saved-mode=+f8", "idle-mode.save.position-history=+f1",
                "saved-mode.overlay.type=position-history",
                "saved-mode.overlay.selection-keys=a b c d",
                "saved-mode.indicator.enabled=true | _{ispositionhistoryempty} -> false");
        tap("f8");
        assertEquals(List.of(true), drawnEnabled);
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
