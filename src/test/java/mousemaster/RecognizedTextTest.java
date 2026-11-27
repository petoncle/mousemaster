package mousemaster;

import mousemaster.HintMeshType.OcrUnit;
import mousemaster.RecognizedText.TextObject;
import mousemaster.platform.UiAutomation.UiElement;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

import static mousemaster.RecognizedText.BracketPair.SQUARE_BRACKETS;
import static mousemaster.RecognizedText.TextObject.CHARACTER;
import static mousemaster.RecognizedText.TextObject.GAP;
import static mousemaster.RecognizedText.TextObject.LINE;
import static mousemaster.RecognizedText.TextObject.SENTENCE;
import static mousemaster.RecognizedText.TextObject.WORD;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The expected centers come from vim 9.2 on the same text.
 */
class RecognizedTextTest {

    private final RecognizedText recognizedText = new RecognizedText(List.of(new TextContainer(
            List.of(List.of(TextHintTest.word("foo.bar(baz)", new Rectangle(0, 0, 120, 20)),
                            TextHintTest.word("qux", new Rectangle(130, 0, 30, 20))),
                    List.of(TextHintTest.word("next", new Rectangle(0, 30, 40, 20)),
                            TextHintTest.word("line", new Rectangle(50, 30, 40, 20)))))));

    /** Two sentences, one empty line and a last line. vim has no key for these points. */
    private final RecognizedText paragraphText = new RecognizedText(List.of(new TextContainer(
            List.of(List.of(TextHintTest.word("One", new Rectangle(0, 0, 30, 20)),
                            TextHintTest.word("two.", new Rectangle(40, 0, 40, 20))),
                    List.of(TextHintTest.word("Three.", new Rectangle(0, 30, 60, 20))),
                    List.of(TextHintTest.word("Four", new Rectangle(0, 90, 40, 20)),
                            TextHintTest.word("five", new Rectangle(50, 90, 40, 20)))))));

    /** Characters of 10 by 20 pixels: a pattern reads int a\n  {\n\n}. */
    private final RecognizedText code = new RecognizedText(
            List.of(MousemasterHarness.container(0, 0, "int a", "  {", "", "}")));

    /** The center of the character at that line and column of vim. Each character is 10 wide. */
    private static Point vimCenter(int line, int column) {
        int x = line == 1 ? (column <= 12 ? 10 * (column - 1) : 130 + 10 * (column - 14)) :
                (column <= 4 ? 10 * (column - 1) : 50 + 10 * (column - 6));
        return new Point(x + 5, line == 1 ? 10 : 40);
    }

    private static List<Point> centers(UnaryOperator<Point> move, Point from, int count) {
        List<Point> centers = new ArrayList<>();
        Point point = from;
        for (int moveIndex = 0; moveIndex < count; moveIndex++) {
            point = move.apply(point);
            centers.add(point);
        }
        return centers;
    }

    @Test
    void wGoesToTheStartOfTheNextWordAndToTheNextLine() {
        assertEquals(List.of(vimCenter(1, 4), vimCenter(1, 5), vimCenter(1, 8), vimCenter(1, 9),
                        vimCenter(1, 12), vimCenter(1, 14), vimCenter(2, 1)),
                centers(point -> recognizedText.nextObjectStartCenter(WORD, point, 1),
                        vimCenter(1, 1), 7));
    }

    @Test
    void eGoesToTheEndOfTheWord() {
        assertEquals(List.of(vimCenter(1, 3), vimCenter(1, 4), vimCenter(1, 7)),
                centers(point -> recognizedText.nextObjectEndCenter(WORD, point, 1), vimCenter(1, 1),
                        3));
        assertNull(recognizedText.nextObjectEndCenter(WORD, vimCenter(2, 9), 1));
    }

    @Test
    void bGoesToTheStartOfThePreviousWordAndToThePreviousLine() {
        assertEquals(vimCenter(1, 9),
                recognizedText.previousObjectStartCenter(WORD, vimCenter(1, 12), 1));
        assertEquals(vimCenter(1, 14),
                recognizedText.previousObjectStartCenter(WORD, vimCenter(2, 1), 1));
    }

