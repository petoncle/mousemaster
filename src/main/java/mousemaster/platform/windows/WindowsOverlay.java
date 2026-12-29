package mousemaster.platform.windows;

import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.*;
import com.sun.jna.ptr.IntByReference;
import io.qt.core.Qt;
import io.qt.gui.QGuiApplication;
import io.qt.gui.QImage;
import io.qt.gui.QPixmap;
import mousemaster.Mousemaster;
import mousemaster.hint.Hint;
import mousemaster.hint.HintMesh;
import mousemaster.hint.HintMeshConfiguration;
import mousemaster.hint.HintRectangles;
import mousemaster.hint.StillScreenWait;
import mousemaster.indicator.IndicatorPosition;
import mousemaster.indicator.IndicatorSnapshot;
import mousemaster.indicator.LayerAnchor;
import mousemaster.platform.DesktopCapture;
import mousemaster.platform.DesktopChanges;
import mousemaster.platform.Overlay;
import mousemaster.platform.windows.WindowsIndicatorLoop.IndicatorDraw;
import mousemaster.platform.windows.WindowsIndicatorLoop.IndicatorWindowChange;
import mousemaster.platform.windows.WindowsIndicatorLoop.PendingShow;
import mousemaster.qt.ImageChunks;
import mousemaster.qt.QtHintFont;
import mousemaster.qt.TransparentWindow;
import mousemaster.qt.WindowBackingStore;
import mousemaster.renderer.HintMeshRenderer;
import mousemaster.renderer.LayeredWindow;
import mousemaster.screen.Area;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;
import mousemaster.zoom.Zoom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;

public class WindowsOverlay implements Overlay {

    private static final Logger logger = LoggerFactory.getLogger(WindowsOverlay.class);

    private static final Duration ZOOM_IDLE_RELEASE = Duration.ofSeconds(30);

    private final WindowsMouseController mouse;
    private final WindowOrder windowOrder = new WindowOrder();
    private final WindowsIndicatorLoop indicatorLoop;
    private final List<WindowsLayeredWindow> hintMeshLayeredWindows = new ArrayList<>();
    private final Set<TransparentWindow> hintMeshWindowsShowingNothing = new HashSet<>();
    private final Map<TransparentWindow, Double> opacityByInvisibleHintMeshWindow =
            new HashMap<>();
    private List<WindowsLayeredWindow> layeredWindowsToShow = List.of();
    private PendingShow pendingShow;
    private IndicatorWindowChange indicatorWindowChange;
    /** After a mode change, the hint mesh layered windows show with the indicator, which
     *  draws last. */
    private boolean indicatorDrawPending;
    private boolean dwmFlushNeeded;
    private boolean dwmFlushed;
    private boolean indicatorExcludedFromCapture;
    private boolean hintMeshExcludedFromCapture;
    /** Owns no Qt window, so it can be created eagerly (no QtJambi native-load ordering). */
    private final HintMeshRenderer hintMeshRenderer;
    private WinDef.HWND zoomHwnd;
    private WinUser.WindowProc zoomWindowProc;
    private WindowsZoomRenderer zoomRenderer;
    /** Reused across vision captures; created on first use. */
    private final List<WindowsDesktopFrameCapture> desktopCaptures = new ArrayList<>();
    private final List<PendingCapture> pendingCaptures = new ArrayList<>();
    /** Two capture intervals of the screen waits: their captures keep capturing true, since each
     *  change of the capture exclusion makes the windows flicker. */
    private static final Duration capturingEndDelay =
            StillScreenWait.captureInterval.multipliedBy(2);
    private long lastCaptureStartNanos;
    private boolean capturing;
    private boolean desktopWatched;
    private final DesktopChanges desktopChanges = new DesktopChanges();
    private WindowsDesktopDuplication zoomDuplication;
    private Zoom currentZoom;
    /** The position the mouse position listeners got last: a zoom on the mouse is computed
     *  at it. */
    private WinDef.POINT mousePosition;
    private boolean zoomWindowShowing;
    private double zoomIdleTimer;
    private double zoomFrameWait;
    private Runnable messagePump;

    public WindowsOverlay(WindowsMouseController mouse) {
        this.mouse = mouse;
        indicatorLoop = new WindowsIndicatorLoop(mouse, windowOrder);
        hintMeshRenderer = new HintMeshRenderer(this::createStyledHintMeshWindow,
                this::createHintMeshLayeredWindow, this::hintMeshEndAnimationEndedCallback);
    }

    @Override
    public void setMessagePump(Runnable pump) {
        messagePump = pump;
        hintMeshRenderer.setMessagePump(pump);
    }

    /** The native handle of a hint mesh window, derived from its Qt window. */
    private WinDef.HWND hwnd(TransparentWindow window) {
        return new WinDef.HWND(new Pointer(window.winId()));
    }

