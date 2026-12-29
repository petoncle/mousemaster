package mousemaster.indicator;

import mousemaster.indicator.IndicatorStroke.IndicatorStrokeBuilder;
import mousemaster.ocr.RecognizedText.TextObject;
import mousemaster.screen.Area;
import mousemaster.screen.Area.AreaBuilder;
import mousemaster.screen.Point;
import mousemaster.style.BorderRadius;
import mousemaster.style.Color;
import mousemaster.style.FontVerticalAlignment;
import mousemaster.style.FontWeight;
import mousemaster.style.Shadow;
import mousemaster.style.Shadow.ShadowBuilder;

import java.util.List;
import java.util.Map;

public record IndicatorLayerConfiguration(boolean enabled, int z,
                                          IndicatorShape shape, double size,
                                          double aspectRatio, BorderRadius borderRadius,
                                          List<Point> points, double x, double y,
                                          double distance, double angle,
                                          double rotation, Color fillColor,
                                          double fillOpacity,
                                          IndicatorStroke stroke, Shadow shadow,
                                          String text, String fontName, double fontSize,
                                          FontWeight fontWeight,
                                          FontVerticalAlignment fontVerticalAlignment,
                                          String textStyleSheet, double textMinWidth,
                                          Double textMaxWidth, TextEllipsis textEllipsis,
                                          String textEllipsisText, int textCaretWidth,
                                          IndicatorPosition position,
                                          PositionAnchor positionAnchor,
                                          IndicatorPosition endPosition,
                                          PositionAnchor endPositionAnchor,
                                          Area area, boolean follows) {

    public static final Map<String, TextObject> textObjectByPlaceholder = Map.of(
            "{targetcharacter}", TextObject.CHARACTER, "{targetword}", TextObject.WORD,
            "{targetlongword}", TextObject.LONG_WORD, "{targetline}", TextObject.LINE,
            "{targetsentence}", TextObject.SENTENCE);
    public static final String multiplierPlaceholder = "{multiplier}";
    public static final String fieldTextPlaceholder = "{fieldtext}";
    public static final String fieldErrorPlaceholder = "{fielderror}";
    public static final String fieldStartTag = "<span class=field>";
    public static final String caretId = "caret";
    public static final String caretStartTag = "<span id=" + caretId + ">";
    public static final String matchIndexPlaceholder = "{matchindex}";
    public static final String matchCountPlaceholder = "{matchcount}";
    public static final String savedHintCountPlaceholder = "{savedhintcount}";
    public static final String rangeSizePlaceholder = "{rangesize}";
    public static final String recordingKeyPlaceholder = "{recordingkey}";
    public static final String playKeyPlaceholder = "{playkey}";
    public static final String playPercentPlaceholder = "{playpercent}";
    public static final String copiedTextPlaceholder = "{copiedtext}";
    public static final String openedTextKeyPlaceholder = "{openedtextkey}";

    public static boolean isRegisterPlaceholder(String placeholder) {
        return placeholder.startsWith("{") && placeholder.endsWith("-register}");
    }

    public static boolean isBuiltInPlaceholder(String placeholder) {
        return textObjectByPlaceholder.containsKey(placeholder) ||
               isRegisterPlaceholder(placeholder) ||
               placeholder.equals(multiplierPlaceholder) ||
               placeholder.equals(fieldTextPlaceholder) ||
               placeholder.equals(fieldErrorPlaceholder) ||
               placeholder.equals(matchIndexPlaceholder) ||
               placeholder.equals(matchCountPlaceholder) ||
               placeholder.equals(savedHintCountPlaceholder) ||
               placeholder.equals(rangeSizePlaceholder) ||
               placeholder.equals(recordingKeyPlaceholder) ||
               placeholder.equals(playKeyPlaceholder) ||
               placeholder.equals(playPercentPlaceholder) ||
               placeholder.equals(copiedTextPlaceholder) ||
               placeholder.equals(openedTextKeyPlaceholder);
    }

    public List<IndicatorPosition> positions() {
        return endPosition == null ? List.of(position) : List.of(position, endPosition);
    }

    public boolean followMouse() {
        List<IndicatorPosition> positions = positions();
        return follows && area.size().source() == null &&
               !positions.contains(IndicatorPosition.PointIndicatorPosition.TARGET) &&
               positions.stream().noneMatch(IndicatorPosition.targetCellPositions::contains) &&
               positions.stream().noneMatch(IndicatorPosition.activeWindowCornerPositions::contains) &&
               !positions.contains(IndicatorPosition.PointIndicatorPosition.LAST_SELECTED_HINT) &&
               !positions.contains(IndicatorPosition.PointIndicatorPosition.ACTIVE_WINDOW_CENTER) &&
               !positions.contains(IndicatorPosition.PointIndicatorPosition.LAST_OVERLAY_AREA_CENTER) &&
               positions.stream().noneMatch(
                       IndicatorPosition.PositionHistoryIndicatorPosition.class::isInstance);
    }

    /** Whether followMouse() reads the field at the path. */
    public static boolean followMouseReads(List<String> fieldNames) {
        return List.of(List.of("position"), List.of("endPosition"),
                List.of("area", "size", "source"), List.of("follows")).contains(fieldNames);
    }

    public IndicatorLayerConfigurationBuilder builder() {
        return new IndicatorLayerConfigurationBuilder(this);
    }

    public static class IndicatorLayerConfigurationBuilder {

        private Boolean enabled;
        private Integer z;
        private Double size;
        private IndicatorShape shape;
        private Double aspectRatio;
        private BorderRadius borderRadius;
        private List<Point> points;
        private Double x;
        private Double y;
        private Double distance;
        private Double angle;
        private Double rotation;
        private Color fillColor;
        private Double fillOpacity;
        private IndicatorStrokeBuilder stroke = new IndicatorStrokeBuilder();
        private ShadowBuilder shadow = new ShadowBuilder();
        private String text;
        private String fontName;
        private Double fontSize;
        private FontWeight fontWeight;
        private FontVerticalAlignment fontVerticalAlignment;
        private String textStyleSheet;
        private Double textMinWidth;
        private Double textMaxWidth;
        private TextEllipsis textEllipsis;
        private String textEllipsisText;
        private Integer textCaretWidth;
        private IndicatorPosition position;
        private PositionAnchor positionAnchor;
        private IndicatorPosition endPosition;
        private PositionAnchor endPositionAnchor;
        private AreaBuilder area = new AreaBuilder();
        private Boolean follows;

        public IndicatorLayerConfigurationBuilder() {
        }

        public IndicatorLayerConfigurationBuilder(IndicatorLayerConfiguration layer) {
            this.enabled = layer.enabled;
            this.z = layer.z;
            this.size = layer.size;
            this.shape = layer.shape;
            this.aspectRatio = layer.aspectRatio;
            this.borderRadius = layer.borderRadius;
            this.points = layer.points;
            this.x = layer.x;
            this.y = layer.y;
            this.distance = layer.distance;
            this.angle = layer.angle;
            this.rotation = layer.rotation;
            this.fillColor = layer.fillColor;
            this.fillOpacity = layer.fillOpacity;
            this.stroke = new IndicatorStrokeBuilder(layer.stroke);
            this.shadow = new ShadowBuilder(layer.shadow);
            this.text = layer.text;
            this.fontName = layer.fontName;
            this.fontSize = layer.fontSize;
            this.fontWeight = layer.fontWeight;
            this.fontVerticalAlignment = layer.fontVerticalAlignment;
            this.textStyleSheet = layer.textStyleSheet;
            this.textMinWidth = layer.textMinWidth;
            this.textMaxWidth = layer.textMaxWidth;
            this.textEllipsis = layer.textEllipsis;
            this.textEllipsisText = layer.textEllipsisText;
            this.textCaretWidth = layer.textCaretWidth;
            this.position = layer.position;
            this.positionAnchor = layer.positionAnchor;
            this.endPosition = layer.endPosition;
            this.endPositionAnchor = layer.endPositionAnchor;
            this.area = layer.area.builder();
            this.follows = layer.follows;
        }

        public IndicatorLayerConfigurationBuilder enabled(boolean enabled) {
            this.enabled = enabled;
            return this;
        }

        public Boolean enabled() {
            return enabled;
        }

        public IndicatorLayerConfigurationBuilder z(int z) {
            this.z = z;
            return this;
        }

        public Integer z() {
            return z;
        }

        public IndicatorLayerConfigurationBuilder size(double size) {
            this.size = size;
            return this;
        }

        public Double size() {
            return size;
        }

        public IndicatorLayerConfigurationBuilder shape(IndicatorShape shape) {
            this.shape = shape;
            return this;
        }

        public IndicatorShape shape() {
            return shape;
        }

        public IndicatorLayerConfigurationBuilder aspectRatio(double aspectRatio) {
            this.aspectRatio = aspectRatio;
            return this;
        }

        public Double aspectRatio() {
            return aspectRatio;
        }

        public IndicatorLayerConfigurationBuilder borderRadius(BorderRadius borderRadius) {
            this.borderRadius = borderRadius;
            return this;
        }

        public BorderRadius borderRadius() {
            return borderRadius;
        }

        public IndicatorLayerConfigurationBuilder points(List<Point> points) {
            this.points = points;
            return this;
        }

        public List<Point> points() {
            return points;
        }

        public IndicatorLayerConfigurationBuilder x(double x) {
            this.x = x;
            return this;
        }

        public Double x() {
            return x;
        }

        public IndicatorLayerConfigurationBuilder y(double y) {
            this.y = y;
            return this;
        }

        public Double y() {
            return y;
        }

        public IndicatorLayerConfigurationBuilder distance(double distance) {
            this.distance = distance;
            return this;
        }

        public Double distance() {
            return distance;
        }

        public IndicatorLayerConfigurationBuilder angle(double angle) {
            this.angle = angle;
            return this;
        }

        public Double angle() {
            return angle;
        }

        public IndicatorLayerConfigurationBuilder rotation(double rotation) {
            this.rotation = rotation;
            return this;
        }

        public Double rotation() {
            return rotation;
        }

        public IndicatorLayerConfigurationBuilder fillColor(Color fillColor) {
            this.fillColor = fillColor;
            return this;
        }

        public Color fillColor() {
            return fillColor;
        }

        public IndicatorLayerConfigurationBuilder fillOpacity(double fillOpacity) {
            this.fillOpacity = fillOpacity;
            return this;
        }

        public Double fillOpacity() {
            return fillOpacity;
        }

        public IndicatorStrokeBuilder stroke() {
            return stroke;
        }

        public ShadowBuilder shadow() {
            return shadow;
        }

        public IndicatorLayerConfigurationBuilder text(String text) {
            this.text = text;
            return this;
        }

        public String text() {
            return text;
        }

        public IndicatorLayerConfigurationBuilder fontName(String fontName) {
            this.fontName = fontName;
            return this;
        }

        public String fontName() {
            return fontName;
        }

        public IndicatorLayerConfigurationBuilder fontSize(double fontSize) {
            this.fontSize = fontSize;
            return this;
        }

        public Double fontSize() {
            return fontSize;
        }

        public IndicatorLayerConfigurationBuilder fontWeight(FontWeight fontWeight) {
            this.fontWeight = fontWeight;
            return this;
        }

        public FontWeight fontWeight() {
            return fontWeight;
        }

        public IndicatorLayerConfigurationBuilder fontVerticalAlignment(
                FontVerticalAlignment fontVerticalAlignment) {
            this.fontVerticalAlignment = fontVerticalAlignment;
            return this;
        }

        public FontVerticalAlignment fontVerticalAlignment() {
            return fontVerticalAlignment;
        }

        public IndicatorLayerConfigurationBuilder textStyleSheet(String textStyleSheet) {
            this.textStyleSheet = textStyleSheet;
            return this;
        }

        public String textStyleSheet() {
            return textStyleSheet;
        }

        public IndicatorLayerConfigurationBuilder textMinWidth(double textMinWidth) {
            this.textMinWidth = textMinWidth;
            return this;
        }

        public Double textMinWidth() {
            return textMinWidth;
        }

        public IndicatorLayerConfigurationBuilder textMaxWidth(Double textMaxWidth) {
            this.textMaxWidth = textMaxWidth;
            return this;
        }

        public Double textMaxWidth() {
            return textMaxWidth;
        }

        public IndicatorLayerConfigurationBuilder textEllipsis(TextEllipsis textEllipsis) {
            this.textEllipsis = textEllipsis;
            return this;
        }

        public TextEllipsis textEllipsis() {
            return textEllipsis;
        }

        public IndicatorLayerConfigurationBuilder textEllipsisText(String textEllipsisText) {
            this.textEllipsisText = textEllipsisText;
            return this;
        }

        public String textEllipsisText() {
            return textEllipsisText;
        }

        public IndicatorLayerConfigurationBuilder textCaretWidth(int textCaretWidth) {
            this.textCaretWidth = textCaretWidth;
            return this;
        }

        public Integer textCaretWidth() {
            return textCaretWidth;
        }

        public IndicatorLayerConfigurationBuilder position(IndicatorPosition position) {
            this.position = position;
            return this;
        }

        public IndicatorPosition position() {
            return position;
        }

        public IndicatorLayerConfigurationBuilder positionAnchor(PositionAnchor positionAnchor) {
            this.positionAnchor = positionAnchor;
            return this;
        }

        public PositionAnchor positionAnchor() {
            return positionAnchor;
        }

        public IndicatorLayerConfigurationBuilder endPosition(IndicatorPosition endPosition) {
            this.endPosition = endPosition;
            return this;
        }

        public IndicatorPosition endPosition() {
            return endPosition;
        }

        public IndicatorLayerConfigurationBuilder endPositionAnchor(
                PositionAnchor endPositionAnchor) {
            this.endPositionAnchor = endPositionAnchor;
            return this;
        }

        public PositionAnchor endPositionAnchor() {
            return endPositionAnchor;
        }

        public AreaBuilder area() {
            return area;
        }

        public IndicatorLayerConfigurationBuilder follows(boolean follows) {
            this.follows = follows;
            return this;
        }

        public Boolean follows() {
            return follows;
        }

        public void extend(IndicatorLayerConfigurationBuilder parent) {
            if (enabled == null) enabled = parent.enabled;
            if (z == null) z = parent.z;
            if (size == null) size = parent.size;
            if (shape == null) shape = parent.shape;
            if (aspectRatio == null) aspectRatio = parent.aspectRatio;
            if (borderRadius == null) borderRadius = parent.borderRadius;
            if (points == null) points = parent.points;
            if (x == null) x = parent.x;
            if (y == null) y = parent.y;
            if (distance == null) distance = parent.distance;
            if (angle == null) angle = parent.angle;
            if (rotation == null) rotation = parent.rotation;
            if (fillColor == null) fillColor = parent.fillColor;
            if (fillOpacity == null) fillOpacity = parent.fillOpacity;
            stroke.extend(parent.stroke);
            shadow.extend(parent.shadow);
            if (text == null) text = parent.text;
            if (fontName == null) fontName = parent.fontName;
            if (fontSize == null) fontSize = parent.fontSize;
            if (fontWeight == null) fontWeight = parent.fontWeight;
            if (fontVerticalAlignment == null) fontVerticalAlignment = parent.fontVerticalAlignment;
            if (textStyleSheet == null) textStyleSheet = parent.textStyleSheet;
            if (textMinWidth == null) textMinWidth = parent.textMinWidth;
            if (textMaxWidth == null) textMaxWidth = parent.textMaxWidth;
            if (textEllipsis == null) textEllipsis = parent.textEllipsis;
            if (textEllipsisText == null) textEllipsisText = parent.textEllipsisText;
            if (textCaretWidth == null) textCaretWidth = parent.textCaretWidth;
            if (position == null) position = parent.position;
            if (positionAnchor == null) positionAnchor = parent.positionAnchor;
            if (endPosition == null) endPosition = parent.endPosition;
            if (endPositionAnchor == null) endPositionAnchor = parent.endPositionAnchor;
            area.extend(parent.area);
            if (follows == null) follows = parent.follows;
        }

        public IndicatorLayerConfiguration build() {
            return new IndicatorLayerConfiguration(enabled, z, shape, size, aspectRatio,
                    borderRadius, points, x, y, distance, angle, rotation, fillColor, fillOpacity,
                    stroke.build(), shadow.build(),
                    text, fontName, fontSize, fontWeight, fontVerticalAlignment, textStyleSheet,
                    textMinWidth, textMaxWidth, textEllipsis,
                    textEllipsisText, textCaretWidth,
                    position,
                    positionAnchor, endPosition, endPositionAnchor, area.build(), follows);
        }
    }
}
