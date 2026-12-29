package mousemaster.platform.windows;

import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinBase;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.ptr.PointerByReference;
import mousemaster.Mousemaster;
import mousemaster.hint.HintRectangles;
import mousemaster.indicator.IndicatorConfiguration;
import mousemaster.indicator.IndicatorLayerConfiguration;
import mousemaster.indicator.IndicatorLayerCopyKey;
import mousemaster.indicator.IndicatorPosition;
import mousemaster.indicator.IndicatorSnapshot;
import mousemaster.indicator.LayerAnchor;
import mousemaster.renderer.IndicatorRenderer;
import mousemaster.screen.Area;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;
import mousemaster.screen.ScreenManager;
import mousemaster.style.Color.LastSelectedHintColors;
import mousemaster.zoom.Zoom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;

/**
 * Draws the indicator on its own thread, which owns the indicator windows, their renderers and
 * the indicator cursor. Other threads call the methods that are not private.
 */
final class WindowsIndicatorLoop {

    private static final Logger logger = LoggerFactory.getLogger(WindowsIndicatorLoop.class);

    /**
     * The snapshot is null while the indicator is hidden, and the pending show is null when the
     * indicator windows do not wait for the hint windows. While zoomed, the indicator is drawn at
     * the mouse position of the draw, not at the latest one: a zoom on the mouse is computed at
     * that position.
     */
    record IndicatorDraw(IndicatorSnapshot snapshot, Zoom zoom, WinDef.POINT mousePosition,
                         LastSelectedHintColors lastSelectedHintColors,
                         PendingShow pendingShow) {

        boolean looksTheSameAs(IndicatorDraw indicatorDraw) {
            return Objects.equals(snapshot, indicatorDraw.snapshot) &&
                   lastSelectedHintColors.equals(indicatorDraw.lastSelectedHintColors) &&
                   Objects.equals(zoom, indicatorDraw.zoom) &&
                   (zoom == null || mousePosition == indicatorDraw.mousePosition ||
                    mousePosition != null && indicatorDraw.mousePosition != null &&
                    mousePosition.x == indicatorDraw.mousePosition.x &&
                    mousePosition.y == indicatorDraw.mousePosition.y);
        }

    }

    /**
     * After a mode change, the indicator windows and the hint windows show in the same frame. The
     * indicator thread completes indicatorWindowChange once it drew and preloaded its windows. It
     * shows them once the main thread completes dwmFlushed, which tells whether the main thread
     * called DwmFlush after that draw.
     */
    record PendingShow(CompletableFuture<IndicatorWindowChange> indicatorWindowChange,
                       CompletableFuture<Boolean> dwmFlushed) {
    }

    record IndicatorWindowChange(boolean windowsChanged, boolean orderChanged) {
    }

    private record IndicatorCursor(IndicatorConfiguration indicator, double scale,
                                   boolean includeOriginalCursor, boolean animating,
                                   WinDef.POINT mousePosition) {
    }

