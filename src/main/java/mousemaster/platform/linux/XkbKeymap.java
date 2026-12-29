package mousemaster.platform.linux;

import com.sun.jna.Pointer;
import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.keyboard.KeyboardLayout.KeyText;
import mousemaster.keyboard.KeyboardLayout.KeyboardLayoutKey;
import mousemaster.keyboard.KeyboardLayout.ModifierState;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.Stream;

final class XkbKeymap {

    private static final Xkbcommon xkb = Xkbcommon.INSTANCE;
    static final Pointer context = xkb.xkb_context_new(0);

    private static final String defaultLocale = "en_US.UTF-8";
    private static final String locale =
            Stream.of("LC_ALL", "LC_CTYPE", "LANG").map(System::getenv)
                  .filter(value -> value != null && !value.isEmpty()).findFirst()
                  .orElse(defaultLocale);
    private static final int firstDeadKeysym = 0xfe50;
    private static final int lastDeadKeysym = 0xfe93;
    private static final int altgrKeysym = 0xfe03;
    private static final int keycodeOffset = 8;
    private static final int maxTextByteCount = 256;
    private static final char firstCharacterAfterCyrillic = '\u0530';
    private static final Map<ModifierState, List<Integer>> pressedKeyCodesByModifierState =
            new EnumMap<>(Map.of(ModifierState.NONE, List.of(),
                    ModifierState.SHIFT, List.of(LinuxKeyCode.leftshift),
                    ModifierState.CAPSLOCK, List.of(LinuxKeyCode.capslock),
                    ModifierState.SHIFT_CAPSLOCK,
                    List.of(LinuxKeyCode.capslock, LinuxKeyCode.leftshift),
                    ModifierState.ALTGR, List.of(LinuxKeyCode.rightalt),
                    ModifierState.SHIFT_ALTGR,
                    List.of(LinuxKeyCode.rightalt, LinuxKeyCode.leftshift),
                    ModifierState.CAPSLOCK_ALTGR,
                    List.of(LinuxKeyCode.capslock, LinuxKeyCode.rightalt)));

    private final Pointer keymap;
    private final List<String> layoutNames;
    private final Map<Integer, KeyboardLayout> keyboardLayoutByIndex = new HashMap<>();

    XkbKeymap(Pointer keymap) {
        this.keymap = keymap;
        layoutNames = IntStream.range(0, xkb.xkb_keymap_num_layouts(keymap))
                               .mapToObj(layoutIndex -> xkb.xkb_keymap_layout_get_name(keymap,
                                       layoutIndex))
                               .toList();
    }

    List<String> layoutNames() {
        return layoutNames;
    }

    /** Null when the system does not have the layout. */
    static XkbKeymap keymapOfLayout(String layout, String variant, String options) {
        Pointer keymap = xkb.xkb_keymap_new_from_names(context,
                new String[] { null, null, layout, variant, options }, 0);
        return keymap == null ? null : new XkbKeymap(keymap);
    }

    void dispose() {
        xkb.xkb_keymap_unref(keymap);
    }

    KeyboardLayout keyboardLayout(int layoutIndex) {
        // The index can still be that of a layout that the user removed. It then wraps around.
        return keyboardLayoutByIndex.computeIfAbsent(
                layoutIndex % layoutNames.size(), this::createKeyboardLayout);
    }

