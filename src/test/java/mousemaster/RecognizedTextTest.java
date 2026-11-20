package mousemaster;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

import static mousemaster.HintMeshType.OcrUnit.CHARACTER;
import static mousemaster.HintMeshType.OcrUnit.LINE;
import static mousemaster.HintMeshType.OcrUnit.WORD;
import static mousemaster.RecognizedText.BracketPair.SQUARE_BRACKETS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The expected places come from vim 9.2 on the same text.
 */
class RecognizedTextTest {

    private final RecognizedText recognizedText = new RecognizedText(List.of(new TextContainer(
            List.of(List.of(TextHintTest.word("foo.bar(baz)", new Rectangle(0, 0, 120, 20)),
                            TextHintTest.word("qux", new Rectangle(130, 0, 30, 20))),
                    List.of(TextHintTest.word("next", new Rectangle(0, 30, 40, 20)),
                            TextHintTest.word("line", new Rectangle(50, 30, 40, 20)))))));

    /** The center of the character at that line and column of vim. Each character is 10 wide. */
    private static Point vimPlace(int line, int column) {
        int x = line == 1 ? (column <= 12 ? 10 * (column - 1) : 130 + 10 * (column - 14)) :
                (column <= 4 ? 10 * (column - 1) : 50 + 10 * (column - 6));
        return new Point(x + 5, line == 1 ? 10 : 40);
    }

    private static List<Point> places(UnaryOperator<Point> place, Point from, int count) {
        List<Point> places = new ArrayList<>();
        Point point = from;
        for (int move = 0; move < count; move++) {
            point = place.apply(point);
            places.add(point);
        }
        return places;
    }

    @Test
    void wGoesToTheStartOfTheNextWordAndToTheNextLine() {
        assertEquals(List.of(vimPlace(1, 4), vimPlace(1, 5), vimPlace(1, 8), vimPlace(1, 9),
                        vimPlace(1, 12), vimPlace(1, 14), vimPlace(2, 1)),
                places(point -> recognizedText.nextUnitStartCenter(WORD, point, 1),
                        vimPlace(1, 1), 7));
    }

    @Test
    void eGoesToTheEndOfTheWord() {
        assertEquals(List.of(vimPlace(1, 3), vimPlace(1, 4), vimPlace(1, 7)),
                places(point -> recognizedText.nextUnitEndCenter(WORD, point, 1), vimPlace(1, 1),
                        3));
        assertNull(recognizedText.nextUnitEndCenter(WORD, vimPlace(2, 9), 1));
    }

    @Test
    void bGoesToTheStartOfThePreviousWordAndToThePreviousLine() {
        assertEquals(vimPlace(1, 9),
                recognizedText.previousUnitStartCenter(WORD, vimPlace(1, 12), 1));
        assertEquals(vimPlace(1, 14),
                recognizedText.previousUnitStartCenter(WORD, vimPlace(2, 1), 1));
    }

    @Test
    void spaceAndBackspaceGoToTheNextAndThePreviousCharacterAcrossLines() {
        assertEquals(vimPlace(1, 2),
                recognizedText.nextUnitStartCenter(CHARACTER, vimPlace(1, 1), 1));
        assertEquals(vimPlace(2, 1),
                recognizedText.nextUnitStartCenter(CHARACTER, vimPlace(1, 16), 1));
        assertEquals(vimPlace(1, 16),
                recognizedText.previousUnitStartCenter(CHARACTER, vimPlace(2, 1), 1));
    }

    @Test
    void geGoesToTheEndOfThePreviousWordAndToThePreviousLine() {
        assertEquals(List.of(vimPlace(1, 4), vimPlace(1, 3)),
                places(point -> recognizedText.previousUnitEndCenter(WORD, point, 1),
                        vimPlace(1, 7), 2));
        assertEquals(vimPlace(1, 4), recognizedText.previousUnitEndCenter(WORD, vimPlace(1, 5), 1));
        assertEquals(vimPlace(1, 12),
                recognizedText.previousUnitEndCenter(WORD, vimPlace(1, 14), 1));
        assertEquals(vimPlace(1, 16),
                recognizedText.previousUnitEndCenter(WORD, vimPlace(2, 1), 1));
        assertNull(recognizedText.previousUnitEndCenter(WORD, vimPlace(1, 1), 1));
    }

