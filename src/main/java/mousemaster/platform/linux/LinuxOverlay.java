package mousemaster.platform.linux;

import mousemaster.Clock;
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
import mousemaster.qt.ImageChunks;
import mousemaster.qt.QtHintFont;
import mousemaster.qt.TransparentWindow;
import mousemaster.qt.WindowBackingStore;
import mousemaster.qt.WindowSurface;
import mousemaster.renderer.HintMeshRenderer;
import mousemaster.renderer.IndicatorWindow;
import mousemaster.renderer.IndicatorWindowRenderer;
import mousemaster.screen.Area;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;
import mousemaster.screen.ScreenManager;
import mousemaster.zoom.Zoom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;

final class LinuxOverlay implements IndicatorWindowOverlay {

    private static final Logger logger = LoggerFactory.getLogger(LinuxOverlay.class);

    private static final int defaultCursorWidth = 12;
    private static final int defaultCursorHeight = 19;

    private final LinuxDesktop desktop;
    private final LinuxWindowSystem windowSystem;
    private final LinuxMouseController mouse;
    private final LinuxSettingsPortal settingsPortal;
    private final LinuxCursorTheme cursorTheme;
    private final LinuxZoomRenderer zoomRenderer;
    private final HintMeshRenderer hintMeshRenderer = new HintMeshRenderer(
            this::createHintMeshWindow, null, () -> hideHintMesh(true));
    private final IndicatorWindowRenderer indicatorWindowRenderer =
            new IndicatorWindowRenderer(this, hintMeshRenderer);
    private final DesktopChanges desktopChanges = new DesktopChanges();
    private List<IndicatorWindow> indicatorWindowsBelowOverlay = List.of();
    private List<IndicatorWindow> indicatorWindowsAboveOverlay = List.of();
    private boolean surfaceOrderStale;
    private Zoom currentZoom;
    private double zoomFrameWait;
    private final Map<Screen, LinuxCapturedImage> capturedImageByScreen = new HashMap<>();

    LinuxOverlay(LinuxDesktop desktop, LinuxMouseController mouse,
                 LinuxSettingsPortal settingsPortal, Clock clock) {
        this.desktop = desktop;
        this.settingsPortal = settingsPortal;
        cursorTheme = new LinuxCursorTheme(settingsPortal);
        zoomRenderer = new LinuxZoomRenderer(desktop, clock);
        windowSystem = desktop.windowSystem();
        this.mouse = mouse;
        orderSurfaces();
    }

    private TransparentWindow createHintMeshWindow() {
        surfaceOrderStale = true;
        return new TransparentWindow(windowSystem.createSurface());
    }

    @Override
    public IndicatorWindow createIndicatorWindow() {
        return new IndicatorWindow(windowSystem.createSurface());
    }

    @Override
    public void orderIndicatorWindows(List<IndicatorWindow> windowsBelowOverlay,
                                      List<IndicatorWindow> windowsAboveOverlay) {
        indicatorWindowsBelowOverlay = windowsBelowOverlay;
        indicatorWindowsAboveOverlay = windowsAboveOverlay;
        orderSurfaces();
    }

    private void orderSurfaces() {
        List<WindowSurface> surfaces = new ArrayList<>(List.of(zoomRenderer.surface()));
        for (IndicatorWindow window : indicatorWindowsBelowOverlay)
            surfaces.add(window.surface());
        for (TransparentWindow window : hintMeshRenderer.windows())
            surfaces.add(window.surface());
        for (IndicatorWindow window : indicatorWindowsAboveOverlay)
            surfaces.add(window.surface());
        windowSystem.orderSurfaces(surfaces);
    }

    /** The captures of one iteration of the main loop share one image of each screen. */
    void clearCapturedImages() {
        capturedImageByScreen.clear();
    }

    @Override
    public void update(double delta) {
        hintMeshRenderer.update(delta);
        hintMeshRenderer.runPendingWork();
        if (surfaceOrderStale) {
            surfaceOrderStale = false;
            orderSurfaces();
        }
        updateZoomWindow(delta);
    }

