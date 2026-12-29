package mousemaster.macro;

import mousemaster.IdleMemoryReleaser;
import mousemaster.animation.AnimationPlayer;
import mousemaster.combo.Combo;
import mousemaster.combo.ComboWatcher;
import mousemaster.command.Command;
import mousemaster.command.CommandRunner;
import mousemaster.configuration.Configuration;
import mousemaster.configuration.ConfigurationParser;
import mousemaster.hint.HintManager;
import mousemaster.indicator.IndicatorManager;
import mousemaster.keyboard.BuiltInVirtualKey;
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
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CommandMacroMoveTest {

    private Instant now = Instant.parse("2020-01-01T00:00:00Z");
    /** The moves sent to the OS and the commands that ran, in their order. */
    private final List<Object> timeline = new ArrayList<>();
    private KeyboardManager keyboardManager;
    private boolean hintMeshBuildRunning;
    private boolean keyEventsForOsPending;
    private boolean pressTooRecent;
    private boolean buttonPressing;
    private MacroPlayer macroPlayer;
    private ComboWatcher comboWatcher;
    private HintManager hintManager;

    private record RanCommand(Command command, Key comboCompletingKey) {
    }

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
        MouseController mouse = (MouseController) Proxy.newProxyInstance(
                MouseController.class.getClassLoader(), new Class<?>[] {MouseController.class},
                (proxy, method, args) -> {
                    if (method.getName().matches("press(Left|Middle|Right)"))
                        buttonPressing = true;
                    else if (method.getName().matches("release(Left|Middle|Right)"))
                        buttonPressing = false;
                    else if (method.getName().equals("buttonPressedTooRecently"))
                        return pressTooRecent && buttonPressing;
                    return method.getReturnType() == boolean.class ? false : null;
                });
        MouseManager mouseManager = new MouseManager(screenManager, mouse, () -> now);
        Overlay overlay = (Overlay) Proxy.newProxyInstance(Overlay.class.getClassLoader(),
                new Class<?>[] {Overlay.class}, (proxy, method, args) -> {
                    if (method.getName().equals("hintMeshBuildRunning"))
                        return hintMeshBuildRunning;
                    return method.getReturnType() == boolean.class ? false : null;
                });
        KeyRedactor keyRedactor = new KeyRedactor(KeyRedaction.NONE);
        AnimationPlayer animationPlayer =
                new AnimationPlayer(configuration.animationConfigurationByName());
        hintManager = new HintManager(
                configuration.positionHistoryConfigurationByName(),
                configuration.fieldHistoryConfigurationByName(),
                configuration.registerConfigurationByName(), configuration.patternConfigurationByName(),
                screenManager, mouseManager, overlay, null, () -> new App("test.exe"),
                keyRedactor, null, Instant::now);
        CommandRunner commandRunner = new CommandRunner(mouseManager, hintManager, null) {
            @Override
            public void run(Command command, KeyEvent comboCompletingKeyEvent, int multiplier) {
                if (!(command instanceof Command.MacroCommand))
                    timeline.add(new RanCommand(command, comboCompletingKeyEvent.key()));
                super.run(command, comboCompletingKeyEvent, multiplier);
            }
        };
        KeyboardController keyboard = (KeyboardController) Proxy.newProxyInstance(
                KeyboardController.class.getClassLoader(),
                new Class<?>[] {KeyboardController.class}, (proxy, method, args) -> {
                    if (method.getName().equals("sendMovesInOrder"))
                        timeline.addAll((List<?>) args[0]);
                    if (method.getName().equals("keyEventsForOsPending"))
                        return keyEventsForOsPending;
                    return null;
                });
        comboWatcher = new ComboWatcher(commandRunner, hintManager,
                () -> new App("test.exe"), keyboard, mouse, screenManager,
                new KeyEventClock(() -> now), unpressedPreconditionKeys, pressedPreconditionKeys,
                keyRedactor, modeMap,
                configuration.initiallySetVariables(), configuration.virtualKeys(),
                configuration.initiallyPressedVirtualKeys(),
                configuration.activeKeyboardLayout());
        keyboardManager = new KeyboardManager(comboWatcher, hintManager,
                new KeyRegurgitator(keyboard, keyRedactor, true),
                new KeyRepeat(comboWatcher, commandRunner, hintManager, keyboard, () -> now),
                new IdleMemoryReleaser(() -> now, null), new KeyEventClock(() -> now));
        macroPlayer = new MacroPlayer(() -> now, comboWatcher, hintManager,
                keyboardManager, keyboard,
                keyRedactor, configuration.activeKeyboardLayout());
        keyboardManager.setMacroPlayer(macroPlayer);
        IndicatorManager indicatorManager = new IndicatorManager(overlay, animationPlayer,
                hintManager, comboWatcher::lastActiveApp, comboWatcher::multiplier, () -> null,
                () -> null, () -> 0);
        comboWatcher.setModeListeners(List.of(mouseManager, hintManager, indicatorManager));
        comboWatcher.setComboListeners(List.of(indicatorManager));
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

    private void release(String keyName) {
        keyboardManager.keyEvent(new KeyEvent.ReleaseKeyEvent(now, Key.ofName(keyName)));
    }

    /** The order of the loop of mousemaster. */
    private void update(double delta) {
        now = now.plusNanos((long) (delta * 1e9));
        macroPlayer.update();
        keyboardManager.update(delta);
    }

    /** The combo Ctrl+Alt+Q eats Ctrl, and P clicks: the OS gets Ctrl back before the click. */
    @Test
    void theEatenKeysThatAKeyDoesNotUseReachTheOsBeforeItsCommandsRun() {
        load("idle-mode.press.middle=+leftctrl +leftalt +q",
                "idle-mode.press.right=_{leftctrl} +p");
        press("leftctrl");
        press("p");
        assertEquals(List.of(
                new ResolvedKeyMacroMove(Key.ofName("leftctrl"), true, MacroMoveDestination.OS),
                new RanCommand(new Command.PressRight(), Key.ofName("p"))), timeline);
    }

    /** The combo Alt+C eats Alt, and Tab is part of no combo: the macro sends Alt then Tab to
     *  the OS. */
    @Test
    void aMacroSendsTheUnhandledKeyOfItsCombo() {
        load("idle-mode.press.middle=+leftalt +c",
                "idle-mode.macro.pressleftalt=_{leftalt} +unhandledkey -> +leftalt +unhandledkey");
        press("leftalt");
        press("c");
        press("tab");
        update(0.01);
        assertEquals(List.of(new RanCommand(new Command.PressMiddle(), Key.ofName("c")),
                new ResolvedKeyMacroMove(Key.ofName("leftalt"), true, MacroMoveDestination.OS),
                new ResolvedKeyMacroMove(Key.ofName("tab"), true, MacroMoveDestination.OS)),
                timeline);
    }

    /** The combo eats A, and B after it is unhandledkey: the OS does not get A back. */
    @Test
    void anUnhandledKeyFollowsAKeyOfItsCombo() {
        load("idle-mode.press.middle=+a +unhandledkey");
        press("a");
        press("b");
        assertEquals(List.of(new RanCommand(new Command.PressMiddle(), Key.ofName("b"))),
                timeline);
    }

    /** The combo Ctrl+P+Q eats Ctrl, and the release of P clicks: the OS gets Ctrl back before the
     *  click. */
    @Test
    void theEatenKeysThatAReleaseDoesNotUseReachTheOsBeforeItsCommandsRun() {
        load("idle-mode.press.middle=+leftctrl +p +q", "idle-mode.press.right=+p -p");
        press("leftctrl");
        press("p");
        release("p");
        assertEquals(List.of(
                new ResolvedKeyMacroMove(Key.ofName("leftctrl"), true, MacroMoveDestination.OS),
                new RanCommand(new Command.PressRight(), Key.ofName("p"))), timeline);
    }

    /**
     * The combo Ctrl+P+Q, whose P must last less than 200 ms, eats Ctrl. A hold of P clicks
     * after 250 ms: the OS gets Ctrl back before the click.
     */
    @Test
    void theEatenKeysOfTheCombosThatExpireReachTheOsBeforeTheCommandsOfTheUpdate() {
        load("idle-mode.press.middle=+leftctrl +p-0-200 +q", "idle-mode.press.right=+p-250");
        press("leftctrl");
        press("p");
        update(0.3);
        assertEquals(List.of(
                new ResolvedKeyMacroMove(Key.ofName("leftctrl"), true, MacroMoveDestination.OS),
                new RanCommand(new Command.PressRight(), Key.ofName("p"))), timeline);
    }

    /** The combos of Ctrl do not see a built-in key: Ctrl stays eaten. */
    @Test
    void aBuiltInKeyRegurgitatesNoEatenKey() {
        load("idle-mode.press.middle=+leftctrl +leftalt +q", "idle-mode.press.right=+isidling");
        press("leftctrl");
        comboWatcher.setVirtualKeyPressed(BuiltInVirtualKey.IS_IDLING, true);
        assertEquals(List.of(new RanCommand(new Command.PressRight(), BuiltInVirtualKey.IS_IDLING)),
                timeline);
    }

    /** As from the keyboard: no combo of idle-mode eats a. */
    @Test
    void aKeyOfTheOutputThatNoComboEatsReachesTheOs() {
        load("idle-mode.macro.x=+f1 -> a");
        press("f1");
        assertEquals(osMoves("+a -a"), timeline);
    }

    @Test
    void aKeyOfTheOutputThatAComboEatsDoesNotReachTheOs() {
        load("idle-mode.macro.x=+f1 -> c", "idle-mode.to.other-mode=+c",
                "other-mode.to.idle-mode=+esc");
        press("f1");
        assertEquals(List.of(new RanCommand(new Command.SwitchMode("other-mode"), Key.ofName("c"))),
                timeline);
    }

    /** The combo F1+B eats F1 and B, and its macro types a: the OS gets a, and never F1. */
    @Test
    void aKeyOfTheOutputRegurgitatesNoEatenKeyOfTheCombo() {
        load("idle-mode.macro.x=+f1 +b -> a");
        press("f1");
        press("b");
        assertEquals(osMoves("+a -a"), timeline);
    }

    /** As from the keyboard: the release of a ends its press before the macro presses a. */
    @Test
    void aKeyOfTheOutputWhoseReleaseEndedTheComboReachesTheOs() {
        load("idle-mode.macro.x=+f1 +a -a -> a");
        press("f1");
        press("a");
        release("a");
        assertEquals(osMoves("+a -a"), timeline);
    }

    /** As a key of the keyboard: a key of the output sees the button that the press before
     *  it pressed. */
    @Test
    void aKeyOfTheOutputSeesTheBuiltInKeysThatTheMovesBeforeItChanged() {
        load("idle-mode.macro.x=+f1 -> @press.left a",
                "idle-mode.release.left=_{ismousepressed} +a");
        press("f1");
        assertEquals(List.of(new RanCommand(new Command.PressLeft(), Key.ofName("f1")),
                new RanCommand(new Command.ReleaseLeft(), Key.ofName("a"))), timeline);
    }

    @Test
    void stopMacrosGivesTheOsTheReleaseOfAKeyThatTheOutputGaveIt() {
        load("idle-mode.macro.x=+f1 -> #a wait-1000 ~a");
        press("f1");
        macroPlayer.stopMacros();
        assertEquals(osMoves("+a -a"), timeline);
    }

    @Test
    void aMacroWhoseOwnKeyRunsStopMacrosPlaysNoMoreMove() {
        load("idle-mode.macro.x=+f6 -> f7 +leftshift wait-100 -leftshift",
                "idle-mode.stop.macros=+f7");
        press("f6");
        update(0.01);
        update(0.2);
        assertEquals(List.of(new RanCommand(new Command.StopMacros(), Key.ofName("f7"))),
                timeline);
    }

    /** As theKeysThatComeDuringAHintBuildRunAfterItInTheirOrder, with the key of a macro. */
    @Test
    void aKeyOfTheOutputWaitsForTheHintBuild() {
        load("idle-mode.macro.x=+f1 -> wait-10 c", "idle-mode.to.other-mode=+c",
                "other-mode.to.idle-mode=+esc");
        press("f1");
        hintMeshBuildRunning = true;
        update(0.02);
        update(0.02);
        assertEquals(List.of(), timeline);
        hintMeshBuildRunning = false;
        update(0.02);
        assertEquals(List.of(new RanCommand(new Command.SwitchMode("other-mode"), Key.ofName("c"))),
                timeline);
    }

    @Test
    void aVirtualKeyOfTheOutputDoesNotWaitForTheHintBuild() {
        load("virtual-keys=flag", "idle-mode.macro.x=+f1 -> wait-10 flag",
                "idle-mode.to.other-mode=+flag", "other-mode.to.idle-mode=+esc");
        press("f1");
        hintMeshBuildRunning = true;
        update(0.02);
        update(0.02);
        assertEquals(
                List.of(new RanCommand(new Command.SwitchMode("other-mode"), new Key("flag", null, null))),
                timeline);
    }

    /** f8 needs f7 released. */
    @Test
    void aKeyOfTheOutputThatStopsItsMacroIsReleased() {
        load("idle-mode.macro.x=+f1 -> f7 wait-100", "idle-mode.stop.macros=+f7",
                "idle-mode.to.other-mode=^{f7} +f8", "other-mode.to.idle-mode=+esc");
        press("f1");
        press("f8");
        assertEquals(List.of(new RanCommand(new Command.StopMacros(), Key.ofName("f7")),
                new RanCommand(new Command.SwitchMode("other-mode"), Key.ofName("f8"))),
                timeline);
    }

    @Test
    void aMouseCommandAndAScanWaitForTheKeysThatTheOsHasNotGot() {
        load("idle-mode.macro.clickandscan=+a -> +b -b @to.other-mode @press.left @scan",
                "other-mode.to.idle-mode=+esc");
        keyEventsForOsPending = true;
        press("a");
        macroPlayer.update();
        List<Object> movesAndModeSwitch = List.of(
                new ResolvedKeyMacroMove(Key.ofName("b"), true, MacroMoveDestination.OS),
                new ResolvedKeyMacroMove(Key.ofName("b"), false, MacroMoveDestination.OS),
                new RanCommand(new Command.SwitchMode("other-mode"), Key.ofName("a")));
        assertEquals(movesAndModeSwitch, timeline);
        keyEventsForOsPending = false;
        macroPlayer.update();
        List<Object> allMoves = new ArrayList<>(movesAndModeSwitch);
        allMoves.add(new RanCommand(new Command.PressLeft(), Key.ofName("a")));
        allMoves.add(new RanCommand(new Command.Scan(), Key.ofName("a")));
        assertEquals(allMoves, timeline);
        load("idle-mode.macro.typeandscan=+a -> +b -b @scan");
        keyEventsForOsPending = true;
        press("a");
        macroPlayer.update();
        assertEquals(movesAndModeSwitch.subList(0, 2), timeline);
    }

    /** Key c, pressed while the click of key a waits, switches the mode after the click. */
    @Test
    void aMouseCommandAndAScanOfAComboWaitForTheKeysThatTheOsHasNotGot() {
        load("idle-mode.press.left=+a", "idle-mode.scan=+b", "idle-mode.to.other-mode=+c",
                "other-mode.to.idle-mode=+esc");
        keyEventsForOsPending = true;
        press("b");
        update(0.016);
        assertEquals(List.of(), timeline);
        keyEventsForOsPending = false;
        update(0.016);
        assertEquals(List.of(new RanCommand(new Command.Scan(), Key.ofName("b"))), timeline);
        release("b");
        timeline.clear();
        keyEventsForOsPending = true;
        press("a");
        press("c");
        update(0.016);
        assertEquals(List.of(), timeline);
        keyEventsForOsPending = false;
        update(0.016);
        update(0.016);
        assertEquals(List.of(new RanCommand(new Command.PressLeft(), Key.ofName("a")),
                new RanCommand(new Command.SwitchMode("other-mode"), Key.ofName("c"))), timeline);
        release("a");
        release("c");
        press("esc");
        release("esc");
        timeline.clear();
        keyEventsForOsPending = true;
        press("c");
        assertEquals(List.of(new RanCommand(new Command.SwitchMode("other-mode"), Key.ofName("c"))),
                timeline);
    }

    /** A press of the right button releases the left one first. */
    @Test
    void aReleaseAndStopCommandsWaitWhileTheButtonWasPressedTooRecently() {
        load("idle-mode.press.left=+a", "idle-mode.release.left=-a", "idle-mode.press.right=+r",
                "idle-mode.macro.click=+b -> @press.left @release.left",
                "idle-mode.to.other-mode=+c", "other-mode.stop.commands=+s",
                "other-mode.to.idle-mode=+esc");
        pressTooRecent = true;
        press("a");
        release("a");
        assertEquals(List.of(new RanCommand(new Command.PressLeft(), Key.ofName("a"))), timeline);
        pressTooRecent = false;
        update(0.016);
        assertEquals(List.of(new RanCommand(new Command.PressLeft(), Key.ofName("a")),
                new RanCommand(new Command.ReleaseLeft(), Key.ofName("a"))), timeline);
        timeline.clear();
        pressTooRecent = true;
        press("b");
        macroPlayer.update();
        assertEquals(List.of(new RanCommand(new Command.PressLeft(), Key.ofName("b"))), timeline);
        pressTooRecent = false;
        macroPlayer.update();
        assertEquals(List.of(new RanCommand(new Command.PressLeft(), Key.ofName("b")),
                new RanCommand(new Command.ReleaseLeft(), Key.ofName("b"))), timeline);
        release("b");
        timeline.clear();
        pressTooRecent = true;
        press("a");
        press("r");
        assertEquals(List.of(new RanCommand(new Command.PressLeft(), Key.ofName("a"))), timeline);
        pressTooRecent = false;
        update(0.016);
        assertEquals(List.of(new RanCommand(new Command.PressLeft(), Key.ofName("a")),
                new RanCommand(new Command.PressRight(), Key.ofName("r"))), timeline);
        release("r");
        release("a");
        timeline.clear();
        pressTooRecent = true;
        press("c");
        assertEquals(List.of(new RanCommand(new Command.SwitchMode("other-mode"), Key.ofName("c"))),
                timeline);
        timeline.clear();
        press("s");
        update(0.016);
        assertEquals(List.of(), timeline);
        pressTooRecent = false;
        update(0.016);
        assertEquals(List.of(new RanCommand(new Command.StopCommands(), Key.ofName("s"))),
                timeline);
    }

    @Test
    void aCommandRunsInItsPlaceAmongTheKeysOfTheOutput() {
        load("idle-mode.macro.x=+a -> +b @to.other-mode -b", "other-mode.to.idle-mode=+esc");
        press("a");
        assertEquals(List.of(
                new ResolvedKeyMacroMove(Key.ofName("b"), true, MacroMoveDestination.OS),
                new RanCommand(new Command.SwitchMode("other-mode"), Key.ofName("a"))),
                timeline);
        macroPlayer.update();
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
        for (int updateIndex = 0; updateIndex < 3; updateIndex++) {
            now = now.plusMillis(60);
            macroPlayer.update();
        }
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
        macroPlayer.update();
        assertEquals(List.of(
                new RanCommand(new Command.SwitchMode("other-mode"), Key.ofName("a")),
                new RanCommand(new Command.SelectHintKey(), Key.ofName("a"))), timeline);
    }

    /** idle-mode reads no text, so the wheel fails. */
    @Test
    void aMacroStopsAtACommandThatFailsAndReleasesTheKeysThatItPressed() {
        load("idle-mode.macro.x=+a -> +b @wheel-to.viewport-top +c -c -b");
        press("a");
        macroPlayer.update();
        assertEquals(List.of(
                new ResolvedKeyMacroMove(Key.ofName("b"), true, MacroMoveDestination.OS),
                new RanCommand(new Command.WheelToViewportTop(), Key.ofName("a")),
                new ResolvedKeyMacroMove(Key.ofName("b"), false, MacroMoveDestination.OS)),
                timeline);
    }

    /** z waits for the c of the macro, and the wheel stops the macro: z goes to the OS after
     *  the release of b. */
    @Test
    void aKeyThatWaitsForAMacroThatAMoveStopsReachesTheOs() {
        load("idle-mode.macro.x=+a -> +b wait-10 @wheel-to.viewport-top +c -c -b");
        press("a");
        press("z");
        for (int updateIndex = 0; updateIndex < 3; updateIndex++)
            update(0.06);
        assertEquals(List.of(
                new ResolvedKeyMacroMove(Key.ofName("b"), true, MacroMoveDestination.OS),
                new RanCommand(new Command.WheelToViewportTop(), Key.ofName("a")),
                new ResolvedKeyMacroMove(Key.ofName("b"), false, MacroMoveDestination.OS),
                new ResolvedKeyMacroMove(Key.ofName("z"), true, MacroMoveDestination.OS)),
                timeline);
    }

    /** Both waits end in the second update. The release of held completes the switch to
     *  third-mode. */
    @Test
    void aMacroThatStopsPlaysNothingAfterItsNextWaitAndReleasesTheKeysThatItPressedInMousemaster() {
        load("virtual-key.held=released",
                "idle-mode.macro.x=+a -> wait-10 #held @wheel-to.viewport-top @to.other-mode " +
                "wait-10 @to.other-mode",
                "idle-mode.to.third-mode=+held -held", "other-mode.to.idle-mode=+esc",
                "third-mode.to.idle-mode=+esc");
        press("a");
        for (int updateIndex = 0; updateIndex < 3; updateIndex++) {
            now = now.plusMillis(60);
            macroPlayer.update();
        }
        assertEquals(List.of(new Command.WheelToViewportTop(), new Command.SwitchMode("third-mode")),
                timeline.stream().map(ran -> ((RanCommand) ran).command()).toList());
    }

    /** The wheel of the combo fails 50 ms before the macro moves the mouse. */
    @Test
    void aCommandThatFailedBeforeTheCommandOfAMacroDoesNotStopTheMacro() {
        load("idle-mode.wheel-to.viewport-top=+a",
                "idle-mode.macro.x=+a -> wait-50 @move-to.target +b");
        press("a");
        for (int updateIndex = 0; updateIndex < 3; updateIndex++) {
            now = now.plusMillis(60);
            macroPlayer.update();
        }
        assertEquals(new ResolvedKeyMacroMove(Key.ofName("b"), true, MacroMoveDestination.OS),
                timeline.getLast(), timeline.toString());
        assertTrue(hintManager.commandFailed());
    }

    /** The macro of a still waits for 100 ms when the macro of x runs. */
    @Test
    void aMacroThatSendsNothingToTheOsDoesNotWaitForAMacroThatTypes() {
        load("idle-mode.macro.t=+a -> +b wait-100 -b", "idle-mode.macro.x=+x -> @select");
        press("a");
        press("x");
        macroPlayer.update();
        macroPlayer.update();
        assertTrue(timeline.contains(
                new RanCommand(new Command.SelectHintKey(), Key.ofName("x"))), timeline.toString());
    }

    /** x passes, so without the wait the OS would get it between the two texts. */
    @Test
    void aKeyDuringTheWaitOfAMacroReachesTheOsAfterTheKeysOfTheMacro() {
        load("idle-mode.macro.typing=+a -> 'ab' wait-100 'cd'");
        press("a");
        update(0.02);
        press("x");
        release("x");
        for (int updateIndex = 0; updateIndex < 10; updateIndex++)
            update(0.02);
        assertEquals(List.of(new StringMacroMove("ab"), new StringMacroMove("cd"),
                new ResolvedKeyMacroMove(Key.ofName("x"), true, MacroMoveDestination.OS),
                new ResolvedKeyMacroMove(Key.ofName("x"), false, MacroMoveDestination.OS)),
                timeline);
    }

    /** The combo of s runs during the wait: cd never comes. */
    @Test
    void stopMacrosDuringTheWaitOfAMacroStopsIt() {
        load("idle-mode.macro.typing=+a -> 'ab' wait-100 'cd'", "idle-mode.stop.macros=+s");
        press("a");
        update(0.02);
        press("s");
        for (int updateIndex = 0; updateIndex < 10; updateIndex++)
            update(0.02);
        assertEquals(List.of(new StringMacroMove("ab"),
                new RanCommand(new Command.StopMacros(), Key.ofName("s"))), timeline);
    }

    /** The macro still runs during its wait, but only presses a key of mousemaster after it. */
    @Test
    void aWaitWithNoKeysForTheOsAfterItDefersNoKey() {
        load("virtual-keys=flag", "idle-mode.macro.typing=+a -> 'ab' wait-100 #flag");
        press("a");
        update(0.02);
        assertFalse(keyboardManager.keyEvent(
                new KeyEvent.PressKeyEvent(now, Key.ofName("x"))));
    }

    /** x comes before b, so the OS gets it before the macro of b. */
    @Test
    void aKeyDuringTheWaitOfAMacroReachesTheOsBeforeTheMacroOfALaterKey() {
        load("idle-mode.macro.typing=+a -> 'ab' wait-100 'cd'",
                "idle-mode.macro.other=+b -> 'ef'");
        press("a");
        update(0.02);
        press("x");
        release("x");
        press("b");
        for (int updateIndex = 0; updateIndex < 10; updateIndex++)
            update(0.02);
        assertEquals(List.of(new StringMacroMove("ab"), new StringMacroMove("cd"),
                new ResolvedKeyMacroMove(Key.ofName("x"), true, MacroMoveDestination.OS),
                new ResolvedKeyMacroMove(Key.ofName("x"), false, MacroMoveDestination.OS),
                new StringMacroMove("ef")), timeline);
    }

    /** The Ctrl of the user reaches the OS after the macro: the second Ctrl+Z needs the Ctrl of
     *  the macro. */
    @Test
    void aModifierKeyDuringTheWaitOfAMacroDoesNotReplaceTheModifierKeyOfTheMacro() {
        load("idle-mode.macro.undo=+a -> +leftctrl +z -z -leftctrl wait-100 " +
             "+leftctrl +z -z -leftctrl");
        press("a");
        for (int updateIndex = 0; updateIndex < 4; updateIndex++)
            update(0.02);
        press("leftctrl");
        for (int updateIndex = 0; updateIndex < 20; updateIndex++)
            update(0.02);
        assertEquals(osMoves("+leftctrl +z -z -leftctrl +leftctrl +z -z -leftctrl +leftctrl"),
                timeline);
    }

    /** When the keys come all at once, Notepad on Windows 11 can do a Backspace before the
     *  Ctrl+V that comes before it. */
    @Test
    void aWaitAtTheStartOfAMacroWaitsOneTime() {
        load("idle-mode.macro.x=+a -> wait-100 +b -b");
        press("a");
        for (int updateIndex = 0; updateIndex < 9; updateIndex++)
            update(0.01);
        assertEquals(List.of(), timeline);
        update(0.02);
        assertEquals(osMoves("+b"), timeline);
    }

    @Test
    void aMacroWaitsForTheWaitThatEndsTheMacroBeforeIt() {
        load("idle-mode.macro.x=+f1 -> +a wait-200", "idle-mode.macro.y=+f2 -> +b");
        press("f1");
        press("f2");
        update(0.1);
        update(0.1);
        assertEquals(osMoves("+a"), timeline);
        update(0.1);
        update(0.1);
        assertEquals(osMoves("+a +b"), timeline);
    }

    @Test
    void aMacroSendsOneMoveToTheOsAtEachUpdate() {
        load("idle-mode.macro.paste=+a -> +leftctrl +v -v -leftctrl");
        press("a");
        assertEquals(osMoves("+leftctrl"), timeline);
        update(0.001);
        assertEquals(osMoves("+leftctrl +v"), timeline);
        update(0.001);
        update(0.001);
        assertEquals(osMoves("+leftctrl +v -v -leftctrl"), timeline);
    }

    /** y comes during the wait: Ctrl+Y would redo. */
    @Test
    void aKeyDuringTheWaitOfAMacroReachesTheOsAfterTheLastKeyOfTheNextParallel() {
        load("idle-mode.macro.paste=+a -> 'x' wait-100 +leftctrl +v -v -leftctrl");
        press("a");
        update(0.02);
        press("y");
        release("y");
        for (int updateIndex = 0; updateIndex < 20; updateIndex++)
            update(0.02);
        List<Object> expected = new ArrayList<>(List.of(new StringMacroMove("x")));
        expected.addAll(osMoves("+leftctrl +v -v -leftctrl +y -y"));
        assertEquals(expected, timeline);
    }

    /** x comes between +b and -b: its combo runs in other-mode, after the switch of the macro. */
    @Test
    void aKeyDuringTheMovesOfAParallelRunsItsCombosAfterThem() {
        load("idle-mode.macro.switch=+a -> +b -b @to.other-mode", "other-mode.to.idle-mode=+x");
        press("a");
        press("x");
        for (int updateIndex = 0; updateIndex < 3; updateIndex++)
            update(0.001);
        assertEquals(List.of(
                new ResolvedKeyMacroMove(Key.ofName("b"), true, MacroMoveDestination.OS),
                new ResolvedKeyMacroMove(Key.ofName("b"), false, MacroMoveDestination.OS),
                new RanCommand(new Command.SwitchMode("other-mode"), Key.ofName("a")),
                new RanCommand(new Command.SwitchMode("idle-mode"), Key.ofName("x"))),
                timeline);
    }

    @Test
    void aKeyBetweenTwoMovesOfAMacroReachesTheOsAfterTheLastMove() {
        load("idle-mode.macro.paste=+a -> +leftctrl +v -v -leftctrl");
        press("a");
        press("x");
        release("x");
        for (int updateIndex = 0; updateIndex < 5; updateIndex++)
            update(0.001);
        assertEquals(osMoves("+leftctrl +v -v -leftctrl +x -x"), timeline);
    }

    /** The combo of j ends during the wait, and gives j back to the OS after the macro. */
    @Test
    void aKeyThatAComboGivesBackDuringTheWaitOfAMacroReachesTheOsAfterTheKeysOfTheMacro() {
        load("idle-mode.macro.typing=+a -> 'ab' wait-100 'cd'",
                "idle-mode.macro.jk=+j-0-50 +k -> 'jk'");
        press("a");
        update(0.02);
        press("j");
        for (int updateIndex = 0; updateIndex < 10; updateIndex++)
            update(0.02);
        assertEquals(List.of(new StringMacroMove("ab"), new StringMacroMove("cd"),
                new ResolvedKeyMacroMove(Key.ofName("j"), true, MacroMoveDestination.OS)),
                timeline);
    }

    /** x and y come during a hint build. z comes after the build, before the update. */
    @Test
    void theKeysThatComeDuringAHintBuildRunAfterItInTheirOrder() {
        load("idle-mode.to.other-mode=+y", "other-mode.to.idle-mode=+esc");
        hintMeshBuildRunning = true;
        assertTrue(keyboardManager.keyEvent(
                new KeyEvent.PressKeyEvent(now, Key.ofName("x"))));
        release("x");
        press("y");
        assertEquals(List.of(), timeline);
        hintMeshBuildRunning = false;
        press("z");
        update(0.01);
        assertEquals(List.of(
                new ResolvedKeyMacroMove(Key.ofName("x"), true, MacroMoveDestination.OS),
                new ResolvedKeyMacroMove(Key.ofName("x"), false, MacroMoveDestination.OS),
                new RanCommand(new Command.SwitchMode("other-mode"), Key.ofName("y")),
                new ResolvedKeyMacroMove(Key.ofName("z"), true, MacroMoveDestination.OS)),
                timeline);
    }

    private static List<ResolvedKeyMacroMove> osMoves(String moves) {
        return Arrays.stream(moves.split(" "))
                     .map(move -> new ResolvedKeyMacroMove(Key.ofName(move.substring(1)),
                             move.startsWith("+"), MacroMoveDestination.OS))
                     .toList();
    }

    /** The part after wait-0 plays in the same update. */
    @Test
    void aMacroThatStopMacrosStopsPlaysNoMoveAfterItsNextWait() {
        load("idle-mode.macro.x=+a -> @stop.macros wait-0 @to.other-mode",
                "other-mode.to.idle-mode=+esc");
        press("a");
        macroPlayer.update();
        assertEquals(List.of(new RanCommand(new Command.StopMacros(), Key.ofName("a"))),
                timeline);
    }

    @Test
    void anAtSignAloneIsATapOfTheKeyThatTypesIt() {
        Configuration configuration =
                ConfigurationParser.parse(
                        List.of("idle-mode.macro.x=+a -> @", "idle-mode.stop.commands=none"),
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
