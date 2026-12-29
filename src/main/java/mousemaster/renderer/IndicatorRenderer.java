package mousemaster.renderer;

import io.qt.core.*;
import io.qt.gui.*;
import mousemaster.hint.HintRectangles;
import mousemaster.indicator.IndicatorConfiguration;
import mousemaster.indicator.IndicatorLayerConfiguration;
import mousemaster.indicator.IndicatorLayerCopyKey;
import mousemaster.indicator.IndicatorPosition;
import mousemaster.indicator.IndicatorPosition.PointIndicatorPosition;
import mousemaster.indicator.IndicatorShape;
import mousemaster.indicator.IndicatorStroke;
import mousemaster.indicator.LayerAnchor;
import mousemaster.indicator.PositionAnchor;
import mousemaster.indicator.StrokeAnchor;
import mousemaster.indicator.TextEllipsis;
import mousemaster.qt.QtColorUtil;
import mousemaster.qt.QtHintFont;
import mousemaster.qt.Shadows;
import mousemaster.screen.Area;
import mousemaster.screen.AreaSize;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;
import mousemaster.screen.RectangleEdge;
import mousemaster.screen.Screen;
import mousemaster.screen.ScreenManager;
import mousemaster.style.Color;
import mousemaster.style.Color.LastSelectedHintColors;
import mousemaster.style.FontVerticalAlignment;
import mousemaster.style.FontWeight;
import mousemaster.style.GradientColor;
import mousemaster.style.GradientColor.GradientSpan;
import mousemaster.style.GradientColor.GradientStep;
import mousemaster.style.Shadow;
import mousemaster.zoom.Zoom;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.IntFunction;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cross-platform Qt rendering of the mouse indicator: paints the layers and their shadows into
 * images, and computes where and how big to draw each layer.
 * The platform overlay draws the images it renders in its own windows, and supplies the
 * cursor, screen and zoom.
 */
public final class IndicatorRenderer {

    private Rectangle layersArea;
    private final List<DrawnLayer> drawnLayers = new ArrayList<>();
    private final List<ShadowCast> shadowCasts = new ArrayList<>();
    private Rectangle shadowSourceArea;
    private List<PositionedLayer> currentLayers;
    private Rectangle gradientArea;
    private final Map<TextKey, QPainterPath> outlineByText = new HashMap<>();
    private final Map<TextKey, QTextDocument> documentByText = new HashMap<>();
    private final Map<TextKey, Double> documentTopByText = new HashMap<>();
    private final Map<FontKey, Double> capHeightByFont = new HashMap<>();
    private int fieldKeptStart;
    private QImage windowImage;
    private WindowImageKey windowImageKey;
    /** Constructing a QtJambi object costs ~10us and a layer over the matches of a scan draws a
     *  shape per match: the shapes share these, and QPainter copies what it is given. */
    private final QPainterPath sharedShapePath = new QPainterPath();
    private final QPainterPath sharedEdgesPath = new QPainterPath();
    private final QPen sharedStrokePen = new QPen();

    private DrawnLayer drawnLayer(int index) {
        if (index == drawnLayers.size())
            drawnLayers.add(new DrawnLayer());
        return drawnLayers.get(index);
    }

    private static List<String> enabledLayerNames(IndicatorConfiguration indicator) {
        List<String> layerNames = new ArrayList<>();
        for (Map.Entry<String, IndicatorLayerConfiguration> entry : indicator.layerByName()
                                                                             .entrySet())
            if (entry.getValue().enabled())
                layerNames.add(entry.getKey());
        layerNames.sort(Comparator.comparingInt(
                layerName -> indicator.layerByName().get(layerName).z()));
        return layerNames;
    }

    private static List<IndicatorLayerConfiguration> enabledLayers(
            IndicatorConfiguration indicator) {
        List<IndicatorLayerConfiguration> layers = new ArrayList<>();
        for (String layerName : enabledLayerNames(indicator))
            layers.add(indicator.layerByName().get(layerName));
        return layers;
    }

    public static List<IndicatorConfiguration> anchoredLayers(
            IndicatorConfiguration indicator, List<IndicatorConfiguration> drawnIndicators,
            Map<String, LayerAnchor> layerAnchorByLayerName,
            Map<String, LayerAnchor> drawnLayerAnchorByLayerName) {
        List<Map<String, IndicatorLayerConfiguration>> layerByNames = new ArrayList<>();
        boolean previousLayerChanged = false;
        IndicatorConfiguration previousDrawnIndicator = null;
        for (String layerName : enabledLayerNames(indicator)) {
            IndicatorLayerConfiguration layer = indicator.layerByName().get(layerName);
            if (layer.followMouse())
                continue;
            IndicatorConfiguration drawnIndicator =
                    drawnIndicators.stream()
                                     .filter(current -> current.layerByName()
                                                               .containsKey(layerName))
                                     .findFirst()
                                     .orElse(null);
            boolean layerChanged =
                    !Objects.equals(layerAnchorByLayerName.get(layerName),
                            drawnLayerAnchorByLayerName.get(layerName)) ||
                    drawnIndicator == null ||
                    !layer.equals(drawnIndicator.layerByName().get(layerName));
            // A new window where changed and unchanged layers meet keeps the z order. Layers
            // of different windows never share one, so that a window that split stays split.
            if (layerByNames.isEmpty() || layerChanged != previousLayerChanged ||
                drawnIndicator != previousDrawnIndicator)
                layerByNames.add(new LinkedHashMap<>());
            layerByNames.getLast().put(layerName, layer);
            previousLayerChanged = layerChanged;
            previousDrawnIndicator = drawnIndicator;
        }
        return layerByNames.stream()
                           .map(layerByName -> new IndicatorConfiguration(
                                   indicator.renderAsCursor(), indicator.excludeFromCapture(),
                                   layerByName))
                           .toList();
    }

    /** The layers the cursor image can draw: centered on the cursor, and not moved near a
     *  screen edge. */
    public static IndicatorConfiguration cursorLayers(IndicatorConfiguration indicator) {
        Map<String, IndicatorLayerConfiguration> layerByName = new LinkedHashMap<>();
        for (Map.Entry<String, IndicatorLayerConfiguration> entry : indicator.layerByName()
                                                                             .entrySet())
            if (entry.getValue().followMouse() &&
                entry.getValue().position() == PointIndicatorPosition.MOUSE &&
                entry.getValue().endPosition() == null && entry.getValue().text().isEmpty())
                layerByName.put(entry.getKey(), entry.getValue());
        return new IndicatorConfiguration(indicator.renderAsCursor(),
                indicator.excludeFromCapture(), layerByName);
    }

    public record WindowLayerGroup(boolean belowOverlay, boolean followMouse, int windowIndex,
                                   List<IndicatorLayerCopyKey> copyKeys,
                                   List<IndicatorConfiguration> indicators) {

        public Set<WindowLayer> windowLayers() {
            Set<WindowLayer> windowLayers = new HashSet<>();
            for (IndicatorLayerCopyKey copyKey : copyKeys)
                windowLayers.add(new WindowLayer(copyKey.layerName(), copyKey));
            for (IndicatorConfiguration indicator : indicators)
                for (String layerName : indicator.layerByName().keySet())
                    windowLayers.add(new WindowLayer(layerName, null));
            return windowLayers;
        }

    }

    private record OrderedLayer(String layerName, IndicatorLayerCopyKey copyKey, int z,
                                boolean followMouse) {
    }

    /** A layer or a copy of it, which a window draws: the copy key is null for a layer. */
    public record WindowLayer(String layerName, IndicatorLayerCopyKey copyKey) {
    }

    public static List<WindowLayerGroup> windowLayerGroups(
            IndicatorConfiguration indicator,
            Map<IndicatorLayerCopyKey, IndicatorConfiguration> indicatorByCopyKey,
            List<WindowLayerGroup> drawnWindowLayerGroups,
            Map<String, LayerAnchor> layerAnchorByLayerName,
            Map<String, LayerAnchor> drawnLayerAnchorByLayerName, int overlayZ) {
        List<OrderedLayer> layers = new ArrayList<>();
        for (String layerName : enabledLayerNames(indicator)) {
            IndicatorLayerConfiguration layer = indicator.layerByName().get(layerName);
            layers.add(new OrderedLayer(layerName, null, layer.z(), layer.followMouse()));
        }
        for (Map.Entry<IndicatorLayerCopyKey, IndicatorConfiguration> entry :
                indicatorByCopyKey.entrySet())
            if (entry.getValue().enabled())
                layers.add(new OrderedLayer(entry.getKey().layerName(), entry.getKey(),
                        entry.getValue().layerByName().get(entry.getKey().layerName()).z(),
                        false));
        layers.sort(Comparator.comparingInt(OrderedLayer::z)
                              .thenComparing(layer -> layer.copyKey() == null)
                              .thenComparing(layer -> !layer.followMouse()));
        List<IndicatorConfiguration> drawnIndicators = drawnWindowLayerGroups.stream()
                .flatMap(windowLayerGroup -> windowLayerGroup.indicators().stream())
                .toList();
        List<List<OrderedLayer>> layersByGroupIndex = new ArrayList<>();
        int windowStart = 0;
        for (int index = 1; index <= layers.size(); index++) {
            if (index < layers.size() &&
                (layers.get(index).z() < overlayZ) == (layers.get(windowStart).z() < overlayZ) &&
                layers.get(index).followMouse() == layers.get(windowStart).followMouse() &&
                (layers.get(index).copyKey() == null || layers.get(index - 1).copyKey() != null))
                continue;
            layersByGroupIndex.add(layers.subList(windowStart, index));
            windowStart = index;
        }
        Map<Integer, Integer> windowIndexByGroupIndex =
                windowIndexByGroupIndex(layersByGroupIndex, drawnWindowLayerGroups);
        List<WindowLayerGroup> windowLayerGroups = new ArrayList<>();
        for (int groupIndex = 0; groupIndex < layersByGroupIndex.size(); groupIndex++) {
            List<OrderedLayer> groupLayers = layersByGroupIndex.get(groupIndex);
            List<IndicatorLayerCopyKey> copyKeys = new ArrayList<>();
            Map<String, IndicatorLayerConfiguration> layerByName = new LinkedHashMap<>();
            for (OrderedLayer layer : groupLayers) {
                if (layer.copyKey() != null)
                    copyKeys.add(layer.copyKey());
                else
                    layerByName.put(layer.layerName(),
                            indicator.layerByName().get(layer.layerName()));
            }
            IndicatorConfiguration windowIndicator = new IndicatorConfiguration(
                    indicator.renderAsCursor(), indicator.excludeFromCapture(), layerByName);
            boolean followMouse = groupLayers.getFirst().followMouse();
            windowLayerGroups.add(new WindowLayerGroup(groupLayers.getFirst().z() < overlayZ,
                    followMouse, windowIndexByGroupIndex.get(groupIndex), copyKeys,
                    followMouse ? List.of(windowIndicator) :
                            anchoredLayers(windowIndicator, drawnIndicators,
                                    layerAnchorByLayerName,
                                    drawnLayerAnchorByLayerName)));
        }
        return windowLayerGroups;
    }

    private static Map<Integer, Integer> windowIndexByGroupIndex(
            List<List<OrderedLayer>> layersByGroupIndex,
            List<WindowLayerGroup> drawnWindowLayerGroups) {
        Map<Integer, Integer> windowIndexByGroupIndex = new HashMap<>();
        SortedMap<Integer, List<WindowLayer>> anchoredWindowLayersByGroupIndex = new TreeMap<>();
        int followingWindowIndex = 0;
        for (int groupIndex = 0; groupIndex < layersByGroupIndex.size(); groupIndex++) {
            List<OrderedLayer> groupLayers = layersByGroupIndex.get(groupIndex);
            if (groupLayers.getFirst().followMouse())
                windowIndexByGroupIndex.put(groupIndex, followingWindowIndex++);
            else
                anchoredWindowLayersByGroupIndex.put(groupIndex, groupLayers.stream()
                        .map(layer -> new WindowLayer(layer.layerName(), layer.copyKey()))
                        .toList());
        }
        Map<Integer, Set<WindowLayer>> drawnWindowLayersByWindowIndex = new HashMap<>();
        for (WindowLayerGroup drawnWindowLayerGroup : drawnWindowLayerGroups)
            if (!drawnWindowLayerGroup.followMouse())
                drawnWindowLayersByWindowIndex.put(drawnWindowLayerGroup.windowIndex(),
                        drawnWindowLayerGroup.windowLayers());
        windowIndexByGroupIndex.putAll(
                windowIndexes(anchoredWindowLayersByGroupIndex, drawnWindowLayersByWindowIndex));
        return windowIndexByGroupIndex;
    }