    private void hintMeshEndAnimationEndedCallback() {
        hideHintMesh(true);
    }

    @Override
    public void runPendingHintMeshWork() {
        hintMeshRenderer.runPendingWork();
        showHintMeshLayeredWindows();
    }

    @Override
    public void update(double delta) {
        completeDoneCaptures();
        if (capturing && pendingCaptures.isEmpty() &&
            System.nanoTime() - lastCaptureStartNanos >= capturingEndDelay.toNanos()) {
            capturing = false;
            if (currentZoom == null)
                updateCaptureExclusions();
        }
        hintMeshRenderer.update(delta);
        indicatorDrawPending = false;
        runPendingHintMeshWork();
        updateZoomWindow(delta);
        releaseZoomWhenIdle(delta);
    }

    /** A Direct3D device keeps the graphics driver and a screen worth of surfaces resident,
     *  which is far more than an occasional zoom is worth holding on to. */
    private void releaseZoomWhenIdle(double delta) {
        if (currentZoom != null) {
            zoomIdleTimer = ZOOM_IDLE_RELEASE.toSeconds();
            return;
        }
        if (zoomIdleTimer <= 0)
            return;
        zoomIdleTimer -= delta;
        if (zoomIdleTimer <= 0)
            zoomRenderer.releaseDevice();
    }

    private void updateZoomWindow(double delta) {
        if (currentZoom == null)
            return;
        // The loop iterates far more often than the screen refreshes, and every frame copies
        // and presents a screen sized image over whatever else is drawing.
        zoomFrameWait -= delta;
        if (zoomWindowShowing && zoomFrameWait > 0)
            return;
        if (!zoomRenderer.prepare(zoomHwnd, currentZoom.screenRectangle()))
            return;
        long before = System.nanoTime();
        if (!zoomRenderer.render(currentZoom))
            return;
        double renderDuration = (System.nanoTime() - before) / 1e9;
        // Presenting over a busy compositor takes tens of milliseconds and holds up the
        // keyboard with it, so give the loop as long as the render took before asking again.
        zoomFrameWait = Math.max(Mousemaster.FRAME_INTERVAL, 2 * renderDuration);
        // Not per frame: enforceTopmost issues a SetWindowPos per overlay, which flickers
        // the layered hint windows.
        if (!zoomWindowShowing) {
            zoomWindowShowing = true;
            // Drawing only queues the frame: revealing the window before it reaches the
            // screen would show what it last held, the final frame of the previous zoom.
            Dwmapi.INSTANCE.DwmFlush();
            setWindowCloaked(zoomHwnd, false);
            WindowOrder.setWindowTopmost(zoomHwnd);
            setTopmost();
        }
    }

    @Override
    public void flushCache() {
        hintMeshRenderer.flushCache();
    }

    @Override
    public Rectangle activeWindowRectangle() {
        WinDef.HWND foregroundWindow = User32.INSTANCE.GetForegroundWindow();
        // https://stackoverflow.com/a/65605845
        Rectangle windowRectangle = rectangle(windowRectExcludingShadow(foregroundWindow));
        if (windowRectangle.isEmpty())
            return WindowsScreen.findActiveScreen(mouse.findMousePosition()).rectangle();
        return windowRectangle;
    }

    @Override
    public List<Rectangle> activeWindowPopupRectangles() {
        WinDef.HWND foregroundWindow = User32.INSTANCE.GetForegroundWindow();
        if (foregroundWindow == null)
            return List.of();
        return popups(foregroundWindow).stream()
                                       .map(popup -> rectangle(windowRectExcludingShadow(popup)))
                                       // A visible popup can have no size.
                                       .filter(rectangle -> !rectangle.isEmpty())
                                       .toList();
    }

    /**
     * A menu is a window of the thread of its window. Chromium- and Gecko-based browsers share a
     * UI thread across their windows: a popup that the window does not own, on a monitor that
     * the window does not cover, is one of another browser window.
     */
    static List<WinDef.HWND> popups(WinDef.HWND window) {
        int threadId = User32.INSTANCE.GetWindowThreadProcessId(window, null);
        long windowKey = Pointer.nativeValue(window.getPointer());
        Set<Long> windowMonitors = monitorsIntersectingWindow(window);
        List<WinDef.HWND> popups = new ArrayList<>();
        ExtendedUser32.INSTANCE.EnumThreadWindows(threadId, (hwnd, data) -> {
            if (Pointer.nativeValue(hwnd.getPointer()) != windowKey &&
                User32.INSTANCE.IsWindowVisible(hwnd) &&
                isPopupOf(hwnd, windowKey, windowMonitors))
                popups.add(hwnd);
            return true;
        }, null);
        return popups;
    }

