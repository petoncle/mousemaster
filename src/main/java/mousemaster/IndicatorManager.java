package mousemaster;

import mousemaster.AnimationPlayer.RunningTimeline;
import mousemaster.IndicatorPosition.PointIndicatorPosition;
import mousemaster.IndicatorSnapshot.IndicatorLayerCopy;
import mousemaster.platform.Overlay;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

public class IndicatorManager implements ModeListener, ComboListener {

    private static final Set<IndicatorPosition> activeScreenPositions = Set.of(
            PointIndicatorPosition.ACTIVE_SCREEN_CENTER,
            PointIndicatorPosition.ACTIVE_SCREEN_TOP_LEFT,
            PointIndicatorPosition.ACTIVE_SCREEN_TOP_RIGHT,
            PointIndicatorPosition.ACTIVE_SCREEN_BOTTOM_LEFT,
            PointIndicatorPosition.ACTIVE_SCREEN_BOTTOM_RIGHT);

    private final Overlay overlay;
    private final AnimationPlayer animationPlayer;
    private final Map<String, AnimationConfiguration> animationConfigurationByName;
    private final HintManager hintManager;
    private final Supplier<App> activeApp;
    private Mode currentMode;
    private Mode resolvedMode;
    private boolean drawPending;
    private IndicatorConfiguration shownIndicator;
    private IndicatorConfiguration drawnIndicator;
    /** Null while the indicator is hidden. */
    private IndicatorSnapshot drawnSnapshot;
    private Map<ModePropertyPath, RunningTimeline> runningTimelineByPropertyPath = Map.of();
    private final Map<IndicatorLayerCopyKey, IndicatorLayerCopy> copyByKey =
            new LinkedHashMap<>();
    private final Map<String, AnchoredLayer> anchoredLayerByName = new HashMap<>();
    private final Set<String> layerNamesToAnchor = new HashSet<>();
    private Map<IndicatorPosition, List<Point>> pointsByPosition = Map.of();
    private Map<Area, Rectangle> rectangleByArea = Map.of();
    private Map<Point, HintRectangles> hintRectanglesByPoint = Map.of();
    private double frameWait;

    public IndicatorManager(Overlay overlay, AnimationPlayer animationPlayer,
                            HintManager hintManager, Supplier<App> activeApp) {
        this.overlay = overlay;
        this.animationPlayer = animationPlayer;
        animationConfigurationByName = animationPlayer.animationConfigurationByName();
        this.hintManager = hintManager;
        this.activeApp = activeApp;
    }

    /** The layer as it was when anchored, and the points that its positions resolved to then.
     *  Shown: a draw found the layer shown at its layer anchor, so the layer anchor no longer
     *  changes. */
    private record AnchoredLayer(IndicatorLayerConfiguration layer, LayerAnchor layerAnchor,
                                 List<Point> positionPoints, boolean shown) {
    }

    public boolean animating() {
        return !runningTimelineByPropertyPath.isEmpty() || !copyByKey.isEmpty();
    }

    public void update(double delta) {
        IndicatorConfiguration indicator = resolve();
        frameWait -= delta;
        if (animating() && frameWait > 0)
            return;
        draw(indicator);
    }

