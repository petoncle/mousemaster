package mousemaster.indicator;

import mousemaster.animation.AnimationConfiguration;
import mousemaster.animation.AnimationPlayer.RunningTimeline;
import mousemaster.mode.ModePropertyPath;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A time is a System.nanoTime() reading. */
public record IndicatorSnapshot(
        IndicatorConfiguration modeIndicator,
        Map<ModePropertyPath, RunningTimeline> runningTimelineByPropertyPath,
        Map<IndicatorLayerCopyKey, IndicatorLayerCopy> copyByKey,
        Map<String, LayerAnchor> layerAnchorByLayerName,
        Map<IndicatorPosition, Integer> pointCountByPosition,
        PlaceholderResolution placeholderResolution,
        Map<String, AnimationConfiguration> animationConfigurationByName, int overlayZ,
        boolean includeOriginalCursor) {

    /** Shown: a draw found the copy shown at its layer anchor, so the layer anchor no longer
     *  changes. */
    public record IndicatorLayerCopy(
            IndicatorConfiguration drawnIndicator,
            Map<ModePropertyPath, RunningTimeline> runningTimelineByPropertyPath,
            LayerAnchor layerAnchor, boolean shown) {
    }

    public boolean animating() {
        return !runningTimelineByPropertyPath.isEmpty() || !copyByKey.isEmpty();
    }

    public IndicatorConfiguration indicator(long time) {
        return modeIndicator.animate(runningTimelineByPropertyPath, time,
                                    animationConfigurationByName)
                            .disableLayersWithoutShapes(pointCountByPosition)
                            .replacePlaceholders(placeholderResolution);
    }

    public Map<IndicatorLayerCopyKey, IndicatorConfiguration> indicatorByCopyKey(long time) {
        Map<IndicatorLayerCopyKey, IndicatorConfiguration> indicatorByCopyKey =
                new LinkedHashMap<>();
        for (Map.Entry<IndicatorLayerCopyKey, IndicatorLayerCopy> entry : copyByKey.entrySet())
            indicatorByCopyKey.put(entry.getKey(), entry.getValue().drawnIndicator().animate(
                    entry.getValue().runningTimelineByPropertyPath(), time,
                    animationConfigurationByName));
        return indicatorByCopyKey;
    }

    public List<Long> endTimes() {
        List<RunningTimeline> runningTimelines =
                new ArrayList<>(runningTimelineByPropertyPath.values());
        for (IndicatorLayerCopy copy : copyByKey.values())
            runningTimelines.addAll(copy.runningTimelineByPropertyPath().values());
        List<Long> endTimes = new ArrayList<>();
        for (RunningTimeline runningTimeline : runningTimelines) {
            if (runningTimeline.startTime() == null)
                continue;
            Long endTime =
                    animationConfigurationByName.get(runningTimeline.timeline().animationName())
                                                .endTime(runningTimeline.startTime());
            if (endTime != null)
                endTimes.add(endTime);
        }
        return endTimes;
    }

}