    private static Set<Long> monitorsIntersectingWindow(WinDef.HWND hwnd) {
        // GetWindowRect includes the invisible resize border, which for a maximized window
        // hangs over the neighboring monitors.
        WinDef.RECT windowRect = windowRectExcludingShadow(hwnd);
        Set<Long> monitors = new HashSet<>();
        User32.INSTANCE.EnumDisplayMonitors(null, windowRect,
                (hMonitor, hdcMonitor, lprcMonitor, dwData) -> {
                    monitors.add(Pointer.nativeValue(hMonitor.getPointer()));
                    return 1;
                }, null);
        return monitors;
    }

    private static boolean isPopupOf(WinDef.HWND hwnd, long windowKey,
                                     Set<Long> windowMonitors) {
        // Another browser window is not a popup.
        if ((User32.INSTANCE.GetWindowLong(hwnd, WinUser.GWL_STYLE) &
             WinUser.WS_POPUP) == 0)
            return false;
        // Owned popups (menus, dropdowns, dialogs anchored to the focused window)
        // are kept regardless of which monitor they land on.
        WinDef.HWND owner = User32.INSTANCE.GetWindow(hwnd, new WinDef.DWORD(User32.GW_OWNER));
        if (owner != null &&
            Pointer.nativeValue(owner.getPointer()) == windowKey)
            return true;
        WinDef.RECT rect = new WinDef.RECT();
        if (!User32.INSTANCE.GetWindowRect(hwnd, rect))
            return false;
        WinUser.HMONITOR monitor = User32.INSTANCE.MonitorFromRect(rect,
                WinUser.MONITOR_DEFAULTTONULL);
        if (monitor == null)
            return false;
        return windowMonitors.contains(Pointer.nativeValue(monitor.getPointer()));
    }

    static Rectangle rectangle(WinDef.RECT rect) {
        return new Rectangle(rect.left, rect.top, rect.right - rect.left,
                rect.bottom - rect.top);
    }

    /** Windows 11 rounds a window that is neither maximized nor snapped: 8, or 4 for small
     *  corners. By default, a window with no caption and no sizing border, as in full screen,
     *  has square corners. Windows 10 has no corner preference. */
    @Override
    public double activeWindowCornerRadius() {
        WinDef.HWND foregroundWindow = User32.INSTANCE.GetForegroundWindow();
        IntByReference cornerPreference = new IntByReference();
        if (foregroundWindow == null ||
            Dwmapi.INSTANCE.DwmGetWindowAttribute(foregroundWindow,
                    Dwmapi.DWMWA_WINDOW_CORNER_PREFERENCE, cornerPreference, 4) != 0 ||
            ExtendedUser32.INSTANCE.IsZoomed(foregroundWindow) ||
            ExtendedUser32.INSTANCE.IsWindowArranged(foregroundWindow))
            return 0;
        int style = User32.INSTANCE.GetWindowLong(foregroundWindow, WinUser.GWL_STYLE);
        return switch (cornerPreference.getValue()) {
            case Dwmapi.DWMWCP_DONOTROUND -> 0;
            case Dwmapi.DWMWCP_ROUND -> 8;
            case Dwmapi.DWMWCP_ROUNDSMALL -> 4;
            default -> (style & WinUser.WS_CAPTION) == WinUser.WS_CAPTION ||
                       (style & WinUser.WS_THICKFRAME) != 0 ? 8 : 0;
        };
    }

    @Override
    public long activeWindowId() {
        WinDef.HWND foregroundWindow = User32.INSTANCE.GetForegroundWindow();
        return foregroundWindow == null ? 0 : Pointer.nativeValue(foregroundWindow.getPointer());
    }

    static WinDef.RECT windowRectExcludingShadow(WinDef.HWND hwnd) {
        // On Windows 10+, DwmGetWindowAttribute() returns the extended frame bounds excluding shadow.
        WinDef.RECT rect = new WinDef.RECT();
        Dwmapi.INSTANCE.DwmGetWindowAttribute(hwnd, Dwmapi.DWMWA_EXTENDED_FRAME_BOUNDS,
                rect, rect.size());
        return rect;
    }

    @Override
    public void setTopmost() {
        long before = System.nanoTime();
        enforceTopmost();
        long durationMillis = (long) ((System.nanoTime() - before) / 1e6);
        if (durationMillis >= 3)
            logger.trace("Enforced topmost in " + durationMillis + "ms");
    }

    private void enforceTopmost() {
        for (WinDef.HWND hwnd : hintMeshHwnds())
            setWindowCloaked(hwnd, !hintMeshRenderer.showing());
        windowOrder.setHintMeshAndZoomHwnds(hintMeshHwnds(), zoomHwnd, currentZoom != null);
        indicatorLoop.requestTopmost();
    }