    @Test
    void spaceAndBackspaceGoToTheNextAndThePreviousCharacterAcrossLines() {
        assertEquals(vimCenter(1, 2),
                recognizedText.nextObjectStartCenter(CHARACTER, vimCenter(1, 1), 1));
        assertEquals(vimCenter(2, 1),
                recognizedText.nextObjectStartCenter(CHARACTER, vimCenter(1, 16), 1));
        assertEquals(vimCenter(1, 16),
                recognizedText.previousObjectStartCenter(CHARACTER, vimCenter(2, 1), 1));
    }

    @Test
    void geGoesToTheEndOfThePreviousWordAndToThePreviousLine() {
        assertEquals(List.of(vimCenter(1, 4), vimCenter(1, 3)),
                centers(point -> recognizedText.previousObjectEndCenter(WORD, point, 1),
                        vimCenter(1, 7), 2));
        assertEquals(vimCenter(1, 4), recognizedText.previousObjectEndCenter(WORD, vimCenter(1, 5), 1));
        assertEquals(vimCenter(1, 12),
                recognizedText.previousObjectEndCenter(WORD, vimCenter(1, 14), 1));
        assertEquals(vimCenter(1, 16),
                recognizedText.previousObjectEndCenter(WORD, vimCenter(2, 1), 1));
        assertNull(recognizedText.previousObjectEndCenter(WORD, vimCenter(1, 1), 1));
    }

    @Test
    void wOnTheLastWordGoesToItsLastCharacter() {
        assertEquals(vimCenter(2, 9), recognizedText.nextObjectStartCenter(WORD, vimCenter(2, 6), 1));
        assertNull(recognizedText.nextObjectStartCenter(WORD, vimCenter(2, 9), 1));
    }

    @Test
    void geOnTheFirstWordGoesToItsFirstCharacter() {
        assertEquals(vimCenter(1, 1), recognizedText.previousObjectEndCenter(WORD, vimCenter(1, 3), 1));
    }

    @Test
    void aLinePointGoesFromTheWholeLineOfTheTarget() {
        assertEquals(vimCenter(2, 1), recognizedText.nextObjectStartCenter(LINE, vimCenter(1, 5), 1));
        assertEquals(vimCenter(1, 1),
                recognizedText.previousObjectStartCenter(LINE, vimCenter(2, 6), 1));
        assertEquals(vimCenter(2, 9), recognizedText.nextObjectEndCenter(LINE, vimCenter(1, 5), 1));
        assertEquals(vimCenter(1, 16),
                recognizedText.previousObjectEndCenter(LINE, vimCenter(2, 6), 1));
        assertNull(recognizedText.nextObjectStartCenter(LINE, vimCenter(2, 1), 1));
        assertNull(recognizedText.previousObjectEndCenter(LINE, vimCenter(1, 16), 1));
    }

    @Test
    void zeroAndDollarGoToTheStartAndTheEndOfTheLine() {
        assertEquals(vimCenter(1, 1), recognizedText.objectStartCenter(LINE, vimCenter(1, 15), 1));
        assertEquals(vimCenter(1, 16), recognizedText.objectEndCenter(LINE, vimCenter(1, 4), 1));
    }

    /** vim has no key for middle-character and last-character: they count as go does. */
    @Test
    void firstMiddleAndLastCharacterTakeTheMultiplierAsTheLinePointsDo() {
        assertEquals(vimCenter(1, 1), recognizedText.firstObjectCenter(CHARACTER, 0));
        assertEquals(vimCenter(1, 14), recognizedText.firstObjectCenter(CHARACTER, 13));
        assertEquals(vimCenter(1, 16), recognizedText.firstObjectCenter(CHARACTER, 16));
        assertEquals(vimCenter(2, 1), recognizedText.firstObjectCenter(CHARACTER, 17));
        assertEquals(vimCenter(2, 9), recognizedText.firstObjectCenter(CHARACTER, 99));
        assertEquals(vimCenter(1, 14), recognizedText.middleObjectCenter(CHARACTER, 0));
        assertEquals(vimCenter(2, 9), recognizedText.middleObjectCenter(CHARACTER, 100));
        assertNull(recognizedText.middleObjectCenter(CHARACTER, 101));
        assertEquals(vimCenter(2, 9), recognizedText.lastObjectCenter(CHARACTER, 0));
        assertEquals(vimCenter(2, 6), recognizedText.lastObjectCenter(CHARACTER, 4));
        assertEquals(vimCenter(2, 4), recognizedText.lastObjectCenter(CHARACTER, 5));
        assertEquals(vimCenter(1, 1), recognizedText.lastObjectCenter(CHARACTER, 99));
    }