    private KeyboardLayout createKeyboardLayout(int layoutIndex) {
        Map<Integer, Map<ModifierState, KeyText>> keyTextByModifierStateByKeyCode =
                new HashMap<>();
        Pointer composeTable = xkb.xkb_compose_table_new_from_locale(context, locale, 0);
        if (composeTable == null)
            composeTable = xkb.xkb_compose_table_new_from_locale(context, defaultLocale, 0);
        Pointer composeState =
                composeTable == null ? null : xkb.xkb_compose_state_new(composeTable, 0);
        pressedKeyCodesByModifierState.forEach((modifierState, pressedKeyCodes) -> {
            Pointer state = xkb.xkb_state_new(keymap);
            xkb.xkb_state_update_mask(state, 0, 0, 0, 0, 0, layoutIndex);
            if (!pressedKeyCodes.contains(LinuxKeyCode.rightalt) ||
                xkb.xkb_state_key_get_one_sym(state, LinuxKeyCode.rightalt + keycodeOffset) ==
                altgrKeysym) {
                for (int keyCode : pressedKeyCodes)
                    xkb.xkb_state_update_key(state, keyCode + keycodeOffset,
                            Xkbcommon.pressedDirection);
                for (int keyCode : LinuxKeyCode.characterKeyCodes) {
                    KeyText keyText = keyText(state, keyCode, composeState);
                    if (keyText != null)
                        keyTextByModifierStateByKeyCode.computeIfAbsent(keyCode,
                                _ -> new EnumMap<>(ModifierState.class))
                                         .put(modifierState, keyText);
                }
            }
            xkb.xkb_state_unref(state);
        });
        xkb.xkb_compose_state_unref(composeState);
        xkb.xkb_compose_table_unref(composeTable);
        List<KeyboardLayoutKey> keys = new ArrayList<>();
        keyTextByModifierStateByKeyCode.forEach((keyCode, keyTextByModifierState) -> {
            KeyText keyText = keyTextByModifierState.get(ModifierState.NONE);
            if (keyText != null)
                keys.add(new KeyboardLayoutKey(LinuxKeyCode.scanCodeFromKeyCode(keyCode), null,
                        Key.ofCharacter(keyText.text()), keyTextByModifierState, null));
        });
        String name = layoutNames.get(layoutIndex);
        return new KeyboardLayout(name, name, null, null, null, false, keys);
    }

    private static KeyText keyText(Pointer state, int keyCode, Pointer composeState) {
        int keysym = xkb.xkb_state_key_get_one_sym(state, keyCode + keycodeOffset);
        if (keysym >= firstDeadKeysym && keysym <= lastDeadKeysym) {
            if (composeState == null)
                return null;
            Map<String, String> deadKeyTable = deadKeyTable(keysym, composeState);
            String accent = composedText(composeState, keysym, keysym);
            if (accent == null)
                accent = deadKeyTable.get(" ");
            return accent == null ? null : new KeyText(accent, deadKeyTable);
        }
        byte[] text = new byte[maxTextByteCount];
        int length = xkb.xkb_state_key_get_utf8(state, keyCode + keycodeOffset, text,
                text.length);
        return length == 0 || Character.isISOControl(text[0]) ? null :
                new KeyText(new String(text, 0, length, StandardCharsets.UTF_8), null);
    }

    private static Map<String, String> deadKeyTable(int deadKeysym, Pointer composeState) {
        Map<String, String> deadKeyTable = new HashMap<>();
        for (char character = ' '; character < firstCharacterAfterCyrillic; character++) {
            if (character != ' ' && !Character.isLetter(character))
                continue;
            String text = composedText(composeState, deadKeysym,
                    xkb.xkb_utf32_to_keysym(character));
            if (text != null)
                deadKeyTable.put(String.valueOf(character), text);
        }
        return deadKeyTable;
    }

    private static String composedText(Pointer composeState, int firstKeysym, int secondKeysym) {
        xkb.xkb_compose_state_reset(composeState);
        xkb.xkb_compose_state_feed(composeState, firstKeysym);
        xkb.xkb_compose_state_feed(composeState, secondKeysym);
        if (xkb.xkb_compose_state_get_status(composeState) != Xkbcommon.composed)
            return null;
        byte[] text = new byte[maxTextByteCount];
        int length = xkb.xkb_compose_state_get_utf8(composeState, text, text.length);
        return new String(text, 0, length, StandardCharsets.UTF_8);
    }

}
