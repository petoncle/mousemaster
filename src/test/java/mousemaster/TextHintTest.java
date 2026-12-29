package mousemaster;

import mousemaster.animation.AnimationPlayer;
import mousemaster.configuration.Configuration;
import mousemaster.configuration.ConfigurationParser;
import mousemaster.configuration.PropertiesReader;
import mousemaster.hint.Hint;
import mousemaster.hint.HintFilter;
import mousemaster.hint.HintManager;
import mousemaster.hint.HintMesh;
import mousemaster.hint.HintRectangles;
import mousemaster.indicator.IndicatorConfiguration;
import mousemaster.indicator.IndicatorManager;
import mousemaster.indicator.IndicatorPosition;
import mousemaster.indicator.IndicatorSnapshot;
import mousemaster.indicator.LayerAnchor;
import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyEvent;
import mousemaster.keyboard.KeyRedaction;
import mousemaster.keyboard.KeyRedactor;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.mode.Mode;
import mousemaster.mode.ModeMap;
import mousemaster.mouse.MouseManager;
import mousemaster.ocr.OcrEngine;
import mousemaster.ocr.RecognizedText;
import mousemaster.ocr.TextBlock;
import mousemaster.ocr.TextRecognizer.Word;
import mousemaster.pattern.MatchCase;
import mousemaster.pattern.MatchSyntax;
import mousemaster.pattern.PatternConfiguration;
import mousemaster.platform.App;
import mousemaster.platform.DesktopCapture;
import mousemaster.platform.DesktopChanges;
import mousemaster.platform.MouseController;
import mousemaster.platform.Overlay;
import mousemaster.screen.Area;
import mousemaster.screen.AreaSize;
import mousemaster.screen.AreaSizeSource;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;
import mousemaster.screen.ScreenManager;
import mousemaster.vision.Vision;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.BreakIterator;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextHintTest {

    private final List<Locale> readLanguages = new ArrayList<>();
    private final List<OcrEngine> readEngines = new ArrayList<>();
    private List<TextBlock> blocks = List.of(new TextBlock(List.of(
            List.of(word("foo.bar(baz)", new Rectangle(0, 0, 120, 20)),
                    word("qux", new Rectangle(130, 0, 30, 20))),
            List.of(word("next", new Rectangle(0, 30, 40, 20))))));
    private ModeMap modeMap;
    private String modeName = "text-hint-mode";
    private Mode mode;
    private Map<String, PatternConfiguration> patternConfigurationByName;
    private Rectangle activeWindowRectangle = new Rectangle(0, 0, 1920, 1080);
    private long activeWindowId = 1;
    private int captureCount;
    private final DesktopChanges desktopChanges = new DesktopChanges();

    @Test
    void aWordIsLettersDigitsAndUnderscoresOrOtherCharacters() throws IOException {
        modeName = "vim-text-hint-mode";
        assertEquals(List.of(new Rectangle(0, -5, 30, 30), new Rectangle(30, -5, 10, 30),
                        new Rectangle(40, -5, 30, 30), new Rectangle(70, -5, 10, 30),
                        new Rectangle(80, -5, 30, 30), new Rectangle(110, -5, 10, 30),
                        new Rectangle(130, -5, 30, 30), new Rectangle(0, 25, 40, 30)),
                hintRectangles(Files.readString(Path.of("src/test/resources/vim-only.properties"))));
    }

    @Test
    void aLongWordIsAWordOfTheReader() throws IOException {
        assertEquals(List.of(new Rectangle(0, -5, 120, 30), new Rectangle(130, -5, 30, 30),
                        new Rectangle(0, 25, 40, 30)),
                hintRectangles(textHintMode("long-word")));
    }

    @Test
    void aLineHasTheWordsOfARowOfABlock() throws IOException {
        assertEquals(List.of(new Rectangle(0, -5, 160, 30), new Rectangle(0, 25, 40, 30)),
                hintRectangles(textHintMode("line")));
    }

    @Test
    void aLetterAndItsCombiningMarkAreOneCharacter() throws IOException {
        blocks = List.of(new TextBlock(
                List.of(List.of(word("éx", new Rectangle(0, 0, 20, 20))))));
        assertEquals(List.of(new Rectangle(0, 0, 10, 20), new Rectangle(10, 0, 10, 20)),
                hintRectangles(textHintMode("character")));
    }

    @Test
    void aNudgeByCellGoesToTheNextCharacterAndKeepsTheColumnAcrossAShortLine()
            throws IOException {
        blocks = List.of(new TextBlock(List.of(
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
        assertEquals(List.of(new Rectangle(10, 25, 10, 30)),
                hintManager.areaRectanglesWithoutInsets(
                        mode.indicator().layerByName().get("target-indicator").area()));
    }

    /**
     * The second line on the left is indented. The block on the right comes first in the order of
     * the text, but it is not below. After the left column, gh is the nearest block below.
     */
    @Test
    void aVerticalNudgeByCellGoesFirstToTheLinesInTheColumnsOfItsBlock() throws IOException {
        blocks = List.of(
                new TextBlock(List.of(List.of(word("ab", new Rectangle(0, 0, 20, 20))),
                        List.of(word("ab", new Rectangle(40, 30, 20, 20))))),
                new TextBlock(List.of(List.of(word("cd", new Rectangle(200, 0, 20, 20))),
                        List.of(word("cd", new Rectangle(200, 30, 20, 20))))),
                new TextBlock(List.of(List.of(word("ef", new Rectangle(0, 60, 20, 20))))),
                new TextBlock(List.of(List.of(word("gh", new Rectangle(200, 90, 20, 20))))));
        HintManager hintManager = hintManager(characterNudgeMode());
        hintManager.mouseMoved(15, 10);
        hintManager.nudgeTargetRight(1);
        assertEquals(new Point(15, 10), hintManager.target());
        hintManager.nudgeTargetDown(1);
        assertEquals(new Point(45, 40), hintManager.target());
        hintManager.nudgeTargetDown(1);
        assertEquals(new Point(15, 70), hintManager.target());
        hintManager.nudgeTargetDown(1);
        assertEquals(new Point(205, 100), hintManager.target());
        hintManager.nudgeTargetUp(1);
        assertEquals(new Point(205, 40), hintManager.target());
    }

    /**
     * The block on the left starts lower and ends higher than the block on the right. The series
     * goes down through the block on the left, then up from below it.
     */
    @Test
    void aVerticalNudgeByCellGoesIntoTheBlockNearestToItsColumnOfTheBlocksSideBySide()
            throws IOException {
        blocks = List.of(
                new TextBlock(List.of(List.of(
                        word("abcdefghijklmnopqrstuv", new Rectangle(0, 0, 220, 20))))),
                new TextBlock(List.of(List.of(word("ab", new Rectangle(0, 40, 20, 20))),
                        List.of(word("ab", new Rectangle(0, 70, 20, 20))))),
                new TextBlock(List.of(List.of(word("cd", new Rectangle(200, 30, 20, 20))),
                        List.of(word("cd", new Rectangle(200, 60, 20, 20))),
                        List.of(word("cd", new Rectangle(200, 90, 20, 20))))),
                new TextBlock(List.of(List.of(
                        word("abcdefghijklmnopqrstuv", new Rectangle(0, 120, 220, 20))))));
        HintManager hintManager = hintManager(characterNudgeMode());
        hintManager.mouseMoved(15, 10);
        hintManager.nudgeTargetDown(1);
        assertEquals(new Point(15, 50), hintManager.target());
        hintManager.nudgeTargetDown(2);
        assertEquals(new Point(15, 130), hintManager.target());
        hintManager.nudgeTargetUp(1);
        assertEquals(new Point(15, 80), hintManager.target());
    }

    /** The short line is a block of its own, and that block is not under the column. */
    @Test
    void aVerticalNudgeByCellKeepsTheColumnAcrossAShortBlock() throws IOException {
        blocks = List.of(
                new TextBlock(List.of(List.of(word("abcd", new Rectangle(0, 0, 40, 20))))),
                new TextBlock(List.of(List.of(word("ab", new Rectangle(0, 30, 20, 20))))),
                new TextBlock(List.of(List.of(word("abcd", new Rectangle(0, 60, 40, 20))))));
        HintManager hintManager = hintManager(characterNudgeMode());
        hintManager.mouseMoved(35, 10);
        hintManager.nudgeTargetDown(1);
        assertEquals(new Point(15, 40), hintManager.target());
        hintManager.nudgeTargetDown(1);
        assertEquals(new Point(35, 70), hintManager.target());
    }

    @Test
    void aCommandThatFindsNoPointFailsUntilTheNextKeyEvent() throws IOException {
        HintManager hintManager = hintManager(characterNudgeMode());
        hintManager.mouseMoved(35, 40);
        hintManager.nudgeTargetLeft(1);
        assertFalse(hintManager.commandFailed());
        hintManager.nudgeTargetRight(1);
        hintManager.nudgeTargetRight(1);
        assertTrue(hintManager.commandFailed());
        hintManager.resetCommandFailed();
        assertFalse(hintManager.commandFailed());
        hintManager.moveTargetToNextObjectStart(RecognizedText.TextObject.CHARACTER, 1);
        assertTrue(hintManager.commandFailed());
    }

    @Test
    void aLayerTextShowsEachUnitAtTheTargetWithItsCharacterInASpan() throws IOException {
        blocks = List.of(new TextBlock(List.of(List.of(
                word("ab<cd", new Rectangle(0, 0, 50, 20)),
                word("e", new Rectangle(60, 0, 10, 20))))));
        HintManager hintManager = hintManager(characterNudgeMode() + """
                text-hint-mode.lens-indicator.shape=rectangle
                text-hint-mode.lens-indicator.text={targetcharacter}/{targetword}/{targetlongword}/{targetline}
                """);
        hintManager.mouseMoved(15, 10);
        assertEquals("<span class=target>b</span>/a<span class=target>b</span>/" +
                     "a<span class=target>b</span>&lt;cd/a<span class=target>b</span>&lt;cd&nbsp;e",
                lensText(hintManager));
        hintManager.mouseMoved(65, 10);
        assertEquals("<span class=target>e</span>/<span class=target>e</span>/" +
                     "<span class=target>e</span>/ab&lt;cd&nbsp;<span class=target>e</span>",
                lensText(hintManager));
        hintManager.mouseMoved(55, 10);
        String blank = "<span class=target>&nbsp;</span>";
        assertEquals(blank + "/" + blank + "/" + blank + "/ab&lt;cd" + blank + "e",
                lensText(hintManager));
    }

    @Test
    void aLayerTextHasASpaceWhereTheSentenceGoesOnToTheNextLine() throws IOException {
        blocks = List.of(MousemasterHarness.block(0, 0, "It goes", "on."));
        HintManager hintManager = hintManager(characterNudgeMode() + """
                text-hint-mode.lens-indicator.shape=rectangle
                text-hint-mode.lens-indicator.text={targetsentence}
                """);
        hintManager.mouseMoved(5, 10);
        assertEquals("<span class=target>I</span>t&nbsp;goes&nbsp;on.", lensText(hintManager));
    }

    private String lensText(HintManager hintManager) {
        List<IndicatorConfiguration> drawnIndicators = new ArrayList<>();
        Screen screen = new Screen(new Rectangle(0, 0, 1920, 1080), 96, 1);
        AnimationPlayer animationPlayer = new AnimationPlayer(Map.of());
        IndicatorManager indicatorManager = new IndicatorManager((Overlay) Proxy.newProxyInstance(
                Overlay.class.getClassLoader(), new Class<?>[] {Overlay.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("setIndicator"))
                        drawnIndicators.add(((IndicatorSnapshot) args[0]).indicator(
                                animationPlayer.updateTime()));
                    if (method.getName().equals("layerAnchor"))
                        return new LayerAnchor(new Rectangle(5, 10, 1, 1), new Point(0, 0), screen,
                                Set.of(screen), (Map<IndicatorPosition, List<Point>>) args[0],
                                (Map<Area, List<Rectangle>>) args[1],
                                (Map<Point, HintRectangles>) args[2]);
                    return null;
                }), animationPlayer, hintManager, () -> new App("test.exe"),
                () -> 0, () -> null, () -> null, () -> 0);
        indicatorManager.modeChanged(mode);
        indicatorManager.update(0);
        return drawnIndicators.getLast().layerByName().get("lens-indicator").text();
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
        blocks = List.of(new TextBlock(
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
        assertEquals(20, hintManager.hintMesh().hints().size());
    }

    @Test
    void aSwitchToAModeWithAnotherOcrEngineScansAgain() throws IOException {
        HintManager hintManager = hintManager(textHintMode("word") + """
                text-hint-mode.to.fast-mode=+f
                fast-mode=text-hint-mode
                fast-mode.overlay.ocr-engine=fast
                """);
        hintManager.modeChanged(modeMap.get("fast-mode"));
        assertTrue(hintManager.waitingForUiElements());
    }

    /** The mouse moves after the scan, and the target follows it. */
    @Test
    void aSwitchToAModeWithAnotherUiOrderOrdersTheHintsOfTheLastScanFromWhereThePointIs()
            throws IOException {
        HintManager hintManager = hintManager(textHintMode("word") + """
                text-hint-mode.to.nearest-mode=+n
                nearest-mode=text-hint-mode
                nearest-mode.overlay.ui-order=target
                """);
        hintManager.mouseMoved(135, 10);
        hintManager.modeChanged(modeMap.get("nearest-mode"));
        assertFalse(hintManager.waitingForUiElements());
        assertEquals(1, readLanguages.size());
        assertEquals(List.of(new Rectangle(130, -5, 30, 30), new Rectangle(110, -5, 10, 30)),
                hintManager.hintMesh().hints().subList(0, 2).stream()
                           .map(Hint::elementRectangle).toList());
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
    void theOverlayAreaIsNotTrackedInAModeWithNoScanAndNoComboOnIsoverlayareamoving()
            throws IOException {
        HintManager hintManager = hintManager("""
                idle-mode.to.text-hint-mode=+t
                text-hint-mode.overlay.type=grid
                text-hint-mode.overlay.area=active-window
                """);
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
    void theReaderReadsWithTheEngineOfOcrEngine() throws IOException {
        hintRectangles(textHintMode("word"));
        hintRectangles(textHintMode("word") + "text-hint-mode.overlay.ocr-engine=fast\n");
        assertEquals(List.of(OcrEngine.ACCURATE, OcrEngine.FAST), readEngines);
    }

    @Test
    void aOcrLanguageIsALanguageTag() {
        assertThrows(IllegalArgumentException.class, () -> hintRectangles(
                textHintMode("word") + "text-hint-mode.overlay.ocr-language=fr_FR\n"));
    }

    @Test
    void aPatternHasItsDefaultsAndReadsEachValue() throws IOException {
        hintManager(textHintMode("word") + "a-pattern.register=search-register\n");
        assertEquals(new PatternConfiguration("search-register", MatchSyntax.LITERAL,
                        MatchCase.EXACT_IF_UPPERCASE, null, 0.5, 0.5, 0, true, false),
                patternConfigurationByName.get("a-pattern"));
        assertNull(mode.hintMesh().matchPattern());
        assertEquals(HintFilter.NONE, mode.hintMesh().filter());
        hintManager(textHintMode("word") + """
                a-pattern.register=search-register
                a-pattern.syntax=regular-expression
                a-pattern.case=exact
                a-pattern.area=target-line
                a-pattern.cell-x-percent=0
                a-pattern.cell-y-percent=1
                a-pattern.cell-character-offset=-1
                a-pattern.cycle-move-required=false
                a-pattern.cycle-wrap-enabled=true
                text-hint-mode.overlay.match-pattern=a-pattern
                text-hint-mode.overlay.filter=matches
                """);
        assertEquals(new PatternConfiguration("search-register", MatchSyntax.REGULAR_EXPRESSION,
                        MatchCase.EXACT,
                        new Area(new AreaSize(AreaSizeSource.TARGET_LINE, 1, 1, 0, 0, 0, 0), null),
                        0, 1, -1, false, true),
                patternConfigurationByName.get("a-pattern"));
        assertEquals("a-pattern", mode.hintMesh().matchPattern());
        assertEquals(HintFilter.MATCHES, mode.hintMesh().filter());
        hintManager(textHintMode("word") + "a-pattern.case=ignore\n");
        assertEquals(MatchCase.IGNORE, patternConfigurationByName.get("a-pattern").matchCase());
        for (String invalidLine : List.of("a-pattern.case=upper", "a-pattern.syntax=regex",
                "a-pattern.register=search", "a-pattern.area=matches", "a-pattern.size=1",
                "search-register.size=1", "text-hint-mode.overlay.match-pattern=b-pattern",
                "text-hint-mode.cycle-next.b-pattern=+n"))
            assertThrows(IllegalArgumentException.class, () -> hintManager(
                    textHintMode("word") + "a-pattern.register=search-register\n" +
                    invalidLine + "\n"));
    }

    @Test
    void aPatternTakesTheSettingsOfItsParentAndItsOwnSettingsReplaceThem() throws IOException {
        hintManager(textHintMode("word") + """
                a-pattern.register=search-register
                a-pattern.case=exact
                a-pattern.cell-character-offset=-1
                b-pattern=a-pattern
                b-pattern.cell-character-offset=1
                c-pattern=b-pattern
                """);
        PatternConfiguration grandchild = patternConfigurationByName.get("c-pattern");
        assertEquals("search-register", grandchild.register());
        assertEquals(MatchCase.EXACT, grandchild.matchCase());
        assertEquals(1, grandchild.cellCharacterOffset());
        assertEquals(-1, patternConfigurationByName.get("a-pattern").cellCharacterOffset());
        for (String invalidLines : List.of("a-pattern=b-pattern\nb-pattern=a-pattern\n",
                "a-pattern=b-pattern\n", "a-pattern=search-register\n"))
            assertThrows(IllegalArgumentException.class,
                    () -> hintManager(textHintMode("word") + invalidLines));
    }
    @Test
    void theFilterPutsOneHintOnEachMatchWithTheMatchedCharactersAsItsCell()
            throws IOException {
        assertEquals(List.of(new Rectangle(40, -5, 20, 30), new Rectangle(80, -5, 20, 30)),
                hintRectangles(filterMode("ba")));
    }

    @Test
    void aMatchOnTwoLinesHasTheCellOfItsCharactersOnTheFirstLine() throws IOException {
        assertEquals(List.of(new Rectangle(150, -5, 10, 30)),
                hintRectangles(regularExpressionFilterMode("x\\\\sn")));
    }

    @Test
    void aMatchIsInOneBlock() throws IOException {
        blocks = List.of(new TextBlock(List.of(
                        List.of(word("ab", new Rectangle(0, 0, 20, 20))),
                        List.of(word("xy", new Rectangle(0, 30, 20, 20))),
                        List.of(word("cd", new Rectangle(0, 90, 20, 20))))),
                new TextBlock(List.of(List.of(word("ef", new Rectangle(200, 0, 20, 20))))));
        assertEquals(List.of(new Rectangle(10, -5, 10, 30)),
                hintRectangles(regularExpressionFilterMode("b\\\\sx")));
        assertEquals(List.of(new Rectangle(10, 25, 10, 30)),
                hintRectangles(regularExpressionFilterMode("y\\\\s+c")));
        assertEquals(List.of(), hintRectangles(regularExpressionFilterMode("d\\\\se")));
        assertEquals(List.of(new Rectangle(210, 0, 10, 20)), hintRectangles(filterMode("f")));
    }

    @Test
    void anUppercaseLetterMatchesOnlyItselfUnlessTheMatchCaseIsIgnore() throws IOException {
        assertEquals(List.of(), hintRectangles(filterMode("QUX")));
        assertEquals(List.of(new Rectangle(130, -5, 30, 30)), hintRectangles(
                filterMode("QUX") + "search-pattern.case=ignore\n"));
    }

    @Test
    void aPatternWithoutTheFilterKeepsTheHintsOfTheOcrUnit() throws IOException {
        List<Rectangle> words = hintRectangles(textHintMode("long-word"));
        assertEquals(words, hintRectangles(textHintMode("long-word") + """
                search-register.text=qux
                search-pattern.register=search-register
                text-hint-mode.overlay.match-pattern=search-pattern
                """));
    }

    @Test
    void aFilterThatMatchesNothingLeavesTheOverlayNotEmpty() throws IOException {
        HintManager hintManager = hintManager(filterMode("zzz"));
        assertEquals(List.of(), hintManager.hintMesh().hints());
        assertFalse(hintManager.hintMeshEmpty());
        blocks = List.of();
        assertTrue(hintManager(filterMode("zzz")).hintMeshEmpty());
    }

    @Test
    void aSwitchToAModeWithTheFilterBuildsItsHintsFromTheLastScan() throws IOException {
        HintManager hintManager = hintManager(textHintMode("long-word") + """
                search-register.text=qux
                text-hint-mode.to.filter-hint-mode=+f
                search-pattern.register=search-register
                filter-hint-mode=text-hint-mode
                filter-hint-mode.overlay.match-pattern=search-pattern
                filter-hint-mode.overlay.filter=matches
                """);
        assertEquals(3, hintManager.hintMesh().hints().size());
        hintManager.modeChanged(modeMap.get("filter-hint-mode"));
        assertEquals(List.of(new Rectangle(130, -5, 30, 30)),
                hintManager.hintMesh().hints().stream().map(Hint::elementRectangle).toList());
        assertEquals(1, readLanguages.size());
    }

    /** The scan captures the text and the band that the still screen compares. */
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
        assertEquals(captureCountBeforeTheScan + 3, captureCount);
    }

    /** The labels in the order of the hints: a, b, ca, cb, cc, cd, da, db. c keeps bar ( baz ). */
    @Test
    void firstHintGoesToTheHotspotOfTheNthHintThatTheTypedKeysKeep() throws IOException {
        HintManager hintManager = hintManager(textHintMode("word"));
        hintManager.moveTargetToFirstHint(2);
        assertEquals(new Point(35, 10), hintManager.target());
        hintManager.selectHintKey(new KeyEvent.PressKeyEvent(Instant.EPOCH, Key.ofName("c")));
        hintManager.moveTargetToFirstHint(1);
        assertEquals(new Point(55, 10), hintManager.target());
        hintManager.moveTargetToFirstHint(9);
        assertEquals(new Point(115, 10), hintManager.target());
    }

    /**
     * The character after foo is the dot, a blank is after the parenthesis, qux ends its line,
     * and q is after the blank before it.
     */
    @Test
    void theBoxOfAHintWithNextCharacterIsOnTheCharacterAfterItsCell() throws IOException {
        String nextCharacterLine = "text-hint-mode.overlay.box-center=next-character\n";
        HintMesh hintMesh = hintManager(textHintMode("word") + nextCharacterLine).hintMesh();
        List<Hint> hints = hintMesh.hints();
        assertEquals(List.of(new Point(35, 10), new Point(125, 10), new Point(165, 10)),
                List.of(hintMesh.boxCenter(hints.get(0)), hintMesh.boxCenter(hints.get(5)),
                        hintMesh.boxCenter(hints.get(6))));
        HintMesh blankHintMesh = blankMatchHintManager(nextCharacterLine).hintMesh();
        assertEquals(new Point(135, 10),
                blankHintMesh.boxCenter(blankHintMesh.hints().getFirst()));
    }

    @Test
    void theBoxOfAHintIsAtTheCenterOfItsCellByDefault() throws IOException {
        HintMesh hintMesh = hintManager(textHintMode("word")).hintMesh();
        assertEquals(new Point(15, 10), hintMesh.boxCenter(hintMesh.hints().getFirst()));
    }

    @Test
    void onlyAUiOcrOverlayHasABoxCenterOnTheNextCharacter() {
        assertThrows(IllegalArgumentException.class, () -> hintManager("""
                idle-mode.to.grid-mode=+g
                grid-mode.overlay.type=grid
                grid-mode.overlay.box-center=next-character
                """));
    }

    /** The scan found text: the overlay is not empty. */
    @Test
    void aPatternWithNoTextGivesNoHintOnTheMatches() throws IOException {
        HintManager hintManager = hintManager(textHintMode("word") + """
                search-pattern.register=search-register
                text-hint-mode.overlay.match-pattern=search-pattern
                text-hint-mode.overlay.filter=matches
                """);
        assertEquals(List.of(), hintManager.hintMesh().hints());
        assertFalse(hintManager.hintMeshEmpty());
    }

    @Test
    void aCycleGoesToTheHotspotOfTheNextOrThePreviousHint() throws IOException {
        HintManager hintManager = hintManager(filterMode("ba"));
        hintManager.mouseMoved(5, 10);
        hintManager.cycleHint(true, 1);
        assertEquals(new Point(55, 10), hintManager.target());
        hintManager.cycleHint(true, 1);
        assertEquals(new Point(95, 10), hintManager.target());
        hintManager.cycleHint(false, 1);
        assertEquals(new Point(55, 10), hintManager.target());
        hintManager.mouseMoved(55, 10);
        hintManager.cycleHint(true, 1);
        assertEquals(new Point(95, 10), hintManager.target());
        hintManager.mouseMoved(85, 10);
        hintManager.cycleHint(false, 1);
        assertEquals(new Point(55, 10), hintManager.target());
        hintManager.mouseMoved(45, 10);
        hintManager.cycleHint(true, 2);
        assertEquals(new Point(95, 10), hintManager.target());
    }

    @Test
    void aCycleAfterTheLastHintFailsUnlessTheCycleWraps() throws IOException {
        HintManager hintManager = hintManager(filterMode("ba"));
        assertFalse(mode.hintMesh().cycleWrapEnabled());
        hintManager.mouseMoved(95, 10);
        hintManager.cycleHint(true, 1);
        assertEquals(new Point(95, 10), hintManager.target());
        assertTrue(hintManager.commandFailed());
        hintManager = hintManager(
                filterMode("ba") + "text-hint-mode.overlay.cycle-wrap-enabled=true\n");
        assertTrue(mode.hintMesh().cycleWrapEnabled());
        hintManager.mouseMoved(95, 10);
        hintManager.cycleHint(true, 1);
        assertEquals(new Point(55, 10), hintManager.target());
        assertTrue(hintManager.cycleWrapped());
        hintManager.cycleHint(true, 1);
        assertEquals(new Point(95, 10), hintManager.target());
        assertFalse(hintManager.cycleWrapped());
        hintManager.cycleHint(true, 1);
        hintManager.cycleHint(false, 1);
        assertEquals(new Point(95, 10), hintManager.target());
        assertFalse(hintManager.commandFailed());
    }

    @Test
    void aPatternCycleGoesToTheMatchesOfThePatternAndNotToTheHints() throws IOException {
        HintManager hintManager = hintManager(patternMode("ba"));
        assertEquals(8, hintManager.hintMesh().hints().size());
        hintManager.mouseMoved(5, 10);
        hintManager.cyclePattern("search-pattern", true, 1);
        assertEquals(new Point(55, 10), hintManager.target());
        hintManager.cyclePattern("search-pattern", true, 1);
        assertEquals(new Point(95, 10), hintManager.target());
        hintManager.cyclePattern("search-pattern", false, 1);
        assertEquals(new Point(55, 10), hintManager.target());
        hintManager.mouseMoved(5, 10);
        hintManager.cyclePattern("search-pattern", true, 2);
        assertEquals(new Point(95, 10), hintManager.target());
        hintManager.cyclePattern("search-pattern", true, 1);
        assertEquals(new Point(95, 10), hintManager.target());
        assertTrue(hintManager.commandFailed());
        hintManager = hintManager(patternMode("ba") + "search-pattern.cycle-wrap-enabled=true\n");
        hintManager.mouseMoved(95, 10);
        hintManager.cyclePattern("search-pattern", true, 1);
        assertEquals(new Point(55, 10), hintManager.target());
        assertFalse(hintManager.commandFailed());
        assertTrue(hintManager.cycleWrapped());
        hintManager.cyclePattern("search-pattern", true, 1);
        assertEquals(new Point(95, 10), hintManager.target());
        assertFalse(hintManager.cycleWrapped());
    }

    @Test
    void aPatternCycleWithAnAreaGoesOnlyToTheMatchesInTheArea() throws IOException {
        HintManager hintManager = hintManager(patternMode("x") +
                                              "search-pattern.area=target-line\n");
        hintManager.mouseMoved(5, 40);
        hintManager.cyclePattern("search-pattern", false, 1);
        assertTrue(hintManager.commandFailed());
        hintManager.mouseMoved(5, 10);
        hintManager.cyclePattern("search-pattern", true, 1);
        assertEquals(new Point(155, 10), hintManager.target());
        hintManager.cyclePattern("search-pattern", true, 1);
        assertEquals(new Point(155, 10), hintManager.target());
    }

    /** t and T of vim: the character before the match, and the one after it. Before the first
     *  character of the text, the target stays on it. */
    @Test
    void theCellCharacterOffsetPutsTheTargetOnACharacterBeforeOrAfterTheMatch()
            throws IOException {
        assertEquals(List.of(new Point(35, 10), new Point(75, 10)),
                nextMatchTargets(patternMode("ba") + "search-pattern.cell-character-offset=-1\n",
                        2));
        assertEquals(List.of(new Point(55, 10), new Point(95, 10)),
                nextMatchTargets(patternMode("ba") + "search-pattern.cell-character-offset=1\n",
                        2));
        assertEquals(List.of(new Point(125, 10)), nextMatchTargets(
                patternMode("q") + "search-pattern.cell-character-offset=-1\n", 1));
        assertEquals(List.of(new Point(155, 10)), nextMatchTargets(
                patternMode("n") + "search-pattern.cell-character-offset=-1\n", 1));
        HintManager hintManager = hintManager(
                patternMode("f") + "search-pattern.cell-character-offset=-1\n");
        hintManager.mouseMoved(100, 10);
        hintManager.cyclePattern("search-pattern", false, 1);
        assertEquals(new Point(5, 10), hintManager.target());
    }

    private List<Point> nextMatchTargets(String properties, int matchCount) throws IOException {
        HintManager hintManager = hintManager(properties);
        hintManager.mouseMoved(1, 1);
        List<Point> targets = new ArrayList<>();
        for (int matchIndex = 0; matchIndex < matchCount; matchIndex++) {
            hintManager.cyclePattern("search-pattern", true, 1);
            targets.add(hintManager.target());
        }
        return targets;
    }

    @Test
    void aMatchOfBlanksOnlyIsTheGapBetweenTwoWordsOfALine() throws IOException {
        assertEquals(List.of(new Rectangle(120, -5, 10, 30)),
                blankMatchHintManager("").hintMesh().hints().stream()
                                         .map(Hint::elementRectangle).toList());
    }

    /** t and T of vim with a space: the character before the gap, and the one after it. */
    @Test
    void theCellCharacterOffsetCountsAGapAsOneCharacter() throws IOException {
        HintManager hintManager =
                blankMatchHintManager("search-pattern.cell-character-offset=-1\n");
        hintManager.mouseMoved(5, 10);
        hintManager.cyclePattern("search-pattern", true, 1);
        assertEquals(new Point(115, 10), hintManager.target());
        hintManager = blankMatchHintManager("search-pattern.cell-character-offset=1\n");
        hintManager.mouseMoved(155, 10);
        hintManager.cyclePattern("search-pattern", false, 1);
        assertEquals(new Point(135, 10), hintManager.target());
        hintManager = blankMatchHintManager("search-pattern.cell-character-offset=1\n");
        hintManager.mouseMoved(5, 10);
        hintManager.cyclePattern("search-pattern", true, 1);
        assertEquals(new Point(135, 10), hintManager.target());
    }

    /** t of vim keeps the target right before the next match, and ; goes one match further. */
    @Test
    void aCycleThatMustMoveTheTargetGoesOneMatchFurtherWhereTheTargetWouldStay()
            throws IOException {
        String tillPattern = patternMode("a") + "search-pattern.cell-character-offset=-1\n";
        HintManager hintManager =
                hintManager(tillPattern + "search-pattern.cycle-move-required=false\n");
        hintManager.mouseMoved(45, 10);
        hintManager.cyclePattern("search-pattern", true, 1);
        assertEquals(new Point(45, 10), hintManager.target());
        assertFalse(hintManager.commandFailed());
        hintManager = hintManager(tillPattern);
        hintManager.mouseMoved(45, 10);
        hintManager.cyclePattern("search-pattern", true, 1);
        assertEquals(new Point(85, 10), hintManager.target());
        hintManager = hintManager(tillPattern);
        hintManager.mouseMoved(45, 10);
        hintManager.cyclePattern("search-pattern", true, 2);
        assertEquals(new Point(85, 10), hintManager.target());
        hintManager = hintManager(patternMode("a") + """
                search-pattern.cell-character-offset=1
                search-pattern.cycle-move-required=false
                """);
        hintManager.mouseMoved(105, 10);
        hintManager.cyclePattern("search-pattern", false, 1);
        assertEquals(new Point(105, 10), hintManager.target());
    }
    @Test
    void aCycleThatWrapsToTheOnlyMatchKeepsTheTargetOnIt() throws IOException {
        HintManager hintManager =
                hintManager(patternMode("q") + "search-pattern.cycle-wrap-enabled=true\n");
        hintManager.mouseMoved(135, 10);
        hintManager.cyclePattern("search-pattern", true, 1);
        assertEquals(new Point(135, 10), hintManager.target());
        assertFalse(hintManager.commandFailed());
    }

    @Test
    void cycleNextHintOnAKeyTakesTheMultiplier() throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(List.of(
                "key-alias.digit=0 1 2 3 4 5 6 7 8 9",
                "idle-mode.to.text-mode=+t",
                "text-mode.overlay.type=ui-ocr",
                "search-register.text=ba",
                "search-pattern.register=search-register",
                "text-mode.overlay.match-pattern=search-pattern",
                "text-mode.overlay.filter=matches",
                "text-mode.write.multiplier=+digit",
                "text-mode.cycle-next.hint=+n",
                "text-mode.cycle-previous.hint=+p",
                "text-mode.mouse.smooth-jump-enabled=false"));
        MousemasterHarness harness = new MousemasterHarness(configurationPath, blocks);
        harness.moveMouse(5, 10);
        harness.keys("t wait-100 2 n");
        assertEquals(new Point(95, 10), harness.target());
        harness.keys("p");
        assertEquals(new Point(55, 10), harness.target());
    }

    /** p goes to the match of a before the target, and not to the first match of ba. */
    @Test
    void aKeyCyclesThePatternThatItNamesAndTakesTheMultiplier() throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(List.of(
                "key-alias.digit=0 1 2 3 4 5 6 7 8 9",
                "idle-mode.to.text-mode=+t",
                "text-mode.overlay.type=ui-ocr",
                "search-register.text=ba",
                "other-register.text=a",
                "search-pattern.register=search-register",
                "other-pattern.register=other-register",
                "text-mode.write.multiplier=+digit",
                "text-mode.cycle-next.search-pattern=+n",
                "text-mode.cycle-previous.other-pattern=+p",
                "text-mode.mouse.smooth-jump-enabled=false"));
        MousemasterHarness harness = new MousemasterHarness(configurationPath, blocks);
        harness.moveMouse(5, 10);
        harness.keys("t wait-100 2 n");
        assertEquals(new Point(95, 10), harness.target());
        harness.keys("p");
        assertEquals(new Point(55, 10), harness.target());
    }

    @Test
    void aLayerFromTheTargetCellToACornerOfTheWindowGetsBothRectangles() throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(List.of(
                "idle-mode.to.text-mode=+t",
                "text-mode.overlay.type=ui-ocr",
                "text-mode.line-indicator.shape=rectangle",
                "text-mode.line-indicator.position=target-cell-top",
                "text-mode.line-indicator.end-position=active-window-bottom-right"));
        MousemasterHarness harness = new MousemasterHarness(configurationPath, blocks);
        harness.moveMouse(5, 10);
        harness.keys("t wait-100");
        assertEquals(Set.of(Area.TARGET_CELL, Area.ACTIVE_WINDOW),
                harness.drawnRectanglesByArea().keySet());
    }

    @Test
    void theBackgroundScanRunsHalfASecondAfterTheHintsHideAndTheNextScanTakesItsText()
            throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(List.of(
                "idle-mode.to.text-mode=+t",
                "text-mode.overlay.type=ui-ocr",
                "text-mode.to.idle-mode=+esc"));
        MousemasterHarness harness = new MousemasterHarness(configurationPath, blocks);
        harness.keys("t wait-1000");
        assertEquals(1, harness.indicatorsAtTextScans().size());
        harness.setBlocks(List.of(new TextBlock(List.of(
                List.of(word("other", new Rectangle(0, 0, 50, 20)))))));
        harness.keys("esc wait-300");
        assertEquals(1, harness.indicatorsAtTextScans().size());
        harness.keys("wait-400");
        assertEquals(2, harness.indicatorsAtTextScans().size());
        harness.keys("t wait-100");
        assertEquals(2, harness.detectionCount());
    }

    @Test
    void anAreaThatDidNotChangeIsReadOnce() throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(List.of(
                "idle-mode.to.text-mode=+t",
                "text-mode.overlay.type=ui-ocr",
                "text-mode.to.idle-mode=+esc"));
        MousemasterHarness harness = new MousemasterHarness(configurationPath, blocks);
        harness.keys("t wait-1000 esc wait-1000 t wait-100");
        assertEquals(1, harness.detectionCount());
    }

    @Test
    void anAreaThatDidNotChangeAfterTheScanGetsNoBackgroundScan() throws IOException {
        Path configurationPath = MousemasterHarness.configurationFile(List.of(
                "idle-mode.to.text-mode=+t",
                "text-mode.overlay.type=ui-ocr",
                "text-mode.to.idle-mode=+esc"));
        MousemasterHarness harness = new MousemasterHarness(configurationPath, blocks);
        harness.keys("t wait-1000 esc wait-1000");
        assertEquals(1, harness.indicatorsAtTextScans().size());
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
        assertEquals(List.of(new Rectangle(0, -5, 120, 30), new Rectangle(130, -5, 30, 30)),
                hintManager.hintMesh().hints().stream().map(Hint::elementRectangle).toList());
        assertEquals(new Rectangle(0, -5, 160, 30), hintManager.hintMesh().area());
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
        assertEquals(List.of(new Rectangle(20, 25, 10, 30)),
                hintManager.hintMesh().hints().stream().map(Hint::elementRectangle).toList());
    }

    /** The cells of the first two lines reach 5 above and below their letters. */
    @Test
    void anAreaOfTheTextAtTheTargetIsThatUnitOfTheLastRead() throws IOException {
        blocks = List.of(new TextBlock(List.of(
                List.of(word("ab", new Rectangle(0, 0, 20, 20)),
                        word("cd", new Rectangle(30, 0, 20, 20))),
                List.of(word("ef", new Rectangle(0, 30, 20, 20))),
                List.of(word("gh", new Rectangle(0, 90, 20, 20))))));
        HintManager hintManager = hintManager(textHintMode("word") + """
                text-hint-mode.character-indicator.area=target-character
                text-hint-mode.word-indicator.area=target-word
                text-hint-mode.line-indicator.area=target-line
                text-hint-mode.paragraph-indicator.area=target-paragraph
                text-hint-mode.block-indicator.area=target-block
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
        assertEquals(List.of(), rectanglesOf(hintManager, "block-indicator"));
        hintManager.mouseMoved(5, 65);
        assertEquals(List.of(new Rectangle(0, 55, 10, 30)),
                rectanglesOf(hintManager, "paragraph-indicator"));
        blocks = List.of();
        assertEquals(List.of(), rectanglesOf(hintManager(textHintMode("word") +
                "text-hint-mode.line-indicator.area=target-line\n"), "line-indicator"));
    }

    @Test
    void aBlockUnitGivesAHintToEachBlock() throws IOException {
        blocks = List.of(MousemasterHarness.block(0, 0, "left one", "left two"),
                MousemasterHarness.block(300, 0, "right one"));
        assertEquals(Set.of(new Rectangle(0, 0, 80, 40), new Rectangle(300, 0, 90, 20)),
                hintManager(textHintMode("block")).hintMesh().hints().stream()
                                                    .map(Hint::elementRectangle)
                                                    .collect(Collectors.toSet()));
    }

    @Test
    void theBlockOfTheTargetIsAnAreaThatDoesNotShowWithAllTheText() throws IOException {
        blocks = List.of(MousemasterHarness.block(0, 0, "left one", "left two"),
                MousemasterHarness.block(0, 100, "left three"),
                MousemasterHarness.block(300, 0, "right one"));
        String areaLines = """
                text-hint-mode.block-indicator.area=target-block
                text-hint-mode.line-indicator.area=target-line
                """;
        HintManager hintManager = hintManager(textHintMode("word") + areaLines);
        hintManager.mouseMoved(5, 10);
        assertEquals(List.of(new Rectangle(0, 0, 80, 40)),
                rectanglesOf(hintManager, "block-indicator"));
        hintManager.mouseMoved(305, 10);
        assertEquals(List.of(new Rectangle(300, 0, 90, 20)),
                rectanglesOf(hintManager, "block-indicator"));
        blocks = List.of(MousemasterHarness.block(0, 0, "alone"));
        hintManager = hintManager(textHintMode("word") + areaLines);
        assertEquals(List.of(), rectanglesOf(hintManager, "block-indicator"));
        assertEquals(List.of(new Rectangle(0, 0, 50, 20)),
                rectanglesOf(hintManager, "line-indicator"));
    }

    private List<Rectangle> rectanglesOf(HintManager hintManager, String layerName) {
        return hintManager.areaRectanglesWithoutInsets(
                mode.indicator().layerByName().get(layerName).area());
    }

    private static String filterMode(String registerText) {
        return patternMode(registerText) + """
                text-hint-mode.overlay.match-pattern=search-pattern
                text-hint-mode.overlay.filter=matches
                """;
    }

    private static String patternMode(String registerText) {
        return textHintMode("word") + "search-register.text=" + registerText + "\n" + """
                search-pattern.register=search-register
                text-hint-mode.mouse.smooth-jump-enabled=false
                """;
    }

    private static String regularExpressionFilterMode(String registerText) {
        return filterMode(registerText) + "search-pattern.syntax=regular-expression\n";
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
    private HintManager blankMatchHintManager(String properties) throws IOException {
        HintManager hintManager = hintManager(textHintMode("word") + """
                search-pattern.register=search-register
                text-hint-mode.overlay.match-pattern=search-pattern
                text-hint-mode.overlay.filter=matches
                text-hint-mode.field-register=search-register
                """ + properties);
        hintManager.writeField(" ");
        return hintManager;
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
        mode = modeMap.get(modeName);
        patternConfigurationByName = configuration.patternConfigurationByName();
        Overlay overlay = (Overlay) Proxy.newProxyInstance(Overlay.class.getClassLoader(),
                new Class<?>[] {Overlay.class}, (proxy, method, args) ->
                        switch (method.getName()) {
                            case "activeWindowRectangle" -> activeWindowRectangle;
                            case "activeWindowPopupRectangles" -> List.of();
                            case "activeWindowId" -> activeWindowId;
                            case "captureDesktop" -> desktopCapture(args);
                            case "startDesktopCapture" ->
                                    CompletableFuture.completedFuture(desktopCapture(args));
                            case "desktopChanges" -> desktopChanges;
                            case "capturedOverlayShowing" -> false;
                            default -> null;
                        });
        ScreenManager screenManager = new ScreenManager(
                () -> Set.of(new Screen(new Rectangle(0, 0, 1920, 1080), 96, 1)));
        MouseManager mouseManager =
                new MouseManager(screenManager, proxy(MouseController.class), Instant::now);
        HintManager hintManager = new HintManager(Map.of(), Map.of(),
                configuration.registerConfigurationByName(), configuration.patternConfigurationByName(),
                screenManager, mouseManager, overlay, null,
                () -> new App("test.exe"), new KeyRedactor(KeyRedaction.NONE),
                new Vision(overlay, () -> (captures, language, engine) -> {
                    readLanguages.add(language);
                    readEngines.add(engine);
                    return new RecognizedText(blocks);
                }), Instant::now);
        hintManager.setIndicatorManager(new IndicatorManager(overlay, new AnimationPlayer(Map.of()),
                hintManager, () -> new App("test.exe"), () -> 0, () -> null, () -> null, () -> 0));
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
    private DesktopCapture desktopCapture(Object[] args) {
        captureCount++;
        int width = (int) args[1];
        int height = (int) args[2];
        return new DesktopCapture((Rectangle) args[0],
                Arrays.copyOf(blocks.toString().getBytes(StandardCharsets.UTF_8),
                        width * height * DesktopCapture.bytesPerPixel), width, height);
    }

    private static <T> T proxy(Class<T> type) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
                (proxy, method, args) -> null);
    }

}
