package mousemaster.pattern;

import mousemaster.pattern.MatchPattern.Fragment;
import mousemaster.pattern.MatchPattern.Match;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
                    new MatchPattern("ab", MatchCase.EXACT_IF_UPPERCASE, matchSyntax)), matchSyntax.name());
            assertEquals(List.of("Ab"), matchedTexts(text,
                    new MatchPattern("Ab", MatchCase.EXACT_IF_UPPERCASE, matchSyntax)), matchSyntax.name());
            assertEquals(List.of(eAcute, capitalEAcute), matchedTexts(text,
                    new MatchPattern(eAcute, MatchCase.EXACT_IF_UPPERCASE, matchSyntax)), matchSyntax.name());
            assertEquals(List.of(capitalEAcute), matchedTexts(text,
                    new MatchPattern(capitalEAcute, MatchCase.EXACT_IF_UPPERCASE, matchSyntax)),
                    matchSyntax.name());
        }
    }

    @Test
    void aLetterAfterABackslashIsAnUppercaseLetterOnlyInALiteralText() {
        assertEquals(List.of("xB", "xb"),
                matchedTexts("xB xb", regularExpression("\\Sb", MatchCase.EXACT_IF_UPPERCASE)));
        assertEquals(List.of("\\Sb"),
                matchedTexts("\\Sb \\sb", literal("\\Sb", MatchCase.EXACT_IF_UPPERCASE)));
    }

    /** In ASCII letters, the Russian Boris is Boris, the sharp s of Strasse is ss, the slashed o
     *  is o, and the Chinese Shenzhen is ShenZhen. */
    @Test
    void anAsciiPatternFindsTheTextOfOtherScriptsInAsciiLetters() {
        String boris = "\u0411\u043e\u0440\u0438\u0441";
        String strasse = "Stra\u00dfe";
        String so = "s\u00f8";
        String shenzhen = "\u6df1\u5733";
        String text = boris + " " + strasse + " " + so + " " + shenzhen;
        assertEquals(List.of(boris),
                matchedTexts(text, literal("boris", MatchCase.EXACT_IF_UPPERCASE)));
        assertEquals(List.of(strasse),
                matchedTexts(text, literal("strasse", MatchCase.EXACT_IF_UPPERCASE)));
        assertEquals(List.of(so), matchedTexts(text, literal("so", MatchCase.EXACT_IF_UPPERCASE)));
        assertEquals(List.of(shenzhen),
                matchedTexts(text, literal("shenzhen", MatchCase.EXACT_IF_UPPERCASE)));
    }

    /** sh ends inside the spelling of the first character, and the initials s and z take both. */
    @Test
    void aMatchThatEndsInsideTheSpellingOfACharacterTakesTheWholeCharacter() {
        String shenzhen = "\u6df1\u5733";
        assertEquals(List.of("\u6df1"),
                matchedTexts(shenzhen, literal("sh", MatchCase.EXACT_IF_UPPERCASE)));
        assertEquals(List.of(shenzhen), matchedTexts(shenzhen,
                new MatchPattern("sz", MatchCase.EXACT_IF_UPPERCASE, MatchSyntax.WORD_STARTS)));
    }

    @Test
    void aPatternWithALetterThatIsNotAsciiFindsOnlyThatLetter() {
        assertEquals(List.of("s\u00f8"),
                matchedTexts("so s\u00f8", literal("s\u00f8", MatchCase.EXACT_IF_UPPERCASE)));
    }

    @Test
    void withLetterAPatternOfEachSyntaxWithoutADiacriticIgnoresTheDiacritics() {
        String fete = "f" + eCircumflex + "te";
        String capitalFete = "F" + eCircumflex + "te";
        String decomposedFete = "fe" + combiningCircumflex + "te";
        String text = fete + " " + capitalFete + " FETE " + decomposedFete;
        for (MatchSyntax matchSyntax : MatchSyntax.values()) {
            assertEquals(List.of(fete, capitalFete, "FETE", decomposedFete), matchedTexts(text,
                    new MatchPattern("fete", MatchCase.EXACT_IF_UPPERCASE, matchSyntax)), matchSyntax.name());
            assertEquals(List.of(fete, capitalFete, decomposedFete), matchedTexts(text,
                    new MatchPattern(fete, MatchCase.EXACT_IF_UPPERCASE, matchSyntax)), matchSyntax.name());
            assertEquals(List.of(capitalFete), matchedTexts(text,
                    new MatchPattern(capitalFete, MatchCase.EXACT_IF_UPPERCASE, matchSyntax)),
                    matchSyntax.name());
            assertEquals(List.of(), matchedTexts(text,
                    new MatchPattern("Fete", MatchCase.EXACT_IF_UPPERCASE, matchSyntax)), matchSyntax.name());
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
        assertEquals(List.of(new Match(0, 2)), literal("aa", MatchCase.EXACT_IF_UPPERCASE).matches("aaa"));
        assertEquals(List.of(new Match(2, 5)), literal(eAcute + "b", MatchCase.EXACT_IF_UPPERCASE)
                .matches("a e" + combiningAcute + "b"));
        assertEquals(List.of(new Match(2, 4)), literal("e" + combiningAcute + "b", MatchCase.EXACT_IF_UPPERCASE)
                .matches("a " + eAcute + "b"));
        assertEquals(List.of(), literal("abc", MatchCase.EXACT_IF_UPPERCASE).matches("ab"));
    }
    @Test
    void eachMatchCaseHasItsName() {
        assertEquals(MatchCase.EXACT_IF_UPPERCASE, MatchCase.fromString("exact-if-uppercase"));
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
        MatchPattern fs = wordStarts("fs", MatchCase.EXACT_IF_UPPERCASE);
        assertEquals(List.of("File S", "fileS", "font-s", "fs"), matchedTexts(
                "File System\nfileSize\nfont-size\noffset\nfiles", fs));
        assertEquals(List.of(new Fragment(0, 1), new Fragment(5, 6)),
                fs.matches("font-size").getFirst().fragments());
        assertEquals(List.of(), matchedTexts("(PatternConfiguration pattern)",
                wordStarts("(a", MatchCase.EXACT_IF_UPPERCASE)));
    }

    @Test
    void aFirstFragmentInAWordHasThreeCharactersOrMore() {
        assertEquals(List.of("name f"),
                matchedTexts("username field", wordStarts("namef", MatchCase.EXACT_IF_UPPERCASE)));
        assertEquals(List.of(),
                matchedTexts("username field", wordStarts("naf", MatchCase.EXACT_IF_UPPERCASE)));
    }

    /** 061234 is one word of the text: 1 and 3 start the words 12 and 34. */
    @Test
    void aDigitStartsAWord() {
        assertEquals(List.of("06 12 34"),
                matchedTexts("06 12 34", wordStarts("061234", MatchCase.EXACT_IF_UPPERCASE)));
    }

    /** The n of username is inside the word. */
    @Test
    void aSpaceOfAWordStartsPatternStartsALaterWordAndAStarGoesAnywhere() {
        assertEquals(List.of("user_name", "UserName"), matchedTexts(
                "username\nuser_name\nUserName", wordStarts("user name", MatchCase.EXACT_IF_UPPERCASE)));
        assertEquals(List.of("username"),
                matchedTexts("username", wordStarts("user*name", MatchCase.EXACT_IF_UPPERCASE)));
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
                wordStarts("ret", MatchCase.EXACT_IF_UPPERCASE).matches("registerText").getFirst().fragments());
        assertEquals(List.of("URLC"),
                matchedTexts("URLConnection", wordStarts("uc", MatchCase.EXACT_IF_UPPERCASE)));
        assertEquals(List.of(), matchedTexts("URLConnection", wordStarts("ul", MatchCase.EXACT_IF_UPPERCASE)));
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
                matchedTexts("registerText", wordStarts("rt", MatchCase.EXACT_IF_UPPERCASE)));
    }

    /** show and status start a match that ends at the b of bar. */
    @Test
    void ofTheWordStartsMatchesThatEndAtTheSamePlaceTheMatchIsTheOneThatStartsLast() {
        assertEquals(List.of("status b"),
                matchedTexts("show status bar", wordStarts("sb", MatchCase.EXACT_IF_UPPERCASE)));
    }

    @Test
    void aSpaceOfAWordStartsPatternAlsoMatchesALineBreak() {
        assertEquals(List.of("last\n  wo"),
                matchedTexts("the last\n  word", wordStarts("last wo", MatchCase.EXACT_IF_UPPERCASE)));
        assertEquals(List.of("one\ntwo\nthree"),
                matchedTexts("one\ntwo\nthree", wordStarts("one two three", MatchCase.EXACT_IF_UPPERCASE)));
        assertEquals(List.of("last\nwo", "last wo"),
                matchedTexts("last\nword last word", wordStarts("la wo", MatchCase.EXACT_IF_UPPERCASE)));
    }

    @Test
    void aWordStartsMatchGoesOverALineBreakAsOverASpace() {
        String text = "Le Point\nHommage : Marine Le\nPen parle";
        assertEquals(List.of("Le P", "Le\nP"),
                matchedTexts(text, wordStarts("LP", MatchCase.EXACT_IF_UPPERCASE)));
        assertEquals(List.of("Marine Le\nP"),
                matchedTexts(text, wordStarts("mlp", MatchCase.EXACT_IF_UPPERCASE)));
        assertEquals(List.of("one\ntwo\nth"),
                matchedTexts("one\ntwo\nthree", wordStarts("otth", MatchCase.EXACT_IF_UPPERCASE)));
        assertEquals(List.of("file\nresys"),
                matchedTexts("file\nresystem", wordStarts("file*sys", MatchCase.EXACT_IF_UPPERCASE)));
        assertEquals(List.of("registerText\nf"),
                matchedTexts("registerText\nfile", wordStarts("rtf", MatchCase.EXACT_IF_UPPERCASE)));
        assertEquals(List.of("a\nb bc"),
                matchedTexts("a\nb bc", wordStarts("abc", MatchCase.EXACT_IF_UPPERCASE)));
        assertEquals(List.of("one\no"),
                matchedTexts("one\none\none", wordStarts("oo", MatchCase.EXACT_IF_UPPERCASE)));
        assertEquals(List.of(),
                matchedTexts("file\nresize", wordStarts("file*Size", MatchCase.IGNORE)));
    }

    @Test
    void aWordStartsMatchSkipsTwoWordsAtMostAtALineBreak() {
        for (MatchPattern pattern : List.of(wordStarts("last word", MatchCase.EXACT_IF_UPPERCASE),
                wordStarts("lastword", MatchCase.EXACT_IF_UPPERCASE))) {
            for (String text : List.of("last in my\nword", "last in\nmy word", "last\nin my word",
                    "last {\n * in - my word"))
                assertEquals(List.of(text), matchedTexts(text, pattern));
            for (String text : List.of("last in my big\nword", "last in my\nbig word",
                    "last\nin my big word", "last\n\nword"))
                assertEquals(List.of(), matchedTexts(text, pattern));
        }
    }

    /** Over the line break, the one that ends the first line matches with the first of the
     *  second. */
    @Test
    void aWordStartsMatchOnOneLineComesBeforeAMatchOverALineBreak() {
        assertEquals(List.of("one one"),
                matchedTexts("one\none one", wordStarts("one one", MatchCase.EXACT_IF_UPPERCASE)));
        assertEquals(List.of("one o", "one\no"),
                matchedTexts("one one one\none", wordStarts("oo", MatchCase.EXACT_IF_UPPERCASE)));
        assertEquals(List.of("a\nb", "Ab"),
                matchedTexts("a\nbAb", wordStarts("ab", MatchCase.EXACT_IF_UPPERCASE)));
    }

    @Test
    void aWordStartsMatchOverALineBreakSkipsNoDotThatThePatternLacks() {
        MatchPattern pattern = wordStarts("a.bc", MatchCase.EXACT_IF_UPPERCASE);
        assertEquals(List.of("a.b\nc"), matchedTexts("a.b\nc", pattern));
        assertEquals(List.of(), matchedTexts("a.b.\nc", pattern));
        assertEquals(List.of("a.b.\nc"),
                matchedTexts("a.b.\nc", wordStarts("a.b c", MatchCase.EXACT_IF_UPPERCASE)));
    }

    @Test
    void aWordStartsMatchAtALineBreakTriesEachWordOfItsLine() {
        String text = "a one b one c one d one\ntwo";
        assertEquals(List.of(text), matchedTexts(text, wordStarts("a one two", MatchCase.EXACT_IF_UPPERCASE)));
    }

    @Test
    void aSpaceAtTheEndOfAWordStartsPatternMatchesALineBreakBeforeALine() {
        MatchPattern pattern = wordStarts("us ", MatchCase.EXACT_IF_UPPERCASE);
        assertEquals(List.of("us"), matchedTexts("the user\nname", pattern));
        assertEquals(List.of(), matchedTexts("the user\n\nname", pattern));
        assertEquals(List.of(), matchedTexts("the user", pattern));
    }

    @Test
    void aLineBreakScoresAsASpace() {
        assertEquals(score("last word", MatchCase.EXACT_IF_UPPERCASE, "the last word"),
                score("last word", MatchCase.EXACT_IF_UPPERCASE, "the last\n    word"));
        assertEquals(score("la wo", MatchCase.EXACT_IF_UPPERCASE, "the last word"),
                score("la wo", MatchCase.EXACT_IF_UPPERCASE, "the last\nword"));
        assertEquals(score("last word", MatchCase.EXACT_IF_UPPERCASE, "the last * word"),
                score("last word", MatchCase.EXACT_IF_UPPERCASE, "the last\n  * word"));
        assertEquals(score("last URLs", MatchCase.EXACT_IF_UPPERCASE, "the last URLs"),
                score("last URLs", MatchCase.EXACT_IF_UPPERCASE, "the last\nURLs"));
        assertEquals(score("file*sys", MatchCase.EXACT_IF_UPPERCASE, "file sys"),
                score("file*sys", MatchCase.EXACT_IF_UPPERCASE, "file\nsys"));
        assertEquals(score("lw", MatchCase.EXACT_IF_UPPERCASE, "the last of words"),
                score("lw", MatchCase.EXACT_IF_UPPERCASE, "the last\nof words"));
    }

    @Test
    void aWordStartsPatternOfManyWordsHasTimeToFindItsMatches() {
        String pattern = "a ".repeat(29) + "a";
        assertEquals(List.of(pattern), matchedTexts("a ".repeat(58) + "a",
                wordStarts(pattern, MatchCase.EXACT_IF_UPPERCASE)));
    }

    @Test
    void aWordStartsPatternWithoutACharacterOtherThanASpaceMatchesNothing() {
        assertEquals(List.of(), wordStarts(" ", MatchCase.EXACT_IF_UPPERCASE).matches("a b"));
    }

    /** In fragments, the a of the pattern would each start a word after a -. */
    @Test
    void aWordStartsPatternOfMoreThan100CharactersMatchesAsALiteralText() {
        String pattern = "a".repeat(101);
        assertEquals(List.of(pattern),
                matchedTexts("x" + pattern + " b", wordStarts(pattern, MatchCase.EXACT_IF_UPPERCASE)));
        assertEquals(List.of(),
                matchedTexts("a-".repeat(101), wordStarts(pattern, MatchCase.EXACT_IF_UPPERCASE)));
        String twoLines = "a".repeat(60) + "\n  " + "b".repeat(60);
        assertEquals(List.of(twoLines), matchedTexts(twoLines,
                wordStarts(twoLines.replace('\n', ' '), MatchCase.EXACT_IF_UPPERCASE)));
    }

    @Test
    void aWordStartsMatchThatStartsAWordScoresMoreThanAMatchInsideAWord() {
        assertTrue(score("fs", MatchCase.EXACT_IF_UPPERCASE, "File System") >
                   score("fs", MatchCase.EXACT_IF_UPPERCASE, "offset"));
    }

    @Test
    void aWordStartsMatchInOneFragmentScoresMoreThanAMatchInTwo() {
        assertTrue(score("fS", MatchCase.IGNORE, "fSize") >
                   score("fS", MatchCase.IGNORE, "fileSize"));
    }

    @Test
    void eachWordThatAWordStartsMatchSkipsLowersItsScore() {
        assertTrue(score("fs", MatchCase.EXACT_IF_UPPERCASE, "file size") >
                   score("fs", MatchCase.EXACT_IF_UPPERCASE, "file new size"));
    }

    /** The user pressed Shift for the S: that counts more than one fragment less. */
    @Test
    void anUppercaseLetterOfTheTextOnAnUppercaseLetterRaisesTheScore() {
        assertTrue(score("fS", MatchCase.IGNORE, "fileSize") >
                   score("fS", MatchCase.IGNORE, "fsck"));
    }

    /** The f of the text is on the f of fileSize, and on the F of FSTAB. */
    @Test
    void aLetterInTheCaseOfTheTextCountsMoreThanOneFragmentLess() {
        assertTrue(score("fS", MatchCase.IGNORE, "fileSize") >
                   score("fS", MatchCase.IGNORE, "FSTAB"));
    }

    @Test
    void aWordStartsMatchInsideANumberStartsNoWord() {
        assertTrue(score("34", MatchCase.IGNORE, "1234") <
                   score("34", MatchCase.IGNORE, "12 34"));
    }

    @Test
    void eachDigitThatAWordStartsMatchSkipsIsOneWord() {
        assertTrue(score("ab", MatchCase.IGNORE, "a 1 b") >
                   score("ab", MatchCase.IGNORE, "a 12 b"));
    }

    /** The C of URLConnection starts a word, as the C of UrlConnection. */
    @Test
    void theLastUppercaseLetterBeforeALowercaseLetterStartsAWordOfTheScore() {
        assertEquals(score("uc", MatchCase.IGNORE, "URLConnection"),
                score("uc", MatchCase.IGNORE, "UrlConnection"));
    }

    /** The preference cases of NameUtilMatchingTest of IntelliJ IDEA, the name that scores less
     *  first, without the cases for the start and the end of the name. */
    @Test
    void theScoreHasThePreferencesOfIntelliJIdea() {
        List<List<String>> cases = List.of(
                List.of("jscote", "JsfCompletionTest", "JSCompletionTest"),
                List.of("boo", "Boolean", "boolean"),
                List.of("Boo", "boolean", "Boolean"),
                List.of("cL", "class", "coreLoader"),
                List.of("cL", "class", "classLoader"),
                List.of("inse", "InstrumentationError", "intSet"),
                List.of("String", "STRING", "String"),
                List.of("*String", "STRING", "String"),
                List.of("*psfi", "PsiJavaFileBaseImpl", "PsiFileImpl"),
                List.of(" fb", "FooBar", "_fooBar"),
                List.of("*foo", "barFoo", "foobar"),
                List.of("*fo", "barfoo", "barFoo"),
                List.of("*fo", "barfoo", "foo"),
                List.of("*fo", "asdfo", "Foo"),
                List.of(" sto", "StackOverflowError", "ArrayStoreException"),
                List.of(" boo", "Boolean", "boolean"),
                List.of(" Boo", "boolean", "Boolean"),
                List.of("ob", "oci_bind_array_by_name", "obj"),
                List.of("*ap", "add_profile", "application"),
                List.of("*les", "configureByFiles", "getLookupElementStrings"),
                List.of("*ea", "LEADING", "NORTH_EAST"),
                List.of("*Icon", "isControlKeyDown", "getErrorIcon"),
                List.of("*icon", "isControlKeyDown", "getErrorIcon"),
                List.of("*Icon", "getInitControl", "getErrorIcon"),
                List.of("*icon", "getInitControl", "getErrorIcon"),
                List.of("CBP", "CustomProcessBP", "ComputationBatchProcess"),
                List.of("*mappablejs", "mappable-js.scope.js", "MappableJs.js"),
                List.of("GEN", "GetName", "GetExtendedName"),
                List.of("*GEN", "GetName", "GetExtendedName"));
        for (List<String> preferenceCase : cases)
            assertTrue(score(preferenceCase.get(0), MatchCase.IGNORE, preferenceCase.get(1)) <
                       score(preferenceCase.get(0), MatchCase.IGNORE, preferenceCase.get(2)),
                    preferenceCase.toString());
        assertEquals(score("en", MatchCase.IGNORE, "ENABLED"), score("en", MatchCase.IGNORE, "Enum"));
        assertEquals(score("PropComp", MatchCase.IGNORE, "PropertyComponent"),
                score("PropComp", MatchCase.IGNORE, "PropertiesComponent"));
    }

    /** The replacement has the syntax of java.util.regex, with \n and \t as in the pattern. */
    @Test
    void aReplacementTakesTheGroupsOfTheMatch() {
        MatchPattern words = regularExpression("(\\w+) (?<second>\\w+)", MatchCase.EXACT);
        assertEquals("b a, d c", words.replaced("a b, c d", "$2 $1", ReplacedMatches.ALL));
        assertEquals("b a, c d",
                words.replaced("a b, c d", "${second} $1", ReplacedMatches.FIRST_OF_EACH_LINE));
        assertEquals("[a b], [c d]", words.replaced("a b, c d", "[$0]", ReplacedMatches.ALL));
        assertEquals("$1 \\", words.replaced("a b", "\\$1 \\\\", ReplacedMatches.ALL));
        assertEquals("a\nb, c\nd", words.replaced("a b, c d", "$1\\n$2", ReplacedMatches.ALL));
        assertEquals("a\r\nb\r\nc\r\nd",
                words.replaced("a b\r\nc d", "$1\\n$2", ReplacedMatches.ALL));
        assertEquals("a\tb", words.replaced("a b", "$1\\t$2", ReplacedMatches.ALL));
    }

    @Test
    void aReplacementOfTheFirstMatchOfEachLineLeavesTheOtherMatches() {
        MatchPattern a = regularExpression("a", MatchCase.EXACT);
        assertEquals("b a\nb a\n",
                a.replaced("a a\na a\n", "b", ReplacedMatches.FIRST_OF_EACH_LINE));
        assertEquals("b b\nb b\n", a.replaced("a a\na a\n", "b", ReplacedMatches.ALL));
        assertEquals("# a\n# b", regularExpression("^", MatchCase.EXACT)
                .replaced("a\nb", "# ", ReplacedMatches.FIRST_OF_EACH_LINE));
    }

    @Test
    void aReplacementChangesTheMatchesThatTheSearchFinds() {
        assertEquals("un the noir", regularExpression("cafe", MatchCase.EXACT_IF_UPPERCASE)
                .replaced("un café noir", "the", ReplacedMatches.ALL));
        assertEquals("é café", regularExpression("caf(e)", MatchCase.EXACT_IF_UPPERCASE)
                .replaced("café", "$1 $0", ReplacedMatches.ALL));
        assertEquals("road", literal("strasse", MatchCase.EXACT_IF_UPPERCASE)
                .replaced("Straße", "road", ReplacedMatches.ALL));
        assertEquals("the [font-s]ize", wordStarts("fs", MatchCase.EXACT_IF_UPPERCASE)
                .replaced("the font-size", "[$0]", ReplacedMatches.ALL));
        assertEquals("-a-b", regularExpression("x*", MatchCase.EXACT)
                .replaced("ab", "-", ReplacedMatches.ALL));
    }

    @Test
    void aReplacementIsNullWithNoMatchOrWhatIsNotValid() {
        MatchPattern a = regularExpression("a", MatchCase.EXACT);
        assertNull(a.replaced("b", "c", ReplacedMatches.ALL));
        assertNull(a.replaced("a", "$1", ReplacedMatches.ALL));
        assertNull(a.replaced("a", "c\\", ReplacedMatches.ALL));
        assertNull(regularExpression("(", MatchCase.EXACT)
                .replaced("(", "c", ReplacedMatches.ALL));
    }

    private static int score(String pattern, MatchCase matchCase, String text) {
        return wordStarts(pattern, matchCase).matches(text).getFirst().score();
    }

}
