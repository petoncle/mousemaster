package mousemaster.register;

import mousemaster.pattern.MatchCase;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The expected texts are those of vim 9.2 after g~, g? and Ctrl+A on the same texts. 007 is no
 * octal number, as with the nrformats of defaults.vim.
 */
class TextConversionTest {

    private static final Indent tab = new Indent(IndentCharacter.TAB, 1);

    @Test
    void theCaseConversionsChangeEachLetter() {
        assertEquals("tHE Été 42", TextConversion.TOGGLE_CASE.convert("The éTÉ 42", 1, tab));
        assertEquals("THE ÉTÉ 42", TextConversion.UPPERCASE.convert("The éTÉ 42", 1, tab));
        assertEquals("the été 42", TextConversion.LOWERCASE.convert("The éTÉ 42", 1, tab));
    }

    /**
     * Letter by letter: the paste replaces exactly the copied text. vim gives ẞ for ß, which has
     * no one-letter capital in Java: it stays.
     */
    @Test
    void aCaseConversionKeepsTheLengthOfTheText() {
        assertEquals("STRAßE ß", TextConversion.UPPERCASE.convert("straße ß", 1, tab));
        assertEquals("istanbul", TextConversion.LOWERCASE.convert("İSTANBUL", 1, tab));
    }

    @Test
    void rot13MovesEachLatinLetter13LettersFurther() {
        assertEquals("Gur dhvpx oebja sbk, é",
                TextConversion.ROT13.convert("The quick brown fox, é", 1, tab));
    }

    @Test
    void aNumberConversionChangesTheFirstNumberByTheMultiplier() {
        assertEquals("x 43 7", TextConversion.INCREMENT_NUMBER.convert("x 42 7", 1, tab));
        assertEquals("x 45", TextConversion.INCREMENT_NUMBER.convert("x 42", 3, tab));
        assertEquals("-1", TextConversion.DECREMENT_NUMBER.convert("0", 1, tab));
        assertEquals("-41", TextConversion.INCREMENT_NUMBER.convert("-42", 1, tab));
        assertEquals("008", TextConversion.INCREMENT_NUMBER.convert("007", 1, tab));
        assertNull(TextConversion.INCREMENT_NUMBER.convert("no number", 1, tab));
    }

    /** As ]p in vim: an empty line stays empty. */
    @Test
    void theLinesMoveSoThatTheFirstOneHasTheIndentOfTheText() {
        assertEquals("\taa\n\t  bb\n\n\tcc\n", TextConversion.linesWithIndentOf(
                "        target here\n", "  aa\n    bb\n\n  cc\n", IndentCharacter.TAB));
        assertEquals("aa\n  bb", TextConversion.linesWithIndentOf(
                "x", "    aa\n      bb", IndentCharacter.SPACE));
    }

    /** As :retab and :retab! in vim, with and without expandtab. */
    @Test
    void retabWritesTheBlanksAgainAsVimRetabs() {
        String text = "    \tfour\n        eight\nabcdefg x\nmid  \t gap\n";
        Indent spaces = new Indent(IndentCharacter.SPACE, 4);
        assertEquals("\tfour\n        eight\nabcdefg x\nmid\t gap\n",
                TextConversion.RETAB.convert(text, 1, tab));
        assertEquals("\tfour\n\teight\nabcdefg x\nmid\t gap\n",
                TextConversion.RETAB_ALL_BLANKS.convert(text, 1, tab));
        assertEquals("        four\n        eight\nabcdefg x\nmid      gap\n",
                TextConversion.RETAB.convert(text, 1, spaces));
    }

    @Test
    void endWithLineBreakAddsOnlyAMissingLineBreak() {
        assertEquals("aa\nbb\n", TextConversion.END_WITH_LINE_BREAK.convert("aa\nbb", 1, tab));
        assertEquals("aa\n", TextConversion.END_WITH_LINE_BREAK.convert("aa\n", 1, tab));
        assertEquals("aa\r\nbb\r\n",
                TextConversion.END_WITH_LINE_BREAK.convert("aa\r\nbb", 1, tab));
        assertEquals("\n", TextConversion.END_WITH_LINE_BREAK.convert("", 1, tab));
    }

