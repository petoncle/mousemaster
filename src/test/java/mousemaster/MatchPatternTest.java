package mousemaster;

import mousemaster.MatchPattern.Match;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

class MatchPatternTest {

    private static final String eAcute = String.valueOf((char) 0xE9);
    private static final String capitalEAcute = String.valueOf((char) 0xC9);
    private static final String combiningAcute = String.valueOf((char) 0x301);
    private static final String eCircumflex = String.valueOf((char) 0xEA);
    private static final String combiningCircumflex = String.valueOf((char) 0x302);

    private static List<String> matchedTexts(String text, MatchPattern matchPattern) {
        return matchPattern.matches(text).stream()
                           .map(match -> text.substring(match.startIndex(), match.endIndex()))
                           .toList();
    }

    private static MatchPattern literal(String pattern, MatchCase matchCase) {
        return new MatchPattern(pattern, matchCase, MatchSyntax.LITERAL);
    }
    private static MatchPattern regularExpression(String pattern, MatchCase matchCase) {
        return new MatchPattern(pattern, matchCase, MatchSyntax.REGULAR_EXPRESSION);
    }

    @Test
    void withLetterAPatternOfEachSyntaxIgnoresTheCaseOnlyWithoutAnUppercaseLetter() {
        String text = "Ab ab " + eAcute + " " + capitalEAcute;
        for (MatchSyntax matchSyntax : MatchSyntax.values()) {
            assertEquals(List.of("Ab", "ab"), matchedTexts(text,
                    new MatchPattern("ab", MatchCase.LETTER, matchSyntax)), matchSyntax.name());
            assertEquals(List.of("Ab"), matchedTexts(text,
                    new MatchPattern("Ab", MatchCase.LETTER, matchSyntax)), matchSyntax.name());
            assertEquals(List.of(eAcute, capitalEAcute), matchedTexts(text,
                    new MatchPattern(eAcute, MatchCase.LETTER, matchSyntax)), matchSyntax.name());
            assertEquals(List.of(capitalEAcute), matchedTexts(text,
                    new MatchPattern(capitalEAcute, MatchCase.LETTER, matchSyntax)),
                    matchSyntax.name());
        }
    }

    @Test
    void aLetterAfterABackslashIsAnUppercaseLetterOnlyInALiteralText() {
        assertEquals(List.of("xB", "xb"),
                matchedTexts("xB xb", regularExpression("\\Sb", MatchCase.LETTER)));
        assertEquals(List.of("\\Sb"),
                matchedTexts("\\Sb \\sb", literal("\\Sb", MatchCase.LETTER)));
    }

    @Test
    void withLetterAPatternOfEachSyntaxWithoutADiacriticIgnoresTheDiacritics() {
        String fete = "f" + eCircumflex + "te";
        String capitalFete = "F" + eCircumflex + "te";
        String decomposedFete = "fe" + combiningCircumflex + "te";
        String text = fete + " " + capitalFete + " FETE " + decomposedFete;
        for (MatchSyntax matchSyntax : MatchSyntax.values()) {
            assertEquals(List.of(fete, capitalFete, "FETE", decomposedFete), matchedTexts(text,
                    new MatchPattern("fete", MatchCase.LETTER, matchSyntax)), matchSyntax.name());
            assertEquals(List.of(fete, capitalFete, decomposedFete), matchedTexts(text,
                    new MatchPattern(fete, MatchCase.LETTER, matchSyntax)), matchSyntax.name());
            assertEquals(List.of(capitalFete), matchedTexts(text,
                    new MatchPattern(capitalFete, MatchCase.LETTER, matchSyntax)),
                    matchSyntax.name());
            assertEquals(List.of(), matchedTexts(text,
                    new MatchPattern("Fete", MatchCase.LETTER, matchSyntax)), matchSyntax.name());
        }
    }

    @Test
    void exactMatchesTheSameCharacterOnlyAndIgnoreMatchesItInEachCase() {
        String text = "e E " + eAcute + " " + capitalEAcute + " e" + combiningAcute;
        assertEquals(List.of("e"), matchedTexts(text, literal("e", MatchCase.EXACT)));
        assertEquals(List.of("e", "E"), matchedTexts(text, literal("e", MatchCase.IGNORE)));
        assertEquals(List.of(eAcute, capitalEAcute, "e" + combiningAcute),
                matchedTexts(text, literal(capitalEAcute, MatchCase.IGNORE)));
    }

    @Test
    void aLetterWithItsCombiningMarkIsOneCharacterAndMatchesDoNotOverlap() {
        assertEquals(List.of(new Match(0, 2)), literal("aa", MatchCase.LETTER).matches("aaa"));
        assertEquals(List.of(new Match(2, 5)), literal(eAcute + "b", MatchCase.LETTER)
                .matches("a e" + combiningAcute + "b"));
        assertEquals(List.of(new Match(2, 4)), literal("e" + combiningAcute + "b", MatchCase.LETTER)
                .matches("a " + eAcute + "b"));
        assertEquals(List.of(), literal("abc", MatchCase.LETTER).matches("ab"));
    }
    @Test
    void eachMatchCaseHasItsName() {
        assertEquals(MatchCase.LETTER, MatchCase.fromString("letter"));
        assertEquals(MatchCase.EXACT, MatchCase.fromString("exact"));
        assertEquals(MatchCase.IGNORE, MatchCase.fromString("ignore"));
    }

    /** As in vim, a match starts after the end of the match before it, and the end of a line is a
     *  match only before the other matches of its line: x* matches before b, not after it. */
    @Test
    void matchesOfARegularExpressionDoNotOverlap() {
        assertEquals(List.of("12", "34"),
                matchedTexts("12 34", regularExpression("\\d+", MatchCase.EXACT)));
        assertEquals(List.of(new Match(0, 0), new Match(1, 1), new Match(3, 3), new Match(4, 4),
                new Match(5, 5)), regularExpression("x*", MatchCase.EXACT).matches("ab\n\ncd"));
    }

    @Test
    void caretAndDollarOfARegularExpressionMatchAtEachLine() {
        assertEquals(List.of("ab", "cd"),
                matchedTexts("ab\ncd", regularExpression("^\\w+$", MatchCase.EXACT)));
    }

    /** A pattern is invalid while it is typed. */
    @Test
    void anInvalidRegularExpressionMatchesNothing() {
        assertEquals(List.of(), regularExpression("a(", MatchCase.EXACT).matches("a("));
    }

    /** Without its stop, the match of (.*a){12}b on 40 a would run for hours. */
    @Test
    void aPatternMatchThatTakesTooLongStopsWithNoMatch() {
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> assertEquals(List.of(),
                regularExpression("(.*a){12}b", MatchCase.EXACT).matches("a".repeat(40))));
    }

    @Test
    void eachMatchSyntaxHasItsName() {
        assertEquals(MatchSyntax.LITERAL, MatchSyntax.fromString("literal"));
        assertEquals(MatchSyntax.REGULAR_EXPRESSION,
                MatchSyntax.fromString("regular-expression"));
    }

}
