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
    private final HintMeshRenderer hintMeshRenderer;
    private final List<MacosDesktopCapture> desktopCaptures = new ArrayList<>();
    private boolean desktopWatched;
    private final DesktopChanges desktopChanges = new DesktopChanges();

    private IndicatorRenderer followingIndicatorRenderer;
    private final List<IndicatorRenderer> followingIndicatorRenderers = new ArrayList<>();
    private final List<IndicatorRenderer> anchoredIndicatorRenderers = new ArrayList<>();
    private final Map<IndicatorLayerCopyKey, IndicatorRenderer>
            anchoredIndicatorRendererByCopyKey = new LinkedHashMap<>();
    private final Map<Screen, List<MacosIndicatorWindow>> followingIndicatorWindowsByScreen =
            new HashMap<>();
    private final Map<Screen, List<MacosIndicatorWindow>> anchoredIndicatorWindowsByScreen =
            new HashMap<>();
    private Map<IndicatorLayerCopyKey, IndicatorConfiguration> indicatorByCopyKey = Map.of();
    private List<IndicatorRenderer.WindowLayerGroup> currentWindowLayerGroups = List.of();
    private Map<Integer, Set<String>> layerNamesByAnchoredWindowIndex = Map.of();
    private Map<Integer, Set<String>> layerNamesByAnchoredRendererIndex = Map.of();
    private List<MacosIndicatorWindow> orderedIndicatorWindows = List.of();
    private final Map<MacosIndicatorWindow, Long> levelByIndicatorWindow = new HashMap<>();
    private boolean indicatorExcludedFromCapture;
    private boolean hintMeshExcludedFromCapture;
    private MacosZoomRenderer zoomRenderer;
    private Zoom currentZoom;
    private double zoomFrameWait;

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
        return new DesktopCapture(captureRectangle,
                captureCovering(captureRectangle).capture(captureRectangle, scaledWidth,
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

    private MacosDesktopCapture captureCovering(Rectangle captureRectangle) {
        for (MacosDesktopCapture capture : desktopCaptures)
            if (capture.covers(captureRectangle))
                return capture;
        MacosDesktopCapture capture = new MacosDesktopCapture(captureRectangle, desktopChanges);
        desktopCaptures.add(capture);
        if (desktopWatched)
            capture.watch();
        return capture;
    }

    @Override
    public DesktopChanges desktopChanges() {
        return desktopChanges;
    }

    @Override
    public void watchDesktop() {
        desktopWatched = true;
        for (MacosDesktopCapture capture : desktopCaptures)
            capture.watch();
    }

    @Override
    public void unwatchDesktop() {
        desktopWatched = false;
        for (MacosDesktopCapture capture : desktopCaptures)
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
            followingIndicatorRenderers.add(new IndicatorRenderer(followingIndicatorRenderer));
        return followingIndicatorRenderers.get(index);
    }

    private IndicatorRenderer anchoredIndicatorRenderer(int index) {
        while (anchoredIndicatorRenderers.size() <= index)
            anchoredIndicatorRenderers.add(new IndicatorRenderer(followingIndicatorRenderer));
        return anchoredIndicatorRenderers.get(index);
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
        Rectangle window = MacosAccessibility.focusedWindowFrame();
        if (window == null || window.isEmpty())
            return MacosScreens.findActiveScreen(mouse.findMousePosition()).rectangle();
        return window;
    }

    @Override
    public double activeWindowCornerRadius() {
        return MacosAccessibility.focusedWindowCornerRadius();
    }

    @Override
    public long activeWindowId() {
        return MacosAccessibility.focusedWindowHash();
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
        if (followingIndicatorRenderer == null)
            createIndicatorWindows();
        if (indicator.excludeFromCapture() != indicatorExcludedFromCapture) {
            indicatorExcludedFromCapture = indicator.excludeFromCapture();
            for (MacosIndicatorWindow indicatorWindow : indicatorWindows())
                MacosWindow.setExcludedFromCapture(indicatorWindow, indicatorExcludedFromCapture);
        }
        List<IndicatorRenderer.WindowLayerGroup> windowLayerGroups =
                IndicatorRenderer.windowLayerGroups(indicator, indicatorByCopyKey,
                        currentWindowLayerGroups, layerNamesToAnchor, overlayZ);
        if (windowLayerGroups.equals(currentWindowLayerGroups) && indicatorByCopyKey.isEmpty() &&
            this.indicatorByCopyKey.isEmpty() && layerNamesToAnchor.isEmpty())
            return;
        for (IndicatorLayerCopyKey copyKey : indicatorByCopyKey.keySet())
            if (!this.indicatorByCopyKey.containsKey(copyKey))
                anchoredIndicatorRendererByCopyKey
                        .computeIfAbsent(copyKey, copyKey_ -> new IndicatorRenderer())
                        .anchor(copyKey.layerName(), followingIndicatorRenderer);
        showIndicator(windowLayerGroups, new LinkedHashMap<>(indicatorByCopyKey),
                layerNamesToAnchor, pointsByPosition, rectanglesByArea, hintRectanglesByPoint,
                mouse.findMousePosition());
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
            Set<String> layerNamesToAnchor,
            Map<IndicatorPosition, List<Point>> pointsByPosition,
            Map<Area, List<Rectangle>> rectanglesByArea,
            Map<Point, HintRectangles> hintRectanglesByPoint, QPoint mousePosition) {
        Set<Screen> screens = MacosScreens.screens();
        List<MacosIndicatorWindow> windows = new ArrayList<>();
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
            Map<Screen, List<MacosIndicatorWindow>> indicatorWindowsByScreen;
            int windowIndex;
            if (windowLayerGroup.followMouse()) {
                indicatorWindowsByScreen = followingIndicatorWindowsByScreen;
                windowIndex = followingIndex;
            }
            else {
                indicatorWindowsByScreen = anchoredIndicatorWindowsByScreen;
                windowIndex = windowIndexByAnchoredGroupIndex.get(anchoredGroupIndex++);
                layerNamesByAnchoredWindowIndex.put(windowIndex, windowLayerGroup.layerNames());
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
            for (Screen screen : screens) {
                MacosIndicatorWindow window = atLevel(
                        indicatorWindow(indicatorWindowsByScreen, screen, windowIndex),
                        windowLayerGroup.belowOverlay() ? MacosWindow.belowOverlayLevel :
                                MacosWindow.aboveOverlayLevel);
                window.show(images, screen);
                windows.add(window);
            }
        }
        clearIndicatorWindows(windows);
        // Within a level, the window ordered front last is drawn on top.
        if (!windows.equals(orderedIndicatorWindows))
            for (MacosIndicatorWindow window : windows)
                MacosWindow.orderFront(window);
        orderedIndicatorWindows = windows;
        currentWindowLayerGroups = windowLayerGroups;
        this.layerNamesByAnchoredWindowIndex = layerNamesByAnchoredWindowIndex;
        this.layerNamesByAnchoredRendererIndex = layerNamesByAnchoredRendererIndex;
        this.indicatorByCopyKey = indicatorByCopyKey;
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
            Set<String> layerNamesToAnchor, Map<IndicatorPosition, List<Point>> pointsByPosition,
            Map<Area, List<Rectangle>> rectanglesByArea,
            Map<Point, HintRectangles> hintRectanglesByPoint, QPoint mousePosition,
            Set<Screen> screens) {
        Screen activeScreen = MacosScreens.findActiveScreen(mousePosition);
        return renderer.renderWindowImage(indicator, layerNamesToAnchor, pointsByPosition,
                rectanglesByArea, hintRectanglesByPoint,
                cursorRectangle(mousePosition, activeScreen), cursorVisualCenter(activeScreen),
                screens, null, hintMeshRenderer.lastSelectedHintColors());
    }

    @Override
    public void hideIndicator() {
        clearIndicatorWindows(List.of());
        indicatorByCopyKey = Map.of();
        currentWindowLayerGroups = List.of();
    }

    public void repositionIndicator(QPoint mousePosition) {
        if (followingIndicatorRenderer != null)
            showIndicator(currentWindowLayerGroups, indicatorByCopyKey, Set.of(), Map.of(),
                    Map.of(), Map.of(), mousePosition);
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
