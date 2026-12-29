package mousemaster;

import mousemaster.animation.AnimationPlayer;
import mousemaster.combo.Combo;
import mousemaster.combo.ComboWatcher;
import mousemaster.command.CommandRunner;
import mousemaster.configuration.Configuration;
import mousemaster.configuration.ConfigurationParser;
import mousemaster.configuration.PropertiesReader;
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
import mousemaster.keyboard.KeyboardState;
import mousemaster.macro.MacroPlayer;
import mousemaster.macro.ResolvedKeyMacroMove;
import mousemaster.mode.Mode;
import mousemaster.mode.ModeController;
import mousemaster.mode.ModeMap;
import mousemaster.mouse.MouseManager;
import mousemaster.mouse.MouseState;
import mousemaster.platform.App;
import mousemaster.platform.KeyboardController;
import mousemaster.platform.MouseController;
import mousemaster.platform.Overlay;
import mousemaster.screen.Point;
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
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * While the mouse jumps, a command that acts outside mousemaster waits for the jump to end, with
 * the commands after it, the keys that a macro sends to the app and the keys typed after it. The
 * others run at once, before the mode switch of their key.
 */
class CommandsDuringAJumpTest {

    private static final String hintModeThatSavesItsHints = """
            idle-mode.to.hint-mode=+h
            hint-mode.mouse.smooth-jump-velocity=1000
            hint-mode.overlay.selection-keys=a b c d
            hint-mode.overlay.grid-cell-sizing=fit
            hint-mode.overlay.grid-max-row-count=2
            hint-mode.overlay.grid-max-column-count=2
            hint-mode.target.follows=overlay-center
            hint-mode.toggle-save.position-history=+a
            hint-mode.to.save-after-hint-mode=+a
            save-after-hint-mode.overlay=hint-mode.overlay
            save-after-hint-mode.to.hint-mode=wait-0
            """;

