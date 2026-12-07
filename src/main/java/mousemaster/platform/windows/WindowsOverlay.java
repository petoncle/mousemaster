package mousemaster.platform.windows;

import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.*;
import com.sun.jna.ptr.IntByReference;
import io.qt.core.QEvent;
import io.qt.core.Qt;
import io.qt.gui.QImage;
import io.qt.gui.QPixmap;
import io.qt.widgets.QApplication;
import mousemaster.*;
import mousemaster.platform.Overlay;
import mousemaster.platform.DesktopCapture;
import mousemaster.platform.DesktopChanges;
import mousemaster.qt.*;
import mousemaster.renderer.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import java.nio.ByteBuffer;

public class WindowsOverlay implements Overlay {

    private static final Logger logger = LoggerFactory.getLogger(WindowsOverlay.class);

    private static final Duration ZOOM_IDLE_RELEASE = Duration.ofSeconds(30);

    private final WindowsMouseController mouse;
    private IndicatorRenderer followingIndicatorRenderer;
    private final List<IndicatorRenderer> followingIndicatorRenderers = new ArrayList<>();
    private final List<WindowsLayeredWindow> followingIndicatorWindows = new ArrayList<>();
    private final List<IndicatorRenderer> anchoredIndicatorRenderers = new ArrayList<>();
    private final List<WindowsLayeredWindow> anchoredIndicatorWindows = new ArrayList<>();
    private final List<WindowsLayeredWindow> hintMeshLayeredWindows = new ArrayList<>();
    private final Set<TransparentWindow> hintMeshWindowsShowingNothing = new HashSet<>();
    private final Map<TransparentWindow, Double> opacityByInvisibleHintMeshWindow =
            new HashMap<>();
    private List<WindowsLayeredWindow> unsentLayeredWindows = List.of();
    /** After a mode change, the hint mesh layered windows go out with the indicator, drawn
     *  last. */
    private boolean indicatorDrawPending;
    private final Map<IndicatorLayerCopyKey, IndicatorRenderer>
            anchoredIndicatorRendererByCopyKey = new LinkedHashMap<>();
    private Map<IndicatorLayerCopyKey, IndicatorConfiguration> indicatorByCopyKey = Map.of();
    private List<IndicatorRenderer.WindowLayerGroup> currentWindowLayerGroups = List.of();
    private List<WindowsLayeredWindow> indicatorWindowsAboveOverlay = List.of();
    private List<WindowsLayeredWindow> indicatorWindowsBelowOverlay = List.of();
    private Map<WindowsLayeredWindow, Set<String>> layerNamesByIndicatorWindow = Map.of();
    private Map<Integer, Set<String>> layerNamesByAnchoredWindowIndex = Map.of();
    private Map<Integer, Set<String>> layerNamesByAnchoredRendererIndex = Map.of();
    private boolean compositorWaitPending;
    private boolean indicatorIsCursor;
    private boolean indicatorExcludedFromCapture;
    private boolean hintMeshExcludedFromCapture;
    private IndicatorConfiguration currentCursorIndicator;
    private double currentCursorScale;
    private boolean currentIncludeOriginalCursor;
    private boolean currentCursorAnimating;
    private boolean mousePositionMissing;
    /** Owns no QWidget, so it can be created eagerly (no QtJambi native-load ordering). */
    private final HintMeshRenderer hintMeshRenderer;
    private WinDef.HWND zoomHwnd;
    private WinUser.WindowProc zoomWindowProc;
    private WindowsZoomRenderer zoomRenderer;
    /** Reused across vision captures; created on first use. */
    private final List<WindowsDesktopFrameCapture> desktopCaptures = new ArrayList<>();
    private final List<PendingCapture> pendingCaptures = new ArrayList<>();
    private boolean desktopWatched;
    private final DesktopChanges desktopChanges = new DesktopChanges();
    private WindowsDesktopDuplication zoomDuplication;
    private Zoom currentZoom;
    private boolean zoomWindowShowing;
    private double zoomIdleTimer;
    private double zoomFrameWait;
    private Runnable messagePump;

    public WindowsOverlay(WindowsMouseController mouse) {
        this.mouse = mouse;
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
        sendHintMeshLayeredWindows();
    }

