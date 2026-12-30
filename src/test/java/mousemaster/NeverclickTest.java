package mousemaster;

import mousemaster.hint.Hint;
import mousemaster.hint.HintMeshStyle;
import mousemaster.indicator.IndicatorLayerConfiguration;
import mousemaster.keyboard.BuiltInVirtualKey;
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
    private static final String continuousClickToolHotkey =
            "+leftctrl +leftshift backslash -leftshift -leftctrl wait-300";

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

    @Test
    void theContinuousClickToolClicksOneHintAfterAnother() throws IOException {
        for (Duration turnDuration : turnDurations) {
            MousemasterHarness harness = openOnWords(turnDuration);
            harness.moveMouse(5, 5);
            harness.keys(continuousClickToolHotkey);
            assertTrue(toastText(harness).contains("Continuous Click Tool"),
                    turnDuration.toString());
            Hint firstHint = harness.hintMesh().hints().get(2);
            Hint secondHint = harness.hintMesh().hints().get(5);
            harness.keys(firstHint.keySequence().getFirst().name() + " wait-600");
            assertEquals("hint-mode", harness.modeName(), turnDuration.toString());
            assertEquals(new Point(5, 5), harness.mouse(), turnDuration.toString());
            harness.keys(secondHint.keySequence().getFirst().name() + " wait-600");
            Point firstHotspot = new Point(firstHint.centerX(), firstHint.centerY());
            Point secondHotspot = new Point(secondHint.centerX(), secondHint.centerY());
            assertEquals(List.of(firstHotspot, firstHotspot, secondHotspot, secondHotspot),
                    harness.leftButtonPoints(), turnDuration.toString());
            assertEquals("hint-mode", harness.modeName(), turnDuration.toString());
            harness.keys("esc wait-100");
            assertEquals("idle-mode", harness.modeName(), turnDuration.toString());
        }
    }

    /** The other tools scan again only after an input. */
    @Test
    void theHintsOfTheContinuousClickToolScanAgainWithNoInput() throws IOException {
        for (String hotkey : List.of(continuousClickToolHotkey, leftClickToolHotkey)) {
            MousemasterHarness harness = openOnWords(turnDurations.getFirst());
            harness.keys(hotkey + " wait-1000");
            harness.setBlocks(IntStream.range(0, 4).mapToObj(column ->
                    MousemasterHarness.block(100 + column * 250, 400, "other" + column)).toList());
            harness.keys("wait-700");
            assertEquals(hotkey.equals(continuousClickToolHotkey) ? 4 : 8,
                    harness.hintMesh().hints().size(), hotkey);
            assertEquals("hint-mode", harness.modeName(), hotkey);
        }
    }

    /** Print Screen goes to the app: the hints of the Left Click Tool scan again after it. */
    @Test
    void frozenHintsDoNotFollowTheScreen() throws IOException {
        for (boolean frozen : List.of(false, true)) {
            for (String hotkey : List.of(continuousClickToolHotkey, leftClickToolHotkey)) {
                MousemasterHarness harness = openOnWords(turnDurations.getFirst());
                harness.keys(hotkey);
                if (frozen) {
                    harness.keys("+leftctrl f -leftctrl wait-100");
                    assertTrue(toastText(harness).contains("Hints Frozen"), hotkey);
                }
                harness.keys("wait-1000");
                harness.setBlocks(IntStream.range(0, 4).mapToObj(column ->
                        MousemasterHarness.block(100 + column * 250, 400, "other" + column))
                                          .toList());
                harness.keys("printscreen wait-700");
                assertEquals(frozen ? 8 : 4, harness.hintMesh().hints().size(),
                        hotkey + ", frozen " + frozen);
            }
        }
    }

    /** Thirty words get labels of two keys. The new word shows near the center of the screen, where
     *  the labels start. */
    @Test
    void aWordThatShowsBetweenTheTwoKeysOfALabelDoesNotChangeTheLabel() throws IOException {
        List<TextBlock> blocks = new ArrayList<>();
        for (int row = 0; row < 5; row++)
            for (int column = 0; column < 6; column++)
                blocks.add(MousemasterHarness.block(100 + column * 250, 100 + row * 100,
                        "word" + (row * 6 + column)));
        MousemasterHarness harness = new MousemasterHarness(
                Path.of("configuration/neverclick.properties"), blocks);
        harness.setTurnDuration(turnDurations.getFirst());
        harness.keys(continuousClickToolHotkey + " wait-1000");
        Hint hint = harness.hintMesh().hints().get(10);
        harness.keys(hint.keySequence().get(0).name() + " wait-50");
        List<TextBlock> blocksAndANewWord = new ArrayList<>(blocks);
        blocksAndANewWord.add(MousemasterHarness.block(960, 620, "new"));
        harness.setBlocks(blocksAndANewWord);
        harness.keys("wait-600 " + hint.keySequence().get(1).name() + " wait-600");
        Point hotspot = new Point(hint.centerX(), hint.centerY());
        assertEquals(List.of(hotspot, hotspot), harness.leftButtonPoints());
    }

    /** Whatever the delay of the hint key in the cycle of the scans, for a click and a move. */
    @Test
    void theContinuousClickToolNeitherCapturesNorEndsAScanDuringABurst() throws IOException {
        for (boolean move : List.of(false, true)) {
            Key burstAnimationKey =
                    new Key(move ? "selectionburstanimation" : "clickburstanimation", null, null);
            for (Duration keyDelay = Duration.ZERO; keyDelay.toMillis() < 600;
                 keyDelay = keyDelay.plusMillis(25)) {
                String message = move + ", " + keyDelay;
                MousemasterHarness harness = openOnWords(turnDurations.getFirst());
                harness.setScanDuration(Duration.ofMillis(150));
                harness.keys(continuousClickToolHotkey + (move ? " +leftctrl o -leftctrl" : "") +
                             " wait-1000 wait-" + (keyDelay.toMillis() + 1));
                harness.keys(harness.hintMesh().hints().get(2).keySequence().getFirst().name());
                int turnCount = 100;
                boolean[] turnPlaysBurst = new boolean[turnCount];
                boolean[] turnScans = new boolean[turnCount];
                int[] captureCountByTurn = new int[turnCount];
                for (int turn = 0; turn < turnCount; turn++) {
                    harness.keys("wait-16");
                    turnPlaysBurst[turn] = harness.pressedKeys().contains(burstAnimationKey);
                    turnScans[turn] =
                            harness.pressedKeys().contains(BuiltInVirtualKey.IS_SCANNING);
                    captureCountByTurn[turn] = harness.asynchronousCaptureCount() +
                                               harness.synchronousCaptureCount();
                }
                int burstTurnCount = 0;
                for (int turn = 1; turn < turnCount - 1; turn++) {
                    if (!turnPlaysBurst[turn] || !turnPlaysBurst[turn + 1])
                        continue;
                    burstTurnCount++;
                    assertEquals(captureCountByTurn[turn - 1], captureCountByTurn[turn],
                            message + ", turn " + turn);
                    assertFalse(turnScans[turn - 1] && !turnScans[turn],
                            message + ", turn " + turn);
                }
                assertTrue(burstTurnCount > 20, message);
                assertEquals(move ? 0 : 2, harness.leftButtonPoints().size(), message);
                assertEquals("hint-mode", harness.modeName(), message);
            }
        }
    }

    @Test
    void ctrlAndALetterSetTheActionOfTheContinuousClickTool() throws IOException {
        MousemasterHarness harness = openOnWords(turnDurations.getFirst());
        harness.moveMouse(5, 5);
        harness.keys(continuousClickToolHotkey + " +leftctrl r -leftctrl wait-100");
        assertTrue(toastText(harness).contains("Right Click"));
        harness.keys("+leftctrl m -leftctrl wait-100");
        assertTrue(toastText(harness).contains("Middle Click"));
        harness.keys("+leftctrl t -leftctrl wait-100");
        assertTrue(toastText(harness).contains("Triple Click"));
        harness.keys("+leftctrl l -leftctrl wait-100");
        assertTrue(toastText(harness).contains("Left Click"));
        harness.keys("+leftctrl o -leftctrl wait-100");
        assertTrue(toastText(harness).contains("Move Mouse"));
        Hint movedHint = harness.hintMesh().hints().get(3);
        harness.keys(movedHint.keySequence().getFirst().name() + " wait-600");
        Point movedHotspot = new Point(movedHint.centerX(), movedHint.centerY());
        assertEquals(List.of(), harness.leftButtonPoints());
        assertEquals(movedHotspot, harness.mouse());
        assertEquals("hint-mode", harness.modeName());
        harness.keys("+leftctrl d -leftctrl wait-100");
        assertTrue(toastText(harness).contains("Double Click"));
        Hint clickedHint = harness.hintMesh().hints().get(6);
        harness.keys(clickedHint.keySequence().getFirst().name() + " wait-800");
        Point clickedHotspot = new Point(clickedHint.centerX(), clickedHint.centerY());
        assertEquals(List.of(clickedHotspot, clickedHotspot, clickedHotspot, clickedHotspot),
                harness.leftButtonPoints());
        assertEquals(movedHotspot, harness.mouse());
        assertEquals("hint-mode", harness.modeName());
    }

    /** Ctrl+Shift+\ clears the picks and leaves the sticky spots alone. */
    @Test
    void theHotkeysSwitchBetweenTheLeftClickToolAndTheContinuousClickTool() throws IOException {
        Key continuousVirtualKey = new Key("iscontinuous", null, null);
        MousemasterHarness harness = openOnWords(turnDurations.getFirst());
        harness.keys(leftClickToolHotkey + " +leftctrl m -leftctrl wait-100");
        harness.keys(harness.hintMesh().hints().get(2).keySequence().getFirst().name() +
                     " wait-200");
        harness.keys(continuousClickToolHotkey);
        assertTrue(harness.pressedKeys().contains(continuousVirtualKey));
        assertFalse(harness.pressedKeys().contains(new Key("issticky", null, null)));
        assertFalse(harness.pressedKeys().contains(new Key("isstickysave", null, null)));
        assertTrue(harness.pressedKeys().contains(
                BuiltInVirtualKey.historyIsEmptyKey("pick-position-history")));
        harness.keys("+leftctrl enter -leftctrl wait-100");
        assertFalse(harness.pressedKeys().contains(continuousVirtualKey));
        harness.keys(harness.hintMesh().hints().get(2).keySequence().getFirst().name() +
                     " wait-600");
        assertEquals(2, harness.leftButtonPoints().size());
        assertEquals("idle-mode", harness.modeName());
    }

    /**
     * Held for half a second, the period scrolls until its release. In the other tools, a comma
     * holds Alt during the mouse action.
     */
    @Test
    void commaAndPeriodScrollOnlyInTheContinuousClickTool() throws IOException {
        MousemasterHarness harness = open();
        harness.showPage(IntStream.rangeClosed(1, 400).mapToObj(number -> "line " + number)
                                  .toList(), 300, false);
        harness.keys(continuousClickToolHotkey + " . wait-600");
        assertEquals(300, harness.pageOffset());
        harness.keys("+leftshift , -leftshift wait-600");
        assertEquals(240, harness.pageOffset());
        harness.keys("+. wait-1000 -. wait-300");
        int offsetAfterHold = harness.pageOffset();
        assertTrue(offsetAfterHold > 540, String.valueOf(offsetAfterHold));
        harness.keys("wait-500");
        assertEquals(offsetAfterHold, harness.pageOffset());
        harness.keys("+leftctrl . -leftctrl wait-600");
        assertEquals(400 * MousemasterHarness.lineHeight - 1080, harness.pageOffset());
        assertEquals("hint-mode", harness.modeName());
        MousemasterHarness leftClickHarness = openOnWords(turnDurations.getFirst());
        leftClickHarness.keys(leftClickToolHotkey + " , wait-100");
        assertEquals(List.of(), leftClickHarness.wheelUnitCounts());
        assertTrue(leftClickHarness.pressedKeys().contains(new Key("isaltheld", null, null)));
    }

    @Test
    void thePageKeysAreNotEatenInTheContinuousClickTool() throws IOException {
        for (String hotkey : List.of(continuousClickToolHotkey, leftClickToolHotkey)) {
            MousemasterHarness harness = openOnWords(turnDurations.getFirst());
            harness.keys(hotkey + " pagedown wait-100");
            assertEquals("hint-mode", harness.modeName(), hotkey);
            assertEquals(hotkey.equals(continuousClickToolHotkey),
                    harness.passedKeyEvents().stream().anyMatch(event ->
                            event.key().equals(Key.pagedown)), hotkey);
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
