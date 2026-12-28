package mousemaster.platform.linux;

import com.sun.jna.Callback;
import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.NativeLong;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.NativeLongByReference;
import com.sun.jna.ptr.PointerByReference;

public interface Xlib extends Library {

    Xlib INSTANCE = Native.load("X11", Xlib.class);

    int eventSize = 192;
    int structureNotifyMask = 1 << 17;
    int propertyChangeMask = 1 << 22;
    int configureEventCode = 22;
    int propertyEventCode = 28;
    int clientMessageEventCode = 33;
    int replaceProperty = 0;
    int inputOutput = 1;
    int coreKeyboard = 0x100;

    interface ErrorHandler extends Callback {

        int error(Pointer display, Pointer event);

    }

    Pointer XOpenDisplay(String name);

    Pointer XSetErrorHandler(ErrorHandler errorHandler);

    NativeLong XDefaultRootWindow(Pointer display);

    int XDefaultScreen(Pointer display);

    int XMatchVisualInfo(Pointer display, int screen, int depth, int visualClass,
                         Pointer visualInfo);

    NativeLong XCreateColormap(Pointer display, NativeLong window, Pointer visual, int alloc);

    NativeLong XCreateWindow(Pointer display, NativeLong parent, int x, int y, int width,
                             int height, int borderWidth, int depth, int windowClass,
                             Pointer visual, NativeLong valueMask, Pointer attributes);

    Pointer XCreateGC(Pointer display, NativeLong drawable, NativeLong valueMask,
                      Pointer values);

    int XMapWindow(Pointer display, NativeLong window);

    int XUnmapWindow(Pointer display, NativeLong window);

    int XMoveResizeWindow(Pointer display, NativeLong window, int x, int y, int width,
                          int height);

    int XQueryTree(Pointer display, NativeLong window, NativeLongByReference root,
                   NativeLongByReference parent, PointerByReference children,
                   IntByReference childCount);

    int XGetWindowAttributes(Pointer display, NativeLong window, Pointer attributes);

    int XRaiseWindow(Pointer display, NativeLong window);

    int XRestackWindows(Pointer display, NativeLong[] windows, int windowCount);

    int XSync(Pointer display, boolean discard);

    int XFlush(Pointer display);

    int XPending(Pointer display);

    int XNextEvent(Pointer display, Pointer event);

    boolean XCheckTypedWindowEvent(Pointer display, NativeLong window, int eventCode,
                                   Pointer event);

    int XConnectionNumber(Pointer display);

    int XSelectInput(Pointer display, NativeLong window, NativeLong eventMask);

    /** The caller frees it with XFree. */
    Pointer XGetAtomName(Pointer display, NativeLong atom);

    NativeLong XInternAtom(Pointer display, String name, boolean onlyIfExists);

    int XChangeProperty(Pointer display, NativeLong window, NativeLong property,
                        NativeLong type, int format, int mode, Pointer data, int valueCount);

    /** JNA passes true as -1. The X server refuses that, so delete is 0 or 1. */
    int XGetWindowProperty(Pointer display, NativeLong window, NativeLong property,
                           NativeLong offset, NativeLong length, int delete,
                           NativeLong requestedType, NativeLongByReference type,
                           IntByReference format, NativeLongByReference valueCount,
                           NativeLongByReference remainingByteCount,
                           PointerByReference data);

    int XConvertSelection(Pointer display, NativeLong selection, NativeLong target,
                          NativeLong property, NativeLong requestor, NativeLong time);

    int XSetSelectionOwner(Pointer display, NativeLong selection, NativeLong owner,
                           NativeLong time);

    /** 0 when no window owns the selection. */
    NativeLong XGetSelectionOwner(Pointer display, NativeLong selection);

    int XSendEvent(Pointer display, NativeLong window, boolean propagate, NativeLong eventMask,
                   Pointer event);

    int XGetGeometry(Pointer display, NativeLong drawable, NativeLongByReference root,
                     IntByReference x, IntByReference y, IntByReference width,
                     IntByReference height, IntByReference borderWidth, IntByReference depth);

    boolean XTranslateCoordinates(Pointer display, NativeLong sourceWindow,
                                  NativeLong destinationWindow, int sourceX, int sourceY,
                                  IntByReference destinationX, IntByReference destinationY,
                                  NativeLongByReference child);

    boolean XkbQueryExtension(Pointer display, IntByReference opcode, IntByReference eventBase,
                              IntByReference errorBase, IntByReference majorVersion,
                              IntByReference minorVersion);

    boolean XkbSelectEvents(Pointer display, int deviceId, int changedTypes, int selectedTypes);

    int XkbGetState(Pointer display, int deviceId, Pointer state);

    Pointer XkbGetMap(Pointer display, int components, int deviceId);

    boolean XkbSetMap(Pointer display, int components, Pointer keyboard);

    int XkbGetIndicatorMap(Pointer display, NativeLong indicators, Pointer keyboard);

    boolean XkbSetIndicatorMap(Pointer display, NativeLong indicators, Pointer keyboard);

    int XkbGetCompatMap(Pointer display, int components, Pointer keyboard);

    boolean XkbSetCompatMap(Pointer display, int components, Pointer keyboard,
                            boolean actionsUpdated);

    int XkbGetNames(Pointer display, int names, Pointer keyboard);

    boolean XkbSetNames(Pointer display, int names, int firstKeyType, int keyTypeCount,
                        Pointer keyboard);

    int XkbGetControls(Pointer display, NativeLong controls, Pointer keyboard);

    boolean XkbSetControls(Pointer display, NativeLong controls, Pointer keyboard);

    boolean XkbGetAutoRepeatRate(Pointer display, int deviceId, IntByReference delayMillis,
                                 IntByReference intervalMillis);

    int XFree(Pointer data);

    boolean XQueryPointer(Pointer display, NativeLong window, NativeLongByReference root,
                          NativeLongByReference child, IntByReference rootX,
                          IntByReference rootY, IntByReference windowX, IntByReference windowY,
                          IntByReference mask);

}
