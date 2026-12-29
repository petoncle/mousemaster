package mousemaster.platform.windows;

import com.sun.jna.Memory;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.*;
import com.sun.jna.ptr.PointerByReference;
import mousemaster.platform.MouseController;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

public class WindowsMouseController implements MouseController {

    private static final Logger logger = LoggerFactory.getLogger(WindowsMouseController.class);

    private final Consumer<WinDef.POINT> mousePositionSetCallback;
    /**
     * The last position that Windows gave. Windows gives none while another desktop has the
     * input: the UAC prompt, the lock screen. Before the first one, the origin, which is on the
     * primary screen.
     */
    private volatile WinDef.POINT lastMousePosition = new WinDef.POINT();

    public WindowsMouseController(Consumer<WinDef.POINT> mousePositionSetCallback) {
        this.mousePositionSetCallback = mousePositionSetCallback;
    }

    @Override
    public void moveBy(boolean xForward, double deltaX, boolean yForward,
                       double deltaY) {
        if (((long) deltaX) == 0 && ((long) deltaY) == 0)
            return;
        sendInOrder((long) deltaX * (xForward ? 1 : -1),
                (long) deltaY * (yForward ? 1 : -1), 0,
                ExtendedUser32.MOUSEEVENTF_MOVE);
    }

    // Mutable field that will contain the user's mouse settings
    // (Control panel > Mouse settings > Pointer options tab).
    private final WinDef.DWORD[] originalMouseThresholdsAndAcceleration =
            new WinDef.DWORD[]{
                    new WinDef.DWORD(0), // Threshold1.
                    new WinDef.DWORD(0), // Threshold2.
                    new WinDef.DWORD(0)  // Acceleration.
            };
    private final WinDef.DWORD[] originalMouseSpeed = new WinDef.DWORD[] { new WinDef.DWORD(0) };
    // Following is a "no enhanced pointer precision" mouse setting that we use to be
    // able to predict where the mouse will end up when moving the mouse to a target
    // position using SendInput.
    private static final WinDef.DWORD[] zeroMouseThresholdsAndAcceleration =
            new WinDef.DWORD[]{
                    new WinDef.DWORD(0),
                    new WinDef.DWORD(0),
                    new WinDef.DWORD(0)
            };
    private static final int tenMouseSpeed = 10;

    /**
     * On my computer, with enhanced pointer precision enabled,
     * the values returned by SPI_GETMOUSE are:
     * Threshold 1: 6
     * Threshold 2: 10
     * Acceleration: 1
     * If enhanced pointer precision is disabled, then the values are all 0.
     * On my computer, SPI_GETMOUSESPEED is 10 (that's the default).
     */
    private void findMouseThresholdsAndAccelerationAndSpeed(
            WinDef.DWORD[] mouseThresholdsAndAcceleration,
            WinDef.DWORD[] originalMouseSpeed) {
        boolean getMouseSuccess = ExtendedUser32.INSTANCE.SystemParametersInfoA(
                new WinDef.UINT(ExtendedUser32.SPI_GETMOUSE),
                new WinDef.UINT(0),
                mouseThresholdsAndAcceleration,
                new WinDef.UINT(0)
        );
        boolean getMousespeedSuccess = ExtendedUser32.INSTANCE.SystemParametersInfoA(
                new WinDef.UINT(ExtendedUser32.SPI_GETMOUSESPEED),
                new WinDef.UINT(0),
                originalMouseSpeed,
                new WinDef.UINT(0)
        );
        if (getMouseSuccess && getMousespeedSuccess) {
            if (logger.isTraceEnabled())
                logger.trace("SPI_GETMOUSE Threshold 1 = " + mouseThresholdsAndAcceleration[0].intValue()
                             + ", Threshold 2 = " + mouseThresholdsAndAcceleration[1].intValue()
                             + ", Acceleration: " + mouseThresholdsAndAcceleration[2].intValue()
                             + ", SPI_GETMOUSESPEED = " + originalMouseSpeed[0]);
        } else {
            logger.error("Unable to call get mouse thresholds, acceleration and speed");
        }
    }

    private void setMouseThresholdsAndAccelerationAndSpeed(
            WinDef.DWORD[] mouseThresholdsAndAcceleration, int mouseSpeed) {
        int SPIF_SENDCHANGE = 0x02;
        boolean setMouseSuccess = ExtendedUser32.INSTANCE.SystemParametersInfoA(
                new WinDef.UINT(ExtendedUser32.SPI_SETMOUSE),
                new WinDef.UINT(0),
                mouseThresholdsAndAcceleration,
                new WinDef.UINT(SPIF_SENDCHANGE)
        );
        boolean setMousespeedSuccess = ExtendedUser32.INSTANCE.SystemParametersInfoA(
                new WinDef.UINT(ExtendedUser32.SPI_SETMOUSESPEED),
                new WinDef.UINT(0),
                mouseSpeed,
                new WinDef.UINT(SPIF_SENDCHANGE)
        );
        if (!setMouseSuccess || !setMousespeedSuccess) {
            logger.error("Unable to set mouse thresholds, acceleration and speed");
        }
    }

    private boolean moving;

    @Override
    public void beginMove() {
        if (moving)
            return;
        findMouseThresholdsAndAccelerationAndSpeed(originalMouseThresholdsAndAcceleration,
                originalMouseSpeed);
        setMouseThresholdsAndAccelerationAndSpeed(zeroMouseThresholdsAndAcceleration,
                tenMouseSpeed);
        moving = true;
    }

    @Override
    public void endMove() {
        if (!moving)
            return;
        moving = false;
        setMouseThresholdsAndAccelerationAndSpeed(originalMouseThresholdsAndAcceleration,
                originalMouseSpeed[0].intValue());
    }