    private void draw(IndicatorConfiguration indicator) {
        drawPending = false;
        drawnIndicator = indicator;
        frameWait = Mousemaster.FRAME_INTERVAL;
        if (!drawnIndicator.enabled() && !animating()) {
            drawnSnapshot = null;
            overlay.hideIndicator();
            return;
        }
        long time = animationPlayer.updateTime();
        Map<String, Boolean> shownByLayerNameToAnchor = new HashMap<>();
        for (Map.Entry<String, IndicatorLayerConfiguration> entry : drawnIndicator.layerByName()
                                                                                  .entrySet()) {
            String layerName = entry.getKey();
            IndicatorLayerConfiguration layer = entry.getValue();
            AnchoredLayer anchoredLayer = anchoredLayerByName.get(layerName);
            if (layerNamesToAnchor.contains(layerName))
                shownByLayerNameToAnchor.put(layerName, layer.enabled() && !layer.followMouse());
            else if (anchoredLayer != null && layer.followMouse()) {
                // A keyframe can make the layer stop following the mouse between two draws.
                if (followMouseAnimated(runningTimelineByPropertyPath, layerName))
                    shownByLayerNameToAnchor.put(layerName, false);
                else if (anchoredLayer.shown())
                    anchoredLayerByName.put(layerName, new AnchoredLayer(anchoredLayer.layer(),
                            anchoredLayer.layerAnchor(), anchoredLayer.positionPoints(), false));
            }
            else if (anchoredLayer != null && !anchoredLayer.shown()) {
                // A keyframe can show the layer between two draws, with the layer anchor of the
                // draw before.
                if (drawnSnapshotShowsAtLayerAnchor(layerName, time))
                    anchoredLayerByName.put(layerName, new AnchoredLayer(anchoredLayer.layer(),
                            anchoredLayer.layerAnchor(), anchoredLayer.positionPoints(), true));
                else
                    shownByLayerNameToAnchor.put(layerName, layer.enabled());
            }
        }
        Map<IndicatorLayerCopyKey, Boolean> shownByCopyKeyToAnchor = new HashMap<>();
        for (Map.Entry<IndicatorLayerCopyKey, IndicatorLayerCopy> entry : copyByKey.entrySet()) {
            IndicatorLayerCopy copy = entry.getValue();
            String layerName = entry.getKey().layerName();
            boolean followMouseAnimated =
                    followMouseAnimated(copy.runningTimelineByPropertyPath(), layerName);
            if (copy.shown() && !followMouseAnimated)
                continue;
            IndicatorLayerConfiguration layer = copy.drawnIndicator()
                    .animate(copy.runningTimelineByPropertyPath(), time,
                            animationConfigurationByName)
                    .layerByName()
                    .get(layerName);
            if (copy.layerAnchor() == null || (followMouseAnimated && layer.followMouse()))
                shownByCopyKeyToAnchor.put(entry.getKey(),
                        layer.enabled() && !layer.followMouse());
            else if (!copy.shown() && !layer.followMouse()) {
                if (layer.enabled())
                    entry.setValue(new IndicatorLayerCopy(copy.drawnIndicator(),
                            copy.runningTimelineByPropertyPath(), copy.layerAnchor(), true));
                else
                    shownByCopyKeyToAnchor.put(entry.getKey(), false);
            }
        }
        if (!shownByLayerNameToAnchor.isEmpty() || !shownByCopyKeyToAnchor.isEmpty()) {
            LayerAnchor layerAnchor = overlay.layerAnchor(pointsByPosition, rectangleByArea,
                    hintRectanglesByPoint);
            // While the mouse position is unknown, the overlay draws nothing either.
            if (layerAnchor == null)
                return;
            shownByLayerNameToAnchor.forEach((layerName, shown) -> {
                IndicatorLayerConfiguration layer = drawnIndicator.layerByName().get(layerName);
                anchoredLayerByName.put(layerName,
                        new AnchoredLayer(layer, layerAnchor, positionPoints(layer), shown));
            });
            shownByCopyKeyToAnchor.forEach((copyKey, shown) -> {
                IndicatorLayerCopy copy = copyByKey.get(copyKey);
                copyByKey.put(copyKey, new IndicatorLayerCopy(copy.drawnIndicator(),
                        copy.runningTimelineByPropertyPath(), layerAnchor, shown));
            });
        }
        layerNamesToAnchor.clear();
        Map<String, LayerAnchor> layerAnchorByLayerName = new HashMap<>();
        anchoredLayerByName.forEach((layerName, anchoredLayer) ->
                layerAnchorByLayerName.put(layerName, anchoredLayer.layerAnchor()));
        drawnSnapshot = new IndicatorSnapshot(currentMode.indicator(),
                runningTimelineByPropertyPath, new LinkedHashMap<>(copyByKey),
                layerAnchorByLayerName, pointCountByPosition(pointsByPosition),
                animationConfigurationByName,
                currentMode.hintMesh().z(),
                !animationPlayer.animate(currentMode, "hideCursor").hideCursor().enabled());
        overlay.setIndicator(drawnSnapshot);
    }

    private boolean drawnSnapshotShowsAtLayerAnchor(String layerName, long time) {
        if (drawnSnapshot == null)
            return false;
        IndicatorLayerConfiguration layer =
                drawnSnapshot.indicator(time).layerByName().get(layerName);
        return layer != null && layer.enabled() && !layer.followMouse();
    }

    private static boolean followMouseAnimated(
            Map<ModePropertyPath, RunningTimeline> runningTimelineByPropertyPath,
            String layerName) {
        for (ModePropertyPath propertyPath : runningTimelineByPropertyPath.keySet()) {
            List<String> fieldNames = propertyPath.fieldNames();
            if (fieldNames.get(1).equals("layerByName") && fieldNames.get(2).equals(layerName) &&
                IndicatorLayerConfiguration.followMouseReads(
                        fieldNames.subList(3, fieldNames.size())))
                return true;
        }
        return false;
    }

