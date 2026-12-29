package mousemaster.indicator;

import mousemaster.Mousemaster;
import mousemaster.animation.AnimationConfiguration;
import mousemaster.animation.AnimationOverlap;
import mousemaster.animation.AnimationPlayer;
import mousemaster.animation.AnimationPlayer.RunningTimeline;
import mousemaster.animation.Timeline;
import mousemaster.combo.ComboListener;
import mousemaster.combo.UnresolvedAliasComboPropertyValue;
import mousemaster.hint.HintManager;
import mousemaster.hint.HintRectangles;
import mousemaster.history.PositionHistory;
import mousemaster.history.PositionHistory.SavedPosition;
import mousemaster.indicator.IndicatorPosition.PointIndicatorPosition;
import mousemaster.indicator.IndicatorSnapshot.IndicatorLayerCopy;
import mousemaster.keyboard.Key;
import mousemaster.mode.Mode;
import mousemaster.mode.ModeListener;
import mousemaster.mode.ModePropertyMutator;
import mousemaster.mode.ModePropertyPath;
import mousemaster.ocr.RecognizedText.TextCharacter;
import mousemaster.ocr.RecognizedText.TextObject;
import mousemaster.platform.App;
import mousemaster.platform.Overlay;
import mousemaster.register.FieldText;
import mousemaster.screen.Area;
import mousemaster.screen.AreaCenter;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;
import mousemaster.style.BorderRadius;

