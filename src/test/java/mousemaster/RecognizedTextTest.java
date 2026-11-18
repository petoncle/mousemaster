package mousemaster;

import mousemaster.platform.TextRecognizer.Word;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The expected places come from vim 9.2 on the same text: foo.bar(baz) qux, then next line.
 */
class RecognizedTextTest {

    private final RecognizedText recognizedText = new RecognizedText(List.of(new TextContainer(
            List.of(List.of(new Word("foo.bar(baz)", new Rectangle(0, 0, 120, 20)),
                            new Word("qux", new Rectangle(130, 0, 30, 20))),
                    List.of(new Word("next", new Rectangle(0, 30, 40, 20)),
                            new Word("line", new Rectangle(50, 30, 40, 20)))))));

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
                places(recognizedText::nextWordStartCenter, vimPlace(1, 1), 7));
    }

    @Test
    void eGoesToTheEndOfTheWord() {
        assertEquals(List.of(vimPlace(1, 3), vimPlace(1, 4), vimPlace(1, 7)),
                places(recognizedText::nextWordEndCenter, vimPlace(1, 1), 3));
        assertNull(recognizedText.nextWordEndCenter(vimPlace(2, 9)));
    }

    @Test
    void bGoesToTheStartOfThePreviousWordAndToThePreviousLine() {
        assertEquals(vimPlace(1, 9), recognizedText.previousWordStartCenter(vimPlace(1, 12)));
        assertEquals(vimPlace(1, 14), recognizedText.previousWordStartCenter(vimPlace(2, 1)));
    }

    @Test
    void spaceAndBackspaceGoToTheNextAndThePreviousCharacterAcrossLines() {
        assertEquals(vimPlace(1, 2), recognizedText.nextCharacterCenter(vimPlace(1, 1)));
        assertEquals(vimPlace(2, 1), recognizedText.nextCharacterCenter(vimPlace(1, 16)));
        assertEquals(vimPlace(1, 16), recognizedText.previousCharacterCenter(vimPlace(2, 1)));
    }

    @Test
    void geGoesToTheEndOfThePreviousWordAndToThePreviousLine() {
        assertEquals(List.of(vimPlace(1, 4), vimPlace(1, 3)),
                places(recognizedText::previousWordEndCenter, vimPlace(1, 7), 2));
        assertEquals(vimPlace(1, 4), recognizedText.previousWordEndCenter(vimPlace(1, 5)));
        assertEquals(vimPlace(1, 12), recognizedText.previousWordEndCenter(vimPlace(1, 14)));
        assertEquals(vimPlace(1, 16), recognizedText.previousWordEndCenter(vimPlace(2, 1)));
        assertNull(recognizedText.previousWordEndCenter(vimPlace(1, 1)));
    }

    @Test
    void wOnTheLastWordGoesToItsLastCharacter() {
        assertEquals(vimPlace(2, 9), recognizedText.nextWordStartCenter(vimPlace(2, 6)));
        assertNull(recognizedText.nextWordStartCenter(vimPlace(2, 9)));
    }

    @Test
    void geOnTheFirstWordGoesToItsFirstCharacter() {
        assertEquals(vimPlace(1, 1), recognizedText.previousWordEndCenter(vimPlace(1, 3)));
    }

    @Test
    void zeroAndDollarGoToTheStartAndTheEndOfTheLine() {
        assertEquals(vimPlace(1, 1), recognizedText.lineStartCenter(vimPlace(1, 15)));
        assertEquals(vimPlace(1, 16), recognizedText.lineEndCenter(vimPlace(1, 4)));
    }

}
