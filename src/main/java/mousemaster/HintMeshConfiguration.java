package mousemaster;

import mousemaster.HintMeshKeys.HintMeshKeysBuilder;
import mousemaster.HintMeshStyle.HintMeshStyleBuilder;
import mousemaster.HintMeshType.HintMeshTypeBuilder;
import mousemaster.ScreenFilterMap.ScreenFilterMapBuilder;

public record HintMeshConfiguration(boolean enabled,
                                    boolean visible,
                                    boolean excludeFromCapture,
                                    boolean mouseFollowsTarget,
                                    boolean targetFollowsOverlayCenter,
                                    HintMeshType type,
                                    ScreenFilterMap<HintMeshKeys> keysByFilter,
                                    ScreenFilterMap<HintMeshStyle> styleByFilter,
                                    String modeAfterSelection,
                                    String savedPositionHistory,
                                    boolean eatUnusedSelectionKeys,
                                    String matchRegister,
                                    MatchCase matchCase,
                                    MatchSyntax matchSyntax,
                                    HintFilter filter,
                                    boolean cycleWrapEnabled,
                                    CycleComparison cycleComparison,
                                    int z) {

    public static class HintMeshConfigurationBuilder {
        private Boolean enabled;
        private Boolean visible;
        private Boolean excludeFromCapture;
        private Boolean mouseFollowsTarget;
        private Boolean targetFollowsOverlayCenter;
        private final HintMeshTypeBuilder type = new HintMeshTypeBuilder();
        private final ScreenFilterMapBuilder<HintMeshKeysBuilder, HintMeshKeys>
                keysByFilter = new ScreenFilterMapBuilder<>();
        private final ScreenFilterMapBuilder<HintMeshStyleBuilder, HintMeshStyle>
                styleByFilter = new ScreenFilterMapBuilder<>();
        private String modeAfterSelection;
        private String savedPositionHistory;
        private Boolean eatUnusedSelectionKeys;
        private String matchRegister;
        private MatchCase matchCase;
        private MatchSyntax matchSyntax;
        private HintFilter filter;
        private Boolean cycleWrapEnabled;
        private CycleComparison cycleComparison;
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

        public HintMeshConfigurationBuilder targetFollowsOverlayCenter(
                Boolean targetFollowsOverlayCenter) {
            this.targetFollowsOverlayCenter = targetFollowsOverlayCenter;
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

        public HintMeshConfigurationBuilder matchRegister(String matchRegister) {
            this.matchRegister = matchRegister;
            return this;
        }

        public HintMeshConfigurationBuilder matchCase(MatchCase matchCase) {
            this.matchCase = matchCase;
            return this;
        }

        public HintMeshConfigurationBuilder matchSyntax(MatchSyntax matchSyntax) {
            this.matchSyntax = matchSyntax;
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

        public HintMeshConfigurationBuilder cycleComparison(CycleComparison cycleComparison) {
            this.cycleComparison = cycleComparison;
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

        public Boolean targetFollowsOverlayCenter() {
            return targetFollowsOverlayCenter;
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

        public String matchRegister() {
            return matchRegister;
        }

        public MatchCase matchCase() {
            return matchCase;
        }

        public MatchSyntax matchSyntax() {
            return matchSyntax;
        }

        public HintFilter filter() {
            return filter;
        }

        public Boolean cycleWrapEnabled() {
            return cycleWrapEnabled;
        }

        public CycleComparison cycleComparison() {
            return cycleComparison;
        }

        public Integer z() {
            return z;
        }

        public HintMeshConfiguration build() {
            return new HintMeshConfiguration(enabled, visible, excludeFromCapture,
                    mouseFollowsTarget, targetFollowsOverlayCenter,
                    type.build(),
                    keysByFilter.build(HintMeshKeysBuilder::build),
                    styleByFilter.build(HintMeshStyleBuilder::build),
                    modeAfterSelection,
                    savedPositionHistory,
                    eatUnusedSelectionKeys, matchRegister, matchCase, matchSyntax,
                    filter, cycleWrapEnabled, cycleComparison, z);
        }

    }

}
