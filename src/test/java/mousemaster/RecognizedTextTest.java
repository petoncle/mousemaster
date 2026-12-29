package mousemaster;

import mousemaster.ocr.OcrUnit;
import mousemaster.ocr.RecognizedText;
import mousemaster.ocr.RecognizedText.TextChange;
import mousemaster.ocr.RecognizedText.TextCharacter;
import mousemaster.ocr.RecognizedText.TextObject;
import mousemaster.ocr.TextBlock;
import mousemaster.ocr.TextRecognizer.Word;
import mousemaster.pattern.MatchCase;
import mousemaster.pattern.MatchPattern;
import mousemaster.pattern.MatchSyntax;
import mousemaster.platform.UiAutomation.UiElement;
import mousemaster.screen.Offset;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static mousemaster.ocr.RecognizedText.BracketPair.SQUARE_BRACKETS;
import static mousemaster.ocr.RecognizedText.TextObject.CHARACTER;
import static mousemaster.ocr.RecognizedText.TextObject.GAP;
import static mousemaster.ocr.RecognizedText.TextObject.LINE;
import static mousemaster.ocr.RecognizedText.TextObject.SENTENCE;
import static mousemaster.ocr.RecognizedText.TextObject.WORD;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The expected centers come from vim 9.2 on the same text.
 */
class RecognizedTextTest {

    private final RecognizedText recognizedText = new RecognizedText(List.of(new TextBlock(
            List.of(List.of(TextHintTest.word("foo.bar(baz)", new Rectangle(0, 0, 120, 20)),
                            TextHintTest.word("qux", new Rectangle(130, 0, 30, 20))),
                    List.of(TextHintTest.word("next", new Rectangle(0, 30, 40, 20)),
                            TextHintTest.word("line", new Rectangle(50, 30, 40, 20)))))));

    private static RecognizedText text(String... lines) {
        return new RecognizedText(List.of(MousemasterHarness.block(0, 0, lines)));
    }

    /** The column of each character, from its rectangle. */
    private static List<Integer> columns(TextChange change) {
        return List.of(change.start().cell().x() / MousemasterHarness.columnWidth,
                change.end().cell().x() / MousemasterHarness.columnWidth);
    }

    @Test
    void aChangeIsTheNewCharactersOfALine() {
        TextChange change =
                text("The quick fox").nearestChange(text("The quixyck fox"), new Point(0, 0));
        assertEquals(List.of("x", "y"), List.of(change.start().text(), change.end().text()));
        assertEquals(List.of(7, 8), columns(change));
    }

    /** The space between The and quick went away. */
    @Test
    void aChangeThatOnlyRemovedTextStartsAfterItAndEndsBeforeIt() {
        TextChange change = text("The quick").nearestChange(text("Thequick"), new Point(0, 0));
        assertEquals(List.of("q", "e"), List.of(change.start().text(), change.end().text()));
    }

    @Test
    void ofTwoLinesThatChangedTheChangeIsTheLineNearestToThePoint() {
        RecognizedText oldText = text("abc", "def");
        RecognizedText newText = text("abXc", "deYf");
        assertEquals("X", oldText.nearestChange(newText, new Point(0, 0)).start().text());
        assertEquals("Y", oldText.nearestChange(newText, new Point(0, 30)).start().text());
    }

    /** x, a line break, then y: a line came, and the change goes from the x to the y. */
    @Test
    void aChangeWhereALineCameGoesOverTheLines() {
        TextChange change = text("abcd").nearestChange(text("abx", "ycd"), new Point(0, 0));
        assertEquals(List.of("x", "y"), List.of(change.start().text(), change.end().text()));
        assertEquals(List.of(0, 1),
                List.of(change.start().lineIndex(), change.end().lineIndex()));
    }

    /** b and c stay: x in place of a is one change, and the new line y is another. */
    @Test
    void theLinesThatStayedSeparateTwoChanges() {
        TextChange change = text("a", "b", "c").nearestChange(text("x", "b", "c", "y"),
                new Point(0, 0));
        assertEquals(List.of("x", "x"), List.of(change.start().text(), change.end().text()));
    }

    /** The reader read the lower block first: the change is still the new x. */
    @Test
    void aChangeDoesNotDependOnTheOrderOfBlocksAboveEachOther() {
        RecognizedText oldText = new RecognizedText(List.of(
                MousemasterHarness.block(0, 0, "one", "two"),
                MousemasterHarness.block(0, 200, "three", "four")));
        RecognizedText newText = new RecognizedText(List.of(
                MousemasterHarness.block(0, 200, "three", "four"),
                MousemasterHarness.block(0, 0, "one", "txwo")));
        TextChange change = oldText.nearestChange(newText,
                new Point(MousemasterHarness.columnWidth + 1, MousemasterHarness.lineHeight + 1));
        assertEquals(List.of("x", "x"), List.of(change.start().text(), change.end().text()));
    }

    /** The reader read the right block first: the change is still the new x. */
    @Test
    void aChangeDoesNotDependOnTheOrderOfBlocksSideBySide() {
        RecognizedText oldText = new RecognizedText(List.of(
                MousemasterHarness.block(0, 0, "one", "two"),
                MousemasterHarness.block(400, 0, "three", "four")));
        RecognizedText newText = new RecognizedText(List.of(
                MousemasterHarness.block(400, 0, "three", "four"),
                MousemasterHarness.block(0, 0, "one", "txwo")));
        TextChange change = oldText.nearestChange(newText,
                new Point(MousemasterHarness.columnWidth + 1, MousemasterHarness.lineHeight + 1));
        assertEquals(List.of("x", "x"), List.of(change.start().text(), change.end().text()));
    }

    @Test
    void theSameTextHasNoChange() {
        assertNull(text("abc", "def").nearestChange(text("abc", "def"), new Point(0, 0)));
    }

