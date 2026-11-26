package mousemaster;

import mousemaster.platform.DesktopCapture;
import mousemaster.platform.MouseController;
import mousemaster.platform.Overlay;
import mousemaster.platform.TextRecognizer;
import mousemaster.platform.TextRecognizer.Word;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextHintTest {

    private final List<Locale> readLanguages = new ArrayList<>();
    private List<TextContainer> containers = List.of(new TextContainer(List.of(
            List.of(word("foo.bar(baz)", new Rectangle(0, 0, 120, 20)),
                    word("qux", new Rectangle(130, 0, 30, 20))),
            List.of(word("next", new Rectangle(0, 30, 40, 20))))));
    private ModeMap modeMap;
    private Mode mode;
    private Rectangle activeWindowRectangle = new Rectangle(0, 0, 1920, 1080);
    private long activeWindowId = 1;
    private int captureCount;

    @Test
    void aWordIsLettersDigitsAndUnderscoresOrOtherCharacters() throws IOException {
        assertEquals(List.of(new Rectangle(0, 0, 30, 20), new Rectangle(30, 0, 10, 20),
                        new Rectangle(40, 0, 30, 20), new Rectangle(70, 0, 10, 20),
                        new Rectangle(80, 0, 30, 20), new Rectangle(110, 0, 10, 20),
                        new Rectangle(130, 0, 30, 20), new Rectangle(0, 30, 40, 20)),
                hintRectangles(Files.readString(Path.of("configuration/vim.properties"))));
    }

    @Test
    void aLongWordIsAWordOfTheReader() throws IOException {
        assertEquals(List.of(new Rectangle(0, 0, 120, 20), new Rectangle(130, 0, 30, 20),
                        new Rectangle(0, 30, 40, 20)),
                hintRectangles(textHintMode("long-word")));
    }

    @Test
    void aLineHasTheWordsOfARowOfAContainer() throws IOException {
        assertEquals(List.of(new Rectangle(0, 0, 160, 20), new Rectangle(0, 30, 40, 20)),
                hintRectangles(textHintMode("line")));
    }

    @Test
    void aLetterAndItsCombiningMarkAreOneCharacter() throws IOException {
        containers = List.of(new TextContainer(
                List.of(List.of(word("éx", new Rectangle(0, 0, 20, 20))))));
        assertEquals(List.of(new Rectangle(0, 0, 10, 20), new Rectangle(10, 0, 10, 20)),
                hintRectangles(textHintMode("character")));
    }

    @Test
    void aNudgeByCellGoesToTheNextCharacterAndKeepsTheColumnAcrossAShortLine()
            throws IOException {
        containers = List.of(new TextContainer(List.of(
                List.of(word("abcd", new Rectangle(0, 0, 40, 20))),
                List.of(word("ab", new Rectangle(0, 30, 20, 20))),
                List.of(word("abcd", new Rectangle(0, 60, 40, 20))))));
        HintManager hintManager = hintManager(characterNudgeMode());
        hintManager.mouseMoved(35, 10);
        hintManager.nudgeTargetDown(1);
        assertEquals(new Point(15, 40), hintManager.target());
        hintManager.nudgeTargetDown(1);
        assertEquals(new Point(35, 70), hintManager.target());
        hintManager.nudgeTargetLeft(1);
        assertEquals(new Point(25, 70), hintManager.target());
        hintManager.nudgeTargetUp(1);
        assertEquals(new Point(15, 40), hintManager.target());
        hintManager.nudgeTargetRight(1);
        hintManager.nudgeTargetRight(1);
        assertEquals(new Point(15, 40), hintManager.target());
        assertEquals(List.of(new Rectangle(10, 30, 10, 20)),
                hintManager.areaRectanglesWithoutInsets(
                        mode.indicator().layerByName().get("target-indicator").area()));
    }

    @Test
    void aNudgeByCellGoesThroughTheLinesInTheOrderOfTheText() throws IOException {
        containers = List.of(
                new TextContainer(List.of(List.of(word("ab", new Rectangle(0, 0, 20, 20))),
                        List.of(word("ab", new Rectangle(0, 30, 20, 20))))),
                new TextContainer(List.of(List.of(word("cd", new Rectangle(200, 0, 20, 20))),
                        List.of(word("cd", new Rectangle(200, 30, 20, 20))))),
                new TextContainer(List.of(List.of(word("ef", new Rectangle(0, 60, 20, 20))))));
        HintManager hintManager = hintManager(characterNudgeMode());
        hintManager.mouseMoved(15, 40);
        hintManager.nudgeTargetRight(1);
        assertEquals(new Point(15, 40), hintManager.target());
        hintManager.nudgeTargetDown(1);
        assertEquals(new Point(205, 10), hintManager.target());
        hintManager.nudgeTargetUp(1);
        assertEquals(new Point(15, 40), hintManager.target());
    }

    @Test
    void aMoveThatHasNoPlaceToGoFailsUntilTheNextKeyEvent() throws IOException {
        HintManager hintManager = hintManager(characterNudgeMode());
        hintManager.mouseMoved(35, 40);
        hintManager.nudgeTargetLeft(1);
        assertFalse(hintManager.moveFailed());
        hintManager.nudgeTargetRight(1);
        hintManager.nudgeTargetRight(1);
        assertTrue(hintManager.moveFailed());
        hintManager.resetMoveFailed();
        assertFalse(hintManager.moveFailed());
        hintManager.moveTargetToNextObjectStart(RecognizedText.TextObject.CHARACTER, 1);
        assertTrue(hintManager.moveFailed());
    }

    @Test
    void aLayerTextShowsEachUnitAtTheTargetWithItsCharacterInASpan() throws IOException {
        containers = List.of(new TextContainer(List.of(List.of(
                word("ab<cd", new Rectangle(0, 0, 50, 20)),
                word("e", new Rectangle(60, 0, 10, 20))))));
        HintManager hintManager = hintManager(characterNudgeMode() + """
                text-hint-mode.lens-indicator.shape=rectangle
                text-hint-mode.lens-indicator.text={targetcharacter}/{targetword}/{targetlongword}/{targetline}
                """);
        hintManager.mouseMoved(15, 10);
        List<IndicatorConfiguration> drawnIndicators = new ArrayList<>();
        IndicatorManager indicatorManager = new IndicatorManager((Overlay) Proxy.newProxyInstance(
                Overlay.class.getClassLoader(), new Class<?>[] {Overlay.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("setIndicator"))
                        drawnIndicators.add((IndicatorConfiguration) args[0]);
                    return null;
                }), new AnimationPlayer(Map.of()), hintManager, () -> new App("test.exe"),
                () -> 0);
        indicatorManager.modeChanged(mode);
        indicatorManager.update(0);
        assertEquals("<span class=target>b</span>/a<span class=target>b</span>/" +
                     "a<span class=target>b</span>&lt;cd/a<span class=target>b</span>&lt;cd e",
                drawnIndicators.getLast().layerByName().get("lens-indicator").text());
        hintManager.mouseMoved(65, 10);
        indicatorManager.update(0);
        assertEquals("<span class=target>e</span>/<span class=target>e</span>/" +
                     "<span class=target>e</span>/ab&lt;cd <span class=target>e</span>",
                drawnIndicators.getLast().layerByName().get("lens-indicator").text());
    }

    @Test
    void nextWordStartMovesTheTargetToTheNextWord() throws IOException {
        HintManager hintManager = hintManager(textHintMode("character"));
        hintManager.mouseMoved(5, 10);
        hintManager.moveTargetToNextObjectStart(RecognizedText.TextObject.WORD, 1);
        assertEquals(new Point(35, 10), hintManager.target());
    }

    @Test
    void aScanRecognizesTheTextAgain() throws IOException {
        HintManager hintManager = hintManager(textHintMode("long-word"));
        containers = List.of(new TextContainer(
                List.of(List.of(word("new", new Rectangle(0, 60, 30, 20))))));
        hintManager.scan();
        assertTrue(hintManager.waitingForUiElements());
        while (hintManager.waitingForUiElements())
            hintManager.completePendingUiHintQuery();
        assertEquals(2, readLanguages.size());
        assertEquals(List.of(new Rectangle(0, 60, 30, 20)),
                hintManager.hintMesh().hints().stream().map(Hint::elementRectangle).toList());
    }

    @Test
    void aSwitchToAModeWithAnotherOcrUnitBuildsItsHintsFromTheLastScan() throws IOException {
        HintManager hintManager = hintManager(textHintMode("long-word") + """
                text-hint-mode.to.character-mode=+c
                character-mode=text-hint-mode
                character-mode.overlay.ocr-unit=character
                """);
        hintManager.modeChanged(modeMap.get("character-mode"));
        assertFalse(hintManager.waitingForUiElements());
        assertEquals(1, readLanguages.size());
        assertEquals(19, hintManager.hintMesh().hints().size());
    }

    @Test
    void theOverlayAreaMovesWithTheActiveWindowAndToAnotherWindow() throws IOException {
        HintManager hintManager = hintManager(textHintMode("word") + """
                text-hint-mode.overlay.area=active-window
                text-hint-mode.scan=-isoverlayareamoving wait-100
                """);
        hintManager.update(Mousemaster.FRAME_INTERVAL);
        assertFalse(hintManager.overlayAreaMoving());
        activeWindowRectangle = new Rectangle(100, 0, 1820, 1080);
        hintManager.update(Mousemaster.FRAME_INTERVAL);
        assertTrue(hintManager.overlayAreaMoving());
        hintManager.update(Mousemaster.FRAME_INTERVAL);
        assertFalse(hintManager.overlayAreaMoving());
        activeWindowId = 2;
        hintManager.update(Mousemaster.FRAME_INTERVAL);
        assertTrue(hintManager.overlayAreaMoving());
    }

    @Test
    void theOverlayAreaIsNotWatchedInAModeWithNoComboOnIsoverlayareamoving()
            throws IOException {
        HintManager hintManager = hintManager(
                textHintMode("word") + "text-hint-mode.overlay.area=active-window\n");
        hintManager.update(Mousemaster.FRAME_INTERVAL);
        activeWindowRectangle = new Rectangle(100, 0, 1820, 1080);
        hintManager.update(Mousemaster.FRAME_INTERVAL);
        assertFalse(hintManager.overlayAreaMoving());
    }

    @Test
    void theReaderReadsTheLanguageOfOcrLanguage() throws IOException {
        hintRectangles(textHintMode("word"));
        hintRectangles(textHintMode("word") + "text-hint-mode.overlay.ocr-language=fr-FR\n");
        assertEquals(Arrays.asList(null, Locale.forLanguageTag("fr-FR")), readLanguages);
    }

    @Test
    void aOcrLanguageIsALanguageTag() {
        assertThrows(IllegalArgumentException.class, () -> hintRectangles(
                textHintMode("word") + "text-hint-mode.overlay.ocr-language=fr_FR\n"));
    }

    @Test
    void theMatchSettingsHaveTheirDefaultsAndReadEachValue() throws IOException {
        hintManager(textHintMode("word"));
        assertNull(mode.hintMesh().matchRegister());
        assertEquals(MatchCase.LETTER, mode.hintMesh().matchCase());
        assertEquals(MatchSyntax.LITERAL, mode.hintMesh().matchSyntax());
        assertEquals(HintFilter.NONE, mode.hintMesh().filter());
        for (Map.Entry<String, MatchCase> entry : Map.of("letter", MatchCase.LETTER, "exact",
                MatchCase.EXACT, "ignore", MatchCase.IGNORE).entrySet()) {
            hintManager(textHintMode("word") + "text-hint-mode.overlay.match-case=" +
                        entry.getKey() + "\n");
            assertEquals(entry.getValue(), mode.hintMesh().matchCase());
        }
        hintManager(textHintMode("word") + """
                text-hint-mode.overlay.match-register=search-register
                text-hint-mode.overlay.match-syntax=literal
                text-hint-mode.overlay.filter=matches
                """);
        assertEquals("search-register", mode.hintMesh().matchRegister());
        assertEquals(MatchSyntax.LITERAL, mode.hintMesh().matchSyntax());
        assertEquals(HintFilter.MATCHES, mode.hintMesh().filter());
        assertThrows(IllegalArgumentException.class, () -> hintManager(
                textHintMode("word") + "text-hint-mode.overlay.match-case=upper\n"));
        assertThrows(IllegalArgumentException.class, () -> hintManager(
                textHintMode("word") + "text-hint-mode.overlay.match-syntax=regex\n"));
        assertThrows(IllegalArgumentException.class, () -> hintManager(
                textHintMode("word") + "text-hint-mode.overlay.match-register=search\n"));
        assertThrows(IllegalArgumentException.class, () -> hintManager(
                textHintMode("word") + "search-register.size=1\n"));
    }

    @Test
    void theFilterPutsOneHintOnEachMatchWithTheMatchedCharactersAsItsCell()
            throws IOException {
        assertEquals(List.of(new Rectangle(40, 0, 20, 20), new Rectangle(80, 0, 20, 20)),
                hintRectangles(filterMode("ba")));
    }

    @Test
    void aMatchOnTwoLinesHasTheCellOfItsCharactersOnTheFirstLine() throws IOException {
        assertEquals(List.of(new Rectangle(150, 0, 10, 20)),
                hintRectangles(regularExpressionFilterMode("x\\\\sn")));
    }

    @Test
    void aMatchIsInOneContainer() throws IOException {
        containers = List.of(new TextContainer(List.of(
                        List.of(word("ab", new Rectangle(0, 0, 20, 20))),
                        List.of(word("xy", new Rectangle(0, 30, 20, 20))),
                        List.of(word("cd", new Rectangle(0, 90, 20, 20))))),
                new TextContainer(List.of(List.of(word("ef", new Rectangle(200, 0, 20, 20))))));
        assertEquals(List.of(new Rectangle(10, 0, 10, 20)),
                hintRectangles(regularExpressionFilterMode("b\\\\sx")));
        assertEquals(List.of(new Rectangle(10, 30, 10, 20)),
                hintRectangles(regularExpressionFilterMode("y\\\\s+c")));
        assertEquals(List.of(), hintRectangles(regularExpressionFilterMode("d\\\\se")));
        assertEquals(List.of(new Rectangle(210, 0, 10, 20)), hintRectangles(filterMode("f")));
    }

    @Test
    void anUppercaseLetterMatchesOnlyItselfUnlessTheMatchCaseIsIgnore() throws IOException {
        assertEquals(List.of(), hintRectangles(filterMode("QUX")));
        assertEquals(List.of(new Rectangle(130, 0, 30, 20)), hintRectangles(
                filterMode("QUX") + "text-hint-mode.overlay.match-case=ignore\n"));
    }

    @Test
    void anEmptyMatchRegisterOrNoFilterGivesTheHintsOfTheOcrUnit() throws IOException {
        List<Rectangle> words = hintRectangles(textHintMode("long-word"));
        assertEquals(words, hintRectangles(textHintMode("long-word") + """
                text-hint-mode.overlay.match-register=undeclared-register
                text-hint-mode.overlay.filter=matches
                """));
        assertEquals(words, hintRectangles(textHintMode("long-word") + """
                search-register.text=qux
                text-hint-mode.overlay.match-register=search-register
                """));
    }

    @Test
    void aFilterThatMatchesNothingLeavesTheOverlayNotEmpty() throws IOException {
        HintManager hintManager = hintManager(filterMode("zzz"));
        assertEquals(List.of(), hintManager.hintMesh().hints());
        assertFalse(hintManager.hintMeshEmpty());
        containers = List.of();
        assertTrue(hintManager(filterMode("zzz")).hintMeshEmpty());
    }

    @Test
    void aSwitchToAModeWithTheFilterBuildsItsHintsFromTheLastScan() throws IOException {
        HintManager hintManager = hintManager(textHintMode("long-word") + """
                search-register.text=qux
                text-hint-mode.to.filter-hint-mode=+f
                filter-hint-mode=text-hint-mode
                filter-hint-mode.overlay.match-register=search-register
                filter-hint-mode.overlay.filter=matches
                """);
        assertEquals(3, hintManager.hintMesh().hints().size());
        hintManager.modeChanged(modeMap.get("filter-hint-mode"));
        assertEquals(List.of(new Rectangle(130, 0, 30, 20)),
                hintManager.hintMesh().hints().stream().map(Hint::elementRectangle).toList());
        assertEquals(1, readLanguages.size());
    }

    @Test
    void aScanThatCapturesTheScreenStartsTwoTurnsAfterItsCommand() throws IOException {
        HintManager hintManager = hintManager(textHintMode("word"));
        int captureCountBeforeTheScan = captureCount;
        hintManager.scan();
        assertTrue(hintManager.waitingForUiElements());
        assertEquals(captureCountBeforeTheScan, captureCount);
        hintManager.completePendingUiHintQuery();
        assertEquals(captureCountBeforeTheScan, captureCount);
        hintManager.completePendingUiHintQuery();
        assertEquals(captureCountBeforeTheScan + 1, captureCount);
    }

    @Test
    void aCycleGoesToTheHotspotOfTheNextOrThePreviousHint() throws IOException {
        HintManager hintManager = hintManager(filterMode("ba"));
        hintManager.mouseMoved(5, 10);
        hintManager.cycleHint(true, 1);
        assertEquals(new Point(50, 10), hintManager.target());
        hintManager.cycleHint(true, 1);
        assertEquals(new Point(90, 10), hintManager.target());
        hintManager.cycleHint(false, 1);
        assertEquals(new Point(50, 10), hintManager.target());
        hintManager.mouseMoved(55, 10);
        hintManager.cycleHint(true, 1);
        assertEquals(new Point(90, 10), hintManager.target());
        hintManager.mouseMoved(85, 10);
        hintManager.cycleHint(false, 1);
        assertEquals(new Point(50, 10), hintManager.target());
        hintManager.mouseMoved(45, 10);
        hintManager.cycleHint(true, 2);
        assertEquals(new Point(90, 10), hintManager.target());
    }

    @Test
    void aCycleAfterTheLastHintFailsUnlessTheCycleWraps() throws IOException {
        HintManager hintManager = hintManager(filterMode("ba"));
        assertFalse(mode.hintMesh().cycleWrapEnabled());
        hintManager.mouseMoved(95, 10);
        hintManager.cycleHint(true, 1);
        assertEquals(new Point(95, 10), hintManager.target());
        assertTrue(hintManager.moveFailed());
        hintManager = hintManager(
                filterMode("ba") + "text-hint-mode.overlay.cycle-wrap-enabled=true\n");
        assertTrue(mode.hintMesh().cycleWrapEnabled());
        hintManager.mouseMoved(95, 10);
        hintManager.cycleHint(true, 1);
        assertEquals(new Point(50, 10), hintManager.target());
        hintManager.cycleHint(false, 1);
        assertEquals(new Point(90, 10), hintManager.target());
        assertFalse(hintManager.moveFailed());
    }

    @Test
    void theCellCharacterOffsetPutsTheHotspotOnACharacterBeforeOrAfterTheCell()
            throws IOException {
        assertEquals(List.of(new Point(50, 10), new Point(90, 10)), hotspots(filterMode("ba")));
        assertEquals(0, mode.hotspots().cellCharacterOffset());
        assertEquals(List.of(new Point(35, 10), new Point(75, 10)),
                hotspots(filterMode("ba") + "text-hint-mode.hotspots.cell-character-offset=-1\n"));
        assertEquals(List.of(new Point(55, 10), new Point(95, 10)),
                hotspots(filterMode("ba") + "text-hint-mode.hotspots.cell-character-offset=1\n"));
        assertEquals(List.of(new Point(115, 10)),
                hotspots(filterMode("q") + "text-hint-mode.hotspots.cell-character-offset=-1\n"));
        assertEquals(List.of(new Point(155, 10)),
                hotspots(filterMode("n") + "text-hint-mode.hotspots.cell-character-offset=-1\n"));
        assertEquals(List.of(new Point(5, 10)),
                hotspots(filterMode("f") + "text-hint-mode.hotspots.cell-character-offset=-1\n"));
    }

    @Test
    void aMatchOfBlanksOnlyIsTheGapBetweenTwoWordsOfALine() throws IOException {
        assertEquals(List.of(new Rectangle(120, 0, 10, 20)),
                blankMatchHintMesh("").hints().stream().map(Hint::elementRectangle).toList());
    }

    /** t and T of vim with a space: the character before the gap, and the one after it. */
    @Test
    void theCellCharacterOffsetCountsAGapAsOnePlace() throws IOException {
        HintMesh before =
                blankMatchHintMesh("text-hint-mode.hotspots.cell-character-offset=-1\n");
        assertEquals(List.of(new Point(115, 10)),
                before.hints().stream().map(before::hotspot).toList());
        HintMesh after =
                blankMatchHintMesh("text-hint-mode.hotspots.cell-character-offset=1\n");
        assertEquals(List.of(new Point(135, 10)),
                after.hints().stream().map(after::hotspot).toList());
    }

    @Test
    void theCellCharacterOffsetDoesNotMoveTheHotspotsOfAGrid() throws IOException {
        String properties = filterMode("ba") + """
                text-hint-mode.to.grid-mode=+g
                grid-mode.overlay.type=grid
                grid-mode.overlay.selection-keys=a b c d
                grid-mode.hotspots.cell-x-percent=0.25
                """;
        assertEquals(gridHotspots(properties), gridHotspots(
                properties + "grid-mode.hotspots.cell-character-offset=-1\n"));
    }

    private List<Point> gridHotspots(String properties) throws IOException {
        HintManager hintManager = hintManager(properties);
        hintManager.modeChanged(modeMap.get("grid-mode"));
        HintMesh hintMesh = hintManager.hintMesh();
        return hintMesh.hints().stream().map(hintMesh::hotspot).toList();
    }

    @Test
    void aCycleGoesToTheHotspotsThatTheCellCharacterOffsetMoves() throws IOException {
        HintManager hintManager = hintManager(
                filterMode("ba") + "text-hint-mode.hotspots.cell-character-offset=-1\n");
        hintManager.mouseMoved(5, 10);
        hintManager.cycleHint(true, 1);
        assertEquals(new Point(35, 10), hintManager.target());
        hintManager.cycleHint(true, 1);
        assertEquals(new Point(75, 10), hintManager.target());
        hintManager.cycleHint(true, 1);
        assertTrue(hintManager.moveFailed());
        hintManager = hintManager(
                filterMode("ba") + "text-hint-mode.hotspots.cell-character-offset=1\n");
        hintManager.mouseMoved(115, 10);
        hintManager.cycleHint(false, 1);
        assertEquals(new Point(95, 10), hintManager.target());
        hintManager.cycleHint(false, 1);
        assertEquals(new Point(55, 10), hintManager.target());
    }

    /** The hotspots are one character outside their cells, as for t and T of vim: from the
     *  hotspot of a hint whose cell is after the target, the target stays. */
    @Test
    void aCycleThatComparesTheCellsGoesToTheHintOfTheNextCell() throws IOException {
        HintManager hintManager = hintManager(filterMode("a") +
                "text-hint-mode.hotspots.cell-character-offset=-1\n" +
                "text-hint-mode.overlay.cycle-comparison=cell\n");
        hintManager.mouseMoved(45, 10);
        hintManager.cycleHint(true, 1);
        assertEquals(new Point(45, 10), hintManager.target());
        assertFalse(hintManager.moveFailed());
        hintManager = hintManager(filterMode("a") +
                "text-hint-mode.hotspots.cell-character-offset=1\n" +
                "text-hint-mode.overlay.cycle-comparison=cell\n");
        hintManager.mouseMoved(105, 10);
        hintManager.cycleHint(false, 1);
        assertEquals(new Point(105, 10), hintManager.target());
        hintManager = hintManager(filterMode("a"));
        assertEquals(CycleComparison.HOTSPOT, mode.hintMesh().cycleComparison());
    }

    @Test
    void cycleNextHintOnAKeyTakesTheMultiplier() throws IOException {
        Path configurationPath = Files.createTempFile("cycle-hint", ".properties");
        Files.write(configurationPath, List.of(
                "key-alias.digit=0 1 2 3 4 5 6 7 8 9",
                "idle-mode.to.text-mode=+t",
                "text-mode.overlay.type=ui-ocr",
                "search-register.text=ba",
                "text-mode.overlay.match-register=search-register",
                "text-mode.overlay.filter=matches",
                "text-mode.write.multiplier=+digit",
                "text-mode.cycle-next.hint=+n",
                "text-mode.cycle-previous.hint=+p",
                "text-mode.mouse.smooth-jump-enabled=false"));
        MousemasterHarness harness = new MousemasterHarness(configurationPath, containers);
        harness.moveMouse(5, 10);
        harness.keys("t wait-100 2 n");
        assertEquals(new Point(90, 10), harness.target());
        harness.keys("p");
        assertEquals(new Point(50, 10), harness.target());
    }

    @Test
    void aLayerFromTheTargetCellToACornerOfTheWindowGetsBothRectangles() throws IOException {
        Path configurationPath = Files.createTempFile("corner", ".properties");
        Files.write(configurationPath, List.of(
                "idle-mode.to.text-mode=+t",
                "text-mode.overlay.type=ui-ocr",
                "text-mode.line-indicator.shape=rectangle",
                "text-mode.line-indicator.position=target-cell-top",
                "text-mode.line-indicator.end-position=active-window-bottom-right"));
        MousemasterHarness harness = new MousemasterHarness(configurationPath, containers);
        harness.moveMouse(5, 10);
        harness.keys("t wait-100");
        assertEquals(Set.of(Area.TARGET_CELL, Area.ACTIVE_WINDOW),
                harness.drawnRectanglesByArea().keySet());
    }

    @Test
    void aModeWithTheTargetLineAsItsAreaKeepsTheHintsOfTheLastScanOnThatLine()
            throws IOException {
        HintManager hintManager = hintManager(textHintMode("long-word") + """
                text-hint-mode.to.line-mode=+l
                line-mode=text-hint-mode
                line-mode.overlay.area=target-line
                """);
        hintManager.mouseMoved(5, 10);
        hintManager.modeChanged(modeMap.get("line-mode"));
        assertEquals(List.of(new Rectangle(0, 0, 120, 20), new Rectangle(130, 0, 30, 20)),
                hintManager.hintMesh().hints().stream().map(Hint::elementRectangle).toList());
        hintManager.modeChanged(modeMap.get("text-hint-mode"));
        assertEquals(3, hintManager.hintMesh().hints().size());
        assertEquals(1, readLanguages.size());
    }

    @Test
    void theFilterWithTheTargetLineAsItsAreaKeepsTheMatchesOnThatLine() throws IOException {
        HintManager hintManager =
                hintManager(filterMode("x") + "text-hint-mode.overlay.area=target-line\n");
        hintManager.mouseMoved(5, 40);
        hintManager.modeChanged(modeMap.get("text-hint-mode"));
        assertEquals(List.of(new Rectangle(20, 30, 10, 20)),
                hintManager.hintMesh().hints().stream().map(Hint::elementRectangle).toList());
    }

    @Test
    void anAreaOfTheTextAtTheTargetIsThatUnitOfTheLastRead() throws IOException {
        containers = List.of(new TextContainer(List.of(
                List.of(word("ab", new Rectangle(0, 0, 20, 20)),
                        word("cd", new Rectangle(30, 0, 20, 20))),
                List.of(word("ef", new Rectangle(0, 30, 20, 20))),
                List.of(word("gh", new Rectangle(0, 90, 20, 20))))));
        HintManager hintManager = hintManager(textHintMode("word") + """
                text-hint-mode.character-indicator.area=target-character
                text-hint-mode.word-indicator.area=target-word
                text-hint-mode.line-indicator.area=target-line
                text-hint-mode.paragraph-indicator.area=target-paragraph
                """);
        hintManager.mouseMoved(35, 10);
        assertEquals(List.of(new Rectangle(30, 0, 10, 20)),
                rectanglesOf(hintManager, "character-indicator"));
        assertEquals(List.of(new Rectangle(30, 0, 20, 20)),
                rectanglesOf(hintManager, "word-indicator"));
        assertEquals(List.of(new Rectangle(0, 0, 50, 20)),
                rectanglesOf(hintManager, "line-indicator"));
        assertEquals(List.of(new Rectangle(0, 0, 50, 50)),
                rectanglesOf(hintManager, "paragraph-indicator"));
        hintManager.mouseMoved(5, 65);
        assertEquals(List.of(new Rectangle(0, 60, 10, 20)),
                rectanglesOf(hintManager, "paragraph-indicator"));
        containers = List.of();
        assertEquals(List.of(), rectanglesOf(hintManager(textHintMode("word") +
                "text-hint-mode.line-indicator.area=target-line\n"), "line-indicator"));
    }

    private List<Rectangle> rectanglesOf(HintManager hintManager, String layerName) {
        return hintManager.areaRectanglesWithoutInsets(
                mode.indicator().layerByName().get(layerName).area());
    }

    private static String filterMode(String registerText) {
        return textHintMode("word") + "search-register.text=" + registerText + "\n" + """
                text-hint-mode.overlay.match-register=search-register
                text-hint-mode.overlay.filter=matches
                text-hint-mode.mouse.smooth-jump-enabled=false
                """;
    }

    private static String regularExpressionFilterMode(String registerText) {
        return filterMode(registerText) +
               "text-hint-mode.overlay.match-syntax=regular-expression\n";
    }

    private static String characterNudgeMode() {
        return textHintMode("character") + """
                text-hint-mode.mouse.nudge-unit=cell
                text-hint-mode.overlay.visible=false
                text-hint-mode.target-indicator.area=target-cell
                """;
    }

    private static String textHintMode(String ocrUnit) {
        return """
                idle-mode.to.text-hint-mode=+t
                text-hint-mode.to.idle-mode=+esc
                text-hint-mode.overlay.selection-keys=a b c d
                text-hint-mode.overlay.type=ui-ocr
                text-hint-mode.overlay.ocr-unit=""" + ocrUnit + "\n";
    }

    /** The field writes a space into the match register, as f then a space does. */
    private HintMesh blankMatchHintMesh(String properties) throws IOException {
        HintManager hintManager = hintManager(textHintMode("word") + """
                text-hint-mode.overlay.match-register=search-register
                text-hint-mode.overlay.filter=matches
                text-hint-mode.field-register=search-register
                """ + properties);
        hintManager.writeField(" ");
        return hintManager.hintMesh();
    }

    private List<Rectangle> hintRectangles(String properties) throws IOException {
        List<Rectangle> rectangles = new ArrayList<>();
        for (Hint hint : hintManager(properties).hintMesh().hints())
            rectangles.add(hint.elementRectangle());
        return rectangles;
    }

    private List<Point> hotspots(String properties) throws IOException {
        HintMesh hintMesh = hintManager(properties).hintMesh();
        return hintMesh.hints().stream().map(hintMesh::hotspot).toList();
    }

    private HintManager hintManager(String properties) throws IOException {
        Configuration configuration = ConfigurationParser.parse(
                PropertiesReader.readPropertiesFile(
                        new BufferedReader(new StringReader(properties))),
                KeyboardLayout.keyboardLayoutByShortName.get("us-qwerty"));
        modeMap = configuration.modeMap();
        mode = modeMap.get("text-hint-mode");
        Overlay overlay = (Overlay) Proxy.newProxyInstance(Overlay.class.getClassLoader(),
                new Class<?>[] {Overlay.class}, (proxy, method, args) ->
                        switch (method.getName()) {
                            case "activeWindowRectangle" -> activeWindowRectangle;
                            case "activeWindowId" -> activeWindowId;
                            case "captureDesktop" -> {
                                captureCount++;
                                yield null;
                            }
                            default -> null;
                        });
        ScreenManager screenManager = new ScreenManager(
                () -> Set.of(new Screen(new Rectangle(0, 0, 1920, 1080), 96, 1)));
        MouseManager mouseManager =
                new MouseManager(screenManager, proxy(MouseController.class));
        HintManager hintManager = new HintManager(Map.of(), Map.of(),
                configuration.textByRegisterName(), screenManager, mouseManager, overlay, null,
                () -> new App("test.exe"), new KeyRedactor(KeyRedaction.NONE),
                new Vision(overlay, new TextRecognizer() {
                    @Override
                    public RecognizedText recognize(List<DesktopCapture> captures,
                                                    Locale language) {
                        readLanguages.add(language);
                        return new RecognizedText(containers);
                    }

                    @Override
                    public int allowedCaptureWidthAndHeight() {
                        return 10000;
                    }
                }));
        mouseManager.modeChanged(mode);
        hintManager.modeChanged(mode);
        while (hintManager.hintMesh() == null)
            hintManager.completePendingUiHintQuery();
        return hintManager;
    }

    /** Each character gets an equal part of the width of the word. */
    static Word word(String text, Rectangle rectangle) {
        BreakIterator characterBreaks = BreakIterator.getCharacterInstance();
        characterBreaks.setText(text);
        int characterCount = 0;
        while (characterBreaks.next() != BreakIterator.DONE)
            characterCount++;
        List<Rectangle> characterRectangles = new ArrayList<>();
        for (int characterIndex = 0; characterIndex < characterCount; characterIndex++) {
            int x = rectangle.x() + rectangle.width() * characterIndex / characterCount;
            characterRectangles.add(new Rectangle(x, rectangle.y(),
                    rectangle.x() + rectangle.width() * (characterIndex + 1) / characterCount -
                    x, rectangle.height()));
        }
        return new Word(text, rectangle, characterRectangles);
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
                (proxy, method, args) -> null);
    }

}