    /** How many layers at index the window at windowIndex drew last. */
    private record DrawnLayerCount(int index, int windowIndex, long count) {
    }

    /** The window index of each index of windowLayersByIndex. */
    public static Map<Integer, Integer> windowIndexes(
            SortedMap<Integer, List<WindowLayer>> windowLayersByIndex,
            Map<Integer, Set<WindowLayer>> drawnWindowLayersByWindowIndex) {
        List<DrawnLayerCount> drawnLayerCounts = new ArrayList<>();
        for (Map.Entry<Integer, List<WindowLayer>> entry : windowLayersByIndex.entrySet())
            for (Map.Entry<Integer, Set<WindowLayer>> drawnEntry :
                    drawnWindowLayersByWindowIndex.entrySet()) {
                long count = entry.getValue().stream()
                                  .filter(drawnEntry.getValue()::contains)
                                  .count();
                if (count != 0)
                    drawnLayerCounts.add(
                            new DrawnLayerCount(entry.getKey(), drawnEntry.getKey(), count));
            }
        // The fewer layers move to another window, the less is drawn again.
        drawnLayerCounts.sort(Comparator.comparingLong(DrawnLayerCount::count)
                                        .reversed()
                                        .thenComparingInt(DrawnLayerCount::index)
                                        .thenComparingInt(DrawnLayerCount::windowIndex));
        Map<Integer, Integer> windowIndexByIndex = new HashMap<>();
        Set<Integer> takenWindowIndexes = new HashSet<>();
        for (DrawnLayerCount drawnLayerCount : drawnLayerCounts)
            if (!windowIndexByIndex.containsKey(drawnLayerCount.index()) &&
                takenWindowIndexes.add(drawnLayerCount.windowIndex()))
                windowIndexByIndex.put(drawnLayerCount.index(), drawnLayerCount.windowIndex());
        int freeWindowIndex = 0;
        for (int index : windowLayersByIndex.keySet()) {
            if (windowIndexByIndex.containsKey(index))
                continue;
            while (!takenWindowIndexes.add(freeWindowIndex))
                freeWindowIndex++;
            windowIndexByIndex.put(index, freeWindowIndex);
        }
        return windowIndexByIndex;
    }

    public static Map<Set<String>, IndicatorRenderer> anchoredRendererByLayerNames(
            List<WindowLayerGroup> windowLayerGroups,
            Map<Set<String>, IndicatorRenderer> currentRendererByLayerNames) {
        List<Set<String>> indicatorLayerNames =
                windowLayerGroups.stream()
                                 .filter(windowLayerGroup -> !windowLayerGroup.followMouse())
                                 .flatMap(windowLayerGroup -> windowLayerGroup.indicators()
                                                                              .stream())
                                 .map(indicator -> indicator.layerByName().keySet())
                                 .toList();
        Map<Set<String>, IndicatorRenderer> rendererByLayerNames =
                new HashMap<>(currentRendererByLayerNames);
        List<Set<String>> freeRendererLayerNames =
                new ArrayList<>(currentRendererByLayerNames.keySet());
        freeRendererLayerNames.removeAll(indicatorLayerNames);
        // A renderer keeps its image only when it draws the same layers again.
        for (Set<String> layerNames : indicatorLayerNames)
            if (!rendererByLayerNames.containsKey(layerNames))
                rendererByLayerNames.put(layerNames, freeRendererLayerNames.isEmpty() ?
                        new IndicatorRenderer() :
                        rendererByLayerNames.remove(freeRendererLayerNames.removeLast()));
        return rendererByLayerNames;
    }

    private String hex(GradientColor color, Point gradientPoint) {
        return sweep(color) == null && color.gradient() ?
                Color.hexColor(color.rgbAt(gradientArea, gradientPoint.x(), gradientPoint.y())) :
                color.hexColor();
    }

    private Point gradientPoint(PositionedLayer positionedLayer) {
        LayerSize layerSizeWithStroke =
                layerSizeWithStroke(positionedLayer.layer(), positionedLayer.scale());
        return new Point(positionedLayer.topLeft().x() + layerSizeWithStroke.width() / 2.0,
                positionedLayer.topLeft().y() + layerSizeWithStroke.height() / 2.0);
    }

    /** The sweep is cached per extent, and a screen wide ramp shifted by less than this is
     *  not a different one. */
    private static final int sweepGrid = 64;

    private static int snapped(double coordinate) {
        return (int) Math.round(coordinate / sweepGrid) * sweepGrid;
    }

    private static GradientColor sweep(GradientColor color) {
        return color.gradient() && (color.step() == GradientStep.PIXEL ||
                                    color.span() == GradientSpan.BOX) ? color : null;
    }

    /** The screen a sweep runs over, relative to the layer the brush spans. */
    private Rectangle sweepArea(Point topLeft) {
        return new Rectangle(snapped(gradientArea.x() - topLeft.x()),
                snapped(gradientArea.y() - topLeft.y()), gradientArea.width(),
                gradientArea.height());
    }

    private static QBrush brush(QColor color, GradientColor sweep, Rectangle sweepArea) {
        if (sweep == null)
            return QtColorUtil.qBrush(color);
        if (sweep.span() == GradientSpan.BOX)
            return QtColorUtil.qBrush(sweep, color.alphaF());
        return QtColorUtil.qBrush(sweep, color.alphaF(),
                sweep.direction().start(sweepArea), sweep.direction().end(sweepArea));
    }

    /** A box gradient of a stroke spans the whole shape, also on a part of its outline. */
    private static QBrush shapeBoxBrush(QPainterPath shape, QColor color, GradientColor sweep) {
        QRectF bounds = shape.boundingRect();
        QBrush brush = QtColorUtil.qBrush(sweep, color.alphaF(),
                new Rectangle((int) Math.round(bounds.x()), (int) Math.round(bounds.y()),
                        (int) Math.round(bounds.width()), (int) Math.round(bounds.height())));
        bounds.dispose();
        return brush;
    }

    private double layerSize(IndicatorLayerConfiguration layer, double screenScale) {
        if (layer.shape() != IndicatorShape.TEXT &&
            (layer.text().isEmpty() || layer.area().size().source() != null ||
             layer.endPosition() != null))
            return layer.size() * screenScale;
        QRectF bounds = textBox(layer, screenScale);
        double layerSize = 2 * Math.max(
                Math.max(-bounds.left(), bounds.right()),
                Math.max(-bounds.top(), bounds.bottom()));
        bounds.dispose();
        return layerSize;
    }

    private record TextKey(String text, String fontName, double fontSize, FontWeight fontWeight,
                           FontVerticalAlignment fontVerticalAlignment,
                           String textStyleSheet, double minWidth, Double maxWidth,
                           Double layerWidth,
                           TextEllipsis textEllipsis, String textEllipsisText, double scale) {
    }

    private record FontKey(String fontName, double fontSize, FontWeight fontWeight,
                           double scale) {
    }

    /** The layers are placed in the image, so that the image holds while they move together,
     *  or on the screen when a color depends on where they are. */
    private record WindowImageKey(List<PositionedLayer> layers,
                                  LastSelectedHintColors lastSelectedHintColors,
                                  Rectangle gradientArea) {
    }

    private static TextKey textKey(IndicatorLayerConfiguration layer, double scale) {
        Double layerWidth = layer.endPosition() == null && layer.area().size().source() == null ?
                null : layer.size() * Math.min(1, layer.aspectRatio());
        Double maxWidth = layer.textMaxWidth() == null ||
                          layerWidth != null && layerWidth < layer.textMaxWidth() ?
                layerWidth : layer.textMaxWidth();
        return new TextKey(layer.text(), layer.fontName(), layer.fontSize(), layer.fontWeight(),
                layer.fontVerticalAlignment(), layer.textStyleSheet(), layer.textMinWidth(),
                maxWidth, layerWidth,
                layer.textEllipsis(), layer.textEllipsisText(), scale);
    }

    private boolean drawn(TextKey key) {
        for (PositionedLayer positionedLayer : currentLayers)
            if (key.equals(textKey(positionedLayer.layer(), key.scale())))
                return true;
        return false;
    }

    private QRectF textBox(IndicatorLayerConfiguration layer, double scale) {
        if (layer.shape() == IndicatorShape.TEXT)
            return textOutline(layer, scale).boundingRect();
        QSizeF size = textDocument(layer).size();
        // Even, as the layer: centered in the layer, the box has its edges on pixels.
        int width = even(size.width() * scale);
        int height = even(size.height() * scale);
        size.dispose();
        return new QRectF(-width / 2, -height / 2, width, height);
    }

    /** Laying text out costs about 100us, and the layout is asked for on every mouse move. */
    private QPainterPath textOutline(IndicatorLayerConfiguration layer, double scale) {
        return outlineByText.computeIfAbsent(textKey(layer, scale), key -> {
            QFont font = textFont(layer, scale);
            QFontMetricsF metrics = new QFontMetricsF(font);
            double baseline = switch (key.fontVerticalAlignment()) {
                case BASELINE -> (metrics.ascent() - metrics.descent()) / 2;
                case CAP_HEIGHT -> metrics.capHeight() / 2;
                case MIDDLE -> {
                    QRectF ink = metrics.tightBoundingRect(key.text());
                    double middleBaseline = -(ink.top() + ink.bottom()) / 2;
                    ink.dispose();
                    yield middleBaseline;
                }
            };
            QPainterPath outline = new QPainterPath();
            outline.addText(-metrics.horizontalAdvance(key.text()) / 2, baseline, font,
                    key.text());
            metrics.dispose();
            font.dispose();
            return outline;
        });
    }

    /** From the center of the layer. Qt rounds the height of a line up, under the text, and draws
     *  a baseline on a whole pixel. Font smoothing grows the letters: we measure them as drawn at
     *  the scale. */
    private double documentTop(IndicatorLayerConfiguration layer, double scale) {
        return documentTopByText.computeIfAbsent(textKey(layer, scale), key -> {
            QTextDocument document = textDocument(layer);
            QSizeF size = document.size();
            double centeredTop = -size.height() / 2;
            double documentTop = switch (key.fontVerticalAlignment()) {
                case BASELINE -> centeredTop;
                case CAP_HEIGHT -> {
                    QTextLine line = document.begin().layout().lineAt(0);
                    double capHeight = capHeightByFont.computeIfAbsent(new FontKey(
                            layer.fontName(), layer.fontSize(), layer.fontWeight(), scale),
                            fontKey -> {
                                QFont font = textFont(layer, 1);
                                double rasterizedCapHeight =
                                        QtHintFont.rasterizedCapHeight(font, scale);
                                font.dispose();
                                return rasterizedCapHeight;
                            });
                    yield centeredTop + line.height() / 2 - line.ascent() + capHeight / 2;
                }
                case MIDDLE -> {
                    // We draw the glyphs without the backgrounds of the text, with the first
                    // baseline on a whole pixel.
                    QImage image = new QImage((int) Math.ceil(size.width() * scale) + 4,
                            (int) Math.ceil(size.height() * scale) + 4,
                            QImage.Format.Format_ARGB32_Premultiplied);
                    image.fill(0);
                    QPainter painter = new QPainter(image);
                    painter.setRenderHint(QPainter.RenderHint.TextAntialiasing, true);
                    painter.setPen(new QColor(255, 255, 255));
                    painter.scale(scale, scale);
                    Double firstBaseline = null;
                    int baselineRow = 0;
                    double topInImage = 0;
                    for (QTextBlock block = document.begin(); block.isValid();
                         block = block.next()) {
                        QRectF blockRect = document.documentLayout().blockBoundingRect(block);
                        QTextLayout layout = block.layout();
                        for (int lineIndex = 0; lineIndex < layout.lineCount(); lineIndex++)
                            for (QGlyphRun glyphRun : layout.lineAt(lineIndex).glyphRuns()) {
                                if (firstBaseline == null) {
                                    firstBaseline = blockRect.top() +
                                                    glyphRun.positions().getFirst().y();
                                    baselineRow = (int) Math.ceil(firstBaseline * scale) + 2;
                                    topInImage = baselineRow / scale - firstBaseline;
                                }
                                painter.drawGlyphRun(new QPointF(blockRect.left(),
                                        topInImage + blockRect.top()), glyphRun);
                            }
                        blockRect.dispose();
                    }
                    painter.end();
                    double inkTop = Double.MAX_VALUE, inkBottom = -Double.MAX_VALUE;
                    for (int y = 0; y < image.height(); y++) {
                        int alpha = 0;
                        for (int x = 0; x < image.width(); x++)
                            alpha = Math.max(alpha, image.pixel(x, y) >>> 24);
                        if (alpha == 0)
                            continue;
                        inkTop = Math.min(inkTop, y + 1 - alpha / 255d);
                        inkBottom = Math.max(inkBottom, y + alpha / 255d);
                    }
                    painter.dispose();
                    image.dispose();
                    yield inkTop > inkBottom ? centeredTop :
                            -((inkTop + inkBottom) / 2 - baselineRow) / scale - firstBaseline;
                }
            };
            size.dispose();
            return documentTop;
        });
    }