    /** The mode being left is resolved too: a state that lasts less than a frame is what
     *  current is taken from when a branch takes over from it. A hidden indicator keeps the
     *  last state it was shown in. */
    @Override
    public void modeChanged(Mode newMode) {
        if (currentMode != null)
            resolve();
        currentMode = newMode;
        drawPending = true;
    }

    /** Not in modeChanged: a mode that the combos replace at once is not drawn. */
    @Override
    public void combosRan() {
        if (drawPending)
            draw(resolve());
    }

    private IndicatorConfiguration resolve() {
        long time = animationPlayer.updateTime();
        // Until this update, the indicator showed the running timelines of the resolved mode.
        if (resolvedMode != null) {
            IndicatorConfiguration resolvedModeIndicator = resolvedMode.indicator().animate(
                    runningTimelineByPropertyPath, time, animationConfigurationByName);
            if (resolvedModeIndicator.enabled())
                shownIndicator = resolvedModeIndicator;
        }
        Map<ModePropertyPath, RunningTimeline> previousRunningTimelineByPropertyPath =
                runningTimelineByPropertyPath;
        updateTimelines();
        resolvedMode = currentMode;
        IndicatorConfiguration indicator = currentMode.indicator()
                .animate(runningTimelineByPropertyPath, time, animationConfigurationByName);
        Set<String> animatedLayerNames = new HashSet<>();
        for (ModePropertyPath propertyPath : runningTimelineByPropertyPath.keySet())
            if (propertyPath.fieldNames().get(1).equals("layerByName"))
                animatedLayerNames.add(propertyPath.fieldNames().get(2));
        // A keyframe can enable a layer before the next draw.
        Map<String, IndicatorLayerConfiguration> enabledOrAnimatedLayerByName = new HashMap<>();
        for (Map.Entry<String, IndicatorLayerConfiguration> entry : indicator.layerByName()
                                                                             .entrySet())
            if (entry.getValue().enabled() || animatedLayerNames.contains(entry.getKey()))
                enabledOrAnimatedLayerByName.put(entry.getKey(), entry.getValue());
        // A keyframe can also make a layer stop following the mouse.
        Set<String> anchoredLayerNames = new HashSet<>();
        for (Map.Entry<String, IndicatorLayerConfiguration> entry : enabledOrAnimatedLayerByName
                .entrySet()) {
            String layerName = entry.getKey();
            IndicatorLayerConfiguration layer = entry.getValue();
            if (layer.followMouse() && !animatedLayerNames.contains(layerName))
                continue;
            anchoredLayerNames.add(layerName);
            AnchoredLayer anchoredLayer = anchoredLayerByName.get(layerName);
            if (anchoredLayer == null ||
                !anchoredLayer.layer().positions().equals(layer.positions()) ||
                anchoredLayer.layer().positionAnchor() != layer.positionAnchor() ||
                anchoredLayer.layer().endPositionAnchor() != layer.endPositionAnchor() ||
                !Objects.equals(anchoredLayer.layer().area(), layer.area()))
                layerNamesToAnchor.add(layerName);
        }
        anchoredLayerByName.keySet().retainAll(anchoredLayerNames);
        Map<IndicatorPosition, List<Point>> newPointsByPosition = new HashMap<>();
        newPointsByPosition.put(IndicatorPosition.PointIndicatorPosition.TARGET,
                List.of(hintManager.target()));
        if (hintManager.lastSelectedHotspot() != null)
            newPointsByPosition.put(IndicatorPosition.PointIndicatorPosition.LAST_SELECTED_HINT,
                    List.of(hintManager.lastSelectedHotspot()));
        for (IndicatorLayerConfiguration layer : enabledOrAnimatedLayerByName.values())
            for (IndicatorPosition position : layer.positions())
                if (position instanceof IndicatorPosition.PositionHistoryIndicatorPosition(
                        String positionHistoryName))
                    newPointsByPosition.put(position, List.copyOf(
                            hintManager.positionHistory(positionHistoryName, activeApp)
                                       .positions()));
                else if (position == IndicatorPosition.PointIndicatorPosition.ACTIVE_WINDOW_CENTER)
                    newPointsByPosition.put(position, List.of(
                            hintManager.areaCenterPoint(AreaCenter.ACTIVE_WINDOW_CENTER)));
                else if (position ==
                         IndicatorPosition.PointIndicatorPosition.LAST_OVERLAY_AREA_CENTER)
                    newPointsByPosition.put(position, List.of(
                            hintManager.areaCenterPoint(AreaCenter.LAST_OVERLAY_AREA_CENTER)));
        Map<Area, Rectangle> newRectangleByArea = new HashMap<>();
        for (IndicatorLayerConfiguration layer : enabledOrAnimatedLayerByName.values())
            if (layer.area().size().source() != null)
                newRectangleByArea.put(layer.area(),
                        hintManager.areaRectangleWithoutInsets(layer.area()));
        Map<Point, HintRectangles> newHintRectanglesByPoint = new HashMap<>();
        for (IndicatorLayerConfiguration layer : enabledOrAnimatedLayerByName.values()) {
            if (layer.positionAnchor() == PositionAnchor.POINT &&
                layer.endPositionAnchor() == PositionAnchor.POINT)
                continue;
            for (IndicatorPosition position : layer.positions()) {
                if (position == IndicatorPosition.PointIndicatorPosition.LAST_SELECTED_HINT &&
                    hintManager.lastSelectedHotspot() != null)
                    newHintRectanglesByPoint.put(hintManager.lastSelectedHotspot(),
                            hintManager.lastSelectedHintRectangles());
                else if (position instanceof IndicatorPosition.PositionHistoryIndicatorPosition(
                        String positionHistoryName)) {
                    PositionHistory positionHistory =
                            hintManager.positionHistory(positionHistoryName, activeApp);
                    for (Point point : positionHistory.positions()) {
                        Rectangle hintCell = positionHistory.hintCell(point);
                        if (hintCell != null)
                            newHintRectanglesByPoint.put(point, hintManager.hintRectangles(hintCell));
                    }
                }
            }
        }
        for (Map.Entry<String, IndicatorLayerConfiguration> entry : enabledOrAnimatedLayerByName
                .entrySet()) {
            IndicatorLayerConfiguration layer = entry.getValue();
            if (layer.follow() && !layer.followMouse() &&
                (layer.area().size().source() == null && layer.positions().stream().anyMatch(
                        position -> !newPointsByPosition.containsKey(position)) ||
                 layer.positions().stream().anyMatch(
                         position -> !Objects.equals(newPointsByPosition.get(position),
                                 pointsByPosition.get(position))) ||
                 layer.area().size().source() != null &&
                 !Objects.equals(newRectangleByArea.get(layer.area()),
                         rectangleByArea.get(layer.area())) ||
                 (layer.positionAnchor() != PositionAnchor.POINT ||
                  layer.endPositionAnchor() != PositionAnchor.POINT) &&
                 !newHintRectanglesByPoint.equals(hintRectanglesByPoint)))
                layerNamesToAnchor.add(entry.getKey());
        }
        pointsByPosition = newPointsByPosition;
        rectangleByArea = newRectangleByArea;
        hintRectanglesByPoint = newHintRectanglesByPoint;
        updateCopies(previousRunningTimelineByPropertyPath);
        return indicator.disableLayersWithoutShapes(pointCountByPosition(pointsByPosition));
    }

