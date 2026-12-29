package mousemaster.platform.macos;

import com.sun.jna.Pointer;
import mousemaster.screen.Rectangle;

import java.util.ArrayList;
import java.util.List;

/** The on screen windows of every application, front to back. */
public final class MacosWindowList {

    private static final CoreFoundation coreFoundation = CoreFoundation.INSTANCE;
    private static final SkyLight skyLight = SkyLight.INSTANCE;

    static final boolean cornerRadiusKnown = SkyLight.hasCornerRadii();

    private static final Pointer ownerProcessIdKey = string("kCGWindowOwnerPID");
    private static final Pointer boundsKey = string("kCGWindowBounds");
    private static final Pointer layerKey = string("kCGWindowLayer");
    private static final Pointer xKey = string("X");
    private static final Pointer yKey = string("Y");
    private static final Pointer widthKey = string("Width");
    private static final Pointer heightKey = string("Height");
    private static final int menuBarLayer =
            CoreGraphics.INSTANCE.CGWindowLevelForKey(CoreGraphics.mainMenuWindowLevelKey);
    private static final int menuBarExtraLayer =
            CoreGraphics.INSTANCE.CGWindowLevelForKey(CoreGraphics.statusWindowLevelKey);

    public record OnScreenWindow(int processId, Rectangle rectangle) {
    }

    private MacosWindowList() {
    }

    private static Pointer string(String value) {
        return coreFoundation.CFStringCreateWithCString(null, value,
                CoreFoundation.utf8Encoding);
    }

    /**
     * Only the normal window layer, which leaves out the menu bar extras, the window
     * server's own indicators and the lock screen, none of which a hint should land on.
     */
    static double cornerRadius(int windowId) {
        Pointer number = coreFoundation.CFNumberCreate(null, CoreFoundation.intType,
                new int[]{windowId});
        Pointer windowIds = coreFoundation.CFArrayCreate(null, new Pointer[]{number}, 1,
                CoreFoundation.typeArrayCallBacks);
        Pointer query = skyLight.SLSWindowQueryWindows(skyLight.SLSMainConnectionID(),
                windowIds, 0);
        Pointer iterator = skyLight.SLSWindowQueryResultCopyWindows(query);
        try {
            if (skyLight.SLSWindowIteratorAdvance(iterator) == 0)
                return 0;
            Pointer radii = skyLight.SLSWindowIteratorGetCornerRadii(iterator);
            try {
                double[] radius = new double[1];
                coreFoundation.CFNumberGetValue(coreFoundation.CFArrayGetValueAtIndex(radii, 0),
                        CoreFoundation.doubleType, radius);
                return radius[0];
            }
            finally {
                coreFoundation.CFRelease(radii);
            }
        }
        finally {
            coreFoundation.CFRelease(iterator);
            coreFoundation.CFRelease(query);
            coreFoundation.CFRelease(windowIds);
            coreFoundation.CFRelease(number);
        }
    }

    public static List<OnScreenWindow> onScreenWindows() {
        Pointer list = CoreGraphics.INSTANCE.CGWindowListCopyWindowInfo(
                CoreGraphics.windowListOnScreenOnly |
                CoreGraphics.windowListExcludeDesktopElements, 0);
        if (list == null)
            return List.of();
        try {
            List<OnScreenWindow> windows = new ArrayList<>();
            long count = coreFoundation.CFArrayGetCount(list);
            for (long index = 0; index < count; index++) {
                Pointer window = coreFoundation.CFArrayGetValueAtIndex(list, index);
                if (integer(window, layerKey) != 0)
                    continue;
                Rectangle rectangle = rectangle(window);
                if (rectangle == null)
                    continue;
                windows.add(new OnScreenWindow(integer(window, ownerProcessIdKey), rectangle));
            }
            return windows;
        }
        finally {
            coreFoundation.CFRelease(list);
        }
    }

    /** The menu bar and its extras are in front of every window, and are no popup. */
    public static List<Rectangle> popupRectangles(int windowId, int processId) {
        Pointer list = CoreGraphics.INSTANCE.CGWindowListCopyWindowInfo(
                CoreGraphics.windowListOnScreenAboveWindow |
                CoreGraphics.windowListExcludeDesktopElements, windowId);
        if (list == null)
            return List.of();
        try {
            List<Rectangle> popupRectangles = new ArrayList<>();
            long count = coreFoundation.CFArrayGetCount(list);
            for (long index = 0; index < count; index++) {
                Pointer window = coreFoundation.CFArrayGetValueAtIndex(list, index);
                int layer = integer(window, layerKey);
                if (integer(window, ownerProcessIdKey) != processId || layer == menuBarLayer ||
                    layer == menuBarExtraLayer)
                    continue;
                Rectangle popupRectangle = rectangle(window);
                if (popupRectangle != null)
                    popupRectangles.add(popupRectangle);
            }
            return popupRectangles;
        }
        finally {
            coreFoundation.CFRelease(list);
        }
    }

    /** The window server gives points, as the accessibility API does. */
    private static Rectangle rectangle(Pointer window) {
        Pointer bounds = coreFoundation.CFDictionaryGetValue(window, boundsKey);
        if (bounds == null)
            return null;
        return MacosScreens.pixelRectangle(real(bounds, xKey), real(bounds, yKey),
                real(bounds, widthKey), real(bounds, heightKey));
    }

    private static int integer(Pointer dictionary, Pointer key) {
        Pointer number = coreFoundation.CFDictionaryGetValue(dictionary, key);
        int[] value = new int[1];
        if (number != null)
            coreFoundation.CFNumberGetValue(number, CoreFoundation.intType, value);
        return value[0];
    }

    private static double real(Pointer dictionary, Pointer key) {
        Pointer number = coreFoundation.CFDictionaryGetValue(dictionary, key);
        double[] value = new double[1];
        if (number != null)
            coreFoundation.CFNumberGetValue(number, CoreFoundation.doubleType, value);
        return value[0];
    }

}