    /** Laid out at scale 1 and drawn scaled, so that the layout is the same on every screen. */
    private QTextDocument textDocument(IndicatorLayerConfiguration layer) {
        return documentByText.computeIfAbsent(textKey(layer, 1), key -> {
            QTextDocument document = new QTextDocument();
            document.setDocumentMargin(0);
            QFont font = textFont(layer, 1);
            document.setDefaultFont(font);
            document.setDefaultStyleSheet(
                    styleSheetWithPixelLengths(key.textStyleSheet(), font.pixelSize()));
            font.dispose();
            document.setHtml(key.text());
            document.setTextWidth(1 << 24);
            if (key.maxWidth() != null && document.idealWidth() > key.maxWidth()) {
                if (key.textEllipsis() == TextEllipsis.NONE)
                    document.setTextWidth(key.maxWidth());
                else if (key.text().contains(IndicatorLayerConfiguration.fieldStartTag))
                    cutFieldWithEllipsis(document, key);
                else
                    cutWithEllipsis(document, key);
            }
            else if (key.text().contains(IndicatorLayerConfiguration.fieldStartTag))
                fieldKeptStart = 0;
            // The shortest cut can be wider than the max width: it stays on one line.
            document.setTextWidth(key.layerWidth() == null ?
                    Math.max(key.minWidth(), document.idealWidth()) :
                    key.textEllipsis() == TextEllipsis.NONE ? key.maxWidth() :
                    Math.max(key.maxWidth(), document.idealWidth()));
            return document;
        });
    }

    private static final Pattern emLengthPattern =
            Pattern.compile("(?<![\\w.#-])(\\d*\\.?\\d+)em\\b");

    /** Qt takes 1em as the size of the font of the app, not of the text. */
    private static String styleSheetWithPixelLengths(String styleSheet, int fontPixelSize) {
        return emLengthPattern.matcher(styleSheet).replaceAll(match ->
                Math.round(Double.parseDouble(match.group(1)) * fontPixelSize) + "px");
    }

    private static final Pattern characterPattern =
            Pattern.compile("(<[^>]*>)|&[#a-zA-Z0-9]+;|.", Pattern.DOTALL);

    /** The whole text is laid out already: its width gives the first kept count. */
    private static void cutWithEllipsis(QTextDocument document, TextKey key) {
        List<String> tagsAndCharacters = tagsAndCharacters(key.text());
        int characterCount = characterCount(tagsAndCharacters);
        int firstKeptCount =
                (int) (characterCount * key.maxWidth() / document.idealWidth());
        document.setHtml(textWithEllipsis(key, tagsAndCharacters, characterCount,
                fewestCutCount(document, key, characterCount, firstKeptCount,
                        cutCount -> textWithEllipsis(key, tagsAndCharacters, characterCount,
                                cutCount))));
    }

    private static String textWithEllipsis(TextKey key, List<String> tagsAndCharacters,
                                           int characterCount, int cutCount) {
        int keptCount = characterCount - cutCount;
        int first = switch (key.textEllipsis()) {
            case START -> 0;
            case MIDDLE -> keptCount / 2;
            default -> keptCount;
        };
        return cut(tagsAndCharacters, first, first + cutCount, key.textEllipsisText());
    }

    private void cutFieldWithEllipsis(QTextDocument document, TextKey key) {
        List<String> fieldTagsAndCharacters = tagsAndCharacters(field(key.text()));
        int caretIndex = characterCount(fieldTagsAndCharacters.subList(0,
                fieldTagsAndCharacters.indexOf(IndicatorLayerConfiguration.caretStartTag)));
        int keptStart = Math.min(fieldKeptStart, caretIndex);
        int keptEnd = keptEndFrom(document, key, fieldTagsAndCharacters, keptStart);
        if (keptEnd <= caretIndex || keptEnd == characterCount(fieldTagsAndCharacters)) {
            keptEnd = Math.max(keptEnd, caretIndex + 1);
            keptStart = keptStartTo(document, key, fieldTagsAndCharacters, keptEnd);
        }
        document.setHtml(textWithCutField(key, fieldTagsAndCharacters, keptStart, keptEnd));
        fieldKeptStart = keptStart;
    }

    private static int keptEndFrom(QTextDocument document, TextKey key,
                                   List<String> fieldTagsAndCharacters, int keptStart) {
        int characterCount = characterCount(fieldTagsAndCharacters);
        IntFunction<String> textByCutCount = cutCount -> textWithCutField(key,
                fieldTagsAndCharacters, keptStart, characterCount - cutCount);
        return characterCount - (fits(document, key, textByCutCount.apply(0)) ? 0 :
                fewestCutCount(document, key, characterCount - keptStart - 1, 1,
                        textByCutCount));
    }

    private static int keptStartTo(QTextDocument document, TextKey key,
                                   List<String> fieldTagsAndCharacters, int keptEnd) {
        IntFunction<String> textByCutCount = cutCount -> textWithCutField(key,
                fieldTagsAndCharacters, cutCount, keptEnd);
        return fits(document, key, textByCutCount.apply(0)) ? 0 :
                fewestCutCount(document, key, keptEnd - 1, 1, textByCutCount);
    }

    private static String textWithCutField(TextKey key, List<String> fieldTagsAndCharacters,
                                           int keptStart, int keptEnd) {
        String ellipsisText = key.textEllipsisText();
        String fieldWithCutEnd = cut(fieldTagsAndCharacters, keptEnd,
                characterCount(fieldTagsAndCharacters), ellipsisText);
        return key.text().replace(String.join("", fieldTagsAndCharacters),
                cut(tagsAndCharacters(fieldWithCutEnd), 0, keptStart, ellipsisText));
    }

    /** The fewest cut from one character: a cut of one character can be wider than no cut. */
    private static int fewestCutCount(QTextDocument document, TextKey key, int maxCutCount,
                                      int firstKeptCount, IntFunction<String> textByCutCount) {
        int low = 0;
        int high = Math.max(1, firstKeptCount);
        while (high < maxCutCount &&
               fits(document, key, textByCutCount.apply(maxCutCount - high))) {
            low = high;
            high *= 2;
        }
        high = Math.min(high, maxCutCount);
        while (high - low > 1) {
            int keptCount = (low + high) / 2;
            if (fits(document, key, textByCutCount.apply(maxCutCount - keptCount)))
                low = keptCount;
            else
                high = keptCount;
        }
        return Math.max(1, maxCutCount - low);
    }

    private static boolean fits(QTextDocument document, TextKey key, String text) {
        document.setHtml(text);
        return document.idealWidth() <= key.maxWidth();
    }

    private static String field(String text) {
        int fieldTagIndex = text.indexOf(IndicatorLayerConfiguration.fieldStartTag);
        Matcher matcher = characterPattern.matcher(text).region(fieldTagIndex, text.length());
        int depth = 0;
        do {
            matcher.find();
            if (matcher.group(1) != null)
                depth += matcher.group(1).startsWith("</") ? -1 : 1;
        } while (depth > 0);
        return text.substring(fieldTagIndex, matcher.end());
    }

    /** Only characters go: without its {@code </span>}, a span styles all the text after it. */
    private static String cut(List<String> tagsAndCharacters, int start, int end,
                              String ellipsisText) {
        StringBuilder cutText = new StringBuilder();
        int characterIndex = 0;
        for (String tagOrCharacter : tagsAndCharacters) {
            if (!isCharacter(tagOrCharacter))
                cutText.append(tagOrCharacter);
            else {
                if (characterIndex < start || characterIndex >= end)
                    cutText.append(tagOrCharacter);
                else if (characterIndex == start)
                    cutText.append(ellipsisText);
                characterIndex++;
            }
        }
        return cutText.toString();
    }

    private static List<String> tagsAndCharacters(String text) {
        return characterPattern.matcher(text).results().map(MatchResult::group).toList();
    }

    private static int characterCount(List<String> tagsAndCharacters) {
        return (int) tagsAndCharacters.stream().filter(IndicatorRenderer::isCharacter).count();
    }

    /** A lone {@code <} is a character. */
    private static boolean isCharacter(String tagOrCharacter) {
        boolean tag = tagOrCharacter.length() > 1 && tagOrCharacter.startsWith("<");
        return !tag && !tagOrCharacter.isBlank();
    }

    /** A point is 1/72 inch, and a screen at scale 1 has 96 dots per inch. */
    private static QFont textFont(IndicatorLayerConfiguration layer, double scale) {
        QFont font = QtHintFont.qFont(layer.fontName(), layer.fontSize(), layer.fontWeight());
        font.setPixelSize((int) Math.round(layer.fontSize() * 96 / 72 * scale));
        return font;
    }

    private double aspectRatio(IndicatorLayerConfiguration layer, double scale) {
        if (layer.area().size().source() != null || layer.endPosition() != null)
            return layer.aspectRatio();
        if (layer.shape() != IndicatorShape.TEXT && !layer.text().isEmpty()) {
            QRectF box = textBox(layer, scale);
            double aspectRatio = box.width() / box.height();
            box.dispose();
            return aspectRatio;
        }
        return switch (layer.shape()) {
            case TRIANGLE, STAR, PATH -> {
                List<Point> points = DrawnLayer.points(layer);
                Point min = DrawnLayer.minPoint(points);
                Point max = DrawnLayer.maxPoint(points);
                yield layer.aspectRatio() * (max.x() - min.x()) / (max.y() - min.y());
            }
            default -> layer.aspectRatio();
        };
    }

    private record LayerSize(int width, int height) {
    }

    /** The box turned by its rotation. A miter reaches as far as the stroke is thick, Qt's
     *  default miter limit. */
    private LayerSize layerSizeWithStroke(IndicatorLayerConfiguration layer,
                                          double screenScale) {
        double boxWidth;
        double boxHeight;
        if (layer.shape() != IndicatorShape.TEXT && !layer.text().isEmpty() &&
            layer.area().size().source() == null && layer.endPosition() == null) {
            QRectF box = textBox(layer, screenScale);
            boxWidth = box.width();
            boxHeight = box.height();
            box.dispose();
        }
        else {
            double layerSize = layerSize(layer, screenScale);
            double aspectRatio = aspectRatio(layer, screenScale);
            boxWidth = aspectRatio >= 1 ? layerSize : layerSize * aspectRatio;
            boxHeight = aspectRatio >= 1 ? layerSize / aspectRatio : layerSize;
        }
        double cos = Math.abs(Math.cos(Math.toRadians(layer.rotation())));
        double sin = Math.abs(Math.sin(Math.toRadians(layer.rotation())));
        double stroke = 2 * layer.stroke().thickness() * screenScale;
        return new LayerSize(even(boxWidth * cos + boxHeight * sin + stroke),
                even(boxWidth * sin + boxHeight * cos + stroke));
    }

    /** An odd size puts the center of a centered layer half a pixel off, so it would shift as
     *  the size changes parity. */
    private static int even(double size) {
        int ceiledSize = (int) Math.ceil(size);
        return ceiledSize + ceiledSize % 2;
    }

    private static int shadowPadding(List<PositionedLayer> positionedLayers) {
        int shadowPadding = 0;
        for (PositionedLayer positionedLayer : positionedLayers) {
            Shadow shadow = positionedLayer.layer().shadow();
            if (shadow.blurRadius() != 0)
                shadowPadding = Math.max(shadowPadding, (int) Math.ceil((shadow.blurRadius() +
                        Math.max(Math.abs(shadow.horizontalOffset()),
                                 Math.abs(shadow.verticalOffset()))) * positionedLayer.scale()));
        }
        return shadowPadding;
    }


    /** A point a layer is laid out by, on the screen, the hint box or cell it starts and stops
     *  at when the point is in it, null when there is none, and the screen of the point. */
    private record PositionPoint(Point point, Rectangle rectangle, Screen screen) {
    }

