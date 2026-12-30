package mousemaster;

import mousemaster.command.Command;
import mousemaster.configuration.Configuration;
import mousemaster.configuration.ConfigurationParser;
import mousemaster.configuration.PropertiesReader;
import mousemaster.hint.Hint;
import mousemaster.hint.HintMeshConfiguration;
import mousemaster.indicator.IndicatorConfiguration;
import mousemaster.indicator.IndicatorLayerConfiguration;
import mousemaster.indicator.LayerAnchor;
import mousemaster.keyboard.BuiltInVirtualKey;
import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyEvent;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.macro.MacroMoveDestination;
import mousemaster.macro.ResolvedKeyMacroMove;
import mousemaster.mode.Mode;
import mousemaster.ocr.TextBlock;
import mousemaster.qt.QtManager;
import mousemaster.renderer.IndicatorRenderer;
import mousemaster.renderer.IndicatorRenderer.WindowImage;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;
import mousemaster.style.Color;
import mousemaster.style.GradientColor;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShippedConfigurationsTest {

    private static final List<String> neoMousekeysConfigurationNames =
            List.of("neo-mousekeys-ijkl", "neo-mousekeys-wasd");
    private static final Map<String, String> vimModeOpenKeysByConfigurationName = Map.of(
            "neru", "+leftctrl +leftshift v -leftshift -leftctrl wait-500",
            "warpd", "+leftalt v -leftalt wait-500",
            "mouseable", "leftctrl leftctrl wait-100 v wait-500",
            "neo-mousekeys-ijkl", "+leftalt v -leftalt wait-500",
            "neo-mousekeys-wasd", "+leftalt v -leftalt wait-500");

    @Test
    void everyShippedConfigurationParses() throws Exception {
        for (String configurationName : shippedConfigurationNames())
            assertNotNull(configuration(configurationName).modeMap(), configurationName);
    }

    /** The smallest common screen: 1920x1080 at 150%, or 3840x2160 at 300%. */
    @Test
    void everyCheatsheetFitsAScreenOf1280By720() throws Exception {
        MousemasterApplication.tempDirectory =
                System.getProperty("java.io.tmpdir") + "/mousemaster-cheatsheet-test";
        try {
            QtManager.initialize();
        } catch (Throwable alreadyInitializedByAnotherTest) {
        }
        Screen screen = new Screen(new Rectangle(0, 0, 1280, 720), 96, 1);
        LayerAnchor layerAnchor = new LayerAnchor(new Rectangle(640, 360, 1, 1), new Point(0, 0),
                screen, Set.of(screen), Map.of(), Map.of(), Map.of());
        Color.LastSelectedHintColors lastSelectedHintColors = new Color.LastSelectedHintColors(
                GradientColor.parse("#000000"), GradientColor.parse("#000000"));
        for (String configurationName : shippedConfigurationNames()) {
            MousemasterHarness harness = harness(configurationName, List.of());
            for (Mode mode : configuration(configurationName).modeMap().modes()) {
                if (!mode.indicator().layerByName().containsKey("cheatsheet-indicator"))
                    continue;
                // The mutations of the key of the OS give the font of the OS.
                harness.switchMode(mode.name());
                IndicatorLayerConfiguration cheatsheet = harness.mutatedMode().indicator()
                                                                .layerByName()
                                                                .get("cheatsheet-indicator");
                WindowImage image = new IndicatorRenderer().renderWindowImage(
                        new IndicatorConfiguration(false, false, Map.of("cheatsheet-indicator",
                                cheatsheet.builder().enabled(true).build())),
                        Map.of("cheatsheet-indicator", layerAnchor), layerAnchor, null,
                        lastSelectedHintColors);
                String message = configurationName + " " + mode.name() + ": " +
                                 image.width() + "x" + image.height();
                assertTrue(image.width() <= 1280 && image.height() <= 720, message);
            }
        }
    }

    @Test
    void eachHintModeOfMouseableAndWarpdHidesTheCursor() throws IOException {
        for (String configurationName : List.of("mouseable", "warpd")) {
            for (Mode mode : configuration(configurationName).modeMap().modes())
                if (mode.name().startsWith("hint"))
                    assertTrue(mode.hideCursor().enabled(),
                            configurationName + " " + mode.name());
        }
    }

    @Test
    void theUiHintsOfNeoMousekeysShowWithoutAFade() throws IOException {
        for (String configurationName : neoMousekeysConfigurationNames)
            assertTrue(configuration(configurationName).modeMap().get("ui-hint-mode").hintMesh()
                                                       .styleByFilter().map().values().stream()
                                                       .noneMatch(style -> style.fade().enabled()),
                    configurationName);
    }

    @Test
    void everyOverlayStyleSetsOnlyTheLook() throws Exception {
        List<Path> files;
        try (Stream<Path> paths = Files.walk(Path.of("configuration/overlay-styles"))) {
            files = paths.filter(path -> path.toString().endsWith(".properties")).sorted().toList();
        }
        HintMeshConfiguration hintMeshWithoutStyle = hintMesh(List.of());
        for (Path file : files) {
            List<String> styleProperties = new ArrayList<>(List.of("hint-mode=" +
                    file.getFileName().toString().replaceFirst("^(.+)\\.properties$", "_$1-style-mode")));
            styleProperties.addAll(PropertiesReader.readPropertiesFile(Files.newBufferedReader(file)));
            HintMeshConfiguration hintMesh = hintMesh(styleProperties);
            String fileName = file.getFileName().toString();
            assertNotEquals(hintMeshWithoutStyle.styleByFilter(), hintMesh.styleByFilter(), fileName);
            assertEquals(hintMeshWithoutStyle.type(), hintMesh.type(), fileName);
            assertEquals(hintMeshWithoutStyle.keysByFilter(), hintMesh.keysByFilter(), fileName);
        }
    }

    @Test
    void theMouseStaysOnTheTextFoundInTheVimModeOfNeru() throws IOException {
        String open = "+leftctrl +leftshift v -leftshift -leftctrl wait-500 ";
        assertMouseOnFoundText("neru", open, "esc", "idle-mode");
        assertMouseOnFoundText("neru", open, "+leftctrl +leftshift s -leftshift -leftctrl",
                "scroll-mode");
        assertMouseOnFoundText("neru", open, "+leftctrl +leftshift space -leftshift -leftctrl",
                "ui-hint-mode");
        assertMouseOnFoundText("neru", open, "+leftctrl +leftshift m -leftshift -leftctrl",
                "monitor-mode");
        // The hint grids put the mouse at the center of the screen.
        assertEquals("hint1-mode", findText("neru", open,
                "+leftctrl +leftshift g -leftshift -leftctrl").modeName());
        assertEquals("recursive-hint1-mode", findText("neru", open,
                "+leftctrl +leftshift c -leftshift -leftctrl").modeName());
    }

    @Test
    void theVimShortcutOfNeruStartsNoSelectionInTheVimMode() throws IOException {
        MousemasterHarness harness = harness("neru",
                List.of(MousemasterHarness.block(100, 100, "File Settings")));
        String openKeys = vimModeOpenKeysByConfigurationName.get("neru");
        harness.keys(openKeys + " " + openKeys);
        assertEquals("vim-mode", harness.modeName());
    }

    @Test
    void theModeKeyOfNeruShowsTheFirstHintsAgainAfterALabel() throws IOException {
        Map<String, String> firstModeNameByModeKeyName =
                Map.of("g", "hint1-mode", "c", "recursive-hint1-mode");
        for (Map.Entry<String, String> entry : firstModeNameByModeKeyName.entrySet()) {
            String modeKeys =
                    "+leftctrl +leftshift " + entry.getKey() + " -leftshift -leftctrl wait-300 ";
            MousemasterHarness harness = harness("neru", List.of());
            harness.keys(modeKeys);
            harness.keys(harness.hintMesh().hints().getFirst().keySequence().stream()
                                .map(Key::name).collect(Collectors.joining(" ")) + " wait-300");
            assertNotEquals(entry.getValue(), harness.modeName());
            harness.keys(modeKeys);
            assertEquals(entry.getValue(), harness.modeName());
            assertTrue(harness.passedKeyEvents().stream().noneMatch(
                    keyEvent -> keyEvent.key().equals(Key.ofName(entry.getKey()))));
        }
    }

    @Test
    void theMouseStaysOnTheTextFoundInTheVimModeOfWarpd() throws IOException {
        for (String open : List.of("+leftalt v -leftalt wait-500 ",
                "+leftalt c -leftalt wait-100 +leftalt v -leftalt wait-500 ")) {
            assertMouseOnFoundText("warpd", open, "esc", "idle-mode");
            assertMouseOnFoundText("warpd", open, "+leftalt c -leftalt", "normal-mode");
        }
    }

    @Test
    void theMouseStaysOnTheTextFoundInTheVimModeOfMouseable() throws IOException {
        String tapCtrlTwice = "leftctrl leftctrl";
        String open = tapCtrlTwice + " wait-100 v wait-500 ";
        assertMouseOnFoundText("mouseable", open, "esc", "idle-mode");
        assertMouseOnFoundText("mouseable", open, tapCtrlTwice, "normal-mode");
    }

    @Test
    void theMouseStaysOnTheTextFoundInTheVimModeOfNeoMousekeys() throws IOException {
        for (String configurationName : neoMousekeysConfigurationNames)
            for (String open : List.of("+leftalt v -leftalt wait-500 ",
                    "+leftalt e -leftalt wait-100 +leftalt v -leftalt wait-500 ")) {
                assertMouseOnFoundText(configurationName, open, "esc", "idle-mode");
                assertMouseOnFoundText(configurationName, open, "+leftalt e -leftalt",
                        "normal-mode");
            }
    }

    @Test
    void theKeysOfAPresetLeaveASelectionOfTheVimMode() throws IOException {
        Map<String, String> leaveKeysByConfigurationName = Map.of(
                "neru", "+leftctrl +leftshift s -leftshift -leftctrl",
                "warpd", "+leftalt c -leftalt",
                "mouseable", "leftctrl leftctrl",
                "neo-mousekeys-ijkl", "+leftalt e -leftalt",
                "neo-mousekeys-wasd", "+leftalt e -leftalt");
        for (String configurationName : leaveKeysByConfigurationName.keySet()) {
            MousemasterHarness harness = harness(configurationName,
                    List.of(MousemasterHarness.block(100, 100, "File Settings")));
            harness.keys(vimModeOpenKeysByConfigurationName.get(configurationName) + " v l");
            assertEquals("vim-visual-mode", harness.modeName(), configurationName);
            harness.keys(leaveKeysByConfigurationName.get(configurationName) + " wait-100");
            assertEquals(configurationName.equals("neru") ? "scroll-mode" : "normal-mode",
                    harness.modeName(), configurationName);
        }
    }

    /** The vim mode shows no dot. The burst is in the rainbow of the box of the target. */
    @Test
    void aClickInTheVimModeOfAPresetBurstsInTheRainbowOfTheTarget() throws IOException {
        for (String configurationName : vimModeOpenKeysByConfigurationName.keySet()) {
            MousemasterHarness harness = harness(configurationName,
                    List.of(MousemasterHarness.block(100, 100, "File Settings")));
            harness.keys(vimModeOpenKeysByConfigurationName.get(configurationName));
            IndicatorLayerConfiguration indicator =
                    harness.drawnIndicator().layerByName().get("indicator");
            assertTrue(indicator == null || !indicator.enabled(), configurationName);
            harness.keys("enter wait-50");
            Map<String, IndicatorLayerConfiguration> layerByName =
                    harness.drawnIndicator().layerByName();
            indicator = layerByName.get("indicator");
            assertTrue(indicator.enabled(), configurationName);
            Color targetIndicatorFillColor = layerByName.get("target-indicator").fillColor();
            assertEquals(targetIndicatorFillColor, indicator.fillColor(), configurationName);
            assertEquals(targetIndicatorFillColor, indicator.stroke().color(), configurationName);
        }
    }

    /** The drag of the line takes 112 ms: the burst where it grabs still plays where it drops. */
    @Test
    void aDragInTheVimModeOfAPresetBurstsAtItsTwoEnds() throws IOException {
        for (String configurationName : vimModeOpenKeysByConfigurationName.keySet()) {
            MousemasterHarness harness = harness(configurationName,
                    List.of(MousemasterHarness.block(100, 100, "File Settings Sound Settings")));
            harness.keys(vimModeOpenKeysByConfigurationName.get(configurationName) + " v $");
            harness.ranCommands().clear();
            harness.keys("enter wait-50");
            assertEquals("vim-visual-mode", harness.modeName(), configurationName);
            IndicatorLayerConfiguration indicator =
                    harness.drawnIndicator().layerByName().get("indicator");
            assertFalse(indicator.follows(), configurationName);
            assertEquals(0, indicator.z(), configurationName);
            harness.keys("wait-500");
            assertEquals("idle-mode", harness.modeName(), configurationName);
            assertEquals(2, harness.ranCommands().stream()
                                   .filter(new Command.StartAnimation("clickburstanimation")::equals)
                                   .count(), configurationName);
        }
    }

    /** The drag of the line takes 676 ms. While the button is held, the burst stops at 250 ms. */
    @Test
    void aLongDragInTheVimModeOfAPresetShowsTheColorOfTheLeftButton() throws IOException {
        for (String configurationName : vimModeOpenKeysByConfigurationName.keySet()) {
            MousemasterHarness harness = harness(configurationName,
                    List.of(MousemasterHarness.block(100, 100, "word ".repeat(34).strip())));
            harness.keys(vimModeOpenKeysByConfigurationName.get(configurationName) +
                         " v $ enter wait-400");
            assertEquals("vim-visual-mode", harness.modeName(), configurationName);
            IndicatorLayerConfiguration indicator =
                    harness.drawnIndicator().layerByName().get("indicator");
            assertEquals(Color.parse("#00FF00"), indicator.fillColor(), configurationName);
            assertEquals(Color.parse("#00FF00"), indicator.stroke().color(), configurationName);
        }
    }

    @Test
    void theVimAccentOfNeruColorsTheBurstOfTheVimModesOnly() throws IOException {
        List<String> properties =
                new ArrayList<>(Files.readAllLines(Path.of("configuration/neru.properties")));
        properties.add("color-alias.vimaccent=#FF8800");
        MousemasterHarness harness = new MousemasterHarness(
                MousemasterHarness.configurationFile(properties),
                List.of(MousemasterHarness.block(100, 100, "File Settings")));
        harness.keys("+leftctrl +leftshift g -leftctrl +l wait-50");
        assertNotEquals(Color.parse("#FF8800"),
                harness.drawnIndicator().layerByName().get("indicator").fillColor());
        harness.keys("-l -leftshift esc wait-600 " +
                     vimModeOpenKeysByConfigurationName.get("neru") + " enter wait-50");
        assertEquals(Color.parse("#FF8800"),
                harness.drawnIndicator().layerByName().get("indicator").fillColor());
    }

    @Test
    void theHintModesOfNeruShowNoDot() throws IOException {
        MousemasterHarness harness = harness("neru", List.of());
        harness.keys("+leftctrl +leftshift g -leftshift -leftctrl wait-100");
        assertEquals("hint1-mode", harness.modeName());
        assertTrue(harness.drawnIndicators().stream().noneMatch(indicator -> {
            IndicatorLayerConfiguration layer = indicator.layerByName().get("indicator");
            return layer != null && layer.enabled();
        }));
    }

    @Test
    void theUiHintsOfAPresetScanAgainAfterAWheelEventThatMovedTheScreen() throws IOException {
        String[] lines = IntStream.rangeClosed(1, 80).mapToObj(number -> "line " + number)
                                  .toArray(String[]::new);
        for (List<String> configurationNameAndOpenKeys : List.of(
                List.of("neru", "+leftctrl +leftshift space -leftshift -leftctrl"),
                List.of("neo-mousekeys-ijkl", "+leftalt ; -leftalt"),
                List.of("neo-mousekeys-wasd", "+leftalt ; -leftalt"),
                List.of("neverclick", "+leftalt enter -leftalt"))) {
            String configurationName = configurationNameAndOpenKeys.getFirst();
            MousemasterHarness harness = harness(configurationName,
                    List.of(MousemasterHarness.block(0, 0, lines)));
            harness.keys(configurationNameAndOpenKeys.getLast() + " wait-300");
            int detectionCount = harness.detectionCount();
            harness.wheel();
            harness.setBlocks(List.of(MousemasterHarness.block(0, 0,
                    Arrays.copyOfRange(lines, 3, lines.length))));
            harness.keys("wait-300");
            assertEquals(detectionCount + 1, harness.detectionCount(), configurationName);
        }
    }

    @Test
    void aMoveOrAScrollStopsWhenItsKeyIsReleasedInAnotherMode() throws IOException {
        for (String openKeys : List.of("+leftctrl +leftshift v -leftshift -leftctrl",
                "+leftctrl +leftshift space -leftshift -leftctrl"))
            assertStopsAtRelease("neru", "+leftctrl +leftshift s -leftshift -leftctrl",
                    "rightarrow", "j", openKeys);
        for (String openKeys : List.of("+leftalt v -leftalt", "x", "g", "s", ";"))
            assertStopsAtRelease("warpd", "+leftalt c -leftalt", "l", "e", openKeys);
        for (String openKeys : List.of("v", "leftalt leftalt", "leftshift leftshift"))
            assertStopsAtRelease("mouseable", "leftctrl leftctrl", "l", "u", openKeys);
        for (String openKeys : List.of("f", "g", "+leftalt ; -leftalt", "t",
                "+leftalt v -leftalt")) {
            assertStopsAtRelease("neo-mousekeys-ijkl", "+leftalt e -leftalt", "l", "m", openKeys);
            assertStopsAtRelease("neo-mousekeys-wasd", "+leftalt e -leftalt", "d", "m", openKeys);
        }
    }

    @Test
    void aMoveWithAHeldKeyGoesOnInTheDragModeOfWarpd() throws IOException {
        MousemasterHarness harness = harness("warpd", List.of());
        harness.keys("+leftalt c -leftalt wait-200 +l wait-50 v");
        assertEquals("drag-mode", harness.modeName());
        Point mouse = harness.mouse();
        harness.keys("wait-100");
        assertTrue(harness.mouse().x() > mouse.x());
    }

    @Test
    void theKeyThatOpensAModeOfWarpdDoesNotAlsoRunInThatMode() throws IOException {
        Command savePosition = new Command.SavePosition("position-history");
        for (String openKeys : List.of("+leftalt c -leftalt", "+leftalt h -leftalt",
                "+leftalt c -leftalt wait-200 s")) {
            MousemasterHarness harness = harness("warpd", List.of());
            harness.keys(openKeys + " wait-200");
            assertFalse(harness.sentMacroMoves().contains(new ResolvedKeyMacroMove(
                    Key.ofName("c"), true, MacroMoveDestination.OS)), openKeys);
            assertFalse(harness.ranCommands().contains(savePosition), openKeys);
        }
        MousemasterHarness harness = harness("warpd", List.of());
        harness.keys("+leftalt c -leftalt wait-200 x wait-200 q q wait-200");
        assertEquals(1, Collections.frequency(harness.ranCommands(), savePosition));
    }

    @Test
    void theAppGetsCtrlVInTheNormalModeOfMouseable() throws IOException {
        assertAppGetsKeyWithCtrl("mouseable", "leftctrl leftctrl", "v");
    }

    /** The screen of the harness is a medium screen here: the labels then have digits. */
    @Test
    void aHintWithLeftshiftOfMouseableClicksALabelThatEndsWithADigit() throws IOException {
        String configuration = Files.readString(Path.of("configuration/mouseable.properties"))
                                    .replace("5120x2880-200%", "5120x2880-200% 1920x1080-100%");
        MousemasterHarness harness = new MousemasterHarness(
                MousemasterHarness.configurationFile(configuration), List.of());
        harness.keys("leftalt leftalt wait-200 +leftshift wait-100 q wait-50 1 wait-400");
        assertEquals(1, harness.leftReleaseCount());
    }

    /** No mouse button is pressed on the way. */
    private static void assertMouseOnFoundText(String configurationName, String openKeys,
                                               String leaveKeys, String modeNameAfterLeave)
            throws IOException {
        MousemasterHarness harness = findText(configurationName, openKeys, leaveKeys);
        assertEquals(modeNameAfterLeave, harness.modeName(), leaveKeys);
        assertEquals(new Point(105, 150), harness.mouse(), leaveKeys);
        assertEquals(List.of(), harness.leftButtonPoints(), leaveKeys);
    }

    /** The Settings of the second line starts at 165, 130. */
    @Test
    void theLabelOfATextFoundByNeoMousekeysPutsTheMouseOnIt() throws IOException {
        for (String configurationName : neoMousekeysConfigurationNames)
            for (String openKeys : List.of(
                    "+leftalt t -leftalt", "+leftalt e -leftalt wait-200 t")) {
                MousemasterHarness harness = harness(configurationName, List.of(
                        MousemasterHarness.block(100, 100, "File Settings", "Sound Settings")));
                harness.keys(openKeys + " s e t wait-500");
                Hint hint = harness.hintMesh().hints().stream()
                                   .filter(otherHint -> otherHint.centerY() == 130)
                                   .findFirst().orElseThrow();
                harness.keys(hint.keySequence().getFirst().name() + " wait-100");
                assertEquals("normal-mode", harness.modeName(), openKeys);
                assertEquals(new Point(165, 130), harness.mouse(), openKeys);
            }
    }

    @Test
    void withoutTextTheSearchOfNeoMousekeysGoesBackToTheModeBefore() throws IOException {
        for (String configurationName : neoMousekeysConfigurationNames) {
            MousemasterHarness harness = harness(configurationName, List.of());
            harness.keys("+leftalt t -leftalt wait-500");
            assertEquals("idle-mode", harness.modeName(), configurationName);
            harness.keys("+leftalt e -leftalt wait-200 t wait-500");
            assertEquals("normal-mode", harness.modeName(), configurationName);
        }
    }

    /** An Alt tap opens the menu of the app. */
    @Test
    void theAppGetsNoKeyOfALeftAltShortcutOfNeoMousekeys() throws IOException {
        for (String configurationName : neoMousekeysConfigurationNames)
            assertAppGetsNoKeyOfLeftAltShortcuts(configurationName, Map.of(
                    "wait-200", List.of(";", "t", "v"),
                    "+leftalt e -leftalt wait-200", List.of(";", "t", "v"),
                    "+leftalt v -leftalt wait-500", List.of("e", "capslock")));
    }

    @Test
    void theAppGetsNoKeyOfALeftAltShortcutOfWarpd() throws IOException {
        assertAppGetsNoKeyOfLeftAltShortcuts("warpd", Map.of(
                "wait-200", List.of("c", "g", "x", "l", "s", "v", "h"),
                "+leftalt c -leftalt wait-200", List.of("v"),
                "+leftalt v -leftalt wait-500", List.of("c")));
    }

    private static void assertAppGetsNoKeyOfLeftAltShortcuts(
            String configurationName, Map<String, List<String>> keysByModeKeys)
            throws IOException {
        for (String modeKeys : keysByModeKeys.keySet())
            for (String key : keysByModeKeys.get(modeKeys)) {
                MousemasterHarness harness = harness(configurationName, List.of());
                harness.keys(modeKeys);
                harness.passedKeyEvents().clear();
                harness.sentMacroMoves().clear();
                harness.keys("+leftalt " + key + " -leftalt wait-500");
                String message = configurationName + " " + modeKeys + " " + key;
                assertEquals(List.of(), harness.passedKeyEvents(), message);
                assertEquals(List.of(), harness.sentMacroMoves(), message);
            }
    }

    /**
     * The keys of each entry open a mode, and leftalt is still held. The app then gets leftalt
     * just before an unhandled key, and nothing at a key that is part of a combo of the mode.
     * The key comes after the jump of the mouse to the grid: a macro key waits for a jump.
     * On macOS, leftalt with w types a character, and vim-mode eats it.
     */
    @Test
    void theAppGetsTheHeldLeftAltOfAWarpdShortcutOnlyBeforeAnUnhandledKey()
            throws IOException {
        Map<String, List<String>> unhandledKeysByModeKeys = Map.of(
                "+leftalt c", List.of("tab", "b", "backspace"),
                "+leftalt g", List.of("tab", "b"),
                "+leftalt x", List.of("tab"),
                "+leftalt l", List.of("tab"),
                "+leftalt s", List.of("tab", "b"),
                "+leftalt v", Os.macos ? List.of("tab") : List.of("tab", "w"),
                "+leftalt h", List.of("tab", "b"),
                "+leftalt +leftshift x -leftshift", List.of("tab"),
                "+leftalt x esc", List.of("tab", "a", "esc"));
        Map<String, List<String>> handledKeysByModeKeys = Map.of(
                "+leftalt c", List.of("j", "esc"),
                "+leftalt g", List.of("w", "esc"),
                "+leftalt x", List.of("a", "esc", "backspace"),
                "+leftalt l", List.of("esc"),
                "+leftalt s", List.of("esc"),
                "+leftalt v", Os.macos ? List.of("c", "esc", "w") : List.of("c", "esc"),
                "+leftalt h", List.of("esc"),
                "+leftalt +leftshift x -leftshift", List.of("esc"),
                "+leftalt x esc", List.of("x"));
        List<TextBlock> blocks = List.of(MousemasterHarness.block(100, 100, "File Settings"));
        for (String modeKeys : unhandledKeysByModeKeys.keySet()) {
            for (String key : unhandledKeysByModeKeys.get(modeKeys)) {
                MousemasterHarness harness = harness("warpd", blocks);
                harness.keys(modeKeys + " wait-100 +" + key + " wait-100");
                String message = modeKeys + " " + key;
                assertEquals(List.of(Key.leftalt, Key.ofName(key)), harness.appKeyPresses(),
                        message);
                harness.keys("-leftalt -" + key + " wait-100");
                assertTrue(harness.appPressedKeys().isEmpty(), message);
            }
            for (String key : handledKeysByModeKeys.get(modeKeys)) {
                MousemasterHarness harness = harness("warpd", blocks);
                harness.keys(modeKeys + " wait-100 +" + key + " wait-100 -leftalt -" + key +
                             " wait-100");
                assertEquals(List.of(), harness.appKeyPresses(), modeKeys + " " + key);
            }
        }
    }

    /** leftalt+e starts normal-mode, and leftalt is still held. g is part of a combo of
     *  normal-mode. tab is part of a combo that does not eat it. */
    @Test
    void theAppGetsTheHeldLeftAltOfNeoMousekeysOnlyBeforeTabOrAnUnhandledKey()
            throws IOException {
        for (String configurationName : neoMousekeysConfigurationNames) {
            for (String key : List.of("tab", "f5")) {
                MousemasterHarness harness = harness(configurationName, List.of());
                harness.keys("+leftalt e wait-100 +" + key + " wait-100");
                assertEquals(List.of(Key.leftalt, Key.ofName(key)), harness.appKeyPresses(),
                        configurationName + " " + key);
            }
            MousemasterHarness harness = harness(configurationName, List.of());
            harness.keys("+leftalt e wait-100 +g wait-100 -g -leftalt wait-100");
            assertEquals(List.of(), harness.appKeyPresses(), configurationName);
        }
    }

    @Test
    void theAppGetsCtrlTInTheNormalModeOfNeoMousekeys() throws IOException {
        for (String configurationName : neoMousekeysConfigurationNames)
            assertAppGetsKeyWithCtrl(configurationName, "+leftalt e -leftalt", "t");
    }

    private static void assertAppGetsKeyWithCtrl(String configurationName,
                                                 String normalModeKeys, String key)
            throws IOException {
        MousemasterHarness harness = harness(configurationName, List.of());
        harness.keys(normalModeKeys + " wait-200");
        harness.passedKeyEvents().clear();
        harness.keys("+leftctrl " + key + " -leftctrl");
        assertEquals("normal-mode", harness.modeName(), configurationName);
        assertEquals(List.of("leftctrl", key, key, "leftctrl"),
                harness.passedKeyEvents().stream().map(KeyEvent::key).map(Key::name).toList(),
                configurationName);
    }

    private static void assertStopsAtRelease(String configurationName, String normalModeKeys,
                                             String moveKey, String wheelKey, String openKeys)
            throws IOException {
        for (String heldKey : List.of(moveKey, wheelKey)) {
            MousemasterHarness harness = harness(configurationName,
                    List.of(MousemasterHarness.block(100, 100, "File Settings")));
            harness.keys(normalModeKeys + " wait-200 +" + heldKey + " wait-50 " + openKeys +
                         " wait-100 -" + heldKey + " wait-600");
            Point mouse = harness.mouse();
            harness.keys("wait-200");
            String message = configurationName + " " + heldKey + " " + openKeys;
            assertEquals(mouse, harness.mouse(), message);
            assertFalse(harness.pressedKeys().contains(BuiltInVirtualKey.IS_WHEELING), message);
        }
    }

    private static MousemasterHarness findText(String configurationName, String openKeys,
                                               String leaveKeys) throws IOException {
        MousemasterHarness harness = harness(configurationName, List.of(
                MousemasterHarness.block(100, 100, "File Settings", "Sound Settings", "Font Size")));
        harness.keys(openKeys + "/ f o n t enter wait-100 " + leaveKeys + " wait-100");
        return harness;
    }

    private static List<String> shippedConfigurationNames() throws IOException {
        try (Stream<Path> paths = Files.list(Path.of("configuration"))) {
            return paths.map(path -> path.getFileName().toString())
                        .filter(fileName -> fileName.endsWith(".properties"))
                        .map(fileName -> fileName.replaceFirst("\\.properties$", ""))
                        .sorted().toList();
        }
    }

    private static Configuration configuration(String configurationName) throws IOException {
        return ConfigurationParser.parse(
                PropertiesReader.readPropertiesFile(Files.newBufferedReader(
                        Path.of("configuration", configurationName + ".properties"))),
                KeyboardLayout.keyboardLayoutFromName("00000409"));
    }

    private static MousemasterHarness harness(String configurationName, List<TextBlock> blocks)
            throws IOException {
        MousemasterHarness harness = new MousemasterHarness(
                Path.of("configuration", configurationName + ".properties"), blocks);
        harness.moveMouse(105, 110);
        return harness;
    }

    private static HintMeshConfiguration hintMesh(List<String> styleProperties) {
        List<String> properties = new ArrayList<>(
                List.of("idle-mode.to.hint-mode=+a", "hint-mode.overlay.type=grid"));
        properties.addAll(styleProperties);
        return ConfigurationParser.parse(properties,
                KeyboardLayout.keyboardLayoutFromName("00000409"))
                                  .modeMap().get("hint-mode").hintMesh();
    }
}