    private Instant now = Instant.parse("2026-01-01T00:00:00Z");
    private Point mouseMove;
    private String activeApp = "test.exe";
    private Point mouse = new Point(100, 100);
    private final List<String> osMoves = new ArrayList<>();
    private final List<Point> buttonPoints = new ArrayList<>();
    private MouseManager mouseManager;
    private ComboWatcher comboWatcher;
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
        ScreenManager screenManager = new ScreenManager(
                () -> Set.of(new Screen(new Rectangle(0, 0, 1920, 1080), 96, 1)));
        MouseController mouseController = (MouseController) Proxy.newProxyInstance(
                MouseController.class.getClassLoader(), new Class<?>[] {MouseController.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("synchronousMoveTo")) {
                        mouseMove = new Point((int) args[0], (int) args[1]);
                        mouse = mouseMove;
                    }
                    else if (method.getName().matches("(press|release)(Left|Middle|Right)")) {
                        osMoves.add(method.getName());
                        buttonPoints.add(mouse);
                        if (method.getName().startsWith("press"))
                            activeApp = "clicked.exe";
                    }
                    return method.getReturnType() == boolean.class ? false : null;
                });
        mouseManager = new MouseManager(screenManager, mouseController, () -> now);
        KeyRedactor keyRedactor = new KeyRedactor(KeyRedaction.NONE);
        AnimationPlayer animationPlayer =
                new AnimationPlayer(configuration.animationConfigurationByName());
        hintManager = new HintManager(configuration.positionHistoryConfigurationByName(),
                configuration.fieldHistoryConfigurationByName(),
                configuration.registerConfigurationByName(), configuration.patternConfigurationByName(),
                screenManager, mouseManager, proxy(Overlay.class), null,
                () -> new App(activeApp), keyRedactor, null, Instant::now);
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
                        for (Object move : (List<?>) args[0])
                            if (move instanceof ResolvedKeyMacroMove keyMove)
                                osMoves.add((keyMove.press() ? "+" : "-") + keyMove.key());
                    return method.getReturnType() == boolean.class ? false : null;
                });
        comboWatcher = new ComboWatcher(commandRunner, hintManager,
                () -> new App(activeApp), keyboard, mouseController, screenManager,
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
        macroPlayer = new MacroPlayer(() -> now, comboWatcher, hintManager,
                keyboardManager, keyboard,
                keyRedactor, configuration.activeKeyboardLayout());
        keyboardManager.setMacroPlayer(macroPlayer);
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

    /** One iteration of the main loop: the platform reports the move after the managers ran. */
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
        if (mouseMove != null) {
            mouseManager.mouseMoved((int) mouseMove.x(), (int) mouseMove.y());
            hintManager.mouseMoved((int) mouseMove.x(), (int) mouseMove.y());
            mouseMove = null;
        }
    }

    private void tap(String keyName) {
        Key key = Key.ofName(keyName);
        keyboardManager.keyEvent(new KeyEvent.PressKeyEvent(now, key));
        tick();
        keyboardManager.keyEvent(new KeyEvent.ReleaseKeyEvent(now, key));
        tick();
    }

    private void tickUntilTheJumpEnds() {
        while (mouseManager.jumping() || comboWatcher.commandsDeferred())
            tick();
        tick();
    }

    private List<Point> savedPositions() {
        return hintManager.positionHistory("position-history", () -> null, null).positions();
    }

    @Test
    void aHintPickedDuringAJumpIsSavedBeforeItsModeSwitch() throws IOException {
        start(hintModeThatSavesItsHints);
        tap("h");
        assertTrue(mouseManager.jumping());
        tap("a");
        tickUntilTheJumpEnds();
        assertEquals(List.of(new Point(480, 270)), savedPositions());
    }

    @Test
    void aVirtualKeyMacroDoesNotHoldBackTheSaveAfterIt() throws IOException {
        start(hintModeThatSavesItsHints + """
                virtual-key.ismarked=released
                hint-mode.macro.mark=^{ismarked} wait-0 -> #ismarked
                """);
        tap("h");
        assertTrue(mouseManager.jumping());
        tap("a");
        tickUntilTheJumpEnds();
        assertEquals(List.of(new Point(480, 270)), savedPositions());
    }

    @Test
    void aSaveWaitsBehindATargetMoveThatWaitsForTheJump() throws IOException {
        start("""
                idle-mode.to.grid-mode=+g
                grid-mode.mouse.smooth-jump-velocity=1000
                grid-mode.overlay.grid-cell-sizing=fit
                grid-mode.overlay.grid-max-row-count=2
                grid-mode.overlay.grid-max-column-count=2
                grid-mode.move-target-to.cell-right=+r
                grid-mode.save.position-history=+s
                """);
        tap("g");
        tap("r");
        assertTrue(mouseManager.jumping());
        tap("r");
        tap("s");
        tickUntilTheJumpEnds();
        tickUntilTheJumpEnds();
        assertEquals(List.of(new Point(1919, 100)), savedPositions());
    }

    @Test
    void aMacroThatWaitsForTheJumpKeepsTheMultiplier() throws IOException {
        start("""
                idle-mode.to.grid-mode=+g
                grid-mode.mouse.smooth-jump-velocity=1000
                grid-mode.overlay.grid-cell-sizing=fit
                grid-mode.overlay.grid-max-row-count=2
                grid-mode.overlay.grid-max-column-count=2
                grid-mode.write.multiplier=+3
                grid-mode.move-to.cell-right=+r
                grid-mode.macro.ctrlclick=+r -> +leftctrl @press.left @release.left -leftctrl
                """);
        tap("g");
        tap("3");
        tap("r");
        assertTrue(mouseManager.jumping());
        tickUntilTheJumpEnds();
        tickUntilTheMacrosEnd();
        assertEquals(3, Collections.frequency(osMoves, "pressLeft"));
    }

    @Test
    void aNarrowingHintKeyDropsItsOwnCommandsAndNotTheWaitingOnes() throws IOException {
        start("""
                idle-mode.to.hint-mode=+h
                hint-mode.mouse.smooth-jump-velocity=1000
                hint-mode.overlay.selection-keys=a b
                hint-mode.overlay.grid-cell-sizing=fit
                hint-mode.overlay.grid-max-row-count=2
                hint-mode.overlay.grid-max-column-count=2
                hint-mode.target.follows=overlay-center
                hint-mode.press.left=+x
                hint-mode.release.left=-x
                hint-mode.press.middle=+a
                """);
        tap("h");
        tap("x");
        assertTrue(mouseManager.jumping());
        assertEquals(List.of(), osMoves);
        tap("a");
        tickUntilTheJumpEnds();
        assertEquals(List.of("pressLeft", "releaseLeft"), osMoves);
    }

    /** A jump at 0 pixels per second never ends: the commands and the keys would wait forever. */
    @Test
    void aJumpVelocityIsGreaterThanZero() {
        assertThrows(IllegalArgumentException.class,
                () -> start("idle-mode.mouse.smooth-jump-velocity=0"));
    }

    private static final String hintModeThatDragsAcrossACell = """
            idle-mode.to.hint-mode=+h
            hint-mode.mouse.smooth-jump-velocity=1000
            hint-mode.overlay.selection-keys=a b c d e f g i j
            hint-mode.overlay.grid-cell-sizing=fit
            hint-mode.overlay.grid-max-row-count=3
            hint-mode.overlay.grid-max-column-count=3
            hint-mode.target.follows=overlay-center
            hint-mode.macro.drag=+x -> @move-to.cell-right @press.left @move-to.cell-left \
                @release.left @to.idle-mode
            """;

    private void tickUntilTheMacrosEnd() {
        while (mouseManager.jumping() || comboWatcher.commandsDeferred() || macroPlayer.playing())
            tick();
        tick();
    }

    /** The cell of the overlay center is the middle one, from 640 to 1279. */
    @Test
    void aMacroSwitchesTheModeAfterTheCommandsThatWaitForTheJump() throws IOException {
        start(hintModeThatDragsAcrossACell);
        tap("h");
        assertTrue(mouseManager.jumping());
        tap("x");
        tickUntilTheMacrosEnd();
        assertEquals(List.of(new Point(1279, 540), new Point(640, 540)), buttonPoints);
        assertEquals("idle-mode", modeController.currentMode().name());
    }

    /** The jump to the cell edge ends in one tick, before the platform reports it. */
    @Test
    void aMoveBackToTheStartOfAJumpThatJustEndedIsNotSkipped() throws IOException {
        start("""
                idle-mode.to.hint-mode=+h
                hint-mode.mouse.smooth-jump-velocity=100000
                hint-mode.overlay.selection-keys=a b c d e f g i j
                hint-mode.overlay.grid-cell-sizing=fit
                hint-mode.overlay.grid-max-row-count=3
                hint-mode.overlay.grid-max-column-count=3
                hint-mode.target.follows=overlay-center
                hint-mode.macro.back=+z -> @move-to.cell-right @move-to.overlay-center
                """);
        tap("h");
        tickUntilTheJumpEnds();
        tap("z");
        tickUntilTheMacrosEnd();
        assertEquals(new Point(960, 540), mouse);
    }

    @Test
    void aKeySwitchesTheModeAfterItsCommandsThatWaitForTheJump() throws IOException {
        start(hintModeThatDragsAcrossACell + """
                hint-mode.move-to.cell-right=+y
                hint-mode.to.idle-mode=+y
                """);
        tap("h");
        assertTrue(mouseManager.jumping());
        tap("y");
        tickUntilTheMacrosEnd();
        assertEquals(new Point(1279, 540), mouse);
        assertEquals("idle-mode", modeController.currentMode().name());
    }

    @Test
    void aMacroSwitchesTheModeAfterItsClickActivatesAnotherApp() throws IOException {
        start(hintModeThatDragsAcrossACell + """
                hint-mode.press.left=+space
                hint-mode.release.left=-space
                hint-mode.macro.click=_{test.exe} +w -> space @to.idle-mode
                """);
        tap("h");
        assertTrue(mouseManager.jumping());
        tap("w");
        tickUntilTheMacrosEnd();
        assertEquals(List.of("pressLeft", "releaseLeft"), osMoves);
        assertEquals("idle-mode", modeController.currentMode().name());
    }

    @Test
    void aKeyTypedWhileCommandsWaitForTheJumpGoesToTheModeAfterThem() throws IOException {
        start(hintModeThatDragsAcrossACell + """
                hint-mode.press.middle=+k
                idle-mode.press.right=+k
                """);
        tap("h");
        tap("x");
        tap("k");
        tickUntilTheMacrosEnd();
        assertEquals(List.of("pressLeft", "releaseLeft", "pressRight"), osMoves);
    }

    @Test
    void aKeyOfAMacroWhileCommandsWaitForTheJumpGoesToTheModeAfterThem() throws IOException {
        start(hintModeThatDragsAcrossACell + """
                hint-mode.press.middle=+k
                idle-mode.press.right=+k
                hint-mode.macro.dragandk=+w -> @move-to.cell-right @press.left @move-to.cell-left \
                    @release.left @to.idle-mode k
                """);
        tap("h");
        tap("w");
        tickUntilTheMacrosEnd();
        assertEquals(List.of("pressLeft", "releaseLeft", "pressRight"), osMoves);
    }

    @Test
    void aKeyThatAMacroSendsWaitsForTheClickBeforeIt() throws IOException {
        start(hintModeThatDragsAcrossACell + """
                hint-mode.macro.clickandrefresh=+r -> @move-to.cell-right @press.left \
                    @release.left +f5 -f5
                """);
        tap("h");
        tickUntilTheJumpEnds();
        tap("r");
        tickUntilTheMacrosEnd();
        assertEquals(List.of("pressLeft", "releaseLeft", "+f5", "-f5"), osMoves);
    }

    /**
     * The release comes 10 ms after the press, and the jump takes 416 ms: the tap is a click.
     * The press of the button presses isleftmousepressed before the release runs.
     */
    @Test
    void aKeyReleasedWhileCommandsWaitForTheJumpKeepsItsReleaseTime() throws IOException {
        start("""
                idle-mode.to.hint-mode=+h
                hint-mode.mouse.smooth-jump-velocity=1000
                hint-mode.overlay.selection-keys=a b c d
                hint-mode.overlay.grid-cell-sizing=fit
                hint-mode.overlay.grid-max-row-count=2
                hint-mode.overlay.grid-max-column-count=2
                hint-mode.press.left=+a
                hint-mode.release.left=+a-0-200 -a
                hint-mode.save.position-history=+isleftmousepressed
                """);
        tap("h");
        tap("a");
        assertTrue(mouseManager.jumping());
        tickUntilTheJumpEnds();
        assertEquals(List.of("pressLeft", "releaseLeft"), osMoves);
    }

    /** The release of the tap waits for the jump that its press starts, and keeps its time. */
    @Test
    void aTapOfAMacroThatStartsAJumpIsAClick() throws IOException {
        start("""
                idle-mode.to.hint-mode=+h
                hint-mode.mouse.smooth-jump-velocity=1000
                hint-mode.overlay.selection-keys=a b c d
                hint-mode.overlay.grid-cell-sizing=fit
                hint-mode.overlay.grid-max-row-count=2
                hint-mode.overlay.grid-max-column-count=2
                hint-mode.press.left=+a
                hint-mode.release.left=+a-0-200 -a
                hint-mode.macro.clicka=+w -> a
                """);
        tap("h");
        tap("w");
        assertTrue(mouseManager.jumping());
        tickUntilTheMacrosEnd();
        assertEquals(List.of("pressLeft", "releaseLeft"), osMoves);
    }

}