    private List<PositionPoint> positionPoints(LayerAnchor layerAnchor, Zoom zoom,
                                               IndicatorPosition position,
                                               PositionAnchor positionAnchor) {
        List<Point> points = layerAnchor.pointsByPosition().get(position);
        if (points == null)
            return List.of(new PositionPoint(
                    layerTopLeft(layerAnchor, zoom, position, new LayerSize(0, 0)), null,
                    layerAnchor.activeScreen()));
        List<PositionPoint> positionPoints = new ArrayList<>();
        for (Point point : points)
            positionPoints.add(positionPoint(point, layerAnchor, zoom, positionAnchor));
        return positionPoints;
    }

    private static PositionPoint positionPoint(Point point, LayerAnchor layerAnchor,
                                               Zoom zoom, PositionAnchor positionAnchor) {
        Point zoomedPoint = new Point(zoomedX(point.x(), zoom), zoomedY(point.y(), zoom));
        Screen screen = ScreenManager.nearestScreenContaining(layerAnchor.screens(),
                point.x(), point.y());
        HintRectangles hintRectangles = layerAnchor.hintRectanglesByPoint().get(point);
        if (positionAnchor == PositionAnchor.POINT || hintRectangles == null)
            return new PositionPoint(zoomedPoint, null, screen);
        return new PositionPoint(zoomedPoint,
                positionAnchor == PositionAnchor.HINT_BOX_EDGE && hintRectangles.box() != null ?
                        hintRectangles.box() :
                        zoom == null ? hintRectangles.cell() :
                                zoom.zoomedRectangle(hintRectangles.cell()), screen);
    }

    private record PositionedLayer(IndicatorLayerConfiguration layer, Point topLeft,
                                   double scale) {
    }

    /** The enabled layers and their top-lefts, in z order. */
    private List<PositionedLayer> positionedLayers(
            IndicatorConfiguration indicator,
            Map<String, LayerAnchor> layerAnchorByLayerName,
            LayerAnchor mouseLayerAnchor, Zoom zoom) {
        // Screen pixels: the configured size does not change with the zoom. Only the
        // position does, because the cursor it marks is a desktop point.
        List<PositionedLayer> positionedLayers = new ArrayList<>();
        for (String layerName : enabledLayerNames(indicator)) {
            IndicatorLayerConfiguration layer = indicator.layerByName().get(layerName);
            LayerAnchor layerAnchor = layer.followMouse() ? mouseLayerAnchor :
                    layerAnchorByLayerName.get(layerName);
            if (layer.area().size().source() != null) {
                for (Rectangle area : layerAnchor.rectanglesByArea()
                                                 .getOrDefault(layer.area(), List.of())) {
                    Point areaCenter = area.center();
                    addLayerOverRectangle(positionedLayers, layer,
                            new Point(zoomedX(area.x(), zoom), zoomedY(area.y(), zoom)),
                            new Point(zoomedX(area.x() + area.width(), zoom),
                                    zoomedY(area.y() + area.height(), zoom)),
                            ScreenManager.nearestScreenContaining(layerAnchor.screens(),
                                    areaCenter.x(), areaCenter.y()));
                }
            }
            else if (layer.endPosition() == null) {
                List<Point> points = layerAnchor.pointsByPosition().get(layer.position());
                if (points == null)
                    add(positionedLayers, layer,
                            layerTopLeft(layerAnchor, zoom, layer.position(),
                                    layerSizeWithStroke(layer,
                                            layerAnchor.activeScreen().scale())),
                            layerAnchor.activeScreen());
                else
                    for (Point point : points) {
                        PositionPoint positionPoint = positionPoint(point, layerAnchor,
                                zoom, layer.positionAnchor());
                        Screen screen = positionPoint.screen();
                        LayerSize layerSizeWithStroke = layerSizeWithStroke(layer, screen.scale());
                        Rectangle rectangle = positionPoint.rectangle();
                        if (rectangle == null)
                            add(positionedLayers, layer, new Point(
                                    zoomedX(point.x(), zoom) - layerSizeWithStroke.width() / 2.0,
                                    zoomedY(point.y(), zoom) - layerSizeWithStroke.height() / 2.0),
                                    screen);
                        else
                            addLayerOverRectangle(positionedLayers, layer,
                                    new Point(rectangle.x(), rectangle.y()),
                                    new Point(rectangle.x() + rectangle.width(),
                                            rectangle.y() + rectangle.height()),
                                    screen);
                    }
            }
            else {
                List<PositionPoint> points = positionPoints(layerAnchor, zoom,
                        layer.position(), layer.positionAnchor());
                List<PositionPoint> endPoints = positionPoints(layerAnchor, zoom,
                        layer.endPosition(), layer.endPositionAnchor());
                RectangleEdge sharedEdge = sharedEdge(layer.position(), layer.endPosition());
                if (layer.endPosition().equals(layer.position()))
                    for (int i = 1; i < points.size(); i++)
                        add(positionedLayers, layer, points.get(i - 1), endPoints.get(i),
                                sharedEdge);
                else
                    for (PositionPoint point : points)
                        for (PositionPoint endPoint : endPoints)
                            add(positionedLayers, layer, point, endPoint, sharedEdge);
            }
        }
        return positionedLayers;
    }

    /** Null when the two corners are not on one edge of the screen or of the window. */
    private static RectangleEdge sharedEdge(IndicatorPosition position,
                                            IndicatorPosition endPosition) {
        if (!IndicatorPosition.cornerPositions.contains(position) ||
            !IndicatorPosition.cornerPositions.contains(endPosition) ||
            IndicatorPosition.activeWindowCornerPositions.contains(position) !=
            IndicatorPosition.activeWindowCornerPositions.contains(endPosition))
            return null;
        boolean right = IndicatorPosition.rightCornerPositions.contains(position);
        boolean bottom = IndicatorPosition.bottomCornerPositions.contains(position);
        boolean endRight = IndicatorPosition.rightCornerPositions.contains(endPosition);
        boolean endBottom = IndicatorPosition.bottomCornerPositions.contains(endPosition);
        if (bottom == endBottom && right != endRight)
            return bottom ? RectangleEdge.BOTTOM : RectangleEdge.TOP;
        if (right == endRight && bottom != endBottom)
            return right ? RectangleEdge.RIGHT : RectangleEdge.LEFT;
        return null;
    }

    private void add(List<PositionedLayer> positionedLayers, IndicatorLayerConfiguration layer,
                     PositionPoint from, PositionPoint to, RectangleEdge sharedEdge) {
        Screen screen = from.screen();
        if (!to.screen().equals(screen)) {
            Point toPoint = ScreenManager.inOtherScreen(to.point(), to.screen(), screen);
            double exit = screen.rectangle().exit(from.point(), toPoint);
            Point edgePoint = new Point(from.point().x() + exit * (toPoint.x() - from.point().x()),
                    from.point().y() + exit * (toPoint.y() - from.point().y()));
            add(positionedLayers, layer, from, new PositionPoint(edgePoint, null, screen),
                    sharedEdge);
            add(positionedLayers, layer, new PositionPoint(
                    ScreenManager.inOtherScreen(edgePoint, screen, to.screen()), null,
                    to.screen()), to, sharedEdge);
            return;
        }
        double fromExit = rectangleExit(from, to);
        double toExit = rectangleExit(to, from);
        if (fromExit + toExit >= 1)
            return;
        double deltaX = to.point().x() - from.point().x();
        double deltaY = to.point().y() - from.point().y();
        double length =
                (1 - fromExit - toExit) * Math.hypot(deltaX, deltaY) / screen.scale();
        double thickness = layer.size();
        if (layer.shape() != IndicatorShape.TEXT && !layer.text().isEmpty()) {
            QRectF box = textBox(layer.builder().size(length).build(), screen.scale());
            thickness = box.height() / screen.scale();
            box.dispose();
        }
        double shift = thickness * screen.scale() / 2;
        double shiftX = switch (sharedEdge) {
            case LEFT -> shift;
            case RIGHT -> -shift;
            case null, default -> 0;
        };
        double shiftY = switch (sharedEdge) {
            case TOP -> shift;
            case BOTTOM -> -shift;
            case null, default -> 0;
        };
        add(positionedLayers, layer.builder()
                                   .size(Math.max(length, thickness))
                                   .aspectRatio(length / thickness)
                                   .rotation(layer.rotation() +
                                             Math.toDegrees(Math.atan2(deltaY, deltaX)))
                                   .build(),
                new Point(from.point().x() + fromExit * deltaX + shiftX,
                        from.point().y() + fromExit * deltaY + shiftY),
                new Point(to.point().x() - toExit * deltaX + shiftX,
                        to.point().y() - toExit * deltaY + shiftY),
                screen);
    }

    private static double rectangleExit(PositionPoint from, PositionPoint to) {
        Rectangle rectangle = from.rectangle();
        if (rectangle == null || !rectangle.contains(from.point().x(), from.point().y()))
            return 0;
        return rectangle.exit(from.point(), to.point());
    }

    private void addLayerOverRectangle(List<PositionedLayer> positionedLayers,
                                       IndicatorLayerConfiguration layer, Point first,
                                       Point last, Screen screen) {
        AreaSize size = layer.area().size();
        double scale = screen.scale();
        first = new Point(first.x() + size.leftInset() * scale,
                first.y() + size.topInset() * scale);
        last = new Point(last.x() - size.rightInset() * scale,
                last.y() - size.bottomInset() * scale);
        double deltaX = last.x() - first.x();
        double deltaY = last.y() - first.y();
        add(positionedLayers, layer.builder()
                                   .size(Math.max(deltaX, deltaY) / scale)
                                   .aspectRatio(deltaX / deltaY)
                                   .build(),
                first, last, screen);
    }

    private void add(List<PositionedLayer> positionedLayers, IndicatorLayerConfiguration layer,
                     Point from, Point to, Screen screen) {
        LayerSize layerSizeWithStroke = layerSizeWithStroke(layer, screen.scale());
        add(positionedLayers, layer,
                new Point((from.x() + to.x() - layerSizeWithStroke.width()) / 2,
                        (from.y() + to.y() - layerSizeWithStroke.height()) / 2), screen);
    }

    private void add(List<PositionedLayer> positionedLayers, IndicatorLayerConfiguration layer,
                     Point topLeft, Screen screen) {
        double scale = screen.scale();
        Point offset = offset(layer, scale);
        topLeft = new Point(topLeft.x() + offset.x(), topLeft.y() + offset.y());
        if (!layer.text().isEmpty() && layer.endPosition() == null &&
            layer.area().size().source() == null)
            topLeft = keptOnScreen(topLeft, layerSizeWithStroke(layer, scale), layer, scale,
                    screen);
        // The stroke of an area goes on its edges, so the layer keeps its fraction of a pixel.
        positionedLayers.add(new PositionedLayer(layer,
                layer.area().size().source() != null ? topLeft :
                new Point(Math.round(topLeft.x()), Math.round(topLeft.y())), scale));
    }

    private static Point offset(IndicatorLayerConfiguration layer, double scale) {
        double radians = Math.toRadians(layer.angle());
        return new Point((layer.x() + layer.distance() * Math.sin(radians)) * scale,
                (layer.y() - layer.distance() * Math.cos(radians)) * scale);
    }

    private Point keptOnScreen(Point topLeft, LayerSize layerSizeWithStroke,
                               IndicatorLayerConfiguration layer, double scale, Screen screen) {
        // The reach of the drawing from the center of the layer on each side. With its
        // antialiasing, a stroke reaches up to its thickness beyond its edge.
        double left, right, top, bottom;
        if (layer.rotation() % 360 == 0) {
            QRectF box = textBox(layer, scale);
            double strokeReach = layer.stroke().thickness() * scale;
            Set<RectangleEdge> edges = layer.stroke().edges();
            left = -box.left() + (edges.contains(RectangleEdge.LEFT) ? strokeReach : 0);
            right = box.right() + (edges.contains(RectangleEdge.RIGHT) ? strokeReach : 0);
            top = -box.top() + (edges.contains(RectangleEdge.TOP) ? strokeReach : 0);
            bottom = box.bottom() + (edges.contains(RectangleEdge.BOTTOM) ? strokeReach : 0);
            box.dispose();
        }
        else {
            left = right = layerSizeWithStroke.width() / 2.0;
            top = bottom = layerSizeWithStroke.height() / 2.0;
        }
        Rectangle rectangle = screen.rectangle();
        double centerX = Math.max(rectangle.x() + left, Math.min(
                topLeft.x() + layerSizeWithStroke.width() / 2.0,
                rectangle.x() + rectangle.width() - right));
        double centerY = Math.max(rectangle.y() + top, Math.min(
                topLeft.y() + layerSizeWithStroke.height() / 2.0,
                rectangle.y() + rectangle.height() - bottom));
        return new Point(centerX - layerSizeWithStroke.width() / 2.0,
                centerY - layerSizeWithStroke.height() / 2.0);
    }