    /** vim has no key for these points: the centers are the ends of va[ from the c. */
    @Test
    void squareBracketsOuterStartAndEndSkipTheParentheses() {
        RecognizedText squareBracketText = new RecognizedText(List.of(new TextContainer(List.of(
                List.of(TextHintTest.word("a[b(c)d]e", new Rectangle(0, 0, 90, 20)))))));
        assertEquals(new Point(15, 10),
                squareBracketText.bracketOuterStartCenter(SQUARE_BRACKETS, new Point(45, 10), 1));
        assertEquals(new Point(75, 10),
                squareBracketText.bracketOuterEndCenter(SQUARE_BRACKETS, new Point(45, 10), 1));
    }

    @Test
    void anEmptyLineIsAnElementOfEachOcrUnit() {
        Rectangle emptyLine = new Rectangle(0, 60, 10, 20);
        List<UiElement> characters = paragraphText.elements(OcrUnit.CHARACTER);
        List<UiElement> words = paragraphText.elements(OcrUnit.WORD);
        List<UiElement> longWords = paragraphText.elements(OcrUnit.LONG_WORD);
        List<UiElement> lines = paragraphText.elements(OcrUnit.LINE);
        assertEquals(List.of(22, 8, 6, 4),
                List.of(characters.size(), words.size(), longWords.size(), lines.size()));
        assertEquals(emptyLine, characters.get(13).rectangle());
        assertEquals(emptyLine, words.get(5).rectangle());
        assertEquals(emptyLine, longWords.get(3).rectangle());
        assertEquals(emptyLine, lines.get(2).rectangle());
        assertEquals(new Rectangle(0, 90, 40, 20), longWords.get(4).rectangle());
    }

    @Test
    void theStartTheEndTheMiddleAndTheColumnAreOfTheObjectAtTheTarget() {
        assertEquals(new Point(5, 10),
                paragraphText.objectStartCenter(SENTENCE, new Point(55, 10), 1));
        assertEquals(new Point(75, 10),
                paragraphText.objectEndCenter(SENTENCE, new Point(55, 10), 1));
        assertEquals(new Point(55, 40),
                paragraphText.objectEndCenter(SENTENCE, new Point(55, 10), 2));
        assertEquals(new Point(45, 10),
                paragraphText.objectMiddleCenter(SENTENCE, new Point(5, 10), 0));
        assertEquals(new Point(25, 40), paragraphText.objectMiddleCenter(WORD, new Point(15, 40), 0));
        assertEquals(new Point(15, 40), paragraphText.objectColumnCenter(WORD, new Point(45, 40), 2));
        assertNull(paragraphText.objectStartCenter(GAP, new Point(55, 10), 1));
        assertEquals(new Point(5, 70), paragraphText.objectStartCenter(GAP, new Point(5, 70), 1));
    }

    @Test
    void eachObjectHasANextAndAPreviousStartAndEnd() {
        assertEquals(new Point(75, 10),
                paragraphText.nextObjectEndCenter(SENTENCE, new Point(5, 10), 1));
        assertEquals(new Point(55, 40),
                paragraphText.nextObjectEndCenter(SENTENCE, new Point(5, 10), 2));
        assertEquals(new Point(5, 70),
                paragraphText.previousObjectEndCenter(SENTENCE, new Point(5, 100), 1));
        assertEquals(new Point(5, 10),
                paragraphText.previousObjectStartCenter(SENTENCE, new Point(55, 10), 1));
        assertEquals(new Point(5, 70), paragraphText.nextObjectEndCenter(GAP, new Point(5, 10), 1));
        assertEquals(new Point(5, 70),
                paragraphText.previousObjectStartCenter(GAP, new Point(5, 100), 1));
    }

