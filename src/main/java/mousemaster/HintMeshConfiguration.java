package mousemaster;

import mousemaster.HintMeshKeys.HintMeshKeysBuilder;
import mousemaster.HintMeshStyle.HintMeshStyleBuilder;
import mousemaster.HintMeshType.HintMeshTypeBuilder;
import mousemaster.RecognizedText.TextObject;
import mousemaster.ScreenFilterMap.ScreenFilterMapBuilder;

public record HintMeshConfiguration(boolean enabled,
                                    boolean visible,
                                    boolean excludeFromCapture,
                                    boolean mouseFollowsTarget,
                                    TargetFollows targetFollows,
                                    HintMeshType type,
                                    ScreenFilterMap<HintMeshKeys> keysByFilter,
                                    ScreenFilterMap<HintMeshStyle> styleByFilter,
                                    String modeAfterSelection,
                                    String savedPositionHistory,
                                    boolean eatUnusedSelectionKeys,
                                    String matchPattern,
                                    HintFilter filter,
                                    boolean cycleWrapEnabled,
                                    boolean bufferKeyEventsDuringScan,
                                    boolean rangeEnabled,
                                    TextObject rangeUnit,
                                    boolean rangeRectangleEnabled,
                                    boolean rangeEndIncluded,
                                    int z) {

    public static class HintMeshConfigurationBuilder {
        private Boolean enabled;
        private Boolean visible;
        private Boolean excludeFromCapture;
        private Boolean mouseFollowsTarget;
        private TargetFollows targetFollows;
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
        private Boolean bufferKeyEventsDuringScan;
        private Boolean rangeEnabled;
        private TextObject rangeUnit;
        private Boolean rangeRectangleEnabled;
        private Boolean rangeEndIncluded;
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

        public HintMeshConfigurationBuilder mouseFollowsTarget(Boolean mouseFollowsTarget) {
            this.mouseFollowsTarget = mouseFollowsTarget;
            return this;
        }

        public HintMeshConfigurationBuilder targetFollows(TargetFollows targetFollows) {
            this.targetFollows = targetFollows;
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

        public HintMeshConfigurationBuilder bufferKeyEventsDuringScan(
                Boolean bufferKeyEventsDuringScan) {
            this.bufferKeyEventsDuringScan = bufferKeyEventsDuringScan;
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

        public Boolean mouseFollowsTarget() {
            return mouseFollowsTarget;
        }

        public TargetFollows targetFollows() {
            return targetFollows;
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

        public Boolean bufferKeyEventsDuringScan() {
            return bufferKeyEventsDuringScan;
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

        public Integer z() {
            return z;
        }

        public HintMeshConfiguration build() {
            return new HintMeshConfiguration(enabled, visible, excludeFromCapture,
                    mouseFollowsTarget, targetFollows,
                    type.build(),
                    keysByFilter.build(HintMeshKeysBuilder::build),
                    styleByFilter.build(HintMeshStyleBuilder::build),
                    modeAfterSelection,
                    savedPositionHistory,
                    eatUnusedSelectionKeys, matchPattern, filter, cycleWrapEnabled,
                    bufferKeyEventsDuringScan, rangeEnabled, rangeUnit,
                    rangeRectangleEnabled, rangeEndIncluded, z);
        }

    }

}