    /** Two sentences, one empty line and a last line. vim has no key for these points. */
    private final RecognizedText paragraphText = new RecognizedText(List.of(new TextBlock(
            List.of(List.of(TextHintTest.word("One", new Rectangle(0, 0, 30, 20)),
                            TextHintTest.word("two.", new Rectangle(40, 0, 40, 20))),
                    List.of(TextHintTest.word("Three.", new Rectangle(0, 30, 60, 20))),
                    List.of(TextHintTest.word("Four", new Rectangle(0, 90, 40, 20)),
                            TextHintTest.word("five", new Rectangle(50, 90, 40, 20)))))));

    /** Characters of 10 by 20 pixels: a pattern reads int a\n  {\n\n}. */
    private final RecognizedText code = new RecognizedText(
            List.of(MousemasterHarness.block(0, 0, "int a", "  {", "", "}")));

    /** Gaps of 6 between the lines, and an empty line after the second line. */
    @Test
    void theCellsOfABlockMeetInTheMiddleOfTheGapsBetweenItsLines() {
        RecognizedText text = new RecognizedText(List.of(new TextBlock(List.of(
                List.of(TextHintTest.word("ab", new Rectangle(0, 0, 20, 20))),
                List.of(TextHintTest.word("cd", new Rectangle(0, 26, 20, 20))),
                List.of(TextHintTest.word("ef", new Rectangle(0, 78, 20, 20)))))));
        assertEquals(List.of(new Rectangle(0, -3, 20, 26), new Rectangle(0, 23, 20, 26),
                        new Rectangle(0, 49, 10, 26), new Rectangle(0, 75, 20, 26)),
                text.lineRectangles());
    }

    /** A button 64 tall, whose box overlaps the line below it. */
    @Test
    void theCellsOfTwoLinesThatOverlapMeetMidwayBetweenTheirCenters() {
        RecognizedText text = new RecognizedText(List.of(new TextBlock(List.of(
                List.of(TextHintTest.word("ab", new Rectangle(0, 0, 20, 64))),
                List.of(TextHintTest.word("cd", new Rectangle(0, 40, 20, 20)))))));
        assertEquals(List.of(new Rectangle(0, 0, 20, 41), new Rectangle(0, 41, 20, 19)),
                text.lineRectangles());
    }

    /** The first block is below the second: (5, 70) is 30 from c and from x. In ab and efg, which
     *  overlap, the point is on the character whose center is nearest. */
    @Test
    void theNearestCharacterOfAPointIsTheFirstOfTheNearestOnes() {
        List<RecognizedText> texts = List.of(
                new RecognizedText(List.of(new TextBlock(List.of(
                        List.of(TextHintTest.word("ab", new Rectangle(0, 0, 20, 64)),
                                TextHintTest.word("cd", new Rectangle(30, 10, 20, 10))),
                        List.of(TextHintTest.word("efg", new Rectangle(0, 40, 30, 20))),
                        List.of(TextHintTest.word("hi", new Rectangle(40, 90, 20, 30))))))),
                new RecognizedText(List.of(
                        new TextBlock(List.of(List.of(
                                TextHintTest.word("c", new Rectangle(0, 100, 10, 20))))),
                        new TextBlock(List.of(List.of(
                                TextHintTest.word("x", new Rectangle(35, 60, 10, 20))))))));
        for (RecognizedText text : texts) {
            List<TextCharacter> characters =
                    text.charactersIn(new Rectangle(-100, -100, 300, 300));
            Map<Integer, Rectangle> blockRectangleByLeft = characters.stream().collect(
                    Collectors.groupingBy(TextCharacter::blockLeft,
                            Collectors.collectingAndThen(
                                    Collectors.mapping(TextCharacter::cell, Collectors.toList()),
                                    Rectangle::union)));
            for (int y = -20; y < 140; y++) {
                for (int x = -20; x < 80; x++) {
                    Point point = new Point(x, y);
                    int nearestCharacterIndex = IntStream.range(0, characters.size()).boxed().min(
                            Comparator.comparing((Integer characterIndex) -> {
                                          TextCharacter character = characters.get(characterIndex);
                                          Rectangle block =
                                                  blockRectangleByLeft.get(character.blockLeft());
                                          return !(point.y() >= character.cell().y() &&
                                                   point.y() <= character.cell().y() +
                                                                character.cell().height() &&
                                                   point.x() >= block.x() &&
                                                   point.x() <= block.x() + block.width());
                                      })
                                      .thenComparingDouble(characterIndex ->
                                              characters.get(characterIndex).cell()
                                                        .squaredDistanceTo(point.x(), point.y()))
                                      .thenComparingDouble(characterIndex -> {
                                          Rectangle cell = characters.get(characterIndex).cell();
                                          return cell.squaredDistanceTo(point.x(), point.y()) > 0 ?
                                                  0 : Math.pow(cell.center().x() - point.x(), 2) +
                                                      Math.pow(cell.center().y() - point.y(), 2);
                                      }))
                                                     .orElseThrow();
                    assertEquals(nearestCharacterIndex, text.nearestCharacterIndex(point),
                            point::toString);
                }
            }
        }
    }