    /** As :sort in vim, with its flags. */
    @Test
    void sortedLinesSortAsVimSorts() {
        String text = "b10\na2\nB3\nnone\na2\nc-5\nb10x\n\nA2\n";
        assertEquals("\nA2\nB3\na2\na2\nb10\nb10x\nc-5\nnone\n", TextConversion.sortedLines(
                text, new Sort(SortKey.TEXT, MatchCase.EXACT, false, SortOrder.ASCENDING)));
        assertEquals("none\nc-5\nb10x\nb10\na2\na2\nB3\nA2\n\n", TextConversion.sortedLines(
                text, new Sort(SortKey.TEXT, MatchCase.EXACT, false, SortOrder.DESCENDING)));
        assertEquals("\na2\na2\nA2\nb10\nb10x\nB3\nc-5\nnone\n", TextConversion.sortedLines(
                text, new Sort(SortKey.TEXT, MatchCase.IGNORE, false, SortOrder.ASCENDING)));
        assertEquals("none\n\nc-5\na2\na2\nA2\nB3\nb10\nb10x\n", TextConversion.sortedLines(
                text, new Sort(SortKey.NUMBER, MatchCase.EXACT, false, SortOrder.ASCENDING)));
        assertEquals("none\n\nc-5\na2\nA2\nB3\nb10\nb10x\n", TextConversion.sortedLines(
                text, new Sort(SortKey.NUMBER, MatchCase.EXACT, true, SortOrder.ASCENDING)));
        assertEquals("\na2\nb10\nb10x\nB3\nc-5\nnone\n", TextConversion.sortedLines(
                text, new Sort(SortKey.TEXT, MatchCase.IGNORE, true, SortOrder.ASCENDING)));
    }

    /** As gq in vim with textwidth=20. */
    @Test
    void formattedLinesJoinAndBreakTheLinesOfEachParagraph() {
        assertEquals("aa bb cc dd ee ff gg\nhh ii short\n\n  ind one two three\nfour five\n" +
                     "xxxxxxxxxxxxxxxxxxxxxxxx\nyy\n",
                TextConversion.formattedLines("aa bb cc dd ee ff gg hh ii\nshort\n\n" +
                                              "  ind one two three four five\n" +
                                              "xxxxxxxxxxxxxxxxxxxxxxxx yy\n", 20));
        assertEquals("aa bb\r\n\r\ncc\r\n",
                TextConversion.formattedLines("aa\r\nbb\r\n\r\ncc\r\n", 20));
    }

    /** As g Ctrl+A in a visual mode of vim: a line with no number takes no step. */
    @Test
    void aNumberSequenceAddsTheMultiplierOnceMoreOnEachLineWithANumber() {
        assertEquals("a 1\na 2\nnone\na 3",
                TextConversion.INCREMENT_NUMBER_SEQUENCE.convert("a 0\na 0\nnone\na 0", 1, tab));
        assertEquals("a 3\na 6",
                TextConversion.INCREMENT_NUMBER_SEQUENCE.convert("a 0\na 0", 3, tab));
        assertEquals("a -1\na -2",
                TextConversion.DECREMENT_NUMBER_SEQUENCE.convert("a 0\na 0", 1, tab));
    }

    /** As Ctrl+A in a visual mode of vim. The line breaks of the copy of an app stay. */
    @Test
    void aNumberConversionChangesTheFirstNumberOfEachLine() {
        assertEquals("a 2 b 2\nno number\r\nc 4",
                TextConversion.INCREMENT_NUMBER.convert("a 1 b 2\nno number\r\nc 3", 1, tab));
        assertNull(TextConversion.INCREMENT_NUMBER.convert("no\nnumber", 1, tab));
    }

    @Test
    void aNumberPastTheLargestLongChangesAsInVim() {
        assertEquals("x 9223372036854775808 y",
                TextConversion.INCREMENT_NUMBER.convert("x 9223372036854775807 y", 1, tab));
        assertEquals("x -18446744073709551615 y",
                TextConversion.INCREMENT_NUMBER.convert("x 18446744073709551615 y", 1, tab));
        assertEquals("x 18446744073709551615 y",
                TextConversion.INCREMENT_NUMBER.convert("x 99999999999999999999 y", 1, tab));
        assertEquals("x -9223372036854775809 y",
                TextConversion.DECREMENT_NUMBER.convert("x -9223372036854775808 y", 1, tab));
        assertEquals("0x0000000000000000",
                TextConversion.INCREMENT_NUMBER.convert("0xffffffffffffffff", 1, tab));
        assertEquals("0x0ffffffffffffffff",
                TextConversion.INCREMENT_NUMBER.convert("0x10000000000000000", 1, tab));
    }

