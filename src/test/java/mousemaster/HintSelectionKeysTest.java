package mousemaster;

import mousemaster.combo.Combo;
import mousemaster.command.Command;
import mousemaster.configuration.ConfigurationParser;
import mousemaster.configuration.PropertiesReader;
import mousemaster.hint.HintManager;
import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyEvent;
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
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class HintSelectionKeysTest {

    private static final String gridMode = """
            idle-mode.to.grid-mode=+g
            grid-mode.to.idle-mode=+esc
            grid-mode.hint.grid-cell-sizing=fit
            grid-mode.hint.grid-max-row-count=2
            grid-mode.hint.grid-max-column-count=2
            """;

    private static final ScreenManager screenManager = new ScreenManager(
            () -> Set.of(new Screen(new Rectangle(0, 0, 1920, 1080), 96, 1)));

    private static ModeMap parse(String properties) throws IOException {
        return ConfigurationParser.parse(PropertiesReader.readPropertiesFile(
                        new BufferedReader(new StringReader(properties))),
                KeyboardLayout.keyboardLayoutByShortName.get("uk-qwerty")).modeMap();
    }

    private static boolean selects(Mode mode) {
        return mode.comboMap().commandsByCombo().values().stream()
                   .flatMap(List::stream)
                   .anyMatch(command -> command instanceof Command.SelectHintKey);
    }

    @Test
    void aMeshWithoutSelectionKeysSelectsNothing() throws IOException {
        assertFalse(selects(parse(gridMode).get("grid-mode")));
    }

    @Test
    void aMeshWithSelectionKeysSelectsWithThem() throws IOException {
        assertTrue(selects(parse(gridMode + "grid-mode.hint.selection-keys=a b c d\n")
                .get("grid-mode")));
    }

    @Test
    void selectionKeysNoneMeansNoSelectionKeys() throws IOException {
        assertFalse(selects(parse(gridMode + "grid-mode.hint.selection-keys=none\n")
                .get("grid-mode")));
    }

    @Test
    void aMeshSelectsWithTheSelectionKeysOfEveryBranch() throws IOException {
        assertTrue(selects(parse(gridMode + """
                virtual-key.labels=released
                grid-mode.hint.selection-keys=none | _{labels} -> a b c d
                """).get("grid-mode")));
    }

    @Test
    void aMeshWithoutSelectionKeysLetsTheirKeysThrough() throws IOException {
        HintManager hintManager = hintManager(
                new MouseManager(screenManager, proxy(MouseController.class), Instant::now));
        hintManager.modeChanged(parse(gridMode + """
                virtual-key.labels=released
                grid-mode.hint.selection-keys=none | _{labels} -> a b c d
                """).get("grid-mode"));
        hintManager.selectHintKey(new KeyEvent.PressKeyEvent(Instant.EPOCH, Key.ofName("a")));
        assertFalse(hintManager.pollLastHintCommandSupercedesOtherCommands());
    }

    private static MousemasterHarness open(String... lines) throws IOException {
        List<String> gridLines = new ArrayList<>(List.of(
                "idle-mode.to.grid-mode=+g",
                "grid-mode.overlay.grid-cell-sizing=fit",
                "grid-mode.overlay.grid-max-row-count=1",
                "grid-mode.overlay.grid-max-column-count=4",
                "grid-mode.overlay.selection-keys=selectionkey"));
        gridLines.addAll(List.of(lines));
        return new MousemasterHarness(MousemasterHarness.configurationFile(gridLines), List.of());
    }

    @Test
    void aKeyPressedWithShiftTypesItsUppercaseSelectionKey() throws IOException {
        String[] lines = {"key-alias.selectionkey=a b A B", "grid-mode.select=+selectionkey"};
        MousemasterHarness harness = open(lines);
        harness.keys("g a");
        assertEquals(List.of(Key.ofName("a")), harness.hintMesh().selectedKeySequence());
        MousemasterHarness shiftHarness = open(lines);
        shiftHarness.keys("g +leftshift a");
        assertEquals(List.of(Key.ofName("A")), shiftHarness.hintMesh().selectedKeySequence());
    }

    @Test
    void aKeyPressedWithShiftTypesItsSelectionKeyIfItsUppercaseIsNoSelectionKey()
            throws IOException {
        MousemasterHarness harness = open("key-alias.selectionkey=a b c d",
                "grid-mode.select=_{none | leftshift} +selectionkey");
        harness.keys("g +leftshift a");
        assertEquals(List.of(Key.ofName("a")), harness.hintMesh().selectedKeySequence());
    }

    /** On fr-azerty, the right Alt key types the euro sign with e. */
    @Test
    void aKeyPressedWithAltgrTypesTheSelectionKeyOfTheCharacterThatItTypes() throws IOException {
        MousemasterHarness harness = open("forced-active-keyboard-layout=fr-azerty",
                "key-alias.selectionkey=e r t €", "grid-mode.select=+selectionkey");
        harness.keys("g +rightalt e");
        assertEquals(List.of(Key.ofName("€")), harness.hintMesh().selectedKeySequence());
    }

    @Test
    void selectWithoutSelectionKeysIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> parse(gridMode + "grid-mode.select=+a\n"));
    }

    @Test
    void deselectAllWithoutSelectionKeysIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> parse(gridMode + "grid-mode.deselect-all=wait-0\n"));
    }

    private static Set<Combo> combos(Mode mode, Class<? extends Command> commandType) {
        return mode.comboMap().commandsByCombo().entrySet().stream()
                   .filter(entry -> entry.getValue().stream().anyMatch(commandType::isInstance))
                   .map(Map.Entry::getKey)
                   .collect(Collectors.toSet());
    }

    private static final String twoGridModes = gridMode + """
            grid-mode.hint.selection-keys=a b c d
            grid-mode.to.other-grid-mode=+o
            other-grid-mode.to.idle-mode=+esc
            other-grid-mode.overlay=grid-mode.overlay
            """;

    @Test
    void anOverlayReferenceDoesNotCopySelectAndDeselect() throws IOException {
        ModeMap modeMap = parse(twoGridModes + """
                grid-mode.select=_{leftshift} +a
                grid-mode.deselect=+backspace
                """);
        assertEquals(1, combos(modeMap.get("grid-mode"), Command.SelectHintKey.class).size());
        assertEquals(4, combos(modeMap.get("other-grid-mode"), Command.SelectHintKey.class).size());
        assertEquals(Set.of(), combos(modeMap.get("other-grid-mode"), Command.DeselectHintKey.class));
    }

    @Test
    void theFormerSelectAndDeselectStillWorkAndAnOverlayReferenceCopiesThem() throws IOException {
        ModeMap modeMap = parse(twoGridModes + """
                grid-mode.hint.select=_{leftshift} +a
                grid-mode.hint.undo=+backspace
                """);
        for (Class<? extends Command> commandType : List.of(Command.SelectHintKey.class,
                Command.DeselectHintKey.class)) {
            assertEquals(1, combos(modeMap.get("grid-mode"), commandType).size());
            assertEquals(combos(modeMap.get("grid-mode"), commandType),
                    combos(modeMap.get("other-grid-mode"), commandType));
        }
    }

    @Test
    void aMeshWithoutSelectionKeysHasCellsWithoutLabels() throws IOException {
        HintManager hintManager = hintManager(
                new MouseManager(screenManager, proxy(MouseController.class), Instant::now));
        hintManager.modeChanged(parse(gridMode).get("grid-mode"));
        assertEquals(4, hintManager.hintMesh().hints().size());
        assertTrue(hintManager.hintMesh().hints().stream()
                              .allMatch(hint -> hint.keySequence().isEmpty()));
        assertFalse(hintManager.showingHintMesh());
    }

    @Test
    void theMouseFollowsTheCenterOfAMeshWithoutSelectionKeys() throws IOException {
        List<Object> mousePosition = new ArrayList<>();
        MouseManager mouseManager = new MouseManager(screenManager,
                (MouseController) Proxy.newProxyInstance(
                        MouseController.class.getClassLoader(),
                        new Class<?>[] {MouseController.class},
                        (proxy, method, args) -> {
                            if (method.getName().equals("synchronousMoveTo"))
                                mousePosition.addAll(List.of(args));
                            return null;
                        }), Instant::now);
        Mode mode = parse(gridMode + """
                grid-mode.mouse.smooth-jump-enabled=false
                grid-mode.hint.mouse-movement=mouse-follows-overlay-center
                """).get("grid-mode");
        mouseManager.modeChanged(mode);
        hintManager(mouseManager).modeChanged(mode);
        assertEquals(List.of(960, 540), mousePosition);
    }

    private static HintManager hintManager(MouseManager mouseManager) {
        return new HintManager(Map.of(), Map.of(), Map.of(), Map.of(), screenManager, mouseManager,
                proxy(Overlay.class), new UiAutomation() {
                    @Override
                    public Future<List<UiElement>> startFindActiveWindowUiElements() {
                        return CompletableFuture.completedFuture(List.of());
                    }

                    @Override
                    public Future<List<UiElement>> startFindUiElementsInArea(Rectangle area) {
                        return CompletableFuture.completedFuture(List.of());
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
