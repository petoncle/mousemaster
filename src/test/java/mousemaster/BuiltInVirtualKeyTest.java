package mousemaster;

import mousemaster.configuration.Configuration;
import mousemaster.configuration.ConfigurationParser;
import mousemaster.keyboard.BuiltInVirtualKey;
import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.style.Color;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The keys mousemaster presses itself: readable, but not writable. */
class BuiltInVirtualKeyTest {

    private static final List<Key> KEYS =
            List.of(BuiltInVirtualKey.IS_IDLING, BuiltInVirtualKey.IS_MOVING,
                    BuiltInVirtualKey.IS_TARGET_MOVING,
                    BuiltInVirtualKey.IS_WHEELING, BuiltInVirtualKey.IS_MOUSE_PRESSED,
                    BuiltInVirtualKey.IS_LEFT_MOUSE_PRESSED,
                    BuiltInVirtualKey.IS_MIDDLE_MOUSE_PRESSED,
                    BuiltInVirtualKey.IS_RIGHT_MOUSE_PRESSED,
                    BuiltInVirtualKey.IS_UNHANDLED_KEY_PRESSED,
                    BuiltInVirtualKey.IS_OVERLAY_EMPTY,
                    BuiltInVirtualKey.IS_SCANNING,
                    BuiltInVirtualKey.IS_COMMAND_FAILED,
                    BuiltInVirtualKey.IS_CYCLE_WRAPPED,
                    BuiltInVirtualKey.IS_HOTSPOTS_CENTERED,
                    BuiltInVirtualKey.IS_HOTSPOTS_MOVING,
                    BuiltInVirtualKey.IS_OVERLAY_AREA_MOVING,
                    BuiltInVirtualKey.IS_MULTIPLYING,
                    BuiltInVirtualKey.IS_COMMAND_RUNNING,
                    BuiltInVirtualKey.IS_MACRO_RUNNING,
                    BuiltInVirtualKey.IS_KEY_REPEATING,
                    BuiltInVirtualKey.IS_OS_THEME_DARK);

    private static Configuration parse(String... lines) {
        return ConfigurationParser.parse(List.of(lines),
                KeyboardLayout.keyboardLayoutFromName("00000409"));
    }

    @Test
    void theyAreDeclaredWithoutAVirtualKeysLine() {
        for (Key key : KEYS) {
            Configuration configuration = parse("idle-mode.indicator.fill-color=#FF0000 | _{" +
                                                key.name() + "} -> #00FF00");
            assertTrue(configuration.virtualKeys().contains(key), key.name());
            assertFalse(configuration.initiallyPressedVirtualKeys().contains(key),
                    key.name());
        }
    }

    @Test
    void ishintmeshemptyIsTheDeprecatedNameOfIsoverlayempty() {
        assertTrue(parse("idle-mode.indicator.fill-color=#FF0000 | _{ishintmeshempty} -> #00FF00")
                .virtualKeys().contains(BuiltInVirtualKey.IS_OVERLAY_EMPTY));
    }

    @Test
    void thePressingNamesAreTheDeprecatedNamesOfThePressedNames() {
        assertTrue(parse("idle-mode.indicator.fill-color=#FF0000 | _{ismousepressing} -> " +
                         "#00FF00 | _{isleftmousepressing isunhandledkeypressing} -> #0000FF",
                "idle-mode.press.middle=-isrightmousepressing | +ismiddlemousepressing-0-250")
                .virtualKeys().containsAll(List.of(BuiltInVirtualKey.IS_MOUSE_PRESSED,
                        BuiltInVirtualKey.IS_LEFT_MOUSE_PRESSED,
                        BuiltInVirtualKey.IS_RIGHT_MOUSE_PRESSED,
                        BuiltInVirtualKey.IS_MIDDLE_MOUSE_PRESSED,
                        BuiltInVirtualKey.IS_UNHANDLED_KEY_PRESSED)));
    }

    @Test
    void theyAreNotVariables() {
        for (Key key : KEYS) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> parse("some-mode.set-variable." + key.name() + "=+a"));
            assertTrue(e.getMessage().contains(key.name()), e.getMessage());
        }
    }

    @Test
    void theyCannotBePressedByAMacro() {
        for (Key key : KEYS) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> parse("idle-mode.macro.x=+a -> #" + key.name()));
            assertTrue(e.getMessage().contains("built-in"), e.getMessage());
        }
    }

    /** The mouse goes 100 pixels right between the two saves. */
    @Test
    void iscyclewrappedIsPressedFromACycleThatContinuesAtTheOtherEndToTheNextKeyEvent()
            throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(List.of(
                "idle-mode.mouse.smooth-jump-enabled=false",
                "idle-mode.mouse.nudge-distance=100",
                "idle-mode.nudge.right=+f22",
                "idle-mode.save.position-history=+f20",
                "idle-mode.cycle-next.position-history=+f21"));
        MousemasterHarness harness = new MousemasterHarness(configurationPath, List.of());
        harness.keys("f20 f22 f20 +f21");
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_CYCLE_WRAPPED));
        harness.keys("-f21");
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_CYCLE_WRAPPED));
        harness.keys("+f21");
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_CYCLE_WRAPPED));
    }

    @Test
    void ismacrorunningIsPressedByAMacroThatEndsAtOnce() throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(List.of(
                "idle-mode.mouse.smooth-jump-enabled=false",
                "idle-mode.mouse.nudge-distance=100",
                "virtual-key.macroended=released",
                "idle-mode.macro.instant=+f20 -> #macroended",
                "idle-mode.nudge.right=_{macroended} -ismacrorunning"));
        MousemasterHarness harness = new MousemasterHarness(configurationPath, List.of());
        double x = harness.mouse().x();
        harness.keys("f20 wait-100");
        assertEquals(x + 100, harness.mouse().x());
    }

    @Test
    void isosthemedarkIsPressedWhileTheOsHasItsDarkTheme() throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(List.of(
                "idle-mode.indicator.fill-color=#FFFFFF | _{isosthemedark} -> #000000"));
        MousemasterHarness harness = new MousemasterHarness(configurationPath, List.of());
        harness.keys("wait-16");
        assertEquals(Color.parse("#FFFFFF"),
                harness.drawnIndicator().layerByName().get("indicator").fillColor());
        harness.setOsThemeDark(true);
        harness.keys("wait-16");
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_OS_THEME_DARK));
        assertEquals(Color.parse("#000000"),
                harness.drawnIndicator().layerByName().get("indicator").fillColor());
    }

    @Test
    void anEmptyPositionHistoryKeyCannotBePressedByAMacro() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> parse("idle-mode.save.position-history=+f1",
                        "idle-mode.macro.x=+a -> #ispositionhistoryempty"));
        assertTrue(e.getMessage().contains("built-in"), e.getMessage());
    }
}
