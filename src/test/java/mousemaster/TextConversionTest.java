package mousemaster;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The expected texts are those of vim 9.2 after g~, g? and Ctrl+A on the same texts. 007 is no
 * octal number, as with the nrformats of defaults.vim.
 */
class TextConversionTest {

    @Test
    void theCaseConversionsChangeEachLetter() {
        assertEquals("tHE Été 42", TextConversion.TOGGLE_CASE.convert("The éTÉ 42", 1));
        assertEquals("THE ÉTÉ 42", TextConversion.UPPERCASE.convert("The éTÉ 42", 1));
        assertEquals("the été 42", TextConversion.LOWERCASE.convert("The éTÉ 42", 1));
    }

    /**
     * Letter by letter: the paste replaces exactly the copied text. vim gives ẞ for ß, which has
     * no one-letter capital in Java: it stays.
     */
    @Test
    void aCaseConversionKeepsTheLengthOfTheText() {
        assertEquals("STRAßE ß", TextConversion.UPPERCASE.convert("straße ß", 1));
        assertEquals("istanbul", TextConversion.LOWERCASE.convert("İSTANBUL", 1));
    }

    @Test
    void rot13MovesEachLatinLetter13LettersFurther() {
        assertEquals("Gur dhvpx oebja sbk, é",
                TextConversion.ROT13.convert("The quick brown fox, é", 1));
    }

    @Test
    void aNumberConversionChangesTheFirstNumberByTheMultiplier() {
        assertEquals("x 43 7", TextConversion.INCREMENT_NUMBER.convert("x 42 7", 1));
        assertEquals("x 45", TextConversion.INCREMENT_NUMBER.convert("x 42", 3));
        assertEquals("-1", TextConversion.DECREMENT_NUMBER.convert("0", 1));
        assertEquals("-41", TextConversion.INCREMENT_NUMBER.convert("-42", 1));
        assertEquals("008", TextConversion.INCREMENT_NUMBER.convert("007", 1));
        assertNull(TextConversion.INCREMENT_NUMBER.convert("no number", 1));
    }

    /** As Ctrl+A in a visual mode of vim. The line breaks of the copy of an app stay. */
    @Test
    void aNumberConversionChangesTheFirstNumberOfEachLine() {
        assertEquals("a 2 b 2\nno number\r\nc 4",
                TextConversion.INCREMENT_NUMBER.convert("a 1 b 2\nno number\r\nc 3", 1));
        assertNull(TextConversion.INCREMENT_NUMBER.convert("no\nnumber", 1));
    }

    @Test
    void aNumberPastTheLargestLongChangesAsInVim() {
        assertEquals("x 9223372036854775808 y",
                TextConversion.INCREMENT_NUMBER.convert("x 9223372036854775807 y", 1));
        assertEquals("x -18446744073709551615 y",
                TextConversion.INCREMENT_NUMBER.convert("x 18446744073709551615 y", 1));
        assertEquals("x 18446744073709551615 y",
                TextConversion.INCREMENT_NUMBER.convert("x 99999999999999999999 y", 1));
        assertEquals("x -9223372036854775809 y",
                TextConversion.DECREMENT_NUMBER.convert("x -9223372036854775808 y", 1));
        assertEquals("0x0000000000000000",
                TextConversion.INCREMENT_NUMBER.convert("0xffffffffffffffff", 1));
        assertEquals("0x0ffffffffffffffff",
                TextConversion.INCREMENT_NUMBER.convert("0x10000000000000000", 1));
    }

    @Test
    void aHexadecimalOrBinaryNumberKeepsItsDigitCountAndCase() {
        assertEquals("0x20", TextConversion.INCREMENT_NUMBER.convert("0x1f", 1));
        assertEquals("0x100", TextConversion.INCREMENT_NUMBER.convert("0xFF", 1));
        assertEquals("0x1c", TextConversion.DECREMENT_NUMBER.convert("0x1f", 3));
        assertEquals("0b110", TextConversion.INCREMENT_NUMBER.convert("0b101", 1));
        assertEquals("k 0xb0 m", TextConversion.INCREMENT_NUMBER.convert("k 0xAf m", 1));
        assertEquals("x -0x11 y", TextConversion.INCREMENT_NUMBER.convert("x -0x10 y", 1));
    }

}
