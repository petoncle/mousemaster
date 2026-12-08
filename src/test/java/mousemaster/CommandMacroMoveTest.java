package mousemaster;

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

class CommandMacroMoveTest {

    private Instant now = Instant.parse("2020-01-01T00:00:00Z");
    /** The moves sent to the OS and the commands that ran, in their order. */
    private final List<Object> timeline = new ArrayList<>();
    private KeyboardManager keyboardManager;
    private MacroPlayer macroPlayer;

    private record RanCommand(Command command, Key comboCompletingKey) {
    }

    private void load(String... lines) {
        Configuration configuration = ConfigurationParser.parse(List.of(lines),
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
        MouseManager mouseManager = new MouseManager(screenManager,
                (MouseController) Proxy.newProxyInstance(MouseController.class.getClassLoader(),
                        new Class<?>[] {MouseController.class}, (proxy, method, args) ->
                                method.getReturnType() == boolean.class ? false : null));
        Overlay overlay = (Overlay) Proxy.newProxyInstance(Overlay.class.getClassLoader(),
                new Class<?>[] {Overlay.class}, (proxy, method, args) ->
                        method.getReturnType() == boolean.class ? false : null);
        KeyRedactor keyRedactor = new KeyRedactor(KeyRedaction.NONE);
        HintManager hintManager = new HintManager(
                configuration.positionHistoryConfigurationByName(), screenManager, mouseManager,
                overlay, null, () -> new App("test.exe"), keyRedactor, null);
        CommandRunner commandRunner = new CommandRunner(mouseManager, hintManager, null) {
            @Override
            public void run(Command command, Key comboCompletingKey) {
                if (!(command instanceof Command.MacroCommand))
                    timeline.add(new RanCommand(command, comboCompletingKey));
                super.run(command, comboCompletingKey);
            }
        };
        ComboWatcher comboWatcher = new ComboWatcher(commandRunner, hintManager,
                () -> new App("test.exe"), screenManager, () -> now, unpressedPreconditionKeys,
                pressedPreconditionKeys, keyRedactor, modeMap,
                configuration.initiallySetVariables(), configuration.virtualKeys(),
                configuration.initiallyPressedVirtualKeys(),
                configuration.activeKeyboardLayout());
        KeyboardController keyboard = (KeyboardController) Proxy.newProxyInstance(
                KeyboardController.class.getClassLoader(),
                new Class<?>[] {KeyboardController.class}, (proxy, method, args) -> {
                    if (method.getName().equals("sendMovesInOrder"))
                        timeline.addAll((List<?>) args[0]);
                    return null;
                });
        keyboardManager = new KeyboardManager(comboWatcher, hintManager,
                new KeyRegurgitator(keyboard, keyRedactor), () -> now);
        macroPlayer = new MacroPlayer(() -> now, comboWatcher, keyboardManager, keyboard,
                keyRedactor, configuration.activeKeyboardLayout());
        keyboardManager.setMacroPlayer(macroPlayer);
        AnimationPlayer animationPlayer =
                new AnimationPlayer(configuration.animationConfigurationByName());
        IndicatorManager indicatorManager = new IndicatorManager(overlay, animationPlayer,
                hintManager, comboWatcher::lastActiveApp);
        comboWatcher.setModeListeners(List.of(mouseManager, hintManager, indicatorManager));
        ModeController modeController = new ModeController(modeMap, mouseManager,
                new MouseState(mouseManager), new KeyboardState(keyboardManager), hintManager,
                comboWatcher, animationPlayer);
        commandRunner.setModeController(modeController);
        commandRunner.setMacroPlayer(macroPlayer);
        commandRunner.setAnimationPlayer(animationPlayer);
        keyboardManager.setModeController(modeController);
        hintManager.setModeController(modeController);
        modeController.switchMode(Mode.IDLE_MODE_NAME);
        modeController.update(0);
        keyboardManager.runEntryCombos();
        timeline.clear();
    }

    private void press(String keyName) {
        keyboardManager.keyEvent(new KeyEvent.PressKeyEvent(now, Key.ofName(keyName)));
    }

    @Test
    void aCommandRunsInItsPlaceAmongTheKeysOfTheOutput() {
        load("idle-mode.macro.x=+a -> +b @to.other-mode -b", "other-mode.to.idle-mode=+esc");
        press("a");
        macroPlayer.update(0.01);
        assertEquals(List.of(
                new ResolvedKeyMacroMove(Key.ofName("b"), true, MacroMoveDestination.OS),
                new RanCommand(new Command.SwitchMode("other-mode"), Key.ofName("a")),
                new ResolvedKeyMacroMove(Key.ofName("b"), false, MacroMoveDestination.OS)),
                timeline);
    }

    /** b is pressed while the macro waits. */
    @Test
    void aCommandThatReadsTheKeyGetsTheKeyThatCompletedTheComboOfTheMacro() {
        load("idle-mode.macro.x=+a -> wait-50 @select");
        press("a");
        press("b");
        for (int updateIndex = 0; updateIndex < 3; updateIndex++)
            macroPlayer.update(0.06);
        assertEquals(List.of(new RanCommand(new Command.SelectHintKey(), Key.ofName("a"))),
                timeline);
    }

    /** The combo of other-mode completes on the a typed in idle-mode. */
    @Test
    void aCommandThatReadsTheKeyGetsTheKeyOfAComboThatCompletesAfterAModeSwitch() {
        load("idle-mode.to.other-mode=+a wait-50", "other-mode.macro.x=+a -> @select");
        press("a");
        now = now.plusMillis(60);
        keyboardManager.update(0.06);
        macroPlayer.update(0.01);
        assertEquals(List.of(
                new RanCommand(new Command.SwitchMode("other-mode"), Key.ofName("a")),
                new RanCommand(new Command.SelectHintKey(), Key.ofName("a"))), timeline);
    }

    /** The macro of a still waits for 100 ms when the macro of x runs. */
    @Test
    void aMacroThatSendsNothingToTheOsDoesNotWaitForAMacroThatTypes() {
        load("idle-mode.macro.t=+a -> +b wait-100 -b", "idle-mode.macro.x=+x -> @select");
        press("a");
        press("x");
        macroPlayer.update(0.01);
        macroPlayer.update(0.01);
        assertTrue(timeline.contains(
                new RanCommand(new Command.SelectHintKey(), Key.ofName("x"))), timeline.toString());
    }

    /** The part after wait-0 plays in the same update. */
    @Test
    void aMacroThatBreakMacroStopsPlaysNoMoveAfterItsNextWait() {
        load("idle-mode.macro.x=+a -> @break-macro wait-0 @to.other-mode",
                "other-mode.to.idle-mode=+esc");
        press("a");
        macroPlayer.update(0.01);
        assertEquals(List.of(new RanCommand(new Command.BreakMacro(), Key.ofName("a"))),
                timeline);
    }

    @Test
    void anAtSignAloneIsATapOfTheKeyThatTypesIt() {
        Configuration configuration =
                ConfigurationParser.parse(List.of("idle-mode.macro.x=+a -> @"),
                        KeyboardLayout.keyboardLayoutByShortName.get("us-qwerty"));
        Macro macro = configuration.modeMap()
                                   .get(Mode.IDLE_MODE_NAME)
                                   .comboMap()
                                   .commandsByCombo()
                                   .values()
                                   .stream()
                                   .flatMap(List::stream)
                                   .map(command -> ((Command.MacroCommand) command).macro())
                                   .findFirst()
                                   .orElseThrow();
        assertEquals("#@ ~@ PT0S", macro.output().toString());
    }

    @Test
    void aCommandOfAMacroIsCheckedAsTheCommandOfAProperty() {
        for (String output : List.of("@nope", "@nudge", "@nudge.nowhere",
                "@to.missing-mode"))
            assertThrows(IllegalArgumentException.class, () -> ConfigurationParser.parse(
                    List.of("idle-mode.macro.x=+a -> " + output),
                    KeyboardLayout.keyboardLayoutByShortName.get("us-qwerty")), output);
    }

}