    @Override
    public void update(double delta) {
        completeDoneCaptures();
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
            setWindowTopmost(zoomHwnd);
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
        WinDef.RECT excludeShadow = windowRectExcludingShadow(foregroundWindow);
        Rectangle window = new Rectangle(excludeShadow.left, excludeShadow.top,
                excludeShadow.right - excludeShadow.left,
                excludeShadow.bottom - excludeShadow.top);
        if (window.isEmpty())
            return WindowsScreen.findActiveScreen(mouse.findMousePosition()).rectangle();
        return window;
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
        List<WinDef.HWND> hwnds = new ArrayList<>();
        // First in the hwnds list means drawn on top.
        for (WindowsLayeredWindow indicatorWindow : indicatorWindowsAboveOverlay)
            hwnds.add(indicatorWindow.hwnd());
        hwnds.addAll(hintMeshHwnds());
        for (WindowsLayeredWindow indicatorWindow : indicatorWindowsBelowOverlay)
            hwnds.add(indicatorWindow.hwnd());
        if (zoomHwnd != null)
            hwnds.add(zoomHwnd);
        for (WinDef.HWND hwnd : hintMeshHwnds())
            setWindowCloaked(hwnd, !hintMeshRenderer.showing());
        if (hwnds.isEmpty())
            return;
        if (currentZoom != null) {
            // During zoom, use relative positioning to maintain z-order.
            // Avoid SetWindowPos(hwnd, HWND_TOPMOST) which causes a DWM
            // recomposition glitch visible as a brief indicator flicker.
            for (int i = 1; i < hwnds.size(); i++)
                User32.INSTANCE.SetWindowPos(hwnds.get(i), hwnds.get(i - 1),
                        0, 0, 0, 0,
                        WinUser.SWP_NOMOVE | WinUser.SWP_NOSIZE | WinUser.SWP_NOACTIVATE);
            return;
        }
        setWindowTopmost(hwnds.getFirst());
        boolean allOtherWindowsAreBelowInOrder = true;
        for (int windowIndex = 0; windowIndex < hwnds.size() - 1; windowIndex++) {
            if (topmost(hwnds.get(windowIndex + 1)) && hwnds.get(windowIndex + 1)
                     .equals(windowBelow(hwnds.get(windowIndex), hwnds)))
                continue;
            allOtherWindowsAreBelowInOrder = false;
            break;
        }
        if (allOtherWindowsAreBelowInOrder)
            return;
        for (int windowIndex = hwnds.size() - 1; windowIndex >= 0; windowIndex--)
            setWindowTopmost(hwnds.get(windowIndex));
    }

    /** Our hidden IME window sits directly above the overlay that owns it. */
    private WinDef.HWND windowBelow(WinDef.HWND hwnd, List<WinDef.HWND> hwnds) {
        WinDef.HWND nextHwnd = hwnd;
        do {
            nextHwnd = User32.INSTANCE.GetWindow(nextHwnd,
                    new WinDef.DWORD(User32.GW_HWNDNEXT));
        } while (nextHwnd != null && !hwnds.contains(nextHwnd));
        return nextHwnd;
    }

    private void setWindowTopmost(WinDef.HWND hwnd) {
        User32.INSTANCE.SetWindowPos(hwnd, ExtendedUser32.HWND_TOPMOST, 0, 0, 0, 0,
                WinUser.SWP_NOMOVE | WinUser.SWP_NOSIZE | WinUser.SWP_NOACTIVATE);
    }

    private static void setWindowCloaked(WinDef.HWND hwnd, boolean cloaked) {
        if (Dwmapi.isCloaked(hwnd) == cloaked)
            return;
        Dwmapi.INSTANCE.DwmSetWindowAttribute(hwnd, Dwmapi.DWMWA_CLOAK,
                new IntByReference(cloaked ? 1 : 0), 4);
    }

    private static boolean topmost(WinDef.HWND hwnd) {
        return (User32.INSTANCE.GetWindowLongPtr(hwnd, WinUser.GWL_EXSTYLE).longValue() &
                User32.WS_EX_TOPMOST) != 0;
    }


    private void moveAndResizeIndicatorWindow() {
        moveAndResizeIndicatorWindow(mouse.findMousePosition());
    }

