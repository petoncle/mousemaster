package mousemaster.platform.linux;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.NativeLong;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;

public interface Xrandr extends Library {

    Xrandr INSTANCE = Native.load("Xrandr", Xrandr.class);

    Pointer XRRGetMonitors(Pointer display, NativeLong window, boolean onlyActive,
                           IntByReference monitorCount);

    void XRRFreeMonitors(Pointer monitors);

    int XRRQueryExtension(Pointer display, IntByReference eventBase, IntByReference errorBase);

    void XRRSelectInput(Pointer display, NativeLong window, int mask);

}
