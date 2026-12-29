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
import mousemaster.mode.ModeListener;
import mousemaster.mode.ModeMap;
import mousemaster.platform.ActiveAppFinder;
import mousemaster.platform.App;
import mousemaster.platform.KeyboardController;
import mousemaster.platform.Overlay;
import mousemaster.style.Color;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A macro that only presses and releases virtual keys does not wait for its turn: several play
 * at once, pressing one again starts it over, and a reset releases the keys it pressed.
 */
class VirtualKeyMacroTest {

    private ComboWatcher comboWatcher;
    private MacroPlayer macroPlayer;
    private Map<String, Macro> macroByName;
    private final List<ResolvedMacroMove> sentMoves = new ArrayList<>();
    private Instant now = Instant.parse("2026-01-01T00:00:00Z");

    private void load(String... lines) {
        Configuration configuration = ConfigurationParser.parse(List.of(lines),
                KeyboardLayout.keyboardLayoutFromName("00000409"));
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
                if (command instanceof Command.SwitchMode switchMode)
                    comboWatcher.modeChanged(modeMap.get(switchMode.modeName()));
                else if (command instanceof Command.StopMacros)
                    macroPlayer.stopMacros();
            }
        };
        comboWatcher = new ComboWatcher(commandRunner, null, () -> new App("test.exe"), null, null,
                null, new KeyEventClock(() -> now), Set.of(), pressedPreconditionKeys,
                new KeyRedactor(KeyRedaction.NONE), modeMap,
                configuration.initiallySetVariables(), configuration.virtualKeys(),
                configuration.initiallyPressedVirtualKeys(),
                configuration.activeKeyboardLayout());
        comboWatcher.setModeListeners(List.of());
        comboWatcher.modeChanged(modeMap.get(Mode.IDLE_MODE_NAME));
        KeyboardController keyboard = (KeyboardController) Proxy.newProxyInstance(
                KeyboardController.class.getClassLoader(),
                new Class<?>[] {KeyboardController.class}, (proxy, method, args) -> {
                    if (method.getName().equals("sendMovesInOrder"))
                        sentMoves.addAll((List<ResolvedMacroMove>) args[0]);
                    return null;
                });
        Overlay overlay = (Overlay) Proxy.newProxyInstance(Overlay.class.getClassLoader(),
                new Class<?>[] {Overlay.class}, (proxy, method, args) ->
                        method.getReturnType() == boolean.class ? false : null);
        HintManager hintManager = new HintManager(
                configuration.positionHistoryConfigurationByName(),
                configuration.fieldHistoryConfigurationByName(),
                configuration.registerConfigurationByName(),
                configuration.patternConfigurationByName(),
                null, null, overlay, null, null,
                null, null, () -> now);
        KeyboardManager keyboardManager = new KeyboardManager(comboWatcher, hintManager,
                new KeyRegurgitator(keyboard, new KeyRedactor(KeyRedaction.NONE), true),
                new KeyRepeat(comboWatcher, commandRunner, null, keyboard, () -> now),
                new IdleMemoryReleaser(() -> now, null), new KeyEventClock(() -> now));
        macroPlayer = new MacroPlayer(() -> now, comboWatcher, hintManager,
                keyboardManager, keyboard,
                new KeyRedactor(KeyRedaction.NONE),
                configuration.activeKeyboardLayout());
        keyboardManager.setMacroPlayer(macroPlayer);
        macroByName = modeMap.get(Mode.IDLE_MODE_NAME)
                             .comboMap()
                             .commandsByCombo()
                             .values()
                             .stream()
                             .flatMap(List::stream)
                             .filter(Command.MacroCommand.class::isInstance)
                             .map(command -> ((Command.MacroCommand) command).macro())
                             .collect(java.util.stream.Collectors.toMap(Macro::name,
                                     macro -> macro));
    }

    private void submit(String macroName) {
        macroPlayer.submit(macroByName.get(macroName).resolve(new AliasResolution(Map.of())),
                null, 1);
    }

    private void update(double delta) {
        now = now.plusMillis(Math.round(delta * 1000));
        macroPlayer.update();
    }

    private Color color() {
        return comboWatcher.getMutatedMode().indicator().layerByName().get("indicator").fillColor();
    }

    private double size() {
        return comboWatcher.getMutatedMode().indicator().layerByName().get("indicator").size();
    }

    @Test
    void theMovesPlayedInOneUpdateNotifyTheListenersOnce() {
        load("virtual-keys=flag other",
                "idle-mode.macro.x=+a -> ~other #flag",
                "idle-mode.indicator.fill-color=#FF0000 | -other -> #0000FF | +flag -> #00FF00");
        List<Color> notifiedColors = new ArrayList<>();
        comboWatcher.setModeListeners(List.of(new ModeListener() {
            @Override
            public void modeChanged(Mode newMode) {
                notifiedColors.add(newMode.indicator().layerByName().get("indicator").fillColor());
            }

            @Override
            public void modeTimedOut() {
            }
        }));
        submit("x");
        update(0.01);
        assertEquals(List.of(Color.parse("#00FF00")), notifiedColors);
    }

    @Test
    void eachModeSwitchInTheMovesPlayedInOneUpdateNotifiesTheListeners() {
        load("virtual-keys=flag",
                "idle-mode.macro.x=+a -> #flag ~flag",
                "idle-mode.to.first-mode=+flag",
                "first-mode.to.second-mode=-flag",
                "second-mode.to.idle-mode=+esc");
        List<String> notifiedModeNames = new ArrayList<>();
        comboWatcher.setModeListeners(List.of(new ModeListener() {
            @Override
            public void modeChanged(Mode newMode) {
                notifiedModeNames.add(newMode.name());
            }

            @Override
            public void modeTimedOut() {
            }
        }));
        submit("x");
        update(0.01);
        assertEquals(List.of("first-mode", "second-mode"), notifiedModeNames);
    }

    @Test
    void oneMacroDoesNotHoldBackAnother() {
        load("virtual-keys=flag other",
                "idle-mode.macro.x=+a -> #flag wait-100 ~flag",
                "idle-mode.macro.y=+b -> #other wait-100 ~other",
                "idle-mode.indicator.fill-color=#FF0000 | _{flag} -> #00FF00",
                "idle-mode.indicator.size=26 | _{other} -> 42");
        submit("x");
        submit("y");
        update(0.01);
        assertEquals(Color.parse("#00FF00"), color());
        assertEquals(42, size(), "the second macro played while the first was waiting");

        update(0.1);
        assertEquals(Color.parse("#FF0000"), color());
        assertEquals(26, size());
    }

    @Test
    void pressingTheSameMacroAgainStartsItOver() {
        load("virtual-keys=flag",
                "idle-mode.macro.x=+a -> #flag wait-100 ~flag",
                "idle-mode.indicator.fill-color=#FF0000 | _{flag} -> #00FF00");
        submit("x");
        update(0.01);
        update(0.05);
        submit("x");
        update(0.06);
        assertEquals(Color.parse("#00FF00"), color(), "the first release must not end the second press");

        update(0.1);
        assertEquals(Color.parse("#FF0000"), color());
    }

    @Test
    void aSlowUpdateDoesNotShortenTheWaitItStarts() {
        load("virtual-keys=flag",
                "idle-mode.macro.x=+a -> #flag wait-100 ~flag",
                "idle-mode.indicator.fill-color=#FF0000 | _{flag} -> #00FF00");
        // The 80ms of this update elapsed before the macro was submitted.
        now = now.plusMillis(80);
        submit("x");
        macroPlayer.update();
        assertEquals(Color.parse("#00FF00"), color());

        update(0.08);
        assertEquals(Color.parse("#00FF00"), color(), "the wait had 100ms to run, not 20ms");

        update(0.03);
        assertEquals(Color.parse("#FF0000"), color());
    }

    @Test
    void aResetReleasesWhatIsStillPressed() {
        load("virtual-keys=flag",
                "idle-mode.macro.x=+a -> #flag wait-100 ~flag",
                "idle-mode.indicator.fill-color=#FF0000 | _{flag} -> #00FF00");
        submit("x");
        update(0.01);
        assertEquals(Color.parse("#00FF00"), color());

        macroPlayer.reset();
        assertEquals(Color.parse("#FF0000"), color());
    }

    @Test
    void aResetPlaysNoMoreMoveOfTheMacro() {
        load("virtual-keys=flag other",
                "idle-mode.macro.x=+a -> #flag wait-100 #other ~other ~flag",
                "idle-mode.to.other-mode=+other", "other-mode.to.idle-mode=+esc");
        submit("x");
        update(0.01);
        macroPlayer.reset();
        assertEquals(Mode.IDLE_MODE_NAME, comboWatcher.getMutatedMode().name());
    }

    @Test
    void stopMacrosReleasesTheKeysThatTheMacroInProgressPressedInMousemaster() {
        load("virtual-keys=flag",
                "idle-mode.macro.x=+f1 -> +leftshift #flag wait-1000 ~flag -leftshift",
                "idle-mode.indicator.fill-color=#FF0000 | _{flag} -> #00FF00");
        submit("x");
        update(0.01);
        assertEquals(Color.parse("#00FF00"), color());
        macroPlayer.stopMacros();
        assertEquals(Color.parse("#FF0000"), color());
        assertEquals(List.of(osMove(Key.leftshift, true), osMove(Key.leftshift, false)),
                sentMoves);
    }

    @Test
    void aMacroThatSwitchesToIdleModeWithItsOwnKeyPlaysOn() throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(
                List.of("idle-mode.stop.commands=+isenteringmode",
                "idle-mode.macro.x=+f6 -> f13 wait-100 esc +esc -esc",
                "idle-mode.to.other-mode=+f13", "other-mode.to.idle-mode=+esc"));
        MousemasterHarness harness = new MousemasterHarness(configurationPath, List.of());
        harness.keys("+f6 wait-200");
        assertEquals(List.of(osMove(Key.esc, true), osMove(Key.esc, false)),
                harness.sentMacroMoves());
    }

    /** The macro x of other-mode starts while the macro x of idle-mode waits. */
    @Test
    void aMacroPlaysOnWhenAMacroOfTheSameNameInAnotherModeStarts() throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(List.of(
                "idle-mode.macro.x=+f6 -> @to.other-mode wait-200 @to.third-mode",
                "other-mode.macro.x=+f7 -> wait-500", "third-mode.to.idle-mode=+esc"));
        MousemasterHarness harness = new MousemasterHarness(configurationPath, List.of());
        harness.keys("f6 wait-50 f7 wait-300");
        assertEquals("third-mode", harness.modeName());
    }

    private static ResolvedKeyMacroMove osMove(Key key, boolean press) {
        return new ResolvedKeyMacroMove(key, press, MacroMoveDestination.OS);
    }
}