    @Override
    public void synchronousMoveTo(int x, int y) {
        WinDef.POINT mousePosition = tryFindMousePosition();
        // GetCursorPos can fail on the Win+L lock screen.
        if (mousePosition == null) {
            logger.warn("Unable to find mouse position for synchronous move");
            return;
        }
        Screen activeScreen = WindowsScreen.findActiveScreen(mousePosition);
        // TODO What if the move is across multiple screens?
        double scaledDeltaX = Math.abs(x - mousePosition.x) / activeScreen.scale();
        double scaledDeltaY = Math.abs(y - mousePosition.y) / activeScreen.scale();
        moveBy(x > mousePosition.x, scaledDeltaX, y > mousePosition.y, scaledDeltaY);
        // Absolute positioning necessary to be pixel perfect (Or is there another way?).
        // I think this is only a problem if the screen scale is not 1?
        // This moves only after received mouse hook event (from the moveBy).
        setMousePosition(new WinDef.POINT(x, y));
    }

    @Override
    public void pressLeft() {
        sendInOrder(0, 0, 0, ExtendedUser32.MOUSEEVENTF_LEFTDOWN);
    }

    @Override
    public void pressMiddle() {
        sendInOrder(0, 0, 0, ExtendedUser32.MOUSEEVENTF_MIDDLEDOWN);
    }

    @Override
    public void pressRight() {
        sendInOrder(0, 0, 0, ExtendedUser32.MOUSEEVENTF_RIGHTDOWN);
    }

    @Override
    public void releaseLeft() {
        sendInOrder(0, 0, 0, ExtendedUser32.MOUSEEVENTF_LEFTUP);
    }

    @Override
    public void releaseMiddle() {
        sendInOrder(0, 0, 0, ExtendedUser32.MOUSEEVENTF_MIDDLEUP);
    }

    @Override
    public void releaseRight() {
        sendInOrder(0, 0, 0, ExtendedUser32.MOUSEEVENTF_RIGHTUP);
    }

    @Override
    public boolean buttonPressedTooRecently() {
        return false;
    }

    /**
     * For an unknown reason, SendInput() for wheel inputs can take up to 0.3s to execute.
     * On top of that, if it is executed from the same thread that listens for keyboard and mouse events,
     * the behavior of SendInput() for wheel inputs is erratic.
     */
    private static final Executor wheelExecutor = Executors.newSingleThreadExecutor();

    @Override
    public void wheelHorizontallyBy(boolean forward, double delta) {
        wheelExecutor.execute(() -> sendInOrder(0, 0, (int) delta * (forward ? 1 : -1),
                ExtendedUser32.MOUSEEVENTF_HWHEEL));
    }

    @Override
    public void wheelVerticallyBy(boolean forward, double delta) {
        wheelExecutor.execute(() -> sendInOrder(0, 0, (int) delta * (forward ? -1 : 1),
                ExtendedUser32.MOUSEEVENTF_WHEEL));
    }

    /** The setting "one screen at a time" is -1. */
    @Override
    public int wheelScrollLineCount() {
        return ExtendedUser32.systemParameter(ExtendedUser32.SPI_GETWHEELSCROLLLINES);
    }

    @Override
    public boolean scrollUnitIsPixel() {
        return false;
    }

    private void sendInOrder(long dx, long dy, int wheelDelta, int eventFlag) {
        WinUser.INPUT input = new WinUser.INPUT();
        input.type = new WinDef.DWORD(WinUser.INPUT.INPUT_MOUSE);
        WinUser.MOUSEINPUT mouseInput = new WinUser.MOUSEINPUT();
        input.input.mi = mouseInput;
        input.input.setType(WinUser.MOUSEINPUT.class);
        mouseInput.dx = new WinDef.LONG(dx);
        mouseInput.dy = new WinDef.LONG(dy);
        mouseInput.mouseData = new WinDef.DWORD(wheelDelta);
        mouseInput.dwFlags = new WinDef.DWORD(eventFlag);
        mouseInput.time = new WinDef.DWORD(0);
        mouseInput.dwExtraInfo = new BaseTSD.ULONG_PTR(
                WindowsKeyboardController.MOUSEMASTER_INJECTED_EVENT_SIGNATURE);
        WindowsInput.sendInOrder(new WinUser.INPUT[] {input});
    }

    void sendCopyInOrder(int message, int hookMouseData) {
        sendInOrder(0, 0, hookMouseData >> 16, switch (message) {
            case ExtendedUser32.WM_LBUTTONDOWN -> ExtendedUser32.MOUSEEVENTF_LEFTDOWN;
            case ExtendedUser32.WM_LBUTTONUP -> ExtendedUser32.MOUSEEVENTF_LEFTUP;
            case ExtendedUser32.WM_RBUTTONDOWN -> ExtendedUser32.MOUSEEVENTF_RIGHTDOWN;
            case ExtendedUser32.WM_RBUTTONUP -> ExtendedUser32.MOUSEEVENTF_RIGHTUP;
            case ExtendedUser32.WM_MBUTTONDOWN -> ExtendedUser32.MOUSEEVENTF_MIDDLEDOWN;
            case ExtendedUser32.WM_MBUTTONUP -> ExtendedUser32.MOUSEEVENTF_MIDDLEUP;
            case ExtendedUser32.WM_XBUTTONDOWN -> ExtendedUser32.MOUSEEVENTF_XDOWN;
            case ExtendedUser32.WM_XBUTTONUP -> ExtendedUser32.MOUSEEVENTF_XUP;
            case ExtendedUser32.WM_MOUSEWHEEL -> ExtendedUser32.MOUSEEVENTF_WHEEL;
            case ExtendedUser32.WM_MOUSEHWHEEL -> ExtendedUser32.MOUSEEVENTF_HWHEEL;
            default -> throw new IllegalArgumentException(
                    "Mouse hook message 0x" + Integer.toHexString(message));
        });
    }

    private boolean setMousePosition(WinDef.POINT mousePosition) {
        mousePositionSetCallback.accept(mousePosition);
        return User32.INSTANCE.SetCursorPos(mousePosition.x, mousePosition.y);
    }

