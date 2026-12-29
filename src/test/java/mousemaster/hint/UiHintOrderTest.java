package mousemaster.hint;

import mousemaster.configuration.Configuration;
import mousemaster.configuration.ConfigurationParser;
import mousemaster.configuration.PropertiesReader;
import mousemaster.keyboard.KeyRedaction;
import mousemaster.keyboard.KeyRedactor;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.mode.Mode;
import mousemaster.mode.ModeMap;
import mousemaster.mouse.MouseManager;
import mousemaster.platform.App;
import mousemaster.platform.MouseController;
import mousemaster.platform.Overlay;
import mousemaster.platform.UiAutomation;
import mousemaster.platform.UiAutomation.UiElement;
import mousemaster.screen.Point;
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

public class UiHintOrderTest {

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
            ui-hint-mode.hint.type=ui-vision
            """;

    private static UiHintOrder uiHintOrder(Configuration configuration) {
        HintMeshType type = configuration.modeMap()
                                         .get("ui-hint-mode")
                                         .hintMesh()
                                         .type();
        return type.order();
    }

    @Test
    void uiHintOrderDefaultsToTopToBottom() throws IOException {
        assertEquals(UiHintOrder.TOP_TO_BOTTOM, uiHintOrder(parse(uiMode)));
    }

    @Test
    void uiHintOrderCanStartFromAnEdgeOrAPoint() throws IOException {
        assertEquals(UiHintOrder.LEFT_TO_RIGHT, uiHintOrder(
                parse(uiMode + "ui-hint-mode.hint.ui-order=left-to-right\n")));
        assertEquals(UiHintOrder.BOTTOM_TO_TOP, uiHintOrder(
                parse(uiMode + "ui-hint-mode.hint.ui-order=bottom-to-top\n")));
        assertEquals(UiHintOrder.MOUSE, uiHintOrder(
                parse(uiMode + "ui-hint-mode.hint.ui-order=mouse\n")));
        assertEquals(UiHintOrder.TARGET, uiHintOrder(
                parse(uiMode + "ui-hint-mode.hint.ui-order=target\n")));
        assertEquals(UiHintOrder.ACTIVE_SCREEN_CENTER, uiHintOrder(
                parse(uiMode + "ui-hint-mode.hint.ui-order=active-screen-center\n")));
        assertEquals(UiHintOrder.ACTIVE_WINDOW_CENTER, uiHintOrder(
                parse(uiMode + "ui-hint-mode.hint.ui-order=active-window-center\n")));
        assertEquals(UiHintOrder.LAST_SELECTED_HINT, uiHintOrder(
                parse(uiMode + "ui-hint-mode.hint.ui-order=last-selected-hint\n")));
        assertEquals(UiHintOrder.LAST_OVERLAY_AREA_CENTER, uiHintOrder(
                parse(uiMode + "ui-hint-mode.hint.ui-order=last-overlay-area-center\n")));
        assertEquals(UiHintOrder.RANDOM, uiHintOrder(
                parse(uiMode + "ui-hint-mode.hint.ui-order=random\n")));
    }

    @Test
    void onlyAUiOcrOverlayHasAReadingOrder() throws IOException {
        assertThrows(IllegalArgumentException.class,
                () -> parse(uiMode + "ui-hint-mode.hint.ui-order=reading\n"));
        String ocrMode = uiMode.replace("ui-vision", "ui-ocr");
        assertEquals(UiHintOrder.READING,
                uiHintOrder(parse(ocrMode + "ui-hint-mode.hint.ui-order=reading\n")));
    }

    @Test
    void theSameElementsGetTheSameRandomOrder() {
        List<UiElement> elements = new ArrayList<>();
        for (int i = 0; i < 10; i++)
            elements.add(new UiElement(new Rectangle(100, 100 * i, 0, 0)));
        List<UiElement> shuffledElements =
                HintManager.sortedUiElements(elements, UiHintOrder.RANDOM, 1, new Point(0, 0));
        assertNotEquals(elements, shuffledElements);
        assertEquals(Set.copyOf(elements), Set.copyOf(shuffledElements));
        assertEquals(shuffledElements,
                HintManager.sortedUiElements(elements.reversed(), UiHintOrder.RANDOM, 1,
                        new Point(0, 0)));
    }

    @Test
    void aColumnOfIconsAFewPixelsApartIsSortedFromTopToBottom() {
        UiElement top = new UiElement(new Rectangle(26, 100, 0, 0));
        UiElement middle = new UiElement(new Rectangle(21, 200, 0, 0));
        UiElement bottom = new UiElement(new Rectangle(24, 300, 0, 0));
        UiElement right = new UiElement(new Rectangle(500, 50, 0, 0));
        assertEquals(List.of(top, middle, bottom, right),
                HintManager.sortedUiElements(List.of(right, bottom, top, middle),
                        UiHintOrder.LEFT_TO_RIGHT, 1, new Point(0, 0)));
    }

    @Test
    void anElementFurtherThanTheGapIsInAnotherColumn() {
        UiElement left = new UiElement(new Rectangle(10, 150, 0, 0));
        UiElement top = new UiElement(new Rectangle(21, 100, 0, 0));
        UiElement bottom = new UiElement(new Rectangle(24, 300, 0, 0));
        assertEquals(List.of(left, top, bottom),
                HintManager.sortedUiElements(List.of(bottom, top, left),
                        UiHintOrder.LEFT_TO_RIGHT, 1, new Point(0, 0)));
    }

    @Test
    void theGapIsScaledWithTheScreen() {
        UiElement left = new UiElement(new Rectangle(40, 150, 0, 0));
        UiElement top = new UiElement(new Rectangle(60, 100, 0, 0));
        UiElement bottom = new UiElement(new Rectangle(60, 300, 0, 0));
        assertEquals(List.of(top, left, bottom),
                HintManager.sortedUiElements(List.of(bottom, top, left),
                        UiHintOrder.LEFT_TO_RIGHT, 4, new Point(0, 0)));
    }

    @Test
    void aRowOfTabsOfDifferentHeightsIsSortedFromLeftToRight() {
        UiElement first = new UiElement(new Rectangle(100, 19, 0, 0));
        UiElement second = new UiElement(new Rectangle(200, 23, 0, 0));
        UiElement third = new UiElement(new Rectangle(300, 22, 0, 0));
        UiElement below = new UiElement(new Rectangle(150, 60, 0, 0));
        assertEquals(List.of(first, second, third, below),
                HintManager.sortedUiElements(List.of(below, third, first, second),
                        UiHintOrder.TOP_TO_BOTTOM, 1, new Point(0, 0)));
        assertEquals(List.of(below, first, second, third),
                HintManager.sortedUiElements(List.of(below, third, first, second),
                        UiHintOrder.BOTTOM_TO_TOP, 1, new Point(0, 0)));
    }

    @Test
    void theElementsNearestTheMouseComeFirst() {
        UiElement near = new UiElement(new Rectangle(510, 505, 0, 0));
        UiElement middle = new UiElement(new Rectangle(600, 500, 0, 0));
        UiElement far = new UiElement(new Rectangle(10, 10, 0, 0));
        assertEquals(List.of(near, middle, far),
                HintManager.sortedUiElements(List.of(far, middle, near),
                        UiHintOrder.MOUSE, 1, new Point(500, 500)));
    }

    @Test
    void theMouseOrderStaysWhenTheModeIsRebuiltAfterTheMouseMoved() throws IOException {
        Mode mode = parse("""
                idle-mode.to.ui-hint-mode=+u
                ui-hint-mode.to.idle-mode=+esc
                ui-hint-mode.hint.selection-keys=a b c d
                ui-hint-mode.hint.type=ui-accessibility
                ui-hint-mode.hint.ui-order=mouse
                """).modeMap().get("ui-hint-mode");
        HintManager hintManager = hintManager(List.of(new UiElement(new Rectangle(10, 10, 0, 0)),
                new UiElement(new Rectangle(510, 505, 0, 0))));
        hintManager.mouseMoved(500, 500);
        hintManager.modeChanged(mode);
        hintManager.completePendingUiHintQuery();
        List<Hint> hints = hintManager.hintMesh().hints();
        assertEquals(510, hints.getFirst().centerX());
        hintManager.mouseMoved(10, 10);
        hintManager.modeChanged(mode);
        assertEquals(hints, hintManager.hintMesh().hints());
    }

    @Test
    void aModeWithAPointOrderAfterAModeWithAnEdgeOrderSortsFromThePoint() throws IOException {
        ModeMap modeMap = parse("""
                idle-mode.to.edge-mode=+u
                edge-mode.to.mouse-mode=+m
                mouse-mode.to.idle-mode=+esc
                edge-mode.overlay.selection-keys=a b c d
                edge-mode.overlay.type=ui-accessibility
                mouse-mode.overlay.selection-keys=a b c d
                mouse-mode.overlay.type=ui-accessibility
                mouse-mode.overlay.ui-order=mouse
                """).modeMap();
        HintManager hintManager = hintManager(List.of(new UiElement(new Rectangle(10, 10, 0, 0)),
                new UiElement(new Rectangle(510, 505, 0, 0))));
        hintManager.mouseMoved(500, 500);
        hintManager.modeChanged(modeMap.get("edge-mode"));
        hintManager.completePendingUiHintQuery();
        hintManager.modeChanged(modeMap.get("mouse-mode"));
        hintManager.completePendingUiHintQuery();
        assertEquals(510, hintManager.hintMesh().hints().getFirst().centerX());
    }

    @Test
    void theElementsNearestTheCenterOfTheActiveScreenComeFirst() throws IOException {
        Mode mode = parse("""
                idle-mode.to.ui-hint-mode=+u
                ui-hint-mode.to.idle-mode=+esc
                ui-hint-mode.hint.selection-keys=a b c d
                ui-hint-mode.hint.type=ui-accessibility
                ui-hint-mode.hint.ui-order=active-screen-center
                """).modeMap().get("ui-hint-mode");
        HintManager hintManager = hintManager(List.of(new UiElement(new Rectangle(10, 10, 0, 0)),
                new UiElement(new Rectangle(950, 530, 0, 0))));
        hintManager.mouseMoved(10, 10);
        hintManager.modeChanged(mode);
        hintManager.completePendingUiHintQuery();
        assertEquals(950, hintManager.hintMesh().hints().getFirst().centerX());
    }

    private static HintManager hintManager(List<UiElement> elements) {
        Future<List<UiElement>> found = CompletableFuture.completedFuture(elements);
        ScreenManager screenManager = new ScreenManager(
                () -> Set.of(new Screen(new Rectangle(0, 0, 1920, 1080), 96, 1)));
        return new HintManager(Map.of(), Map.of(), Map.of(), Map.of(), screenManager,
                new MouseManager(screenManager, proxy(MouseController.class), Instant::now),
                proxy(Overlay.class), new UiAutomation() {
                    @Override
                    public Future<List<UiElement>> startFindActiveWindowUiElements() {
                        return found;
                    }

                    @Override
                    public Future<List<UiElement>> startFindUiElementsInArea(Rectangle area) {
                        return found;
                    }
                }, () -> new App("test.exe"), new KeyRedactor(KeyRedaction.NONE), null,
                        Instant::now);
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
                (proxy, method, args) -> null);
    }

}