    private Rectangle layersRectangle(List<PositionedLayer> positionedLayers) {
        int left = Integer.MAX_VALUE;
        int top = Integer.MAX_VALUE;
        int right = Integer.MIN_VALUE;
        int bottom = Integer.MIN_VALUE;
        for (PositionedLayer positionedLayer : positionedLayers) {
            LayerSize layerSizeWithStroke =
                    layerSizeWithStroke(positionedLayer.layer(), positionedLayer.scale());
            int x = (int) Math.round(positionedLayer.topLeft().x());
            int y = (int) Math.round(positionedLayer.topLeft().y());
            left = Math.min(left, x);
            top = Math.min(top, y);
            right = Math.max(right, x + layerSizeWithStroke.width());
            bottom = Math.max(bottom, y + layerSizeWithStroke.height());
        }
        return new Rectangle(left, top, right - left, bottom - top);
    }

    private void placeLayers(List<PositionedLayer> positionedLayers, Point layersTopLeft,
                             int layersWidth, int layersHeight, Point imageTopLeft) {
        layersArea = new Rectangle((int) Math.round(layersTopLeft.x() - imageTopLeft.x()),
                (int) Math.round(layersTopLeft.y() - imageTopLeft.y()), layersWidth,
                layersHeight);
        currentLayers = positionedLayers;
        for (int i = 0; i < positionedLayers.size(); i++) {
            IndicatorLayerConfiguration layer = positionedLayers.get(i).layer();
            Point topLeft = positionedLayers.get(i).topLeft();
            double scale = positionedLayers.get(i).scale();
            LayerSize layerSizeWithStroke = layerSizeWithStroke(layer, scale);
            DrawnLayer drawnLayer = drawnLayer(i);
            drawnLayer.setScale(scale);
            drawnLayer.setLayerSize(layerSize(layer, scale));
            double x = topLeft.x() - layersTopLeft.x();
            double y = topLeft.y() - layersTopLeft.y();
            drawnLayer.setSubPixelOffset(new Point(x - Math.round(x), y - Math.round(y)));
            drawnLayer.setRectangle(new Rectangle((int) Math.round(x), (int) Math.round(y),
                    layerSizeWithStroke.width(), layerSizeWithStroke.height()));
        }
    }

    private static final int layerEdgeThreshold = 100;

    /**
     * Returns the layer top-left position for the given layer size.
     * For MOUSE, the layer is centered on the cursor's visual center.
     * For a mouse corner, the layer is placed in that corner relative to the cursor,
     * flipping to the opposite side when near the corresponding screen edge.
     */
    private Point layerTopLeft(LayerAnchor layerAnchor, Zoom zoom,
                               IndicatorPosition position, LayerSize layerSizeWithStroke) {
        Rectangle mouseRectangle = layerAnchor.mouseRectangle();
        Rectangle screenRectangle = layerAnchor.activeScreen().rectangle();
        if (position == PointIndicatorPosition.ACTIVE_SCREEN_CENTER)
            return new Point(
                    screenRectangle.x() +
                    (screenRectangle.width() - layerSizeWithStroke.width()) / 2.0,
                    screenRectangle.y() +
                    (screenRectangle.height() - layerSizeWithStroke.height()) / 2.0);
        if (IndicatorPosition.targetCellPositions.contains(position)) {
            Rectangle targetCell = layerAnchor.rectanglesByArea().get(Area.TARGET_CELL).getFirst();
            Rectangle targetCellScreen =
                    ScreenManager.nearestScreenContaining(layerAnchor.screens(),
                            targetCell.center().x(), targetCell.center().y()).rectangle();
            if (zoom != null)
                targetCell = zoom.zoomedRectangle(targetCell);
            double width = layerSizeWithStroke.width();
            double height = layerSizeWithStroke.height();
            if (position == PointIndicatorPosition.TARGET_CELL_TOP ||
                position == PointIndicatorPosition.TARGET_CELL_BOTTOM) {
                boolean above = position == PointIndicatorPosition.TARGET_CELL_TOP ?
                        targetCell.y() - height >= targetCellScreen.y() :
                        targetCell.y() + targetCell.height() + height >
                        targetCellScreen.y() + targetCellScreen.height();
                return new Point(targetCell.center().x() - width / 2,
                        above ? targetCell.y() - height : targetCell.y() + targetCell.height());
            }
            boolean onLeft = position == PointIndicatorPosition.TARGET_CELL_LEFT ?
                    targetCell.x() - width >= targetCellScreen.x() :
                    targetCell.x() + targetCell.width() + width >
                    targetCellScreen.x() + targetCellScreen.width();
            return new Point(onLeft ? targetCell.x() - width : targetCell.x() + targetCell.width(),
                    targetCell.center().y() - height / 2);
        }
        if (IndicatorPosition.cornerPositions.contains(position)) {
            boolean right = IndicatorPosition.rightCornerPositions.contains(position);
            boolean bottom = IndicatorPosition.bottomCornerPositions.contains(position);
            Rectangle corners = screenRectangle;
            if (IndicatorPosition.activeWindowCornerPositions.contains(position)) {
                corners = layerAnchor.rectanglesByArea().get(Area.ACTIVE_WINDOW).getFirst();
                if (zoom != null)
                    corners = zoom.zoomedRectangle(corners);
            }
            return new Point(right ?
                    corners.x() + corners.width() - layerSizeWithStroke.width() :
                    corners.x(),
                    bottom ?
                            corners.y() + corners.height() - layerSizeWithStroke.height() :
                            corners.y());
        }
        if (position == PointIndicatorPosition.MOUSE || position == PointIndicatorPosition.TARGET ||
            position == PointIndicatorPosition.LAST_SELECTED_HINT ||
            position == PointIndicatorPosition.ACTIVE_WINDOW_CENTER ||
            position == PointIndicatorPosition.LAST_OVERLAY_AREA_CENTER) {
            double centerX = mouseRectangle.x() + layerAnchor.cursorVisualCenter().x();
            double centerY = mouseRectangle.y() + layerAnchor.cursorVisualCenter().y();
            centerX = Math.max(screenRectangle.x(), Math.min(centerX,
                    screenRectangle.x() + screenRectangle.width()));
            centerY = Math.max(screenRectangle.y(), Math.min(centerY,
                    screenRectangle.y() + screenRectangle.height()));
            return new Point(zoomedX(centerX, zoom) - layerSizeWithStroke.width() / 2.0,
                    zoomedY(centerY, zoom) - layerSizeWithStroke.height() / 2.0);
        }
        int mouseX = Math.max(screenRectangle.x(), Math.min(mouseRectangle.x(),
                screenRectangle.x() + screenRectangle.width()));
        int mouseY = Math.max(screenRectangle.y(), Math.min(mouseRectangle.y(),
                screenRectangle.y() + screenRectangle.height()));
        boolean defaultRight = position == PointIndicatorPosition.MOUSE_BOTTOM_RIGHT ||
                               position == PointIndicatorPosition.MOUSE_TOP_RIGHT;
        boolean defaultBottom = position == PointIndicatorPosition.MOUSE_BOTTOM_RIGHT ||
                                position == PointIndicatorPosition.MOUSE_BOTTOM_LEFT;
        boolean nearRightEdge = mouseX >=
                screenRectangle.x() + screenRectangle.width() - layerEdgeThreshold;
        boolean nearLeftEdge = mouseX <=
                screenRectangle.x() + layerEdgeThreshold;
        boolean placeRight = defaultRight ? !nearRightEdge : nearLeftEdge;
        int layerX = placeRight ?
                mouseX + mouseRectangle.width() / 2 : mouseX - layerSizeWithStroke.width();
        boolean nearBottomEdge = mouseY >=
                screenRectangle.y() + screenRectangle.height() - layerEdgeThreshold;
        boolean nearTopEdge = mouseY <=
                screenRectangle.y() + layerEdgeThreshold;
        boolean placeBottom = defaultBottom ? !nearBottomEdge : nearTopEdge;
        int layerY = placeBottom ?
                mouseY + mouseRectangle.height() / 2 : mouseY - layerSizeWithStroke.height();
        return new Point(zoomedX(layerX, zoom), zoomedY(layerY, zoom));
    }

    private static double zoomedX(double x, Zoom zoom) {
        return zoom == null ? x : zoom.zoomedX(x);
    }

    private static double zoomedY(double y, Zoom zoom) {
        return zoom == null ? y : zoom.zoomedY(y);
    }

    /** An offscreen-rendered indicator: premultiplied ARGB (0xAARRGGBB), row-major. */
    public record IndicatorImage(int[] argb, int width, int height) {}

    /** An image of the indicator, and where it goes on the screen. The size outlives the image,
     *  which its renderer disposes when it renders the next one. */
    public record WindowImage(QImage image, int x, int y, int width, int height) {

        public Rectangle rectangle() {
            return new Rectangle(x, y, width, height);
        }

    }

    /** Where the images changed: where those that are no longer the same were, and are. */
    public static Rectangle changedRectangle(List<WindowImage> windowImages,
                                             List<WindowImage> shownWindowImages) {
        List<Rectangle> changedRectangles = new ArrayList<>();
        for (int index = 0; index < Math.max(windowImages.size(), shownWindowImages.size());
             index++) {
            WindowImage windowImage = index < windowImages.size() ? windowImages.get(index) : null;
            WindowImage shownWindowImage = index < shownWindowImages.size() ?
                    shownWindowImages.get(index) : null;
            if (windowImage != null && shownWindowImage != null &&
                windowImage.image() == shownWindowImage.image() &&
                windowImage.rectangle().equals(shownWindowImage.rectangle()))
                continue;
            if (windowImage != null)
                changedRectangles.add(windowImage.rectangle());
            if (shownWindowImage != null)
                changedRectangles.add(shownWindowImage.rectangle());
        }
        return changedRectangles.isEmpty() ? new Rectangle(0, 0, 0, 0) :
                Rectangle.union(changedRectangles);
    }

    /** Lays the indicator out at the cursor and renders it into an image the size of what it
     *  draws. When the layers keep their places inside the image, which they do when they all
     *  follow the mouse, and no color depends on where the indicator is, the last image is
     *  returned with its new screen position instead. */
    public WindowImage renderWindowImage(
            IndicatorConfiguration indicator,
            Map<String, LayerAnchor> layerAnchorByLayerName,
            LayerAnchor mouseLayerAnchor, Zoom zoom,
            LastSelectedHintColors lastSelectedHintColors) {
        gradientArea = mouseLayerAnchor.activeScreen().rectangle();
        List<PositionedLayer> positionedLayers = positionedLayers(indicator,
                layerAnchorByLayerName, mouseLayerAnchor, zoom);
        Rectangle layersRectangle = layersRectangle(positionedLayers);
        int shadowPadding = shadowPadding(positionedLayers);
        int x = layersRectangle.x() - shadowPadding;
        int y = layersRectangle.y() - shadowPadding;
        List<PositionedLayer> imageLayers = new ArrayList<>();
        for (PositionedLayer positionedLayer : positionedLayers)
            imageLayers.add(new PositionedLayer(positionedLayer.layer(),
                    new Point(positionedLayer.topLeft().x() - x,
                            positionedLayer.topLeft().y() - y), positionedLayer.scale()));
        WindowImageKey key = new WindowImageKey(
                looksTheSameAnywhere(indicator, lastSelectedHintColors) ? imageLayers :
                        positionedLayers, lastSelectedHintColors, gradientArea);
        if (key.equals(windowImageKey))
            return new WindowImage(windowImage, x, y, windowImage.width(), windowImage.height());
        int width = layersRectangle.width() + 2 * shadowPadding;
        int height = layersRectangle.height() + 2 * shadowPadding;
        placeLayers(positionedLayers, new Point(layersRectangle.x(), layersRectangle.y()),
                layersRectangle.width(), layersRectangle.height(), new Point(x, y));
        applyIndicator(lastSelectedHintColors);
        if (windowImage != null)
            windowImage.dispose();
        windowImage = render(width, height);
        windowImageKey = key;
        return new WindowImage(windowImage, x, y, width, height);
    }

