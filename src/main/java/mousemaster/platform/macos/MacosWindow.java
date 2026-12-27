package mousemaster.platform.macos;

import com.sun.jna.Pointer;
import mousemaster.qt.TransparentWindow;

/**
 * The overlay properties of a window, the counterpart of the extended styles Windows
 * applies: above every other window, on every space, and never hit by the mouse.
 */
public final class MacosWindow {

    private static final ObjectiveC objectiveC = ObjectiveC.INSTANCE;
    private static final Pointer window = objectiveC.sel_registerName("window");
    private static final Pointer setLevel = objectiveC.sel_registerName("setLevel:");
    private static final Pointer setCollectionBehavior =
            objectiveC.sel_registerName("setCollectionBehavior:");
    private static final Pointer setIgnoresMouseEvents =
            objectiveC.sel_registerName("setIgnoresMouseEvents:");
    /** macOS derives a window's shadow from its alpha, so hints would each cast one. */
    private static final Pointer setHasShadow =
            objectiveC.sel_registerName("setHasShadow:");
    /** macOS zooms a window in from the screen's center when it is shown and fades it out when
     *  it is hidden, so an indicator would slide in and linger. */
    private static final Pointer setAnimationBehavior =
            objectiveC.sel_registerName("setAnimationBehavior:");
    private static final Pointer setSharingType =
            objectiveC.sel_registerName("setSharingType:");
    private static final Pointer orderFront = objectiveC.sel_registerName("orderFront:");

    private static final Pointer sharedApplication =
            objectiveC.sel_registerName("sharedApplication");
    private static final Pointer setActivationPolicy =
            objectiveC.sel_registerName("setActivationPolicy:");

    private static final long accessoryPolicy = 1;
    private static final long screenSaverLevel = 1000;
    public static final long zoomWindowLevel = screenSaverLevel - 2;
    public static final long belowOverlayLevel = screenSaverLevel - 1;
    public static final long aboveOverlayLevel = screenSaverLevel + 1;
    private static final long canJoinAllSpaces = 1;
    private static final long stationary = 1 << 4;
    private static final long fullScreenAuxiliary = 1 << 8;
    private static final long sharingNone = 0;
    private static final long sharingReadOnly = 1;
    private static final long animationBehaviorNone = 2;

    private MacosWindow() {
    }

    /** The window must be shown once for winId to have a window behind it. */
    public static Pointer nsWindow(TransparentWindow overlayWindow) {
        return objectiveC.objc_msgSend(new Pointer(overlayWindow.winId()), window);
    }

    /**
     * A regular application shows a Dock icon and takes the foreground when it shows a window.
     * Must run before the first window is shown, or the application activates once anyway.
     */
    public static void makeAccessoryApplication() {
        Pointer application = objectiveC.objc_msgSend(
                objectiveC.objc_getClass("NSApplication"), sharedApplication);
        objectiveC.objc_msgSend(application, setActivationPolicy, accessoryPolicy);
    }

    public static void applyOverlayProperties(TransparentWindow overlayWindow) {
        applyOverlayProperties(overlayWindow, screenSaverLevel);
    }

    /** The zoom goes below the overlays it magnifies the screen for, and the indicator layers
     *  below the overlay or above it. */
    public static void applyOverlayProperties(TransparentWindow overlayWindow, long level) {
        Pointer nsWindow = nsWindow(overlayWindow);
        if (nsWindow == null)
            return;
        objectiveC.objc_msgSend(nsWindow, setLevel, level);
        objectiveC.objc_msgSend(nsWindow, setCollectionBehavior,
                canJoinAllSpaces | stationary | fullScreenAuxiliary);
        objectiveC.objc_msgSend(nsWindow, setIgnoresMouseEvents, 1);
        objectiveC.objc_msgSend(nsWindow, setHasShadow, 0);
        objectiveC.objc_msgSend(nsWindow, setAnimationBehavior, animationBehaviorNone);
    }

    /** QWindow.raise also activates the application. */
    public static void orderFront(TransparentWindow overlayWindow) {
        objectiveC.objc_msgSend(nsWindow(overlayWindow), orderFront, Pointer.NULL);
    }

    public static void setExcludedFromCapture(TransparentWindow overlayWindow, boolean excluded) {
        Pointer nsWindow = nsWindow(overlayWindow);
        if (nsWindow == null)
            return;
        objectiveC.objc_msgSend(nsWindow, setSharingType,
                excluded ? sharingNone : sharingReadOnly);
    }

}
