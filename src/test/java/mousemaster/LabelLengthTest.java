package mousemaster;

import mousemaster.configuration.ConfigurationParser;
import mousemaster.configuration.PropertiesReader;
import mousemaster.hint.Hint;
import mousemaster.hint.HintManager;
import mousemaster.hint.LabelLength;
import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyRedaction;
import mousemaster.keyboard.KeyRedactor;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.mode.Mode;
import mousemaster.mouse.MouseManager;
import mousemaster.platform.App;
import mousemaster.platform.MouseController;
import mousemaster.platform.Overlay;
import mousemaster.platform.UiAutomation;
import mousemaster.platform.UiAutomation.UiElement;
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

import static org.junit.jupiter.api.Assertions.assertEquals;

public class LabelLengthTest {

    private static Mode mode(String properties) throws IOException {
        List<String> lines = PropertiesReader.readPropertiesFile(
                new BufferedReader(new StringReader("""
                        idle-mode.to.ui-hint-mode=+u
                        ui-hint-mode.to.idle-mode=+esc
                        ui-hint-mode.overlay.selection-keys=a b c d
                        ui-hint-mode.overlay.type=ui-accessibility
                        """ + properties)));
        return ConfigurationParser.parse(lines,
                                         KeyboardLayout.keyboardLayoutByShortName.get("uk-qwerty"))
                                  .modeMap().get("ui-hint-mode");
    }

    private static List<String> labels(Mode mode, int elementCount) {
        List<UiElement> elements = new ArrayList<>();
        for (int i = 0; i < elementCount; i++)
            elements.add(new UiElement(new Rectangle(100, 10 + 50 * i, 0, 0)));
        HintManager hintManager = hintManager(elements);
        hintManager.modeChanged(mode);
        hintManager.completePendingUiHintQuery();
        return hintManager.hintMesh()
                          .hints()
                          .stream()
                          .map(hint -> String.join("",
                                  hint.keySequence().stream().map(Key::name).toList()))
                          .toList();
    }

    @Test
    void labelLengthDefaultsToShortest() throws IOException {
        assertEquals(LabelLength.SHORTEST, mode("").hintMesh().type().labelLength());
        assertEquals(LabelLength.EQUAL, mode("ui-hint-mode.overlay.label-length=equal\n")
                .hintMesh().type().labelLength());
    }

    @Test
    void theShortestLabelsComeFirst() throws IOException {
        assertEquals(List.of("a", "b", "c", "da", "db", "dc"), labels(mode(""), 6));
    }

    @Test
    void fewerHintsThanKeysGetOneKeyEach() throws IOException {
        assertEquals(List.of("a", "b", "c"),
                labels(mode("ui-hint-mode.overlay.label-length=equal\n"), 3));
    }

    @Test
    void equalLabelsOfTheFirstKeysComeFirst() throws IOException {
        assertEquals(List.of("aa", "ab", "ba", "bb", "ac", "ca", "bc", "cb", "cc", "ad"),
                labels(mode("ui-hint-mode.overlay.label-length=equal\n"), 10));
    }

    @Test
    void moreHintsThanTwoKeyLabelsGetThreeKeysEach() throws IOException {
        assertEquals(List.of("aaa", "aab", "aba", "baa", "abb", "bab", "bba", "bbb", "aac"),
                labels(mode("ui-hint-mode.overlay.label-length=equal\n"), 17).subList(0, 9));
    }

    @Test
    void equalLabelsWhoseKeysAreAllTheSameComeFirst() throws IOException {
        assertEquals(List.of("aa", "bb", "cc", "dd", "ab", "ba", "ac", "ca", "bc", "cb"),
                labels(mode("""
                        ui-hint-mode.overlay.label-length=equal
                        ui-hint-mode.overlay.same-key-labels-first=true
                        """), 10));
        assertEquals(List.of("aaa", "bbb", "ccc", "ddd", "aab", "aba", "baa", "abb"),
                labels(mode("""
                        ui-hint-mode.overlay.label-length=equal
                        ui-hint-mode.overlay.same-key-labels-first=true
                        """), 17).subList(0, 8));
    }

    /** With 5 hints, dd and da are the two labels of two keys. */
    @Test
    void shortestLabelsWhoseKeysAreAllTheSameComeFirstAmongTheLabelsOfTheirLength()
            throws IOException {
        Mode mode = mode("ui-hint-mode.overlay.same-key-labels-first=true\n");
        assertEquals(List.of("a", "b", "c", "dd", "da"), labels(mode, 5));
        assertEquals(List.of("aa", "bb", "cc", "ab", "ac", "ad", "ba", "bc", "bd", "ca", "cb",
                "cd", "da", "db", "ddd", "dca", "dcb", "dcc", "dcd", "dda", "ddb", "ddc"),
                labels(mode, 22));
    }

    @Test
    void positionHistoryHintsGetTheLabelsWhoseKeysAreAllTheSameFirst() throws IOException {
        MousemasterHarness harness = new MousemasterHarness(MousemasterHarness.configurationFile("""
                idle-mode.save.position-history=+f1
                idle-mode.to.saved-mode=+f8
                saved-mode.overlay.type=position-history
                saved-mode.overlay.selection-keys=a b
                saved-mode.overlay.label-length=equal
                saved-mode.overlay.same-key-labels-first=true
                """), List.of());
        for (int x : List.of(100, 200, 300)) {
            harness.moveMouse(x, 100);
            harness.keys("f1");
        }
        harness.keys("f8");
        Key a = Key.ofName("a");
        Key b = Key.ofName("b");
        assertEquals(List.of(List.of(a, a), List.of(b, b), List.of(a, b)),
                harness.hintMesh().hints().stream().map(Hint::keySequence).toList());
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