    private final WindowsMouseController mouse;
    private final WindowOrder windowOrder;
    private final Thread thread = new Thread(this::run, "indicator");
    private final WinNT.HANDLE requestEvent =
            Kernel32.INSTANCE.CreateEvent(null, false, false, null);
    private final PointerByReference requestEventReference =
            new PointerByReference(requestEvent.getPointer());
    private volatile IndicatorDraw latestIndicatorDraw;
    private volatile WinDef.POINT latestMousePosition;
    private volatile boolean topmostRequested;
    private volatile boolean windowOnScreen;
    /** Guards the windows and their capture exclusion: this thread creates the windows, the
     *  main thread starts the captures. */
    private final Lock windowLock = new ReentrantLock();
    private final List<List<WindowsLayeredWindow>> followingIndicatorWindowsByWindowIndex =
            new ArrayList<>();
    private final List<List<WindowsLayeredWindow>> anchoredIndicatorWindowsByWindowIndex =
            new ArrayList<>();
    private boolean excludedFromCapture;
    private final List<IndicatorRenderer> followingIndicatorRenderers = new ArrayList<>();
    private final Map<IndicatorLayerCopyKey, IndicatorRenderer>
            anchoredIndicatorRendererByCopyKey = new LinkedHashMap<>();
    private Map<Set<String>, IndicatorRenderer> anchoredIndicatorRendererByLayerNames = Map.of();
    private IndicatorDraw drawnIndicatorDraw;
    private WinDef.POINT drawnMousePosition;
    private Point drawnCursorVisualCenter;
    private List<IndicatorRenderer.WindowLayerGroup> drawnWindowLayerGroups = List.of();
    private Map<String, LayerAnchor> drawnLayerAnchorByLayerName = Map.of();
    private List<WindowsLayeredWindow> orderedIndicatorWindowsAboveOverlay = List.of();
    private List<WindowsLayeredWindow> orderedIndicatorWindowsBelowOverlay = List.of();
    private Map<WindowsLayeredWindow, Set<IndicatorRenderer.WindowLayer>>
            drawnWindowLayersByIndicatorWindow = Map.of();
    /** Null while the indicator is not the cursor. */
    private IndicatorCursor installedIndicatorCursor;
    private boolean mousePositionMissing;

    WindowsIndicatorLoop(WindowsMouseController mouse, WindowOrder windowOrder) {
        this.mouse = mouse;
        this.windowOrder = windowOrder;
    }

    void start() {
        if (thread.getState() != Thread.State.NEW)
            return;
        latestMousePosition = mouse.tryFindMousePosition();
        thread.setDaemon(true);
        thread.start();
    }

    IndicatorDraw latestIndicatorDraw() {
        return latestIndicatorDraw;
    }

    void setIndicatorDraw(IndicatorDraw indicatorDraw) {
        latestIndicatorDraw = indicatorDraw;
        Kernel32.INSTANCE.SetEvent(requestEvent);
    }

    void setMousePosition(WinDef.POINT mousePosition) {
        latestMousePosition = mousePosition;
        Kernel32.INSTANCE.SetEvent(requestEvent);
    }

    void requestTopmost() {
        topmostRequested = true;
        Kernel32.INSTANCE.SetEvent(requestEvent);
    }

    /** Whether an indicator window is on the screen after the latest showWindows. */
    boolean windowOnScreen() {
        return windowOnScreen;
    }

    void setExcludedFromCapture(boolean excludedFromCapture) {
        windowLock.lock();
        try {
            if (excludedFromCapture == this.excludedFromCapture)
                return;
            this.excludedFromCapture = excludedFromCapture;
            for (WindowsLayeredWindow indicatorWindow : indicatorWindows())
                WindowsOverlay.applyCaptureExclusion(indicatorWindow.hwnd(),
                        excludedFromCapture);
        }
        finally {
            windowLock.unlock();
        }
    }

    private void run() {
        // The indicator windows take no text input. An IME window of this thread would be owned
        // by the first indicator window, which then stays below the topmost windows.
        Imm32.INSTANCE.ImmDisableIME(Kernel32.INSTANCE.GetCurrentThreadId());
        long before = System.nanoTime();
        followingIndicatorRenderers.add(new IndicatorRenderer());
        createIndicatorWindow(groupWindows(true, 0), false);
        createIndicatorWindow(groupWindows(false, 0), true);
        logger.debug("Pre-warmed the indicator window in " +
                     (long) ((System.nanoTime() - before) / 1e6) + "ms");
        WindowsMessagePump messagePump = new WindowsMessagePump();
        long drawnFrameTime = 0;
        long nextFrameTime = 0;
        while (true) {
            messagePump.pump();
            IndicatorDraw indicatorDraw = latestIndicatorDraw;
            if (topmostRequested) {
                topmostRequested = false;
                enforceTopmost(indicatorDraw);
            }
            boolean animating = indicatorDraw != null && indicatorDraw.snapshot() != null &&
                                indicatorDraw.snapshot().animating();
            long now = System.nanoTime();
            if (indicatorDraw != null &&
                (indicatorDraw != drawnIndicatorDraw || animating && now >= nextFrameTime)) {
                // Only the first draw of an indicator draw waits for the main thread.
                draw(indicatorDraw, now, indicatorDraw == drawnIndicatorDraw ? null :
                        indicatorDraw.pendingShow());
                drawnFrameTime = now;
                nextFrameTime = nextFrameTime(indicatorDraw.snapshot(), now);
            }
            // A cursor change redraws the drawn frame: the frame clock does not move.
            else if (indicatorDraw != null && cursorChangedSinceDraw(indicatorDraw))
                draw(indicatorDraw, drawnFrameTime, null);
            int timeout = animating ? (int) Math.max(0,
                    Math.ceilDiv(nextFrameTime - System.nanoTime(),
                            TimeUnit.MILLISECONDS.toNanos(1))) : WinBase.INFINITE;
            ExtendedUser32.INSTANCE.MsgWaitForMultipleObjects(1,
                    requestEventReference, false, timeout, ExtendedUser32.QS_ALLINPUT);
        }
    }