    // 32640 (OCR_SIZE) and 32641 (OCR_ICON) are excluded: they are obsolete
    // cursors that SPI_SETCURSORS does not reload from the registry, so
    // SetSystemCursor for them leaks a GDI handle on every hide/show cycle.
    private static final long[] SYSTEM_CURSOR_IDS = {32512, 32513, 32514, 32515, 32516,
            32642, 32643, 32644, 32645, 32646, 32648, 32649, 32650, 32651};

    // A cursor's XOR/inversion pixels (e.g. the mono I-beam) can't invert a static
    // bitmap, so they are drawn as a white core with a 1px black outline -- readable on any
    // background, the same trick the arrow cursor uses.
    private static final int INVERT_CORE = 255;   // white
    private static final int INVERT_OUTLINE = 0;  // black

    private final Lock cursorLock = new ReentrantLock();
    private boolean cursorHidden = false;
    private boolean indicatorCursorInstalled = false;
    private boolean shuttingDown;

    /** Shows the system cursors and keeps them: the indicator thread draws until the process
     *  ends. */
    void shutdown() {
        cursorLock.lock();
        try {
            shuttingDown = true;
            showCursor();
        }
        finally {
            cursorLock.unlock();
        }
    }

    @Override
    public void showCursor() {
        cursorLock.lock();
        try {
            if (!cursorHidden && !indicatorCursorInstalled)
                return;
            boolean wasHidden = cursorHidden;
            cursorHidden = false;
            indicatorCursorInstalled = false;
            for (long cursorId : SYSTEM_CURSOR_IDS) {
                if (!wasHidden && !indicatorCursorBgraByCursorId.containsKey(cursorId))
                    continue;
                OriginalCursor originalCursor = originalCursorByCursorId.get(cursorId);
                WinNT.HANDLE imageHandle = originalCursor == null ? null :
                        ExtendedUser32.INSTANCE.CopyImage(originalCursor.handle(),
                                new WinDef.UINT(ExtendedUser32.IMAGE_CURSOR), 0, 0,
                                new WinDef.UINT(0));
                if (imageHandle == null) {
                    reloadSystemCursors();
                    return;
                }
                ExtendedUser32.INSTANCE.SetSystemCursor(imageHandle, new WinDef.UINT(cursorId));
            }
            indicatorCursorBgraByCursorId.clear();
            currentCursorHandleByCursorId.clear();
        }
        finally {
            cursorLock.unlock();
        }
    }

    public void reloadSystemCursors() {
        cursorLock.lock();
        try {
            indicatorCursorBgraByCursorId.clear();
            currentCursorHandleByCursorId.clear();
            ExtendedUser32.INSTANCE.SystemParametersInfoA(
                    new WinDef.UINT(ExtendedUser32.SPI_SETCURSORS), new WinDef.UINT(0), null,
                    new WinDef.UINT(0));
        }
        finally {
            cursorLock.unlock();
        }
    }

    @Override
    public void hideCursor() {
        cursorLock.lock();
        try {
            // User32 ShowCursor(false) always returns -1 and does not hide the cursor.
            if (cursorHidden || shuttingDown)
                return;
            if (originalCursorByCursorId.isEmpty())
                snapshotOriginalCursors();
            cursorHidden = true;
            int cursorWidth = mouseSize().width();
            int cursorHeight = mouseSize().height();
            byte[] andMask = new byte[cursorWidth * cursorHeight];
            byte[] xorMask = new byte[cursorWidth * cursorHeight];
            Arrays.fill(andMask, (byte) 0xFF);
            WinDef.HCURSOR transparentCursor =
                    ExtendedUser32.INSTANCE.CreateCursor(null, 0, 0, cursorWidth,
                            cursorHeight, andMask, xorMask);
            if (transparentCursor == null) {
                logger.warn("Unable to create transparent cursor");
                cursorHidden = false;
                return;
            }
            for (long cursorId : SYSTEM_CURSOR_IDS) {
                WinNT.HANDLE imageHandle =
                        ExtendedUser32.INSTANCE.CopyImage(transparentCursor,
                                new WinDef.UINT(ExtendedUser32.IMAGE_CURSOR), 0, 0,
                                new WinDef.UINT(0));
                ExtendedUser32.INSTANCE.SetSystemCursor(imageHandle,
                        new WinDef.UINT(cursorId));
            }
            indicatorCursorBgraByCursorId.clear();
            currentCursorHandleByCursorId.clear();
            ExtendedUser32.INSTANCE.DestroyCursor(transparentCursor);
        }
        finally {
            cursorLock.unlock();
        }
    }

    /** A copy of an original system cursor: its handle, premultiplied ARGB, hotspot, and
     *  the center of its opaque bounding box (where the indicator is centered). */
    private record OriginalCursor(WinNT.HANDLE handle, int width, int height,
                                  int hotspotX, int hotspotY,
                                  int visualCenterX, int visualCenterY,
                                  int[] argbPremultiplied) {}

    private final Map<Long, OriginalCursor> originalCursorByCursorId = new HashMap<>();
    private final Map<Long, byte[]> indicatorCursorBgraByCursorId = new HashMap<>();
    private final Map<Long, WinNT.HANDLE> currentCursorHandleByCursorId = new HashMap<>();