    private static void setWindowCloaked(WinDef.HWND hwnd, boolean cloaked) {
        if (Dwmapi.isCloaked(hwnd) == cloaked)
            return;
        Dwmapi.INSTANCE.DwmSetWindowAttribute(hwnd, Dwmapi.DWMWA_CLOAK,
                new IntByReference(cloaked ? 1 : 0), 4);
    }

    /** What shows right after DwmFlush reaches the screen in one frame: slow work runs
     *  before it. */
    private void showLayeredWindowsTogether() {
        indicatorDrawPending = false;
        dwmFlushed = false;
        List<WindowsLayeredWindow> windows =
                hintMeshLayeredWindows.stream().filter(WindowsLayeredWindow::changed).toList();
        windows.forEach(WindowsLayeredWindow::preload);
        layeredWindowsToShow = windows;
        dwmFlushNeeded = !windows.isEmpty();
        if (!windows.isEmpty())
            awaitIndicatorDraw();
        hintMeshRenderer.windows().forEach(TransparentWindow::paintUpdates);
        boolean indicatorOrderChanged = indicatorWindowChange != null &&
                                        indicatorWindowChange.orderChanged();
        if (indicatorOrderChanged || !opacityByInvisibleHintMeshWindow.isEmpty())
            dwmFlushIfNeeded();
        dwmFlushNeeded = false;
        showLayeredWindows();
    }

    private void awaitIndicatorDraw() {
        if (pendingShow == null || indicatorWindowChange != null)
            return;
        indicatorWindowChange = pendingShow.indicatorWindowChange().join();
        dwmFlushNeeded |= indicatorWindowChange.windowsChanged();
    }

    private void showLayeredWindows() {
        opacityByInvisibleHintMeshWindow.forEach(TransparentWindow::setWindowOpacity);
        opacityByInvisibleHintMeshWindow.clear();
        if (pendingShow != null) {
            pendingShow.dwmFlushed().complete(dwmFlushed);
            pendingShow = null;
            indicatorWindowChange = null;
        }
        layeredWindowsToShow.forEach(WindowsLayeredWindow::show);
        layeredWindowsToShow = List.of();
    }

    private void beforeHintMeshWindowPaint(TransparentWindow window) {
        awaitIndicatorDraw();
        boolean showedNothing = hintMeshWindowsShowingNothing.contains(window);
        boolean showsNothing = window.showsNothing();
        if (showsNothing)
            hintMeshWindowsShowingNothing.add(window);
        else
            hintMeshWindowsShowingNothing.remove(window);
        if (dwmFlushNeeded && showedNothing && !showsNothing) {
            makeInvisible(window);
            return;
        }
        dwmFlushIfNeeded();
        boolean layeredWindowsWaiting = !layeredWindowsToShow.isEmpty() ||
                                       indicatorWindowChange != null &&
                                       indicatorWindowChange.windowsChanged();
        if (layeredWindowsWaiting && !showedNothing && showsNothing) {
            showLayeredWindows();
            makeInvisible(window);
        }
    }

    private void makeInvisible(TransparentWindow window) {
        opacityByInvisibleHintMeshWindow.putIfAbsent(window, window.windowOpacity());
        window.setWindowOpacity(0);
    }

    private void showHintMeshLayeredWindows() {
        if (!indicatorDrawPending &&
            hintMeshLayeredWindows.stream().anyMatch(WindowsLayeredWindow::changed))
            showLayeredWindowsTogether();
    }

    void modeChanged() {
        indicatorDrawPending = true;
    }

    private void dwmFlushIfNeeded() {
        if (!dwmFlushNeeded)
            return;
        dwmFlushNeeded = false;
        Dwmapi.INSTANCE.DwmFlush();
        dwmFlushed = true;
    }

    private LayeredWindow createHintMeshLayeredWindow() {
        WindowsLayeredWindow layeredWindow = new WindowsLayeredWindow(false);
        applyOverlayExStyles(layeredWindow.hwnd());
        excludeFromPeek(layeredWindow.hwnd());
        applyCaptureExclusion(layeredWindow.hwnd(),
                captureExclusion(hintMeshExcludedFromCapture));
        layeredWindow.draw(List.of(), List.of());
        layeredWindow.show();
        layeredWindow.clear();
        layeredWindow.show();
        hintMeshLayeredWindows.add(layeredWindow);
        return layeredWindow;
    }

    /** The hint mesh windows, above their layered windows. */
    private List<WinDef.HWND> hintMeshHwnds() {
        List<WinDef.HWND> hwnds = new ArrayList<>();
        for (TransparentWindow window : hintMeshRenderer.windows())
            hwnds.add(hwnd(window));
        for (WindowsLayeredWindow layeredWindow : hintMeshLayeredWindows)
            hwnds.add(layeredWindow.hwnd());
        return hwnds;
    }