    @Test
    void wOnTheLastWordGoesToItsLastCharacter() {
        assertEquals(vimPlace(2, 9), recognizedText.nextUnitStartCenter(WORD, vimPlace(2, 6), 1));
        assertNull(recognizedText.nextUnitStartCenter(WORD, vimPlace(2, 9), 1));
    }

    @Test
    void geOnTheFirstWordGoesToItsFirstCharacter() {
        assertEquals(vimPlace(1, 1), recognizedText.previousUnitEndCenter(WORD, vimPlace(1, 3), 1));
    }

    @Test
    void aLinePointDoesNotDependOnThePlaceInTheLine() {
        assertEquals(vimPlace(2, 1), recognizedText.nextUnitStartCenter(LINE, vimPlace(1, 5), 1));
        assertEquals(vimPlace(1, 1),
                recognizedText.previousUnitStartCenter(LINE, vimPlace(2, 6), 1));
        assertEquals(vimPlace(2, 9), recognizedText.nextUnitEndCenter(LINE, vimPlace(1, 5), 1));
        assertEquals(vimPlace(1, 16),
                recognizedText.previousUnitEndCenter(LINE, vimPlace(2, 6), 1));
        assertNull(recognizedText.nextUnitStartCenter(LINE, vimPlace(2, 1), 1));
        assertNull(recognizedText.previousUnitEndCenter(LINE, vimPlace(1, 16), 1));
    }

    @Test
    void zeroAndDollarGoToTheStartAndTheEndOfTheLine() {
        assertEquals(vimPlace(1, 1), recognizedText.lineStartCenter(vimPlace(1, 15), 1));
        assertEquals(vimPlace(1, 16), recognizedText.lineEndCenter(vimPlace(1, 4), 1));
    }

    /** vim has no key for middle-character and last-character: they count as go does. */
    @Test
    void firstMiddleAndLastCharacterTakeTheMultiplierAsTheLinePointsDo() {
        assertEquals(vimPlace(1, 1), recognizedText.firstCharacterCenter(0));
        assertEquals(vimPlace(1, 14), recognizedText.firstCharacterCenter(13));
        assertEquals(vimPlace(1, 16), recognizedText.firstCharacterCenter(16));
        assertEquals(vimPlace(2, 1), recognizedText.firstCharacterCenter(17));
        assertEquals(vimPlace(2, 9), recognizedText.firstCharacterCenter(99));
        assertEquals(vimPlace(1, 14), recognizedText.middleCharacterCenter(0));
        assertEquals(vimPlace(2, 9), recognizedText.middleCharacterCenter(100));
        assertNull(recognizedText.middleCharacterCenter(101));
        assertEquals(vimPlace(2, 9), recognizedText.lastCharacterCenter(0));
        assertEquals(vimPlace(2, 6), recognizedText.lastCharacterCenter(4));
        assertEquals(vimPlace(2, 4), recognizedText.lastCharacterCenter(5));
        assertEquals(vimPlace(1, 1), recognizedText.lastCharacterCenter(99));
    }

    /** vim has no key for these points: the places are the ends of va[ from the c. */
    @Test
    void squareBracketsOuterStartAndEndSkipTheParentheses() {
        RecognizedText squareBracketText = new RecognizedText(List.of(new TextContainer(List.of(
                List.of(TextHintTest.word("a[b(c)d]e", new Rectangle(0, 0, 90, 20)))))));
        assertEquals(new Point(15, 10),
                squareBracketText.outerStartCenter(SQUARE_BRACKETS, new Point(45, 10), 1));
        assertEquals(new Point(75, 10),
                squareBracketText.outerEndCenter(SQUARE_BRACKETS, new Point(45, 10), 1));
    }

}
