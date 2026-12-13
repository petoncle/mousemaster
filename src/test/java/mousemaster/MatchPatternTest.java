package mousemaster;

import mousemaster.MatchPattern.Match;
import mousemaster.MatchPattern.Fragment;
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
    private static MatchPattern wordStarts(String pattern, MatchCase matchCase) {
        return new MatchPattern(pattern, matchCase, MatchSyntax.WORD_STARTS);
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
        assertEquals(MatchSyntax.WORD_STARTS, MatchSyntax.fromString("word-starts"));
    }

    /** In files, the s is inside the word, and fs is not in it. In (PatternConfiguration, the a
     *  is inside the word too. */
    @Test
    void aWordStartsPatternIsOneFragmentAnywhereOrFragmentsThatEachStartAWord() {
        MatchPattern fs = wordStarts("fs", MatchCase.LETTER);
        assertEquals(List.of("File S", "fileS", "font-s", "fs"), matchedTexts(
                "File System\nfileSize\nfont-size\noffset\nfiles", fs));
        assertEquals(List.of(new Fragment(0, 1), new Fragment(5, 6)),
                fs.matches("font-size").getFirst().fragments());
        assertEquals(List.of(), matchedTexts("(PatternConfiguration pattern)",
                wordStarts("(a", MatchCase.LETTER)));
    }

    @Test
    void aFirstFragmentInAWordHasThreeCharactersOrMore() {
        assertEquals(List.of("name f"),
                matchedTexts("username field", wordStarts("namef", MatchCase.LETTER)));
        assertEquals(List.of(),
                matchedTexts("username field", wordStarts("naf", MatchCase.LETTER)));
    }

    /** 061234 is one word of the text: 1 and 3 start the words 12 and 34. */
    @Test
    void aDigitStartsAWord() {
        assertEquals(List.of("06 12 34"),
                matchedTexts("06 12 34", wordStarts("061234", MatchCase.LETTER)));
    }

    /** The n of username is inside the word. */
    @Test
    void aSpaceOfAWordStartsPatternStartsALaterWordAndAStarGoesAnywhere() {
        assertEquals(List.of("user_name", "UserName"), matchedTexts(
                "username\nuser_name\nUserName", wordStarts("user name", MatchCase.LETTER)));
        assertEquals(List.of("username"),
                matchedTexts("username", wordStarts("user*name", MatchCase.LETTER)));
    }

    /** The s of fileresize is inside the word. */
    @Test
    void withIgnoreAnUppercaseLetterStartsAFragmentAtAnUppercaseLetterOrAWordStart() {
        assertEquals(List.of("file_size"), matchedTexts("fileresize\nfile_size",
                wordStarts("file*Size", MatchCase.IGNORE)));
    }

    /** The L of URL is inside the word URL. */
    @Test
    void aWordStartsAtAnUppercaseLetterAfterALowercaseOneAndBeforeALowercaseOne() {
        assertEquals(List.of(new Fragment(0, 2), new Fragment(8, 9)),
                wordStarts("ret", MatchCase.LETTER).matches("registerText").getFirst().fragments());
        assertEquals(List.of("URLC"),
                matchedTexts("URLConnection", wordStarts("uc", MatchCase.LETTER)));
        assertEquals(List.of(), matchedTexts("URLConnection", wordStarts("ul", MatchCase.LETTER)));
    }

    /** Cu of CurrentUser has the letters of CU, but the U starts a word. */
    @Test
    void anUppercaseLetterOfAPatternThatIgnoresTheCaseFindsAnUppercaseLetterOfTheText() {
        assertEquals(List.of(new Fragment(0, 1), new Fragment(7, 8)),
                wordStarts("CU", MatchCase.IGNORE).matches("CurrentUser").getFirst().fragments());
    }

    /** The r at the end of register starts a match rT, but inside a word. */
    @Test
    void ofTheWordStartsMatchesThatEndAtTheSamePlaceTheMatchStartsAWordIfOneCan() {
        assertEquals(List.of("registerT"),
                matchedTexts("registerText", wordStarts("rt", MatchCase.LETTER)));
    }

    /** show and status start a match that ends at the b of bar. */
    @Test
    void ofTheWordStartsMatchesThatEndAtTheSamePlaceTheMatchIsTheOneThatStartsLast() {
        assertEquals(List.of("status b"),
                matchedTexts("show status bar", wordStarts("sb", MatchCase.LETTER)));
    }

    @Test
    void aWordStartsMatchIsOnOneLine() {
        assertEquals(List.of(), matchedTexts("File\nSystem", wordStarts("fs", MatchCase.LETTER)));
    }

    @Test
    void aWordStartsPatternWithoutACharacterOtherThanASpaceMatchesNothing() {
        assertEquals(List.of(), wordStarts(" ", MatchCase.LETTER).matches("a b"));
    }

    /** In fragments, the a of the pattern would each start a word after a -. */
    @Test
    void aWordStartsPatternOfMoreThan100CharactersMatchesAsALiteralText() {
        String pattern = "a".repeat(101);
        assertEquals(List.of(pattern),
                matchedTexts("x" + pattern + " b", wordStarts(pattern, MatchCase.LETTER)));
        assertEquals(List.of(),
                matchedTexts("a-".repeat(101), wordStarts(pattern, MatchCase.LETTER)));
    }

}
