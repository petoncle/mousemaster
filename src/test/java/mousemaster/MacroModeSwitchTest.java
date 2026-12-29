package mousemaster;

import mousemaster.animation.AnimationPlayer;
import mousemaster.combo.Combo;
import mousemaster.combo.ComboWatcher;
import mousemaster.command.Command;
import mousemaster.command.CommandRunner;
import mousemaster.configuration.Configuration;
import mousemaster.configuration.ConfigurationParser;
import mousemaster.hint.Hint;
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
import mousemaster.mode.ModeListener;
import mousemaster.mode.ModeMap;
import mousemaster.mouse.Follows;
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
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** When the moves of a macro play, and what a mode that a key or a macro switches to starts
 *  with. */
class MacroModeSwitchTest {

    private Instant now = Instant.parse("2020-01-01T00:00:00Z");
    private long nanoTime;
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
        MouseController mouseController = (MouseController) Proxy.newProxyInstance(
                MouseController.class.getClassLoader(), new Class<?>[] {MouseController.class},
                (proxy, method, args) -> method.getReturnType() == boolean.class ? false : null);
        mouseManager = new MouseManager(screenManager, mouseController, () -> now);
        Overlay overlay = (Overlay) Proxy.newProxyInstance(Overlay.class.getClassLoader(),
                new Class<?>[] {Overlay.class}, (proxy, method, args) ->
                        method.getReturnType() == boolean.class ? false : null);
        KeyRedactor keyRedactor = new KeyRedactor(KeyRedaction.NONE);
        hintManager = new HintManager(configuration.positionHistoryConfigurationByName(),
                configuration.fieldHistoryConfigurationByName(),
                configuration.registerConfigurationByName(), configuration.patternConfigurationByName(),
                screenManager, mouseManager, overlay, null, () -> new App("test.exe"),
                keyRedactor, null, Instant::now);
        CommandRunner commandRunner = new CommandRunner(mouseManager, hintManager, null) {
            @Override
            public void run(Command command, KeyEvent comboCompletingKeyEvent, int multiplier) {
                if (!(command instanceof Command.MacroCommand))
                    timeline.add("ran " + command);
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
        macroPlayer = new MacroPlayer(() -> now, comboWatcher, hintManager,
                keyboardManager, keyboard,
                keyRedactor, configuration.activeKeyboardLayout());
        keyboardManager.setMacroPlayer(macroPlayer);
        animationPlayer = new AnimationPlayer(configuration.animationConfigurationByName());
        indicatorManager = new IndicatorManager(overlay, animationPlayer, hintManager,
                comboWatcher::lastActiveApp, comboWatcher::multiplier, () -> null,
                () -> null, () -> 0);
        ModeListener modeRecorder = new ModeListener() {
            @Override
            public void modeChanged(Mode newMode) {
                timeline.add(newMode.name() + " mouse-follows " +
                             (newMode.mouse().follows() == Follows.TARGET ? "target" : "none"));
            }

            @Override
            public void modeTimedOut() {
            }
        };
        comboWatcher.setModeListeners(
                List.of(modeRecorder, mouseManager, hintManager, indicatorManager));
        comboWatcher.setComboListeners(List.of(indicatorManager));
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
            nanoTime += Duration.ofMillis(16).toNanos();
            now = now.plusMillis(16);
            animationPlayer.update(nanoTime);
            hintManager.completePendingUiHintQuery();
            macroPlayer.update();
            keyboardManager.update(0.016);
            keyboardManager.switchModeAfterUnhandledKey();
            modeController.update(0.016);
            keyboardManager.runEntryCombos();
            mouseManager.update();
            hintManager.update(0.016);
            modeController.updateBuiltInVirtualKeys();
            indicatorManager.update(0.016);
        }
    }

    private List<String> modesGot(String modeName) {
        return timeline.stream().filter(entry -> entry.startsWith(modeName + " ")).toList();
    }

    /** neverclick: the hotkey opens the hints, then arms the mouse action. */
    private static String[] toolHotkey(String... openingLines) {
        List<String> lines = new ArrayList<>(List.of(openingLines));
        lines.addAll(List.of("virtual-key.isdual=released",
                "hint-mode.overlay.selection-keys=a b",
                "hint-mode.mouse.follows=target | _{isdual} -> none",
                "toast-animation.duration-millis=3000",
                "hint-mode.start.toast-animation=+isdual",
                "hint-mode.to.idle-mode=+esc"));
        return lines.toArray(String[]::new);
    }

    private static final String[] toolHotkeyWithAVirtualKey = toolHotkey(
            "virtual-key.opentool=released",
            "idle-mode.macro.opendual=+d -> #opentool ~opentool #isdual",
            "idle-mode.to.hint-mode=+opentool");

    private static final String[] toolHotkeyWithACommand = toolHotkey(
            "idle-mode.macro.opendual=+d -> @to.hint-mode #isdual");

    @Test
    void theHintsThatAToolHotkeyOpensWithAVirtualKeyStartWithTheMouseActionItArms() {
        load(toolHotkeyWithAVirtualKey);
        press("d");
        assertEquals(List.of("hint-mode mouse-follows none"),
                modesGot("hint-mode").stream().distinct().toList(), timeline.toString());
    }

    @Test
    void theHintsThatAToolHotkeyOpensWithAVirtualKeyAnnounceTheMouseActionItArms() {
        load(toolHotkeyWithAVirtualKey);
        press("d");
        assertTrue(timeline.contains("ran StartAnimation[animationName=toastanimation]"),
                timeline.toString());
    }

