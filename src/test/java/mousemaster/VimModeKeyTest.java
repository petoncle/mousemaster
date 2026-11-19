package mousemaster;

import mousemaster.Command.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The keys of the vim mode of configuration/vim.properties, with the macros played as the app
 * plays them. The expected lines are the ones that vim 9.2 gives to the same keys.
 */
class VimModeKeyTest {

    private final List<Command> ranCommands = new ArrayList<>();
    private Instant now = Instant.parse("2026-01-01T00:00:00Z");
    private ComboWatcher comboWatcher;
    private MacroPlayer macroPlayer;

    @BeforeEach
    void load() throws IOException {
        Configuration configuration = ConfigurationParser.parse(
                PropertiesReader.readPropertiesFile(
                        Files.newBufferedReader(Path.of("configuration/vim.properties"))),
                KeyboardLayout.keyboardLayoutByShortName.get("us-qwerty"));
        ModeMap modeMap = configuration.modeMap();
        Set<Key> unpressedPreconditionKeys = new HashSet<>();
        Set<Key> pressedPreconditionKeys = new HashSet<>();
        for (Mode mode : modeMap.modes())
            for (Combo combo : mode.comboMap().commandsByCombo().keySet()) {
                unpressedPreconditionKeys.addAll(
                        combo.precondition().keyPrecondition().unpressedKeySet());
                pressedPreconditionKeys.addAll(
                        combo.precondition().keyPrecondition().pressedKeyPrecondition()
                             .allKeys());
            }
        CommandRunner commandRunner = new CommandRunner(null, null, null) {
            @Override
            public boolean mouseJumping() {
                return false;
            }

            @Override
            public void run(Command command, Key comboCompletingKey) {
                switch (command) {
                    case MacroCommand(Macro macro, AliasResolution aliasResolution) ->
                            macroPlayer.submit(macro.resolve(aliasResolution), comboCompletingKey);
                    case SwitchMode switchMode -> {
                        ranCommands.add(switchMode);
                        comboWatcher.modeChanged(modeMap.get(switchMode.modeName()));
                    }
                    case Noop noop -> {}
                    default -> ranCommands.add(command);
                }
            }
        };
        comboWatcher = new ComboWatcher(commandRunner, null, () -> new App("test.exe"), null,
                () -> now, unpressedPreconditionKeys, pressedPreconditionKeys,
                new KeyRedactor(KeyRedaction.NONE), modeMap,
                configuration.initiallySetVariables(), configuration.virtualKeys(),
                configuration.initiallyPressedVirtualKeys(),
                configuration.activeKeyboardLayout());
        comboWatcher.setModeListeners(List.of());
        macroPlayer = new MacroPlayer(() -> now, comboWatcher, null, null,
                new KeyRedactor(KeyRedaction.NONE), configuration.activeKeyboardLayout());
        comboWatcher.modeChanged(modeMap.get("vim-mode"));
    }

    private List<Command> tap(String... keyNames) {
        for (String keyName : keyNames) {
            press(keyName);
            comboWatcher.keyEvent(new KeyEvent.ReleaseKeyEvent(now, Key.ofName(keyName)));
            tick();
        }
        return ranCommands;
    }

    private void press(String keyName) {
        comboWatcher.keyEvent(new KeyEvent.PressKeyEvent(now, Key.ofName(keyName)));
        tick();
    }

    private void tick() {
        for (int update = 0; update < 5; update++) {
            now = now.plusMillis(16);
            macroPlayer.update(0.016);
            comboWatcher.update(0.016);
        }
    }

    @Test
    void eGoesToTheEndOfTheWord() {
        assertEquals(List.of(new MoveTargetToNextWordEnd()), tap("e"));
    }

    @Test
    void ctrlJAndCtrlNGoDownCtrlPGoesUpAndCtrlHGoesToThePreviousCharacter() {
        press("leftctrl");
        assertEquals(List.of(new NudgeTargetDown(), new NudgeTargetDown(), new NudgeTargetUp(),
                new MoveTargetToPreviousCharacter()), tap("j", "n", "p", "h"));
    }

    @Test
    void gThenEGoesToTheEndOfThePreviousWordOnly() {
        assertEquals(List.of(new MoveTargetToPreviousWordEnd()), tap("g", "e"));
    }

    @Test
    void aKeyWithNoLineAfterGOnlyEndsThePrefix() {
        assertEquals(List.of(new MoveTargetToNextWordEnd()), tap("g", "x", "e"));
    }

    @Test
    void escapeAfterGOnlyEndsThePrefix() {
        assertEquals(List.of(new MoveTargetToNextWordEnd()), tap("g", "esc", "e"));
    }

    @Test
    void gThenHMovesTheMouseToTheCharacter() {
        assertEquals(List.of(new MoveTargetToCellCenter()), tap("g", "h"));
    }

    @Test
    void returnAndGThenCClickWithTheLeftButton() {
        List<Command> click = List.of(new MoveTargetToCellCenter(), new PressLeft(),
                new ReleaseLeft());
        assertEquals(click, tap("enter"));
        ranCommands.clear();
        assertEquals(click, tap("g", "c"));
    }

    @Test
    void gThenRAndGThenMClickWithTheRightAndTheMiddleButton() {
        assertEquals(List.of(new MoveTargetToCellCenter(), new PressRight(), new ReleaseRight()),
                tap("g", "r"));
        ranCommands.clear();
        assertEquals(List.of(new MoveTargetToCellCenter(), new PressMiddle(),
                new ReleaseMiddle()), tap("g", "m"));
    }

    @Test
    void theOverlayAreaIsScannedAgain100MillisecondsAfterItStopsMoving() {
        moveOverlayArea();
        moveOverlayArea();
        assertEquals(List.of(), ranCommands);
        tick();
        assertEquals(List.of(new Scan()), ranCommands);
    }

    /** The area moves for 80 ms, then stays for 80 ms. */
    private void moveOverlayArea() {
        comboWatcher.setVirtualKeyPressed(BuiltInVirtualKey.IS_OVERLAY_AREA_MOVING, true);
        tick();
        comboWatcher.setVirtualKeyPressed(BuiltInVirtualKey.IS_OVERLAY_AREA_MOVING, false);
        tick();
    }

    @Test
    void shiftZTwiceLeavesTheMode() {
        press("rightshift");
        tap("z", "z");
        assertEquals(List.of(new SwitchMode(Mode.IDLE_MODE_NAME), new StopCommands()), ranCommands);
    }

    @Test
    void shiftZThenShiftQLeavesTheMode() {
        press("rightshift");
        tap("z", "q");
        assertEquals(List.of(new SwitchMode(Mode.IDLE_MODE_NAME), new StopCommands()), ranCommands);
    }

}