    @Test
    void aHexadecimalOrBinaryNumberKeepsItsDigitCountAndCase() {
        assertEquals("0x20", TextConversion.INCREMENT_NUMBER.convert("0x1f", 1, tab));
        assertEquals("0x100", TextConversion.INCREMENT_NUMBER.convert("0xFF", 1, tab));
        assertEquals("0x1c", TextConversion.DECREMENT_NUMBER.convert("0x1f", 3, tab));
        assertEquals("0b110", TextConversion.INCREMENT_NUMBER.convert("0b101", 1, tab));
        assertEquals("k 0xb0 m", TextConversion.INCREMENT_NUMBER.convert("k 0xAf m", 1, tab));
        assertEquals("x -0x11 y", TextConversion.INCREMENT_NUMBER.convert("x -0x10 y", 1, tab));
    }

    /** As vim with nojoinspaces: one space after a period. */
    @Test
    void joinRemovesTheIndentOfEachLineAndPutsOneSpaceBetweenTwoLines() {
        assertEquals("one two three.\n",
                TextConversion.JOIN.convert("one\n    two\nthree.\n", 1, tab));
        assertEquals("three. (four)", TextConversion.JOIN.convert("three.\n(four)", 1, tab));
    }

    @Test
    void joinPutsNoSpaceBeforeAParenthesisAfterABlankOrForABlankLine() {
        assertEquals("f(x)", TextConversion.JOIN.convert("f(x\n)", 1, tab));
        assertEquals("five  six", TextConversion.JOIN.convert("five  \nsix", 1, tab));
        assertEquals("a\tb", TextConversion.JOIN.convert("a\t\nb", 1, tab));
        assertEquals("six", TextConversion.JOIN.convert("six\n  ", 1, tab));
    }

    @Test
    void joinPutsASpaceAfterAnEmptyLineIfTheTextBeforeIsNotEmpty() {
        assertEquals("five   six", TextConversion.JOIN.convert("five  \n\nsix", 1, tab));
        assertEquals("six seven", TextConversion.JOIN.convert("\nsix\n  \nseven", 1, tab));
    }

    @Test
    void joinWithoutSpaceKeepsTheBlanksOfEachLine() {
        assertEquals("one    twothree.\n",
                TextConversion.JOIN_WITHOUT_SPACE.convert("one\n    two\nthree.\n", 1, tab));
    }

    @Test
    void aJoinKeepsTheLineBreakAtTheEndOfTheTextAndFailsOnOneLine() {
        assertEquals("a b\r\n", TextConversion.JOIN.convert("a\r\nb\r\n", 1, tab));
        assertNull(TextConversion.JOIN.convert("a\n", 1, tab));
        assertNull(TextConversion.JOIN_WITHOUT_SPACE.convert("a", 1, tab));
    }

    /** vim 9.2 with no configuration: shiftwidth=8 and tabstop=8, with tabs. */
    @Test
    void indentAddsOneTabToEachLineThatIsNotEmpty() {
        String text = "a\n  \n\n    b\n\tc\n  \td\n";
        assertEquals("\ta\n\t  \n\n\t    b\n\t\tc\n\t\td\n",
                TextConversion.INDENT.convert(text, 1, tab));
        assertEquals("\t\t\ta\n\t\t\t  \n\n\t\t\t    b\n\t\t\t\tc\n\t\t\t\td\n",
                TextConversion.INDENT.convert(text, 3, tab));
        assertEquals("a\n\n\nb\nc\nd\n", TextConversion.UNINDENT.convert(text, 1, tab));
    }

    /** vim 9.2 with shiftwidth=4 and expandtab. */
    @Test
    void anIndentOfSpacesRebuildsEachIndentWithSpaces() {
        String text = "a\r\n  \r\n\r\n    b\r\n\tc\r\n  \td";
        Indent fourSpaces = new Indent(IndentCharacter.SPACE, 4);
        assertEquals("    a\r\n      \r\n\r\n        b\r\n            c\r\n            d",
                TextConversion.INDENT.convert(text, 1, fourSpaces));
        assertEquals("a\r\n\r\n\r\nb\r\n    c\r\n    d",
                TextConversion.UNINDENT.convert(text, 1, fourSpaces));
    }

}
