package mousemaster.platform.macos;

import io.qt.core.QPoint;
import mousemaster.Mousemaster;
import mousemaster.hint.Hint;
import mousemaster.hint.HintMesh;
import mousemaster.hint.HintMeshConfiguration;
import mousemaster.hint.HintRectangles;
import mousemaster.indicator.IndicatorPosition;
import mousemaster.indicator.IndicatorSnapshot;
import mousemaster.indicator.LayerAnchor;
import mousemaster.platform.DesktopCapture;
import mousemaster.platform.DesktopChanges;
import mousemaster.platform.IndicatorWindowOverlay;
import mousemaster.qt.QtHintFont;
import mousemaster.qt.TransparentWindow;
import mousemaster.renderer.HintMeshRenderer;
import mousemaster.renderer.IndicatorWindow;
import mousemaster.renderer.IndicatorWindowRenderer;
import mousemaster.screen.Area;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;
import mousemaster.zoom.Zoom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;

public class MacosOverlay implements IndicatorWindowOverlay {

    private static final Logger logger = LoggerFactory.getLogger(MacosOverlay.class);

    private final MacosMouseController mouse;
    private final MacosFocusedWindowReader focusedWindowReader =
            new MacosFocusedWindowReader();
    private final HintMeshRenderer hintMeshRenderer;
    private final Map<Screen, MacosDesktopCapture> desktopCaptureByScreen = new HashMap<>();
    private boolean desktopWatched;
    private final DesktopChanges desktopChanges = new DesktopChanges();

    private final IndicatorWindowRenderer indicatorWindowRenderer;
    private final Map<IndicatorWindow, Long> levelByIndicatorWindow = new HashMap<>();
    private boolean indicatorExcludedFromCapture;
    private boolean hintMeshExcludedFromCapture;
    private MacosZoomRenderer zoomRenderer;
    private Zoom currentZoom;
    private double zoomFrameWait;
    private MacosFocusedWindow lastCornerRadiusWindow;
    private double lastCornerRadius;

    public MacosOverlay(MacosMouseController mouse) {
        this.mouse = mouse;
        hintMeshRenderer = new HintMeshRenderer(this::createStyledHintMeshWindow, null,
                () -> hideHintMesh(true));
        indicatorWindowRenderer = new IndicatorWindowRenderer(this, hintMeshRenderer);
    }

    @Override
    public void runPendingHintMeshWork() {
        hintMeshRenderer.runPendingWork();
    }

    @Override
    public void update(double delta) {
        hintMeshRenderer.update(delta);
        hintMeshRenderer.runPendingWork();
        updateZoomWindow(delta);
    }

    @Override
    public void flushCache() {
        hintMeshRenderer.flushCache();
    }

    /** A window keeps the level it was given, so there is no z-order to put back. */
    @Override
    public void setTopmost() {
    }

    @Override
    public void setMessagePump(Runnable pump) {
        hintMeshRenderer.setMessagePump(pump);
    }

    @Override
    public DesktopCapture captureDesktop(Rectangle captureRectangle, int scaledWidth,
                                         int scaledHeight) {
        List<MacosDesktopCapture> desktopCaptures = new ArrayList<>();
        for (Screen screen : MacosScreens.screens()) {
            if (captureRectangle.intersection(screen.rectangle()).isEmpty())
                continue;
            MacosDesktopCapture desktopCapture = desktopCaptureByScreen.get(screen);
            if (desktopCapture == null) {
                desktopCapture = new MacosDesktopCapture(screen.rectangle(), desktopChanges);
                desktopCaptureByScreen.put(screen, desktopCapture);
                if (desktopWatched)
                    desktopCapture.watch();
            }
            desktopCaptures.add(desktopCapture);
        }
        return new DesktopCapture(captureRectangle,
                MacosDesktopCapture.capture(desktopCaptures, captureRectangle, scaledWidth,
                        scaledHeight),
                scaledWidth, scaledHeight);
    }