    @Test
    void aPointInALineTakesACharacterOfThatLineAlsoWhenTheNextLineIsNearer() {
        RecognizedText text = new RecognizedText(List.of(new TextBlock(List.of(
                List.of(TextHintTest.word("ab", new Rectangle(40, 0, 20, 20))),
                List.of(TextHintTest.word("cdefgh", new Rectangle(0, 20, 60, 20))),
                List.of(TextHintTest.word("i", new Rectangle(0, 40, 10, 20)))))));
        assertEquals(0, text.nearestCharacterIndex(new Point(5, 15)));
        assertEquals(8, text.nearestCharacterIndex(new Point(45, 45)));
        assertEquals(2, text.nearestCharacterIndex(new Point(5, 25)));
    }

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
        assertEquals(vimCenter(1, 13), recognizedText.firstObjectCenter(CHARACTER, 13));
        assertEquals(vimCenter(1, 16), recognizedText.firstObjectCenter(CHARACTER, 16));
        assertEquals(vimCenter(2, 1), recognizedText.firstObjectCenter(CHARACTER, 17));
        assertEquals(vimCenter(2, 9), recognizedText.firstObjectCenter(CHARACTER, 99));
        assertEquals(vimCenter(1, 13), recognizedText.middleObjectCenter(CHARACTER, 0));
        assertEquals(vimCenter(2, 9), recognizedText.middleObjectCenter(CHARACTER, 100));
        assertNull(recognizedText.middleObjectCenter(CHARACTER, 101));
        assertEquals(vimCenter(2, 9), recognizedText.lastObjectCenter(CHARACTER, 0));
        assertEquals(vimCenter(2, 6), recognizedText.lastObjectCenter(CHARACTER, 4));
        assertEquals(vimCenter(2, 5), recognizedText.lastObjectCenter(CHARACTER, 5));
        assertEquals(vimCenter(1, 1), recognizedText.lastObjectCenter(CHARACTER, 99));
    }

    /** vim has no key for these points: the centers are the ends of va[ from the c. */
    @Test
    void squareBracketsOuterStartAndEndSkipTheParentheses() {
        RecognizedText squareBracketText = new RecognizedText(List.of(new TextBlock(List.of(
                List.of(TextHintTest.word("a[b(c)d]e", new Rectangle(0, 0, 90, 20)))))));
        assertEquals(new Point(15, 10),
                squareBracketText.bracketOuterStartCenter(SQUARE_BRACKETS, new Point(45, 10), 1));
        assertEquals(new Point(75, 10),
                squareBracketText.bracketOuterEndCenter(SQUARE_BRACKETS, new Point(45, 10), 1));
    }

    @Test
    void anEmptyLineIsAnElementOfEachOcrUnit() {
        Rectangle emptyLine = new Rectangle(0, 55, 10, 30);
        List<UiElement> characters = paragraphText.elements(OcrUnit.CHARACTER);
        List<UiElement> words = paragraphText.elements(OcrUnit.WORD);
        List<UiElement> longWords = paragraphText.elements(OcrUnit.LONG_WORD);
        List<UiElement> lines = paragraphText.elements(OcrUnit.LINE);
        assertEquals(List.of(24, 8, 6, 4),
                List.of(characters.size(), words.size(), longWords.size(), lines.size()));
        assertEquals(emptyLine, characters.get(14).rectangle());
        assertEquals(emptyLine, words.get(5).rectangle());
        assertEquals(emptyLine, longWords.get(3).rectangle());
        assertEquals(emptyLine, lines.get(2).rectangle());
        assertEquals(new Rectangle(0, 85, 40, 30), longWords.get(4).rectangle());
    }

    @Test
    void theStartTheEndTheMiddleAndTheColumnAreOfTheObjectAtTheTarget() {
        assertEquals(new Point(5, 10),
                paragraphText.objectStartCenter(SENTENCE, new Point(55, 10), 1));
        assertEquals(new Point(75, 10),
                paragraphText.objectEndCenter(SENTENCE, new Point(55, 10), 1));
        assertEquals(new Point(55, 40),
                paragraphText.objectEndCenter(SENTENCE, new Point(55, 10), 2));
        assertEquals(new Point(35, 10),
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

    private static List<Rectangle> firstMatchCells(RecognizedText text, String pattern,
                                                   MatchSyntax matchSyntax) {
        return text.textMatches(new MatchPattern(pattern, MatchCase.EXACT, matchSyntax))
                   .stream()
                   .map(textMatch -> textMatch.matchCells().getFirst())
                   .toList();
    }

    private List<Rectangle> patternMatchRectangles(String pattern) {
        return firstMatchCells(code, pattern, MatchSyntax.REGULAR_EXPRESSION);
    }

    @Test
    void aLiteralTextReadsTheLinesOfABlockWithTheirIndentationAsAPatternDoes() {
        assertEquals(List.of(), firstMatchCells(code, "a {", MatchSyntax.LITERAL));
        assertEquals(List.of(new Rectangle(20, 20, 10, 20)),
                firstMatchCells(code, "  {", MatchSyntax.LITERAL));
    }

    /** Gaps of 10 between the lines: a cell reaches 5 above and below its letters. */
    @Test
    void theLetterRectangleOfAMatchIsAsHighAsItsLetters() {
        RecognizedText text = new RecognizedText(List.of(new TextBlock(List.of(
                List.of(TextHintTest.word("ab", new Rectangle(0, 0, 20, 20))),
                List.of(TextHintTest.word("cd", new Rectangle(0, 30, 20, 20))),
                List.of(TextHintTest.word("ef", new Rectangle(0, 60, 20, 20)))))));
        RecognizedText.TextMatch match = text.textMatches(new MatchPattern("d",
                MatchCase.EXACT_IF_UPPERCASE, MatchSyntax.LITERAL)).getFirst();
        assertEquals(List.of(new Rectangle(10, 25, 10, 30)), match.matchCells());
        assertEquals(List.of(new Rectangle(10, 30, 10, 20)), match.matchLetterRectangles());
        assertEquals(match.matchLetterRectangles(), match.fragmentLetterRectangles());
    }

    /** The letters of cd are 4 lower than the letters of ef, the other word of the match. */
    @Test
    void theFragmentsAndTheGapsOfAMatchAreAsHighAsItsLettersOnTheirLine() {
        RecognizedText text = new RecognizedText(List.of(new TextBlock(List.of(
                List.of(TextHintTest.word("ab", new Rectangle(0, 0, 20, 20))),
                List.of(TextHintTest.word("cd", new Rectangle(0, 34, 20, 16)),
                        TextHintTest.word("ef", new Rectangle(30, 30, 20, 20))),
                List.of(TextHintTest.word("gh", new Rectangle(0, 60, 20, 20)))))));
        RecognizedText.TextMatch match = text.textMatches(new MatchPattern("ce",
                MatchCase.EXACT_IF_UPPERCASE, MatchSyntax.WORD_STARTS)).getFirst();
        assertEquals(List.of(new Rectangle(0, 25, 40, 30)), match.matchCells());
        assertEquals(List.of(new Rectangle(0, 30, 40, 20)), match.matchLetterRectangles());
        assertEquals(List.of(new Rectangle(0, 30, 10, 20), new Rectangle(30, 30, 10, 20)),
                match.fragmentLetterRectangles());
        assertEquals(List.of(new Rectangle(10, 30, 20, 20)), match.gapLetterRectangles());
    }

    @Test
    void theCellOfAWordStartsMatchHasTheCharactersBetweenItsFragments() {
        RecognizedText text =
                new RecognizedText(List.of(MousemasterHarness.block(0, 0, "File System")));
        RecognizedText.TextMatch match = text.textMatches(
                new MatchPattern("fs", MatchCase.EXACT_IF_UPPERCASE, MatchSyntax.WORD_STARTS)).getFirst();
        assertEquals(List.of(new Rectangle(0, 0, 60, 20)), match.matchCells());
        assertEquals(List.of(new Rectangle(0, 0, 10, 20), new Rectangle(50, 0, 10, 20)),
                match.fragmentLetterRectangles());
    }

    @Test
    void aMatchOnTwoLinesHasACellOnEachLine() {
        RecognizedText text = new RecognizedText(
                List.of(MousemasterHarness.block(0, 0, "the last one", "  of two")));
        List<Rectangle> matchCells = List.of(new Rectangle(40, 0, 80, 20),
                new Rectangle(20, 20, 20, 20));
        RecognizedText.TextMatch match = text.textMatches(new MatchPattern("last one\\s+of",
                MatchCase.EXACT_IF_UPPERCASE, MatchSyntax.REGULAR_EXPRESSION)).getFirst();
        assertEquals(matchCells, match.matchCells());
        assertEquals(matchCells, match.fragmentLetterRectangles());
        match = text.textMatches(new MatchPattern("la one of", MatchCase.EXACT_IF_UPPERCASE,
                MatchSyntax.WORD_STARTS)).getFirst();
        assertEquals(matchCells, match.matchCells());
        assertEquals(List.of(new Rectangle(40, 0, 20, 20), new Rectangle(90, 0, 30, 20),
                new Rectangle(20, 20, 20, 20)), match.fragmentLetterRectangles());
        assertEquals(List.of(new Rectangle(60, 0, 30, 20)), match.gapLetterRectangles());
    }

    /** The o of one ends a gap that starts the second line. */
    @Test
    void theGapOfAMatchOnTwoLinesHasACellOnEachLine() {
        RecognizedText text = new RecognizedText(
                List.of(MousemasterHarness.block(0, 0, "the last", "in one")));
        RecognizedText.TextMatch match = text.textMatches(new MatchPattern("lo",
                MatchCase.EXACT_IF_UPPERCASE, MatchSyntax.WORD_STARTS)).getFirst();
        assertEquals(List.of(new Rectangle(50, 0, 30, 20), new Rectangle(0, 20, 30, 20)),
                match.gapLetterRectangles());
    }

    @Test
    void aGapIsOneMatchOfASpaceWhoseCellIsTheWholeGap() {
        RecognizedText gap =
                new RecognizedText(List.of(MousemasterHarness.block(0, 0, "a  b")));
        Rectangle blank = new Rectangle(10, 0, 20, 20);
        assertEquals(List.of(blank), firstMatchCells(gap, " ", MatchSyntax.LITERAL));
    }

    /** The small line sets the column width, which is narrower than a gap of the big line. */
    @Test
    void aGapBetweenTwoWordsIsOneSpaceWhateverItsWidth() {
        RecognizedText text = new RecognizedText(List.of(new TextBlock(List.of(
                List.of(TextHintTest.word("France", new Rectangle(0, 0, 120, 40)),
                        TextHintTest.word("to", new Rectangle(140, 0, 40, 40))),
                List.of(TextHintTest.word("submitted", new Rectangle(0, 50, 90, 20)),
                        TextHintTest.word("by", new Rectangle(100, 50, 20, 20)))))));
        assertEquals(List.of(new Rectangle(0, -5, 160, 50)),
                firstMatchCells(text, "France t", MatchSyntax.LITERAL));
    }

    @Test
    void aPatternReadsTheLinesOfABlockWithTheirIndentationAndTheEmptyLines() {
        Rectangle brace = new Rectangle(20, 20, 10, 20);
        assertEquals(List.of(), patternMatchRectangles("^\\{"));
        assertEquals(List.of(brace), patternMatchRectangles("^  \\{"));
        assertEquals(List.of(brace), patternMatchRectangles("\\{\\n\\n\\}"));
        assertEquals(List.of(new Rectangle(0, 40, 10, 20)), patternMatchRectangles("^$"));
    }

    /** Two columns of two blocks, with the second block of the right column lower. */
    private static List<TextBlock> twoColumns(boolean footer) {
        List<TextBlock> blocks = new ArrayList<>(List.of(
                MousemasterHarness.block(0, 0, "left one", "left two"),
                MousemasterHarness.block(0, 100, "left three"),
                MousemasterHarness.block(300, 0, "right one"),
                MousemasterHarness.block(300, 200, "right two")));
        if (footer)
            blocks.add(MousemasterHarness.block(0, 600,
                    "a footer under the two columns, as wide as the two"));
        return blocks;
    }

    @Test
    void aBlockIsATextObjectWithItsPoints() {
        RecognizedText text = new RecognizedText(twoColumns(false));
        assertEquals(new Point(5, 110),
                text.nextObjectStartCenter(TextObject.BLOCK, new Point(15, 30), 1));
        assertEquals(new Point(75, 30),
                text.objectEndCenter(TextObject.BLOCK, new Point(15, 10), 1));
    }

    @Test
    void aNudgeGoesToTheNearestBlockOnThatSideThatSharesItsRows() {
        RecognizedText text = new RecognizedText(twoColumns(false));
        assertEquals(new Rectangle(300, 0, 90, 20), text.nudgedBlockRectangle(
                new Rectangle(0, 0, 80, 40), new Point(5, 10), true, true));
    }

    /** The two blocks on the right share rows with the five lines on the left. */
    @Test
    void aNudgeGoesToTheBlockNearestToTheRowOfThePoint() {
        RecognizedText text = new RecognizedText(List.of(
                MousemasterHarness.block(0, 0, "one", "two", "three", "four", "five"),
                MousemasterHarness.block(300, 0, "top"),
                MousemasterHarness.block(300, 80, "bottom")));
        Rectangle left = new Rectangle(0, 0, 50, 100);
        assertEquals(new Rectangle(300, 0, 30, 20),
                text.nudgedBlockRectangle(left, new Point(5, 10), true, true));
        assertEquals(new Rectangle(300, 80, 60, 20),
                text.nudgedBlockRectangle(left, new Point(5, 90), true, true));
    }

    /** Up from the footer: every block shares its columns, and the column of x picks one. */
    @Test
    void aNudgeUpOrDownGoesToTheBlockNearestToTheColumnOfThePoint() {
        RecognizedText text = new RecognizedText(twoColumns(true));
        Rectangle footer = new Rectangle(0, 600, 500, 20);
        assertEquals(new Rectangle(0, 100, 100, 20),
                text.nudgedBlockRectangle(footer, new Point(5, 610), false, false));
        assertEquals(new Rectangle(300, 200, 90, 20),
                text.nudgedBlockRectangle(footer, new Point(305, 610), false, false));
    }

    /** Down from the last block of the left column: without the footer, none shares columns. */
    @Test
    void aNudgeWithNoBlockThatSharesColumnsGoesToTheNearestBlockOnThatSide() {
        Rectangle leftThree = new Rectangle(0, 100, 100, 20);
        assertEquals(new Rectangle(300, 200, 90, 20), new RecognizedText(twoColumns(false))
                .nudgedBlockRectangle(leftThree, new Point(5, 110), false, true));
        assertEquals(new Rectangle(0, 600, 500, 20), new RecognizedText(twoColumns(true))
                .nudgedBlockRectangle(leftThree, new Point(5, 110), false, true));
    }

    /** The second block is within the columns of the first one, with its center left of it. */
    @Test
    void aBlockThatOverlapsTheBlockByMoreThanHalfIsNotOnThatSide() {
        RecognizedText text = new RecognizedText(List.of(
                MousemasterHarness.block(0, 0, "a line of forty characters for the test"),
                MousemasterHarness.block(100, 10, "overlap")));
        assertNull(text.nudgedBlockRectangle(new Rectangle(0, 0, 390, 20), new Point(5, 10),
                true, false));
    }

    /** The lines of the two blocks overlap by 10 pixels, less than half of a block. */
    @Test
    void aBlockThatOverlapsTheBlockByAtMostHalfIsOnThatSide() {
        RecognizedText text = new RecognizedText(List.of(
                MousemasterHarness.block(0, 0, "one", "two", "three"),
                MousemasterHarness.block(200, 50, "four", "five", "six")));
        assertEquals(new Rectangle(0, 0, 50, 60), text.nudgedBlockRectangle(
                new Rectangle(200, 50, 40, 60), new Point(205, 60), false, false));
    }

    /** The first line of the block starts after three blanks. */
    @Test
    void theCharacterOfAPointOnNoCharacterOfACellIsTheNearestOneOfTheNearestLine() {
        RecognizedText text = new RecognizedText(
                List.of(MousemasterHarness.block(0, 0, "   ab", "cdefgh")));
        assertEquals(new Point(35, 10),
                text.cellCharacterCenter(new Rectangle(0, 0, 60, 40), new Point(0, 0)));
        assertEquals(new Point(45, 10),
                text.cellCharacterCenter(new Rectangle(0, 0, 60, 40), new Point(41, 2)));
    }

    private static final Rectangle screen = new Rectangle(0, 0, 1920, 1080);

    private static RecognizedText text(TextBlock... blocks) {
        return new RecognizedText(List.of(blocks));
    }

    @Test
    void aScrollOfThreeLinesGivesAnOffsetOfThreeLines() {
        RecognizedText before = text(MousemasterHarness.block(0, 0, "alpha one", "bravo two",
                "charlie three", "delta four", "echo five"));
        RecognizedText after = text(MousemasterHarness.block(0, 0, "delta four", "echo five"));
        assertEquals(new Offset(0, -60), before.offsetIn(after, new Point(5, 70), screen));
    }

    @Test
    void onlyTheWordsThatStayInTheAreaCount() {
        RecognizedText before = text(MousemasterHarness.block(0, 0, IntStream.rangeClosed(1, 12)
                .mapToObj(number -> "word" + number + " other" + number)
                .toArray(String[]::new)));
        RecognizedText after = text(MousemasterHarness.block(0, 0, "word11 other11",
                "word12 other12"));
        assertEquals(new Offset(0, -200), before.offsetIn(after, new Point(5, 210), screen));
    }

    /**
     * The word item is on each line. One vote for each pair of words would give 20 votes to no
     * move, and 6 to the move of the three lines that stay.
     */
    @Test
    void aWordOnEachLineVotesLittleForEachLine() {
        RecognizedText before = text(MousemasterHarness.block(0, 0, IntStream.rangeClosed(1, 20)
                .mapToObj(number -> "item " + number).toArray(String[]::new)));
        RecognizedText after = text(MousemasterHarness.block(0, 0, IntStream.rangeClosed(18, 37)
                .mapToObj(number -> "item " + number).toArray(String[]::new)));
        assertEquals(new Offset(0, -340), before.offsetIn(after, new Point(5, 350), screen));
    }

    /** The lines are 20 pixels high, and the smallest gap is 10 pixels. */
    @Test
    void theLinePitchIsTheHeightOfALinePlusTheSmallestGap() {
        assertEquals(30, paragraphText.linePitch(new Point(5, 10)));
        assertEquals(20, text(MousemasterHarness.block(0, 0, "one")).linePitch(new Point(5, 10)));
    }

    /**
     * The bar at the top stays, and the page under it moves up one line. The two lines of the
     * bar are menu: a word of the bar is at the offset of the scroll, but it is at its place too.
     */
    @Test
    void theTextThatMovedLeavesOutTheTextThatStayed() {
        TextBlock bar = MousemasterHarness.block(0, 0, "menu", "menu");
        RecognizedText before = text(bar, MousemasterHarness.block(0, 60, "alpha one",
                "bravo two", "charlie three"));
        RecognizedText after = text(bar, MousemasterHarness.block(0, 60, "bravo two",
                "charlie three", "delta four"));
        assertEquals(new Rectangle(0, 60, 130, 60),
                before.movedTextRectangle(after, new Offset(0, -20)));
    }

    /** After a page scroll, the two texts share a line. The bar is in the block of the page. */
    @Test
    void theTextThatMovedHasTheLinesOfTheTwoTexts() {
        RecognizedText before = text(MousemasterHarness.block(0, 40, "the bar of the app"),
                MousemasterHarness.block(0, 200, "alpha one", "bravo two"));
        RecognizedText after = text(MousemasterHarness.block(0, 40, "the bar of the app",
                "bravo two", "charlie three", "delta four"));
        assertEquals(new Rectangle(0, 60, 90, 180),
                before.movedTextRectangle(after, new Offset(0, -160)));
    }

    /** Three lines have a }, and each } alone has three offsets. */
    @Test
    void theAreaOffsetIsTheOneOfAllTheWordsThatMoved() {
        TextBlock sidebar = MousemasterHarness.block(400, 0, "home", "files", "settings", "more");
        RecognizedText before = text(sidebar, MousemasterHarness.block(0, 60, "alpha one", "}",
                "bravo two", "}", "charlie three", "}"));
        RecognizedText after = text(sidebar, MousemasterHarness.block(0, 0, "alpha one", "}",
                "bravo two", "}", "charlie three", "}"));
        assertEquals(new Offset(0, -60), before.areaOffsetIn(after, screen, null));
    }

    @Test
    void theAreaOffsetIsZeroWhenMostWordsOfTheAreaDidNotMove() {
        RecognizedText before = text(MousemasterHarness.block(0, 0, "alpha one", "bravo two 12"));
        RecognizedText after = text(MousemasterHarness.block(0, 0, "alpha one", "bravo two 13"));
        assertEquals(new Offset(0, 0), before.areaOffsetIn(after, screen, null));
    }

    /** One of the two words that stay in the area is in the new text, then one of the three. */
    @Test
    void theAreaOffsetNeedsHalfOfTheWordsThatStayInTheArea() {
        RecognizedText before = text(MousemasterHarness.block(0, 100, "alpha bravo"));
        assertEquals(new Offset(0, -100), before.areaOffsetIn(
                text(MousemasterHarness.block(0, 0, "alpha delta")), screen, null));
        assertNull(text(MousemasterHarness.block(0, 100, "alpha bravo charlie")).areaOffsetIn(
                text(MousemasterHarness.block(0, 0, "alpha delta echo")), screen, null));
    }

    /**
     * Of the lines that stay in the area, all seven fit 20 pixels up, all five fit 60 pixels up,
     * and six of seven fit 20 pixels down.
     */
    @Test
    void theAreaOffsetIsTheExpectedOneWhenSimilarLinesAllowIt() {
        RecognizedText before = text(MousemasterHarness.block(0, 100, "alpha one", "bravo two",
                "alpha one", "bravo two", "alpha one", "bravo two", "alpha one", "bravo two"));
        RecognizedText after = text(MousemasterHarness.block(0, 100, "bravo two", "alpha one",
                "bravo two", "alpha one", "bravo two", "alpha one", "bravo two", "charlie three"));
        Rectangle area = new Rectangle(0, 100, 200, 160);
        assertEquals(new Offset(0, -20), before.areaOffsetIn(after, area, null));
        assertEquals(new Offset(0, -60),
                before.areaOffsetIn(after, area, new Offset(0, -63)));
        assertEquals(new Offset(0, -20), before.areaOffsetIn(after, area, new Offset(0, 20)));
        assertEquals(new Offset(0, -20),
                before.areaOffsetIn(after, area, new Offset(0, -300)));
    }

    /** The offsets can differ by 3 pixels with words of 20 pixels, and by 6 with 40. */
    @Test
    void theOffsetsOfTallWordsCanDifferMore() {
        Offset expectedOffset = null;
        for (int wordHeight : new int[]{20, 40}) {
            RecognizedText before = textOfWordsAt(wordHeight, 200, 300, 400, 500, 600);
            RecognizedText after = textOfWordsAt(wordHeight, 100, 200, 305, 395, 496);
            assertEquals(expectedOffset, before.areaOffsetIn(after, screen, null));
            expectedOffset = new Offset(0, -100);
        }
    }

    private static RecognizedText textOfWordsAt(int wordHeight, int... ys) {
        List<List<Word>> lines = new ArrayList<>();
        for (int y : ys) {
            Rectangle rectangle = new Rectangle(0, y, 10, wordHeight);
            lines.add(List.of(new Word(String.valueOf((char) ('a' + lines.size())), rectangle,
                    List.of(rectangle))));
        }
        return text(new TextBlock(lines));
    }

    /** The scan gave the tab a rectangle that covers the line under it. */
    @Test
    void theNearestCharacterOfAnAreaIsInItWhenAnotherOneCoversThePoint() {
        Rectangle tab = new Rectangle(0, 34, 10, 44);
        Word word = new Word("t", tab, List.of(tab));
        RecognizedText text = text(new TextBlock(List.of(List.of(word))),
                MousemasterHarness.block(0, 70, "line"));
        assertEquals(new Rectangle(0, 70, 10, 20), text.nearestCharacterRectangle(
                new Point(5, 77), new Rectangle(0, 69, 800, 900)));
    }

    /** The word copy is read in another way, and the new text has another copy 100 pixels lower. */
    @Test
    void aWordReadInAnotherWayIsNoScrollWhenNoneIsExpected() {
        String[] lines = new String[12];
        for (int lineIndex = 0; lineIndex < 12; lineIndex++)
            lines[lineIndex] = (lineIndex % 5 == 2 ? "copy" : "line") + lineIndex / 10;
        lines[7] = "copy0";
        RecognizedText before = text(MousemasterHarness.block(0, 0, lines));
        lines[2] = "cody0";
        RecognizedText after = text(MousemasterHarness.block(0, 0, lines));
        assertEquals(new Offset(0, 100), before.areaOffsetIn(after, screen, null));
        assertEquals(new Offset(0, 0), before.areaOffsetIn(after, screen, new Offset(0, 0)));
    }

    /** Two of the five words. */
    @Test
    void anOffsetNearTheExpectedOneNeedsFewerWords() {
        RecognizedText before = text(MousemasterHarness.block(0, 100,
                "alpha bravo charlie delta echo"));
        RecognizedText after = text(MousemasterHarness.block(0, 0, "alpha bravo one two three"));
        assertNull(before.areaOffsetIn(after, screen, null));
        assertEquals(new Offset(0, -100),
                before.areaOffsetIn(after, screen, new Offset(0, -97)));
    }

    /** The only line that stays in the area is like another line of the new text. */
    @Test
    void anAreaOffsetThatIsNotTheExpectedOneNeedsEnoughOfTheWords() {
        List<String> lines = new ArrayList<>();
        for (int lineIndex = 0; lineIndex < 12; lineIndex++)
            lines.add("before" + lineIndex);
        RecognizedText before = text(MousemasterHarness.block(0, 0, lines.toArray(String[]::new)));
        RecognizedText after = text(MousemasterHarness.block(0, 0, "before11", "after"));
        assertEquals(new Offset(0, -220), before.areaOffsetIn(after, screen, null));
        assertNull(before.areaOffsetIn(after, screen, new Offset(0, -900)));
    }

    /** Each line of the two texts has the word line, at the same places. */
    @Test
    void aWordOfEachLineGivesNoAreaOffset() {
        RecognizedText before = text(MousemasterHarness.block(0, 0, "line 1", "line 2", "line 3",
                "line 4"));
        RecognizedText after = text(MousemasterHarness.block(0, 0, "line 21", "line 22",
                "line 23", "line 24"));
        assertNull(before.areaOffsetIn(after, screen, null));
        assertNull(before.areaOffsetIn(after, screen, new Offset(0, -400)));
    }

    @Test
    void aWordOutsideTheAreaHasNoPartInTheAreaOffset() {
        RecognizedText before = text(MousemasterHarness.block(0, 100, "alpha"),
                MousemasterHarness.block(400, 500, "one two three four"));
        RecognizedText after = text(MousemasterHarness.block(0, 0, "alpha"),
                MousemasterHarness.block(400, 700, "one two three four"));
        assertEquals(new Offset(0, -100),
                before.areaOffsetIn(after, new Rectangle(0, 0, 200, 1080), null));
    }

    /** One of the two texts has two }, so a } at the place of another one shows nothing. */
    @Test
    void onlyAWordThatEachTextHasOnceShowsThatATextDidNotMove() {
        Rectangle top = new Rectangle(0, 0, 200, 40);
        Rectangle none = new Rectangle(0, 900, 10, 10);
        RecognizedText before = text(MousemasterHarness.block(0, 0, "}", "tabs"));
        assertTrue(before.unmovedWordIn(before, top, none));
        assertFalse(before.unmovedWordIn(before, top, top));
        assertFalse(before.unmovedWordIn(text(MousemasterHarness.block(0, 0, "}", "other", "}")),
                top, none));
        assertFalse(text(MousemasterHarness.block(0, 0, "}", "other", "}")).unmovedWordIn(
                text(MousemasterHarness.block(0, 0, "}")), top, none));
        assertFalse(before.unmovedWordIn(text(MousemasterHarness.block(0, 60, "tabs")), top, none));
    }

    /** The area has two lines after the block, then three. */
    @Test
    void theViewportMayEndAfterABlockWithAtLeastAsManyLinesAsAfterIt() {
        RecognizedText text = text(MousemasterHarness.block(0, 0, "alpha", "bravo"),
                MousemasterHarness.block(0, 100, "charlie", "delta", "echo"));
        Point bravo = new Point(5, 30);
        Point charlie = new Point(5, 110);
        assertTrue(text.viewportMayEndBetween(bravo, charlie, 5, new Rectangle(0, 0, 800, 145)));
        assertFalse(text.viewportMayEndBetween(bravo, charlie, 5, screen));
        assertTrue(text.viewportMayEndBetween(charlie, bravo, 5, screen));
        assertFalse(text.viewportMayEndBetween(new Point(5, 10), bravo, 5, screen));
    }

    @Test
    void aPageWithOtherWordsHasNoOffset() {
        RecognizedText before = text(MousemasterHarness.block(0, 0, "alpha one", "bravo two"));
        RecognizedText after = text(MousemasterHarness.block(0, 0, "charlie three",
                "delta four"));
        assertNull(before.offsetIn(after, new Point(5, 10), screen));
    }

    /** Two of the eight words that stay vote for the offset, then one. */
    @Test
    void aQuarterOfTheWordsThatStayIsEnough() {
        RecognizedText before = text(MousemasterHarness.block(0, 0, "a1 a2 a3 a4 a5 a6 a7 a8"));
        assertEquals(new Offset(0, 100), before.offsetIn(
                text(MousemasterHarness.block(0, 100, "a1 a2 b3 b4 b5 b6 b7 b8")),
                new Point(5, 10), screen));
        assertNull(before.offsetIn(
                text(MousemasterHarness.block(0, 100, "a1 b2 b3 b4 b5 b6 b7 b8")),
                new Point(5, 10), screen));
    }

    /** A sidebar stays while the text next to it scrolls. */
    @Test
    void theOffsetIsTheOneOfTheBlockOfThePoint() {
        TextBlock sidebar = MousemasterHarness.block(0, 0, "home", "files", "settings");
        RecognizedText before = text(sidebar,
                MousemasterHarness.block(400, 0, "one", "two", "three", "four"));
        RecognizedText after = text(sidebar, MousemasterHarness.block(400, 0, "three", "four"));
        assertEquals(new Offset(0, -40), before.offsetIn(after, new Point(405, 50), screen));
        assertEquals(new Offset(0, 0), before.offsetIn(after, new Point(5, 10), screen));
    }

    /**
     * Two words one or two pixels off their line outvote three words that agree, and they count
     * as voters among the nine words that stay.
     */
    @Test
    void offsetsTwoPixelsApartAddTheirVotes() {
        RecognizedText before = text(MousemasterHarness.block(0, 0,
                "p1 p2 p3 p4 r1 r2 r3 q1 q2"));
        RecognizedText after = text(MousemasterHarness.block(0, 60, "p1 p2"),
                MousemasterHarness.block(60, 61, "p3"), MousemasterHarness.block(90, 62, "p4"),
                MousemasterHarness.block(120, 200, "r1 r2 r3"));
        assertEquals(new Offset(0, 60), before.offsetIn(after, new Point(5, 10), screen));
    }

    @Test
    void ofTwoOffsetsWithAsManyNearVotesTheOneWithMoreExactVotesWins() {
        RecognizedText before = text(MousemasterHarness.block(0, 0, "w1 w2 w3 w4 w5 w6 w7 w8"));
        assertEquals(new Offset(0, 60), before.offsetIn(text(
                MousemasterHarness.block(0, 60, "w1 w2 w3 w4 w5"),
                MousemasterHarness.block(150, 61, "w6 w7 w8")), new Point(5, 10), screen));
        assertEquals(new Offset(0, 61), before.offsetIn(text(
                MousemasterHarness.block(0, 60, "w1 w2 w3"),
                MousemasterHarness.block(90, 61, "w4 w5 w6 w7 w8")), new Point(5, 10), screen));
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

    /** The blanks between the words of a sentence are part of the sentence. */
    @Test
    void aBlankBeforeASentenceIsInNoSentence() {
        RecognizedText text = new RecognizedText(
                List.of(MousemasterHarness.block(0, 0, "Hi there. Yes it is.")));
        assertEquals(new Point(85, 10), text.objectEndCenter(SENTENCE, new Point(5, 10), 1));
        assertEquals(new Point(105, 10), text.objectStartCenter(SENTENCE, new Point(145, 10), 1));
    }

    /** The reader can give two words that overlap. */
    @Test
    void theBlankBetweenTwoWordsThatOverlapIsOnePixelWide() {
        RecognizedText text = new RecognizedText(List.of(new TextBlock(List.of(List.of(
                TextHintTest.word("ab", new Rectangle(0, 0, 20, 20)),
                TextHintTest.word("cd", new Rectangle(15, 0, 20, 20)))))));
        assertEquals(new Point(20, 10), text.lineCharacterCenter(new Point(15, 10), 1, true));
    }

    /** The reader read the left edge of c as | too, so the words overlap. */
    @Test
    void aCharacterThatOverlapsTheLastCharacterOfTheWordBeforeMovesOn() {
        RecognizedText text = new RecognizedText(List.of(new TextBlock(List.of(List.of(
                TextHintTest.word("ab|", new Rectangle(0, 0, 30, 20)),
                TextHintTest.word("cd", new Rectangle(24, 0, 20, 20)))))));
        assertEquals(new Point(39, 10), text.lineCharacterCenter(new Point(29, 10), 1, true));
    }

    /** Characters of 10 by 20 pixels: the ends are on c of the first line and f of the second. */
    private static String rangeText(TextObject unit, boolean rangeRectangleEnabled) {
        return rangeText(unit, rangeRectangleEnabled, false);
    }

    private static String rangeText(TextObject unit, boolean rangeRectangleEnabled,
                                    boolean rectangleReachesLineEnd) {
        RecognizedText text = new RecognizedText(
                List.of(MousemasterHarness.block(0, 0, "ab cd", "ef gh")));
        return text.rangeCharacters(new Point(35, 10), new Point(15, 30), unit,
                           rangeRectangleEnabled, true, rectangleReachesLineEnd)
                   .stream()
                   .map(RecognizedText.TextCharacter::text)
                   .collect(Collectors.joining());
    }

    @Test
    void aRangeHasTheCharactersFromOneEndToTheOtherInTheOrderOfTheText() {
        assertEquals("cdef", rangeText(CHARACTER, false));
    }

    @Test
    void aRangeGrowsToFullUnitsAtItsTwoEnds() {
        assertEquals("cdef", rangeText(WORD, false));
        assertEquals("ab cdef gh", rangeText(LINE, false));
    }

    @Test
    void aRectangleHasTheColumnsOfItsTwoEndsOnEachLineAndNoUnit() {
        assertEquals("b cf g", rangeText(CHARACTER, true));
        assertEquals("b cf g", rangeText(LINE, true));
    }

    @Test
    void aRectangleThatReachesTheLineEndHasTheCharactersRightOfItsLeftEdge() {
        assertEquals("b cdf gh", rangeText(CHARACTER, true, true));
    }

}
