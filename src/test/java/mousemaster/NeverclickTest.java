package mousemaster;

import mousemaster.hint.Hint;
import mousemaster.hint.HintMeshStyle;
import mousemaster.indicator.IndicatorLayerConfiguration;
import mousemaster.keyboard.Key;
import mousemaster.macro.MacroMoveDestination;
import mousemaster.macro.ResolvedKeyMacroMove;
import mousemaster.ocr.TextBlock;
import mousemaster.screen.Point;
import mousemaster.screen.ScreenFilter;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NeverclickTest {

    private static final List<Duration> turnDurations =
            List.of(Duration.ofMillis(16), Duration.ofMillis(100));
    private static final String leftClickToolHotkey = "+leftctrl enter -leftctrl wait-300";

    private static MousemasterHarness open() throws IOException {
        return new MousemasterHarness(Path.of("configuration/neverclick.properties"), List.of());
    }

    /** Eight words far from each other: the vision scan gives each one a hint of one key. */
    private static MousemasterHarness openOnWords(Duration turnDuration) throws IOException {
        List<TextBlock> blocks = new ArrayList<>();
        for (int row = 0; row < 2; row++)
            for (int column = 0; column < 4; column++)
                blocks.add(MousemasterHarness.block(100 + column * 250, 100 + row * 100,
                        "word" + (row * 4 + column)));
        MousemasterHarness harness = new MousemasterHarness(
                Path.of("configuration/neverclick.properties"), blocks);
        harness.setTurnDuration(turnDuration);
        return harness;
    }

    /** An empty text when the toast does not show. */
    private static String toastText(MousemasterHarness harness) {
        IndicatorLayerConfiguration layer =
                harness.drawnIndicator().layerByName().get("toast-indicator");
        return layer.enabled() ? layer.text() : "";
    }

    @Test
    void theAppGetsNoAltOfAToolHotkey() throws IOException {
        for (String keys : List.of("+leftalt enter -leftalt", "+rightalt enter -rightalt",
                "+leftalt +rightalt enter -rightalt -leftalt")) {
            MousemasterHarness harness = open();
            harness.keys(keys + " wait-300");
            assertEquals(List.of(), harness.passedKeyEvents(), keys);
            assertTrue(harness.sentMacroMoves().stream().noneMatch(move ->
                    move instanceof ResolvedKeyMacroMove keyMove &&
                    (keyMove.key().equals(Key.leftalt) || keyMove.key().equals(Key.rightalt))),
                    keys);
        }
    }

    @Test
    void theAppGetsALoneAltTap() throws IOException {
        for (String alt : List.of("leftalt", "rightalt")) {
            MousemasterHarness harness = open();
            harness.keys("+" + alt + " -" + alt);
            assertEquals(List.of(), harness.passedKeyEvents(), alt);
            assertEquals(List.of(
                    new ResolvedKeyMacroMove(Key.ofName(alt), true, MacroMoveDestination.OS),
                    new ResolvedKeyMacroMove(Key.ofName(alt), false, MacroMoveDestination.OS)),
                    harness.sentMacroMoves(), alt);
        }
    }

    @Test
    void theAppGetsAltJustBeforeAKeyThatIsNotAToolKey() throws IOException {
        for (String alt : List.of("leftalt", "rightalt")) {
            MousemasterHarness harness = open();
            harness.keys("+" + alt);
            assertEquals(Set.of(), harness.appPressedKeys(), alt);
            harness.keys("+tab");
            assertEquals(Set.of(Key.ofName(alt), Key.tab), harness.appPressedKeys(), alt);
            harness.keys("-tab -" + alt);
            assertEquals(Set.of(), harness.appPressedKeys(), alt);
        }
    }

    @Test
    void theAppGetsAltBeforeAClickOfTheMouse() throws IOException {
        for (String alt : List.of("leftalt", "rightalt")) {
            MousemasterHarness harness = open();
            harness.keys("+" + alt);
            harness.pressPhysicalMouseButton();
            assertEquals(Set.of(Key.ofName(alt)), harness.appPressedKeys(), alt);
            harness.keys("-" + alt);
            assertEquals(Set.of(), harness.appPressedKeys(), alt);
        }
    }

    /** The click comes 20 ms after neverclick sends Ctrl, which reaches the app 60 ms later. */
    @Test
    void aCtrlClickWaitsForTheCtrlThatTheAppHasNotGot() throws IOException {
        for (Duration turnDuration : List.of(Duration.ofMillis(16), Duration.ofMillis(1))) {
            MousemasterHarness harness = openOnWords(turnDuration);
            harness.setKeyEventsForOsDelay(Duration.ofMillis(60));
            harness.keys("+leftalt enter -leftalt wait-300");
            Hint hint = harness.hintMesh().hints().get(2);
            harness.keys(hint.keySequence().getFirst().name() + " wait-600");
            assertEquals(List.of(Set.of(Key.leftctrl), Set.of(Key.leftctrl)),
                    harness.leftButtonAppPressedKeys(), turnDuration.toString());
        }
    }

    @Test
    void aMultiSelectClicksEachPickOneTimeWhateverTheFrame() throws IOException {
        for (Duration turnDuration : turnDurations) {
            MousemasterHarness harness = openOnWords(turnDuration);
            harness.keys("+leftctrl enter -leftctrl wait-300 +leftctrl m -leftctrl wait-200");
            List<Hint> hints = harness.hintMesh().hints();
            List<Point> clickPoints = new ArrayList<>();
            for (Hint pickedHint : List.of(hints.get(2), hints.get(7), hints.get(5))) {
                harness.keys(pickedHint.keySequence().getFirst().name() + " wait-300");
                Point hotspot = new Point(pickedHint.centerX(), pickedHint.centerY());
                clickPoints.addAll(List.of(hotspot, hotspot));
            }
            harness.keys("enter wait-2500");
            assertEquals(clickPoints, harness.leftButtonPoints(), turnDuration.toString());
            assertEquals("idle-mode", harness.modeName(), turnDuration.toString());
        }
    }

    @Test
    void aDragOfEachPickToTheNextDropsOnTheNextPickWhateverTheFrame() throws IOException {
        for (Duration turnDuration : turnDurations) {
            MousemasterHarness harness = openOnWords(turnDuration);
            harness.keys("+leftctrl +leftalt +leftshift enter -leftshift -leftalt -leftctrl " +
                         "wait-300 +leftctrl m -leftctrl wait-200 +leftctrl e -leftctrl wait-200");
            List<Hint> hints = harness.hintMesh().hints();
            List<Point> hotspots = new ArrayList<>();
            for (Hint pickedHint : List.of(hints.get(2), hints.get(7), hints.get(5))) {
                harness.keys(pickedHint.keySequence().getFirst().name() + " wait-300");
                hotspots.add(new Point(pickedHint.centerX(), pickedHint.centerY()));
            }
            harness.keys("enter wait-4000");
            assertEquals(List.of(hotspots.get(0), hotspots.get(1), hotspots.get(1),
                    hotspots.get(2)), harness.leftButtonPoints(), turnDuration.toString());
            assertEquals("idle-mode", harness.modeName(), turnDuration.toString());
        }
    }

    /** Print Screen goes to the app: the hints of the Left Click Tool scan again after it. */
    @Test
    void frozenHintsDoNotFollowTheScreen() throws IOException {
        for (boolean frozen : List.of(false, true)) {
            MousemasterHarness harness = openOnWords(turnDurations.getFirst());
            harness.keys(leftClickToolHotkey);
            if (frozen) {
                harness.keys("+leftctrl f -leftctrl wait-100");
                assertTrue(toastText(harness).contains("Hints Frozen"));
            }
            harness.keys("wait-1000");
            harness.setBlocks(IntStream.range(0, 4).mapToObj(column ->
                    MousemasterHarness.block(100 + column * 250, 400, "other" + column))
                                      .toList());
            harness.keys("printscreen wait-700");
            assertEquals(frozen ? 8 : 4, harness.hintMesh().hints().size(), "frozen " + frozen);
        }
    }

    @Test
    void spaceHidesTheLabelsAndThePicksAndKeepsTheOutlines() throws IOException {
        MousemasterHarness harness = openOnWords(turnDurations.getFirst());
        harness.keys(leftClickToolHotkey + " +leftctrl m -leftctrl wait-100");
        harness.keys(harness.hintMesh().hints().get(2).keySequence().getFirst().name() +
                     " wait-200 +space wait-100");
        HintMeshStyle peekedStyle = harness.hintMesh().styleByFilter()
                                           .get(ScreenFilter.AnyScreenFilter.ANY_SCREEN_FILTER);
        assertEquals(0, peekedStyle.boxOpacity());
        assertEquals(0, peekedStyle.boxBorderOpacity());
        assertEquals(0, peekedStyle.fontStyle().defaultFontStyle().opacity());
        assertEquals(0, peekedStyle.fontStyle().savedFontStyle().opacity());
        assertEquals(0, peekedStyle.hotspotBoxOpacity());
        assertEquals(0, peekedStyle.hotspotLineOpacity());
        assertEquals(1, peekedStyle.uiElementBox().borderOpacity());
        assertFalse(harness.drawnIndicator().layerByName().get("pick-indicator").enabled());
        harness.keys("-space wait-100");
        HintMeshStyle shownStyle = harness.hintMesh().styleByFilter()
                                          .get(ScreenFilter.AnyScreenFilter.ANY_SCREEN_FILTER);
        assertEquals(1, shownStyle.boxOpacity());
        assertEquals(1, shownStyle.fontStyle().defaultFontStyle().opacity());
        assertTrue(harness.drawnIndicator().layerByName().get("pick-indicator").enabled());
        assertEquals("hint-mode", harness.modeName());
    }

    @Test
    void aPickKeepsTheDualSelectAndTheToolUntilCtrlZ() throws IOException {
        Key dualVirtualKey = new Key("isdual", null, null);
        MousemasterHarness harness = openOnWords(turnDurations.getFirst());
        harness.keys(leftClickToolHotkey + " ' wait-100");
        harness.keys(harness.hintMesh().hints().get(2).keySequence().getFirst().name() +
                     " wait-200");
        harness.keys("' wait-100");
        assertTrue(harness.pressedKeys().contains(dualVirtualKey));
        assertTrue(toastText(harness).contains(
                "Dual Select Mode cannot be left while hints are selected."));
        harness.keys("backspace wait-300");
        assertEquals("hint-mode", harness.modeName());
        assertTrue(toastText(harness).contains(
                "Clear cannot exit the tool while hints are selected."));
        harness.keys("+leftctrl z -leftctrl wait-100 ' wait-100");
        assertFalse(harness.pressedKeys().contains(dualVirtualKey));
        assertTrue(toastText(harness).contains("Dual Select Mode Disabled"));
        harness.keys("backspace wait-300");
        assertEquals("idle-mode", harness.modeName());
    }

    @Test
    void shiftRScansAgainAndKeepsTheMovedHotspots() throws IOException {
        MousemasterHarness harness = openOnWords(turnDurations.getFirst());
        harness.keys("+leftctrl enter -leftctrl wait-300 leftarrow wait-100");
        harness.setBlocks(IntStream.range(0, 4).mapToObj(column ->
                MousemasterHarness.block(100 + column * 250, 100, "word" + column)).toList());
        harness.keys("+leftshift r -leftshift wait-400");
        List<Hint> hints = harness.hintMesh().hints();
        assertEquals(4, hints.size());
        Hint hint = hints.get(1);
        harness.keys(hint.keySequence().getFirst().name() + " wait-600");
        assertEquals(new Point(hint.elementRectangle().x(), hint.centerY()),
                harness.leftButtonPoints().getFirst());
    }

}
