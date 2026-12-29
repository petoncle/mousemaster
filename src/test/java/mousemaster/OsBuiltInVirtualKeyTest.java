package mousemaster;

import mousemaster.combo.ComboWatcher;
import mousemaster.configuration.Configuration;
import mousemaster.configuration.ConfigurationParser;
import mousemaster.keyboard.BuiltInVirtualKey;
import mousemaster.keyboard.KeyEventClock;
import mousemaster.keyboard.KeyRedaction;
import mousemaster.keyboard.KeyRedactor;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.mode.Mode;
import mousemaster.mode.ModeListener;
import mousemaster.platform.App;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class OsBuiltInVirtualKeyTest {

    private static Configuration parse(String... lines) {
        return ConfigurationParser.parse(List.of(lines),
                KeyboardLayout.keyboardLayoutFromName("00000409"));
    }

    @Test
    void theRunningOneIsPressedAndTheOthersAreNot() {
        Configuration configuration = parse(
                "idle-mode.mouse.initial-velocity=200 | _{iswindows} -> 1 | _{ismacos} -> 2 | " +
                "_{islinux} -> 3");
        ComboWatcher comboWatcher =
                new ComboWatcher(null, null, () -> new App("test.exe"), null, null, null,
                        new KeyEventClock(Instant::now), Set.of(), Set.of(), new KeyRedactor(KeyRedaction.NONE),
                        configuration.modeMap(), configuration.initiallySetVariables(),
                        configuration.virtualKeys(),
                        configuration.initiallyPressedVirtualKeys(),
                        configuration.activeKeyboardLayout());
        comboWatcher.setModeListeners(List.of(new ModeListener() {
            @Override
            public void modeChanged(Mode newMode) {
            }

            @Override
            public void modeTimedOut() {
            }
        }));
        comboWatcher.modeChanged(configuration.modeMap().get(Mode.IDLE_MODE_NAME));
        assertEquals(Os.windows ? 1 : Os.macos ? 2 : 3,
                comboWatcher.getMutatedMode().mouse().velocity().initialVelocity());
    }

    @Test
    void theyAreDeclaredWithoutAVirtualKeysLine() {
        Configuration configuration =
                parse("idle-mode.mouse.initial-velocity=200 | _{ismacos} -> 400");
        assertTrue(configuration.virtualKeys().contains(BuiltInVirtualKey.IS_MACOS));
    }

    @Test
    void theyCanGateACombo() {
        Configuration configuration = parse("idle-mode.to.other-mode=_{iswindows} +a",
                "other-mode.to.idle-mode=+esc");
        assertTrue(configuration.virtualKeys().contains(BuiltInVirtualKey.IS_WINDOWS));
    }

    @Test
    void theyAreNotVariables() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> parse("some-mode.set-variable.ismacos=+a"));
        assertTrue(e.getMessage().contains("ismacos"), e.getMessage());
    }

    @Test
    void theyCannotBePressedByAMacro() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> parse("idle-mode.macro.x=+a -> #iswindows"));
        assertTrue(e.getMessage().contains("built-in"), e.getMessage());
    }
}
