package mousemaster.platform.macos;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MacosHidUsageTest {

    @Test
    void swapsGraveAndNonUsBackslashOnlyOnAppleIsoKeyboardPage() {
        assertEquals(MacosHidUsage.grave.usage,
                MacosHidUsage.normalizeAppleIsoUsage(MacosHidUsage.keyboardPage,
                        MacosHidUsage.nonusbackslash.usage, true));
        assertEquals(MacosHidUsage.nonusbackslash.usage,
                MacosHidUsage.normalizeAppleIsoUsage(MacosHidUsage.keyboardPage,
                        MacosHidUsage.grave.usage, true));

        assertEquals(MacosHidUsage.grave.usage,
                MacosHidUsage.normalizeAppleIsoUsage(MacosHidUsage.keyboardPage,
                        MacosHidUsage.grave.usage, false));
        assertEquals(MacosHidUsage.nonusbackslash.usage,
                MacosHidUsage.normalizeAppleIsoUsage(MacosHidUsage.keyboardPage,
                        MacosHidUsage.nonusbackslash.usage, false));

        assertEquals(MacosHidUsage.grave.usage,
                MacosHidUsage.normalizeAppleIsoUsage(0x0C,
                        MacosHidUsage.grave.usage, true));
        assertEquals(MacosHidUsage.backslash.usage,
                MacosHidUsage.normalizeAppleIsoUsage(MacosHidUsage.keyboardPage,
                        MacosHidUsage.backslash.usage, true));
    }

}