    private void updateZoomWindow(double delta) {
        if (currentZoom == null)
            return;
        zoomFrameWait -= delta;
        if (zoomFrameWait > 0)
            return;
        long before = System.nanoTime();
        try {
            zoomRenderer.render(currentZoom);
        }
        catch (RuntimeException e) {
            logger.warn("Desktop capture failed, no zoom on that screen", e);
            zoomRenderer.hide();
            currentZoom = null;
        }
        double renderDuration = (System.nanoTime() - before) / 1e9;
        zoomFrameWait = Math.max(Mousemaster.FRAME_INTERVAL, 2 * renderDuration);
    }

    @Override
    public void flushCache() {
        hintMeshRenderer.flushCache();
    }

    @Override
    public void releaseUnusedImages() {
        List<TransparentWindow> windows = new ArrayList<>(hintMeshRenderer.windows());
        windows.addAll(indicatorWindowRenderer.windows());
        for (TransparentWindow window : windows) {
            WindowBackingStore.release(window);
            if (window.showsNothing())
                window.surface().releaseImage();
        }
        if (currentZoom == null)
            zoomRenderer.surface().releaseImage();
        clearCapturedImages();
        desktop.releaseCaptureImages();
        ImageChunks.disposeFreeChunkImages();
    }

    @Override
    public void setTopmost() {
        if (!windowSystem.raisingDrawsWholeScreens() || mouse.menuMayBeOpening())
            windowSystem.raiseSurfaces();
    }

    @Override
    public void setMessagePump(Runnable pump) {
        hintMeshRenderer.setMessagePump(pump);
    }

    @Override
    public void preWarmFontsAndWindows(Set<HintMeshConfiguration> hintMeshConfigurations) {
        QtHintFont.preWarm(hintMeshConfigurations);
        hintMeshRenderer.preWarmHintMeshWindows(windowSystem.screens());
        indicatorWindowRenderer.preWarm(windowSystem.screens());
    }

    @Override
    public void preWarmHintMesh(HintMesh hintMesh, Zoom zoom) {
        hintMeshRenderer.preWarmHintMesh(hintMesh, zoom, windowSystem.screens());
    }

    @Override
    public Rectangle activeWindowRectangle() {
        Rectangle rectangle = desktop.activeWindowRectangle();
        if (rectangle != null && !rectangle.isEmpty())
            return rectangle;
        Point mousePosition = mouse.findMousePosition();
        return ScreenManager.nearestScreenContaining(windowSystem.screens(), mousePosition.x(),
                mousePosition.y()).rectangle();
    }

    @Override
    public List<Rectangle> activeWindowPopupRectangles() {
        return List.of();
    }

    @Override
    public double activeWindowCornerRadius() {
        return 0;
    }

    @Override
    public long activeWindowId() {
        LinuxActiveWindow activeWindow = desktop.activeWindow();
        return activeWindow == null ? 0 : activeWindow.id();
    }

    @Override
    public void setIndicator(IndicatorSnapshot snapshot) {
        indicatorWindowRenderer.setIndicator(snapshot);
    }

    /** No protocol of X11 or Wayland leaves a window out of the captures of other apps. */
    @Override
    public void setIndicatorExcludedFromCapture(boolean excludedFromCapture) {
    }

    @Override
    public void hideIndicator() {
        indicatorWindowRenderer.hide();
    }

    void repositionIndicator() {
        indicatorWindowRenderer.reposition(layerAnchor(Map.of(), Map.of(), Map.of()));
    }

