package mousemaster.hint;

import mousemaster.hint.HintGridShape.HintGridShapeBuilder;
import mousemaster.ocr.OcrEngine;
import mousemaster.ocr.OcrUnit;
import mousemaster.screen.Area;
import mousemaster.screen.ScreenFilter;
import mousemaster.screen.ScreenFilterMap;
import mousemaster.screen.ScreenFilterMap.ScreenFilterMapBuilder;

import java.util.Locale;
import java.util.function.Function;

public record HintMeshType(HintMeshTypeType type, Area area,
                           ScreenFilterMap<HintGridShape> gridShapeByFilter,
                           UiHintOrder order, LabelLength labelLength,
                           boolean sameKeyLabelsFirst, int density, double minSize,
                           OcrUnit unit, BoxCenter boxCenter, Locale language,
                           OcrEngine engine, String positionHistoryName) {

    public HintGridShape shape(ScreenFilter filter) {
        HintGridShape shape = gridShapeByFilter.get(filter);
        if (shape != null)
            return shape;
        return gridShapeByFilter.get(
                ScreenFilter.AnyScreenFilter.ANY_SCREEN_FILTER);
    }

    public enum HintMeshTypeType {

        GRID, POSITION_HISTORY, UI_ACCESSIBILITY, UI_VISION, UI_OCR;

        public boolean isUiHint() {
            return this == UI_ACCESSIBILITY || this == UI_VISION || this == UI_OCR;
        }

    }

    public enum BoxCenter {

        CELL_CENTER, NEXT_CHARACTER

    }

    public record TypeChange(HintMeshTypeType type, String positionHistoryName)
            implements Function<HintMeshType, HintMeshType> {

        @Override
        public HintMeshType apply(HintMeshType hintMeshType) {
            return new HintMeshType(type, hintMeshType.area, hintMeshType.gridShapeByFilter,
                    hintMeshType.order, hintMeshType.labelLength,
                    hintMeshType.sameKeyLabelsFirst, hintMeshType.density,
                    hintMeshType.minSize, hintMeshType.unit, hintMeshType.boxCenter,
                    hintMeshType.language, hintMeshType.engine,
                    positionHistoryName == null ? hintMeshType.positionHistoryName :
                            positionHistoryName);
        }

    }

    public static class HintMeshTypeBuilder {

        private HintMeshTypeType type;
        private Area.AreaBuilder
                area = new Area.AreaBuilder();
        private UiHintOrder uiOrder;
        private LabelLength labelLength;
        private Boolean sameKeyLabelsFirst;
        private Integer visionDensity;
        private Double visionMinSize;
        private OcrUnit ocrUnit;
        private BoxCenter boxCenter;
        private Locale ocrLanguage;
        private OcrEngine ocrEngine;
        private String positionHistoryName;
        private final ScreenFilterMapBuilder<HintGridShapeBuilder, HintGridShape>
                gridShapeByFilter;

        public HintMeshTypeBuilder() {
            this.gridShapeByFilter = new ScreenFilterMapBuilder<>();
        }

        public HintMeshTypeType type() {
            return type;
        }

        public Area.AreaBuilder area() {
            return area;
        }

        public Integer visionDensity() {
            return visionDensity;
        }

        public HintMeshTypeBuilder visionDensity(Integer visionDensity) {
            this.visionDensity = visionDensity;
            return this;
        }

        public Double visionMinSize() {
            return visionMinSize;
        }

        public HintMeshTypeBuilder visionMinSize(Double visionMinSize) {
            this.visionMinSize = visionMinSize;
            return this;
        }

        public OcrUnit ocrUnit() {
            return ocrUnit;
        }

        public HintMeshTypeBuilder ocrUnit(OcrUnit ocrUnit) {
            this.ocrUnit = ocrUnit;
            return this;
        }

        public BoxCenter boxCenter() {
            return boxCenter;
        }

        public HintMeshTypeBuilder boxCenter(BoxCenter boxCenter) {
            this.boxCenter = boxCenter;
            return this;
        }

        public Locale ocrLanguage() {
            return ocrLanguage;
        }

        public HintMeshTypeBuilder ocrLanguage(Locale ocrLanguage) {
            this.ocrLanguage = ocrLanguage;
            return this;
        }

        public OcrEngine ocrEngine() {
            return ocrEngine;
        }

        public HintMeshTypeBuilder ocrEngine(OcrEngine ocrEngine) {
            this.ocrEngine = ocrEngine;
            return this;
        }

        public UiHintOrder uiOrder() {
            return uiOrder;
        }

        public HintMeshTypeBuilder uiOrder(UiHintOrder uiOrder) {
            this.uiOrder = uiOrder;
            return this;
        }

        public LabelLength labelLength() {
            return labelLength;
        }

        public HintMeshTypeBuilder labelLength(LabelLength labelLength) {
            this.labelLength = labelLength;
            return this;
        }

        public Boolean sameKeyLabelsFirst() {
            return sameKeyLabelsFirst;
        }

        public HintMeshTypeBuilder sameKeyLabelsFirst(Boolean sameKeyLabelsFirst) {
            this.sameKeyLabelsFirst = sameKeyLabelsFirst;
            return this;
        }

        public String positionHistoryName() {
            return positionHistoryName;
        }

        public HintMeshTypeBuilder positionHistoryName(String positionHistoryName) {
            this.positionHistoryName = positionHistoryName;
            return this;
        }

        public HintGridShapeBuilder gridShape(ScreenFilter filter) {
            return gridShapeByFilter.map().computeIfAbsent(filter,
                    filter1 -> new HintGridShapeBuilder());
        }

        public ScreenFilterMapBuilder<HintGridShapeBuilder, HintGridShape> gridShapeByFilter() {
            return gridShapeByFilter;
        }

        public HintMeshTypeBuilder type(HintMeshTypeType type) {
            this.type = type;
            return this;
        }

        public HintMeshType build() {
            if (uiOrder == UiHintOrder.READING && type != HintMeshTypeType.UI_OCR)
                throw new IllegalArgumentException("Invalid overlay.ui-order=reading: " +
                                                   "only a ui-ocr overlay has a reading order");
            if (boxCenter == BoxCenter.NEXT_CHARACTER && type != HintMeshTypeType.UI_OCR)
                throw new IllegalArgumentException("Invalid overlay.box-center=next-character: " +
                                                   "only a ui-ocr overlay has characters");
            return new HintMeshType(type, area.build(),
                    gridShapeByFilter.build(HintGridShapeBuilder::build), uiOrder,
                    labelLength, sameKeyLabelsFirst, visionDensity, visionMinSize, ocrUnit,
                    boxCenter, ocrLanguage, ocrEngine, positionHistoryName);
        }
    }

}