    @Test
    void eachObjectHasAFirstAMiddleAndALastOne() {
        assertEquals(new Point(45, 10), paragraphText.firstObjectCenter(WORD, 2));
        assertEquals(new Point(5, 40), paragraphText.middleObjectCenter(WORD, 0));
        assertEquals(new Point(55, 100), paragraphText.lastObjectCenter(WORD, 0));
        assertEquals(new Point(5, 100), paragraphText.lastObjectCenter(WORD, 2));
        assertEquals(new Point(5, 40), paragraphText.middleObjectCenter(SENTENCE, 0));
        assertEquals(new Point(5, 70), paragraphText.firstObjectCenter(GAP, 2));
    }

    @Test
    void withNoStartOrEndAfterOrBeforeTheTargetAPointGoesToTheLastOrTheFirstCharacter() {
        assertEquals(new Point(85, 100),
                paragraphText.nextObjectStartCenter(GAP, new Point(5, 100), 1));
        assertEquals(new Point(85, 100),
                paragraphText.nextObjectStartCenter(SENTENCE, new Point(5, 10), 9));
        assertEquals(new Point(5, 10),
                paragraphText.previousObjectEndCenter(WORD, new Point(15, 10), 1));
    }

    private static List<Rectangle> matchRectangles(RecognizedText text, String pattern,
                                                   MatchSyntax matchSyntax) {
        return text.matchElements(new MatchPattern(pattern, MatchCase.EXACT, matchSyntax))
                   .stream()
                   .map(UiElement::rectangle)
                   .toList();
    }

    private List<Rectangle> patternMatchRectangles(String pattern) {
        return matchRectangles(code, pattern, MatchSyntax.REGULAR_EXPRESSION);
    }

    @Test
    void aLiteralTextReadsTheLinesOfAContainerWithTheirIndentationAsAPatternDoes() {
        assertEquals(List.of(), matchRectangles(code, "a {", MatchSyntax.LITERAL));
        assertEquals(List.of(new Rectangle(20, 20, 10, 20)),
                matchRectangles(code, "  {", MatchSyntax.LITERAL));
    }

    @Test
    void aGapIsOneMatchOfASpaceWhoseCellIsTheWholeGap() {
        RecognizedText gap =
                new RecognizedText(List.of(MousemasterHarness.container(0, 0, "a  b")));
        Rectangle blank = new Rectangle(10, 0, 20, 20);
        assertEquals(List.of(blank), matchRectangles(gap, " ", MatchSyntax.LITERAL));
    }

    /** The small line sets the column width, which is narrower than a gap of the big line. */
    @Test
    void aGapBetweenTwoWordsIsOneSpaceWhateverItsWidth() {
        RecognizedText text = new RecognizedText(List.of(new TextContainer(List.of(
                List.of(TextHintTest.word("France", new Rectangle(0, 0, 120, 40)),
                        TextHintTest.word("to", new Rectangle(140, 0, 40, 40))),
                List.of(TextHintTest.word("submitted", new Rectangle(0, 50, 90, 20)),
                        TextHintTest.word("by", new Rectangle(100, 50, 20, 20)))))));
        assertEquals(List.of(new Rectangle(0, 0, 160, 40)),
                matchRectangles(text, "France t", MatchSyntax.LITERAL));
    }

    @Test
    void aPatternReadsTheLinesOfAContainerWithTheirIndentationAndTheEmptyLines() {
        Rectangle brace = new Rectangle(20, 20, 10, 20);
        assertEquals(List.of(), patternMatchRectangles("^\\{"));
        assertEquals(List.of(brace), patternMatchRectangles("^  \\{"));
        assertEquals(List.of(brace), patternMatchRectangles("\\{\\n\\n\\}"));
        assertEquals(List.of(new Rectangle(0, 40, 10, 20)), patternMatchRectangles("^$"));
    }

    /** Two columns of two containers, with the second container of the right column lower. */
    private static List<TextContainer> twoColumns(boolean footer) {
        List<TextContainer> containers = new ArrayList<>(List.of(
                MousemasterHarness.container(0, 0, "left one", "left two"),
                MousemasterHarness.container(0, 100, "left three"),
                MousemasterHarness.container(300, 0, "right one"),
                MousemasterHarness.container(300, 200, "right two")));
        if (footer)
            containers.add(MousemasterHarness.container(0, 600,
                    "a footer under the two columns, as wide as the two"));
        return containers;
    }