    @Override
    public Future<DesktopCapture> startDesktopCapture(Rectangle captureRectangle, int scaledWidth,
                                                      int scaledHeight) {
        try {
            return CompletableFuture.completedFuture(
                    captureDesktop(captureRectangle, scaledWidth, scaledHeight));
        }
        catch (Throwable e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    @Override
    public DesktopChanges desktopChanges() {
        return desktopChanges;
    }

    @Override
    public void watchDesktop() {
        desktopWatched = true;
        for (MacosDesktopCapture capture : desktopCaptureByScreen.values())
            capture.watch();
    }

    @Override
    public void unwatchDesktop() {
        desktopWatched = false;
        for (MacosDesktopCapture capture : desktopCaptureByScreen.values())
            capture.unwatch();
    }

    @Override
    public void preWarmFontsAndWindows(Set<HintMeshConfiguration> hintMeshConfigurations) {
        QtHintFont.preWarm(hintMeshConfigurations);
        logger.debug("Screens " + MacosScreens.screens());
        hintMeshRenderer.preWarmHintMeshWindows(MacosScreens.screens());
        long before = System.nanoTime();
        indicatorWindowRenderer.preWarm(MacosScreens.screens());
        logger.debug("Pre-warmed the indicator window in " +
                     (long) ((System.nanoTime() - before) / 1e6) + "ms");
    }

    @Override
    public IndicatorWindow createIndicatorWindow() {
        IndicatorWindow indicatorWindow = new IndicatorWindow(null);
        MacosWindow.applyOverlayProperties(indicatorWindow, MacosWindow.aboveOverlayLevel);
        levelByIndicatorWindow.put(indicatorWindow, MacosWindow.aboveOverlayLevel);
        MacosWindow.setExcludedFromCapture(indicatorWindow, indicatorExcludedFromCapture);
        return indicatorWindow;
    }

    /** Within a level, the window ordered front last is drawn on top. */
    @Override
    public void orderIndicatorWindows(List<IndicatorWindow> windowsBelowOverlay,
                                      List<IndicatorWindow> windowsAboveOverlay) {
        for (IndicatorWindow window : windowsBelowOverlay)
            orderFront(window, MacosWindow.belowOverlayLevel);
        for (IndicatorWindow window : windowsAboveOverlay)
            orderFront(window, MacosWindow.aboveOverlayLevel);
    }

    private void orderFront(IndicatorWindow window, long level) {
        if (levelByIndicatorWindow.get(window) != level) {
            MacosWindow.applyOverlayProperties(window, level);
            levelByIndicatorWindow.put(window, level);
        }
        MacosWindow.orderFront(window);
    }

    private TransparentWindow createStyledHintMeshWindow() {
        TransparentWindow window = new TransparentWindow(null);
        MacosWindow.applyOverlayProperties(window);
        MacosWindow.setExcludedFromCapture(window, hintMeshExcludedFromCapture);
        return window;
    }

    @Override
    public void preWarmHintMesh(HintMesh hintMesh, Zoom zoom) {
        hintMeshRenderer.preWarmHintMesh(hintMesh, zoom, MacosScreens.screens());
    }

    @Override
    public Rectangle activeWindowRectangle() {
        MacosFocusedWindow window = focusedWindowReader.requestFocusedWindow();
        if (window == null || window.frame() == null || window.frame().isEmpty())
            return MacosScreens.findActiveScreen(mouse.findMousePosition()).rectangle();
        return window.frame();
    }

    @Override
    public List<Rectangle> activeWindowPopupRectangles() {
        MacosFocusedWindow window = focusedWindowReader.requestFocusedWindow();
        if (window == null || window.windowId() == 0)
            return List.of();
        return MacosWindowList.popupRectangles(window.windowId(), window.processId());
    }

    /** Before macOS 26, the window server knows no radius, and a standard window has 10
     *  points. */
    @Override
    public double activeWindowCornerRadius() {
        MacosFocusedWindow window = focusedWindowReader.requestFocusedWindow();
        if (window == null)
            return 0;
        if (!MacosWindowList.cornerRadiusKnown)
            return window.fullScreen() ? 0 : 10;
        if (window.windowId() == 0)
            return 0;
        if (!window.equals(lastCornerRadiusWindow)) {
            lastCornerRadius = MacosWindowList.cornerRadius(window.windowId());
            lastCornerRadiusWindow = window;
        }
        return lastCornerRadius;
    }

    @Override
    public long activeWindowId() {
        MacosFocusedWindow window = focusedWindowReader.requestFocusedWindow();
        return window == null ? 0 : window.hash();
    }

    @Override
    public void setIndicator(IndicatorSnapshot snapshot) {
        indicatorWindowRenderer.setIndicator(snapshot);
    }

    @Override
    public void setIndicatorExcludedFromCapture(boolean excludedFromCapture) {
        if (excludedFromCapture == indicatorExcludedFromCapture)
            return;
        indicatorExcludedFromCapture = excludedFromCapture;
        for (IndicatorWindow indicatorWindow : indicatorWindowRenderer.windows())
            MacosWindow.setExcludedFromCapture(indicatorWindow, excludedFromCapture);
    }

    @Override
    public LayerAnchor layerAnchor(
            Map<IndicatorPosition, List<Point>> pointsByPosition,
            Map<Area, List<Rectangle>> rectanglesByArea,
            Map<Point, HintRectangles> hintRectanglesByPoint) {
        return layerAnchorAt(mouse.findMousePosition(), pointsByPosition, rectanglesByArea,
                hintRectanglesByPoint);
    }

    private LayerAnchor layerAnchorAt(
            QPoint mousePosition, Map<IndicatorPosition, List<Point>> pointsByPosition,
            Map<Area, List<Rectangle>> rectanglesByArea,
            Map<Point, HintRectangles> hintRectanglesByPoint) {
        Screen activeScreen = MacosScreens.findActiveScreen(mousePosition);
        return new LayerAnchor(cursorRectangle(mousePosition, activeScreen),
                cursorVisualCenter(activeScreen), activeScreen, MacosScreens.screens(),
                pointsByPosition, rectanglesByArea, hintRectanglesByPoint);
    }

    @Override
    public Rectangle hintBoxRectangle(Hint hint) {
        return hintMeshRenderer.hintBoxRectangle(hint);
    }

    @Override
    public void hideIndicator() {
        indicatorWindowRenderer.hide();
    }

    public void repositionIndicator(QPoint mousePosition) {
        indicatorWindowRenderer.reposition(
                layerAnchorAt(mousePosition, Map.of(), Map.of(), Map.of()));
    }

    /** The cursor is measured in points, and the indicator it positions is in pixels. */
    private static Rectangle cursorRectangle(QPoint mousePosition, Screen activeScreen) {
        Point size = MacosCursor.size();
        return new Rectangle(mousePosition.x(), mousePosition.y(),
                (int) Math.round(size.x() * activeScreen.scale()),
                (int) Math.round(size.y() * activeScreen.scale()));
    }

    private static Point cursorVisualCenter(Screen activeScreen) {
        Point visualCenter = MacosCursor.visualCenter();
        return new Point(visualCenter.x() * activeScreen.scale(),
                visualCenter.y() * activeScreen.scale());
    }

    @Override
    public void setHintMesh(HintMesh hintMesh, Zoom zoom, boolean animate) {
        if (hintMesh.excludeFromCapture() != hintMeshExcludedFromCapture) {
            hintMeshExcludedFromCapture = hintMesh.excludeFromCapture();
            for (TransparentWindow window : hintMeshRenderer.windows())
                MacosWindow.setExcludedFromCapture(window, hintMeshExcludedFromCapture);
        }
        hintMeshRenderer.setHintMesh(hintMesh, zoom, animate, MacosScreens.screens());
    }

    @Override
    public void hideHintMesh(boolean animate) {
        hintMeshRenderer.hideHintMesh(animate);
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

    @Override
    public void animateHintMatch(Hint hint) {
        hintMeshRenderer.animateHintMatch(hint, MacosScreens.screens());
    }

    @Override
    public void stopHintMatchAnimation() {
        hintMeshRenderer.stopHintMatchAnimation();
    }

    @Override
    public boolean canZoom(Rectangle screenRectangle) {
        return true;
    }

    @Override
    public void setZoom(Zoom zoom) {
        if (currentZoom != null && currentZoom.equals(zoom))
            return;
        if (currentZoom == null)
            zoomFrameWait = 0;
        currentZoom = zoom;
        if (currentZoom == null && zoomRenderer != null)
            zoomRenderer.hide();
    }

    /**
     * The loop iterates far more often than the screen refreshes, and every frame captures
     * and hands over a screen sized image over whatever else is drawing.
     */
    private void updateZoomWindow(double delta) {
        if (currentZoom == null)
            return;
        zoomFrameWait -= delta;
        if (zoomFrameWait > 0)
            return;
        if (zoomRenderer == null)
            zoomRenderer = new MacosZoomRenderer();
        long before = System.nanoTime();
        zoomRenderer.render(currentZoom);
        double renderDuration = (System.nanoTime() - before) / 1e9;
        // Capturing over a busy compositor takes tens of milliseconds and holds up the
        // keyboard with it, so give the loop as long as the render took before asking again.
        zoomFrameWait = Math.max(Mousemaster.FRAME_INTERVAL, 2 * renderDuration);
    }

}