    private void moveAndResizeIndicatorWindow(WinDef.POINT mousePosition) {
        showIndicator(currentWindowLayerGroups, indicatorByCopyKey, Set.of(), Map.of(),
                Map.of(), Map.of(), mousePosition);
    }

    /**
     * The anchored layers and the copies of a window layer group are drawn in one window: when
     * IndicatorRenderer.anchoredLayers splits the anchored layers into more window images, a
     * layer leaves one window image and enters another in the same update.
     */
    private void showIndicator(
            List<IndicatorRenderer.WindowLayerGroup> windowLayerGroups,
            Map<IndicatorLayerCopyKey, IndicatorConfiguration> indicatorByCopyKey,
            Set<String> layerNamesToAnchor,
            Map<IndicatorPosition, List<Point>> pointsByPosition,
            Map<Area, List<Rectangle>> rectanglesByArea,
            Map<Point, HintRectangles> hintRectanglesByPoint, WinDef.POINT mousePosition) {
        Set<Screen> screens = WindowsScreen.findScreens();
        List<WindowsLayeredWindow> windows = new ArrayList<>();
        List<List<IndicatorRenderer.WindowImage>> windowImages = new ArrayList<>();
        Map<WindowsLayeredWindow, Set<String>> layerNamesByWindow = new HashMap<>();
        List<WindowsLayeredWindow> windowsAboveOverlay = new ArrayList<>();
        List<WindowsLayeredWindow> windowsBelowOverlay = new ArrayList<>();
        List<Integer> windowIndexByAnchoredGroupIndex = IndicatorRenderer.indexesKeepingLayers(
                IndicatorRenderer.anchoredWindowLayerNameSets(windowLayerGroups),
                layerNamesByAnchoredWindowIndex);
        List<Integer> rendererIndexByAnchoredImageIndex = IndicatorRenderer.indexesKeepingLayers(
                IndicatorRenderer.anchoredRendererLayerNameSets(windowLayerGroups),
                layerNamesByAnchoredRendererIndex);
        Map<Integer, Set<String>> layerNamesByAnchoredWindowIndex = new HashMap<>();
        Map<Integer, Set<String>> layerNamesByAnchoredRendererIndex = new HashMap<>();
        int followingIndex = 0;
        int anchoredGroupIndex = 0;
        int anchoredImageIndex = 0;
        for (IndicatorRenderer.WindowLayerGroup windowLayerGroup : windowLayerGroups) {
            Set<String> layerNames = windowLayerGroup.layerNames();
            WindowsLayeredWindow window;
            if (windowLayerGroup.followMouse())
                window = indicatorWindow(followingIndicatorWindows, followingIndex, false);
            else {
                int windowIndex = windowIndexByAnchoredGroupIndex.get(anchoredGroupIndex++);
                window = indicatorWindow(anchoredIndicatorWindows, windowIndex, true);
                layerNamesByAnchoredWindowIndex.put(windowIndex, layerNames);
            }
            List<IndicatorRenderer.WindowImage> images = new ArrayList<>();
            for (IndicatorLayerCopyKey copyKey : windowLayerGroup.copyKeys())
                images.add(windowImage(anchoredIndicatorRendererByCopyKey.get(copyKey),
                        indicatorByCopyKey.get(copyKey), Set.of(), Map.of(), Map.of(),
                        Map.of(), mousePosition, screens));
            for (IndicatorConfiguration indicator : windowLayerGroup.indicators()) {
                if (windowLayerGroup.followMouse()) {
                    images.add(windowImage(followingIndicatorRenderer(followingIndex++),
                            indicator, Set.of(), Map.of(), Map.of(), Map.of(), mousePosition,
                            screens));
                    continue;
                }
                int rendererIndex = rendererIndexByAnchoredImageIndex.get(anchoredImageIndex++);
                images.add(windowImage(anchoredIndicatorRenderer(rendererIndex), indicator,
                        layerNamesToAnchor, pointsByPosition, rectanglesByArea,
                        hintRectanglesByPoint, mousePosition, screens));
                layerNamesByAnchoredRendererIndex.put(rendererIndex,
                        indicator.layerByName().keySet());
            }
            windows.add(window);
            windowImages.add(images);
            layerNamesByWindow.put(window, layerNames);
            (windowLayerGroup.belowOverlay() ? windowsBelowOverlay : windowsAboveOverlay)
                    .addFirst(window);
        }
        // A layer that goes to another window reaches it before it leaves this one.
        List<WindowsLayeredWindow> changedWindows = new ArrayList<>();
        for (boolean receivesLayer : List.of(true, false))
            for (int index = 0; index < windows.size(); index++)
                if (receivesLayer != layerNamesByIndicatorWindow
                        .getOrDefault(windows.get(index), Set.of())
                        .containsAll(layerNamesByWindow.get(windows.get(index))) &&
                    windows.get(index).draw(windowImages.get(index)))
                    changedWindows.add(windows.get(index));
        for (WindowsLayeredWindow indicatorWindow : indicatorWindows())
            if (!windows.contains(indicatorWindow) && indicatorWindow.draw(List.of()))
                changedWindows.add(indicatorWindow);
        // A window that draws nothing keeps its place: a new order waits for the compositor.
        boolean orderChanged =
                !orderKept(windowsAboveOverlay, indicatorWindowsAboveOverlay) ||
                !orderKept(windowsBelowOverlay, indicatorWindowsBelowOverlay);
        if (orderChanged) {
            indicatorWindowsAboveOverlay = windowsAboveOverlay;
            indicatorWindowsBelowOverlay = windowsBelowOverlay;
        }
        layerNamesByIndicatorWindow = layerNamesByWindow;
        this.layerNamesByAnchoredWindowIndex = layerNamesByAnchoredWindowIndex;
        this.layerNamesByAnchoredRendererIndex = layerNamesByAnchoredRendererIndex;
        currentWindowLayerGroups = windowLayerGroups;
        this.indicatorByCopyKey = indicatorByCopyKey;
        sendLayeredWindows(changedWindows, orderChanged);
    }

