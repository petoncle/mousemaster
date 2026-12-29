package mousemaster.configuration;

import mousemaster.hint.HintCellSizing;
import mousemaster.hint.HintGridShape;
import mousemaster.hint.HintMeshConfiguration;
import mousemaster.hint.HintMeshStyle;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.mode.Mode;
import mousemaster.mouse.Follows;
import mousemaster.screen.AreaCenter;
import mousemaster.screen.AreaSizeSource;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;
import mousemaster.screen.ScreenFilter;
import mousemaster.screen.ScreenFilter.AnyScreenFilter;
import mousemaster.style.Color;
import mousemaster.style.GradientColor;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The deprecated grid properties are rewritten as hint properties. */
class DeprecatedGridTest {

    private static Mode mode(String modeName, String... lines) {
        return ConfigurationParser.parse(List.of(lines),
                                          KeyboardLayout.keyboardLayoutFromName("00000409"))
                                  .modeMap().get(modeName);
    }

    private static HintMeshConfiguration hint(String modeName, String... lines) {
        return mode(modeName, lines).hintMesh();
    }

    private static HintGridShape layout(HintMeshConfiguration hint) {
        return hint.type().shape(
                ScreenFilter.of(new Screen(new Rectangle(0, 0, 1920, 1080), 96, 1)));
    }

    private static HintMeshStyle style(HintMeshConfiguration hint) {
        return hint.styleByFilter().get(AnyScreenFilter.ANY_SCREEN_FILTER);
    }

    @Test
    void aGridModeKeepsTheGridDefaults() {
        Mode mode = mode("grid-mode", "idle-mode.to.grid-mode=+g",
                "grid-mode.grid.area=active-window");
        HintMeshConfiguration hint = mode.hintMesh();
        assertTrue(hint.enabled());
        assertFalse(hint.visible());
        assertEquals(Follows.NONE, mode.mouse().follows());
        assertEquals(Follows.NONE, mode.target().follows());
        assertEquals(AreaSizeSource.ACTIVE_WINDOW,
                hint.type().area().size().source());
        assertEquals(HintCellSizing.HintCellSizingType.FIT, layout(hint).cellSizing().type());
        assertEquals(2, layout(hint).maxRowCount());
        assertEquals(2, layout(hint).maxColumnCount());
        assertEquals(List.of(), hint.keysByFilter().get(AnyScreenFilter.ANY_SCREEN_FILTER)
                                    .selectionKeys());
        assertEquals(GradientColor.parse("#FF0000"), style(hint).boxColor());
        assertEquals(0.1, style(hint).boxOpacity());
        assertEquals(Color.parse("#FF0000"), style(hint).boxBorderColor());
        assertEquals(1, style(hint).boxBorderOpacity());
    }

    @Test
    void theGridPropertiesBecomeHintProperties() {
        Mode mode = mode("grid-mode", "idle-mode.to.grid-mode=+g",
                "grid-mode.grid.row-count=1",
                "grid-mode.grid.column-count=3",
                "grid-mode.grid.line-visible=true",
                "grid-mode.grid.line-color=#00FF00",
                "grid-mode.grid.background-opacity=0",
                "grid-mode.grid.synchronization=mouse-follows-grid-center");
        HintMeshConfiguration hint = mode.hintMesh();
        assertTrue(hint.visible());
        assertEquals(Follows.TARGET, mode.mouse().follows());
        assertEquals(Follows.OVERLAY_CENTER, mode.target().follows());
        assertEquals(1, layout(hint).maxRowCount());
        assertEquals(3, layout(hint).maxColumnCount());
        assertEquals(Color.parse("#00FF00"), style(hint).boxBorderColor());
        assertEquals(0, style(hint).boxOpacity());
    }

    @Test
    void aGridCenteredOnTheMouseIsAHintAreaCenteredOnTheMouse() {
        assertEquals(AreaCenter.MOUSE, hint("grid-mode", "idle-mode.to.grid-mode=+g",
                "grid-mode.grid.synchronization=grid-center-follows-mouse").type().area().center());
    }

    @Test
    void aGridReferenceIsAHintReference() {
        HintMeshConfiguration hint = hint("other-grid-mode", "idle-mode.to.grid-mode=+g",
                "grid-mode.to.other-grid-mode=+o",
                "grid-mode.grid.row-count=1",
                "other-grid-mode.grid=grid-mode.grid");
        assertEquals(1, layout(hint).maxRowCount());
        assertEquals(2, layout(hint).maxColumnCount());
    }

    @Test
    void aGridModeExtendingAModeWithoutAGridKeepsTheGridDefaults() {
        HintMeshConfiguration hint = hint("grid-mode", "idle-mode.to.grid-mode=+g",
                "_base-mode.indicator.size=10",
                "grid-mode=_base-mode",
                "grid-mode.grid.line-visible=true");
        assertEquals(HintCellSizing.HintCellSizingType.FIT, layout(hint).cellSizing().type());
        assertEquals(2, layout(hint).maxRowCount());
    }

    @Test
    void aModeTakesTheGridOfTheModeItExtends() {
        HintMeshConfiguration hint = hint("grid-mode", "idle-mode.to.grid-mode=+g",
                "_base-mode.grid.line-visible=true",
                "grid-mode=_base-mode");
        assertTrue(hint.enabled());
        assertTrue(hint.visible());
        assertEquals(HintCellSizing.HintCellSizingType.FIT, layout(hint).cellSizing().type());
    }

    @Test
    void aGridCommandWithoutAHintRunsOnTheDefaultGrid() {
        HintMeshConfiguration hint = hint("normal-mode", "idle-mode.to.normal-mode=+n",
                "normal-mode.move-to-grid-center=+m");
        assertTrue(hint.enabled());
        assertEquals(2, layout(hint).maxRowCount());
    }

    @Test
    void aJumpToAPointOutsideTheGridDoesNotAddTheDefaultGrid() {
        assertTrue(hint("normal-mode", "idle-mode.to.normal-mode=+n",
                "normal-mode.move-to.overlay-center=+m").enabled());
        assertFalse(hint("normal-mode", "idle-mode.to.normal-mode=+n",
                "normal-mode.move-target-to.last-selected-hint=+m").enabled());
    }

    @Test
    void aModeWithAHintOfItsOwnKeepsTheHintDefaults() {
        HintMeshConfiguration hint = hint("hint-mode", "idle-mode.to.hint-mode=+h",
                "hint-mode.hint.selection-keys=a b c d",
                "hint-mode.snap.up=+u");
        assertTrue(hint.visible());
        assertEquals(HintCellSizing.HintCellSizingType.FIXED, layout(hint).cellSizing().type());
    }

    @Test
    void aKeyAliasNamedGridIsNotAGridProperty() {
        assertEquals(2, layout(hint("grid-mode", "key-alias.grid=g",
                "idle-mode.to.grid-mode=+grid",
                "grid-mode.snap.up=+uparrow")).maxRowCount());
    }

}
