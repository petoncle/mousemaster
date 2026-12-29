package mousemaster;

import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.platform.macos.CoreGraphics;
import mousemaster.platform.macos.MacosHidUsage;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MacosHidUsageTest {

    /** Scan codes and keys are repeated on purpose, and the first declaration is what wins. */
    @Test
    void everyUsageIsUnique() {
        Map<Integer, MacosHidUsage> first = new HashMap<>();
        List<String> repeated = new ArrayList<>();
        for (MacosHidUsage hidUsage : MacosHidUsage.values()) {
            MacosHidUsage other = first.put(hidUsage.usage, hidUsage);
            if (other != null)
                repeated.add(other + " and " + hidUsage + " share " + hidUsage.usage);
        }
        assertEquals(List.of(), repeated);
    }

    @Test
    void theKeypadEnterIsNotEnter() {
        KeyboardLayout usQwerty = KeyboardLayout.keyboardLayoutFromName("00000409");
        assertEquals(Key.enter,
                MacosHidUsage.keyFromHidEvent(MacosHidUsage.keyboardPage, 0x28, usQwerty));
        assertEquals(Key.numpadenter,
                MacosHidUsage.keyFromHidEvent(MacosHidUsage.keyboardPage, 0x58, usQwerty));
        assertEquals(MacosHidUsage.enter, MacosHidUsage.hidUsageFromKey(Key.enter, usQwerty));
        assertEquals(MacosHidUsage.numpadenter,
                MacosHidUsage.hidUsageFromKey(Key.numpadenter, usQwerty));
        // kVK_ANSI_KeypadEnter.
        assertEquals(Key.numpadenter, MacosHidUsage.keyFromVirtualKeyCode(0x4C, usQwerty));
    }

    /** 0x0C is kVK_ANSI_Q, the key right of tab. */
    @Test
    void aVirtualKeyCodeFollowsTheLayout() {
        KeyboardLayout frAzerty = KeyboardLayout.keyboardLayout("0000040C", null);
        assertEquals(Key.ofName("a"), MacosHidUsage.keyFromVirtualKeyCode(0x0C, frAzerty));
    }

    /** 0x2 is the bit of the left shift, and 0x4 the bit of the right shift. */
    @Test
    void aModifierIsSetWithOnlyTheBitOfEitherSide() {
        assertTrue(MacosHidUsage.isModifierFlagSet(Key.leftshift,
                CoreGraphics.eventFlagMaskShift));
        assertFalse(MacosHidUsage.isModifierFlagSet(Key.leftshift,
                CoreGraphics.eventFlagMaskShift | 0x4L));
        assertTrue(MacosHidUsage.isModifierFlagSet(Key.leftshift,
                CoreGraphics.eventFlagMaskShift | 0x2L | 0x4L));
    }

}
