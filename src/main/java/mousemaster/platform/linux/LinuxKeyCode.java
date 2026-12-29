package mousemaster.platform.linux;

import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyboardLayout;

import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/**
 * The key code of a key that types a character is its PS/2 scan code, except for the extra keys of
 * Japanese and Brazilian keyboards.
 */
final class LinuxKeyCode {

    private static final int leftctrl = 29;
    static final int leftshift = 42;
    private static final int rightshift = 54;
    private static final int leftalt = 56;
    static final int capslock = 58;
    private static final int rightctrl = 97;
    static final int rightalt = 100;
    static final int leftwin = 125;
    static final int rightwin = 126;
    private static final int f14 = 184;
    private static final int f15 = 185;
    private static final int f16 = 186;
    static final List<Integer> modifierKeyCodes =
            List.of(leftshift, rightshift, leftctrl, rightctrl, leftalt, rightalt, leftwin,
                    rightwin);
    static final List<Integer> unusedKeyCodes = List.of(f15, f14, f16);
    /** The first and the last letter of each row of a US keyboard. */
    private static final List<Integer> rowEndLetterKeyCodes = List.of(16, 25, 30, 38, 44, 50);

    private static final Map<Integer, Key> keyByKeyCode = Map.ofEntries(
            Map.entry(1, Key.esc), Map.entry(14, Key.backspace), Map.entry(15, Key.tab),
            Map.entry(28, Key.enter), Map.entry(leftctrl, Key.leftctrl),
            Map.entry(leftshift, Key.leftshift), Map.entry(rightshift, Key.rightshift),
            Map.entry(55, Key.numpadmultiply),
            Map.entry(leftalt, Key.leftalt), Map.entry(57, Key.space),
            Map.entry(capslock, Key.capslock), Map.entry(59, Key.f1), Map.entry(60, Key.f2),
            Map.entry(61, Key.f3), Map.entry(62, Key.f4), Map.entry(63, Key.f5),
            Map.entry(64, Key.f6), Map.entry(65, Key.f7), Map.entry(66, Key.f8),
            Map.entry(67, Key.f9), Map.entry(68, Key.f10), Map.entry(69, Key.numlock),
            Map.entry(70, Key.scrolllock), Map.entry(71, Key.numpad7), Map.entry(72, Key.numpad8),
            Map.entry(73, Key.numpad9), Map.entry(74, Key.numpadsubtract),
            Map.entry(75, Key.numpad4), Map.entry(76, Key.numpad5), Map.entry(77, Key.numpad6),
            Map.entry(78, Key.numpadadd), Map.entry(79, Key.numpad1), Map.entry(80, Key.numpad2),
            Map.entry(81, Key.numpad3), Map.entry(82, Key.numpad0),
            Map.entry(83, Key.numpaddecimal), Map.entry(87, Key.f11), Map.entry(88, Key.f12),
            Map.entry(96, Key.numpadenter), Map.entry(rightctrl, Key.rightctrl),
            Map.entry(98, Key.numpaddivide), Map.entry(99, Key.printscreen),
            Map.entry(rightalt, Key.rightalt), Map.entry(102, Key.home),
            Map.entry(103, Key.uparrow), Map.entry(104, Key.pageup), Map.entry(105, Key.leftarrow),
            Map.entry(106, Key.rightarrow), Map.entry(107, Key.end), Map.entry(108, Key.downarrow),
            Map.entry(109, Key.pagedown), Map.entry(110, Key.insert), Map.entry(111, Key.del),
            Map.entry(119, Key.pause), Map.entry(leftwin, Key.leftwin),
            Map.entry(rightwin, Key.rightwin), Map.entry(127, Key.menu),
            Map.entry(183, Key.f13), Map.entry(f14, Key.f14), Map.entry(f15, Key.f15),
            Map.entry(f16, Key.f16), Map.entry(187, Key.f17), Map.entry(188, Key.f18),
            Map.entry(189, Key.f19), Map.entry(190, Key.f20), Map.entry(191, Key.f21),
            Map.entry(192, Key.f22), Map.entry(193, Key.f23), Map.entry(194, Key.f24));
    private static final Map<Integer, Integer> scanCodeByKeyCode = Map.of(89, 0x73, 124, 0x7D);
    /** The scan codes of the extra keys are the key codes of other keys. */
    static final List<Integer> characterKeyCodes =
            IntStream.range(1, 128)
                     .filter(keyCode -> !keyByKeyCode.containsKey(keyCode) &&
                                        !scanCodeByKeyCode.containsValue(keyCode))
                     .boxed().toList();
    private static final Map<Key, Integer> keyCodeByKey = new HashMap<>();
    private static final Map<Integer, Integer> keyCodeByScanCode = new HashMap<>();

    static {
        keyByKeyCode.forEach((keyCode, key) -> keyCodeByKey.put(key, keyCode));
        scanCodeByKeyCode.forEach(
                (keyCode, scanCode) -> keyCodeByScanCode.put(scanCode, keyCode));
    }

    private LinuxKeyCode() {
    }

    static Key keyFromKeyCode(int keyCode, KeyboardLayout keyboardLayout) {
        return characterKeyCodes.contains(keyCode) ?
                keyboardLayout.keyFromScanCode(scanCodeFromKeyCode(keyCode)) :
                keyByKeyCode.get(keyCode);
    }

    static int scanCodeFromKeyCode(int keyCode) {
        return scanCodeByKeyCode.getOrDefault(keyCode, keyCode);
    }

    /** -1 when the layout does not have the key. */
    static int keyCodeFromKey(Key key, KeyboardLayout keyboardLayout) {
        if (keyCodeByKey.containsKey(key))
            return keyCodeByKey.get(key);
        int scanCode = keyboardLayout.scanCode(key);
        return keyCodeByScanCode.getOrDefault(scanCode, scanCode);
    }

    static boolean hasKeyboardKey(BitSet keyCodes) {
        return keyByKeyCode.keySet().stream().anyMatch(keyCodes::get);
    }

    static boolean hasLetters(BitSet keyCodes) {
        return rowEndLetterKeyCodes.stream().allMatch(keyCodes::get);
    }

}