    /** Not when a gradient is sampled where a layer is, or swept across the screen rather than
     *  across the layer itself. */
    public static boolean looksTheSameAnywhere(IndicatorConfiguration indicator,
                                               LastSelectedHintColors lastSelectedHintColors) {
        for (IndicatorLayerConfiguration layer : enabledLayers(indicator))
            for (Color color : List.of(layer.fillColor(), layer.stroke().color(),
                    layer.shadow().color())) {
                GradientColor gradientColor = color.gradientColor(lastSelectedHintColors);
                GradientColor sweep = sweep(gradientColor);
                if (sweep == null ? gradientColor.gradient() :
                        sweep.span() != GradientSpan.BOX)
                    return false;
            }
        return true;
    }

    /** Renders the indicator into a premultiplied-ARGB image for use as the system cursor,
     *  centered on the indicator's visual center. */
    public IndicatorImage renderCursorImage(IndicatorConfiguration indicator, double scale,
                                         LastSelectedHintColors lastSelectedHintColors,
                                         Rectangle mouseRectangle, Point cursorVisualCenter,
                                         Screen activeScreen) {
        gradientArea = activeScreen.rectangle();
        List<IndicatorLayerConfiguration> enabledLayers = enabledLayers(indicator);
        // The image is centered on the cursor, so it reaches as far on every side as its
        // farthest layer does on one.
        Point center = new Point(mouseRectangle.x() + cursorVisualCenter.x(),
                mouseRectangle.y() + cursorVisualCenter.y());
        int layersSize = 0;
        for (IndicatorLayerConfiguration layer : enabledLayers)
            layersSize = Math.max(layersSize, Math.max(layerSizeWithStroke(layer, scale).width(),
                    layerSizeWithStroke(layer, scale).height()) + 2 * (int)
                    Math.round((Math.max(Math.abs(layer.x()), Math.abs(layer.y())) +
                                Math.abs(layer.distance())) * scale));
        List<PositionedLayer> positionedLayers = new ArrayList<>();
        for (IndicatorLayerConfiguration layer : enabledLayers) {
            LayerSize layerSizeWithStroke = layerSizeWithStroke(layer, scale);
            Point offset = offset(layer, scale);
            positionedLayers.add(new PositionedLayer(layer, new Point(
                    center.x() - layerSizeWithStroke.width() / 2.0 + Math.round(offset.x()),
                    center.y() - layerSizeWithStroke.height() / 2.0 + Math.round(offset.y())),
                    scale));
        }
        int shadowPadding = shadowPadding(positionedLayers);
        int imageSize = layersSize + 2 * shadowPadding;
        Point layersTopLeft = new Point(center.x() - layersSize / 2.0,
                center.y() - layersSize / 2.0);
        placeLayers(positionedLayers, layersTopLeft, layersSize, layersSize,
                new Point(layersTopLeft.x() - shadowPadding, layersTopLeft.y() - shadowPadding));
        applyIndicator(lastSelectedHintColors);
        QImage image = render(imageSize, imageSize);
        IndicatorImage indicatorImage = indicatorImage(image);
        image.dispose();
        return indicatorImage;
    }

    private QImage render(int width, int height) {
        QImage image = new QImage(width, height, QImage.Format.Format_ARGB32_Premultiplied);
        image.fill(0);
        QPainter painter = new QPainter(image);
        List<DrawnLayer> layers = drawnLayers.subList(0, currentLayers.size());
        if (!shadowCasts.isEmpty())
            drawShadows(painter, layers);
        if (shadowCasts.isEmpty() || indicatorHasTransparency()) {
            painter.setRenderHint(QPainter.RenderHint.Antialiasing, true);
            painter.translate(layersArea.x(), layersArea.y());
            if (!shadowCasts.isEmpty()) {
                painter.setCompositionMode(QPainter.CompositionMode.CompositionMode_DestinationOut);
                drawLayers(painter, layers, true);
                painter.setCompositionMode(QPainter.CompositionMode.CompositionMode_SourceOver);
            }
            drawLayers(painter, layers, false);
        }
        painter.end();
        painter.dispose();
        return image;
    }

    private void drawShadows(QPainter painter, List<DrawnLayer> layers) {
        QImage source = shadowSource(layers);
        for (ShadowCast shadowCast : shadowCasts) {
            Shadow shadow = shadowCast.shadow();
            Shadows.drawShadow(painter,
                    shadowCast.drawnLayers().size() == layers.size() ? new QImage(source) :
                            shadowSource(shadowCast.drawnLayers()),
                    shadowSourceArea.x(), shadowSourceArea.y(),
                    shadow.blurRadius() * shadowCast.scale(),
                    shadow.horizontalOffset() * shadowCast.scale(),
                    shadow.verticalOffset() * shadowCast.scale(),
                    shadowCast.color(), shadowCast.brush(), shadow.stackCount(), true);
        }
        painter.drawImage(shadowSourceArea.x(), shadowSourceArea.y(), source);
        source.dispose();
    }

    private QImage shadowSource(List<DrawnLayer> layers) {
        QImage source = new QImage(shadowSourceArea.width(), shadowSourceArea.height(),
                QImage.Format.Format_ARGB32_Premultiplied);
        source.fill(0);
        QPainter painter = new QPainter(source);
        painter.setRenderHint(QPainter.RenderHint.Antialiasing, true);
        painter.translate(layersArea.x() - shadowSourceArea.x(),
                layersArea.y() - shadowSourceArea.y());
        drawLayers(painter, layers, true);
        painter.end();
        painter.dispose();
        return source;
    }

    private static void drawLayers(QPainter painter, List<DrawnLayer> layers, boolean opaque) {
        for (DrawnLayer layer : layers)
            layer.draw(painter, opaque);
    }

    public static IndicatorImage indicatorImage(QImage image) {
        int[] argb = new int[image.width() * image.height()];
        ByteBuffer buffer = image.bits();
        buffer.position(0);
        buffer.order(ByteOrder.nativeOrder()).asIntBuffer().get(argb);
        return new IndicatorImage(argb, image.width(), image.height());
    }

    /** Applies the indicator to the drawn layers (shape, fill, stroke) and the shadows without
     *  positioning them. Shared by the window image and the cursor image renders. */
    private void applyIndicator(LastSelectedHintColors lastSelectedHintColors) {
        outlineByText.entrySet().removeIf(entry -> {
            if (drawn(entry.getKey()))
                return false;
            entry.getValue().dispose();
            return true;
        });
        documentByText.entrySet().removeIf(entry -> {
            if (drawn(entry.getKey()))
                return false;
            entry.getValue().dispose();
            return true;
        });
        documentTopByText.keySet().removeIf(key -> !drawn(key));
        applyShadows(lastSelectedHintColors);
        for (int i = 0; i < currentLayers.size(); i++)
            applyLayer(currentLayers.get(i).layer(), drawnLayers.get(i),
                    currentLayers.get(i).topLeft(), gradientPoint(currentLayers.get(i)),
                    lastSelectedHintColors);
    }

    private void applyLayer(IndicatorLayerConfiguration layer, DrawnLayer drawnLayer,
                            Point topLeft, Point gradientPoint,
                            LastSelectedHintColors lastSelectedHintColors) {
        drawnLayer.setSweepArea(sweepArea(topLeft));
        drawnLayer.setLayer(layer);
        GradientColor fillColor = layer.fillColor().gradientColor(lastSelectedHintColors);
        drawnLayer.setFill(QtColorUtil.rgba(hex(fillColor, gradientPoint), layer.fillOpacity()),
                sweep(fillColor));
        IndicatorStroke stroke = layer.stroke();
        GradientColor strokeColor = stroke.color().gradientColor(lastSelectedHintColors);
        drawnLayer.setStroke(QtColorUtil.rgba(hex(strokeColor, gradientPoint), stroke.opacity()),
                sweep(strokeColor));
    }

    boolean indicatorHasTransparency() {
        for (PositionedLayer positionedLayer : currentLayers)
            if (positionedLayer.layer().fillOpacity() < 1.0 ||
                positionedLayer.layer().stroke().thickness() > 0 &&
                positionedLayer.layer().stroke().opacity() < 1.0)
                return true;
        return false;
    }

    /** The layers that cast one shadow, blurred together as one shape. */
    private record ShadowCast(Shadow shadow, double scale, List<DrawnLayer> drawnLayers,
                              QColor color, QBrush brush) {
    }

    private record ShadowCastKey(Shadow shadow, double scale) {
    }

    private void applyShadows(LastSelectedHintColors lastSelectedHintColors) {
        for (ShadowCast shadowCast : shadowCasts)
            shadowCast.color().dispose();
        shadowCasts.clear();
        Map<ShadowCastKey, Map<String, List<DrawnLayer>>> drawnLayersByHexColorByShadowCastKey =
                new LinkedHashMap<>();
        for (int i = 0; i < currentLayers.size(); i++) {
            PositionedLayer positionedLayer = currentLayers.get(i);
            Shadow shadow = positionedLayer.layer().shadow();
            if (shadow.opacity() > 0 && shadow.blurRadius() > 0)
                drawnLayersByHexColorByShadowCastKey
                        .computeIfAbsent(new ShadowCastKey(shadow, positionedLayer.scale()),
                                shadowCastKey -> new LinkedHashMap<>())
                        .computeIfAbsent(hex(shadow.color().gradientColor(lastSelectedHintColors),
                                        gradientPoint(positionedLayer)),
                                hexColor -> new ArrayList<>())
                        .add(drawnLayers.get(i));
        }
        if (!drawnLayersByHexColorByShadowCastKey.isEmpty()) {
            double left = 0, right = 0, top = 0, bottom = 0;
            for (Map.Entry<ShadowCastKey, Map<String, List<DrawnLayer>>> entry :
                    drawnLayersByHexColorByShadowCastKey.entrySet()) {
                Shadow shadow = entry.getKey().shadow();
                double scale = entry.getKey().scale();
                GradientColor shadowSweep =
                        sweep(shadow.color().gradientColor(lastSelectedHintColors));
                for (Map.Entry<String, List<DrawnLayer>> hexColorEntry :
                        entry.getValue().entrySet()) {
                    QColor baseColor = QtColorUtil.qColor(hexColorEntry.getKey(), 1.0);
                    QColor shadowColor = new QColor(baseColor.red(), baseColor.green(),
                            baseColor.blue(), (int) Math.round(shadow.opacity() * 255));
                    baseColor.dispose();
                    shadowCasts.add(new ShadowCast(shadow, scale, hexColorEntry.getValue(),
                            shadowColor, shadowSweep == null ? null :
                                    brush(shadowColor, shadowSweep, sweepArea(layersTopLeft()))));
                }
                double radius = shadow.blurRadius() * scale;
                left = Math.max(left, radius - shadow.horizontalOffset() * scale);
                right = Math.max(right, radius + shadow.horizontalOffset() * scale);
                top = Math.max(top, radius - shadow.verticalOffset() * scale);
                bottom = Math.max(bottom, radius + shadow.verticalOffset() * scale);
            }
            double radius = Math.max(left + right, top + bottom) / 2;
            QRectF layers = new QRectF(layersArea.x(), layersArea.y(), layersArea.width(),
                    layersArea.height());
            QRectF shadows = layers.translated((right - left) / 2, (bottom - top) / 2)
                                   .adjusted(-radius, -radius, radius, radius);
            QRectF layersAndShadows = layers.united(shadows);
            QRect source = layersAndShadows.toAlignedRect();
            shadowSourceArea =
                    new Rectangle(source.x(), source.y(), source.width(), source.height());
            layers.dispose();
            shadows.dispose();
            layersAndShadows.dispose();
            source.dispose();
        }
    }

    private Point layersTopLeft() {
        double x = Double.MAX_VALUE;
        double y = Double.MAX_VALUE;
        for (PositionedLayer positionedLayer : currentLayers) {
            x = Math.min(x, positionedLayer.topLeft().x());
            y = Math.min(y, positionedLayer.topLeft().y());
        }
        return new Point(x, y);
    }

    private class DrawnLayer {

        private Rectangle rectangle;
        private double layerSize;
        private IndicatorLayerConfiguration layer;
        private final QColor fillColor = new QColor();
        private GradientColor fillSweep;
        private final QColor strokeColor = new QColor();
        private GradientColor strokeSweep;
        private Rectangle sweepArea;
        private double scale;
        private Point subPixelOffset;
        private final Map<ImageKey, QImage> imageByKey = new HashMap<>();

        private record ImageKey(IndicatorLayerConfiguration layer, double layerSize, double scale,
                                int width, int height, int fillRgba, int strokeRgba,
                                Point subPixelOffset) {
        }

        void setRectangle(Rectangle rectangle) {
            this.rectangle = rectangle;
        }

        int x() {
            return rectangle.x();
        }

