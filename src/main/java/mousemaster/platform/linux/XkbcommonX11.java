package mousemaster.platform.linux;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;

public interface XkbcommonX11 extends Library {

    XkbcommonX11 INSTANCE = Native.load("xkbcommon-x11", XkbcommonX11.class);

    int xkb_x11_setup_xkb_extension(Pointer connection, short majorVersion, short minorVersion,
                                    int flags, Pointer serverMajorVersion,
                                    Pointer serverMinorVersion, Pointer eventBase,
                                    Pointer errorBase);

    int xkb_x11_get_core_keyboard_device_id(Pointer connection);

    Pointer xkb_x11_keymap_new_from_device(Pointer context, Pointer connection, int deviceId,
                                           int flags);

}
