package mousemaster.platform.linux;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;

public interface Xkbcommon extends Library {

    Xkbcommon INSTANCE = Native.load("xkbcommon", Xkbcommon.class);

    int textFormat = 1;
    int composed = 2;
    int pressedDirection = 1;

    Pointer xkb_context_new(int flags);

    Pointer xkb_keymap_new_from_string(Pointer context, String text, int format, int flags);

    /** The names are the rules, the model, the layout, the variant and the options. */
    Pointer xkb_keymap_new_from_names(Pointer context, String[] names, int flags);

    void xkb_keymap_unref(Pointer keymap);

    String xkb_keymap_layout_get_name(Pointer keymap, int layoutIndex);

    int xkb_keymap_num_layouts(Pointer keymap);

    Pointer xkb_state_new(Pointer keymap);

    void xkb_state_unref(Pointer state);

    int xkb_state_update_mask(Pointer state, int pressedModifiers, int latchedModifiers,
                              int lockedModifiers, int pressedLayout, int latchedLayout,
                              int lockedLayout);

    int xkb_state_update_key(Pointer state, int keycode, int direction);

    int xkb_state_key_get_one_sym(Pointer state, int keycode);

    int xkb_state_key_get_utf8(Pointer state, int keycode, byte[] buffer, long size);

    int xkb_utf32_to_keysym(int character);

    Pointer xkb_compose_table_new_from_locale(Pointer context, String locale, int flags);

    void xkb_compose_table_unref(Pointer table);

    Pointer xkb_compose_state_new(Pointer table, int flags);

    void xkb_compose_state_unref(Pointer state);

    void xkb_compose_state_reset(Pointer state);

    int xkb_compose_state_feed(Pointer state, int keysym);

    int xkb_compose_state_get_status(Pointer state);

    int xkb_compose_state_get_utf8(Pointer state, byte[] buffer, long size);

}
