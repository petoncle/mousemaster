package mousemaster.platform.linux;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.NativeLong;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;

public interface Xext extends Library {

    Xext INSTANCE = Native.load("Xext", Xext.class);

    int inputShape = 2;

    int XShmAttach(Pointer display, Pointer segment);

    int XShmDetach(Pointer display, Pointer segment);

    Pointer XShmCreateImage(Pointer display, Pointer visual, int depth, int format,
                            Pointer data, Pointer segment, int width, int height);

    int XShmPutImage(Pointer display, NativeLong drawable, Pointer graphicsContext,
                     Pointer image, int sourceX, int sourceY, int x, int y, int width,
                     int height, boolean sendEvent);

    boolean XShmGetImage(Pointer display, NativeLong drawable, Pointer image, int x, int y,
                         NativeLong planeMask);

    /** The caller frees them with XFree. */
    Pointer XShapeGetRectangles(Pointer display, NativeLong window, int shape,
                                IntByReference rectangleCount, IntByReference order);

}