    @Test
    void theHintsThatAToolHotkeyOpensWithACommandStartWithTheMouseActionItArms() {
        load(toolHotkeyWithACommand);
        press("d");
        assertEquals(List.of("hint-mode mouse-follows none"),
                modesGot("hint-mode").stream().distinct().toList(), timeline.toString());
    }

    @Test
    void theHintsThatAToolHotkeyOpensWithACommandAnnounceTheMouseActionItArms() {
        load(toolHotkeyWithACommand);
        press("d");
        assertTrue(timeline.contains("ran StartAnimation[animationName=toastanimation]"),
                timeline.toString());
    }

    /** The hotkey also moves the mouse to the center of the hints when it arms a dual select. */
    @Test
    void aCommandOfAKeySeesTheModeThatThePressOfTheKeyMakes() {
        load("virtual-key.isdual=released",
                "idle-mode.macro.opendual=+d -> @to.hint-mode #isdual",
                "hint-mode.overlay.selection-keys=a b",
                "hint-mode.mouse.follows=target | _{isdual} -> none",
                "hint-mode.move-to.overlay-center=+isdual",
                "hint-mode.to.idle-mode=+esc");
        press("d");
        assertEquals(List.of("hint-mode mouse-follows none"),
                modesGot("hint-mode").stream().distinct().toList(), timeline.toString());
    }

    /** The click colors the indicator and starts an animation that grows it. */
    @Test
    void aClickThatStartsAnAnimationGivesTheListenersTheModeOnce() {
        load("idle-mode.press.left=+space",
                "idle-mode.indicator.fill-color=#FF0000 | _{isleftmousepressed} -> #00FF00",
                "burst-animation.duration-millis=200",
                "idle-mode.start.burst-animation=+isleftmousepressed",
                "idle-mode.indicator.size=26 | _{burstanimation} -> 30");
        press("space");
        assertEquals(1, modesGot("idle-mode").size(), timeline.toString());
    }

    /** The click colors the indicator, starts a macro, and grows the indicator. */
    @Test
    void aClickThatStartsAMacroGivesTheListenersTheModeOnce() {
        load("virtual-key.flag=released",
                "idle-mode.press.left=+space",
                "idle-mode.indicator.fill-color=#FF0000 | _{ismousepressed} -> #00FF00",
                "idle-mode.macro.setflag=+ismousepressed -> #flag",
                "idle-mode.indicator.size=26 | _{isleftmousepressed} -> 30");
        press("space");
        assertEquals(1, modesGot("idle-mode").size(), timeline.toString());
    }

    /** The macro types b, then opens the hints and arms a dual select after the wait. */
    @Test
    void theHintsThatATypingMacroOpensAfterAWaitStartWithTheMouseActionItArms() {
        load("virtual-key.isdual=released",
                "idle-mode.macro.opendual=+d -> +b -b wait-20 @to.hint-mode #isdual",
                "hint-mode.overlay.selection-keys=a b",
                "hint-mode.mouse.follows=target | _{isdual} -> none",
                "hint-mode.to.idle-mode=+esc");
        press("d");
        assertEquals(List.of("hint-mode mouse-follows none"),
                modesGot("hint-mode").stream().distinct().toList(), timeline.toString());
    }

    /** neverclick: pressing the hotkey again in the hints arms a double click. */
    @Test
    void aModeThatAMacroSwitchesToDoesNotSeeTheKeyOfTheMacroAgain() {
        load("virtual-key.isdouble=released",
                "idle-mode.macro.open=+d -> @to.hint-mode",
                "hint-mode.macro.armdouble=+d -> #isdouble",
                "hint-mode.overlay.selection-keys=a b",
                "hint-mode.mouse.follows=target | _{isdouble} -> none",
                "hint-mode.to.idle-mode=+esc");
        press("d");
        assertEquals(List.of("hint-mode mouse-follows target"),
                modesGot("hint-mode").stream().distinct().toList(), timeline.toString());
    }

    /** The next key of the macro comes after the +isleavingmode combos, as after a key switch. */
    @Test
    void theModeThatAMacroLeavesRunsItsLeavingCombosBeforeTheNextKeyOfTheMacro() {
        load("virtual-key.tap=released",
                "virtual-key.left=released",
                "virtual-key.seen=released",
                "idle-mode.macro.open=+d -> @to.other-mode tap",
                "idle-mode.macro.leave=+isleavingmode -> #left",
                "other-mode.macro.see=_{left} +tap -> #seen",
                "other-mode.overlay.selection-keys=a b",
                "other-mode.mouse.follows=target | _{seen} -> none",
                "other-mode.to.idle-mode=+esc");
        press("d");
        assertEquals("other-mode mouse-follows none", modesGot("other-mode").getLast(),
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
                "other-mode.mouse.follows=target | _{flag} -> none",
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
                "idle-mode.macro.drill=+d -> #drilling @to.level1-mode a a ~drilling",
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

    /** Its press of flag starts it again. */
    @Test
    void aMacroThatStartsItselfAgainPlaysAgainAtTheNextUpdate() {
        load("virtual-key.flag=released",
                "idle-mode.macro.start=+d -> #flag",
                "idle-mode.macro.again=+flag -> ~flag @noop.again #flag");
        keyboardManager.keyEvent(new KeyEvent.PressKeyEvent(now, Key.ofName("d")));
        assertEquals(1, timeline.stream().filter("ran Noop[name=again]"::equals).count());
        macroPlayer.update();
        assertEquals(2, timeline.stream().filter("ran Noop[name=again]"::equals).count());
    }

}