    private static boolean orderKept(List<WindowsLayeredWindow> windows,
                                     List<WindowsLayeredWindow> currentWindows) {
        return currentWindows.stream().filter(windows::contains).toList().equals(windows);
    }

    /** What goes out right after DwmFlush shows in one frame, so slow work goes before it. */
    private void sendLayeredWindows(List<WindowsLayeredWindow> changedWindows,
                                    boolean orderChanged) {
        indicatorDrawPending = false;
        List<WindowsLayeredWindow> windows = new ArrayList<>(changedWindows);
        hintMeshLayeredWindows.stream().filter(WindowsLayeredWindow::changed).forEach(windows::add);
        if (orderChanged)
            setTopmost();
        windows.forEach(WindowsLayeredWindow::sendHidden);
        unsentLayeredWindows = windows;
        compositorWaitPending = !windows.isEmpty();
        // Qt shows a widget with a paint request that it sends later.
        QApplication.sendPostedEvents(null, QEvent.Type.UpdateLater);
        for (TransparentWindow window : hintMeshRenderer.windows())
            QApplication.sendPostedEvents(window, QEvent.Type.UpdateRequest);
        if (orderChanged || !opacityByInvisibleHintMeshWindow.isEmpty())
            waitForCompositorIfPending();
        compositorWaitPending = false;
        sendUnsentLayeredWindows();
    }

    private void sendUnsentLayeredWindows() {
        opacityByInvisibleHintMeshWindow.forEach(TransparentWindow::setWindowOpacity);
        opacityByInvisibleHintMeshWindow.clear();
        unsentLayeredWindows.forEach(WindowsLayeredWindow::send);
        unsentLayeredWindows = List.of();
    }

    private void beforeHintMeshWindowPaint(TransparentWindow window) {
        boolean showedNothing = hintMeshWindowsShowingNothing.contains(window);
        boolean showsNothing = window.showsNothing();
        if (showsNothing)
            hintMeshWindowsShowingNothing.add(window);
        else
            hintMeshWindowsShowingNothing.remove(window);
        if (compositorWaitPending && showedNothing && !showsNothing) {
            makeInvisible(window);
            return;
        }
        waitForCompositorIfPending();
        if (!unsentLayeredWindows.isEmpty() && !showedNothing && showsNothing) {
            sendUnsentLayeredWindows();
            makeInvisible(window);
        }
    }

