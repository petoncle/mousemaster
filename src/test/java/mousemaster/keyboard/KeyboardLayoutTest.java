package mousemaster.keyboard;

import mousemaster.platform.macos.MacosHidUsage;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class KeyboardLayoutTest {

    @Test
    void theTextsOfTheInputSourceComeBeforeItsName() {
        assertEquals("de-CH-t-k0-osx", macosKeyboardLayoutIdentifier("German", "de-CH-t-k0-osx"));
    }

    /** French - numerical types the same texts as French and the Belgian layouts. */
    @Test
    void theNameOfTheInputSourceChoosesBetweenLayoutsThatTypeTheSame() {
        assertEquals("fr-t-k0-osx-var",
                macosKeyboardLayoutIdentifier("French-numerical", "fr-t-k0-osx-var"));
    }

    /** No macOS layout is named ABC, and U.S. types the same texts as Australian. */
    @Test
    void aShortNameChoosesWhenNoLayoutHasTheNameOfTheInputSource() {
        assertEquals("en-t-k0-osx", macosKeyboardLayoutIdentifier("ABC", "en-t-k0-osx"));
    }

    /** The layout of an input source whose keys type as the layout of keysIdentifier. */
    private static String macosKeyboardLayoutIdentifier(String inputSourceName,
                                                        String keysIdentifier) {
        KeyboardLayout keysKeyboardLayout = KeyboardLayout.keyboardLayoutFromName(keysIdentifier);
        Map<Set<Key>, Map<Integer, String>> typedTextByScanCodeByModifierKeys = new HashMap<>();
        for (Set<Key> modifierKeys : List.of(Set.<Key>of(), Set.of(Key.leftshift),
                Set.of(Key.leftalt), Set.of(Key.leftshift, Key.leftalt))) {
            Map<Integer, String> typedTextByScanCode = new HashMap<>();
            for (MacosHidUsage usage : MacosHidUsage.byVirtualKeyCode.values()) {
                if (usage.key != null)
                    continue;
                Key key = keysKeyboardLayout.keyFromScanCode(usage.scanCode);
                String typedText =
                        key == null ? null : keysKeyboardLayout.typedText(key, modifierKeys, false);
                if (typedText != null)
                    typedTextByScanCode.put(usage.scanCode, typedText);
            }
            typedTextByScanCodeByModifierKeys.put(modifierKeys, typedTextByScanCode);
        }
        return KeyboardLayout.macosKeyboardLayoutFromTypedTexts(inputSourceName,
                typedTextByScanCodeByModifierKeys).identifier();
    }
}