    /** The last frame of a timeline shows its end. */
    private static long nextFrameTime(IndicatorSnapshot snapshot, long frameTime) {
        long nextFrameTime = frameTime + (long) (Mousemaster.FRAME_INTERVAL * 1e9);
        if (snapshot != null)
            for (long endTime : snapshot.endTimes())
                if (endTime > frameTime)
                    nextFrameTime = Math.min(nextFrameTime, endTime);
        return nextFrameTime;
    }

    private boolean cursorChangedSinceDraw(IndicatorDraw indicatorDraw) {
        if (indicatorDraw.snapshot() == null || indicatorDraw.zoom() != null)
            return false;
        WinDef.POINT mousePosition = latestMousePosition;
        return mousePosition != null && (drawnMousePosition == null ||
                                         mousePosition.x != drawnMousePosition.x ||
                                         mousePosition.y != drawnMousePosition.y ||
                                         !mouse.cursorVisualCenter()
                                               .equals(drawnCursorVisualCenter));
    }

    private void draw(IndicatorDraw indicatorDraw, long time, PendingShow pendingShow) {
        drawnIndicatorDraw = indicatorDraw;
        IndicatorSnapshot snapshot = indicatorDraw.snapshot();
        if (snapshot == null) {
            hideIndicator(pendingShow);
            return;
        }
        WinDef.POINT mousePosition = indicatorDraw.zoom() == null ? latestMousePosition :
                indicatorDraw.mousePosition();
        if (mousePosition == null) {
            if (!mousePositionMissing)
                logger.warn("Unable to find mouse position for indicator");
            mousePositionMissing = true;
            showWindows(List.of(), false, pendingShow);
            return;
        }
        mousePositionMissing = false;
        drawnMousePosition = mousePosition;
        drawnCursorVisualCenter = mouse.cursorVisualCenter();
        IndicatorConfiguration indicator = snapshot.indicator(time);
        Map<IndicatorLayerCopyKey, IndicatorConfiguration> indicatorByCopyKey =
                snapshot.indicatorByCopyKey(time);
        IndicatorConfiguration cursorIndicator = IndicatorRenderer.cursorLayers(indicator);
        boolean renderAsCursor = cursorIndicator.renderAsCursor() && cursorIndicator.enabled();
        Map<String, IndicatorLayerConfiguration> layerByName =
                new LinkedHashMap<>(indicator.layerByName());
        if (renderAsCursor)
            layerByName.keySet().removeAll(cursorIndicator.layerByName().keySet());
        List<IndicatorRenderer.WindowLayerGroup> windowLayerGroups =
                IndicatorRenderer.windowLayerGroups(new IndicatorConfiguration(
                                indicator.renderAsCursor(), indicator.excludeFromCapture(),
                                layerByName), indicatorByCopyKey, drawnWindowLayerGroups,
                        snapshot.layerAnchorByLayerName(), drawnLayerAnchorByLayerName,
                        snapshot.overlayZ());
        for (IndicatorLayerCopyKey copyKey : indicatorByCopyKey.keySet())
            anchoredIndicatorRendererByCopyKey.computeIfAbsent(copyKey,
                    copyKey_ -> new IndicatorRenderer());
        showIndicator(windowLayerGroups, indicatorByCopyKey, indicatorDraw, mousePosition,
                pendingShow);
        if (renderAsCursor)
            setIndicatorCursor(cursorIndicator, snapshot.animating(),
                    snapshot.includeOriginalCursor(), mousePosition,
                    indicatorDraw.lastSelectedHintColors());
        if (!renderAsCursor && installedIndicatorCursor != null) {
            // The cursor changes on the next refresh, the window once it is composited.
            Dwmapi.INSTANCE.DwmFlush();
            mouse.showCursor();
            installedIndicatorCursor = null;
        }
    }