    static void applyOverlayExStyles(WinDef.HWND hwnd) {
        long currentStyle =
                User32.INSTANCE.GetWindowLongPtr(hwnd, WinUser.GWL_EXSTYLE)
                               .longValue();
        long newStyle = currentStyle | User32.WS_EX_TOPMOST |
                        ExtendedUser32.WS_EX_NOACTIVATE |
                        ExtendedUser32.WS_EX_TOOLWINDOW |
                        ExtendedUser32.WS_EX_LAYERED | ExtendedUser32.WS_EX_TRANSPARENT;
        User32.INSTANCE.SetWindowLongPtr(hwnd, WinUser.GWL_EXSTYLE,
                new Pointer(newStyle));
        // enforceTopmost skips windows that are not showing.
        WindowOrder.setWindowTopmost(hwnd);
    }

    /** The window factory the renderer uses: a styled, transparent, click-through window. */
    private TransparentWindow createStyledHintMeshWindow() {
        TransparentWindow window = new TransparentWindow(null);
        window.setBeforePaint(() -> beforeHintMeshWindowPaint(window));
        hintMeshWindowsShowingNothing.add(window);
        applyOverlayExStyles(hwnd(window));
        excludeFromPeek(hwnd(window));
        applyCaptureExclusion(hwnd(window), captureExclusion(hintMeshExcludedFromCapture));
        setWindowCloaked(hwnd(window), true);
        return window;
    }

    @Override
    public void preWarmFontsAndWindows(Set<HintMeshConfiguration> hintMeshConfigurations) {
        QtHintFont.preWarm(hintMeshConfigurations);
        logger.debug("Screens " + WindowsScreen.findScreens());
        hintMeshRenderer.preWarmHintMeshWindows(WindowsScreen.findScreens());
        // They stay shown, cloaked: a window that shows reaches the screen a frame after the
        // windows already shown.
        hintMeshRenderer.windows().forEach(TransparentWindow::show);
        preWarmZoomWindow();
        indicatorLoop.start();
    }

    /** A full-screen window appearing for the first time makes Windows rearrange how it
     *  assembles the desktop, which costs a frame. Direct3D is left to the first zoom: a
     *  device holds the graphics driver and its surfaces for as long as it lives. */
    private void preWarmZoomWindow() {
        if (zoomHwnd != null)
            return;
        long before = System.nanoTime();
        createZoomWindow();
        placeZoomWindow(
                WindowsScreen.findActiveScreen(mouse.findMousePosition()).rectangle());
        logger.debug("Pre-warmed the zoom window in " +
                     (System.nanoTime() - before) / 1_000_000 + "ms");
    }

    private void placeZoomWindow(Rectangle screenRectangle) {
        User32.INSTANCE.SetWindowPos(zoomHwnd, null, screenRectangle.x(),
                screenRectangle.y(), screenRectangle.width(), screenRectangle.height(),
                User32.SWP_NOZORDER | WinUser.SWP_SHOWWINDOW);
    }

    private void createZoomWindow() {
        WinUser.WNDCLASSEX wClass = new WinUser.WNDCLASSEX();
        zoomWindowProc = WindowsLayeredWindow::windowProc;
        wClass.lpszClassName = "MousemasterZoomWindow";
        wClass.lpfnWndProc = zoomWindowProc;
        User32.INSTANCE.RegisterClassEx(wClass);
        zoomHwnd = User32.INSTANCE.CreateWindowEx(
                ExtendedUser32.WS_EX_TOOLWINDOW |
                ExtendedUser32.WS_EX_NOACTIVATE | ExtendedUser32.WS_EX_LAYERED |
                ExtendedUser32.WS_EX_TRANSPARENT,
                wClass.lpszClassName, "MousemasterZoom", WinUser.WS_POPUP,
                0, 0, 10, 10, null, null,
                Kernel32.INSTANCE.GetModuleHandle(null), null);
        // Layered and transparent is what makes it click-through for other processes.
        User32.INSTANCE.SetLayeredWindowAttributes(zoomHwnd, 0, (byte) 255, WinUser.LWA_ALPHA);
        // Never hidden: a cloaked window is still drawn, so it can hold an image before it shows.
        setWindowCloaked(zoomHwnd, true);
        // Without this the duplicated frame contains the zoom window: infinite mirror.
        ExtendedUser32.INSTANCE.SetWindowDisplayAffinity(zoomHwnd,
                ExtendedUser32.WDA_EXCLUDEFROMCAPTURE);
        zoomDuplication = new WindowsDesktopDuplication();
        zoomRenderer = new WindowsZoomRenderer(zoomDuplication);
    }

    @Override
    public void setIndicator(IndicatorSnapshot snapshot) {
        setIndicatorDraw(snapshot);
    }

    @Override
    public void hideIndicator() {
        setIndicatorDraw(null);
    }

