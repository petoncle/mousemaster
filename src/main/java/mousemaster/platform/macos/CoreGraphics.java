package mousemaster.platform.macos;

import com.sun.jna.Callback;
import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;

public interface CoreGraphics extends Library {

    CoreGraphics INSTANCE = Native.load("CoreGraphics", CoreGraphics.class);

    int hidEventTap = 0;
    int sessionEventTap = 1;
    int headInsertEventTap = 0;
    int eventTapOptionDefault = 0;
    int eventTapOptionListenOnly = 1;

    int leftMouseDown = 1;
    int leftMouseUp = 2;
    int rightMouseDown = 3;
    int rightMouseUp = 4;
    int mouseMoved = 5;
    int leftMouseDragged = 6;
    int rightMouseDragged = 7;
    int keyDown = 10;
    int keyUp = 11;
    int flagsChanged = 12;
    int scrollWheel = 22;
    int otherMouseDown = 25;
    int otherMouseUp = 26;
    int otherMouseDragged = 27;

    int leftButton = 0;
    int rightButton = 1;
    int centerButton = 2;

    int scrollEventUnitPixel = 0;

    int hidSystemState = 1;

    @Structure.FieldOrder({"x", "y"})
    class CGPoint extends Structure {
        public double x;
        public double y;

        public static class ByValue extends CGPoint implements Structure.ByValue {
            public ByValue(double x, double y) {
                this.x = x;
                this.y = y;
            }
        }
    }

    @Structure.FieldOrder({"x", "y", "width", "height"})
    class CGRect extends Structure {
        public double x;
        public double y;
        public double width;
        public double height;

        public static class ByValue extends CGRect implements Structure.ByValue {
            public ByValue() {
            }

            public ByValue(double x, double y, double width, double height) {
                this.x = x;
                this.y = y;
                this.width = width;
                this.height = height;
            }
        }
    }

    int CGMainDisplayID();

    int CGDisplayHideCursor(int display);

    int CGDisplayShowCursor(int display);

    int CGWarpMouseCursorPosition(CGPoint.ByValue point);

    int CGAssociateMouseAndMouseCursorPosition(boolean connected);

    boolean CGEventSourceButtonState(int stateId, int button);

    long CGEventSourceFlagsState(int stateId);

    /** The session of the caller, or null when it has no quartz session. */
    Pointer CGSessionCopyCurrentDictionary();

    /** Counts the cursor changes. Undocumented, but the cursor itself is a round trip to read. */
    int CGSCurrentCursorSeed();

    int alphaNoneSkipLast = 5;

    Pointer CGColorSpaceCreateDeviceRGB();

    void CGColorSpaceRelease(Pointer colorSpace);

    Pointer CGBitmapContextCreate(Pointer data, long width, long height,
                                  long bitsPerComponent, long bytesPerRow,
                                  Pointer colorSpace, int bitmapInfo);

    void CGContextDrawImage(Pointer context, CGRect.ByValue rectangle, Pointer image);

    void CGContextRelease(Pointer context);

    long CGImageGetWidth(Pointer image);

    long CGImageGetHeight(Pointer image);

    boolean CGRectMakeWithDictionaryRepresentation(Pointer dictionary, CGRect rectangle);

    int alphaNone = 0;
    int renderingIntentDefault = 0;

    Pointer CGDataProviderCreateWithCFData(Pointer data);

    void CGDataProviderRelease(Pointer provider);

    Pointer CGImageCreate(long width, long height, long bitsPerComponent, long bitsPerPixel,
                          long bytesPerRow, Pointer colorSpace, int bitmapInfo, Pointer provider,
                          Pointer decode, boolean shouldInterpolate, int intent);

    int windowListOnScreenOnly = 1;
    int windowListOnScreenAboveWindow = 2;
    int windowListOnScreenBelowWindow = 4;
    int windowListExcludeDesktopElements = 16;

    int windowImageDefault = 0;

    /** The on screen windows, front to back. */
    Pointer CGWindowListCopyWindowInfo(int option, int relativeToWindow);

    int mainMenuWindowLevelKey = 8;
    int statusWindowLevelKey = 9;

    int CGWindowLevelForKey(int key);

    /**
     * Obsoleted in the headers since macOS 15 in favor of ScreenCaptureKit, whose frames
     * only arrive through an Objective-C protocol, but still exported and still working.
     */
    Pointer CGWindowListCreateImage(CGRect.ByValue bounds, int option,
                                    int relativeToWindow, int imageOption);

    Pointer CGEventCreateMouseEvent(Pointer source, int type, CGPoint.ByValue point,
                                    int button);

    int mouseEventClickState = 1;
    int keyboardEventKeycode = 9;
    int eventSourceUnixProcessId = 41;

    void CGEventSetIntegerValueField(Pointer event, int field, long value);

    long CGEventGetIntegerValueField(Pointer event, int field);

    long eventFlagMaskAlphaShift = 0x10000;
    long eventFlagMaskShift = 0x20000;
    long eventFlagMaskControl = 0x40000;
    long eventFlagMaskAlternate = 0x80000;
    long eventFlagMaskCommand = 0x100000;

    long CGEventGetFlags(Pointer event);

    void CGEventSetFlags(Pointer event, long flags);

    /** The non-variadic variant: arm64 passes variadic arguments on the stack. */
    Pointer CGEventCreateScrollWheelEvent2(Pointer source, int units, int wheelCount,
                                           int wheel1, int wheel2, int wheel3);

    Pointer CGEventCreateKeyboardEvent(Pointer source, short virtualKey, boolean keyDown);

    /** Types the characters whatever the layout, the counterpart of KEYEVENTF_UNICODE. */
    void CGEventKeyboardSetUnicodeString(Pointer event, long length, char[] characters);

    void CGEventKeyboardGetUnicodeString(Pointer event, long maxLength, long[] length,
                                         char[] characters);

    void CGEventPost(int tap, Pointer event);

    interface EventTapCallback extends Callback {
        Pointer callback(Pointer proxy, int type, Pointer event, Pointer userInfo);
    }

    int eventTapDisabledByTimeout = 0xFFFFFFFE;
    int eventTapDisabledByUserInput = 0xFFFFFFFF;

    Pointer CGEventTapCreate(int tap, int place, int options, long eventsOfInterest,
                             EventTapCallback callback, Pointer userInfo);

    void CGEventTapEnable(Pointer tap, boolean enable);

}