    private static Map<IndicatorPosition, Integer> pointCountByPosition(
            Map<IndicatorPosition, List<Point>> pointsByPosition) {
        Map<IndicatorPosition, Integer> pointCountByPosition = new HashMap<>();
        pointsByPosition.forEach((position, points) ->
                pointCountByPosition.put(position, points.size()));
        return pointCountByPosition;
    }

    private List<Point> positionPoints(IndicatorLayerConfiguration layer) {
        if (layer.area().size().source() != null)
            return List.of(hintManager.areaRectangleWithoutInsets(layer.area()).center());
        List<Point> positionPoints = new ArrayList<>();
        for (IndicatorPosition position : layer.positions())
            positionPoints.addAll(pointsByPosition.getOrDefault(position, List.of(
                    hintManager.areaCenterPoint(activeScreenPositions.contains(position) ?
                            AreaCenter.ACTIVE_SCREEN_CENTER : AreaCenter.MOUSE))));
        return positionPoints;
    }

    private void updateCopies(
            Map<ModePropertyPath, RunningTimeline> previousRunningTimelineByPropertyPath) {
        Map<String, Map<ModePropertyPath, RunningTimeline>>
                runningTimelineByPropertyPathByLayerName = new LinkedHashMap<>();
        for (Map.Entry<ModePropertyPath, RunningTimeline> entry :
                previousRunningTimelineByPropertyPath.entrySet()) {
            ModePropertyPath propertyPath = entry.getKey();
            Long startTime = entry.getValue().startTime();
            String animationName = entry.getValue().timeline().animationName();
            AnimationOverlap overlap = animationConfigurationByName.get(animationName).overlap();
            if (!propertyPath.fieldNames().get(1).equals("layerByName") ||
                overlap == AnimationOverlap.NOWHERE || startTime == null ||
                startTime.equals(animationPlayer.startTime(animationName)))
                continue;
            String layerName = propertyPath.fieldNames().get(2);
            AnchoredLayer anchoredLayer = anchoredLayerByName.get(layerName);
            if (overlap == AnimationOverlap.ELSEWHERE && anchoredLayer != null &&
                positionPoints(drawnIndicator.layerByName().get(layerName))
                        .equals(anchoredLayer.positionPoints()))
                continue;
            runningTimelineByPropertyPathByLayerName
                    .computeIfAbsent(layerName, layerName_ -> new HashMap<>())
                    .put(propertyPath, entry.getValue());
        }
        for (Map.Entry<String, Map<ModePropertyPath, RunningTimeline>> entry :
                runningTimelineByPropertyPathByLayerName.entrySet()) {
            String layerName = entry.getKey();
            int index = 0;
            while (copyByKey.containsKey(new IndicatorLayerCopyKey(layerName, index)))
                index++;
            AnchoredLayer anchoredLayer = anchoredLayerByName.get(layerName);
            copyByKey.put(new IndicatorLayerCopyKey(layerName, index), new IndicatorLayerCopy(
                    new IndicatorConfiguration(drawnIndicator.renderAsCursor(),
                            drawnIndicator.excludeFromCapture(),
                            Map.of(layerName, drawnIndicator.layerByName().get(layerName))),
                    entry.getValue(), anchoredLayer == null ? null : anchoredLayer.layerAnchor(),
                    anchoredLayer != null && anchoredLayer.shown()));
            layerNamesToAnchor.add(layerName);
        }
        copyByKey.values().removeIf(this::ended);
        if (copyByKey.values().stream().anyMatch(copy -> copy.runningTimelineByPropertyPath()
                .values().stream().allMatch(runningTimeline -> animationConfigurationByName
                        .get(runningTimeline.timeline().animationName())
                        .ended(runningTimeline.elapsedTime(animationPlayer.updateTime())))))
            frameWait = 0;
    }

