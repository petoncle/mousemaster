package mousemaster.platform.macos;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Pointer;

/** The private framework of the window server, for what no public API gives. */
public interface SkyLight extends Library {

    String path = "/System/Library/PrivateFrameworks/SkyLight.framework/SkyLight";

    SkyLight INSTANCE = Native.load(path, SkyLight.class);

    int SLSMainConnectionID();

    /** 0 on success. */
    int SLSSetConnectionProperty(int connection, int targetConnection, Pointer key,
                                 Pointer value);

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