    /** A draw that looks the same as the latest one changes no frame: the indicator thread
     *  reads the time and the mouse itself. */
    private void setIndicatorDraw(IndicatorSnapshot snapshot) {
        IndicatorDraw indicatorDraw = new IndicatorDraw(snapshot, currentZoom, mousePosition,
                hintMeshRenderer.lastSelectedHintColors(), null);
        IndicatorDraw latestIndicatorDraw = indicatorLoop.latestIndicatorDraw();
        if (latestIndicatorDraw != null && indicatorDraw.looksTheSameAs(latestIndicatorDraw)) {
            if (indicatorDrawPending)
                showLayeredWindowsTogether();
            return;
        }
        if (snapshot != null) {
            indicatorExcludedFromCapture =
                    snapshot.indicator(System.nanoTime()).excludeFromCapture();
            indicatorLoop.setExcludedFromCapture(captureExclusion(indicatorExcludedFromCapture));
        }
        if (indicatorDrawPending) {
            pendingShow = new PendingShow(new CompletableFuture<>(), new CompletableFuture<>());
            indicatorDraw = new IndicatorDraw(snapshot, currentZoom, mousePosition,
                    indicatorDraw.lastSelectedHintColors(), pendingShow);
        }
        indicatorLoop.setIndicatorDraw(indicatorDraw);
        if (pendingShow != null)
            showLayeredWindowsTogether();
    }

    @Override
    public LayerAnchor layerAnchor(
            Map<IndicatorPosition, List<Point>> pointsByPosition,
            Map<Area, List<Rectangle>> rectanglesByArea,
            Map<Point, HintRectangles> hintRectanglesByPoint) {
        return indicatorLoop.layerAnchor(pointsByPosition, rectanglesByArea,
                hintRectanglesByPoint);
    }

    @Override
    public Rectangle hintBoxRectangle(Hint hint) {
        return hintMeshRenderer.hintBoxRectangle(hint);
    }

    @Override
    public boolean canZoom(Rectangle screenRectangle) {
        if (zoomHwnd == null)
            createZoomWindow();
        // An output duplicates once per application, so the zoom takes it over from a Desktop
        // Duplication capture, which falls back to the Qt grab until the zoom gives it back.
        List<WindowsDesktopFrameCapture> covering = desktopCaptures.stream()
                .filter(capture -> capture instanceof WindowsDesktopDuplicationCapture &&
                                   capture.covers(screenRectangle))
                .toList();
        covering.forEach(WindowsDesktopFrameCapture::close);
        desktopCaptures.removeAll(covering);
        return zoomRenderer.prepare(zoomHwnd, screenRectangle);
    }

    @Override
    public void setZoom(Zoom zoom) {
        if (Objects.equals(currentZoom, zoom))
            return;
        // Magnifying where the hints and the indicator go, over a screen that Direct3D
        // cannot magnify, would send clicks to the wrong place.
        if (zoom != null && !canZoom(zoom.screenRectangle()))
            zoom = null;
        Zoom previousZoom = currentZoom;
        currentZoom = zoom;
        if (currentZoom == null) {
            zoomWindowShowing = false;
            setWindowCloaked(zoomHwnd, true);
        }
        else if (previousZoom == null ||
                 !previousZoom.screenRectangle().equals(currentZoom.screenRectangle()))
            // Still transparent: updateZoomWindow reveals it once it holds a frame.
            placeZoomWindow(currentZoom.screenRectangle());
        if (previousZoom == null && currentZoom != null) {
            updateCaptureExclusions();
            // Duplication hands over the desktop as Windows assembled it, so the
            // exclusions only reach the next frame it assembles.
            Dwmapi.INSTANCE.DwmFlush();
            zoomRenderer.discardFrame();
        }
        else if (previousZoom != null && currentZoom == null) {
            updateCaptureExclusions();
            zoomDuplication.releaseDuplication();
        }
        IndicatorDraw indicatorDraw = indicatorLoop.latestIndicatorDraw();
        if (indicatorDraw != null)
            indicatorLoop.setIndicatorDraw(new IndicatorDraw(indicatorDraw.snapshot(), currentZoom,
                    mousePosition, hintMeshRenderer.lastSelectedHintColors(), null));
        if (hintMeshRenderer.showing()) {
            for (TransparentWindow window : hintMeshRenderer.windows())
                User32.INSTANCE.InvalidateRect(hwnd(window), null, true);
        }
        updateZoomWindow(0);
    }

    /** Aero Peek hides the other windows while the mouse stays on a taskbar thumbnail. When
     *  Peek ends, Windows shows a window for a moment where it was when Peek started. */
    static void excludeFromPeek(WinDef.HWND hwnd) {
        Dwmapi.INSTANCE.DwmSetWindowAttribute(hwnd, Dwmapi.DWMWA_EXCLUDED_FROM_PEEK,
                new IntByReference(1), 4);
    }

