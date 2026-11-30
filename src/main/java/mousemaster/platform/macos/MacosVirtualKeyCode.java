package mousemaster.platform.macos;

import java.util.HashMap;
import java.util.Map;

/**
 * Maps macOS virtual key codes (CGKeyCode / Carbon kVK_*) to MacosHidUsage so
 * software-injected CGEvent keystrokes use the exact same layout mapping as HID events.
 */
final class MacosVirtualKeyCode {

    private static final long flagAlphaShift = 0x00010000L;
    private static final long flagShift = 0x00020000L;
    private static final long flagControl = 0x00040000L;
    private static final long flagAlternate = 0x00080000L;
    private static final long flagCommand = 0x00100000L;

    private static final Map<Integer, MacosHidUsage> hidUsageByKeyCode = new HashMap<>();

    static {
        // ANSI letters
        hidUsageByKeyCode.put(0x00, MacosHidUsage.a);
        hidUsageByKeyCode.put(0x0B, MacosHidUsage.b);
        hidUsageByKeyCode.put(0x08, MacosHidUsage.c);
        hidUsageByKeyCode.put(0x02, MacosHidUsage.d);
        hidUsageByKeyCode.put(0x0E, MacosHidUsage.e);
        hidUsageByKeyCode.put(0x03, MacosHidUsage.f);
        hidUsageByKeyCode.put(0x05, MacosHidUsage.g);
        hidUsageByKeyCode.put(0x04, MacosHidUsage.h);
        hidUsageByKeyCode.put(0x22, MacosHidUsage.i);
        hidUsageByKeyCode.put(0x26, MacosHidUsage.j);
        hidUsageByKeyCode.put(0x28, MacosHidUsage.k);
        hidUsageByKeyCode.put(0x25, MacosHidUsage.l);
        hidUsageByKeyCode.put(0x2E, MacosHidUsage.m);
        hidUsageByKeyCode.put(0x2D, MacosHidUsage.n);
        hidUsageByKeyCode.put(0x1F, MacosHidUsage.o);
        hidUsageByKeyCode.put(0x23, MacosHidUsage.p);
        hidUsageByKeyCode.put(0x0C, MacosHidUsage.q);
        hidUsageByKeyCode.put(0x0F, MacosHidUsage.r);
        hidUsageByKeyCode.put(0x01, MacosHidUsage.s);
        hidUsageByKeyCode.put(0x11, MacosHidUsage.t);
        hidUsageByKeyCode.put(0x20, MacosHidUsage.u);
        hidUsageByKeyCode.put(0x09, MacosHidUsage.v);
        hidUsageByKeyCode.put(0x0D, MacosHidUsage.w);
        hidUsageByKeyCode.put(0x07, MacosHidUsage.x);
        hidUsageByKeyCode.put(0x10, MacosHidUsage.y);
        hidUsageByKeyCode.put(0x06, MacosHidUsage.z);

        // Numbers
        hidUsageByKeyCode.put(0x12, MacosHidUsage.one);
        hidUsageByKeyCode.put(0x13, MacosHidUsage.two);
        hidUsageByKeyCode.put(0x14, MacosHidUsage.three);
        hidUsageByKeyCode.put(0x15, MacosHidUsage.four);
        hidUsageByKeyCode.put(0x17, MacosHidUsage.five);
        hidUsageByKeyCode.put(0x16, MacosHidUsage.six);
        hidUsageByKeyCode.put(0x1A, MacosHidUsage.seven);
        hidUsageByKeyCode.put(0x1C, MacosHidUsage.eight);
        hidUsageByKeyCode.put(0x19, MacosHidUsage.nine);
        hidUsageByKeyCode.put(0x1D, MacosHidUsage.zero);

        // Control & whitespace
        hidUsageByKeyCode.put(0x24, MacosHidUsage.enter);
        hidUsageByKeyCode.put(0x30, MacosHidUsage.tab);
        hidUsageByKeyCode.put(0x31, MacosHidUsage.space);
        hidUsageByKeyCode.put(0x33, MacosHidUsage.backspace);
        hidUsageByKeyCode.put(0x35, MacosHidUsage.esc);
        hidUsageByKeyCode.put(0x75, MacosHidUsage.del);

        // Punctuation
        hidUsageByKeyCode.put(0x1B, MacosHidUsage.minus);
        hidUsageByKeyCode.put(0x18, MacosHidUsage.equal);
        hidUsageByKeyCode.put(0x21, MacosHidUsage.leftbracket);
        hidUsageByKeyCode.put(0x1E, MacosHidUsage.rightbracket);
        hidUsageByKeyCode.put(0x2A, MacosHidUsage.backslash);
        hidUsageByKeyCode.put(0x29, MacosHidUsage.semicolon);
        hidUsageByKeyCode.put(0x27, MacosHidUsage.quote);
        hidUsageByKeyCode.put(0x32, MacosHidUsage.grave);
        hidUsageByKeyCode.put(0x2B, MacosHidUsage.comma);
        hidUsageByKeyCode.put(0x2F, MacosHidUsage.period);
        hidUsageByKeyCode.put(0x2C, MacosHidUsage.slash);

        // Modifiers
        hidUsageByKeyCode.put(0x39, MacosHidUsage.capslock);
        hidUsageByKeyCode.put(0x38, MacosHidUsage.leftshift);
        hidUsageByKeyCode.put(0x3C, MacosHidUsage.rightshift);
        hidUsageByKeyCode.put(0x3B, MacosHidUsage.leftctrl);
        hidUsageByKeyCode.put(0x3E, MacosHidUsage.rightctrl);
        hidUsageByKeyCode.put(0x3A, MacosHidUsage.leftalt);
        hidUsageByKeyCode.put(0x3D, MacosHidUsage.rightalt);
        hidUsageByKeyCode.put(0x37, MacosHidUsage.leftwin);
        hidUsageByKeyCode.put(0x36, MacosHidUsage.rightwin);

        // Function keys
        hidUsageByKeyCode.put(0x7A, MacosHidUsage.f1);
        hidUsageByKeyCode.put(0x78, MacosHidUsage.f2);
        hidUsageByKeyCode.put(0x63, MacosHidUsage.f3);
        hidUsageByKeyCode.put(0x76, MacosHidUsage.f4);
        hidUsageByKeyCode.put(0x60, MacosHidUsage.f5);
        hidUsageByKeyCode.put(0x61, MacosHidUsage.f6);
        hidUsageByKeyCode.put(0x62, MacosHidUsage.f7);
        hidUsageByKeyCode.put(0x64, MacosHidUsage.f8);
        hidUsageByKeyCode.put(0x65, MacosHidUsage.f9);
        hidUsageByKeyCode.put(0x6D, MacosHidUsage.f10);
        hidUsageByKeyCode.put(0x67, MacosHidUsage.f11);
        hidUsageByKeyCode.put(0x6F, MacosHidUsage.f12);

        // Navigation
        hidUsageByKeyCode.put(0x73, MacosHidUsage.home);
        hidUsageByKeyCode.put(0x74, MacosHidUsage.pageup);
        hidUsageByKeyCode.put(0x77, MacosHidUsage.end);
        hidUsageByKeyCode.put(0x79, MacosHidUsage.pagedown);
        hidUsageByKeyCode.put(0x7B, MacosHidUsage.leftarrow);
        hidUsageByKeyCode.put(0x7C, MacosHidUsage.rightarrow);
        hidUsageByKeyCode.put(0x7D, MacosHidUsage.downarrow);
        hidUsageByKeyCode.put(0x7E, MacosHidUsage.uparrow);

        // Numpad
        hidUsageByKeyCode.put(0x4C, MacosHidUsage.numpadenter);
        hidUsageByKeyCode.put(0x4B, MacosHidUsage.numpaddivide);
        hidUsageByKeyCode.put(0x43, MacosHidUsage.numpadmultiply);
        hidUsageByKeyCode.put(0x4E, MacosHidUsage.numpadsubtract);
        hidUsageByKeyCode.put(0x45, MacosHidUsage.numpadadd);
        hidUsageByKeyCode.put(0x52, MacosHidUsage.numpad0);
        hidUsageByKeyCode.put(0x53, MacosHidUsage.numpad1);
        hidUsageByKeyCode.put(0x54, MacosHidUsage.numpad2);
        hidUsageByKeyCode.put(0x55, MacosHidUsage.numpad3);
        hidUsageByKeyCode.put(0x56, MacosHidUsage.numpad4);
        hidUsageByKeyCode.put(0x57, MacosHidUsage.numpad5);
        hidUsageByKeyCode.put(0x58, MacosHidUsage.numpad6);
        hidUsageByKeyCode.put(0x59, MacosHidUsage.numpad7);
        hidUsageByKeyCode.put(0x5B, MacosHidUsage.numpad8);
        hidUsageByKeyCode.put(0x5C, MacosHidUsage.numpad9);
        hidUsageByKeyCode.put(0x41, MacosHidUsage.numpaddecimal);
    }

    private MacosVirtualKeyCode() {
    }

    static MacosHidUsage hidUsageFromKeyCode(int keyCode) {
        return hidUsageByKeyCode.get(keyCode);
    }

    /** Returns the CGEvent flag mask for a modifier key code, or 0 if not a modifier. */
    static long modifierFlagMask(int keyCode) {
        return switch (keyCode) {
            case 0x39 -> flagAlphaShift;
            case 0x38, 0x3C -> flagShift;
            case 0x3B, 0x3E -> flagControl;
            case 0x3A, 0x3D -> flagAlternate;
            case 0x37, 0x36 -> flagCommand;
            default -> 0L;
        };
    }

}
