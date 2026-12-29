package mousemaster;

import mousemaster.combo.ComboWatcher;
import mousemaster.configuration.Configuration;
import mousemaster.configuration.ConfigurationParser;
import mousemaster.configuration.PropertiesReader;
import mousemaster.hint.HintManager;
import mousemaster.hint.HintMeshType;
import mousemaster.keyboard.BuiltInVirtualKey;
import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyEvent;
import mousemaster.keyboard.KeyEventClock;
import mousemaster.keyboard.KeyRedaction;
import mousemaster.keyboard.KeyRedactor;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.mode.Mode;
import mousemaster.mode.ModeListener;
import mousemaster.mode.ModeMap;
import mousemaster.mouse.MouseManager;
import mousemaster.platform.App;
import mousemaster.platform.MouseController;
import mousemaster.platform.Overlay;
import mousemaster.platform.UiAutomation;
import mousemaster.platform.UiAutomation.UiElement;
import mousemaster.screen.Area;
import mousemaster.screen.AreaCenter;
import mousemaster.screen.AreaSize;
import mousemaster.screen.AreaSizeSource;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;
import mousemaster.screen.ScreenManager;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;

public class UiHintAreaTest {

    private static Configuration parse(String properties) throws IOException {
        List<String> lines = PropertiesReader.readPropertiesFile(
                new BufferedReader(new StringReader(properties)));
        return ConfigurationParser.parse(lines,
                KeyboardLayout.keyboardLayoutByShortName.get("uk-qwerty"));
    }

    private static final String uiMode = """
            idle-mode.to.ui-hint-mode=+u
            ui-hint-mode.to.idle-mode=+esc
            ui-hint-mode.hint.selection-keys=a b c d
            ui-hint-mode.hint.type=ui
            """;

    private static Area uiHintArea(Configuration configuration) {
        HintMeshType type = configuration.modeMap()
                                         .get("ui-hint-mode")
                                         .hintMesh()
                                         .type();
        return type.area();
    }

    /** Same default as a grid hint mesh: the area does not depend on the hint type. */
    @Test
    void uiHintAreaDefaultsToActiveScreen() throws IOException {
        assertEquals(AreaSizeSource.ACTIVE_SCREEN,
                uiHintArea(parse(uiMode)).size().source());
    }

    @Test
    void uiHintAreaCanBeAWindowOrEveryScreen() throws IOException {
        assertEquals(AreaSizeSource.ACTIVE_WINDOW, uiHintArea(
                parse(uiMode + "ui-hint-mode.hint.area=active-window\n")).size().source());
        assertEquals(AreaSizeSource.ALL_SCREENS, uiHintArea(
                parse(uiMode + "ui-hint-mode.hint.area=all-screens\n")).size().source());
    }

    @Test
    void uiHintAreaCanBeScaledAndCentered() throws IOException {
        assertEquals(new Area(
                        new AreaSize(AreaSizeSource.ACTIVE_SCREEN, 0.3, 0.4, 0, 0, 0, 0),
                        AreaCenter.MOUSE),
                uiHintArea(parse(uiMode + """
                        ui-hint-mode.hint.area-width-percent=0.3
                        ui-hint-mode.hint.area-height-percent=0.4
                        ui-hint-mode.hint.area-center=mouse
                        """)));
    }

    @Test
    void theElementsAreLookedForInTheScaledAreaAroundItsCenter() throws IOException {
        Mode mode = parse(uiMode + """
                ui-hint-mode.hint.area-width-percent=0.5
                ui-hint-mode.hint.area-height-percent=0.5
                ui-hint-mode.hint.area-center=mouse
                """).modeMap().get("ui-hint-mode");
        List<Rectangle> areas = new ArrayList<>();
        HintManager hintManager = hintManager(areas);
        hintManager.mouseMoved(300, 200);
        hintManager.modeChanged(mode);
        assertEquals(List.of(new Rectangle(-180, -70, 960, 540)), areas);
    }

    @Test
    void theElementsAreLookedForInTheLastSelectedHintCell() throws IOException {
        ModeMap modeMap = parse("""
                idle-mode.to.hint-mode=+h
                hint-mode.to.ui-hint-mode=+a
                hint-mode.hint.selection-keys=a b c d
                hint-mode.hint.mouse-movement=no-movement
                hint-mode.hint.grid-cell-sizing=fit
                hint-mode.hint.grid-max-row-count=2
                hint-mode.hint.grid-max-column-count=2
                ui-hint-mode.to.idle-mode=+esc
                ui-hint-mode.hint.selection-keys=a b c d
                ui-hint-mode.hint.type=ui
                ui-hint-mode.hint.area=last-selected-hint-cell
                """).modeMap();
        List<Rectangle> areas = new ArrayList<>();
        HintManager hintManager = hintManager(areas);
        hintManager.modeChanged(modeMap.get("hint-mode"));
        for (Key key : hintManager.hintMesh().hints().getLast().keySequence())
            hintManager.selectHintKey(new KeyEvent.PressKeyEvent(Instant.EPOCH, key));
        hintManager.modeChanged(modeMap.get("ui-hint-mode"));
        assertEquals(List.of(new Rectangle(960, 540, 960, 540)), areas);
    }