        int y() {
            return rectangle.y();
        }

        int width() {
            return rectangle.width();
        }

        int height() {
            return rectangle.height();
        }

        void setLayerSize(double layerSize) {
            this.layerSize = layerSize;
        }

        void setScale(double scale) {
            this.scale = scale;
        }

        void setSubPixelOffset(Point subPixelOffset) {
            this.subPixelOffset = subPixelOffset;
        }

        void setLayer(IndicatorLayerConfiguration layer) {
            this.layer = layer;
        }

        void setFill(int fillRgba, GradientColor fillSweep) {
            fillColor.setRgba(fillRgba);
            this.fillSweep = fillSweep;
        }

        void setStroke(int strokeRgba, GradientColor strokeSweep) {
            strokeColor.setRgba(strokeRgba);
            this.strokeSweep = strokeSweep;
        }

        private QBrush brush(QColor color, GradientColor sweep) {
            return IndicatorRenderer.brush(color, sweep, sweepArea);
        }

        void setSweepArea(Rectangle sweepArea) {
            this.sweepArea = sweepArea;
        }

        private static final List<Point> trianglePoints =
                List.of(new Point(0.5, 0), new Point(1, 1), new Point(0, 1));

        private static final List<Point> starPoints = starPoints();

        private static List<Point> starPoints() {
            List<Point> starPoints = new ArrayList<>();
            for (int i = 0; i < 10; i++) {
                double radius = i % 2 == 0 ? 1 : 0.4;
                double angle = -Math.PI / 2 + Math.PI * i / 5;
                starPoints.add(new Point(radius * Math.cos(angle), radius * Math.sin(angle)));
            }
            return List.copyOf(starPoints);
        }

        private record ShapeBox(double left, double top, double width, double height) {
        }

        /** The shape fills a box centered in the layer: size is the box's largest dimension
         *  and aspectRatio its width over its height. */
        private ShapeBox shapeBox() {
            double aspectRatio = aspectRatio(layer, scale);
            double boxWidth = aspectRatio >= 1 ? layerSize : layerSize * aspectRatio;
            double boxHeight = aspectRatio >= 1 ? layerSize / aspectRatio : layerSize;
            return new ShapeBox((width() - boxWidth) / 2, (height() - boxHeight) / 2, boxWidth,
                    boxHeight);
        }

        /** The shared path: valid until the next shape. */
        private QPainterPath shapePath() {
            ShapeBox box = shapeBox();
            double left = box.left();
            double top = box.top();
            double boxWidth = box.width();
            double boxHeight = box.height();
            QPainterPath path = sharedShapePath;
            path.clear();
            switch (layer.shape()) {
                case CIRCLE -> path.addEllipse(left, top, boxWidth, boxHeight);
                case RECTANGLE -> addRectangle(path, left, top, left + boxWidth, top + boxHeight);
                case TRIANGLE, STAR, PATH ->
                        addPolygon(path, corners(points(layer), left, top, boxWidth, boxHeight),
                                layer.borderRadius().cornerRadii().getFirst().length() * scale);
                case LINE -> {
                    path.moveTo(left, top + boxHeight / 2);
                    path.lineTo(left + boxWidth, top + boxHeight / 2);
                }
                case CROSS -> {
                    path.moveTo(left, top);
                    path.lineTo(left + boxWidth, top + boxHeight);
                    path.moveTo(left + boxWidth, top);
                    path.lineTo(left, top + boxHeight);
                }
                case TEXT -> {
                    path.addPath(textOutline(layer, scale));
                    path.translate(width() / 2.0, height() / 2.0);
                }
            }
            return path;
        }

        /** Moves and stretches the points so that the rectangle around them fills the shape's
         *  box: points can be written in any units. */
        private static List<Point> corners(List<Point> points, double left, double top,
                                           double width, double height) {
            Point min = minPoint(points);
            Point max = maxPoint(points);
            List<Point> corners = new ArrayList<>();
            for (Point point : points)
                corners.add(new Point(left + (point.x() - min.x()) / (max.x() - min.x()) * width,
                        top + (point.y() - min.y()) / (max.y() - min.y()) * height));
            return corners;
        }

        private static void addPolygon(QPainterPath path, List<Point> corners,
                                       double borderRadius) {
            for (int i = 0; i < corners.size(); i++) {
                Point previous = corners.get((i + corners.size() - 1) % corners.size());
                Point corner = corners.get(i);
                Point next = corners.get((i + 1) % corners.size());
                double toPrevious =
                        Math.hypot(previous.x() - corner.x(), previous.y() - corner.y());
                double toNext = Math.hypot(next.x() - corner.x(), next.y() - corner.y());
                double angle = Math.acos(((previous.x() - corner.x()) * (next.x() - corner.x()) +
                                          (previous.y() - corner.y()) * (next.y() - corner.y())) /
                                         (toPrevious * toNext));
                double cut = borderRadius == 0 ? 0 : Math.min(borderRadius / Math.tan(angle / 2),
                        Math.min(toPrevious, toNext) / 2);
                Point from = towards(corner, previous, cut);
                if (i == 0)
                    path.moveTo(from.x(), from.y());
                else
                    path.lineTo(from.x(), from.y());
                if (cut > 0) {
                    Point to = towards(corner, next, cut);
                    path.quadTo(corner.x(), corner.y(), to.x(), to.y());
                }
            }
            path.closeSubpath();
        }

        private static Point towards(Point from, Point to, double distance) {
            if (distance == 0)
                return from;
            double length = Math.hypot(to.x() - from.x(), to.y() - from.y());
            return new Point(from.x() + (to.x() - from.x()) * distance / length,
                    from.y() + (to.y() - from.y()) * distance / length);
        }

        private static List<Point> points(IndicatorLayerConfiguration layer) {
            return switch (layer.shape()) {
                case TRIANGLE -> trianglePoints;
                case STAR -> starPoints;
                default -> layer.points();
            };
        }

        private static Point minPoint(List<Point> points) {
            double x = Double.MAX_VALUE, y = Double.MAX_VALUE;
            for (Point point : points) {
                x = Math.min(x, point.x());
                y = Math.min(y, point.y());
            }
            return new Point(x, y);
        }

        private static Point maxPoint(List<Point> points) {
            double x = -Double.MAX_VALUE, y = -Double.MAX_VALUE;
            for (Point point : points) {
                x = Math.max(x, point.x());
                y = Math.max(y, point.y());
            }
            return new Point(x, y);
        }

        /**
         * Builds an open path tracing a portion of a closed shape's outline.
         * startAngle: 0 = top (12 o'clock), increases clockwise, in degrees.
         * lengthPercent: a fraction of the perimeter, negative going counterclockwise.
         * strokeAnchor: MIDDLE = expand symmetrically from startAngle.
         */
        private static QPainterPath partialPath(QPainterPath shapePath, double centerX,
                                                double centerY, double startAngle,
                                                double lengthPercent, StrokeAnchor strokeAnchor) {
            QTransform identity = new QTransform();
            QPolygonF polygon = shapePath.toFillPolygon(identity);
            identity.dispose();
            // A closed polygon: the last point repeats the first.
            List<Point> vertices = new ArrayList<>();
            double twiceSignedArea = 0;
            for (QPointF point : polygon) {
                vertices.add(new Point(point.x(), point.y()));
                if (vertices.size() > 1) {
                    Point previous = vertices.get(vertices.size() - 2);
                    twiceSignedArea += previous.x() * point.y() - point.x() * previous.y();
                }
            }
            polygon.dispose();
            // Clockwise on screen, so that a positive length goes clockwise whatever order a
            // path's points come in.
            if (twiceSignedArea < 0)
                Collections.reverse(vertices);
            double[] positions = new double[vertices.size()];
            for (int i = 1; i < vertices.size(); i++)
                positions[i] = positions[i - 1] + Math.hypot(
                        vertices.get(i).x() - vertices.get(i - 1).x(),
                        vertices.get(i).y() - vertices.get(i - 1).y());
            double totalLength = positions[vertices.size() - 1];
            // startAngle goes clockwise from 12 o'clock, a math angle counterclockwise from
            // 3 o'clock, and y grows downward on screen.
            double mathAngle = Math.toRadians(90 - startAngle);
            double anchorPosition = findAnchorPosition(centerX, centerY, Math.cos(mathAngle),
                    -Math.sin(mathAngle), vertices, positions);
            double length = Math.abs(lengthPercent) * totalLength;
            double start = strokeAnchor == StrokeAnchor.MIDDLE ? anchorPosition - length / 2 :
                    lengthPercent > 0 ? anchorPosition : anchorPosition - length;
            return tracePerimeter(vertices, positions, start, length);
        }

        /**
         * Finds the perimeter position (distance along the polygon's edges from vertex 0)
         * where a ray from center in direction (rayX, rayY) intersects the polygon.
         */
        private static double findAnchorPosition(double centerX, double centerY,
                                                 double rayX, double rayY,
                                                 List<Point> vertices, double[] positions) {
            double bestRayDistance = Double.MAX_VALUE;
            double bestPosition = 0;
            for (int i = 0; i < vertices.size() - 1; i++) {
                double edgeX = vertices.get(i + 1).x() - vertices.get(i).x();
                double edgeY = vertices.get(i + 1).y() - vertices.get(i).y();
                // Solve: center + rayDistance * ray = vertex + edgeFraction * edge
                double denominator = rayX * edgeY - rayY * edgeX;
                if (Math.abs(denominator) < 1e-12)
                    continue;
                double centerToVertexX = vertices.get(i).x() - centerX;
                double centerToVertexY = vertices.get(i).y() - centerY;
                double rayDistance =
                        (centerToVertexX * edgeY - centerToVertexY * edgeX) / denominator;
                double edgeFraction =
                        (centerToVertexX * rayY - centerToVertexY * rayX) / denominator;
                if (rayDistance > 1e-9 && edgeFraction >= -1e-9 && edgeFraction <= 1 + 1e-9 &&
                    rayDistance < bestRayDistance) {
                    bestRayDistance = rayDistance;
                    bestPosition = positions[i] + Math.max(0, Math.min(1, edgeFraction)) *
                                                  (positions[i + 1] - positions[i]);
                }
            }
            return bestPosition;
        }

        /** Traces the outline clockwise from a perimeter position over a length, going around
         *  past vertex 0 as needed. */
        private static QPainterPath tracePerimeter(List<Point> vertices, double[] positions,
                                                   double start, double length) {
            double totalLength = positions[positions.length - 1];
            double end = start + length;
            QPainterPath path = new QPainterPath();
            Point startPoint = perimeterPoint(vertices, positions, start);
            path.moveTo(startPoint.x(), startPoint.y());
            for (double lap = Math.floor(start / totalLength) * totalLength; lap < end;
                 lap += totalLength) {
                for (int i = 0; i < positions.length - 1; i++) {
                    double position = lap + positions[i];
                    if (position > start && position < end)
                        path.lineTo(vertices.get(i).x(), vertices.get(i).y());
                }
            }
            Point endPoint = perimeterPoint(vertices, positions, end);
            path.lineTo(endPoint.x(), endPoint.y());
            return path;
        }

        private static Point perimeterPoint(List<Point> vertices, double[] positions,
                                            double position) {
            double totalLength = positions[positions.length - 1];
            double wrapped = (position % totalLength + totalLength) % totalLength;
            int i = 0;
            while (i < positions.length - 2 && positions[i + 1] <= wrapped)
                i++;
            double fraction = (wrapped - positions[i]) / (positions[i + 1] - positions[i]);
            Point from = vertices.get(i);
            Point to = vertices.get(i + 1);
            return new Point(from.x() + fraction * (to.x() - from.x()),
                    from.y() + fraction * (to.y() - from.y()));
        }

