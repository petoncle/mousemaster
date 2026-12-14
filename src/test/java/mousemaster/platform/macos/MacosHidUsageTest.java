package mousemaster.platform.macos;

import mousemaster.Key;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MacosHidUsageTest {

    @Test
    void deviceDependentBitsDistinguishLeftAndRightModifiers() {
        long leftCtrlFlags = CoreGraphics.eventFlagMaskControl | 0x1L;
        assertTrue(MacosHidUsage.isModifierFlagSet(Key.leftctrl, leftCtrlFlags));
        assertFalse(MacosHidUsage.isModifierFlagSet(Key.rightctrl, leftCtrlFlags));

        long rightShiftFlags = CoreGraphics.eventFlagMaskShift | 0x4L;
        assertFalse(MacosHidUsage.isModifierFlagSet(Key.leftshift, rightShiftFlags));
        assertTrue(MacosHidUsage.isModifierFlagSet(Key.rightshift, rightShiftFlags));
    }

    @Test
    void fallsBackToPublicModifierFlagsWhenDeviceBitsAreAbsent() {
        assertTrue(MacosHidUsage.isModifierFlagSet(Key.leftctrl, CoreGraphics.eventFlagMaskControl));
        assertTrue(MacosHidUsage.isModifierFlagSet(Key.rightctrl, CoreGraphics.eventFlagMaskControl));
        assertTrue(MacosHidUsage.isModifierFlagSet(Key.leftshift, CoreGraphics.eventFlagMaskShift));
        assertTrue(MacosHidUsage.isModifierFlagSet(Key.rightshift, CoreGraphics.eventFlagMaskShift));
        assertTrue(MacosHidUsage.isModifierFlagSet(Key.leftalt, CoreGraphics.eventFlagMaskAlternate));
        assertTrue(MacosHidUsage.isModifierFlagSet(Key.rightalt, CoreGraphics.eventFlagMaskAlternate));
        assertTrue(MacosHidUsage.isModifierFlagSet(Key.leftwin, CoreGraphics.eventFlagMaskCommand));
        assertTrue(MacosHidUsage.isModifierFlagSet(Key.rightwin, CoreGraphics.eventFlagMaskCommand));
    }

    @Test
    void returnsFalseOnZeroFlagsOrNonModifierKey() {
        assertFalse(MacosHidUsage.isModifierFlagSet(Key.leftctrl, 0L));
        assertFalse(MacosHidUsage.isModifierFlagSet(Key.leftwin, CoreGraphics.eventFlagMaskShift));
        assertFalse(MacosHidUsage.isModifierFlagSet(Key.enter, CoreGraphics.eventFlagMaskCommand));
    }

}