    private record LayersImage(IndicatorRenderer.WindowImage windowImage,
                               List<IndicatorRenderer.WindowLayer> windowLayers) {
    }

    private void showIndicator(
            List<IndicatorRenderer.WindowLayerGroup> windowLayerGroups,
            Map<IndicatorLayerCopyKey, IndicatorConfiguration> indicatorByCopyKey,
            IndicatorDraw indicatorDraw, WinDef.POINT mousePosition,
            PendingShow pendingShow) {
        Zoom zoom = indicatorDraw.zoom();
        LastSelectedHintColors lastSelectedHintColors = indicatorDraw.lastSelectedHintColors();
        IndicatorSnapshot snapshot = indicatorDraw.snapshot();
        Set<Screen> screens = WindowsScreen.findScreens();
        List<Rectangle> screenRectangles = screens.stream().map(Screen::rectangle).toList();
        LayerAnchor mouseLayerAnchor = layerAnchorAt(mousePosition, screens, Map.of(), Map.of(),
                Map.of());
        List<WindowsLayeredWindow> windows = new ArrayList<>();
        List<List<IndicatorRenderer.WindowImage>> windowImages = new ArrayList<>();
        Map<WindowsLayeredWindow, Set<IndicatorRenderer.WindowLayer>>
                windowLayersByIndicatorWindow = new HashMap<>();
        List<WindowsLayeredWindow> indicatorWindowsAboveOverlay = new ArrayList<>();
        List<WindowsLayeredWindow> indicatorWindowsBelowOverlay = new ArrayList<>();
        anchoredIndicatorRendererByLayerNames = IndicatorRenderer.anchoredRendererByLayerNames(
                windowLayerGroups, anchoredIndicatorRendererByLayerNames);
        int followingIndex = 0;
        for (IndicatorRenderer.WindowLayerGroup windowLayerGroup : windowLayerGroups) {
            List<LayersImage> groupLayersImages = new ArrayList<>();
            for (IndicatorLayerCopyKey copyKey : windowLayerGroup.copyKeys())
                groupLayersImages.add(new LayersImage(
                        anchoredIndicatorRendererByCopyKey.get(copyKey).renderWindowImage(
                                indicatorByCopyKey.get(copyKey),
                                Map.of(copyKey.layerName(),
                                        snapshot.copyByKey().get(copyKey).layerAnchor()),
                                mouseLayerAnchor, zoom, lastSelectedHintColors),
                        List.of(new IndicatorRenderer.WindowLayer(copyKey.layerName(),
                                copyKey))));
            for (IndicatorConfiguration indicator : windowLayerGroup.indicators())
                groupLayersImages.add(new LayersImage(windowLayerGroup.followMouse() ?
                        followingIndicatorRenderer(followingIndex++).renderWindowImage(indicator,
                                Map.of(), mouseLayerAnchor, zoom, lastSelectedHintColors) :
                        anchoredIndicatorRendererByLayerNames.get(indicator.layerByName().keySet())
                                .renderWindowImage(indicator, snapshot.layerAnchorByLayerName(),
                                        mouseLayerAnchor, zoom, lastSelectedHintColors),
                        indicator.layerByName().keySet().stream()
                                 .map(layerName -> new IndicatorRenderer.WindowLayer(layerName,
                                         null))
                                 .toList()));
            List<LayersImage> onScreenLayersImages = groupLayersImages.stream()
                    .filter(layersImage -> screenRectangles.stream().anyMatch(
                            screenRectangle -> !layersImage.windowImage().rectangle()
                                                           .intersection(screenRectangle)
                                                           .isEmpty()))
                    .toList();
            List<List<Integer>> imageIndexesByAreaIndex = Rectangle.mergedAreaIndexes(
                    onScreenLayersImages.stream()
                                        .map(layersImage -> layersImage.windowImage().rectangle())
                                        .toList());
            SortedMap<Integer, List<IndicatorRenderer.WindowLayer>> windowLayersByAreaIndex =
                    new TreeMap<>();
            for (int areaIndex = 0; areaIndex < imageIndexesByAreaIndex.size(); areaIndex++)
                windowLayersByAreaIndex.put(areaIndex, imageIndexesByAreaIndex.get(areaIndex)
                        .stream()
                        .flatMap(imageIndex -> onScreenLayersImages.get(imageIndex)
                                                                   .windowLayers().stream())
                        .toList());
            List<WindowsLayeredWindow> groupWindows = groupWindows(windowLayerGroup.followMouse(),
                    windowLayerGroup.windowIndex());
            Map<Integer, Set<IndicatorRenderer.WindowLayer>> drawnWindowLayersByGroupWindowIndex =
                    new HashMap<>();
            for (int groupWindowIndex = 0; groupWindowIndex < groupWindows.size();
                 groupWindowIndex++)
                drawnWindowLayersByGroupWindowIndex.put(groupWindowIndex,
                        drawnWindowLayersByIndicatorWindow.getOrDefault(
                                groupWindows.get(groupWindowIndex), Set.of()));
            Map<Integer, List<LayersImage>> layersImagesByGroupWindowIndex = new HashMap<>();
            IndicatorRenderer.windowIndexes(windowLayersByAreaIndex,
                    drawnWindowLayersByGroupWindowIndex).forEach((areaIndex, groupWindowIndex) -> {
                indicatorWindow(groupWindows, groupWindowIndex, !windowLayerGroup.followMouse());
                layersImagesByGroupWindowIndex.put(groupWindowIndex,
                        imageIndexesByAreaIndex.get(areaIndex).stream()
                                               .map(onScreenLayersImages::get)
                                               .toList());
            });
            for (int groupWindowIndex = 0; groupWindowIndex < groupWindows.size();
                 groupWindowIndex++) {
                WindowsLayeredWindow window = groupWindows.get(groupWindowIndex);
                List<LayersImage> layersImages =
                        layersImagesByGroupWindowIndex.getOrDefault(groupWindowIndex, List.of());
                windows.add(window);
                windowImages.add(
                        layersImages.stream().map(LayersImage::windowImage).toList());
                windowLayersByIndicatorWindow.put(window, layersImages.stream()
                        .flatMap(layersImage -> layersImage.windowLayers().stream())
                        .collect(Collectors.toSet()));
                // The images of two windows of a group never overlap: their order does not
                // matter.
                (windowLayerGroup.belowOverlay() ? indicatorWindowsBelowOverlay :
                        indicatorWindowsAboveOverlay).addFirst(window);
            }
        }
        // A layer that goes to another window reaches it before it leaves this one.
        List<WindowsLayeredWindow> changedWindows = new ArrayList<>();
        for (boolean receivesLayer : List.of(true, false))
            for (int index = 0; index < windows.size(); index++)
                if (receivesLayer != drawnWindowLayersByIndicatorWindow
                        .getOrDefault(windows.get(index), Set.of())
                        .containsAll(windowLayersByIndicatorWindow.get(windows.get(index))) &&
                    windows.get(index).draw(windowImages.get(index), screenRectangles))
                    changedWindows.add(windows.get(index));
        for (WindowsLayeredWindow indicatorWindow : indicatorWindows())
            if (!windows.contains(indicatorWindow) &&
                indicatorWindow.draw(List.of(), screenRectangles))
                changedWindows.add(indicatorWindow);
        // A window that draws nothing stays in the order: a new order waits for the compositor.
        boolean orderChanged =
                !orderedIndicatorWindowsAboveOverlay.stream()
                                                    .filter(indicatorWindowsAboveOverlay::contains)
                                                    .toList()
                                                    .equals(indicatorWindowsAboveOverlay) ||
                !orderedIndicatorWindowsBelowOverlay.stream()
                                                    .filter(indicatorWindowsBelowOverlay::contains)
                                                    .toList()
                                                    .equals(indicatorWindowsBelowOverlay);
        if (orderChanged) {
            orderedIndicatorWindowsAboveOverlay = indicatorWindowsAboveOverlay;
            orderedIndicatorWindowsBelowOverlay = indicatorWindowsBelowOverlay;
            enforceTopmost(indicatorDraw);
        }
        drawnWindowLayersByIndicatorWindow = windowLayersByIndicatorWindow;
        drawnWindowLayerGroups = windowLayerGroups;
        drawnLayerAnchorByLayerName = snapshot.layerAnchorByLayerName();
        showWindows(changedWindows, orderChanged, pendingShow);
    }