    @Override
    public LayerAnchor layerAnchor(Map<IndicatorPosition, List<Point>> pointsByPosition,
                                   Map<Area, List<Rectangle>> rectanglesByArea,
                                   Map<Point, HintRectangles> hintRectanglesByPoint) {
        Point mousePosition = mouse.findMousePosition();
        Screen activeScreen = ScreenManager.nearestScreenContaining(windowSystem.screens(),
                mousePosition.x(), mousePosition.y());
        Rectangle cursorRectangle = desktop.cursorRectangle();
        if (cursorRectangle == null)
            cursorRectangle = cursorTheme.arrowRectangle(activeScreen.scale());
        if (cursorRectangle == null)
            cursorRectangle = new Rectangle(0, 0,
                    (int) Math.round(defaultCursorWidth * activeScreen.scale()),
                    (int) Math.round(defaultCursorHeight * activeScreen.scale()));
        return new LayerAnchor(new Rectangle((int) mousePosition.x(), (int) mousePosition.y(),
                cursorRectangle.x() + cursorRectangle.width(),
                cursorRectangle.y() + cursorRectangle.height()), cursorRectangle.center(),
                activeScreen, windowSystem.screens(), pointsByPosition,
                rectanglesByArea, hintRectanglesByPoint);
    }

    @Override
    public boolean osThemeDark() {
        return settingsPortal.osThemeDark();
    }

    @Override
    public Duration caretFlashTime() {
        return settingsPortal.caretFlashTime();
    }

    @Override
    public Rectangle hintBoxRectangle(Hint hint) {
        return hintMeshRenderer.hintBoxRectangle(hint);
    }

    @Override
    public DesktopCapture captureDesktop(Rectangle captureRectangle, int scaledWidth,
                                         int scaledHeight) {
        for (Screen screen : windowSystem.screens())
            if (!screen.rectangle().intersection(captureRectangle).isEmpty())
                capturedImageByScreen.computeIfAbsent(screen, desktop::capture);
        return new DesktopCapture(captureRectangle,
                DesktopCapture.boxDownscaledRgb(this::readCapturedScreens, captureRectangle,
                        scaledWidth, scaledHeight), scaledWidth, scaledHeight);
    }

    private void readCapturedScreens(int x, int width, int fromY, int toY, byte[] band) {
        Arrays.fill(band, (byte) 0);
        Rectangle bandRectangle = new Rectangle(x, fromY, width, toY - fromY);
        for (Map.Entry<Screen, LinuxCapturedImage> entry : capturedImageByScreen.entrySet()) {
            Rectangle screenRectangle = entry.getKey().rectangle();
            LinuxCapturedImage capturedImage = entry.getValue();
            Rectangle readRectangle = screenRectangle.intersection(bandRectangle);
            if (readRectangle.isEmpty())
                continue;
            for (int y = readRectangle.y(); y < readRectangle.y() + readRectangle.height(); y++)
                capturedImage.pixels().get(
                        ((y - screenRectangle.y()) * capturedImage.width() + readRectangle.x() -
                         screenRectangle.x()) * 4, band,
                        ((y - fromY) * width + readRectangle.x() - x) * 4,
                        readRectangle.width() * 4);
        }
    }

    @Override
    public Future<DesktopCapture> startDesktopCapture(Rectangle captureRectangle,
                                                      int scaledWidth, int scaledHeight) {
        try {
            return CompletableFuture.completedFuture(
                    captureDesktop(captureRectangle, scaledWidth, scaledHeight));
        }
        catch (Throwable e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    @Override
    public boolean capturedOverlayShowing() {
        return windowSystem.screens().stream().anyMatch(desktop::capturedOverlayShowing);
    }

    @Override
    public DesktopChanges desktopChanges() {
        return desktopChanges;
    }

    @Override
    public void watchDesktop() {
    }

    @Override
    public void unwatchDesktop() {
    }

    @Override
    public void runPendingHintMeshWork() {
        hintMeshRenderer.runPendingWork();
    }

    @Override
    public void setHintMesh(HintMesh hintMesh, Zoom zoom, boolean animate) {
        hintMeshRenderer.setHintMesh(hintMesh, zoom, animate, windowSystem.screens());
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
        hintMeshRenderer.animateHintMatch(hint, windowSystem.screens());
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
        if (Objects.equals(zoom, currentZoom))
            return;
        if (currentZoom == null)
            zoomFrameWait = 0;
        currentZoom = zoom;
        if (zoom == null)
            zoomRenderer.hide();
    }

}
