package mousemaster.indicator;

import mousemaster.animation.AnimationConfiguration;
import mousemaster.animation.AnimationPlayer.RunningTimeline;
import mousemaster.animation.Timeline;
import mousemaster.indicator.IndicatorLayerConfiguration.IndicatorLayerConfigurationBuilder;
import mousemaster.mode.ModePropertyMutator;
import mousemaster.mode.ModePropertyPath;
import mousemaster.style.BorderRadius;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record IndicatorConfiguration(boolean renderAsCursor, boolean excludeFromCapture,
                                     Map<String, IndicatorLayerConfiguration> layerByName) {

    public boolean enabled() {
        for (IndicatorLayerConfiguration layer : layerByName.values())
            if (layer.enabled())
                return true;
        return false;
    }

    public IndicatorConfiguration animate(
            Map<ModePropertyPath, RunningTimeline> runningTimelineByPropertyPath, long time,
            Map<String, AnimationConfiguration> animationConfigurationByName) {
        IndicatorConfiguration indicator = this;
        Map<String, IndicatorLayerConfiguration> layerByName =
                new LinkedHashMap<>(this.layerByName);
        for (Map.Entry<ModePropertyPath, RunningTimeline> entry :
                runningTimelineByPropertyPath.entrySet()) {
            ModePropertyPath propertyPath = entry.getKey();
            Timeline timeline = entry.getValue().timeline();
            AnimationConfiguration animationConfiguration =
                    animationConfigurationByName.get(timeline.animationName());
            List<String> fieldNames = indicatorFieldNames(propertyPath);
            Object value = timeline.valueAt(
                    animationConfiguration.progress(entry.getValue().elapsedTime(time)),
                    animationConfiguration.duration(), entry.getValue().current());
            if (fieldNames.getFirst().equals("layerByName"))
                layerByName.put(fieldNames.get(1),
                        (IndicatorLayerConfiguration) ModePropertyMutator.mutateModeProperty(
                                layerByName.get(fieldNames.get(1)),
                                fieldNames.subList(2, fieldNames.size()), value, null));
            else
                indicator = (IndicatorConfiguration) ModePropertyMutator.mutateModeProperty(
                        indicator, fieldNames, value, null);
        }
        return new IndicatorConfiguration(indicator.renderAsCursor(),
                indicator.excludeFromCapture(), layerByName);
    }

    public static List<String> indicatorFieldNames(ModePropertyPath propertyPath) {
        return propertyPath.fieldNames().subList(1, propertyPath.fieldNames().size());
    }

    /** A border radius of the active window takes its corner radius, and a text caret shows
     *  only while it blinks on. */
    public IndicatorConfiguration replacePlaceholders(PlaceholderResolution placeholderResolution) {
        Map<String, IndicatorLayerConfiguration> layerByName =
                new LinkedHashMap<>(this.layerByName);
        layerByName.replaceAll((layerName, layer) -> {
            String text = layer.text();
            for (Map.Entry<String, String> entry :
                    placeholderResolution.textByPlaceholder().entrySet())
                text = text.replace(entry.getKey(), entry.getValue());
            BorderRadius borderRadius = layer.enabled() &&
                                        layer.borderRadius().hasActiveWindowCorner() ?
                    layer.borderRadius().withActiveWindowLength(
                            placeholderResolution.activeWindowCornerRadius()) :
                    layer.borderRadius();
            int textCaretWidth = placeholderResolution.caretShown() ? layer.textCaretWidth() : 0;
            return text.equals(layer.text()) && borderRadius.equals(layer.borderRadius()) &&
                   textCaretWidth == layer.textCaretWidth() ? layer :
                    layer.builder().text(text).borderRadius(borderRadius)
                         .textCaretWidth(textCaretWidth).build();
        });
        return new IndicatorConfiguration(renderAsCursor, excludeFromCapture, layerByName);
    }

    public IndicatorConfiguration disableLayersWithoutShapes(
            Map<IndicatorPosition, Integer> pointCountByPosition) {
        Map<String, IndicatorLayerConfiguration> layerByName =
                new LinkedHashMap<>(this.layerByName);
        layerByName.replaceAll((layerName, layer) ->
                layer.enabled() && shapeCount(layer, pointCountByPosition) == 0 ?
                        layer.builder().enabled(false).build() : layer);
        return new IndicatorConfiguration(renderAsCursor, excludeFromCapture, layerByName);
    }

    private static int shapeCount(IndicatorLayerConfiguration layer,
                                  Map<IndicatorPosition, Integer> pointCountByPosition) {
        int pointCount = pointCountByPosition.getOrDefault(layer.position(), 1);
        if (layer.endPosition() == null)
            return pointCount;
        if (layer.endPosition().equals(layer.position()))
            return Math.max(pointCount - 1, 0);
        return pointCount * pointCountByPosition.getOrDefault(layer.endPosition(), 1);
    }

    public static class IndicatorConfigurationBuilder {

        private Boolean renderAsCursor;
        private Boolean excludeFromCapture;
        private final Map<String, IndicatorLayerConfigurationBuilder> layerByName =
                new LinkedHashMap<>();

        public IndicatorConfigurationBuilder renderAsCursor(boolean renderAsCursor) {
            this.renderAsCursor = renderAsCursor;
            return this;
        }

        public Boolean renderAsCursor() {
            return renderAsCursor;
        }

        public IndicatorConfigurationBuilder excludeFromCapture(boolean excludeFromCapture) {
            this.excludeFromCapture = excludeFromCapture;
            return this;
        }

        public Boolean excludeFromCapture() {
            return excludeFromCapture;
        }

        public Map<String, IndicatorLayerConfigurationBuilder> layerByName() {
            return layerByName;
        }

        public IndicatorLayerConfigurationBuilder layer(String name) {
            return layerByName.computeIfAbsent(name,
                    name_ -> new IndicatorLayerConfigurationBuilder());
        }

        public void extend(IndicatorConfigurationBuilder parent) {
            if (renderAsCursor == null) renderAsCursor = parent.renderAsCursor;
            if (excludeFromCapture == null) excludeFromCapture = parent.excludeFromCapture;
            for (Map.Entry<String, IndicatorLayerConfigurationBuilder> entry : parent.layerByName.entrySet())
                layer(entry.getKey()).extend(entry.getValue());
        }

        public IndicatorConfiguration build() {
            Map<String, IndicatorLayerConfiguration> builtLayerByName = new LinkedHashMap<>();
            for (Map.Entry<String, IndicatorLayerConfigurationBuilder> entry : layerByName.entrySet())
                builtLayerByName.put(entry.getKey(), entry.getValue().build());
            return new IndicatorConfiguration(renderAsCursor, excludeFromCapture,
                    builtLayerByName);
        }
    }
}