    private void hideIndicator(PendingShow pendingShow) {
        if (installedIndicatorCursor != null) {
            mouse.showCursor();
            installedIndicatorCursor = null;
        }
        List<WindowsLayeredWindow> changedWindows = new ArrayList<>();
        for (WindowsLayeredWindow indicatorWindow : indicatorWindows())
            if (indicatorWindow.draw(List.of(), List.of()))
                changedWindows.add(indicatorWindow);
        showWindows(changedWindows, false, pendingShow);
        drawnWindowLayerGroups = List.of();
        drawnLayerAnchorByLayerName = Map.of();
        drawnWindowLayersByIndicatorWindow = Map.of();
    }

    private void showWindows(List<WindowsLayeredWindow> changedWindows, boolean orderChanged,
                             PendingShow pendingShow) {
        changedWindows.forEach(WindowsLayeredWindow::preload);
        boolean dwmFlushed = false;
        if (pendingShow != null) {
            pendingShow.indicatorWindowChange().complete(new IndicatorWindowChange(
                    !changedWindows.isEmpty(), orderChanged));
            dwmFlushed = pendingShow.dwmFlushed().join();
        }
        if (orderChanged && !dwmFlushed && !changedWindows.isEmpty())
            Dwmapi.INSTANCE.DwmFlush();
        changedWindows.forEach(WindowsLayeredWindow::show);
        windowOnScreen = indicatorWindows().stream().anyMatch(WindowsLayeredWindow::onScreen);
    }

