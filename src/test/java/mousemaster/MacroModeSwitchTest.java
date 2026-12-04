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

/** What a mode that a key or a macro switches to starts with, and what it sees after. */
class MacroModeSwitchTest {

    private final Instant now = Instant.parse("2020-01-01T00:00:00Z");
    /** The modes that the overlay, the mouse and the indicator get, and the commands that ran. */
    private final List<String> timeline = new ArrayList<>();
    private ModeController modeController;
    private KeyboardManager keyboardManager;
    private MouseManager mouseManager;
    private HintManager hintManager;
    private IndicatorManager indicatorManager;
    private MacroPlayer macroPlayer;
    private AnimationPlayer animationPlayer;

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
        mouseManager = new MouseManager(screenManager,
                (MouseController) Proxy.newProxyInstance(MouseController.class.getClassLoader(),
                        new Class<?>[] {MouseController.class}, (proxy, method, args) ->
                                method.getReturnType() == boolean.class ? false : null));
        Overlay overlay = (Overlay) Proxy.newProxyInstance(Overlay.class.getClassLoader(),
                new Class<?>[] {Overlay.class}, (proxy, method, args) ->
                        method.getReturnType() == boolean.class ? false : null);
        KeyRedactor keyRedactor = new KeyRedactor(KeyRedaction.NONE);
        hintManager = new HintManager(configuration.positionHistoryConfigurationByName(),
                screenManager, mouseManager, overlay, null, () -> new App("test.exe"),
                keyRedactor, null);
        CommandRunner commandRunner = new CommandRunner(mouseManager, hintManager, null) {
            @Override
            public void run(Command command, Key comboCompletingKey) {
                if (!(command instanceof Command.MacroCommand))
                    timeline.add("ran " + command);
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
                new Class<?>[] {KeyboardController.class}, (proxy, method, args) -> null);
        keyboardManager = new KeyboardManager(comboWatcher, hintManager,
                new KeyRegurgitator(keyboard, keyRedactor), () -> now);
        macroPlayer = new MacroPlayer(() -> now, comboWatcher, keyboardManager, keyboard,
                keyRedactor, configuration.activeKeyboardLayout());
        keyboardManager.setMacroPlayer(macroPlayer);
        animationPlayer = new AnimationPlayer(configuration.animationConfigurationByName());
        indicatorManager = new IndicatorManager(overlay, animationPlayer, hintManager,
                comboWatcher::lastActiveApp);
        ModeListener modeRecorder = new ModeListener() {
            @Override
            public void modeChanged(Mode newMode) {
                timeline.add(newMode.name() + " mouse-follows " +
                             (newMode.hintMesh().mouseFollowsTarget() ? "target" : "none"));
            }

            @Override
            public void modeTimedOut() {
            }
        };
        comboWatcher.setModeListeners(
                List.of(modeRecorder, mouseManager, hintManager, indicatorManager));
        modeController = new ModeController(modeMap, mouseManager,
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

    /** Presses the key, then runs the loop of the app for 3 frames. */
    private void press(String keyName) {
        keyboardManager.keyEvent(new KeyEvent.PressKeyEvent(now, Key.ofName(keyName)));
        for (int frameIndex = 0; frameIndex < 3; frameIndex++) {
            animationPlayer.update(0.016);
            modeController.update(0.016);
            keyboardManager.runEntryCombos();
            mouseManager.update(0.016);
            hintManager.update(0.016);
            keyboardManager.update(0.016);
            modeController.updateBuiltInVirtualKeys();
            indicatorManager.update(0.016);
            macroPlayer.update(0.016);
        }
    }

    private List<String> modesGot(String modeName) {
        return timeline.stream().filter(entry -> entry.startsWith(modeName + " ")).toList();
    }

    /** neverclick: the hotkey arms the mouse action after the virtual key that opens the
     *  hints. */
    private static final List<String> toolHotkey = List.of(
            "virtual-key.opentool=released",
            "virtual-key.isdual=released",
            "idle-mode.macro.opendual=+d -> #opentool ~opentool #isdual",
            "idle-mode.to.hint-mode=+opentool",
            "hint-mode.overlay.selection-keys=a b",
            "hint-mode.overlay.mouse-follows=target | _{isdual} -> none",
            "toast-animation.duration-millis=3000",
            "hint-mode.start.toast-animation=+isdual",
            "hint-mode.to.idle-mode=+esc");

    @Test
    void theHintsThatAToolHotkeyOpensStartWithTheMouseActionItArms() {
        load(toolHotkey.toArray(String[]::new));
        press("d");
        assertEquals(List.of("hint-mode mouse-follows none"),
                modesGot("hint-mode").stream().distinct().toList(), timeline.toString());
    }

    @Test
    void theHintsThatAToolHotkeyOpensAnnounceTheMouseActionItArms() {
        load(toolHotkey.toArray(String[]::new));
        press("d");
        assertTrue(timeline.contains("ran StartAnimation[animationName=toastanimation]"),
                timeline.toString());
    }

    /** The key switches the mode, and a macro of the same key presses the virtual key that the
     *  mode reads. */
    @Test
    void aModeThatAKeySwitchesToStartsWithTheVirtualKeyThatAMacroOfTheKeyPresses() {
        load("virtual-key.flag=released",
                "idle-mode.to.other-mode=+d",
                "idle-mode.macro.setflag=+d -> #flag",
                "other-mode.overlay.selection-keys=a b",
                "other-mode.overlay.mouse-follows=target | _{flag} -> none",
                "other-mode.to.idle-mode=+esc");
        press("d");
        assertEquals(List.of("other-mode mouse-follows none"),
                modesGot("other-mode").stream().distinct().toList(), timeline.toString());
    }

    /** The auto-drill of author.properties: each tapped key selects a cell of the grid that
     *  the tap before it opened, so the last grid is in a cell of a cell of the screen. */
    @Test
    void eachTapOfADrillSelectsACellOfTheGridThatTheTapBeforeItOpened() {
        load("virtual-key.drilling=released",
                "idle-mode.macro.drill=+d -> #drilling a a ~drilling",
                "idle-mode.to.level1-mode=+drilling",
                "_level-mode.overlay.selection-keys=a b c d",
                "_level-mode.overlay.grid-max-row-count=2",
                "_level-mode.overlay.grid-max-column-count=2",
                "_level-mode.overlay.grid-cell-sizing=fit",
                "_level-mode.overlay.area=last-selected-hint-cell",
                "_level-mode.to.idle-mode=+esc",
                "level1-mode=_level-mode",
                "level1-mode.overlay.area=active-screen",
                "level1-mode.to.level2-mode=+a",
                "level2-mode=_level-mode",
                "level2-mode.to.level3-mode=+a",
                "level3-mode=_level-mode");
        press("d");
        assertEquals("level3-mode", modeController.currentMode().name());
        Hint firstHint = hintManager.hintMesh().hints().getFirst();
        assertEquals(1920 / 8d, firstHint.cellWidth(), timeline.toString());
        assertEquals(1920 / 16d, firstHint.centerX(), timeline.toString());
    }

}
