package mousemaster.platform.linux;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.NativeLong;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.NativeLongByReference;
import com.sun.jna.ptr.PointerByReference;

public interface Xi extends Library {

    Xi INSTANCE = Native.load("Xi", Xi.class);

    /** The caller frees them with XFreeDeviceList. */
    Pointer XListInputDevices(Pointer display, IntByReference deviceCount);

    void XFreeDeviceList(Pointer devices);

    int XIGetProperty(Pointer display, int deviceId, NativeLong property, NativeLong offset,
                      NativeLong length, int delete, NativeLong requestedType,
                      NativeLongByReference type, IntByReference format,
                      NativeLongByReference valueCount, NativeLongByReference remainingByteCount,
                      PointerByReference data);

}