    private void enforceTopmost(IndicatorDraw indicatorDraw) {
        windowOrder.setIndicatorHwnds(
                orderedIndicatorWindowsAboveOverlay.stream()
                                                   .map(WindowsLayeredWindow::hwnd)
                                                   .toList(),
                orderedIndicatorWindowsBelowOverlay.stream()
                                                   .map(WindowsLayeredWindow::hwnd)
                                                   .toList(),
                indicatorDraw != null && indicatorDraw.zoom() != null);
    }

    private List<WindowsLayeredWindow> groupWindows(boolean followMouse, int windowIndex) {
        List<List<WindowsLayeredWindow>> windowsByWindowIndex = followMouse ?
                followingIndicatorWindowsByWindowIndex : anchoredIndicatorWindowsByWindowIndex;
        windowLock.lock();
        try {
            while (windowsByWindowIndex.size() <= windowIndex)
                windowsByWindowIndex.add(new ArrayList<>());
        }
        finally {
            windowLock.unlock();
        }
        return windowsByWindowIndex.get(windowIndex);
    }

    private WindowsLayeredWindow indicatorWindow(List<WindowsLayeredWindow> windows,
                                                 int index, boolean grows) {
        while (windows.size() <= index)
            createIndicatorWindow(windows, grows);
        return windows.get(index);
    }