    /**
     * Installs the indicator (given as a premultiplied-ARGB image) as every system cursor, or
     * as the displayed one alone. When includeOriginalCursor is set, each cursor's original image is
     * composited on top so shape semantics are preserved; hide-cursor omits it. Either
     * way the indicator is anchored to the original cursor's visual center and its real hotspot
     * is kept, so toggling it does not shift the indicator. The OS keeps switching
     * cursors by context; we just replace each slot's image.
     */
    public void setIndicatorCursor(int[] indicatorArgb, int indicatorWidth, int indicatorHeight,
                                   boolean includeOriginalCursor, boolean allCursors) {
        cursorLock.lock();
        try {
            if (shuttingDown)
                return;
            if (originalCursorByCursorId.isEmpty())
                snapshotOriginalCursors();
            long[] cursorIds = allCursors ? SYSTEM_CURSOR_IDS : new long[]{displayedCursorId()};
            for (long cursorId : cursorIds) {
                OriginalCursor originalCursor = originalCursorByCursorId.get(cursorId);
                if (originalCursor == null)
                    continue;
                installIndicatorCursor(cursorId, indicatorArgb, indicatorWidth, indicatorHeight,
                        originalCursor, includeOriginalCursor);
            }
            cursorHidden = false;
            indicatorCursorInstalled = true;
        }
        finally {
            cursorLock.unlock();
        }
    }

    private long displayedCursorId() {
        ExtendedUser32.CURSORINFO cursorInfo = new ExtendedUser32.CURSORINFO();
        if (!ExtendedUser32.INSTANCE.GetCursorInfo(cursorInfo) || cursorInfo.hCursor == null)
            return 0;
        for (long cursorId : SYSTEM_CURSOR_IDS)
            if (cursorInfo.hCursor.equals(currentCursorHandle(cursorId)))
                return cursorId;
        return 0;
    }

    private WinNT.HANDLE currentCursorHandle(long cursorId) {
        return currentCursorHandleByCursorId.computeIfAbsent(cursorId,
                id -> ExtendedUser32.INSTANCE.LoadImageW(null, new Pointer(id),
                        ExtendedUser32.IMAGE_CURSOR, 0, 0, ExtendedUser32.LR_SHARED));
    }

    /** Restores the system cursors first, so that a hidden or indicator one is not what
     *  gets captured. */
    private void snapshotOriginalCursors() {
        reloadSystemCursors();
        for (long cursorId : SYSTEM_CURSOR_IDS) {
            WinNT.HANDLE cursor = ExtendedUser32.INSTANCE.LoadImageW(null,
                    new Pointer(cursorId), ExtendedUser32.IMAGE_CURSOR, 0, 0,
                    ExtendedUser32.LR_SHARED);
            if (cursor == null)
                continue;
            WinNT.HANDLE handle = ExtendedUser32.INSTANCE.CopyImage(cursor,
                    new WinDef.UINT(ExtendedUser32.IMAGE_CURSOR), 0, 0,
                    new WinDef.UINT(0));
            WinDef.HICON icon = new WinDef.HICON(cursor.getPointer());
            WinGDI.ICONINFO iconInfo = new WinGDI.ICONINFO();
            if (!ExtendedUser32.INSTANCE.GetIconInfo(icon, iconInfo))
                continue;
            try {
                WinGDI.BITMAP bmp = new WinGDI.BITMAP();
                WinNT.HANDLE sizingBitmap =
                        iconInfo.hbmColor != null ? iconInfo.hbmColor : iconInfo.hbmMask;
                GDI32.INSTANCE.GetObject(sizingBitmap, bmp.size(), bmp.getPointer());
                bmp.read();
                int width = bmp.bmWidth.intValue();
                int height = bmp.bmHeight.intValue();
                // Monochrome cursor: mask is double-height (top AND, bottom XOR).
                if (iconInfo.hbmColor == null)
                    height /= 2;
                if (width <= 0 || height <= 0)
                    continue;
                int[] argb = rasterizeOriginalCursor(icon, width, height);
                if (argb != null) {
                    int[] center = opaqueBoundsCenter(argb, width, height);
                    originalCursorByCursorId.put(cursorId,
                            new OriginalCursor(handle, width, height,
                                    iconInfo.xHotspot, iconInfo.yHotspot,
                                    center[0], center[1], argb));
                }
            }
            finally {
                if (iconInfo.hbmColor != null)
                    GDI32.INSTANCE.DeleteObject(iconInfo.hbmColor);
                if (iconInfo.hbmMask != null)
                    GDI32.INSTANCE.DeleteObject(iconInfo.hbmMask);
            }
        }
    }

    /**
     * Rasterizes a cursor to premultiplied ARGB. Draws it onto a white and a black
     * background and recovers per-pixel alpha (alpha = 255 - (onWhite - onBlack), color =
     * onBlack). XOR/inversion pixels (brighter over black than white, e.g. the mono I-beam)
     * can't invert a static bitmap, so they are drawn as a white core with a black outline.
     */
    private int[] rasterizeOriginalCursor(WinDef.HICON icon, int width, int height) {
        WinGDI.BITMAPINFO bitmapInfo = new WinGDI.BITMAPINFO();
        bitmapInfo.bmiHeader.biSize = bitmapInfo.bmiHeader.size();
        bitmapInfo.bmiHeader.biWidth = width;
        bitmapInfo.bmiHeader.biHeight = -height; // Top-down.
        bitmapInfo.bmiHeader.biPlanes = 1;
        bitmapInfo.bmiHeader.biBitCount = 32;
        bitmapInfo.bmiHeader.biCompression = WinGDI.BI_RGB;
        WinDef.HDC dc = GDI32.INSTANCE.CreateCompatibleDC(null);
        PointerByReference bitsRef = new PointerByReference();
        WinDef.HBITMAP dib = ExtendedGDI32.INSTANCE.CreateDIBSection(
                dc, bitmapInfo, WinGDI.DIB_RGB_COLORS, bitsRef, null, 0);
        if (dib == null) {
            GDI32.INSTANCE.DeleteDC(dc);
            return null;
        }
        WinNT.HANDLE previous = GDI32.INSTANCE.SelectObject(dc, dib);
        Pointer bits = bitsRef.getValue();
        long byteCount = (long) width * height * 4;
        byte[] onWhite = drawCursorOnBackground(dc, icon, bits, byteCount, (byte) 0xFF);
        byte[] onBlack = drawCursorOnBackground(dc, icon, bits, byteCount, (byte) 0x00);
        GDI32.INSTANCE.SelectObject(dc, previous);
        GDI32.INSTANCE.DeleteObject(dib);
        GDI32.INSTANCE.DeleteDC(dc);
        int[] argb = new int[width * height];
        boolean[] invert = new boolean[width * height];
        for (int i = 0; i < argb.length; i++) {
            int o = i * 4;
            int wB = onWhite[o] & 0xFF, wG = onWhite[o + 1] & 0xFF, wR = onWhite[o + 2] & 0xFF;
            int bB = onBlack[o] & 0xFF, bG = onBlack[o + 1] & 0xFF, bR = onBlack[o + 2] & 0xFF;
            if (bB + bG + bR > wB + wG + wR + 16) {
                invert[i] = true;
                argb[i] = (255 << 24) | (INVERT_CORE << 16) | (INVERT_CORE << 8) | INVERT_CORE;
            }
            else {
                int a = Math.max(Math.max(255 - (wB - bB), 255 - (wG - bG)), 255 - (wR - bR));
                a = Math.max(0, Math.min(255, a));
                int r = Math.min(bR, a), g = Math.min(bG, a), b = Math.min(bB, a);
                argb[i] = (a << 24) | (r << 16) | (g << 8) | b;
            }
        }
        outlineInvertPixels(argb, invert, width, height);
        return argb;
    }

