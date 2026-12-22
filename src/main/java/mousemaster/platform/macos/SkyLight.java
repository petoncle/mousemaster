package mousemaster.platform.macos;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Pointer;

/** The private framework of the window server, which knows the radius of the corners of a
 *  window from macOS 26: no public API gives it. */
public interface SkyLight extends Library {

    String path = "/System/Library/PrivateFrameworks/SkyLight.framework/SkyLight";

    SkyLight INSTANCE = Native.load(path, SkyLight.class);

    int SLSMainConnectionID();

    Pointer SLSWindowQueryWindows(int connection, Pointer windowIds, int options);

    Pointer SLSWindowQueryResultCopyWindows(Pointer query);

    /** A C bool. */
    byte SLSWindowIteratorAdvance(Pointer iterator);

    /** The radii of the four corners, from macOS 26. */
    Pointer SLSWindowIteratorGetCornerRadii(Pointer iterator);

    static boolean hasCornerRadii() {
        try {
            NativeLibrary.getInstance(path).getFunction("SLSWindowIteratorGetCornerRadii");
            return true;
        }
        catch (UnsatisfiedLinkError e) {
            return false;
        }
    }

}
