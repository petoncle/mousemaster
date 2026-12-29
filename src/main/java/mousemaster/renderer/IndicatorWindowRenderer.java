package mousemaster.renderer;

import mousemaster.indicator.IndicatorConfiguration;
import mousemaster.indicator.IndicatorLayerCopyKey;
import mousemaster.indicator.IndicatorSnapshot;
import mousemaster.indicator.LayerAnchor;
import mousemaster.platform.IndicatorWindowOverlay;
import mousemaster.renderer.IndicatorRenderer.WindowImage;
import mousemaster.renderer.IndicatorRenderer.WindowLayerGroup;
import mousemaster.screen.Screen;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class IndicatorWindowRenderer {

    private final IndicatorWindowOverlay overlay;
    private final HintMeshRenderer hintMeshRenderer;
    private final List<IndicatorRenderer> followingIndicatorRenderers = new ArrayList<>();
    private final Map<IndicatorLayerCopyKey, IndicatorRenderer>
            anchoredIndicatorRendererByCopyKey = new LinkedHashMap<>();
    private final Map<Screen, List<IndicatorWindow>> followingIndicatorWindowsByScreen =
            new HashMap<>();
    private final Map<Screen, List<IndicatorWindow>> anchoredIndicatorWindowsByScreen =
            new HashMap<>();
    private Map<IndicatorLayerCopyKey, IndicatorConfiguration> drawnIndicatorByCopyKey = Map.of();
    private List<WindowLayerGroup> drawnWindowLayerGroups = List.of();
    private IndicatorSnapshot drawnSnapshot;
    private Map<Set<String>, IndicatorRenderer> anchoredIndicatorRendererByLayerNames = Map.of();
    private List<IndicatorWindow> orderedWindowsAboveOverlay = List.of();
    private List<IndicatorWindow> orderedWindowsBelowOverlay = List.of();

    public IndicatorWindowRenderer(IndicatorWindowOverlay overlay,
                                   HintMeshRenderer hintMeshRenderer) {
        this.overlay = overlay;
        this.hintMeshRenderer = hintMeshRenderer;
    }

    public void preWarm(Set<Screen> screens) {
        followingIndicatorRenderer(0);
        for (Screen screen : screens) {
            window(followingIndicatorWindowsByScreen, screen, 0);
            window(anchoredIndicatorWindowsByScreen, screen, 0);
        }
    }

    public List<IndicatorWindow> windows() {
        List<IndicatorWindow> windows = new ArrayList<>();
        followingIndicatorWindowsByScreen.values().forEach(windows::addAll);
        anchoredIndicatorWindowsByScreen.values().forEach(windows::addAll);
        return windows;
    }

    private IndicatorRenderer followingIndicatorRenderer(int index) {
        while (followingIndicatorRenderers.size() <= index)
            followingIndicatorRenderers.add(new IndicatorRenderer());
        return followingIndicatorRenderers.get(index);
    }

    private IndicatorWindow window(Map<Screen, List<IndicatorWindow>> windowsByScreen,
                                   Screen screen, int index) {
        List<IndicatorWindow> windows =
                windowsByScreen.computeIfAbsent(screen, screen_ -> new ArrayList<>());
        while (windows.size() <= index) {
            IndicatorWindow window = overlay.createIndicatorWindow();
            window.show(List.of(), screen);
            windows.add(window);
        }
        return windows.get(index);
    }

    public void setIndicator(IndicatorSnapshot snapshot) {
        long time = System.nanoTime();
        IndicatorConfiguration indicator = snapshot.indicator(time);
        Map<IndicatorLayerCopyKey, IndicatorConfiguration> indicatorByCopyKey =
                snapshot.indicatorByCopyKey(time);
        overlay.setIndicatorExcludedFromCapture(indicator.excludeFromCapture());
        Map<String, LayerAnchor> drawnLayerAnchorByLayerName = drawnSnapshot == null ?
                Map.of() : drawnSnapshot.layerAnchorByLayerName();
        List<WindowLayerGroup> windowLayerGroups =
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
        show(windowLayerGroups, new LinkedHashMap<>(indicatorByCopyKey), snapshot,
                overlay.layerAnchor(Map.of(), Map.of(), Map.of()));
    }

    public void reposition(LayerAnchor mouseLayerAnchor) {
        show(drawnWindowLayerGroups, drawnIndicatorByCopyKey, drawnSnapshot, mouseLayerAnchor);
    }

    /**
     * The anchored layers and the copies of a window layer group are drawn in one window. When
     * IndicatorRenderer.anchoredLayers splits the layers into more window images, both images of a
     * moved layer then change in the same update.
     */
    private void show(List<WindowLayerGroup> windowLayerGroups,
                      Map<IndicatorLayerCopyKey, IndicatorConfiguration> indicatorByCopyKey,
                      IndicatorSnapshot snapshot, LayerAnchor mouseLayerAnchor) {
        List<IndicatorWindow> windowsAboveOverlay = new ArrayList<>();
        List<IndicatorWindow> windowsBelowOverlay = new ArrayList<>();
        anchoredIndicatorRendererByLayerNames = IndicatorRenderer.anchoredRendererByLayerNames(
                windowLayerGroups, anchoredIndicatorRendererByLayerNames);
        int followingIndex = 0;
        for (WindowLayerGroup windowLayerGroup : windowLayerGroups) {
            List<WindowImage> images = new ArrayList<>();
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
            for (Screen screen : mouseLayerAnchor.screens()) {
                IndicatorWindow window = window(
                        windowLayerGroup.followMouse() ? followingIndicatorWindowsByScreen :
                                anchoredIndicatorWindowsByScreen, screen,
                        windowLayerGroup.windowIndex());
                window.show(images, screen);
                (windowLayerGroup.belowOverlay() ? windowsBelowOverlay :
                        windowsAboveOverlay).add(window);
            }
        }
        for (IndicatorWindow window : windows())
            if (!windowsBelowOverlay.contains(window) && !windowsAboveOverlay.contains(window))
                window.clearImages();
        // A window that draws nothing stays in the order.
        if (!orderedWindowsAboveOverlay.stream().filter(windowsAboveOverlay::contains).toList()
                                       .equals(windowsAboveOverlay) ||
            !orderedWindowsBelowOverlay.stream().filter(windowsBelowOverlay::contains).toList()
                                       .equals(windowsBelowOverlay)) {
            overlay.orderIndicatorWindows(windowsBelowOverlay, windowsAboveOverlay);
            orderedWindowsAboveOverlay = windowsAboveOverlay;
            orderedWindowsBelowOverlay = windowsBelowOverlay;
        }
        drawnWindowLayerGroups = windowLayerGroups;
        drawnIndicatorByCopyKey = indicatorByCopyKey;
        drawnSnapshot = snapshot;
    }

    private WindowImage windowImage(IndicatorRenderer renderer, IndicatorConfiguration indicator,
                                    Map<String, LayerAnchor> layerAnchorByLayerName,
                                    LayerAnchor mouseLayerAnchor) {
        return renderer.renderWindowImage(indicator, layerAnchorByLayerName, mouseLayerAnchor,
                null, hintMeshRenderer.lastSelectedHintColors());
    }

    public void hide() {
        windows().forEach(IndicatorWindow::clearImages);
        drawnIndicatorByCopyKey = Map.of();
        drawnWindowLayerGroups = List.of();
        drawnSnapshot = null;
    }

}