    /** Paints a 1px outline around invert pixels: any clear pixel touching the invert core
     *  becomes opaque outline ink, so an uninvertable cursor reads on any background. */
    private void outlineInvertPixels(int[] argb, boolean[] invert, int width, int height) {
        int outline = (255 << 24) | (INVERT_OUTLINE << 16) | (INVERT_OUTLINE << 8) | INVERT_OUTLINE;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int i = y * width + x;
                if (invert[i] || ((argb[i] >>> 24) & 0xFF) != 0)
                    continue;
                if (hasInvertNeighbor(invert, x, y, width, height))
                    argb[i] = outline;
            }
        }
    }

    private boolean hasInvertNeighbor(boolean[] invert, int x, int y, int width, int height) {
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                if (dx == 0 && dy == 0)
                    continue;
                int nx = x + dx, ny = y + dy;
                if (nx >= 0 && nx < width && ny >= 0 && ny < height && invert[ny * width + nx])
                    return true;
            }
        }
        return false;
    }

    /** Center of the original cursor's opaque bounding box, or the geometric center if fully clear. */
    private int[] opaqueBoundsCenter(int[] argb, int width, int height) {
        int minX = width, maxX = -1, minY = height, maxY = -1;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if (((argb[y * width + x] >>> 24) & 0xFF) != 0) {
                    minX = Math.min(minX, x);
                    maxX = Math.max(maxX, x);
                    minY = Math.min(minY, y);
                    maxY = Math.max(maxY, y);
                }
            }
        }
        if (maxX < minX)
            return new int[]{width / 2, height / 2};
        return new int[]{(minX + maxX + 1) / 2, (minY + maxY + 1) / 2};
    }

    private byte[] drawCursorOnBackground(WinDef.HDC dc, WinDef.HICON icon, Pointer bits,
                                         long byteCount, byte fill) {
        bits.setMemory(0, byteCount, fill);
        ExtendedUser32.INSTANCE.DrawIconEx(dc, 0, 0, icon, 0, 0, 0, null,
                ExtendedUser32.DI_NORMAL);
        ExtendedGDI32.INSTANCE.GdiFlush();
        return bits.getByteArray(0, (int) byteCount);
    }

    /** Composites the indicator (centered on the original cursor's visual center) under it and
     *  installs the result as the system cursor for the given id, keeping its
     *  real hotspot so clicks still land correctly. When includeOriginalCursor is false its
     *  pixels are omitted (hide-cursor), but its hotspot and visual center still anchor the
     *  indicator, so the indicator stays put when it is toggled. */
    private void installIndicatorCursor(long cursorId, int[] indicatorArgb,
                                     int indicatorWidth,
                                     int indicatorHeight, OriginalCursor originalCursor,
                                     boolean includeOriginalCursor) {
        int indicatorCenterX = indicatorWidth / 2;
        int indicatorCenterY = indicatorHeight / 2;
        // Extents relative to the hotspot; the indicator is centered on the original cursor's visual
        // center so it sits where the window overlay would place it.
        int indicatorCenterRelX = originalCursor.visualCenterX - originalCursor.hotspotX;
        int indicatorCenterRelY = originalCursor.visualCenterY - originalCursor.hotspotY;
        int minX = Math.min(-originalCursor.hotspotX, indicatorCenterRelX - indicatorCenterX);
        int minY = Math.min(-originalCursor.hotspotY, indicatorCenterRelY - indicatorCenterY);
        int maxX = Math.max(originalCursor.width - originalCursor.hotspotX, indicatorCenterRelX + (indicatorWidth - indicatorCenterX));
        int maxY = Math.max(originalCursor.height - originalCursor.hotspotY, indicatorCenterRelY + (indicatorHeight - indicatorCenterY));
        int canvasWidth = maxX - minX;
        int canvasHeight = maxY - minY;
        int left = -minX;
        int top = -minY;
        int indicatorOriginX = left + indicatorCenterRelX - indicatorCenterX;
        int indicatorOriginY = top + indicatorCenterRelY - indicatorCenterY;
        int originalCursorOriginX = left - originalCursor.hotspotX;
        int originalCursorOriginY = top - originalCursor.hotspotY;
        byte[] bgra = new byte[canvasWidth * canvasHeight * 4];
        for (int y = 0; y < canvasHeight; y++) {
            for (int x = 0; x < canvasWidth; x++) {
                int indicatorPremultipliedB = 0, indicatorPremultipliedG = 0,
                        indicatorPremultipliedR = 0, indicatorA = 0;
                int dx = x - indicatorOriginX, dy = y - indicatorOriginY;
                if (dx >= 0 && dx < indicatorWidth && dy >= 0 && dy < indicatorHeight) {
                    // indicatorArgb is already premultiplied.
                    int p = indicatorArgb[dy * indicatorWidth + dx];
                    indicatorA = (p >>> 24) & 0xFF;
                    indicatorPremultipliedR = (p >>> 16) & 0xFF;
                    indicatorPremultipliedG = (p >>> 8) & 0xFF;
                    indicatorPremultipliedB = p & 0xFF;
                }
                int originalPremultipliedB = 0, originalPremultipliedG = 0,
                        originalPremultipliedR = 0, originalA = 0;
                int gx = x - originalCursorOriginX, gy = y - originalCursorOriginY;
                if (includeOriginalCursor && gx >= 0 && gx < originalCursor.width && gy >= 0 && gy < originalCursor.height) {
                    int p = originalCursor.argbPremultiplied[gy * originalCursor.width + gx];
                    originalA = (p >>> 24) & 0xFF;
                    originalPremultipliedR = (p >>> 16) & 0xFF;
                    originalPremultipliedG = (p >>> 8) & 0xFF;
                    originalPremultipliedB = p & 0xFF;
                }
                int inv = 255 - originalA;
                int outPremultipliedB = originalPremultipliedB + indicatorPremultipliedB * inv / 255;
                int outPremultipliedG = originalPremultipliedG + indicatorPremultipliedG * inv / 255;
                int outPremultipliedR = originalPremultipliedR + indicatorPremultipliedR * inv / 255;
                int outA = originalA + indicatorA * inv / 255;
                int o = (y * canvasWidth + x) * 4;
                // Composite in premultiplied space, then store STRAIGHT (un-premultiplied)
                // color: CreateIconIndirect alpha-blends the DIB as straight alpha, so
                // premultiplied color would darken every semi-transparent pixel to black.
                if (outA == 0) {
                    bgra[o] = 0;
                    bgra[o + 1] = 0;
                    bgra[o + 2] = 0;
                    bgra[o + 3] = 0;
                }
                else {
                    bgra[o] = (byte) Math.min(255, outPremultipliedB * 255 / outA);
                    bgra[o + 1] = (byte) Math.min(255, outPremultipliedG * 255 / outA);
                    bgra[o + 2] = (byte) Math.min(255, outPremultipliedR * 255 / outA);
                    bgra[o + 3] = (byte) outA;
                }
            }
        }
        if (Arrays.equals(bgra, indicatorCursorBgraByCursorId.get(cursorId)))
            return;
        indicatorCursorBgraByCursorId.put(cursorId, bgra);
        WinDef.HBITMAP colorBitmap = create32bppDib(canvasWidth, canvasHeight, bgra);
        if (colorBitmap == null)
            return;
        // Windows falls back to this mask when no pixel has alpha; all ones stays transparent.
        byte[] andMask = new byte[(canvasWidth + 15) / 16 * 2 * canvasHeight];
        Arrays.fill(andMask, (byte) 0xFF);
        WinDef.HBITMAP mask = ExtendedGDI32.INSTANCE.CreateBitmap(canvasWidth, canvasHeight, 1,
                1, andMask);
        WinGDI.ICONINFO iconInfo = new WinGDI.ICONINFO();
        iconInfo.fIcon = false;
        iconInfo.xHotspot = left;
        iconInfo.yHotspot = top;
        iconInfo.hbmMask = mask;
        iconInfo.hbmColor = colorBitmap;
        WinDef.HICON indicatorCursor = ExtendedUser32.INSTANCE.CreateIconIndirect(iconInfo);
        GDI32.INSTANCE.DeleteObject(colorBitmap);
        GDI32.INSTANCE.DeleteObject(mask);
        // SetSystemCursor takes ownership of and destroys the icon we pass.
        if (indicatorCursor != null) {
            ExtendedUser32.INSTANCE.SetSystemCursor(indicatorCursor, new WinDef.UINT(cursorId));
            currentCursorHandleByCursorId.remove(cursorId);
        }
    }

    /** Creates a top-down 32bpp BGRA DIB section and fills it with the given pixels. */
    private WinDef.HBITMAP create32bppDib(int width, int height, byte[] bgra) {
        WinGDI.BITMAPINFO bitmapInfo = new WinGDI.BITMAPINFO();
        bitmapInfo.bmiHeader.biSize = bitmapInfo.bmiHeader.size();
        bitmapInfo.bmiHeader.biWidth = width;
        bitmapInfo.bmiHeader.biHeight = -height;
        bitmapInfo.bmiHeader.biPlanes = 1;
        bitmapInfo.bmiHeader.biBitCount = 32;
        bitmapInfo.bmiHeader.biCompression = WinGDI.BI_RGB;
        PointerByReference bitsRef = new PointerByReference();
        WinDef.HBITMAP dib = ExtendedGDI32.INSTANCE.CreateDIBSection(
                null, bitmapInfo, WinGDI.DIB_RGB_COLORS, bitsRef, null, 0);
        if (dib != null)
            bitsRef.getValue().write(0, bgra, 0, bgra.length);
        return dib;
    }

    /** The position of the mouse, or the last one that Windows gave. */
    public WinDef.POINT findMousePosition() {
        WinDef.POINT mousePosition = tryFindMousePosition();
        if (mousePosition != null)
            return mousePosition;
        WinDef.POINT lastMousePosition = this.lastMousePosition;
        return new WinDef.POINT(lastMousePosition.x, lastMousePosition.y);
    }

    /** Null while another desktop has the input. */
    public WinDef.POINT tryFindMousePosition() {
        int[] position = new int[2];
        if (!ExtendedUser32.INSTANCE.GetCursorPos(position))
            return null;
        WinDef.POINT mousePosition = lastMousePosition;
        if (mousePosition.x != position[0] || mousePosition.y != position[1]) {
            mousePosition = new WinDef.POINT(position[0], position[1]);
            lastMousePosition = mousePosition;
        }
        return mousePosition;
    }

    private volatile MouseSize mouseSize;

    MouseSize mouseSize() {
        if (mouseSize != null)
            return mouseSize;
        ExtendedUser32.CURSORINFO cursorInfo = new ExtendedUser32.CURSORINFO();
        int cursorWidth, cursorHeight;
        if (!ExtendedUser32.INSTANCE.GetCursorInfo(cursorInfo) ||
            cursorInfo.hCursor == null)
            return mouseSizeFallback();
        WinGDI.ICONINFO iconInfo = new WinGDI.ICONINFO();
        if (!User32.INSTANCE.GetIconInfo(new WinDef.HICON(cursorInfo.hCursor),
                iconInfo))
            return mouseSizeFallback();
        WinGDI.BITMAP bmp = new WinGDI.BITMAP();
        int sizeOfBitmap = bmp.size();
        if (iconInfo.hbmColor != null) {
            // Get the color bitmap information.
            GDI32.INSTANCE.GetObject(iconInfo.hbmColor, sizeOfBitmap, bmp.getPointer());
        }
        else {
            // Get the mask bitmap information if there is no color bitmap.
            GDI32.INSTANCE.GetObject(iconInfo.hbmMask, sizeOfBitmap, bmp.getPointer());
        }
        bmp.read();
        cursorWidth = bmp.bmWidth.intValue();
        cursorHeight = bmp.bmHeight.intValue();
        // If there is no color bitmap, height is for both the mask and the inverted mask.
        if (iconInfo.hbmColor == null) {
            cursorHeight /= 2;
        }
        if (iconInfo.hbmColor != null)
            GDI32.INSTANCE.DeleteObject(iconInfo.hbmColor);
        if (iconInfo.hbmMask != null)
            GDI32.INSTANCE.DeleteObject(iconInfo.hbmMask);
        MouseSize mouseSize = new MouseSize(cursorWidth, cursorHeight);
        this.mouseSize = mouseSize;
        return mouseSize;
    }

    private MouseSize mouseSizeFallback() {
        Screen activeScreen = WindowsScreen.findActiveScreen(findMousePosition());
        double scale = activeScreen.scale();
        logger.info("Unable to find mouse size, using 32x32 (multiplied by scale " +
                    scale + ") as temporary fallback");
        return new MouseSize((int) (scale * 32), (int) (scale * 32));
    }

    public record MouseSize(int width, int height) {

    }

    /** Windows draws the cursor image at the cursor size of the screen it is on. */
    static double cursorScale(Screen screen) {
        return (double) ExtendedUser32.INSTANCE.GetSystemMetricsForDpi(User32.SM_CXCURSOR,
                (int) Math.round(screen.scale() * 96)) /
               User32.INSTANCE.GetSystemMetrics(User32.SM_CXCURSOR);
    }

    private final Map<Pointer, Point> centerByCursorHandle = new ConcurrentHashMap<>();
    private final ThreadLocal<ExtendedUser32.CURSORINFO> cursorInfos =
            ThreadLocal.withInitial(ExtendedUser32.CURSORINFO::new);

    /**
     * Returns the visual center of the current cursor relative to its hotspot,
     * computed by finding the bounding box of non-transparent pixels.
     * Results are cached per cursor handle.
     */
    Point cursorVisualCenter() {
        ExtendedUser32.CURSORINFO cursorInfo = cursorInfos.get();
        // GetCursorInfo sets it to 0, and fails with 0.
        cursorInfo.cbSize = cursorInfo.size();
        if (!ExtendedUser32.INSTANCE.GetCursorInfo(cursorInfo) ||
            cursorInfo.hCursor == null)
            return new Point(0, 0);
        Pointer cursorHandle = cursorInfo.hCursor.getPointer();
        Point cached = centerByCursorHandle.get(cursorHandle);
        if (cached != null)
            return cached;
        Point center = computeCursorVisualCenter(cursorInfo);
        if (center != null)
            centerByCursorHandle.put(cursorHandle, center);
        return center != null ? center : new Point(0, 0);
    }

    private Point computeCursorVisualCenter(
            ExtendedUser32.CURSORINFO cursorInfo) {
        WinGDI.ICONINFO iconInfo = new WinGDI.ICONINFO();
        if (!User32.INSTANCE.GetIconInfo(
                new WinDef.HICON(cursorInfo.hCursor), iconInfo))
            return null;
        try {
            int hotspotX = iconInfo.xHotspot;
            int hotspotY = iconInfo.yHotspot;
            // Try color bitmap first (alpha-based detection).
            Rectangle bounds = null;
            String method = "none";
            if (iconInfo.hbmColor != null) {
                bounds = colorBitmapBounds(iconInfo.hbmColor);
                if (bounds != null)
                    method = "color";
            }
            // Fall back to mask bitmap if color had no visible pixels
            // or no color bitmap exists.
            if (bounds == null && iconInfo.hbmMask != null) {
                boolean hasColorBitmap = iconInfo.hbmColor != null;
                bounds = maskBitmapBounds(iconInfo.hbmMask, hasColorBitmap);
                if (bounds != null)
                    method = hasColorBitmap ? "mask-and" : "mask-andxor";
            }
            if (bounds == null)
                return null;
            // An image larger than a system cursor carries more than the pointer, like an app's
            // drag image, and only its hotspot is where the pointer is.
            MouseSize mouseSize = mouseSize();
            boolean largerThanCursor = bounds.width() > mouseSize.width() ||
                                       bounds.height() > mouseSize.height();
            double centerX = largerThanCursor ? 0 : bounds.x() + bounds.width() / 2.0 - hotspotX;
            double centerY = largerThanCursor ? 0 : bounds.y() + bounds.height() / 2.0 - hotspotY;
            logger.info("Cursor visual center: method={}, bounds={}x{} at ({},{}), hotspot=({},{}), center=({},{})",
                    method, bounds.width(), bounds.height(), bounds.x(), bounds.y(),
                    hotspotX, hotspotY, centerX, centerY);
            return new Point(centerX, centerY);
        }
        finally {
            if (iconInfo.hbmColor != null)
                GDI32.INSTANCE.DeleteObject(iconInfo.hbmColor);
            if (iconInfo.hbmMask != null)
                GDI32.INSTANCE.DeleteObject(iconInfo.hbmMask);
        }
    }

    /**
     * Returns the bounding box of visible pixels in a color bitmap.
     * Tries alpha > 0 first; if no pixels found, falls back to
     * checking for non-black RGB (for XOR/inversion cursors like I-beam where
     * alpha is 0 but RGB encodes the visible shape).
     */
    private Rectangle colorBitmapBounds(WinDef.HBITMAP bitmap) {
        WinGDI.BITMAP bmp = new WinGDI.BITMAP();
        GDI32.INSTANCE.GetObject(bitmap, bmp.size(), bmp.getPointer());
        bmp.read();
        int width = bmp.bmWidth.intValue();
        int height = bmp.bmHeight.intValue();
        if (width <= 0 || height <= 0)
            return null;
        try (Memory pixels = readBitmap32(bitmap, width, height)) {
            if (pixels == null)
                return null;
            // First pass: alpha > 0 (standard 32-bit alpha cursors).
            int minX = width, maxX = 0, minY = height, maxY = 0;
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int alpha = pixels.getByte(((long) y * width + x) * 4 + 3) & 0xFF;
                    if (alpha > 0) {
                        minX = Math.min(minX, x);
                        maxX = Math.max(maxX, x);
                        minY = Math.min(minY, y);
                        maxY = Math.max(maxY, y);
                    }
                }
            }
            if (maxX >= minX)
                return new Rectangle(minX, minY, maxX - minX + 1, maxY - minY + 1);
            // Second pass: non-black RGB (XOR/inversion cursors with alpha=0).
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    long offset = ((long) y * width + x) * 4;
                    boolean nonBlack =
                            (pixels.getByte(offset) & 0xFF) != 0 ||
                            (pixels.getByte(offset + 1) & 0xFF) != 0 ||
                            (pixels.getByte(offset + 2) & 0xFF) != 0;
                    if (nonBlack) {
                        minX = Math.min(minX, x);
                        maxX = Math.max(maxX, x);
                        minY = Math.min(minY, y);
                        maxY = Math.max(maxY, y);
                    }
                }
            }
            return maxX >= minX ? new Rectangle(minX, minY, maxX - minX + 1, maxY - minY + 1) : null;
        }
    }

    /**
     * Returns bounding rectangle of visible pixels in a mask bitmap.
     * @param andOnly true for color cursors (single-height AND-only mask: AND=0 is visible).
     *               false for monochrome cursors (double-height: top=AND, bottom=XOR;
     *               visible if AND=0 or XOR is non-zero).
     */
    private Rectangle maskBitmapBounds(WinDef.HBITMAP bitmap, boolean andOnly) {
        WinGDI.BITMAP bmp = new WinGDI.BITMAP();
        GDI32.INSTANCE.GetObject(bitmap, bmp.size(), bmp.getPointer());
        bmp.read();
        int width = bmp.bmWidth.intValue();
        int fullHeight = bmp.bmHeight.intValue();
        int height = andOnly ? fullHeight : fullHeight / 2;
        if (width <= 0 || height <= 0)
            return null;
        int readHeight = andOnly ? height : fullHeight;
        try (Memory pixels = readBitmap32(bitmap, width, readHeight)) {
            if (pixels == null)
                return null;
            int minX = width, maxX = 0, minY = height, maxY = 0;
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    long andOffset = ((long) y * width + x) * 4;
                    boolean andOpaque =
                            (pixels.getByte(andOffset) & 0xFF) == 0 &&
                            (pixels.getByte(andOffset + 1) & 0xFF) == 0 &&
                            (pixels.getByte(andOffset + 2) & 0xFF) == 0;
                    boolean visible;
                    if (andOnly) {
                        visible = andOpaque;
                    } else {
                        long xorOffset = ((long) (y + height) * width + x) * 4;
                        boolean xorVisible =
                                (pixels.getByte(xorOffset) & 0xFF) != 0 ||
                                (pixels.getByte(xorOffset + 1) & 0xFF) != 0 ||
                                (pixels.getByte(xorOffset + 2) & 0xFF) != 0;
                        visible = andOpaque || xorVisible;
                    }
                    if (visible) {
                        minX = Math.min(minX, x);
                        maxX = Math.max(maxX, x);
                        minY = Math.min(minY, y);
                        maxY = Math.max(maxY, y);
                    }
                }
            }
            return maxX >= minX ? new Rectangle(minX, minY, maxX - minX + 1, maxY - minY + 1) : null;
        }
    }

    private Memory readBitmap32(WinDef.HBITMAP bitmap, int width, int height) {
        WinGDI.BITMAPINFO bitmapInfo = new WinGDI.BITMAPINFO();
        bitmapInfo.bmiHeader.biWidth = width;
        bitmapInfo.bmiHeader.biHeight = -height; // Negative = top-down
        bitmapInfo.bmiHeader.biPlanes = 1;
        bitmapInfo.bmiHeader.biBitCount = 32;
        Memory pixels = new Memory((long) width * height * 4);
        WinDef.HDC hdc = GDI32.INSTANCE.CreateCompatibleDC(null);
        int result = GDI32.INSTANCE.GetDIBits(
                hdc, bitmap, 0, height, pixels, bitmapInfo,
                WinGDI.DIB_RGB_COLORS);
        GDI32.INSTANCE.DeleteDC(hdc);
        return result != 0 ? pixels : null;
    }

    @Override
    public boolean supportsRenderAsCursor() {
        return true;
    }
}
