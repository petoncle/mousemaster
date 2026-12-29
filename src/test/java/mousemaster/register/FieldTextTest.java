package mousemaster.register;

import mousemaster.ocr.RecognizedText.TextObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FieldTextTest {

    @Test
    void aWriteReplacesTheRange() {
        assertEquals(new FieldText("bar baz", 3, 3), new FieldText("foo baz", 3, 0).write("bar"));
    }

    @Test
    void aCompletionLeavesOutTheStartThatTheWordBeforeTheCaretHas() {
        assertEquals(new FieldText("a.foobar", 8, 8),
                new FieldText("a.fo", 4, 4).complete("foobar"));
    }

    @Test
    void aCompletionWritesAllOfATextThatDoesNotStartWithTheWordBeforeTheCaret() {
        assertEquals(new FieldText("xfoobar", 7, 7), new FieldText("x", 1, 1).complete("foobar"));
    }

    @Test
    void aCompletionReplacesTheRangeAndLooksAtTheWordBeforeIt() {
        assertEquals(new FieldText("foobar", 6, 6), new FieldText("fo.Y", 4, 2).complete("foobar"));
    }

    @Test
    void aDeleteWithARangeRemovesTheRangeOnly() {
        assertEquals(new FieldText("foo z", 4, 4), new FieldText("foo baz", 6, 4).deleteTo(0));
    }

    @Test
    void aCharacterIsALetterWithItsCombiningMarks() {
        String text = "cafe" + (char) 0x301;
        FieldText fieldText = new FieldText(text, text.length(), text.length());
        assertEquals(new FieldText("caf", 3, 3),
                fieldText.deleteTo(fieldText.previousObjectStartIndex(TextObject.CHARACTER, 1)));
    }

    @Test
    void aWordIsLettersAndDigitsOrOtherCharactersThatAreNotBlanks() {
        FieldText text = new FieldText("foo-bar baz", 7, 7);
        assertEquals(4, text.previousObjectStartIndex(TextObject.WORD, 1));
        assertEquals(3, new FieldText("foo-bar baz", 4, 4).previousObjectStartIndex(
                TextObject.WORD, 1));
        assertEquals(0, text.previousObjectStartIndex(TextObject.LONG_WORD, 1));
    }

    @Test
    void aStartIsBeforeTheFirstCharacterOfAnObjectAndAnEndAfterItsLastCharacter() {
        FieldText text = new FieldText("foo bar baz", 7, 7);
        assertEquals(8, text.nextObjectStartIndex(TextObject.WORD, 1));
        assertEquals(11, text.nextObjectEndIndex(TextObject.WORD, 1));
        assertEquals(4, text.previousObjectStartIndex(TextObject.WORD, 1));
        assertEquals(3, text.previousObjectEndIndex(TextObject.WORD, 1));
    }

    @Test
    void withNoStartOrEndOnThatSideTheCaretGoesToTheEndOrTheStartOfTheText() {
        assertEquals(5, new FieldText(" foo ", 3, 3).nextObjectStartIndex(TextObject.WORD, 1));
        assertEquals(5, new FieldText(" foo ", 4, 4).nextObjectEndIndex(TextObject.WORD, 1));
        assertEquals(0, new FieldText(" foo ", 1, 1).previousObjectStartIndex(TextObject.WORD, 1));
        assertEquals(0, new FieldText(" foo ", 3, 3).previousObjectEndIndex(TextObject.WORD, 1));
    }

    @Test
    void theObjectAtTheCaretIsTheObjectAfterItOrElseTheObjectBeforeIt() {
        FieldText betweenTwoWords = new FieldText("foo-bar", 3, 3);
        assertEquals(3, betweenTwoWords.objectStartIndex(TextObject.WORD, 1));
        assertEquals(4, betweenTwoWords.objectEndIndex(TextObject.WORD, 1));
        FieldText beforeABlank = new FieldText("foo bar", 3, 3);
        assertEquals(0, beforeABlank.objectStartIndex(TextObject.WORD, 1));
    }

    @Test
    void aSentenceEndsWithALongWordThatEndsWithAPeriodOrAQuestionMark() {
        String text = "Hi there. How (are) you? Fine";
        assertEquals(0, new FieldText(text, 5, 5).objectStartIndex(TextObject.SENTENCE, 1));
        assertEquals(9, new FieldText(text, 0, 0).nextObjectEndIndex(TextObject.SENTENCE, 1));
        assertEquals(24, new FieldText(text, 10, 10).nextObjectEndIndex(TextObject.SENTENCE, 1));
        assertEquals(10, new FieldText(text, 24, 24).previousObjectStartIndex(
                TextObject.SENTENCE, 1));
    }

    @Test
    void theLineIsAllTheTextWithItsBlanks() {
        FieldText text = new FieldText(" foo ", 2, 2);
        assertEquals(0, text.objectStartIndex(TextObject.LINE, 1));
        assertEquals(5, text.objectEndIndex(TextObject.LINE, 1));
    }

    @Test
    void aMoveByACharacterFromARangeThatDoesNotStayGoesToTheEndOfTheRange() {
        FieldText text = new FieldText("foo bar", 6, 4);
        assertEquals(new FieldText("foo bar", 4, 4), text.moveCaretTo(
                text.previousObjectStartIndex(TextObject.CHARACTER, 1), TextObject.CHARACTER,
                false));
        assertEquals(new FieldText("foo bar", 6, 6), text.moveCaretTo(
                text.nextObjectStartIndex(TextObject.CHARACTER, 1), TextObject.CHARACTER, false));
        FieldText fromTheStart = new FieldText("foo bar", 0, 4);
        assertEquals(new FieldText("foo bar", 0, 0), fromTheStart.moveCaretTo(
                fromTheStart.previousObjectStartIndex(TextObject.CHARACTER, 1),
                TextObject.CHARACTER, false));
    }

    @Test
    void aMultiplierNGoesToTheNthPointAndElseToTheEndOrTheStartOfTheText() {
        FieldText atTheStart = new FieldText("foo bar baz", 0, 0);
        assertEquals(8, atTheStart.nextObjectStartIndex(TextObject.WORD, 2));
        assertEquals(11, atTheStart.nextObjectStartIndex(TextObject.WORD, 3));
        assertEquals(7, atTheStart.nextObjectEndIndex(TextObject.WORD, 2));
        FieldText atTheEnd = new FieldText("foo bar baz", 11, 11);
        assertEquals(4, atTheEnd.previousObjectStartIndex(TextObject.WORD, 2));
        assertEquals(3, atTheEnd.previousObjectEndIndex(TextObject.WORD, 2));
        assertEquals(0, atTheEnd.previousObjectEndIndex(TextObject.WORD, 3));
    }

    @Test
    void aMultiplierNGoesToTheNthObjectWhereTheObjectAtTheCaretIsTheFirst() {
        FieldText text = new FieldText("foo bar baz", 1, 1);
        assertEquals(4, text.objectStartIndex(TextObject.WORD, 2));
        assertEquals(7, text.objectEndIndex(TextObject.WORD, 2));
        assertEquals(11, text.objectEndIndex(TextObject.WORD, 9));
    }

    @Test
    void aMoveByAWordFromARangeThatDoesNotStayGoesFromTheCaret() {
        FieldText text = new FieldText("foo bar baz", 9, 2);
        assertEquals(new FieldText("foo bar baz", 8, 8), text.moveCaretTo(
                text.previousObjectStartIndex(TextObject.WORD, 1), TextObject.WORD, false));
    }

    @Test
    void aMoveWithTheRangeEnabledKeepsTheOtherEndOfTheRange() {
        assertEquals(new FieldText("foo bar", 0, 4),
                new FieldText("foo bar", 6, 4).moveCaretTo(0, TextObject.LINE, true));
    }
}
