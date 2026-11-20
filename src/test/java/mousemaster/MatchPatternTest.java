package mousemaster;

import mousemaster.MatchPattern.Match;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MatchPatternTest {

    private static final String eAcute = String.valueOf((char) 0xE9);
    private static final String capitalEAcute = String.valueOf((char) 0xC9);
    private static final String combiningAcute = String.valueOf((char) 0x301);

    private static List<String> matchedTexts(String text, String pattern, MatchCase matchCase) {
        return new MatchPattern(pattern, matchCase).matches(text).stream()
                                                     .map(match -> text.substring(match.startIndex(),
                                                             match.endIndex()))
                                                     .toList();
    }

    @Test
    void aLowercaseLetterWithoutADiacriticMatchesEachFormOfTheLetter() {
        String text = "e E " + eAcute + " " + capitalEAcute + " e" + combiningAcute + " f";
        assertEquals(List.of("e", "E", eAcute, capitalEAcute, "e" + combiningAcute),
                matchedTexts(text, "e", MatchCase.LETTER));
    }

    @Test
    void anUppercaseLetterOrALetterWithADiacriticMatchesOnlyThatLetter() {
        String text = "e E " + eAcute + " " + capitalEAcute + " E" + combiningAcute;
        assertEquals(List.of(capitalEAcute, "E" + combiningAcute),
                matchedTexts(text, capitalEAcute, MatchCase.LETTER));
        assertEquals(List.of("E"), matchedTexts(text, "E", MatchCase.LETTER));
        assertEquals(List.of(eAcute), matchedTexts(text, eAcute, MatchCase.LETTER));
    }

    @Test
    void exactMatchesTheSameCharacterOnlyAndIgnoreMatchesItInEachCase() {
        String text = "e E " + eAcute + " " + capitalEAcute;
        assertEquals(List.of("e"), matchedTexts(text, "e", MatchCase.EXACT));
        assertEquals(List.of("e", "E"), matchedTexts(text, "e", MatchCase.IGNORE));
        assertEquals(List.of(eAcute, capitalEAcute),
                matchedTexts(text, capitalEAcute, MatchCase.IGNORE));
    }

    /** As in vim, a match starts after the end of the match before it. */
    @Test
    void aLetterWithItsCombiningMarkIsOneCharacterAndMatchesDoNotOverlap() {
        assertEquals(List.of(new Match(0, 2)),
                new MatchPattern("aa", MatchCase.LETTER).matches("aaa"));
        assertEquals(List.of(new Match(2, 5)),
                new MatchPattern(eAcute + "b", MatchCase.LETTER).matches(
                        "a e" + combiningAcute + "b"));
        assertEquals(List.of(), new MatchPattern("", MatchCase.LETTER).matches("abc"));
        assertEquals(List.of(), new MatchPattern("abc", MatchCase.LETTER).matches("ab"));
    }

    @Test
    void eachMatchCaseHasItsName() {
        assertEquals(MatchCase.LETTER, MatchCase.fromString("letter"));
        assertEquals(MatchCase.EXACT, MatchCase.fromString("exact"));
        assertEquals(MatchCase.IGNORE, MatchCase.fromString("ignore"));
    }

}
