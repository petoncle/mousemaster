package mousemaster.hint;

import mousemaster.hint.HintMeshKeys.HintMeshKeysBuilder;
import mousemaster.hint.HintMeshStyle.HintMeshStyleBuilder;
import mousemaster.hint.HintMeshType.HintMeshTypeBuilder;
import mousemaster.ocr.RecognizedText.TextObject;
import mousemaster.register.Indent;
import mousemaster.register.Indent.IndentBuilder;
import mousemaster.register.Sort;
import mousemaster.register.Sort.SortBuilder;
import mousemaster.screen.ScreenFilter;
import mousemaster.screen.ScreenFilterMap;
import mousemaster.screen.ScreenFilterMap.ScreenFilterMapBuilder;

public record HintMeshConfiguration(boolean enabled,
                                    boolean visible,
                                    boolean excludeFromCapture,
                                    HintMeshType type,
                                    ScreenFilterMap<HintMeshKeys> keysByFilter,
                                    ScreenFilterMap<HintMeshStyle> styleByFilter,
                                    String modeAfterSelection,
                                    String savedPositionHistory,
                                    boolean eatUnusedSelectionKeys,
                                    String matchPattern,
                                    HintFilter filter,
                                    boolean cycleWrapEnabled,
                                    boolean bufferKeyEventsUntilScan,
                                    boolean rangeEnabled,
                                    TextObject rangeUnit,
                                    boolean rangeRectangleEnabled,
                                    boolean rangeEndIncluded,
                                    Indent indent,
                                    int textWidth,
                                    Sort sort,
                                    int z) {

    public static class HintMeshConfigurationBuilder {
        private Boolean enabled;
        private Boolean visible;
        private Boolean excludeFromCapture;
        private final HintMeshTypeBuilder type = new HintMeshTypeBuilder();
        private final ScreenFilterMapBuilder<HintMeshKeysBuilder, HintMeshKeys>
                keysByFilter = new ScreenFilterMapBuilder<>();
        private final ScreenFilterMapBuilder<HintMeshStyleBuilder, HintMeshStyle>
                styleByFilter = new ScreenFilterMapBuilder<>();
        private String modeAfterSelection;
        private String savedPositionHistory;
        private Boolean eatUnusedSelectionKeys;
        private String matchPattern;
        private HintFilter filter;
        private Boolean cycleWrapEnabled;
        private Boolean bufferKeyEventsUntilScan;
        private Boolean rangeEnabled;
        private TextObject rangeUnit;
        private Boolean rangeRectangleEnabled;
        private Boolean rangeEndIncluded;
        private final IndentBuilder indent = new IndentBuilder();
        private Integer textWidth;
        private final SortBuilder sort = new SortBuilder();
        private Integer z;

        public HintMeshConfigurationBuilder enabled(Boolean enabled) {
            this.enabled = enabled;
            return this;
        }

        public HintMeshConfigurationBuilder visible(Boolean visible) {
            this.visible = visible;
            return this;
        }

        public HintMeshConfigurationBuilder excludeFromCapture(Boolean excludeFromCapture) {
            this.excludeFromCapture = excludeFromCapture;
            return this;
        }

        public HintMeshKeysBuilder keys(ScreenFilter filter) {
            return keysByFilter.map()
                               .computeIfAbsent(filter,
                                       filter1 -> new HintMeshKeysBuilder());
        }

        public HintMeshStyleBuilder style(ScreenFilter filter) {
            return styleByFilter.map()
                                .computeIfAbsent(filter, filter1 -> new HintMeshStyleBuilder());
        }

        public HintMeshConfigurationBuilder savedPositionHistory(String savedPositionHistory) {
            this.savedPositionHistory = savedPositionHistory;
            return this;
        }

        public String savedPositionHistory() {
            return savedPositionHistory;
        }

        public HintMeshConfigurationBuilder modeAfterSelection(
                String modeAfterSelection) {
            this.modeAfterSelection = modeAfterSelection;
            return this;
        }

        public HintMeshConfigurationBuilder eatUnusedSelectionKeys(
                Boolean eatUnusedSelectionKeys) {
            this.eatUnusedSelectionKeys = eatUnusedSelectionKeys;
            return this;
        }

        public HintMeshConfigurationBuilder matchPattern(String matchPattern) {
            this.matchPattern = matchPattern;
            return this;
        }

        public HintMeshConfigurationBuilder filter(HintFilter filter) {
            this.filter = filter;
            return this;
        }

        public HintMeshConfigurationBuilder cycleWrapEnabled(Boolean cycleWrapEnabled) {
            this.cycleWrapEnabled = cycleWrapEnabled;
            return this;
        }

        public HintMeshConfigurationBuilder bufferKeyEventsUntilScan(
                Boolean bufferKeyEventsUntilScan) {
            this.bufferKeyEventsUntilScan = bufferKeyEventsUntilScan;
            return this;
        }

        public HintMeshConfigurationBuilder rangeEnabled(Boolean rangeEnabled) {
            this.rangeEnabled = rangeEnabled;
            return this;
        }

        public HintMeshConfigurationBuilder rangeUnit(TextObject rangeUnit) {
            this.rangeUnit = rangeUnit;
            return this;
        }

        public HintMeshConfigurationBuilder rangeRectangleEnabled(
                Boolean rangeRectangleEnabled) {
            this.rangeRectangleEnabled = rangeRectangleEnabled;
            return this;
        }

        public HintMeshConfigurationBuilder rangeEndIncluded(Boolean rangeEndIncluded) {
            this.rangeEndIncluded = rangeEndIncluded;
            return this;
        }

        public IndentBuilder indent() {
            return indent;
        }

        public HintMeshConfigurationBuilder textWidth(Integer textWidth) {
            this.textWidth = textWidth;
            return this;
        }

        public SortBuilder sort() {
            return sort;
        }

        public HintMeshConfigurationBuilder z(Integer z) {
            this.z = z;
            return this;
        }

        public HintMeshTypeBuilder type() {
            return type;
        }

        public Boolean enabled() {
            return enabled;
        }

        public Boolean visible() {
            return visible;
        }

        public Boolean excludeFromCapture() {
            return excludeFromCapture;
        }

        public ScreenFilterMapBuilder<HintMeshKeysBuilder, HintMeshKeys> keysByFilter() {
            return keysByFilter;
        }

        public ScreenFilterMapBuilder<HintMeshStyleBuilder, HintMeshStyle> styleByFilter() {
            return styleByFilter;
        }

        public String modeAfterSelection() {
            return modeAfterSelection;
        }

        public Boolean eatUnusedSelectionKeys() {
            return eatUnusedSelectionKeys;
        }

        public String matchPattern() {
            return matchPattern;
        }

        public HintFilter filter() {
            return filter;
        }

        public Boolean cycleWrapEnabled() {
            return cycleWrapEnabled;
        }

        public Boolean bufferKeyEventsUntilScan() {
            return bufferKeyEventsUntilScan;
        }

        public Boolean rangeEnabled() {
            return rangeEnabled;
        }

        public TextObject rangeUnit() {
            return rangeUnit;
        }

        public Boolean rangeRectangleEnabled() {
            return rangeRectangleEnabled;
        }

        public Boolean rangeEndIncluded() {
            return rangeEndIncluded;
        }

        public Integer textWidth() {
            return textWidth;
        }

        public Integer z() {
            return z;
        }

        public HintMeshConfiguration build() {
            return new HintMeshConfiguration(enabled, visible, excludeFromCapture,
                    type.build(),
                    keysByFilter.build(HintMeshKeysBuilder::build),
                    styleByFilter.build(HintMeshStyleBuilder::build),
                    modeAfterSelection,
                    savedPositionHistory,
                    eatUnusedSelectionKeys, matchPattern, filter, cycleWrapEnabled,
                    bufferKeyEventsUntilScan, rangeEnabled, rangeUnit,
                    rangeRectangleEnabled, rangeEndIncluded, indent.build(), textWidth,
                    sort.build(), z);
        }

    }

}
