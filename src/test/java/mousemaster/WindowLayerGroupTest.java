package mousemaster;

import io.qt.gui.QImage;
import mousemaster.configuration.ConfigurationParser;
import mousemaster.indicator.IndicatorConfiguration;
import mousemaster.indicator.IndicatorLayerCopyKey;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.mode.Mode;
import mousemaster.mode.ModeMap;
import mousemaster.qt.QtManager;
import mousemaster.renderer.IndicatorRenderer;
import mousemaster.renderer.IndicatorRenderer.WindowLayerGroup;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class WindowLayerGroupTest {

    private static boolean qtAvailable;

    @BeforeAll
    static void initializeQt() {
        MousemasterApplication.tempDirectory =
                System.getProperty("java.io.tmpdir") + "/mousemaster-window-layer-group-test";
        try {
            QtManager.initialize();
        } catch (Throwable alreadyInitializedByAnotherTest) {
        }
        try {
            new QImage(1, 1, QImage.Format.Format_ARGB32_Premultiplied).dispose();
            qtAvailable = true;
        } catch (Throwable e) {
            qtAvailable = false;
        }
    }

    private static ModeMap modeMap(String... lines) {
        return ConfigurationParser.parse(List.of(lines),
                KeyboardLayout.keyboardLayoutFromName("00000409")).modeMap();
    }

    private static IndicatorConfiguration indicator(String... lines) {
        return modeMap(lines).get(Mode.IDLE_MODE_NAME).indicator();
    }

    private static String windowLayerGroups(IndicatorConfiguration indicator,
                                            Map<IndicatorLayerCopyKey, IndicatorConfiguration> indicatorByCopyKey,
                                            int overlayZ) {
        List<String> below = new ArrayList<>();
        List<String> above = new ArrayList<>();
        for (WindowLayerGroup windowLayerGroup : IndicatorRenderer.windowLayerGroups(indicator,
                indicatorByCopyKey, List.of(), Map.of(), Map.of(), overlayZ)) {
            List<String> windowImages = new ArrayList<>();
            for (IndicatorLayerCopyKey copyKey : windowLayerGroup.copyKeys())
                windowImages.add("copy of " + copyKey.layerName());
            for (IndicatorConfiguration windowIndicator : windowLayerGroup.indicators())
                windowImages.add(String.join("+", windowIndicator.layerByName().keySet()));
            (windowLayerGroup.belowOverlay() ? below : above).add(
                    (windowLayerGroup.followMouse() ? "*" : "") + String.join(",", windowImages));
        }
        return String.join(" ", below) + " | " + String.join(" ", above);
    }

    @Test
    void aLayerBelowTheZOfTheOverlayIsDrawnBelowTheOverlay() {
        IndicatorConfiguration indicator = indicator(
                "idle-mode.a-indicator.follows=false", "idle-mode.a-indicator.z=-1",
                "idle-mode.b-indicator.follows=false");
        assertEquals("a-indicator | b-indicator", windowLayerGroups(indicator, Map.of(), 0));
    }

    @Test
    void theZOfTheOverlayMovesTheOverlay() {
        IndicatorConfiguration indicator = indicator(
                "idle-mode.a-indicator.follows=false", "idle-mode.a-indicator.z=-1",
                "idle-mode.b-indicator.follows=false");
        assertEquals("a-indicator+b-indicator | ", windowLayerGroups(indicator, Map.of(), 1));
        assertEquals(" | a-indicator+b-indicator", windowLayerGroups(indicator, Map.of(), -1));
    }

    @Test
    void aLayerThatFollowsTheMouseIsOrderedByItsZLikeTheOthers() {
        IndicatorConfiguration indicator = indicator(
                "idle-mode.mouse-indicator.z=1",
                "idle-mode.a-indicator.follows=false",
                "idle-mode.below-indicator.z=-1");
        assertEquals("*below-indicator | a-indicator *mouse-indicator",
                windowLayerGroups(indicator, Map.of(), 0));
    }

    @Test
    void atEqualZALayerThatDoesNotFollowTheMouseIsAboveOneThatDoes() {
        IndicatorConfiguration indicator = indicator(
                "idle-mode.a-indicator.follows=false", "idle-mode.mouse-indicator.z=0");
        assertEquals(" | *mouse-indicator a-indicator", windowLayerGroups(indicator, Map.of(), 0));
    }

    @Test
    void aCopyIsDrawnBelowTheLayersOfItsWindow() {
        IndicatorConfiguration indicator = indicator(
                "idle-mode.a-indicator.follows=false", "idle-mode.a-indicator.z=-1",
                "idle-mode.b-indicator.follows=false", "idle-mode.b-indicator.z=-1");
        assertEquals("copy of a-indicator,a-indicator+b-indicator | ",
                windowLayerGroups(indicator, indicatorByCopyKey(indicator, "a-indicator"), 0));
    }

    @Test
    void aCopyIsDrawnBelowALayerThatFollowsTheMouse() {
        IndicatorConfiguration indicator = indicator("idle-mode.a-indicator.size=20");
        assertEquals(" | copy of a-indicator *a-indicator",
                windowLayerGroups(indicator, indicatorByCopyKey(indicator, "a-indicator"), 0));
    }

    @Test
    void aCopyWithAHigherZIsDrawnAboveALayer() {
        IndicatorConfiguration indicator = indicator(
                "idle-mode.a-indicator.follows=false", "idle-mode.a-indicator.z=-1",
                "idle-mode.b-indicator.follows=false", "idle-mode.b-indicator.z=-2");
        assertEquals("b-indicator copy of a-indicator,a-indicator | ",
                windowLayerGroups(indicator, indicatorByCopyKey(indicator, "a-indicator"), 0));
    }

    private static List<WindowLayerGroup> burstWindowLayerGroups(
            boolean burstFollowsMouse, List<WindowLayerGroup> drawnWindowLayerGroups) {
        return IndicatorRenderer.windowLayerGroups(indicator(
                "idle-mode.burst-indicator.follows=" + burstFollowsMouse,
                "idle-mode.burst-indicator.z=" + (burstFollowsMouse ? -1 : 0),
                "idle-mode.a-indicator.follows=false", "idle-mode.a-indicator.z=-2",
                "idle-mode.b-indicator.follows=false", "idle-mode.b-indicator.z=-1",
                "idle-mode.c-indicator.follows=false", "idle-mode.c-indicator.z=-1",
                "idle-mode.d-indicator.follows=false"),
                Map.of(), drawnWindowLayerGroups, Map.of(), Map.of(), 0);
    }

    @Test
    void aWindowLayerGroupGetsTheWindowThatDrewTheMostOfItsLayers() {
        List<WindowLayerGroup> windowLayerGroups = burstWindowLayerGroups(false,
                burstWindowLayerGroups(true, List.of()));
        assertEquals(List.of(1, 2), windowLayerGroups.stream()
                                                     .map(WindowLayerGroup::windowIndex)
                                                     .toList());
    }

    @Test
    void aWindowLayerGroupThatLosesItsWindowGetsTheFirstWindowNoGroupTakes() {
        List<WindowLayerGroup> windowLayerGroups = burstWindowLayerGroups(true,
                burstWindowLayerGroups(false, burstWindowLayerGroups(true, List.of())));
        assertEquals(List.of(0, 0, 1, 2), windowLayerGroups.stream()
                                                           .map(WindowLayerGroup::windowIndex)
                                                           .toList());
    }

    @Test
    void anIndicatorKeepsTheRendererThatDrewTheSameLayers() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        List<WindowLayerGroup> groupsWithFollowingBurst = burstWindowLayerGroups(true, List.of());
        Map<Set<String>, IndicatorRenderer> rendererByLayerNames =
                IndicatorRenderer.anchoredRendererByLayerNames(groupsWithFollowingBurst, Map.of());
        IndicatorRenderer dRenderer = rendererByLayerNames.get(Set.of("d-indicator"));
        List<WindowLayerGroup> groupsWithAnchoredBurst =
                burstWindowLayerGroups(false, groupsWithFollowingBurst);
        rendererByLayerNames = IndicatorRenderer.anchoredRendererByLayerNames(
                groupsWithAnchoredBurst, rendererByLayerNames);
        assertSame(dRenderer, rendererByLayerNames.get(Set.of("d-indicator")));
        IndicatorRenderer burstRenderer = rendererByLayerNames.get(Set.of("burst-indicator"));
        groupsWithFollowingBurst = burstWindowLayerGroups(true, groupsWithAnchoredBurst);
        rendererByLayerNames = IndicatorRenderer.anchoredRendererByLayerNames(
                groupsWithFollowingBurst, rendererByLayerNames);
        rendererByLayerNames = IndicatorRenderer.anchoredRendererByLayerNames(
                burstWindowLayerGroups(false, groupsWithFollowingBurst), rendererByLayerNames);
        assertSame(burstRenderer, rendererByLayerNames.get(Set.of("burst-indicator")));
    }

    private static Map<IndicatorLayerCopyKey, IndicatorConfiguration> indicatorByCopyKey(
            IndicatorConfiguration indicator, String layerName) {
        return Map.of(new IndicatorLayerCopyKey(layerName, 0), new IndicatorConfiguration(false,
                false, Map.of(layerName, indicator.layerByName().get(layerName))));
    }

    @Test
    void theZOfTheOverlayIsZeroByDefaultAndExtendedLikeTheOtherOverlayProperties() {
        ModeMap modeMap = modeMap("idle-mode.to.hint-mode=+f1", "hint-mode.to.idle-mode=+f2",
                "_base-mode.overlay.z=2", "hint-mode=_base-mode");
        assertEquals(0, modeMap.get(Mode.IDLE_MODE_NAME).hintMesh().z());
        assertEquals(2, modeMap.get("hint-mode").hintMesh().z());
    }

}