    private boolean ended(IndicatorLayerCopy copy) {
        return copy.runningTimelineByPropertyPath().values().stream()
                   .allMatch(animationPlayer::ended);
    }

    private void updateTimelines() {
        Map<ModePropertyPath, RunningTimeline> newRunningTimelineByPropertyPath = new HashMap<>();
        for (Map.Entry<ModePropertyPath, Timeline> entry : currentMode.timelineByPropertyPath()
                                                                     .entrySet()) {
            ModePropertyPath propertyPath = entry.getKey();
            Timeline timeline = entry.getValue();
            if (!propertyPath.fieldNames().getFirst().equals("indicator"))
                continue;
            RunningTimeline previousRunningTimeline =
                    runningTimelineByPropertyPath.get(propertyPath);
            RunningTimeline runningTimeline =
                    animationPlayer.runOn(previousRunningTimeline, timeline);
            if (runningTimeline != null) {
                newRunningTimelineByPropertyPath.put(propertyPath, runningTimeline);
                // Without its start time, the indicator stays at the start of the timeline.
                if (!Objects.equals(previousRunningTimeline.startTime(),
                        runningTimeline.startTime()) ||
                    animationConfigurationByName.get(timeline.animationName())
                                                .ended(runningTimeline.elapsedTime(
                                                        animationPlayer.updateTime())))
                    frameWait = 0;
                continue;
            }
            Object current = ModePropertyMutator.getModeProperty(shownIndicator,
                    IndicatorConfiguration.indicatorFieldNames(propertyPath));
            newRunningTimelineByPropertyPath.put(propertyPath, new RunningTimeline(timeline,
                    animationPlayer.startTime(timeline.animationName()), current == null ?
                    ModePropertyMutator.getModeProperty(currentMode.indicator(),
                            IndicatorConfiguration.indicatorFieldNames(propertyPath)) : current));
            frameWait = 0;
            if (propertyPath.fieldNames().get(1).equals("layerByName"))
                layerNamesToAnchor.add(propertyPath.fieldNames().get(2));
        }
        runningTimelineByPropertyPath = newRunningTimelineByPropertyPath;
    }

    @Override
    public void modeTimedOut() {
        // Ignored.
    }
}