        /** The edges of the rectangle shape. The shared path: valid until the next shape. */
        private QPainterPath edgesPath(Set<RectangleEdge> edges) {
            ShapeBox box = shapeBox();
            double left = box.left();
            double top = box.top();
            double right = left + box.width();
            double bottom = top + box.height();
            List<Double> radii = cornerRadii(right - left, bottom - top);
            List<Point> starts = List.of(new Point(left + radii.get(0), top),
                    new Point(right, top + radii.get(1)),
                    new Point(right - radii.get(2), bottom),
                    new Point(left, bottom - radii.get(3)));
            List<Point> ends = List.of(new Point(right - radii.get(1), top),
                    new Point(right, bottom - radii.get(2)),
                    new Point(left + radii.get(3), bottom),
                    new Point(left, top + radii.get(0)));
            List<Point> cornerTopLefts = List.of(new Point(right - 2 * radii.get(1), top),
                    new Point(right - 2 * radii.get(2), bottom - 2 * radii.get(2)),
                    new Point(left, bottom - 2 * radii.get(3)), new Point(left, top));
            RectangleEdge[] clockwiseEdges = RectangleEdge.values();
            int first = 0;
            while (!edges.contains(clockwiseEdges[first]) ||
                   edges.contains(clockwiseEdges[(first + 3) % 4]))
                first++;
            QPainterPath edgesPath = sharedEdgesPath;
            edgesPath.clear();
            for (int step = 0; step < 4; step++) {
                int index = (first + step) % 4;
                if (!edges.contains(clockwiseEdges[index]))
                    continue;
                if (step == 0 || !edges.contains(clockwiseEdges[(index + 3) % 4]))
                    edgesPath.moveTo(starts.get(index).x(), starts.get(index).y());
                edgesPath.lineTo(ends.get(index).x(), ends.get(index).y());
                if (step < 3 && edges.contains(clockwiseEdges[(index + 1) % 4]))
                    edgesPath.arcTo(cornerTopLefts.get(index).x(),
                            cornerTopLefts.get(index).y(), 2 * radii.get((index + 1) % 4),
                            2 * radii.get((index + 1) % 4), 90 - 90 * index, -90);
            }
            return edgesPath;
        }

        /** Whole dashes of whole pixels, with a gap before the first one and after the last one.
         *  The gaps have the same length, to a pixel. */
        private void setEdgeDashes(QPen pen, RectangleEdge edge, double strokeThickness) {
            ShapeBox box = shapeBox();
            List<Double> radii = cornerRadii(box.width(), box.height());
            double edgeLength = (edge.ordinal() % 2 == 0 ? box.width() : box.height()) -
                                radii.get(edge.ordinal()) - radii.get((edge.ordinal() + 1) % 4);
            IndicatorStroke stroke = layer.stroke();
            long dashLength = Math.max(1, Math.round(stroke.dashLength() * scale));
            double dashGap = stroke.dashGap() * scale;
            long dashCount = Math.max(1,
                    Math.round((edgeLength - dashGap) / (dashLength + dashGap)));
            double gapLength = Math.max(0, edgeLength - dashCount * dashLength) / (dashCount + 1);
            List<Double> dashPattern = new ArrayList<>();
            for (int dashIndex = 1; dashIndex <= dashCount; dashIndex++) {
                dashPattern.add(dashLength / strokeThickness);
                // The pattern starts again with the first dash: the last gap has the first one too.
                long gapEnd = Math.round((dashIndex + 1) * gapLength) +
                              (dashIndex == dashCount ? Math.round(gapLength) : 0);
                dashPattern.add((gapEnd - Math.round(dashIndex * gapLength)) / strokeThickness);
            }
            pen.setDashPattern(dashPattern);
            pen.setDashOffset((stroke.dashOffset() * scale - Math.round(gapLength)) /
                              strokeThickness);
        }

        /** As QPainterPath.addRoundedRect, with the radius of each corner. */
        private void addRectangle(QPainterPath path, double left, double top, double right,
                                  double bottom) {
            List<Double> radii = cornerRadii(right - left, bottom - top);
            path.moveTo(left, top + radii.get(0));
            addCorner(path, left, top, radii.get(0), 180);
            addCorner(path, right - 2 * radii.get(1), top, radii.get(1), 90);
            addCorner(path, right - 2 * radii.get(2), bottom - 2 * radii.get(2), radii.get(2), 0);
            addCorner(path, left, bottom - 2 * radii.get(3), radii.get(3), 270);
            path.closeSubpath();
        }

        /** Qt draws no arc in an empty rectangle. */
        private static void addCorner(QPainterPath path, double left, double top, double radius,
                                      double startAngle) {
            if (radius == 0)
                path.lineTo(left, top);
            else
                path.arcTo(left, top, 2 * radius, 2 * radius, startAngle, -90);
        }

        /** As in CSS: radii longer than their side all shrink by one factor. */
        private List<Double> cornerRadii(double width, double height) {
            List<Double> radii = layer.borderRadius().cornerRadii().stream()
                                      .map(cornerRadius -> cornerRadius.length() * scale)
                                      .toList();
            double factor = 1;
            for (int corner = 0; corner < 4; corner++) {
                double sideRadii = radii.get(corner) + radii.get((corner + 1) % 4);
                double side = corner % 2 == 0 ? width : height;
                if (sideRadii > side)
                    factor = Math.min(factor, side / sideRadii);
            }
            double cornerFactor = factor;
            return radii.stream().map(radius -> radius * cornerFactor).toList();
        }

        private void drawShape(QPainter painter, QColor fillColor, QColor strokeColor) {
            painter.save();
            painter.translate(subPixelOffset.x(), subPixelOffset.y());
            painter.translate(width() / 2.0, height() / 2.0);
            painter.rotate(layer.rotation());
            painter.translate(-width() / 2.0, -height() / 2.0);
            QPainterPath path = shapePath();
            if (fillColor.alpha() != 0) {
                painter.setPen(Qt.PenStyle.NoPen);
                painter.setBrush(brush(fillColor, fillSweep));
                painter.drawPath(path);
            }
            IndicatorStroke stroke = layer.stroke();
            double strokeThickness = stroke.thickness() * scale;
            if (strokeThickness > 0 && strokeColor.alpha() != 0 && stroke.lengthPercent() != 0) {
                QPen pen = sharedStrokePen;
                pen.setColor(strokeColor);
                if (strokeSweep != null)
                    pen.setBrush(strokeSweep.span() == GradientSpan.BOX ?
                            shapeBoxBrush(path, strokeColor, strokeSweep) :
                            brush(strokeColor, strokeSweep));
                pen.setWidthF(strokeThickness);
                pen.setJoinStyle(Qt.PenJoinStyle.MiterJoin);
                pen.setCapStyle(switch (stroke.cap()) {
                    case FLAT -> Qt.PenCapStyle.FlatCap;
                    case ROUND -> Qt.PenCapStyle.RoundCap;
                    case SQUARE -> Qt.PenCapStyle.SquareCap;
                });
                // Qt measures dashes in pen widths.
                if (stroke.dashed() && layer.shape() == IndicatorShape.RECTANGLE &&
                    stroke.edges().size() == 1)
                    setEdgeDashes(pen, stroke.edges().iterator().next(), strokeThickness);
                else if (stroke.dashed()) {
                    pen.setDashPattern(List.of(stroke.dashLength() * scale / strokeThickness,
                            stroke.dashGap() * scale / strokeThickness));
                    pen.setDashOffset(stroke.dashOffset() * scale / strokeThickness);
                }
                else
                    pen.setStyle(Qt.PenStyle.SolidLine);
                painter.setBrush(Qt.BrushStyle.NoBrush);
                if (layer.shape() == IndicatorShape.RECTANGLE &&
                    stroke.edges().size() < RectangleEdge.values().length) {
                    painter.setPen(pen);
                    painter.drawPath(edgesPath(stroke.edges()));
                }
                else if (Math.abs(stroke.lengthPercent()) >= 1 ||
                         !layer.shape().hasOneOutline()) {
                    painter.setPen(pen);
                    painter.drawPath(path);
                }
                else {
                    painter.setPen(pen);
                    QPainterPath strokePath = partialPath(path, width() / 2.0, height() / 2.0,
                            stroke.startAngle(), stroke.lengthPercent(), stroke.anchor());
                    painter.drawPath(strokePath);
                    strokePath.dispose();
                }
            }
            if (layer.shape() != IndicatorShape.TEXT && !layer.text().isEmpty()) {
                painter.translate(width() / 2.0, height() / 2.0);
                drawDocument(painter);
            }
            painter.restore();
        }

        private void drawDocument(QPainter painter) {
            QTextDocument document = textDocument(layer);
            QSizeF size = document.size();
            Double layerWidth = textKey(layer, 1).layerWidth();
            painter.scale(scale, scale);
            painter.translate(-(layerWidth == null ? size.width() : layerWidth) / 2,
                    documentTop(layer, scale));
            QAbstractTextDocumentLayout.PaintContext context =
                    new QAbstractTextDocumentLayout.PaintContext();
            document.documentLayout().draw(painter, context);
            if (layer.textCaretWidth() > 0) {
                QColor textColor = context.palette().color(QPalette.ColorRole.Text);
                drawCaret(painter, document, textColor);
                textColor.dispose();
            }
            context.dispose();
            size.dispose();
        }

        /** The rectangle of QTextLayout.drawCursor in a line of one font, in the color of the text
         *  at the caret: drawCursor inverts the pixels under it. Its edges are on the pixel grid:
         *  the pen position of a glyph can be a part of a pixel. */
        private void drawCaret(QPainter painter, QTextDocument document, QColor textColor) {
            for (QTextBlock block = document.begin(); block.isValid(); block = block.next())
                for (QTextBlock.iterator fragments = block.begin(); !fragments.atEnd();
                     fragments.next()) {
                    QTextFragment fragment = fragments.fragment();
                    QTextCharFormat format = fragment.charFormat();
                    if (format.anchorNames().contains(IndicatorLayerConfiguration.caretId)) {
                        int position = fragment.position() - block.position();
                        QTextLine line = block.layout().lineForTextPosition(position);
                        QRectF blockRect = document.documentLayout().blockBoundingRect(block);
                        QPointF glyph = line.glyphRuns(position, 1).getFirst().positions()
                                            .getFirst();
                        QRectF caret = new QRectF(blockRect.left() + glyph.x(),
                                blockRect.top() + line.y(), layer.textCaretWidth(),
                                line.ascent() + line.descent());
                        QTransform transform = painter.worldTransform();
                        QRectF pixelCaret = transform.mapRect(caret);
                        int left = (int) Math.round(pixelCaret.left());
                        int top = (int) Math.round(pixelCaret.top());
                        QRect roundedCaret = new QRect(left, top,
                                Math.max(1, (int) Math.round(pixelCaret.right()) - left),
                                (int) Math.round(pixelCaret.bottom()) - top);
                        QBrush foreground = format.foreground();
                        painter.save();
                        painter.resetTransform();
                        painter.fillRect(roundedCaret, foreground.style() == Qt.BrushStyle.NoBrush ?
                                textColor : foreground.color());
                        painter.restore();
                        foreground.dispose();
                        roundedCaret.dispose();
                        pixelCaret.dispose();
                        transform.dispose();
                        caret.dispose();
                        glyph.dispose();
                        blockRect.dispose();
                        format.dispose();
                        return;
                    }
                    format.dispose();
                }
        }

        void drawContent(QPainter painter, QColor fillColor, QColor strokeColor) {
            if (fillSweep != null || strokeSweep != null) {
                drawShape(painter, fillColor, strokeColor);
                return;
            }
            ImageKey key = new ImageKey(layer, layerSize, scale, width(), height(),
                    fillColor.rgba(), strokeColor.rgba(), subPixelOffset);
            QImage image = imageByKey.get(key);
            if (image == null) {
                imageByKey.entrySet().removeIf(entry -> {
                    if (entry.getKey().layer().equals(layer) &&
                        entry.getKey().layerSize() == layerSize &&
                        entry.getKey().width() == width() && entry.getKey().height() == height())
                        return false;
                    entry.getValue().dispose();
                    return true;
                });
                image = new QImage(width() + 2 * miterReach(), height() + 2 * miterReach(),
                        QImage.Format.Format_ARGB32_Premultiplied);
                image.fill(0);
                QPainter imagePainter = new QPainter(image);
                imagePainter.setRenderHint(QPainter.RenderHint.Antialiasing, true);
                imagePainter.translate(miterReach(), miterReach());
                drawShape(imagePainter, fillColor, strokeColor);
                imagePainter.end();
                imagePainter.dispose();
                imageByKey.put(key, image);
            }
            painter.drawImage(-miterReach(), -miterReach(), image);
        }

        private int miterReach() {
            return (int) Math.ceil(layer.stroke().thickness() * scale);
        }

        void draw(QPainter painter, boolean opaque) {
            painter.translate(x(), y());
            QColor drawnFillColor = opaque ? opaque(fillColor) : fillColor;
            QColor drawnStrokeColor = opaque ? opaque(strokeColor) : strokeColor;
            drawContent(painter, drawnFillColor, drawnStrokeColor);
            if (opaque) {
                drawnFillColor.dispose();
                drawnStrokeColor.dispose();
            }
            painter.translate(-x(), -y());
        }

        private static QColor opaque(QColor color) {
            return new QColor(color.red(), color.green(), color.blue());
        }
    }

}