    private void createIndicatorWindow(List<WindowsLayeredWindow> windows, boolean grows) {
        WindowsLayeredWindow window = new WindowsLayeredWindow(grows);
        WindowsOverlay.applyOverlayExStyles(window.hwnd());
        WindowsOverlay.excludeFromPeek(window.hwnd());
        windowLock.lock();
        try {
            windows.add(window);
            WindowsOverlay.applyCaptureExclusion(window.hwnd(), excludedFromCapture);
        }
        finally {
            windowLock.unlock();
        }
        window.draw(List.of(), List.of());
        window.show();
    }

    private IndicatorRenderer followingIndicatorRenderer(int index) {
        while (followingIndicatorRenderers.size() <= index)
            followingIndicatorRenderers.add(new IndicatorRenderer());
        return followingIndicatorRenderers.get(index);
    }

    private List<WindowsLayeredWindow> indicatorWindows() {
        List<WindowsLayeredWindow> indicatorWindows = new ArrayList<>();
        followingIndicatorWindowsByWindowIndex.forEach(indicatorWindows::addAll);
        anchoredIndicatorWindowsByWindowIndex.forEach(indicatorWindows::addAll);
        return indicatorWindows;
    }

    private void setIndicatorCursor(IndicatorConfiguration indicator, boolean animating,
                                    boolean includeOriginalCursor,
                                    WinDef.POINT mousePosition,
                                    LastSelectedHintColors lastSelectedHintColors) {
        Screen activeScreen = WindowsScreen.findActiveScreen(mousePosition);
        double scale = activeScreen.scale() / WindowsMouseController.cursorScale(activeScreen);
        IndicatorCursor installed = installedIndicatorCursor;
        boolean indicatorCursorChanged = installed == null ||
                                         !indicator.equals(installed.indicator()) ||
                                         includeOriginalCursor !=
                                         installed.includeOriginalCursor() ||
                                         animating != installed.animating();
        boolean scaleChanged = installed == null || scale != installed.scale();
        // The system moves the cursor, so a move changes the image only when its colors depend
        // on its position.
        if (!indicatorCursorChanged && !scaleChanged &&
            (mousePosition.x == installed.mousePosition().x &&
             mousePosition.y == installed.mousePosition().y ||
             IndicatorRenderer.looksTheSameAnywhere(indicator, lastSelectedHintColors)))
            return;
        IndicatorRenderer.IndicatorImage image =
                followingIndicatorRenderer(0).renderCursorImage(indicator, scale,
                        lastSelectedHintColors, mouseRectangle(mousePosition, activeScreen),
                        cursorVisualCenter(activeScreen), activeScreen);
        mouse.setIndicatorCursor(image.argb(), image.width(), image.height(),
                includeOriginalCursor, indicatorCursorChanged ? !animating : scaleChanged);
        installedIndicatorCursor = new IndicatorCursor(indicator, scale, includeOriginalCursor,
                animating, mousePosition);
    }

    /** Null when the mouse position is unknown. */
    LayerAnchor layerAnchor(Map<IndicatorPosition, List<Point>> pointsByPosition,
                            Map<Area, List<Rectangle>> rectanglesByArea,
                            Map<Point, HintRectangles> hintRectanglesByPoint) {
        WinDef.POINT mousePosition = latestMousePosition;
        if (mousePosition == null)
            return null;
        return layerAnchorAt(mousePosition, WindowsScreen.findScreens(), pointsByPosition,
                rectanglesByArea, hintRectanglesByPoint);
    }

    private LayerAnchor layerAnchorAt(
            WinDef.POINT mousePosition, Set<Screen> screens,
            Map<IndicatorPosition, List<Point>> pointsByPosition,
            Map<Area, List<Rectangle>> rectanglesByArea,
            Map<Point, HintRectangles> hintRectanglesByPoint) {
        Screen activeScreen = ScreenManager.nearestScreenContaining(screens, mousePosition.x,
                mousePosition.y);
        return new LayerAnchor(mouseRectangle(mousePosition, activeScreen),
                cursorVisualCenter(activeScreen), activeScreen, screens, pointsByPosition,
                rectanglesByArea, hintRectanglesByPoint);
    }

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

}
