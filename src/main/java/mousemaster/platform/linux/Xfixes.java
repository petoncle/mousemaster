package mousemaster.platform.linux;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.NativeLong;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;

public interface Xfixes extends Library {

    Xfixes INSTANCE = Native.load("Xfixes", Xfixes.class);

    int ownerChangeMask = 1;
    int ownerWindowDestroyedMask = 2;
    int ownerClientClosedMask = 4;

    boolean XFixesQueryExtension(Pointer display, IntByReference eventBase,
                                 IntByReference errorBase);

    void XFixesSelectSelectionInput(Pointer display, NativeLong window, NativeLong selection,
                                    NativeLong eventMask);

    void XFixesSelectCursorInput(Pointer display, NativeLong window, NativeLong eventMask);

    /** The caller frees it with XFree. */
    Pointer XFixesGetCursorImage(Pointer display);

    NativeLong XFixesCreateRegion(Pointer display, Pointer rectangles, int rectangleCount);

    void XFixesDestroyRegion(Pointer display, NativeLong region);

    void XFixesSetWindowShapeRegion(Pointer display, NativeLong window, int shape, int x,
                                    int y, NativeLong region);

}
