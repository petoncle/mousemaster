package mousemaster.platform.macos;

import io.qt.core.QPoint;
import mousemaster.Hint;
import mousemaster.Area;
import mousemaster.HintMesh;
import mousemaster.HintMeshConfiguration;
import mousemaster.HintRectangles;
import mousemaster.IndicatorConfiguration;
import mousemaster.IndicatorLayerCopyKey;
import mousemaster.IndicatorPosition;
import mousemaster.IndicatorSnapshot;
import mousemaster.LayerAnchor;
import mousemaster.Mousemaster;
import mousemaster.Point;
import mousemaster.Rectangle;
import mousemaster.Screen;
import mousemaster.Zoom;
import mousemaster.platform.Overlay;
import mousemaster.platform.DesktopCapture;
import mousemaster.platform.DesktopChanges;
import mousemaster.qt.QtHintFont;
import mousemaster.qt.TransparentWindow;
import mousemaster.renderer.HintMeshRenderer;
import mousemaster.renderer.IndicatorRenderer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;

public class MacosOverlay implements Overlay {

    private static final Logger logger = LoggerFactory.getLogger(MacosOverlay.class);

    private final MacosMouseController mouse;
    private final MacosFocusedWindowReader focusedWindowReader =
            new MacosFocusedWindowReader();
    private final HintMeshRenderer hintMeshRenderer;
    private final Map<Screen, MacosDesktopCapture> desktopCaptureByScreen = new HashMap<>();
    private boolean desktopWatched;
    private final DesktopChanges desktopChanges = new DesktopChanges();