import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.DoubleSupplier;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.stream.Collectors;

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
    private final IntSupplier multiplier;
    private final Supplier<Key> recordingKey;
    private final Supplier<Key> registerPlayKey;
    private final DoubleSupplier registerPlayPercent;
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
    private Map<Area, List<Rectangle>> rectanglesByArea = Map.of();
    private Map<Point, HintRectangles> hintRectanglesByPoint = Map.of();
    private double frameWait;
    private PlaceholderResolution placeholderResolution;
    private FieldText caretFieldText;
    private long caretChangeTime;

    public IndicatorManager(Overlay overlay, AnimationPlayer animationPlayer,
                            HintManager hintManager, Supplier<App> activeApp,
                            IntSupplier multiplier, Supplier<Key> recordingKey,
                            Supplier<Key> registerPlayKey,
                            DoubleSupplier registerPlayPercent) {
        this.overlay = overlay;
        this.animationPlayer = animationPlayer;
        animationConfigurationByName = animationPlayer.animationConfigurationByName();
        this.hintManager = hintManager;
        this.activeApp = activeApp;
        this.multiplier = multiplier;
        this.recordingKey = recordingKey;
        this.registerPlayKey = registerPlayKey;
        this.registerPlayPercent = registerPlayPercent;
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

    /** True when a shown layer has a property that an animation with an end changes. */
    public boolean finiteAnimationShowing() {
        if (drawnSnapshot == null)
            return false;
        long time = animationPlayer.updateTime();
        Map<IndicatorLayerCopyKey, IndicatorConfiguration> indicatorByCopyKey =
                drawnSnapshot.indicatorByCopyKey(time);
        for (Map.Entry<IndicatorLayerCopyKey, IndicatorLayerCopy> entry :
                drawnSnapshot.copyByKey().entrySet())
            if (finiteAnimationShowingOn(indicatorByCopyKey.get(entry.getKey()),
                    entry.getValue().runningTimelineByPropertyPath(), time))
                return true;
        return finiteAnimationShowingOn(drawnSnapshot.indicator(time),
                drawnSnapshot.runningTimelineByPropertyPath(), time);
    }

    private boolean finiteAnimationShowingOn(
            IndicatorConfiguration indicator,
            Map<ModePropertyPath, RunningTimeline> runningTimelineByPropertyPath, long time) {
        for (Map.Entry<ModePropertyPath, RunningTimeline> entry :
                runningTimelineByPropertyPath.entrySet()) {
            AnimationConfiguration animationConfiguration = animationConfigurationByName.get(
                    entry.getValue().timeline().animationName());
            List<String> fieldNames = entry.getKey().fieldNames();
            boolean shown = fieldNames.get(1).equals("layerByName") ?
                    indicator.layerByName().get(fieldNames.get(2)).enabled() :
                    indicator.enabled();
            if (shown && animationConfiguration.repeatCount() != null &&
                !animationConfiguration.ended(entry.getValue().elapsedTime(time)))
                return true;
        }
        return false;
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
            LayerAnchor layerAnchor = overlay.layerAnchor(pointsByPosition, rectanglesByArea,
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
                placeholderResolution, animationConfigurationByName,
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
                            hintManager.positionHistory(positionHistoryName, activeApp, null)
                                       .positions()));
                else if (position == IndicatorPosition.PointIndicatorPosition.ACTIVE_WINDOW_CENTER)
                    newPointsByPosition.put(position, List.of(
                            hintManager.areaCenterPoint(AreaCenter.ACTIVE_WINDOW_CENTER)));
                else if (position ==
                         IndicatorPosition.PointIndicatorPosition.LAST_OVERLAY_AREA_CENTER)
                    newPointsByPosition.put(position, List.of(
                            hintManager.areaCenterPoint(AreaCenter.LAST_OVERLAY_AREA_CENTER)));
        Map<Area, List<Rectangle>> newRectanglesByArea = new HashMap<>();
        for (IndicatorLayerConfiguration layer : enabledOrAnimatedLayerByName.values()) {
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
                            hintManager.positionHistory(positionHistoryName, activeApp, null);
                    for (SavedPosition savedPosition : positionHistory.savedPositions())
                        if (savedPosition.hintCell() != null)
                            newHintRectanglesByPoint.put(savedPosition.point(),
                                    hintManager.hintRectangles(savedPosition.hintCell()));
                }
            }
        }
        for (Map.Entry<String, IndicatorLayerConfiguration> entry : enabledOrAnimatedLayerByName
                .entrySet()) {
            IndicatorLayerConfiguration layer = entry.getValue();
            if (layer.follows() && !layer.followMouse() &&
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
        updateCopies(previousRunningTimelineByPropertyPath);
        FieldText fieldText = hintManager.fieldText();
        if (!Objects.equals(fieldText, caretFieldText)) {
            caretFieldText = fieldText;
            caretChangeTime = time;
        }
        placeholderResolution = placeholderResolution(indicator, time);
        return indicator.disableLayersWithoutShapes(pointCountByPosition(pointsByPosition))
                        .replacePlaceholders(placeholderResolution);
    }

    /** A keyframe value counts as a layer value: the indicator thread can draw it before the
     *  next update. */
    private PlaceholderResolution placeholderResolution(IndicatorConfiguration indicator,
                                                        long time) {
        List<String> texts = new ArrayList<>();
        boolean activeWindowCornerUsed = false;
        boolean textCaretUsed = false;
        for (IndicatorLayerConfiguration layer : indicator.layerByName().values()) {
            texts.add(layer.text());
            activeWindowCornerUsed |= layer.borderRadius().hasActiveWindowCorner();
            textCaretUsed |= layer.textCaretWidth() > 0;
        }
        for (Map.Entry<ModePropertyPath, RunningTimeline> entry :
                runningTimelineByPropertyPath.entrySet())
            for (Timeline.Keyframe keyframe : entry.getValue().timeline().keyframes())
                switch (keyframe.value()) {
                    case String text -> texts.add(text);
                    case BorderRadius borderRadius ->
                            activeWindowCornerUsed |= borderRadius.hasActiveWindowCorner();
                    case Integer textCaretWidth when entry.getKey().fieldNames().getLast()
                                                          .equals("textCaretWidth") ->
                            textCaretUsed |= textCaretWidth > 0;
                    default -> {
                    }
                }
        String joinedText = String.join("\n", texts);
        Map<String, String> textByPlaceholder = new HashMap<>();
        for (Map.Entry<String, TextObject> entry :
                IndicatorLayerConfiguration.textObjectByPlaceholder.entrySet())
            if (joinedText.contains(entry.getKey()))
                textByPlaceholder.put(entry.getKey(), targetText(entry.getValue()));
        if (joinedText.contains(IndicatorLayerConfiguration.multiplierPlaceholder))
            textByPlaceholder.put(IndicatorLayerConfiguration.multiplierPlaceholder,
                    multiplier.getAsInt() == 0 ? "" : String.valueOf(multiplier.getAsInt()));
        if (joinedText.contains(IndicatorLayerConfiguration.fieldTextPlaceholder))
            textByPlaceholder.put(IndicatorLayerConfiguration.fieldTextPlaceholder,
                    markedFieldText());
        if (joinedText.contains(IndicatorLayerConfiguration.fieldErrorPlaceholder)) {
            String fieldError = hintManager.fieldError();
            textByPlaceholder.put(IndicatorLayerConfiguration.fieldErrorPlaceholder,
                    fieldError == null ? "" : htmlText(fieldError));
        }
        if (joinedText.contains(IndicatorLayerConfiguration.matchIndexPlaceholder)) {
            int targetMatchIndex = hintManager.targetMatchIndex();
            textByPlaceholder.put(IndicatorLayerConfiguration.matchIndexPlaceholder,
                    targetMatchIndex == -1 ? "-" : String.valueOf(targetMatchIndex + 1));
        }
        if (joinedText.contains(IndicatorLayerConfiguration.matchCountPlaceholder))
            textByPlaceholder.put(IndicatorLayerConfiguration.matchCountPlaceholder,
                    String.valueOf(hintManager.matchCount()));
        if (joinedText.contains(IndicatorLayerConfiguration.rangeSizePlaceholder))
            textByPlaceholder.put(IndicatorLayerConfiguration.rangeSizePlaceholder,
                    hintManager.rangeSize());
        if (joinedText.contains(IndicatorLayerConfiguration.savedHintCountPlaceholder))
            textByPlaceholder.put(IndicatorLayerConfiguration.savedHintCountPlaceholder,
                    String.valueOf(hintManager.savedHintCount()));
        if (joinedText.contains(IndicatorLayerConfiguration.recordingKeyPlaceholder)) {
            Key key = recordingKey.get();
            textByPlaceholder.put(IndicatorLayerConfiguration.recordingKeyPlaceholder,
                    key == null ? "" : htmlText(key.name()));
        }
        if (joinedText.contains(IndicatorLayerConfiguration.playKeyPlaceholder)) {
            Key key = registerPlayKey.get();
            textByPlaceholder.put(IndicatorLayerConfiguration.playKeyPlaceholder,
                    key == null ? "" : htmlText(key.name()));
        }
        if (joinedText.contains(IndicatorLayerConfiguration.playPercentPlaceholder))
            textByPlaceholder.put(IndicatorLayerConfiguration.playPercentPlaceholder,
                    (int) (registerPlayPercent.getAsDouble() * 100) + "%");
        if (joinedText.contains(IndicatorLayerConfiguration.openedTextKeyPlaceholder)) {
            Key key = hintManager.openedTextKey();
            textByPlaceholder.put(IndicatorLayerConfiguration.openedTextKeyPlaceholder,
                    key == null ? "" : htmlText(key.name()));
        }
        Matcher registerPlaceholders =
                UnresolvedAliasComboPropertyValue.placeholderPattern.matcher(joinedText);
        while (registerPlaceholders.find())
            if (IndicatorLayerConfiguration.isRegisterPlaceholder(registerPlaceholders.group()))
                textByPlaceholder.put(registerPlaceholders.group(),
                        htmlText(hintManager.registerText(registerPlaceholders.group(2), null)));
        if (joinedText.contains(IndicatorLayerConfiguration.copiedTextPlaceholder))
            textByPlaceholder.put(IndicatorLayerConfiguration.copiedTextPlaceholder,
                    hintManager.copiedText().lines().map(IndicatorManager::htmlText)
                               .collect(Collectors.joining("&nbsp;")));
        return new PlaceholderResolution(textByPlaceholder,
                activeWindowCornerUsed ? overlay.activeWindowCornerRadius() : 0,
                textCaretUsed && caretShown(time));
    }

    /** As in a text field, the caret shows as soon as the field changes, then blinks. */
    private boolean caretShown(long time) {
        double flashTime = overlay.caretFlashTime().toNanos() / 1e9;
        return flashTime == 0 || (time - caretChangeTime) / 1e9 % flashTime < flashTime / 2;
    }

    private String targetText(TextObject textObject) {
        List<TextCharacter> objectCharacters = hintManager.targetObjectCharacters(textObject);
        if (objectCharacters.isEmpty())
            return "";
        Rectangle targetCharacterCell = HintManager.nearestCell(
                objectCharacters.stream().map(TextCharacter::cell).toList(),
                hintManager.target());
        StringBuilder text = new StringBuilder();
        int lineIndex = objectCharacters.getFirst().lineIndex();
        for (TextCharacter objectCharacter : objectCharacters) {
            if (objectCharacter.lineIndex() != lineIndex) {
                text.append("&nbsp;");
                lineIndex = objectCharacter.lineIndex();
            }
            String characterText = htmlText(objectCharacter.text());
            text.append(objectCharacter.cell().equals(targetCharacterCell) ?
                    "<span class=target>" + characterText + "</span>" : characterText);
        }
        return text.toString();
    }

    private String markedFieldText() {
        FieldText fieldText = hintManager.fieldText();
        if (fieldText == null)
            return "";
        String text = fieldText.text();
        String caretText = htmlText(hintManager.fieldCaretText());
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
                    caretText + IndicatorLayerConfiguration.caretStartTag + characterText +
                    "</span>" : characterText);
            if (endIndex == rangeEndIndex && rangeStartIndex != rangeEndIndex)
                markedText.append("</span>");
        }
        if (fieldText.caretIndex() == text.length())
            markedText.append(caretText + IndicatorLayerConfiguration.caretStartTag +
                              "&nbsp;</span>");
        return IndicatorLayerConfiguration.fieldStartTag + markedText + "</span>";
    }

    /** Qt removes a space at the end of a text, so a space is a no-break space. */
    private static String htmlText(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                   .replace(" ", "&nbsp;");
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
            return hintManager.areaRectanglesWithoutInsets(layer.area()).stream()
                              .map(Rectangle::center)
                              .toList();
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
