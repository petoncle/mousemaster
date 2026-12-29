package mousemaster;

import mousemaster.animation.AnimationPlayer;
import mousemaster.combo.Combo;
import mousemaster.combo.ComboWatcher;
import mousemaster.command.Command;
import mousemaster.command.CommandRunner;
import mousemaster.configuration.Configuration;
import mousemaster.configuration.ConfigurationParser;
import mousemaster.configuration.PropertiesReader;
import mousemaster.hint.HintManager;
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
import mousemaster.macro.MacroMoveDestination;
import mousemaster.macro.MacroPlayer;
import mousemaster.macro.ResolvedKeyMacroMove;
import mousemaster.macro.ResolvedMacroMove;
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

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class StopCommandsTest {

    private static final String PROPERTIES = """
            idle-mode.to.normal-mode=+f8
            normal-mode.to.idle-mode=+f9
            normal-mode.start-move.right=+f6
            normal-mode.stop-move.right=-f6
            normal-mode.press.left=+f7
            """;

    private Instant now = Instant.parse("2026-01-01T00:00:00Z");
    private final List<ResolvedMacroMove> sentMoves = new ArrayList<>();
    private int mouseMoveCount;
    private MouseManager mouseManager;
    private HintManager hintManager;
    private KeyboardManager keyboardManager;
    private MacroPlayer macroPlayer;
    private ModeController modeController;

    private void start(String properties) throws IOException {
        Configuration configuration = ConfigurationParser.parse(
                PropertiesReader.readPropertiesFile(
                        new BufferedReader(new StringReader(properties))),
                KeyboardLayout.keyboardLayoutByShortName.get("uk-qwerty"));
        ModeMap modeMap = configuration.modeMap();
        KeyEventClock clock = new KeyEventClock(() -> now);
        ScreenManager screenManager = new ScreenManager(
                () -> Set.of(new Screen(new Rectangle(0, 0, 1920, 1080), 96, 1)));
        MouseController mouseController = (MouseController) Proxy.newProxyInstance(
                MouseController.class.getClassLoader(), new Class<?>[] {MouseController.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("moveBy"))
                        mouseMoveCount++;
                    return method.getReturnType() == boolean.class ? false : null;
                });
        mouseManager = new MouseManager(screenManager, mouseController, clock);
        KeyRedactor keyRedactor = new KeyRedactor(KeyRedaction.NONE);
        hintManager = new HintManager(configuration.positionHistoryConfigurationByName(),
                configuration.fieldHistoryConfigurationByName(),
                configuration.registerConfigurationByName(), configuration.patternConfigurationByName(),
                screenManager, mouseManager, proxy(Overlay.class), null,
                () -> new App("test.exe"), keyRedactor, null, Instant::now);
        CommandRunner commandRunner = new CommandRunner(mouseManager, hintManager, null);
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
        KeyboardController keyboard = (KeyboardController) Proxy.newProxyInstance(
                KeyboardController.class.getClassLoader(),
                new Class<?>[] {KeyboardController.class}, (proxy, method, args) -> {
                    if (method.getName().equals("sendMovesInOrder"))
                        sentMoves.addAll((List<ResolvedMacroMove>) args[0]);
                    return method.getReturnType() == boolean.class ? false : null;
                });
        ComboWatcher comboWatcher = new ComboWatcher(commandRunner, hintManager,
                () -> new App("test.exe"), keyboard, mouseController, screenManager, clock,
                unpressedPreconditionKeys,
                pressedPreconditionKeys, keyRedactor, modeMap,
                configuration.initiallySetVariables(), configuration.virtualKeys(),
                configuration.initiallyPressedVirtualKeys(),
                configuration.activeKeyboardLayout());
        keyboardManager = new KeyboardManager(comboWatcher, hintManager,
                new KeyRegurgitator(keyboard, keyRedactor, true),
                new KeyRepeat(comboWatcher, commandRunner, hintManager, keyboard, () -> now),
                new IdleMemoryReleaser(clock, null), clock);
        macroPlayer = new MacroPlayer(() -> now, comboWatcher, hintManager,
                keyboardManager, keyboard,
                keyRedactor, configuration.activeKeyboardLayout());
        keyboardManager.setMacroPlayer(macroPlayer);
        AnimationPlayer animationPlayer =
                new AnimationPlayer(configuration.animationConfigurationByName());
        comboWatcher.setModeListeners(List.of(mouseManager, hintManager));
        modeController = new ModeController(modeMap, mouseManager, new MouseState(mouseManager),
                new KeyboardState(keyboardManager), hintManager, comboWatcher, animationPlayer);
        commandRunner.setModeController(modeController);
        keyboardManager.setModeController(modeController);
        commandRunner.setMacroPlayer(macroPlayer);
        commandRunner.setAnimationPlayer(animationPlayer);
        hintManager.setModeController(modeController);
        modeController.switchMode(Mode.IDLE_MODE_NAME);
        mouseManager.mouseMoved(100, 100);
        hintManager.mouseMoved(100, 100);
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
                (proxy, method, args) -> method.getReturnType() == boolean.class ? false : null);
    }

    private void tick() {
        now = now.plusMillis(10);
        hintManager.completePendingUiHintQuery();
        macroPlayer.update();
        keyboardManager.update(0.01);
        keyboardManager.switchModeAfterUnhandledKey();
        modeController.update(0.01);
        keyboardManager.runEntryCombos();
        mouseManager.update();
        hintManager.update(0.01);
    }

    private void press(String keyName) {
        keyboardManager.keyEvent(new KeyEvent.PressKeyEvent(now, Key.ofName(keyName)));
        tick();
    }

    private void release(String keyName) {
        keyboardManager.keyEvent(new KeyEvent.ReleaseKeyEvent(now, Key.ofName(keyName)));
        tick();
    }

    private void tap(String keyName) {
        press(keyName);
        release(keyName);
    }

    @Test
    void aSwitchToIdleModeStopsAMoveAndReleasesAButtonByDefault() throws IOException {
        start(PROPERTIES);
        tap("f8");
        tap("f7");
        press("f6");
        assertTrue(mouseManager.moving());
        assertTrue(mouseManager.leftPressing());
        press("f9");
        assertEquals(Mode.IDLE_MODE_NAME, modeController.currentMode().name());
        assertFalse(mouseManager.moving());
        assertFalse(mouseManager.leftPressing());
    }

    @Test
    void theStopAfterASwitchForAnUnhandledKeyComesBeforeTheMouseMoves() throws IOException {
        start(PROPERTIES + "idle-mode.stop.commands=+isenteringmode\n" +
              "normal-mode.mode-after-unhandled-key-press=idle-mode\n");
        tap("f8");
        press("f6");
        assertTrue(mouseMoveCount > 0);
        mouseMoveCount = 0;
        press("f12");
        assertEquals(Mode.IDLE_MODE_NAME, modeController.currentMode().name());
        assertFalse(mouseManager.moving());
        assertEquals(0, mouseMoveCount);
    }

    @Test
    void theStopAtEachSwitchToIdleModeDoesNotRunAgainAtTheKeysTypedThere() throws IOException {
        start(PROPERTIES + "idle-mode.stop.commands=+isenteringmode\nidle-mode.press.left=+f7\n");
        tap("f7");
        assertTrue(mouseManager.leftPressing());
        tap("a");
        press("leftshift");
        tap("b");
        release("leftshift");
        tap("f7");
        assertTrue(mouseManager.leftPressing());
    }

    @Test
    void withoutTheStopAMoveGoesOnInIdleMode() throws IOException {
        start(PROPERTIES + "idle-mode.stop.commands=none\n");
        tap("f8");
        press("f6");
        press("f9");
        release("f6");
        assertEquals(Mode.IDLE_MODE_NAME, modeController.currentMode().name());
        assertTrue(mouseManager.moving());
    }

    @Test
    void stopCommandsAtAKeyStopsAMoveInTheMode() throws IOException {
        start(PROPERTIES + "normal-mode.stop.commands=+f10\n");
        tap("f8");
        press("f6");
        assertTrue(mouseManager.moving());
        press("f10");
        assertEquals("normal-mode", modeController.currentMode().name());
        assertFalse(mouseManager.moving());
    }

    @Test
    void aMacroPlaysOnAtTheStop() throws IOException {
        start(PROPERTIES + "idle-mode.stop.commands=+isenteringmode\n" +
              "normal-mode.macro.shift=+f11 -> +leftshift wait-100 -leftshift\n");
        tap("f8");
        tap("f11");
        tap("f9");
        assertEquals(List.of(osMove(Key.leftshift, true)), sentMoves);
        for (int tickIndex = 0; tickIndex < 20; tickIndex++)
            tick();
        assertEquals(List.of(osMove(Key.leftshift, true), osMove(Key.leftshift, false)),
                sentMoves);
    }

    @Test
    void theDeprecatedPropertyBecomesAStopAtEachSwitchToTheMode() {
        assertTrue(stopsAtEachSwitch(mode("grid-mode",
                "grid-mode.stop-commands-from-previous-mode=true")));
        assertFalse(stopsAtEachSwitch(mode(Mode.IDLE_MODE_NAME,
                "idle-mode.stop-commands-from-previous-mode=false")));
        assertThrows(IllegalArgumentException.class, () -> mode(Mode.IDLE_MODE_NAME,
                "idle-mode.stop-commands-from-previous-mode=true | _{leftshift} -> false"));
    }

    private static Mode mode(String modeName, String... lines) {
        List<String> properties = new ArrayList<>(List.of(lines));
        properties.add("idle-mode.to.grid-mode=+g");
        properties.add("grid-mode.to.idle-mode=+esc");
        return ConfigurationParser.parse(properties,
                                          KeyboardLayout.keyboardLayoutFromName("00000409"))
                                  .modeMap().get(modeName);
    }

    private static boolean stopsAtEachSwitch(Mode mode) {
        return mode.comboMap().commandsByCombo().entrySet().stream().anyMatch(
                entry -> entry.getKey().sequence().isPressOf(BuiltInVirtualKey.IS_ENTERING_MODE) &&
                         entry.getValue().contains(new Command.StopCommands()));
    }

    private static ResolvedKeyMacroMove osMove(Key key, boolean press) {
        return new ResolvedKeyMacroMove(key, press, MacroMoveDestination.OS);
    }
}