    /** This hides the window from every capture, not just ours, and each call makes it flicker. */
    static void applyCaptureExclusion(WinDef.HWND hwnd, boolean excluded) {
        ExtendedUser32.INSTANCE.SetWindowDisplayAffinity(hwnd,
                excluded ? ExtendedUser32.WDA_EXCLUDEFROMCAPTURE : ExtendedUser32.WDA_NONE);
    }

    private void updateCaptureExclusions() {
        indicatorLoop.setExcludedFromCapture(captureExclusion(indicatorExcludedFromCapture));
        if (!hintMeshExcludedFromCapture)
            for (WinDef.HWND hwnd : hintMeshHwnds())
                applyCaptureExclusion(hwnd, captureExclusion(hintMeshExcludedFromCapture));
    }

    private boolean captureExclusion(boolean excludedFromCapture) {
        return currentZoom != null || excludedFromCapture || capturing;
    }

    /**
     * The reason we don't call setHintMesh with the match hint is because
     * that does not keep the group box borders of the previous hint mesh.
     */
    @Override
    public void animateHintMatch(Hint hint) {
        hintMeshRenderer.animateHintMatch(hint, WindowsScreen.findScreens());
        showHintMeshLayeredWindows();
    }

    @Override
    public void stopHintMatchAnimation() {
        hintMeshRenderer.stopHintMatchAnimation();
        showHintMeshLayeredWindows();
    }

    @Override
    public void preWarmHintMesh(HintMesh hintMesh, Zoom zoom) {
        hintMeshRenderer.preWarmHintMesh(hintMesh, zoom, WindowsScreen.findScreens());
    }

    @Override
    public void releaseUnusedImages() {
        hintMeshRenderer.windows().forEach(WindowBackingStore::release);
        hintMeshLayeredWindows.forEach(WindowsLayeredWindow::releaseImage);
        ImageChunks.disposeFreeChunkImages();
    }

    @Override
    public void setHintMesh(HintMesh hintMesh, Zoom zoom, boolean animate) {
        if (hintMesh.excludeFromCapture() != hintMeshExcludedFromCapture) {
            hintMeshExcludedFromCapture = hintMesh.excludeFromCapture();
            for (WinDef.HWND hwnd : hintMeshHwnds())
                applyCaptureExclusion(hwnd, captureExclusion(hintMeshExcludedFromCapture));
        }
        boolean wasShowing = hintMeshRenderer.showing();
        hintMeshRenderer.setHintMesh(hintMesh, zoom, animate, WindowsScreen.findScreens());
        if (!wasShowing)
            setTopmost();
        showHintMeshLayeredWindows();
    }

    @Override
    public void hideHintMesh(boolean animate) {
        hintMeshRenderer.hideHintMesh(animate);
        showHintMeshLayeredWindows();
    }

    @Override
    public boolean hintTransitionAnimating() {
        return hintMeshRenderer.transitionAnimating();
    }

    @Override
    public boolean hintMeshBuildPending() {
        return hintMeshRenderer.buildPending();
    }

    @Override
    public boolean hintMeshBuildRunning() {
        return hintMeshRenderer.buildRunning();
    }

    void setMousePosition(WinDef.POINT mousePosition) {
        this.mousePosition = mousePosition;
        indicatorLoop.setMousePosition(mousePosition);
    }


    private record PendingCapture(Rectangle captureRectangle, int scaledWidth, int scaledHeight,
                                  WindowsDesktopFrameCapture frameCapture,
                                  CompletableFuture<byte[]> capturedRgb,
                                  CompletableFuture<DesktopCapture> capture) {
    }

    @Override
    public Future<DesktopCapture> startDesktopCapture(Rectangle captureRectangle, int scaledWidth,
                                                      int scaledHeight) {
        return startPendingCapture(captureRectangle, scaledWidth, scaledHeight).capture();
    }

    @Override
    public DesktopCapture captureDesktop(Rectangle captureRectangle, int scaledWidth,
                                         int scaledHeight) {
        PendingCapture pendingCapture =
                startPendingCapture(captureRectangle, scaledWidth, scaledHeight);
        pendingCapture.capturedRgb().join();
        completeDoneCaptures();
        return pendingCapture.capture().join();
    }

    private PendingCapture startPendingCapture(Rectangle captureRectangle, int scaledWidth,
                                               int scaledHeight) {
        PendingCapture pendingCapture = new PendingCapture(captureRectangle, scaledWidth,
                scaledHeight, captureCovering(captureRectangle), new CompletableFuture<>(),
                new CompletableFuture<>());
        pendingCaptures.add(pendingCapture);
        lastCaptureStartNanos = System.nanoTime();
        if (!capturing) {
            capturing = true;
            if (currentZoom == null)
                updateCaptureExclusions();
        }
        pendingCapture.frameCapture().startCapture(captureRectangle, scaledWidth, scaledHeight,
                pendingCapture.capturedRgb());
        return pendingCapture;
    }

