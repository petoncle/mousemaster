package mousemaster;

import mousemaster.combo.Combo;
import mousemaster.command.Command;
import mousemaster.configuration.ConfigurationParser;
import mousemaster.configuration.PropertiesReader;
import mousemaster.hint.Hint;
import mousemaster.hint.HintManager;
import mousemaster.keyboard.BuiltInVirtualKey;
import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyEvent;
import mousemaster.keyboard.KeyRedaction;
import mousemaster.keyboard.KeyRedactor;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.mode.Mode;
import mousemaster.mode.ModeMap;
import mousemaster.mouse.MouseManager;
import mousemaster.ocr.TextBlock;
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
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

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

    /** Eight words far from each other: the vision scan gives each one a hint. */
    private static MousemasterHarness openOnWords(String selectionKeys, String... lines)
            throws IOException {
        List<String> visionLines = new ArrayList<>(List.of(
                "idle-mode.to.hint-mode=+u",
                "key-alias.selectionkey=" + selectionKeys,
                "hint-mode.overlay.type=ui-vision",
                "hint-mode.overlay.selection-keys=selectionkey",
                "hint-mode.select=+selectionkey",
                "hint-mode.scan=+f5 | +isscreensettled"));
        visionLines.addAll(List.of(lines));
        return new MousemasterHarness(MousemasterHarness.configurationFile(visionLines),
                eightWords());
    }

    private static List<TextBlock> eightWords() {
        List<TextBlock> blocks = new ArrayList<>();
        for (int row = 0; row < 2; row++)
            for (int column = 0; column < 4; column++)
                blocks.add(MousemasterHarness.block(100 + column * 250, 100 + row * 100,
                        "word" + (row * 4 + column)));
        return blocks;
    }

    /** Above the eight words, so first in the order of the elements. */
    private static List<TextBlock> eightWordsAndANewWord() {
        List<TextBlock> blocks = eightWords();
        blocks.add(MousemasterHarness.block(100, 20, "new"));
        return blocks;
    }

    @Test
    void aLaterScanKeepsTheLabelOfEachWordThatStaysAtItsPlace() throws IOException {
        MousemasterHarness harness = openOnWords("a b c d e f g h i j");
        harness.keys("u wait-500");
        List<Hint> shownHints = harness.hintMesh().hints();
        harness.setBlocks(eightWordsAndANewWord());
        harness.keys("f5 wait-500");
        List<Hint> hints = harness.hintMesh().hints();
        assertEquals(9, hints.size());
        for (Hint shownHint : shownHints)
            assertTrue(hints.contains(shownHint), shownHint.toString());
        assertTrue(hints.stream().noneMatch(hint -> !shownHints.contains(hint) &&
                shownHints.stream().anyMatch(shownHint ->
                        shownHint.keySequence().equals(hint.keySequence()))));
    }

    @Test
    void theTypedKeyOfALabelStaysWhenALaterScanFindsANewWord() throws IOException {
        MousemasterHarness harness = openOnWords("a b c", "hint-mode.overlay.label-length=equal",
                "hint-mode.to.idle-mode=+selectionkey");
        harness.keys("u wait-500");
        Hint hint = harness.hintMesh().hints().get(5);
        harness.keys(hint.keySequence().get(0).name() + " wait-100");
        harness.setBlocks(eightWordsAndANewWord());
        harness.keys("f5 wait-500");
        assertEquals(List.of(hint.keySequence().get(0)), harness.hintMesh().selectedKeySequence());
        harness.keys(hint.keySequence().get(1).name() + " wait-100");
        assertEquals("idle-mode", harness.modeName());
        assertEquals(new Point(hint.centerX(), hint.centerY()), harness.mouse());
    }

    @Test
    void aSelectionKeyDuringALaterScanSelectsFromTheShownHints() throws IOException {
        MousemasterHarness harness = openOnWords("a b c d e f g h",
                "hint-mode.to.idle-mode=+selectionkey");
        harness.keys("u wait-500");
        Hint hint = harness.hintMesh().hints().get(2);
        harness.setScanDuration(Duration.ofMillis(300));
        harness.keys("f5 wait-50");
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_SCANNING));
        harness.keys(hint.keySequence().getFirst().name() + " wait-50");
        assertEquals("idle-mode", harness.modeName());
        assertEquals(new Point(hint.centerX(), hint.centerY()), harness.mouse());
    }

    /** The four hints of the scan never show. */
    @Test
    void aHintSelectedDuringALaterScanStopsTheScan() throws IOException {
        MousemasterHarness harness = openOnWords("a b c d e f g h",
                "hint-mode.to.pick-mode=+selectionkey",
                "pick-mode.overlay=hint-mode.overlay");
        harness.keys("u wait-500");
        Hint hint = harness.hintMesh().hints().get(2);
        harness.setScanDuration(Duration.ofMillis(300));
        harness.setBlocks(IntStream.range(0, 4).mapToObj(column ->
                MousemasterHarness.block(100 + column * 250, 400, "other" + column)).toList());
        harness.keys("f5 wait-50 " + hint.keySequence().getFirst().name() + " wait-20");
        assertEquals("pick-mode", harness.modeName());
        assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_SCANNING));
        harness.keys("wait-500");
        assertEquals(8, harness.hintMesh().hints().size());
    }

    /** With three selection keys, the eight hints get labels of two keys. */
    @Test
    void theTypedKeysOfALabelStayWhenAScanFindsTheSameHints() throws IOException {
        MousemasterHarness harness = openOnWords("a b c", "hint-mode.overlay.label-length=equal",
                "hint-mode.to.idle-mode=+selectionkey");
        harness.keys("u wait-500");
        Hint hint = harness.hintMesh().hints().get(5);
        harness.keys(hint.keySequence().get(0).name() + " wait-100 f5 wait-500");
        assertEquals(List.of(hint.keySequence().get(0)), harness.hintMesh().selectedKeySequence());
        harness.keys(hint.keySequence().get(1).name() + " wait-100");
        assertEquals("idle-mode", harness.modeName());
        assertEquals(new Point(hint.centerX(), hint.centerY()), harness.mouse());
    }

    /** A selected hint that keeps the mode leaves no hints to the next mode. */
    @Test
    void aSelectionKeyWhileTheModeShowsNoHintsDoesNothing() throws IOException {
        MousemasterHarness harness = openOnWords("a b c d e f g h",
                "hint-mode.to.other-hint-mode=+o",
                "other-hint-mode.overlay=hint-mode.overlay",
                "other-hint-mode.select=+selectionkey",
                "other-hint-mode.to.idle-mode=+selectionkey");
        harness.keys("u wait-500");
        Hint hint = harness.hintMesh().hints().get(2);
        harness.keys(hint.keySequence().getFirst().name() + " wait-100");
        harness.setScanDuration(Duration.ofMillis(300));
        harness.keys("f5 wait-50 o wait-20 " + hint.keySequence().getFirst().name() + " wait-20");
        assertEquals("other-hint-mode", harness.modeName());
        harness.keys("wait-500 " + hint.keySequence().getFirst().name() + " wait-100");
        assertEquals("idle-mode", harness.modeName());
    }

    /** The first scan of all-screens-hint-mode stops when hint-mode shows its hints again. */
    @Test
    void aSelectionKeySelectsDuringALaterScanAfterAModeComesBackToItsHints() throws IOException {
        MousemasterHarness harness = openOnWords("a b c d e f g h",
                "hint-mode.to.idle-mode=+selectionkey",
                "hint-mode.to.all-screens-hint-mode=+w",
                "all-screens-hint-mode.overlay=hint-mode.overlay",
                "all-screens-hint-mode.overlay.area=all-screens",
                "all-screens-hint-mode.to.hint-mode=+u");
        harness.keys("u wait-500");
        Hint hint = harness.hintMesh().hints().get(2);
        harness.setScanDuration(Duration.ofMillis(300));
        harness.keys("w wait-50 u wait-50 f5 wait-50");
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_SCANNING));
        harness.keys(hint.keySequence().getFirst().name() + " wait-50");
        assertEquals("idle-mode", harness.modeName());
    }

    @Test
    void aSelectionKeyDuringTheFirstScanOfTheModeDoesNothing() throws IOException {
        MousemasterHarness harness = openOnWords("a b c d e f g h",
                "hint-mode.to.idle-mode=+selectionkey");
        harness.setScanDuration(Duration.ofMillis(300));
        harness.keys("u wait-50 c wait-500");
        assertEquals("hint-mode", harness.modeName());
    }

    /** The hints on the screen show the words before the scroll. */
    @Test
    void aSelectionKeyDuringAScanAfterAWheelEventDoesNothing() throws IOException {
        MousemasterHarness harness = openOnWords("a b c d e f g h",
                "hint-mode.to.idle-mode=+selectionkey");
        harness.keys("u wait-500");
        Hint hint = harness.hintMesh().hints().get(2);
        harness.setScanDuration(Duration.ofMillis(300));
        harness.wheel();
        harness.setBlocks(IntStream.range(0, 4).mapToObj(column ->
                MousemasterHarness.block(100 + column * 250, 400, "other" + column)).toList());
        for (int turn = 0; turn < 100 &&
                           !harness.pressedKeys().contains(BuiltInVirtualKey.IS_SCANNING); turn++)
            harness.keys("wait-10");
        assertTrue(harness.pressedKeys().contains(BuiltInVirtualKey.IS_SCANNING));
        harness.keys(hint.keySequence().getFirst().name() + " wait-500");
        assertEquals("hint-mode", harness.modeName());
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