    private IndicatorRenderer followingIndicatorRenderer;
    private final List<IndicatorRenderer> followingIndicatorRenderers = new ArrayList<>();
    private final Map<IndicatorLayerCopyKey, IndicatorRenderer>
            anchoredIndicatorRendererByCopyKey = new LinkedHashMap<>();
    private final Map<Screen, List<MacosIndicatorWindow>> followingIndicatorWindowsByScreen =
            new HashMap<>();
    private final Map<Screen, List<MacosIndicatorWindow>> anchoredIndicatorWindowsByScreen =
            new HashMap<>();
    private Map<IndicatorLayerCopyKey, IndicatorConfiguration> drawnIndicatorByCopyKey = Map.of();
    private List<IndicatorRenderer.WindowLayerGroup> drawnWindowLayerGroups = List.of();
    private IndicatorSnapshot drawnSnapshot;
    private Map<Set<String>, IndicatorRenderer> anchoredIndicatorRendererByLayerNames = Map.of();
    private List<MacosIndicatorWindow> orderedIndicatorWindowsAboveOverlay = List.of();
    private List<MacosIndicatorWindow> orderedIndicatorWindowsBelowOverlay = List.of();
    private final Map<MacosIndicatorWindow, Long> levelByIndicatorWindow = new HashMap<>();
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
        if (followingIndicatorRenderer != null)
            return;
        long before = System.nanoTime();
        createIndicatorWindows();
        logger.debug("Pre-warmed the indicator window in " +
                     (long) ((System.nanoTime() - before) / 1e6) + "ms");
    }

    private void createIndicatorWindows() {
        followingIndicatorRenderer = new IndicatorRenderer();
        followingIndicatorRenderers.add(followingIndicatorRenderer);
        for (Screen screen : MacosScreens.screens()) {
            indicatorWindow(followingIndicatorWindowsByScreen, screen, 0);
            indicatorWindow(anchoredIndicatorWindowsByScreen, screen, 0);
        }
    }

    private List<MacosIndicatorWindow> indicatorWindows() {
        List<MacosIndicatorWindow> indicatorWindows = new ArrayList<>();
        followingIndicatorWindowsByScreen.values().forEach(indicatorWindows::addAll);
        anchoredIndicatorWindowsByScreen.values().forEach(indicatorWindows::addAll);
        return indicatorWindows;
    }

    private IndicatorRenderer followingIndicatorRenderer(int index) {
        while (followingIndicatorRenderers.size() <= index)
            followingIndicatorRenderers.add(new IndicatorRenderer());
        return followingIndicatorRenderers.get(index);
    }

    private MacosIndicatorWindow createIndicatorWindow(Screen screen) {
        MacosIndicatorWindow indicatorWindow = new MacosIndicatorWindow();
        MacosWindow.applyOverlayProperties(indicatorWindow, MacosWindow.aboveOverlayLevel);
        levelByIndicatorWindow.put(indicatorWindow, MacosWindow.aboveOverlayLevel);
        MacosWindow.setExcludedFromCapture(indicatorWindow, indicatorExcludedFromCapture);
        indicatorWindow.show(List.of(), screen);
        return indicatorWindow;
    }

    private MacosIndicatorWindow atLevel(MacosIndicatorWindow indicatorWindow, long level) {
        if (levelByIndicatorWindow.get(indicatorWindow) != level) {
            MacosWindow.applyOverlayProperties(indicatorWindow, level);
            levelByIndicatorWindow.put(indicatorWindow, level);
        }
        return indicatorWindow;
    }

    private TransparentWindow createStyledHintMeshWindow() {
        TransparentWindow window = new TransparentWindow();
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
        long time = System.nanoTime();
        IndicatorConfiguration indicator = snapshot.indicator(time);
        Map<IndicatorLayerCopyKey, IndicatorConfiguration> indicatorByCopyKey =
                snapshot.indicatorByCopyKey(time);
        if (followingIndicatorRenderer == null)
            createIndicatorWindows();
        if (indicator.excludeFromCapture() != indicatorExcludedFromCapture) {
            indicatorExcludedFromCapture = indicator.excludeFromCapture();
            for (MacosIndicatorWindow indicatorWindow : indicatorWindows())
                MacosWindow.setExcludedFromCapture(indicatorWindow, indicatorExcludedFromCapture);
        }
        Map<String, LayerAnchor> drawnLayerAnchorByLayerName = drawnSnapshot == null ?
                Map.of() : drawnSnapshot.layerAnchorByLayerName();
        List<IndicatorRenderer.WindowLayerGroup> windowLayerGroups =
                IndicatorRenderer.windowLayerGroups(indicator, indicatorByCopyKey,
                        drawnWindowLayerGroups, snapshot.layerAnchorByLayerName(),
                        drawnLayerAnchorByLayerName, snapshot.overlayZ());
        if (windowLayerGroups.equals(drawnWindowLayerGroups) && indicatorByCopyKey.isEmpty() &&
            drawnIndicatorByCopyKey.isEmpty() &&
            snapshot.layerAnchorByLayerName().equals(drawnLayerAnchorByLayerName))
            return;
        for (IndicatorLayerCopyKey copyKey : indicatorByCopyKey.keySet())
            anchoredIndicatorRendererByCopyKey.computeIfAbsent(copyKey,
                    copyKey_ -> new IndicatorRenderer());
        showIndicator(windowLayerGroups, new LinkedHashMap<>(indicatorByCopyKey), snapshot,
                mouse.findMousePosition());
    }

    @Override
    public LayerAnchor layerAnchor(
            Map<IndicatorPosition, List<Point>> pointsByPosition,
            Map<Area, List<Rectangle>> rectanglesByArea,
            Map<Point, HintRectangles> hintRectanglesByPoint) {
        return layerAnchorAt(mouse.findMousePosition(), MacosScreens.screens(),
                pointsByPosition, rectanglesByArea, hintRectanglesByPoint);
    }

    private LayerAnchor layerAnchorAt(
            QPoint mousePosition, Set<Screen> screens,
            Map<IndicatorPosition, List<Point>> pointsByPosition,
            Map<Area, List<Rectangle>> rectanglesByArea,
            Map<Point, HintRectangles> hintRectanglesByPoint) {
        Screen activeScreen = MacosScreens.findActiveScreen(mousePosition);
        return new LayerAnchor(cursorRectangle(mousePosition, activeScreen),
                cursorVisualCenter(activeScreen), activeScreen, screens, pointsByPosition,
                rectanglesByArea, hintRectanglesByPoint);
    }

    @Override
    public Rectangle hintBoxRectangle(Hint hint) {
        return hintMeshRenderer.hintBoxRectangle(hint);
    }

    /**
     * The anchored layers and the copies of a window layer group are drawn in one window: when
     * IndicatorRenderer.anchoredLayers splits the anchored layers into more window images, a
     * layer leaves one window image and enters another in the same update.
     */
    private void showIndicator(
            List<IndicatorRenderer.WindowLayerGroup> windowLayerGroups,
            Map<IndicatorLayerCopyKey, IndicatorConfiguration> indicatorByCopyKey,
            IndicatorSnapshot snapshot, QPoint mousePosition) {
        Set<Screen> screens = MacosScreens.screens();
        LayerAnchor mouseLayerAnchor =
                layerAnchorAt(mousePosition, screens, Map.of(), Map.of(), Map.of());
        List<MacosIndicatorWindow> windows = new ArrayList<>();
        List<MacosIndicatorWindow> indicatorWindowsAboveOverlay = new ArrayList<>();
        List<MacosIndicatorWindow> indicatorWindowsBelowOverlay = new ArrayList<>();
        anchoredIndicatorRendererByLayerNames = IndicatorRenderer.anchoredRendererByLayerNames(
                windowLayerGroups, anchoredIndicatorRendererByLayerNames);
        int followingIndex = 0;
        for (IndicatorRenderer.WindowLayerGroup windowLayerGroup : windowLayerGroups) {
            Map<Screen, List<MacosIndicatorWindow>> indicatorWindowsByScreen =
                    windowLayerGroup.followMouse() ? followingIndicatorWindowsByScreen :
                            anchoredIndicatorWindowsByScreen;
            List<IndicatorRenderer.WindowImage> images = new ArrayList<>();
            for (IndicatorLayerCopyKey copyKey : windowLayerGroup.copyKeys())
                images.add(windowImage(anchoredIndicatorRendererByCopyKey.get(copyKey),
                        indicatorByCopyKey.get(copyKey), Map.of(copyKey.layerName(),
                                snapshot.copyByKey().get(copyKey).layerAnchor()),
                        mouseLayerAnchor));
            for (IndicatorConfiguration indicator : windowLayerGroup.indicators())
                images.add(windowLayerGroup.followMouse() ?
                        windowImage(followingIndicatorRenderer(followingIndex++), indicator,
                                Map.of(), mouseLayerAnchor) :
                        windowImage(anchoredIndicatorRendererByLayerNames.get(
                                        indicator.layerByName().keySet()), indicator,
                                snapshot.layerAnchorByLayerName(), mouseLayerAnchor));
            for (Screen screen : screens) {
                MacosIndicatorWindow window = atLevel(
                        indicatorWindow(indicatorWindowsByScreen, screen,
                                windowLayerGroup.windowIndex()),
                        windowLayerGroup.belowOverlay() ? MacosWindow.belowOverlayLevel :
                                MacosWindow.aboveOverlayLevel);
                window.show(images, screen);
                windows.add(window);
                (windowLayerGroup.belowOverlay() ? indicatorWindowsBelowOverlay :
                        indicatorWindowsAboveOverlay).add(window);
            }
        }
        clearIndicatorWindows(windows);
        // A window that draws nothing stays in the order. Within a level, the window ordered
        // front last is drawn on top.
        if (!orderedIndicatorWindowsAboveOverlay.stream()
                                                .filter(indicatorWindowsAboveOverlay::contains)
                                                .toList()
                                                .equals(indicatorWindowsAboveOverlay) ||
            !orderedIndicatorWindowsBelowOverlay.stream()
                                                .filter(indicatorWindowsBelowOverlay::contains)
                                                .toList()
                                                .equals(indicatorWindowsBelowOverlay)) {
            for (MacosIndicatorWindow window : windows)
                MacosWindow.orderFront(window);
            orderedIndicatorWindowsAboveOverlay = indicatorWindowsAboveOverlay;
            orderedIndicatorWindowsBelowOverlay = indicatorWindowsBelowOverlay;
        }
        drawnWindowLayerGroups = windowLayerGroups;
        drawnIndicatorByCopyKey = indicatorByCopyKey;
        drawnSnapshot = snapshot;
    }

    private MacosIndicatorWindow indicatorWindow(
            Map<Screen, List<MacosIndicatorWindow>> indicatorWindowsByScreen, Screen screen,
            int index) {
        List<MacosIndicatorWindow> indicatorWindows =
                indicatorWindowsByScreen.computeIfAbsent(screen, screen_ -> new ArrayList<>());
        while (indicatorWindows.size() <= index)
            indicatorWindows.add(createIndicatorWindow(screen));
        return indicatorWindows.get(index);
    }

    private void clearIndicatorWindows(List<MacosIndicatorWindow> shownWindows) {
        for (Map<Screen, List<MacosIndicatorWindow>> indicatorWindowsByScreen : List.of(
                followingIndicatorWindowsByScreen, anchoredIndicatorWindowsByScreen))
            indicatorWindowsByScreen.forEach((screen, indicatorWindows) -> {
                for (MacosIndicatorWindow indicatorWindow : indicatorWindows)
                    if (!shownWindows.contains(indicatorWindow))
                        indicatorWindow.show(List.of(), screen);
            });
    }

    private IndicatorRenderer.WindowImage windowImage(
            IndicatorRenderer renderer, IndicatorConfiguration indicator,
            Map<String, LayerAnchor> layerAnchorByLayerName,
            LayerAnchor mouseLayerAnchor) {
        return renderer.renderWindowImage(indicator, layerAnchorByLayerName,
                mouseLayerAnchor, null, hintMeshRenderer.lastSelectedHintColors());
    }

    @Override
    public void hideIndicator() {
        clearIndicatorWindows(List.of());
        drawnIndicatorByCopyKey = Map.of();
        drawnWindowLayerGroups = List.of();
        drawnSnapshot = null;
    }

    public void repositionIndicator(QPoint mousePosition) {
        if (followingIndicatorRenderer != null)
            showIndicator(drawnWindowLayerGroups, drawnIndicatorByCopyKey, drawnSnapshot,
                    mousePosition);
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