    private void completeDoneCaptures() {
        List<PendingCapture> doneCaptures =
                pendingCaptures.stream()
                               .filter(pendingCapture -> pendingCapture.capturedRgb().isDone())
                               .toList();
        if (doneCaptures.isEmpty())
            return;
        for (PendingCapture doneCapture : doneCaptures) {
            Rectangle captureRectangle = doneCapture.captureRectangle();
            byte[] capturedRgb = doneCapture.capturedRgb().join();
            String source = capturedRgb != null ?
                    doneCapture.frameCapture().getClass().getSimpleName() : "Qt";
            try {
                byte[] scaledBytes = capturedRgb != null ? capturedRgb
                        : qtGrabbedRgb(captureRectangle, doneCapture.scaledWidth(),
                                doneCapture.scaledHeight());
                logger.debug("Captured desktop " + captureRectangle.width() + "x" +
                             captureRectangle.height() + " via " + source);
                doneCapture.capture().complete(new DesktopCapture(captureRectangle, scaledBytes,
                        doneCapture.scaledWidth(), doneCapture.scaledHeight()));
            }
            catch (Throwable e) {
                doneCapture.capture().completeExceptionally(e);
            }
        }
        pendingCaptures.removeAll(doneCaptures);
    }

    @Override
    public DesktopChanges desktopChanges() {
        return desktopChanges;
    }

    @Override
    public void reportDesktopChanges() {
        for (WindowsDesktopFrameCapture capture : desktopCaptures)
            if (capture instanceof WindowsGraphicsCapture graphicsCapture)
                graphicsCapture.reportChanges();
    }

    /** Watches the output of each capture, and of each later capture until unwatchDesktop. */
    @Override
    public void watchDesktop() {
        desktopWatched = true;
        for (WindowsDesktopFrameCapture capture : desktopCaptures)
            if (capture instanceof WindowsGraphicsCapture graphicsCapture)
                graphicsCapture.watch();
    }

    @Override
    public void unwatchDesktop() {
        desktopWatched = false;
        for (WindowsDesktopFrameCapture capture : desktopCaptures)
            if (capture instanceof WindowsGraphicsCapture graphicsCapture)
                graphicsCapture.unwatch();
    }

    @Override
    public boolean capturedOverlayShowing() {
        return currentZoom == null &&
               (hintMeshRenderer.showing() && !hintMeshExcludedFromCapture ||
                !indicatorExcludedFromCapture && indicatorLoop.windowOnScreen());
    }

    private WindowsDesktopFrameCapture captureCovering(Rectangle captureRectangle) {
        for (WindowsDesktopFrameCapture capture : desktopCaptures)
            if (capture.covers(captureRectangle))
                return capture;
        WindowsDesktopFrameCapture capture = WindowsGraphicsCapture.supported() ?
                new WindowsGraphicsCapture(captureRectangle, desktopChanges) :
                new WindowsDesktopDuplicationCapture(captureRectangle);
        desktopCaptures.add(capture);
        if (desktopWatched && capture instanceof WindowsGraphicsCapture graphicsCapture)
            graphicsCapture.watch();
        return capture;
    }


    /** Qt grab of the desktop under the capture rectangle, with our windows WDA-excluded. */
    private byte[] qtGrabbedRgb(Rectangle captureRectangle, int scaledWidth, int scaledHeight) {
        Dwmapi.INSTANCE.DwmFlush();
        QPixmap capture = QGuiApplication.primaryScreen().grabWindow(
                0, captureRectangle.x(), captureRectangle.y(), captureRectangle.width(),
                captureRectangle.height());
        QImage image = capture.toImage();
        capture.dispose();
        QImage smallImage = image.scaled(scaledWidth, scaledHeight,
                Qt.AspectRatioMode.IgnoreAspectRatio,
                Qt.TransformationMode.SmoothTransformation);
        image.dispose();
        QImage scaled = smallImage.convertToFormat(QImage.Format.Format_RGB888);
        smallImage.dispose();
        byte[] scaledBytes = readRows(scaled, scaledWidth, scaledHeight, 3);
        scaled.dispose();
        return scaledBytes;
    }

    /** Copies row by row: Qt pads each scanline to a 4-byte boundary. */
    private static byte[] readRows(QImage image, int width, int height,
                                   int bytesPerPixel) {
        ByteBuffer bits = image.bits();
        int stride = (int) image.bytesPerLine();
        int rowLength = width * bytesPerPixel;
        byte[] bytes = new byte[rowLength * height];
        for (int y = 0; y < height; y++) {
            bits.position(y * stride);
            bits.get(bytes, y * rowLength, rowLength);
        }
        return bytes;
    }
}
