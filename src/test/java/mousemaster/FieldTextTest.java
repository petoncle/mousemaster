package mousemaster;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FieldTextTest {

    @Test
    void aWriteReplacesTheRange() {
        assertEquals(new FieldText("bar baz", 3, 3), new FieldText("foo baz", 3, 0).write("bar"));
    }

    @Test
    void aDeleteWithARangeRemovesTheRangeOnly() {
        assertEquals(new FieldText("foo z", 4, 4),
                new FieldText("foo baz", 6, 4).deleteTo(FieldPlace.START));
    }

    @Test
    void aCharacterIsALetterWithItsCombiningMarks() {
        String text = "cafe" + (char) 0x301;
        assertEquals(new FieldText("caf", 3, 3),
                new FieldText(text, text.length(), text.length())
                        .deleteTo(FieldPlace.CHARACTER_LEFT));
    }

    /** A word is a sequence of letters and digits: the punctuation between words is skipped. */
    @Test
    void aWordMoveGoesToTheNearestWordStartOrWordEnd() {
        FieldText text = new FieldText("foo(bar) baz", 8, 8);
        assertEquals(4, text.moveCaretTo(FieldPlace.WORD_LEFT, false).caretIndex());
        assertEquals(12, text.moveCaretTo(FieldPlace.WORD_RIGHT, false).caretIndex());
    }

    @Test
    void aMoveByACharacterFromARangeThatDoesNotStayGoesToTheEndOfTheRange() {
        FieldText text = new FieldText("foo bar", 6, 4);
        assertEquals(new FieldText("foo bar", 4, 4),
                text.moveCaretTo(FieldPlace.CHARACTER_LEFT, false));
        assertEquals(new FieldText("foo bar", 6, 6),
                text.moveCaretTo(FieldPlace.CHARACTER_RIGHT, false));
    }

    @Test
    void aMoveWithTheRangeEnabledKeepsTheOtherEndOfTheRange() {
        assertEquals(new FieldText("foo bar", 0, 4),
                new FieldText("foo bar", 6, 4).moveCaretTo(FieldPlace.START, true));
    }
}
