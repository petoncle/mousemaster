package mousemaster;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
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
        List<Path> files;
        try (Stream<Path> paths = Files.list(Path.of("configuration"))) {
            files = paths.filter(path -> path.toString().endsWith(".properties")).sorted().toList();
        }
        for (Path file : files) {
            Configuration configuration = ConfigurationParser.parse(
                    PropertiesReader.readPropertiesFile(Files.newBufferedReader(file)),
                    KeyboardLayout.keyboardLayoutFromName("00000409"));
            assertNotNull(configuration.modeMap(), file.getFileName().toString());
        }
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
    void theAppGetsCtrlVInTheNormalModeOfMouseable() throws IOException {
        assertAppGetsKeyWithCtrl("mouseable", "leftctrl leftctrl", "v");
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
            for (String modeKeys : List.of("wait-200", "+leftalt e -leftalt wait-200"))
                for (String key : List.of(";", "t", "v")) {
                    MousemasterHarness harness = harness(configurationName, List.of());
                    harness.keys(modeKeys);
                    harness.passedKeyEvents().clear();
                    harness.sentMacroMoves().clear();
                    harness.keys("+leftalt " + key + " -leftalt wait-500");
                    assertEquals(List.of(), harness.passedKeyEvents(), modeKeys + " " + key);
                    assertEquals(List.of(), harness.sentMacroMoves(), modeKeys + " " + key);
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
