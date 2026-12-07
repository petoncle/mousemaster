package mousemaster;

import mousemaster.AnimationPlayer.RunningTimeline;
import mousemaster.IndicatorPosition.PointIndicatorPosition;
import mousemaster.RecognizedText.TextCharacter;
import mousemaster.RecognizedText.TextObject;
import mousemaster.platform.Overlay;

import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.IntSupplier;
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
    private final HintManager hintManager;
    private final Supplier<App> activeApp;
    private final IntSupplier multiplier;
    private Mode currentMode;
    private boolean drawPending;
    private IndicatorConfiguration resolvedIndicator;
    private IndicatorConfiguration drawnIndicator;
    private Map<ModePropertyPath, RunningTimeline> runningTimelineByPropertyPath = Map.of();
    private final Map<IndicatorLayerCopyKey, IndicatorLayerCopy> copyByKey =
            new LinkedHashMap<>();
    private final Map<String, IndicatorLayerConfiguration> anchoredLayerByName = new HashMap<>();
    private final Map<String, List<Point>> anchoredPointsByLayerName = new HashMap<>();
    private final Set<String> layerNamesToAnchor = new HashSet<>();
    private Map<IndicatorPosition, List<Point>> pointsByPosition = Map.of();
    private Map<Area, List<Rectangle>> rectanglesByArea = Map.of();
    private Map<Point, HintRectangles> hintRectanglesByPoint = Map.of();
    private double frameWait;
    private FieldText caretFieldText;
    private double caretAge;

    public IndicatorManager(Overlay overlay, AnimationPlayer animationPlayer,
                            HintManager hintManager, Supplier<App> activeApp,
                            IntSupplier multiplier) {
        this.overlay = overlay;
        this.animationPlayer = animationPlayer;
        this.hintManager = hintManager;
        this.activeApp = activeApp;
        this.multiplier = multiplier;
    }

    public boolean animating() {
        return !runningTimelineByPropertyPath.isEmpty() || !copyByKey.isEmpty();
    }

    public void update(double delta) {
        IndicatorConfiguration indicator = resolve(delta);
        frameWait -= delta;
        if (animating() && frameWait > 0)
            return;
        draw(indicator);
    }

    private void draw(IndicatorConfiguration indicator) {
        drawPending = false;
        drawnIndicator = indicator;
        frameWait = Mousemaster.FRAME_INTERVAL;
        if (!drawnIndicator.enabled() && copyByKey.isEmpty()) {
            overlay.hideIndicator();
            layerNamesToAnchor.clear();
            return;
        }
        Map<IndicatorLayerCopyKey, IndicatorConfiguration> indicatorByCopyKey =
                new LinkedHashMap<>();
        for (Map.Entry<IndicatorLayerCopyKey, IndicatorLayerCopy> entry : copyByKey.entrySet())
            indicatorByCopyKey.put(entry.getKey(), withTimelines(entry.getValue().indicator(),
                    entry.getValue().runningTimelineByPropertyPath()));
        overlay.setIndicator(drawnIndicator, indicatorByCopyKey, Set.copyOf(layerNamesToAnchor),
                pointsByPosition, rectanglesByArea, hintRectanglesByPoint,
                currentMode.hintMesh().z(), animating(),
                !animationPlayer.animate(currentMode, "hideCursor").hideCursor().enabled());
        for (Map.Entry<String, IndicatorLayerConfiguration> entry : drawnIndicator.layerByName()
                                                                                  .entrySet())
            if (layerNamesToAnchor.contains(entry.getKey()))
                anchoredPointsByLayerName.put(entry.getKey(), points(entry.getValue()));
        layerNamesToAnchor.clear();
    }

    /** The mode being left is resolved too: a state that lasts less than a frame is what
     *  current is taken from when a branch takes over from it. A hidden indicator keeps the
     *  last state it was shown in. */
    @Override
    public void modeChanged(Mode newMode) {
        if (currentMode != null)
            resolve(0);
        currentMode = newMode;
        drawPending = true;
    }

    /** Not in modeChanged: a mode that the combos replace at once is not drawn. */
    @Override
    public void combosRan() {
        if (drawPending)
            draw(resolve(0));
    }

    private IndicatorConfiguration resolve(double delta) {
        Map<ModePropertyPath, RunningTimeline> previousRunningTimelineByPropertyPath =
                runningTimelineByPropertyPath;
        updateTimelines();
        IndicatorConfiguration indicator = withTimelines(currentMode.indicator(),
                runningTimelineByPropertyPath);
        if (indicator.enabled())
            resolvedIndicator = indicator;
        Map<String, IndicatorLayerConfiguration> previousAnchoredLayerByName =
                Map.copyOf(anchoredLayerByName);
        anchoredLayerByName.clear();
        for (Map.Entry<String, IndicatorLayerConfiguration> entry : indicator.layerByName()
                                                                             .entrySet()) {
            IndicatorLayerConfiguration layer = entry.getValue();
            if (!layer.enabled() || layer.followMouse())
                continue;
            anchoredLayerByName.put(entry.getKey(), layer);
            IndicatorLayerConfiguration previousLayer =
                    previousAnchoredLayerByName.get(entry.getKey());
            if (previousLayer == null || !previousLayer.positions().equals(layer.positions()) ||
                previousLayer.positionAnchor() != layer.positionAnchor() ||
                previousLayer.endPositionAnchor() != layer.endPositionAnchor() ||
                !Objects.equals(previousLayer.area(), layer.area()))
                layerNamesToAnchor.add(entry.getKey());
        }
        Map<IndicatorPosition, List<Point>> newPointsByPosition = new HashMap<>();
        newPointsByPosition.put(IndicatorPosition.PointIndicatorPosition.TARGET,
                List.of(hintManager.target()));
        if (hintManager.lastSelectedHotspot() != null)
            newPointsByPosition.put(IndicatorPosition.PointIndicatorPosition.LAST_SELECTED_HINT,
                    List.of(hintManager.lastSelectedHotspot()));
        for (IndicatorLayerConfiguration layer : indicator.layerByName().values())
            for (IndicatorPosition position : layer.positions())
                if (layer.enabled() && position instanceof
                        IndicatorPosition.PositionHistoryIndicatorPosition(
                                String positionHistoryName))
                    newPointsByPosition.put(position, List.copyOf(
                            hintManager.positionHistory(positionHistoryName, activeApp)
                                       .positions()));
                else if (layer.enabled() &&
                         position == IndicatorPosition.PointIndicatorPosition.ACTIVE_WINDOW_CENTER)
                    newPointsByPosition.put(position, List.of(
                            hintManager.areaCenterPoint(AreaCenter.ACTIVE_WINDOW_CENTER)));
                else if (layer.enabled() &&
                         position == IndicatorPosition.PointIndicatorPosition.LAST_OVERLAY_AREA_CENTER)
                    newPointsByPosition.put(position, List.of(
                            hintManager.areaCenterPoint(AreaCenter.LAST_OVERLAY_AREA_CENTER)));
        Map<Area, List<Rectangle>> newRectanglesByArea = new HashMap<>();
        for (IndicatorLayerConfiguration layer : indicator.layerByName().values()) {
            if (!layer.enabled())
                continue;
            if (layer.area().size().source() != null)
                newRectanglesByArea.put(layer.area(),
                        hintManager.areaRectanglesWithoutInsets(layer.area()));
            if (layer.positions().stream().anyMatch(
                    IndicatorPosition.targetCellPositions::contains))
                newRectanglesByArea.put(Area.TARGET_CELL,
                        hintManager.areaRectanglesWithoutInsets(Area.TARGET_CELL));
            if (layer.positions().stream().anyMatch(
                    IndicatorPosition.activeWindowCornerPositions::contains))
                newRectanglesByArea.put(Area.ACTIVE_WINDOW,
                        hintManager.areaRectanglesWithoutInsets(Area.ACTIVE_WINDOW));
        }
        Map<Point, HintRectangles> newHintRectanglesByPoint = new HashMap<>();
        for (IndicatorLayerConfiguration layer : indicator.layerByName().values()) {
            if (!layer.enabled() || layer.positionAnchor() == PositionAnchor.POINT &&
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
        for (Map.Entry<String, IndicatorLayerConfiguration> entry : indicator.layerByName()
                                                                             .entrySet()) {
            IndicatorLayerConfiguration layer = entry.getValue();
            if (layer.enabled() && layer.follow() && !layer.followMouse() &&
                (layer.area().size().source() == null && layer.positions().stream().anyMatch(
                        position -> !newPointsByPosition.containsKey(position)) ||
                 layer.positions().stream().anyMatch(
                         position -> !Objects.equals(newPointsByPosition.get(position),
                                 pointsByPosition.get(position))) ||
                 layer.area().size().source() != null &&
                 !Objects.equals(newRectanglesByArea.get(layer.area()),
                         rectanglesByArea.get(layer.area())) ||
                 (layer.positionAnchor() != PositionAnchor.POINT ||
                  layer.endPositionAnchor() != PositionAnchor.POINT) &&
                 !newHintRectanglesByPoint.equals(hintRectanglesByPoint)))
                layerNamesToAnchor.add(entry.getKey());
        }
        pointsByPosition = newPointsByPosition;
        rectanglesByArea = newRectanglesByArea;
        hintRectanglesByPoint = newHintRectanglesByPoint;
        updateCopies(delta, previousRunningTimelineByPropertyPath);
        updateCaretAge(delta);
        Map<String, IndicatorLayerConfiguration> layerByName =
                new LinkedHashMap<>(indicator.layerByName());
        layerByName.replaceAll((layerName, layer) -> {
            if (layer.enabled() && shapeCount(layer) == 0)
                return layer.builder().enabled(false).build();
            String text = layer.text();
            for (Map.Entry<String, TextObject> entry :
                    IndicatorLayerConfiguration.textObjectByPlaceholder.entrySet())
                if (text.contains(entry.getKey()))
                    text = text.replace(entry.getKey(), targetText(entry.getValue()));
            if (text.contains(IndicatorLayerConfiguration.multiplierPlaceholder))
                text = text.replace(IndicatorLayerConfiguration.multiplierPlaceholder,
                        multiplier.getAsInt() == 0 ? "" : String.valueOf(multiplier.getAsInt()));
            if (text.contains(IndicatorLayerConfiguration.fieldTextPlaceholder))
                text = text.replace(IndicatorLayerConfiguration.fieldTextPlaceholder,
                        markedFieldText());
            if (text.contains(IndicatorLayerConfiguration.matchIndexPlaceholder)) {
                int targetMatchIndex = hintManager.targetMatchIndex();
                text = text.replace(IndicatorLayerConfiguration.matchIndexPlaceholder,
                        targetMatchIndex == -1 ? "-" : String.valueOf(targetMatchIndex + 1));
            }
            if (text.contains(IndicatorLayerConfiguration.matchCountPlaceholder))
                text = text.replace(IndicatorLayerConfiguration.matchCountPlaceholder,
                        String.valueOf(hintManager.matchCount()));
            if (text.contains(IndicatorLayerConfiguration.copiedCharacterCountPlaceholder))
                text = text.replace(IndicatorLayerConfiguration.copiedCharacterCountPlaceholder,
                        String.valueOf(hintManager.copiedCharacterCount()));
            if (text.contains(IndicatorLayerConfiguration.copiedLineCountPlaceholder))
                text = text.replace(IndicatorLayerConfiguration.copiedLineCountPlaceholder,
                        String.valueOf(hintManager.copiedLineCount()));
            BorderRadius borderRadius =
                    layer.enabled() && layer.borderRadius().hasActiveWindowCorner() ?
                            layer.borderRadius().withActiveWindowLength(
                                    overlay.activeWindowCornerRadius()) :
                            layer.borderRadius();
            int textCaretWidth = layer.textCaretWidth() > 0 && caretShown() ?
                    layer.textCaretWidth() : 0;
            return text.equals(layer.text()) && borderRadius.equals(layer.borderRadius()) &&
                   textCaretWidth == layer.textCaretWidth() ? layer :
                    layer.builder().text(text).borderRadius(borderRadius)
                         .textCaretWidth(textCaretWidth).build();
        });
        return new IndicatorConfiguration(indicator.renderAsCursor(),
                indicator.excludeFromCapture(), layerByName);
    }

    private void updateCaretAge(double delta) {
        FieldText fieldText = hintManager.fieldText();
        caretAge = Objects.equals(fieldText, caretFieldText) ? caretAge + delta : 0;
        caretFieldText = fieldText;
    }

    /** As in a text field, the caret shows as soon as the field changes, then blinks. */
    private boolean caretShown() {
        double flashTime = overlay.caretFlashTime().toNanos() / 1e9;
        return flashTime == 0 || caretAge % flashTime < flashTime / 2;
    }

    private String targetText(TextObject textObject) {
        List<TextCharacter> objectCharacters = hintManager.targetObjectCharacters(textObject);
        if (objectCharacters.isEmpty())
            return "";
        Rectangle targetCharacterRectangle = HintManager.nearestCell(
                objectCharacters.stream().map(TextCharacter::rectangle).toList(),
                hintManager.target());
        StringBuilder text = new StringBuilder();
        int lineIndex = objectCharacters.getFirst().lineIndex();
        for (TextCharacter objectCharacter : objectCharacters) {
            if (objectCharacter.lineIndex() != lineIndex) {
                text.append("&nbsp;");
                lineIndex = objectCharacter.lineIndex();
            }
            String characterText = htmlText(objectCharacter.text());
            text.append(objectCharacter.rectangle().equals(targetCharacterRectangle) ?
                    "<span class=target>" + characterText + "</span>" : characterText);
        }
        return text.toString();
    }

    private String markedFieldText() {
        FieldText fieldText = hintManager.fieldText();
        if (fieldText == null)
            return "";
        String text = fieldText.text();
        int rangeStartIndex = Math.min(fieldText.caretIndex(), fieldText.rangeOtherEndIndex());
        int rangeEndIndex = Math.max(fieldText.caretIndex(), fieldText.rangeOtherEndIndex());
        BreakIterator characterBreaks = BreakIterator.getCharacterInstance();
        characterBreaks.setText(text);
        StringBuilder markedText = new StringBuilder();
        for (int startIndex = characterBreaks.first(), endIndex = characterBreaks.next();
             endIndex != BreakIterator.DONE;
             startIndex = endIndex, endIndex = characterBreaks.next()) {
            if (startIndex == rangeStartIndex && rangeStartIndex != rangeEndIndex)
                markedText.append("<span class=range>");
            String characterText = htmlText(text.substring(startIndex, endIndex));
            markedText.append(startIndex == fieldText.caretIndex() ?
                    IndicatorLayerConfiguration.caretStartTag + characterText + "</span>" :
                    characterText);
            if (endIndex == rangeEndIndex && rangeStartIndex != rangeEndIndex)
                markedText.append("</span>");
        }
        if (fieldText.caretIndex() == text.length())
            markedText.append(IndicatorLayerConfiguration.caretStartTag + "&nbsp;</span>");
        return IndicatorLayerConfiguration.fieldStartTag + markedText + "</span>";
    }

    /** Qt removes a space at the end of a text, so a space is a no-break space. */
    private static String htmlText(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                   .replace(" ", "&nbsp;");
    }

    private int shapeCount(IndicatorLayerConfiguration layer) {
        int pointCount = pointCount(layer.position());
        if (layer.endPosition() == null)
            return pointCount;
        if (layer.endPosition().equals(layer.position()))
            return Math.max(pointCount - 1, 0);
        return pointCount * pointCount(layer.endPosition());
    }

    private int pointCount(IndicatorPosition position) {
        List<Point> points = pointsByPosition.get(position);
        return points == null ? 1 : points.size();
    }

    private List<Point> points(IndicatorLayerConfiguration layer) {
        if (layer.area().size().source() != null)
            return hintManager.areaRectanglesWithoutInsets(layer.area()).stream()
                              .map(Rectangle::center)
                              .toList();
        List<Point> points = new ArrayList<>();
        for (IndicatorPosition position : layer.positions())
            points.addAll(pointsByPosition.getOrDefault(position, List.of(
                    hintManager.areaCenterPoint(activeScreenPositions.contains(position) ?
                            AreaCenter.ACTIVE_SCREEN_CENTER : AreaCenter.MOUSE))));
        return points;
    }

    private record IndicatorLayerCopy(
            IndicatorConfiguration indicator,
            Map<ModePropertyPath, RunningTimeline> runningTimelineByPropertyPath) {
    }

    private void updateCopies(
            double delta,
            Map<ModePropertyPath, RunningTimeline> previousRunningTimelineByPropertyPath) {
        Map<String, IndicatorLayerCopy> copyByLayerName = new LinkedHashMap<>();
        for (Map.Entry<ModePropertyPath, RunningTimeline> entry :
                previousRunningTimelineByPropertyPath.entrySet()) {
            ModePropertyPath propertyPath = entry.getKey();
            String animationName = entry.getValue().timeline().animationName();
            AnimationOverlap overlap = animationPlayer.overlap(animationName);
            if (!propertyPath.fieldNames().get(1).equals("layerByName") ||
                overlap == AnimationOverlap.NOWHERE ||
                animationPlayer.elapsed(animationName) >= entry.getValue().elapsed())
                continue;
            String layerName = propertyPath.fieldNames().get(2);
            if (overlap == AnimationOverlap.ELSEWHERE &&
                points(drawnIndicator.layerByName().get(layerName))
                        .equals(anchoredPointsByLayerName.get(layerName)))
                continue;
            IndicatorLayerCopy copy = copyByLayerName.computeIfAbsent(layerName,
                    layerName_ -> new IndicatorLayerCopy(new IndicatorConfiguration(
                            drawnIndicator.renderAsCursor(), drawnIndicator.excludeFromCapture(),
                            Map.of(layerName, drawnIndicator.layerByName().get(layerName))),
                            new HashMap<>()));
            copy.runningTimelineByPropertyPath().put(propertyPath, entry.getValue());
        }
        for (Map.Entry<String, IndicatorLayerCopy> entry : copyByLayerName.entrySet()) {
            int index = 0;
            while (copyByKey.containsKey(new IndicatorLayerCopyKey(entry.getKey(), index)))
                index++;
            copyByKey.put(new IndicatorLayerCopyKey(entry.getKey(), index), entry.getValue());
            layerNamesToAnchor.add(entry.getKey());
        }
        copyByKey.values().removeIf(this::ended);
        for (IndicatorLayerCopy copy : copyByKey.values())
            copy.runningTimelineByPropertyPath().replaceAll((propertyPath, runningTimeline) ->
                    new RunningTimeline(runningTimeline.timeline(),
                            runningTimeline.elapsed() + delta, runningTimeline.current()));
        if (copyByKey.values().stream().anyMatch(this::ended))
            frameWait = 0;
    }

    private boolean ended(IndicatorLayerCopy copy) {
        return copy.runningTimelineByPropertyPath().values().stream()
                   .allMatch(runningTimeline -> animationPlayer.ended(
                           runningTimeline.timeline().animationName(), runningTimeline.elapsed()));
    }

    private void updateTimelines() {
        Map<ModePropertyPath, RunningTimeline> newRunningTimelineByPropertyPath = new HashMap<>();
        for (Map.Entry<ModePropertyPath, Timeline> entry : currentMode.timelineByPropertyPath()
                                                                     .entrySet()) {
            ModePropertyPath propertyPath = entry.getKey();
            Timeline timeline = entry.getValue();
            if (!propertyPath.fieldNames().getFirst().equals("indicator"))
                continue;
            RunningTimeline runningTimeline = animationPlayer.runOn(
                    runningTimelineByPropertyPath.get(propertyPath), timeline);
            if (runningTimeline != null) {
                newRunningTimelineByPropertyPath.put(propertyPath, runningTimeline);
                if (animationPlayer.ended(timeline.animationName(), runningTimeline.elapsed()))
                    frameWait = 0;
                continue;
            }
            Object current = ModePropertyMutator.getModeProperty(resolvedIndicator,
                    indicatorFieldNames(propertyPath));
            newRunningTimelineByPropertyPath.put(propertyPath, new RunningTimeline(timeline,
                    animationPlayer.elapsed(timeline.animationName()), current == null ?
                    ModePropertyMutator.getModeProperty(currentMode.indicator(),
                            indicatorFieldNames(propertyPath)) : current));
            frameWait = 0;
            if (propertyPath.fieldNames().get(1).equals("layerByName"))
                layerNamesToAnchor.add(propertyPath.fieldNames().get(2));
        }
        runningTimelineByPropertyPath = newRunningTimelineByPropertyPath;
    }

    private IndicatorConfiguration withTimelines(
            IndicatorConfiguration indicator,
            Map<ModePropertyPath, RunningTimeline> runningTimelineByPropertyPath) {
        Map<String, IndicatorLayerConfiguration> layerByName =
                new LinkedHashMap<>(indicator.layerByName());
        for (Map.Entry<ModePropertyPath, RunningTimeline> entry :
                runningTimelineByPropertyPath.entrySet()) {
            ModePropertyPath propertyPath = entry.getKey();
            Timeline timeline = entry.getValue().timeline();
            List<String> fieldNames = indicatorFieldNames(propertyPath);
            Object value = timeline.valueAt(animationPlayer.progress(timeline.animationName(),
                            entry.getValue().elapsed()),
                    animationPlayer.duration(timeline.animationName()),
                    entry.getValue().current());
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

    private static List<String> indicatorFieldNames(ModePropertyPath propertyPath) {
        return propertyPath.fieldNames().subList(1, propertyPath.fieldNames().size());
    }

    @Override
    public void modeTimedOut() {
        // Ignored.
    }
}