    private void makeInvisible(TransparentWindow window) {
        opacityByInvisibleHintMeshWindow.putIfAbsent(window, window.windowOpacity());
        window.setWindowOpacity(0);
    }

    private void sendHintMeshLayeredWindows() {
        if (!indicatorDrawPending &&
            hintMeshLayeredWindows.stream().anyMatch(WindowsLayeredWindow::changed))
            sendLayeredWindows(List.of(), false);
    }

    void modeChanged() {
        indicatorDrawPending = true;
    }

    private void waitForCompositorIfPending() {
        if (!compositorWaitPending)
            return;
        compositorWaitPending = false;
        Dwmapi.INSTANCE.DwmFlush();
    }

    private WindowsLayeredWindow indicatorWindow(List<WindowsLayeredWindow> windows,
                                                   int index, boolean grows) {
        while (windows.size() <= index)
            windows.add(createLayeredWindow(grows, indicatorExcludedFromCapture));
        return windows.get(index);
    }

    private IndicatorRenderer followingIndicatorRenderer(int index) {
        while (followingIndicatorRenderers.size() <= index)
            followingIndicatorRenderers.add(new IndicatorRenderer(followingIndicatorRenderer));
        return followingIndicatorRenderers.get(index);
    }

    private IndicatorRenderer anchoredIndicatorRenderer(int index) {
        while (anchoredIndicatorRenderers.size() <= index)
            anchoredIndicatorRenderers.add(new IndicatorRenderer(followingIndicatorRenderer));
        return anchoredIndicatorRenderers.get(index);
    }

    private IndicatorRenderer.WindowImage windowImage(
            IndicatorRenderer renderer, IndicatorConfiguration indicator,
            Set<String> layerNamesToAnchor, Map<IndicatorPosition, List<Point>> pointsByPosition,
            Map<Area, List<Rectangle>> rectanglesByArea,
            Map<Point, HintRectangles> hintRectanglesByPoint, WinDef.POINT mousePosition,
            Set<Screen> screens) {
        Screen activeScreen = ScreenManager.nearestScreenContaining(screens, mousePosition.x,
                mousePosition.y);
        return renderer.renderWindowImage(indicator, layerNamesToAnchor,
                pointsByPosition, rectanglesByArea, hintRectanglesByPoint,
                mouseRectangle(mousePosition, activeScreen),
                cursorVisualCenter(activeScreen),
                screens, currentZoom,
                hintMeshRenderer.lastSelectedHintColors());
    }

    private List<WindowsLayeredWindow> indicatorWindows() {
        List<WindowsLayeredWindow> indicatorWindows =
                new ArrayList<>(followingIndicatorWindows);
        indicatorWindows.addAll(anchoredIndicatorWindows);
        return indicatorWindows;
    }

    private WindowsLayeredWindow createLayeredWindow(boolean grows,
                                                    boolean excludedFromCapture) {
        WindowsLayeredWindow window = new WindowsLayeredWindow(grows);
        applyOverlayExStyles(window.hwnd());
        applyCaptureExclusion(window.hwnd(), captureExclusion(excludedFromCapture));
        window.draw(List.of());
        window.send();
        return window;
    }

