package mousemaster;

import mousemaster.animation.Easing;
import mousemaster.combo.ComboWatcher;
import mousemaster.command.Command;
import mousemaster.configuration.Configuration;
import mousemaster.configuration.ConfigurationParser;
import mousemaster.hint.Decoration;
import mousemaster.hint.HintCellSizing;
import mousemaster.hint.HintMeshConfiguration;
import mousemaster.hint.HintMeshStyle;
import mousemaster.hint.HintMeshType;
import mousemaster.hint.LabelCase;
import mousemaster.hint.UiHintOrder;
import mousemaster.keyboard.BuiltInVirtualKey;
import mousemaster.keyboard.KeyEventClock;
import mousemaster.keyboard.KeyRedaction;
import mousemaster.keyboard.KeyRedactor;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.mode.Mode;
import mousemaster.mode.ModeListener;
import mousemaster.platform.App;
import mousemaster.screen.AreaSizeSource;
import mousemaster.screen.ScreenFilter;
import mousemaster.style.Color;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OverlayTest {

    private static HintMeshConfiguration overlay(String modeName, String... lines) {
        return ConfigurationParser.parse(List.of(lines),
                                          KeyboardLayout.keyboardLayoutFromName("00000409"))
                                  .modeMap().get(modeName).hintMesh();
    }

    @Test
    void anOverlayCanBeExcludedFromCapture() {
        assertEquals(false, overlay("grid-mode", "idle-mode.to.grid-mode=+g",
                "grid-mode.overlay.selection-keys=a b c d").excludeFromCapture());
        assertEquals(true, overlay("grid-mode", "idle-mode.to.grid-mode=+g",
                "grid-mode.overlay.exclude-from-capture=true").excludeFromCapture());
    }

    @Test
    void aModeTakesLabelCaseFromItsParent() {
        HintMeshStyle style = overlay("child-mode", "idle-mode.to.grid-mode=+g",
                "grid-mode.to.child-mode=+c", "child-mode=grid-mode",
                "grid-mode.overlay.label-case=exact",
                "grid-mode.overlay.subdecoration-label-case=exact")
                .styleByFilter().get(ScreenFilter.AnyScreenFilter.ANY_SCREEN_FILTER);
        assertEquals(LabelCase.EXACT, style.labelCase());
        assertEquals(List.of(LabelCase.UPPERCASE, LabelCase.EXACT, LabelCase.UPPERCASE),
                style.decorations().stream().map(Decoration::labelCase).toList());
    }

    @Test
    void aScreenOnAPropertyWithOneValueForAllScreensIsAKey() {
        assertEquals(AreaSizeSource.ACTIVE_SCREEN, overlay("grid-mode",
                "idle-mode.to.grid-mode=+g",
                "grid-mode.overlay.area=active-screen | _{300%} -> all-screens")
                .type().area().size().source());
    }

    @Test
    void aGridOverlayDoesNotHaveTheAreasOfTheTarget() {
        for (String area : List.of("target-cell", "target-character", "target-word",
                "target-line", "target-paragraph", "target-block")) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> overlay("grid-mode", "idle-mode.to.grid-mode=+g",
                            "grid-mode.overlay.area=" + area));
            assertTrue(e.getMessage().endsWith("grid-mode.overlay.area=" + area +
                                               ": a grid overlay does not have this area"),
                    e.getMessage());
        }
        assertThrows(IllegalArgumentException.class, () -> overlay("grid-mode",
                "idle-mode.to.grid-mode=+g",
                "grid-mode.overlay.area=active-screen | _{leftshift} -> target-word"));
        assertThrows(IllegalArgumentException.class, () -> overlay("hint-mode",
                "idle-mode.to.hint-mode=+g", "hint-mode.overlay.area=target-word",
                "hint-mode.overlay.type=ui-ocr | _{leftshift} -> grid"));
        assertEquals(AreaSizeSource.TARGET_WORD, overlay("hint-mode",
                "idle-mode.to.hint-mode=+g", "hint-mode.overlay.type=ui-ocr",
                "hint-mode.overlay.area=target-word").type().area().size().source());
    }

    @Test
    void hintIsOverlay() {
        assertEquals(
                overlay("grid-mode", "idle-mode.to.grid-mode=+g",
                        "grid-mode.overlay.grid-max-row-count=3",
                        "grid-mode.overlay.selection-keys=a b c d"),
                overlay("grid-mode", "idle-mode.to.grid-mode=+g",
                        "grid-mode.hint.grid-max-row-count=3",
                        "grid-mode.hint.selection-keys=a b c d"));
    }

    @Test
    void theDeprecatedOverlayKeysAreTheirNewKeys() {
        assertEquals(
                overlay("grid-mode", "idle-mode.to.grid-mode=+g",
                        "grid-mode.overlay.area=active-window",
                        "grid-mode.overlay.area-center=mouse",
                        "grid-mode.overlay.box-horizontal-padding=4",
                        "grid-mode.overlay.subdecoration-box-border-color=#FF0000",
                        "grid-mode.overlay.subdecoration-box-framed=true"),
                overlay("grid-mode", "idle-mode.to.grid-mode=+g",
                        "grid-mode.overlay.grid-area=active-window",
                        "grid-mode.overlay.active-screen-grid-area-center=mouse",
                        "grid-mode.overlay.cell-horizontal-padding=4",
                        "grid-mode.overlay.subgrid-border-color=#FF0000",
                        "grid-mode.overlay.subgrid-closed=true"));
    }

    @Test
    void theDeprecatedGroupKeysAndGradientKeywordsAreTheirNewOnes() {
        assertEquals(
                overlay("grid-mode", "idle-mode.to.grid-mode=+g",
                        "grid-mode.overlay.group-row-count=4",
                        "grid-mode.overlay.group-column-count=2",
                        "grid-mode.overlay.grid-order=left-to-right | _{leftctrl} -> top-to-bottom",
                        "grid-mode.overlay.group-box-border-color=#FF0000",
                        "grid-mode.overlay.box-color=across-box per-hint #FF0000 #0000FF",
                        "grid-mode.overlay.box-border-color=across-group per-pixel #FF0000 #0000FF",
                        "grid-mode.overlay.ui-element-box-color=across-box #FF0000 #0000FF",
                        "grid-mode.overlay.background-color=across-all-hints per-group #FF0000 #0000FF"),
                overlay("grid-mode", "idle-mode.to.grid-mode=+g",
                        "grid-mode.overlay.layout-row-count=4",
                        "grid-mode.overlay.layout-column-count=2",
                        "grid-mode.overlay.layout-row-oriented=false | _{leftctrl} -> true",
                        "grid-mode.overlay.prefix-box-border-color=#FF0000",
                        "grid-mode.overlay.box-color=across-hint per-element #FF0000 #0000FF",
                        "grid-mode.overlay.box-border-color=across-subgrid per-pixel #FF0000 #0000FF",
                        "grid-mode.overlay.ui-element-box-color=across-element #FF0000 #0000FF",
                        "grid-mode.overlay.background-color=across-all-elements per-subgrid #FF0000 #0000FF"));
    }

    @Test
    void aReferenceCanMixOverlayAndHint() {
        for (String reference : List.of("other-grid-mode.overlay=grid-mode.hint",
                "other-grid-mode.hint=grid-mode.overlay")) {
            HintMeshConfiguration overlay = overlay("other-grid-mode",
                    "idle-mode.to.grid-mode=+g",
                    "grid-mode.to.other-grid-mode=+o",
                    "grid-mode.overlay.grid-max-row-count=3",
                    reference);
            assertEquals(3, overlay.type().shape(ScreenFilter.AnyScreenFilter.ANY_SCREEN_FILTER)
                    .maxRowCount(), reference);
        }
    }

    @Test
    void theBorderOfTheBackgroundIsOffUntilItHasAnOpacity() {
        Mode mode = ConfigurationParser.parse(List.of("idle-mode.to.grid-mode=+g",
                        "grid-mode.overlay.background-border-thickness=3",
                        "grid-mode.overlay.background-border-opacity=0 | _{isidling} -> 1"),
                KeyboardLayout.keyboardLayoutFromName("00000409")).modeMap().get("grid-mode");
        HintMeshStyle style = mode.hintMesh().styleByFilter().map().values().iterator().next();
        assertEquals(3, style.backgroundBorderThickness());
        assertEquals(Color.parse("#FFFFFF"), style.backgroundBorderColor());
        assertEquals(0, style.backgroundBorderOpacity());
        Command.MutateMode mutateMode = mode.comboMap().commandsByCombo().values().stream()
                                            .flatMap(List::stream)
                                            .filter(Command.MutateMode.class::isInstance)
                                            .map(Command.MutateMode.class::cast)
                                            .findFirst().orElseThrow();
        mode = mode.mutate(mutateMode.propertyPath(), mutateMode.newPropertyValue());
        assertEquals(1, mode.hintMesh().styleByFilter().map().values().iterator().next()
                            .backgroundBorderOpacity());
    }

    @Test
    void mouseFollowsTargetAndTargetFollowsOverlayCenterAreMouseFollowsAndTargetFollows() {
        assertEquals(
                ConfigurationParser.parse(List.of("idle-mode.to.grid-mode=+g",
                        "grid-mode.mouse.follows=target | _{leftctrl} -> none",
                        "grid-mode.target.follows=overlay-center | _{leftctrl} -> none"),
                        KeyboardLayout.keyboardLayoutFromName("00000409"))
                                   .modeMap().get("grid-mode"),
                ConfigurationParser.parse(List.of("idle-mode.to.grid-mode=+g",
                        "grid-mode.overlay.mouse-follows-target=true | _{leftctrl} -> false",
                        "grid-mode.overlay.target-follows-overlay-center=true | _{leftctrl} -> false"),
                        KeyboardLayout.keyboardLayoutFromName("00000409"))
                                   .modeMap().get("grid-mode"));
    }

    @Test
    void aReferenceToAnOverlayGivesTheDeprecatedFollowsOfThatOverlay() {
        Configuration followsLines = ConfigurationParser.parse(List.of(
                "idle-mode.to.grid-mode=+g", "grid-mode.to.window-grid-mode=+w",
                "window-grid-mode.to.small-grid-mode=+s",
                "grid-mode.target.follows=overlay-center | _{leftctrl} -> none",
                "window-grid-mode.overlay=grid-mode.overlay",
                "window-grid-mode.target.follows=overlay-center | _{leftctrl} -> none",
                "small-grid-mode.overlay=window-grid-mode.overlay",
                "small-grid-mode.target.follows=overlay-center | _{leftctrl} -> none"),
                KeyboardLayout.keyboardLayoutFromName("00000409"));
        Configuration deprecatedLines = ConfigurationParser.parse(List.of(
                "idle-mode.to.grid-mode=+g", "grid-mode.to.window-grid-mode=+w",
                "window-grid-mode.to.small-grid-mode=+s",
                "grid-mode.overlay.target-follows-overlay-center=true | _{leftctrl} -> false",
                "window-grid-mode.overlay=grid-mode.overlay",
                "small-grid-mode.overlay=window-grid-mode.overlay"),
                KeyboardLayout.keyboardLayoutFromName("00000409"));
        assertEquals(followsLines.modeMap().get("window-grid-mode"),
                deprecatedLines.modeMap().get("window-grid-mode"));
        assertEquals(followsLines.modeMap().get("small-grid-mode"),
                deprecatedLines.modeMap().get("small-grid-mode"));
    }

    @Test
    void aModeThatReferencesAnOverlayKeepsItsOwnFollows() {
        assertEquals(
                ConfigurationParser.parse(List.of("idle-mode.to.grid-mode=+g",
                        "grid-mode.to.window-grid-mode=+w",
                        "grid-mode.target.follows=overlay-center",
                        "window-grid-mode.overlay=grid-mode.overlay",
                        "window-grid-mode.target.follows=none"),
                        KeyboardLayout.keyboardLayoutFromName("00000409"))
                                   .modeMap().get("window-grid-mode"),
                ConfigurationParser.parse(List.of("idle-mode.to.grid-mode=+g",
                        "grid-mode.to.window-grid-mode=+w",
                        "grid-mode.overlay.target-follows-overlay-center=true",
                        "window-grid-mode.overlay=grid-mode.overlay",
                        "window-grid-mode.overlay.target-follows-overlay-center=false"),
                        KeyboardLayout.keyboardLayoutFromName("00000409"))
                                   .modeMap().get("window-grid-mode"));
    }

    @Test
    void mouseMovementIsMouseFollowsAndTargetFollows() {
        assertEquals(
                ConfigurationParser.parse(List.of("idle-mode.to.grid-mode=+g",
                        "grid-mode.mouse.follows=target | _{leftctrl} -> none",
                        "grid-mode.target.follows=overlay-center | _{leftctrl} -> none"),
                        KeyboardLayout.keyboardLayoutFromName("00000409"))
                                   .modeMap().get("grid-mode"),
                ConfigurationParser.parse(List.of("idle-mode.to.grid-mode=+g",
                        "grid-mode.overlay.mouse-movement=mouse-follows-hint-grid-center | _{leftctrl} -> no-movement"),
                        KeyboardLayout.keyboardLayoutFromName("00000409"))
                                   .modeMap().get("grid-mode"));
    }

    @Test
    void screenCenterIsActiveScreenCenter() {
        assertEquals(
                ConfigurationParser.parse(List.of("idle-mode.to.grid-mode=+g",
                        "grid-mode.overlay.area-center=active-screen-center",
                        "grid-mode.zoom.center=active-screen-center",
                        "grid-mode.indicator.position=active-screen-center"),
                        KeyboardLayout.keyboardLayoutFromName("00000409"))
                                   .modeMap().get("grid-mode"),
                ConfigurationParser.parse(List.of("idle-mode.to.grid-mode=+g",
                        "grid-mode.overlay.area-center=screen-center",
                        "grid-mode.zoom.center=screen-center",
                        "grid-mode.indicator.position=screen-center"),
                        KeyboardLayout.keyboardLayoutFromName("00000409"))
                                   .modeMap().get("grid-mode"));
    }

    @Test
    void theAnimationKeysOfTheOverlayAndTheZoomAreTransitionKeys() {
        assertEquals(
                ConfigurationParser.parse(List.of("idle-mode.to.grid-mode=+g",
                        "grid-mode.overlay.transition-enabled=false",
                        "grid-mode.overlay.transition-duration-millis=200",
                        "grid-mode.overlay.fade-enabled=false | _{leftctrl} -> true",
                        "grid-mode.overlay.fade-duration-millis=50",
                        "grid-mode.zoom.transition-enabled=true",
                        "grid-mode.zoom.transition-easing=smoothstep",
                        "grid-mode.zoom.transition-duration-millis=300"),
                        KeyboardLayout.keyboardLayoutFromName("00000409"))
                                   .modeMap().get("grid-mode"),
                ConfigurationParser.parse(List.of("idle-mode.to.grid-mode=+g",
                        "grid-mode.overlay.transition-animation-enabled=false",
                        "grid-mode.overlay.transition-animation-duration-millis=200",
                        "grid-mode.overlay.fade-animation-enabled=false | _{leftctrl} -> true",
                        "grid-mode.overlay.fade-animation-duration-millis=50",
                        "grid-mode.zoom.animation-enabled=true",
                        "grid-mode.zoom.animation-easing=smoothstep",
                        "grid-mode.zoom.animation-duration-millis=300"),
                        KeyboardLayout.keyboardLayoutFromName("00000409"))
                                   .modeMap().get("grid-mode"));
    }

    @Test
    void everyTransitionTakesAnEasing() {
        Mode mode = ConfigurationParser.parse(List.of("idle-mode.to.grid-mode=+g",
                        "grid-mode.overlay.transition-easing=smoothstep",
                        "grid-mode.overlay.fade-easing=2"),
                KeyboardLayout.keyboardLayoutFromName("00000409")).modeMap().get("grid-mode");
        HintMeshStyle style = mode.hintMesh().styleByFilter().map().values().iterator().next();
        assertEquals(new Easing.Smoothstep(), style.transition().easing());
        assertEquals(new Easing.Polynomial(2), style.fade().easing());
        assertEquals(new Easing.Smootherstep(), mode.zoom().transition().easing());
    }

    @Test
    void theOverlayTheZoomAndAnIndicatorLayerTakeTheSamePoints() {
        for (String point : List.of("active-screen-center", "mouse", "target",
                "last-selected-hint", "active-window-center", "last-overlay-area-center")) {
            Mode mode = ConfigurationParser.parse(List.of("idle-mode.to.grid-mode=+g",
                            "grid-mode.overlay.area-center=" + point,
                            "grid-mode.overlay.ui-order=" + point,
                            "grid-mode.zoom.center=" + point,
                            "grid-mode.indicator.position=" + point),
                    KeyboardLayout.keyboardLayoutFromName("00000409")).modeMap().get("grid-mode");
            assertEquals(mode.hintMesh().type().area().center(), mode.zoom().center());
            assertEquals(mode.hintMesh().type().area().center(),
                    mode.hintMesh().type().order().center());
        }
    }

    @Test
    void aTypeBranchGivesTheOverlayTheSettingsOfItsType() {
        HintMeshType grid = branchType("ui-vision", "grid");
        assertEquals(HintMeshType.HintMeshTypeType.GRID, grid.type());
        assertEquals(3, grid.shape(ScreenFilter.AnyScreenFilter.ANY_SCREEN_FILTER).maxRowCount());
        HintMeshType ui = branchType("grid", "ui-accessibility");
        assertEquals(HintMeshType.HintMeshTypeType.UI_ACCESSIBILITY, ui.type());
        assertEquals(UiHintOrder.LEFT_TO_RIGHT, ui.order());
        assertEquals(AreaSizeSource.ACTIVE_WINDOW, ui.area().size().source());
    }

    private static HintMeshType branchType(String type, String branchType) {
        return overlayWhileIdling(
                "idle-mode.overlay.type=" + type + " | _{isidling} -> " + branchType,
                "idle-mode.overlay.area=active-window",
                "idle-mode.overlay.ui-order=left-to-right",
                "idle-mode.overlay.grid-max-row-count=3").type();
    }

    @Test
    void aCellSizingBranchKeepsTheCellSize() {
        assertEquals(new HintCellSizing(HintCellSizing.HintCellSizingType.FIXED, 50, 36),
                overlayWhileIdling("idle-mode.overlay.type=grid",
                        "idle-mode.overlay.grid-cell-sizing=fit | _{isidling} -> fixed",
                        "idle-mode.overlay.grid-cell-width=50")
                        .type().shape(ScreenFilter.AnyScreenFilter.ANY_SCREEN_FILTER)
                        .cellSizing());
    }

    private static HintMeshConfiguration overlayWhileIdling(String... lines) {
        List<String> allLines = new ArrayList<>(List.of(lines));
        allLines.add("idle-mode.overlay.selection-keys=a b c d");
        allLines.add("idle-mode.stop.commands=none");
        Configuration configuration = ConfigurationParser.parse(allLines,
                KeyboardLayout.keyboardLayoutFromName("00000409"));
        ComboWatcher comboWatcher =
                new ComboWatcher(null, null, () -> new App("test.exe"), null, null, null,
                        new KeyEventClock(Instant::now),
                        Set.of(), Set.of(), new KeyRedactor(KeyRedaction.NONE),
                        configuration.modeMap(),
                        configuration.initiallySetVariables(), configuration.virtualKeys(),
                        configuration.initiallyPressedVirtualKeys(),
                        configuration.activeKeyboardLayout());
        comboWatcher.setModeListeners(List.of(new ModeListener() {
            @Override
            public void modeChanged(Mode newMode) {
            }

            @Override
            public void modeTimedOut() {
            }
        }));
        comboWatcher.modeChanged(configuration.modeMap().get(Mode.IDLE_MODE_NAME));
        comboWatcher.setVirtualKeyPressed(BuiltInVirtualKey.IS_IDLING, true);
        comboWatcher.update(0.01);
        return comboWatcher.getMutatedMode().hintMesh();
    }

}