    @Test
    void theElementsAreLookedForInTheLastOverlayArea() throws IOException {
        ModeMap modeMap = parse("""
                idle-mode.to.grid-mode=+g
                grid-mode.to.ui-hint-mode=+u
                grid-mode.hint.grid-cell-sizing=fit
                grid-mode.hint.grid-max-row-count=2
                grid-mode.hint.grid-max-column-count=2
                ui-hint-mode.to.idle-mode=+esc
                ui-hint-mode.hint.selection-keys=a b c d
                ui-hint-mode.hint.type=ui
                ui-hint-mode.hint.area=last-overlay-area
                """).modeMap();
        List<Rectangle> areas = new ArrayList<>();
        HintManager hintManager = hintManager(areas);
        hintManager.modeChanged(modeMap.get("grid-mode"));
        hintManager.shrinkOverlayLeft();
        hintManager.modeChanged(modeMap.get("ui-hint-mode"));
        assertEquals(List.of(new Rectangle(0, 0, 960, 1080)), areas);
    }

    @Test
    void shrinkingOrMovingTheOverlayLooksForTheElementsInTheNewArea() throws IOException {
        Mode mode = parse(uiMode).modeMap().get("ui-hint-mode");
        List<Rectangle> areas = new ArrayList<>();
        HintManager hintManager = hintManager(areas);
        hintManager.modeChanged(mode);
        hintManager.completePendingUiHintQuery();
        hintManager.shrinkOverlayUp();
        hintManager.completePendingUiHintQuery();
        hintManager.moveOverlayToAreaBelow();
        assertEquals(List.of(new Rectangle(0, 0, 1920, 1080), new Rectangle(0, 0, 1920, 540),
                new Rectangle(0, 540, 1920, 540)), areas);
    }

    @Test
    void theInsetsCutMarginsFromTheArea() throws IOException {
        ModeMap modeMap = parse(uiMode + """
                ui-hint-mode.hint.area-top-inset=15
                ui-hint-mode.hint.area-left-inset=10
                """).modeMap();
        List<Rectangle> areas = new ArrayList<>();
        hintManager(areas).modeChanged(modeMap.get("ui-hint-mode"));
        assertEquals(List.of(new Rectangle(10, 15, 1910, 1065)), areas);
    }

    private static HintManager hintManager(List<Rectangle> areas) {
        ScreenManager screenManager = new ScreenManager(
                () -> Set.of(new Screen(new Rectangle(0, 0, 1920, 1080), 96, 1)));
        return new HintManager(Map.of(), Map.of(), Map.of(), Map.of(), screenManager,
                new MouseManager(screenManager, proxy(MouseController.class), Instant::now),
                proxy(Overlay.class), new UiAutomation() {
                    @Override
                    public Future<List<UiElement>> startFindActiveWindowUiElements() {
                        return CompletableFuture.completedFuture(List.of());
                    }

                    @Override
                    public Future<List<UiElement>> startFindUiElementsInArea(Rectangle area) {
                        areas.add(area);
                        return CompletableFuture.completedFuture(List.of());
                    }
                }, () -> new App("test.exe"), new KeyRedactor(KeyRedaction.NONE), null,
                        Instant::now);
    }

    @Test
    void theDeprecatedGridAreaAndUiAreaStillSetTheArea() throws IOException {
        assertEquals(AreaSizeSource.ACTIVE_WINDOW, uiHintArea(
                parse(uiMode + "ui-hint-mode.hint.ui-area=active-window\n")).size().source());
        HintMeshType type = parse("""
                idle-mode.to.hint-mode=+h
                hint-mode.to.idle-mode=+esc
                hint-mode.hint.selection-keys=a b c d
                hint-mode.hint.type=grid
                hint-mode.hint.grid-area-center=mouse
                """).modeMap().get("hint-mode").hintMesh().type();
        assertEquals(AreaCenter.MOUSE,
                type.area().center());
    }

    /** The area is a component of the ui hint mesh, so it is mutated in place. */
    @Test
    void uiHintAreaFollowsAVariablePrecondition() {
        Configuration configuration = ConfigurationParser.parse(List.of(
                        "idle-mode.hint.type=ui",
                        "idle-mode.hint.selection-keys=a b c d",
                        "idle-mode.hint.area=active-window | _{isidling} -> all-screens",
                        "idle-mode.stop.commands=none"),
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
        comboWatcher.update(0.01);
        assertEquals(AreaSizeSource.ACTIVE_WINDOW, mutatedUiHintAreaSource(comboWatcher));
        comboWatcher.setVirtualKeyPressed(BuiltInVirtualKey.IS_IDLING, true);
        comboWatcher.update(0.01);
        assertEquals(AreaSizeSource.ALL_SCREENS, mutatedUiHintAreaSource(comboWatcher));
    }

    private static AreaSizeSource mutatedUiHintAreaSource(ComboWatcher comboWatcher) {
        return comboWatcher.getMutatedMode().hintMesh().type().area().size().source();
    }

    @Test
    void gridHintAreaStillDefaultsToActiveScreen() throws IOException {
        Configuration configuration = parse("""
                idle-mode.to.hint-mode=+h
                hint-mode.to.idle-mode=+esc
                hint-mode.hint.selection-keys=a b c d
                hint-mode.hint.type=grid
                """);
        HintMeshType type =
                configuration.modeMap().get("hint-mode").hintMesh().type();
        assertEquals(AreaSizeSource.ACTIVE_SCREEN,
                type.area().size().source());
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
                (proxy, method, args) -> null);
    }

}