    private LayeredWindow createHintMeshLayeredWindow() {
        WindowsLayeredWindow layeredWindow =
                createLayeredWindow(false, hintMeshExcludedFromCapture);
        layeredWindow.clear();
        layeredWindow.send();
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

    /** The cursor's bounding rectangle (position + size) at the given mouse position. */
    private Rectangle mouseRectangle(WinDef.POINT mousePosition, Screen activeScreen) {
        WindowsMouseController.MouseSize mouseSize = mouse.mouseSize();
        double cursorScale = WindowsMouseController.cursorScale(activeScreen);
        return new Rectangle(mousePosition.x, mousePosition.y,
                (int) Math.round(mouseSize.width() * cursorScale),
                (int) Math.round(mouseSize.height() * cursorScale));
    }

    private Point cursorVisualCenter(Screen activeScreen) {
        Point visualCenter = mouse.cursorVisualCenter();
        double cursorScale = WindowsMouseController.cursorScale(activeScreen);
        return new Point(visualCenter.x() * cursorScale, visualCenter.y() * cursorScale);
    }

    private void createIndicatorWindows() {
        followingIndicatorRenderer = new IndicatorRenderer();
        followingIndicatorRenderers.add(followingIndicatorRenderer);
        followingIndicatorWindows.add(createLayeredWindow(false, indicatorExcludedFromCapture));
        anchoredIndicatorWindows.add(createLayeredWindow(true, indicatorExcludedFromCapture));
        setTopmost();
    }

    private void applyOverlayExStyles(WinDef.HWND hwnd) {
        long currentStyle =
                User32.INSTANCE.GetWindowLongPtr(hwnd, WinUser.GWL_EXSTYLE)
                               .longValue();
        long newStyle = currentStyle | User32.WS_EX_TOPMOST |
                        ExtendedUser32.WS_EX_NOACTIVATE |
                        ExtendedUser32.WS_EX_TOOLWINDOW |
                        ExtendedUser32.WS_EX_LAYERED | ExtendedUser32.WS_EX_TRANSPARENT;
        User32.INSTANCE.SetWindowLongPtr(hwnd, WinUser.GWL_EXSTYLE,
                new Pointer(newStyle));
        applyCaptureExclusion(hwnd, captureExclusion(false));
        // enforceTopmost skips windows that are not showing.
        setWindowTopmost(hwnd);
    }

    /** The window factory the renderer uses: a styled, transparent, click-through window. */
    private TransparentWindow createStyledHintMeshWindow() {
        TransparentWindow window = new TransparentWindow();
        window.setBeforePaint(() -> beforeHintMeshWindowPaint(window));
        hintMeshWindowsShowingNothing.add(window);
        applyOverlayExStyles(hwnd(window));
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
        if (followingIndicatorRenderer != null)
            return;
        long before = System.nanoTime();
        createIndicatorWindows();
        logger.debug("Pre-warmed the indicator window in " +
                    (long) ((System.nanoTime() - before) / 1e6) + "ms");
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
    public void setIndicator(IndicatorConfiguration indicator,
                             Map<IndicatorLayerCopyKey, IndicatorConfiguration> indicatorByCopyKey,
                             Set<String> layerNamesToAnchor,
                             Map<IndicatorPosition, List<Point>> pointsByPosition,
                             Map<Area, List<Rectangle>> rectanglesByArea,
                             Map<Point, HintRectangles> hintRectanglesByPoint,
                             int overlayZ, boolean animating,
                             boolean includeOriginalCursor) {
        Objects.requireNonNull(indicator);
        indicatorDrawPending = false;
        if (followingIndicatorRenderer == null)
            createIndicatorWindows();
        if (indicator.excludeFromCapture() != indicatorExcludedFromCapture) {
            indicatorExcludedFromCapture = indicator.excludeFromCapture();
            for (WindowsLayeredWindow indicatorWindow : indicatorWindows())
                applyCaptureExclusion(indicatorWindow.hwnd(),
                        captureExclusion(indicatorExcludedFromCapture));
        }
        IndicatorConfiguration cursorIndicator = IndicatorRenderer.cursorLayers(indicator);
        boolean renderAsCursor = cursorIndicator.renderAsCursor() && cursorIndicator.enabled();
        Map<String, IndicatorLayerConfiguration> layerByName =
                new LinkedHashMap<>(indicator.layerByName());
        if (renderAsCursor)
            layerByName.keySet().removeAll(cursorIndicator.layerByName().keySet());
        List<IndicatorRenderer.WindowLayerGroup> windowLayerGroups =
                IndicatorRenderer.windowLayerGroups(new IndicatorConfiguration(
                                indicator.renderAsCursor(), indicator.excludeFromCapture(),
                                layerByName), indicatorByCopyKey, currentWindowLayerGroups,
                        layerNamesToAnchor, overlayZ);
        if (!renderAsCursor && !indicatorIsCursor &&
            windowLayerGroups.equals(currentWindowLayerGroups) && indicatorByCopyKey.isEmpty() &&
            this.indicatorByCopyKey.isEmpty() && layerNamesToAnchor.isEmpty()) {
            sendHintMeshLayeredWindows();
            return;
        }
        if (mouse.tryFindMousePosition() == null) {
            if (!mousePositionMissing)
                logger.warn("Unable to find mouse position for indicator");
            mousePositionMissing = true;
            sendHintMeshLayeredWindows();
            return;
        }
        mousePositionMissing = false;
        WinDef.POINT mousePosition = mouse.findMousePosition();
        for (IndicatorLayerCopyKey copyKey : indicatorByCopyKey.keySet())
            if (!this.indicatorByCopyKey.containsKey(copyKey))
                anchoredIndicatorRendererByCopyKey
                        .computeIfAbsent(copyKey, copyKey_ -> new IndicatorRenderer())
                        .anchor(copyKey.layerName(), followingIndicatorRenderer);
        showIndicator(windowLayerGroups, new LinkedHashMap<>(indicatorByCopyKey),
                layerNamesToAnchor, pointsByPosition, rectanglesByArea, hintRectanglesByPoint,
                mousePosition);
        if (renderAsCursor)
            setIndicatorCursor(cursorIndicator, animating, includeOriginalCursor,
                    mousePosition);
        if (!renderAsCursor && indicatorIsCursor) {
            // The cursor changes on the next refresh, the window once it is composited.
            Dwmapi.INSTANCE.DwmFlush();
            mouse.showCursor();
            indicatorIsCursor = false;
            currentCursorIndicator = null;
        }
    }

    @Override
    public Rectangle hintBoxRectangle(Hint hint) {
        return hintMeshRenderer.hintBoxRectangle(hint);
    }

    private void setIndicatorCursor(IndicatorConfiguration indicator, boolean animating,
                                    boolean includeOriginalCursor,
                                    WinDef.POINT mousePosition) {
        Screen activeScreen = WindowsScreen.findActiveScreen(mousePosition);
        double scale = activeScreen.scale() / WindowsMouseController.cursorScale(activeScreen);
        if (indicatorIsCursor && indicator.equals(currentCursorIndicator) &&
            scale == currentCursorScale &&
            includeOriginalCursor == currentIncludeOriginalCursor &&
            animating == currentCursorAnimating)
            return;
        IndicatorRenderer.IndicatorImage image =
                followingIndicatorRenderer.renderCursorImage(indicator, scale,
                        hintMeshRenderer.lastSelectedHintColors(),
                        mouseRectangle(mousePosition, activeScreen),
                        cursorVisualCenter(activeScreen), activeScreen);
        mouse.setIndicatorCursor(image.argb(), image.width(), image.height(),
                includeOriginalCursor, !animating);
        indicatorIsCursor = true;
        currentCursorIndicator = indicator;
        currentCursorScale = scale;
        currentIncludeOriginalCursor = includeOriginalCursor;
        currentCursorAnimating = animating;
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
        if (followingIndicatorRenderer != null)
            moveAndResizeIndicatorWindow();
        if (hintMeshRenderer.showing()) {
            for (TransparentWindow window : hintMeshRenderer.windows())
                User32.INSTANCE.InvalidateRect(hwnd(window), null, true);
        }
        updateZoomWindow(0);
    }

    /** This hides the window from every capture, not just ours, and each call makes it flicker. */
    private static void applyCaptureExclusion(WinDef.HWND hwnd, boolean excluded) {
        ExtendedUser32.INSTANCE.SetWindowDisplayAffinity(hwnd,
                excluded ? ExtendedUser32.WDA_EXCLUDEFROMCAPTURE : ExtendedUser32.WDA_NONE);
    }

    private void updateCaptureExclusions() {
        if (!indicatorExcludedFromCapture)
            for (WindowsLayeredWindow indicatorWindow : indicatorWindows())
                applyCaptureExclusion(indicatorWindow.hwnd(),
                        captureExclusion(indicatorExcludedFromCapture));
        if (!hintMeshExcludedFromCapture)
            for (WinDef.HWND hwnd : hintMeshHwnds())
                applyCaptureExclusion(hwnd, captureExclusion(hintMeshExcludedFromCapture));
    }

    private boolean captureExclusion(boolean excludedFromCapture) {
        return currentZoom != null || excludedFromCapture || !pendingCaptures.isEmpty();
    }

    @Override
    public void hideIndicator() {
        if (indicatorIsCursor) {
            mouse.showCursor();
            indicatorIsCursor = false;
            currentCursorIndicator = null;
        }
        List<WindowsLayeredWindow> changedWindows = new ArrayList<>();
        for (WindowsLayeredWindow indicatorWindow : indicatorWindows())
            if (indicatorWindow.draw(List.of()))
                changedWindows.add(indicatorWindow);
        sendLayeredWindows(changedWindows, false);
        indicatorByCopyKey = Map.of();
        currentWindowLayerGroups = List.of();
        layerNamesByIndicatorWindow = Map.of();
    }

    /**
     * The reason we don't call setHintMesh with the match hint is because
     * that does not keep the group box borders of the previous hint mesh.
     */
    @Override
    public void animateHintMatch(Hint hint) {
        hintMeshRenderer.animateHintMatch(hint, WindowsScreen.findScreens());
        sendHintMeshLayeredWindows();
    }

    @Override
    public void stopHintMatchAnimation() {
        hintMeshRenderer.stopHintMatchAnimation();
        sendHintMeshLayeredWindows();
    }

    @Override
    public void preWarmHintMesh(HintMesh hintMesh, Zoom zoom) {
        hintMeshRenderer.preWarmHintMesh(hintMesh, zoom, WindowsScreen.findScreens());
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
        sendHintMeshLayeredWindows();
    }

    @Override
    public void hideHintMesh(boolean animate) {
        hintMeshRenderer.hideHintMesh(animate);
        sendHintMeshLayeredWindows();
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

    void mouseMoved(WinDef.POINT mousePosition) {
        if (indicatorIsCursor) {
            // The OS moves the cursor; only re-install when the scale of the image changes or a
            // color depends on where it is.
            Screen activeScreen = WindowsScreen.findActiveScreen(mousePosition);
            double scale = activeScreen.scale() / WindowsMouseController.cursorScale(activeScreen);
            boolean scaleChanged = scale != currentCursorScale;
            if (currentCursorIndicator != null && (scaleChanged ||
                    !IndicatorRenderer.looksTheSameAnywhere(currentCursorIndicator,
                            hintMeshRenderer.lastSelectedHintColors()))) {
                IndicatorRenderer.IndicatorImage image =
                        followingIndicatorRenderer.renderCursorImage(
                                currentCursorIndicator, scale,
                                hintMeshRenderer.lastSelectedHintColors(),
                                mouseRectangle(mousePosition, activeScreen),
                                cursorVisualCenter(activeScreen), activeScreen);
                mouse.setIndicatorCursor(image.argb(), image.width(), image.height(),
                        currentIncludeOriginalCursor, scaleChanged);
                currentCursorScale = scale;
            }
            if (currentWindowLayerGroups.stream()
                                        .noneMatch(IndicatorRenderer.WindowLayerGroup::followMouse))
                return;
        }
        if (followingIndicatorRenderer == null)
             return;
        // During zoom, currentZoom still has the previous frame's zoom center
        // (it will be updated right after by ZoomManager in WindowsPlatform.sleep).
        // Positioning here would use that stale center, causing a brief
        // mispositioning until setZoom() corrects it.
        if (currentZoom != null)
            return;
        moveAndResizeIndicatorWindow(mousePosition);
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
        if (pendingCaptures.size() == 1 && currentZoom == null)
            updateCaptureExclusions();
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
        if (pendingCaptures.isEmpty() && currentZoom == null)
            updateCaptureExclusions();
    }

    /** The windows of the overlays that show now and that their setting does not exclude from
     *  captures. */
    private List<WinDef.HWND> capturedOverlayHwnds() {
        List<WinDef.HWND> hwnds = new ArrayList<>();
        if (hintMeshRenderer.showing() && !hintMeshExcludedFromCapture)
            hwnds.addAll(hintMeshHwnds());
        if (!indicatorExcludedFromCapture)
            for (WindowsLayeredWindow indicatorWindow : indicatorWindows())
                if (indicatorWindow.onScreen())
                    hwnds.add(indicatorWindow.hwnd());
        return hwnds;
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
        return currentZoom == null && !capturedOverlayHwnds().isEmpty();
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
        QPixmap capture = QApplication.primaryScreen().grabWindow(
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