    @Test
    void theRegionOfAContainerIsTheSmallestRegionAroundIt() {
        RecognizedText text = new RecognizedText(twoColumns(true));
        assertEquals(new Rectangle(0, 0, 100, 120), text.regionRectangle(new Point(5, 10)));
        assertEquals(new Rectangle(300, 0, 90, 220), text.regionRectangle(new Point(305, 210)));
        assertEquals(text.textRectangle(), text.regionRectangle(new Point(5, 610)));
    }

    /** The widest gap is 100: the region is divided at the gaps of 100 and 70, not at 50. */
    @Test
    void aRegionIsDividedAtEachGapOf60PercentOfItsWidestGapOrMore() {
        RecognizedText text = new RecognizedText(List.of(
                MousemasterHarness.container(0, 0, "one"),
                MousemasterHarness.container(0, 120, "two"),
                MousemasterHarness.container(0, 210, "three"),
                MousemasterHarness.container(0, 280, "four")));
        assertEquals(new Rectangle(0, 210, 50, 90), text.regionRectangle(new Point(5, 220)));
        assertEquals(text.textRectangle(), text.regionRectangle(new Point(5, 130)));
    }

    @Test
    void aContainerIsATextObjectWithItsPoints() {
        RecognizedText text = new RecognizedText(twoColumns(false));
        assertEquals(new Point(5, 110),
                text.nextObjectStartCenter(TextObject.CONTAINER, new Point(15, 30), 1));
        assertEquals(new Point(75, 30),
                text.objectEndCenter(TextObject.CONTAINER, new Point(15, 10), 1));
    }

    @Test
    void aNudgeGoesToTheNearestContainerOnThatSideThatSharesItsRows() {
        RecognizedText text = new RecognizedText(twoColumns(false));
        assertEquals(new Rectangle(300, 0, 90, 20),
                text.nudgedContainerRectangle(new Rectangle(0, 0, 80, 40), true, true));
    }

    /**
     * From the last container of the left column, the right column is not below as a whole, and
     * the footer is.
     */
    @Test
    void aNudgeGoesOutOfTheRegionAroundTheContainerOnlyToARegionFullyOnThatSide() {
        Rectangle leftThree = new Rectangle(0, 100, 100, 20);
        assertNull(new RecognizedText(twoColumns(false))
                .nudgedContainerRectangle(leftThree, false, true));
        assertEquals(new Rectangle(0, 600, 500, 20), new RecognizedText(twoColumns(true))
                .nudgedContainerRectangle(leftThree, false, true));
    }

    @Test
    void aNudgeIntoARegionGoesToItsNearestContainerOnThatSide() {
        assertEquals(new Rectangle(300, 200, 90, 20), new RecognizedText(twoColumns(true))
                .nudgedContainerRectangle(new Rectangle(0, 600, 500, 20), false, false));
    }

    /** The first line of the container starts after three blanks. */
    @Test
    void theCharacterOfAPointOnNoCharacterOfACellIsTheNearestOneOfTheNearestLine() {
        RecognizedText text = new RecognizedText(
                List.of(MousemasterHarness.container(0, 0, "   ab", "cdefgh")));
        assertEquals(new Point(35, 10),
                text.cellCharacterCenter(new Rectangle(0, 0, 60, 40), new Point(0, 0)));
        assertEquals(new Point(45, 10),
                text.cellCharacterCenter(new Rectangle(0, 0, 60, 40), new Point(41, 2)));
    }

    /** vim puts the cursor on the first character of a line for ^, and on the last one for $. */
    @Test
    void aPatternMatchOfNoCharacterIsOnTheNearestCharacterOfItsLine() {
        Rectangle emptyLine = new Rectangle(0, 40, 10, 20);
        Rectangle closingBrace = new Rectangle(0, 60, 10, 20);
        assertEquals(List.of(new Rectangle(0, 0, 10, 20), new Rectangle(20, 20, 10, 20),
                emptyLine, closingBrace), patternMatchRectangles("^"));
        assertEquals(List.of(new Rectangle(40, 0, 10, 20), new Rectangle(20, 20, 10, 20),
                emptyLine, closingBrace), patternMatchRectangles("$"));
    }

}
