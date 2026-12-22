package mousemaster;

import com.anyascii.AnyAscii;

import java.text.BreakIterator;
import java.text.Normalizer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

public record MatchPattern(String pattern, MatchCase matchCase, MatchSyntax matchSyntax) {

    /** A longer text matches as a literal: its fragments take too long to search. */
    private static final int maxWordStartsPatternLength = 100;

    public record Fragment(int startIndex, int endIndex) {
    }

    public record Match(
            /** A word-starts match can have several fragments: fs in font-size has f and s. */
            List<Fragment> fragments,
            int score) {

        public Match(int startIndex, int endIndex) {
            this(List.of(new Fragment(startIndex, endIndex)), 0);
        }

        public int startIndex() {
            return fragments.getFirst().startIndex();
        }

        public int endIndex() {
            return fragments.getLast().endIndex();
        }

    }

    /** The match runs at each typed key: a pattern that takes longer, as (.*a){12}b on many a,
     *  stops and has no match. */
    private static final Duration maxPatternMatchDuration = Duration.ofMillis(50);

    private static final class PatternMatchTimeout extends RuntimeException {
        private PatternMatchTimeout() {
            super(null, null, false, false);
        }
    }

    /** A text that ends the match of a pattern after its time. */
    private static final class TimedText implements CharSequence {

        private final String text;
        private final long deadline = System.nanoTime() + maxPatternMatchDuration.toNanos();
        private int readCount;

        private TimedText(String text) {
            this.text = text;
        }

        @Override
        public char charAt(int index) {
            if ((++readCount & 0xFFF) == 0 && System.nanoTime() > deadline)
                throw new PatternMatchTimeout();
            return text.charAt(index);
        }

        @Override
        public int length() {
            return text.length();
        }

        @Override
        public CharSequence subSequence(int start, int end) {
            return text.subSequence(start, end);
        }

        @Override
        public String toString() {
            return text;
        }
    }

    public List<Match> matches(String text) {
        NormalizedText normalizedText = normalizedText(text, ignoresDiacritics(),
                romanizesText(), matchSyntax == MatchSyntax.WORD_STARTS);
        try {
            return (matchSyntax == MatchSyntax.WORD_STARTS &&
                    pattern.length() <= maxWordStartsPatternLength ?
                    wordStartMatches(normalizedText.text()) :
                    regularExpressionMatches(normalizedText.text()))
                    .stream().map(normalizedText::textMatch).toList();
        }
        catch (PatternMatchTimeout e) {
            return List.of();
        }
    }

    /** A pattern is invalid while it is typed: it matches nothing. */
    private List<Match> regularExpressionMatches(String searchedText) {
        Matcher matcher;
        try {
            matcher = Pattern.compile(regularExpression(),
                                      Pattern.MULTILINE | Pattern.UNICODE_CHARACTER_CLASS |
                                      (ignoreCase() ?
                                              Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE :
                                              0))
                             .matcher(new TimedText(searchedText));
        }
        catch (PatternSyntaxException e) {
            return List.of();
        }
        BreakIterator characterBreaks = null;
        List<Match> matches = new ArrayList<>();
        int searchStart = 0;
        while (searchStart <= searchedText.length() && matcher.find(searchStart)) {
            Match match = new Match(matcher.start(), matcher.end());
            matches.add(match);
            if (match.endIndex() == match.startIndex() && characterBreaks == null) {
                characterBreaks = BreakIterator.getCharacterInstance();
                characterBreaks.setText(searchedText);
            }
            searchStart = nextSearchStart(searchedText, characterBreaks, match);
        }
        return matches;
    }

    private List<Match> wordStartMatches(String searchedText) {
        return new WordStartMatcher(Normalizer.normalize(pattern, Normalizer.Form.NFC),
                ignoreCase()).matches(new TimedText(searchedText));
    }

    public static String literalRegularExpression(String text, boolean wholeWord) {
        StringBuilder regularExpression = new StringBuilder();
        text.codePoints().forEach(codePoint -> {
            if ("\\^$.|?*+()[]{}".indexOf(codePoint) != -1)
                regularExpression.append('\\');
            regularExpression.appendCodePoint(codePoint);
        });
        if (wholeWord && RecognizedText.keyword(text.codePointAt(0)))
            regularExpression.insert(0, "\\b");
        if (wholeWord && RecognizedText.keyword(text.codePointBefore(text.length())))
            regularExpression.append("\\b");
        return regularExpression.toString();
    }

    private String regularExpression() {
        String composedPattern = Normalizer.normalize(pattern, Normalizer.Form.NFC);
        return switch (matchSyntax) {
            case REGULAR_EXPRESSION -> composedPattern;
            case LITERAL -> Pattern.quote(composedPattern);
            case WORD_STARTS -> Pattern.quote(composedPattern)
                                       .replaceAll(" +", "\\\\E(?: +|\\\\n)\\\\Q");
        };
    }

    /** A fragment that ends inside the spelling of a character takes the whole character. */
    private record NormalizedText(String text, List<Integer> textIndexes,
                                  List<Integer> textEndIndexes) {

        private Match textMatch(Match match) {
            return new Match(match.fragments().stream()
                                  .map(fragment -> new Fragment(
                                          textIndexes.get(fragment.startIndex()),
                                          fragment.endIndex() == fragment.startIndex() ?
                                                  textIndexes.get(fragment.startIndex()) :
                                                  textEndIndexes.get(fragment.endIndex() - 1)))
                                  .toList(), match.score());
        }

    }

    private static NormalizedText normalizedText(String text, boolean withoutDiacritics,
                                                 boolean romanized, boolean withoutIndentation) {
        BreakIterator characterBreaks = BreakIterator.getCharacterInstance();
        characterBreaks.setText(text);
        StringBuilder normalizedText = new StringBuilder(text.length());
        List<Integer> textIndexes = new ArrayList<>(text.length() + 1);
        List<Integer> textEndIndexes = new ArrayList<>(text.length());
        for (int characterStart = characterBreaks.first(), characterEnd = characterBreaks.next();
             characterEnd != BreakIterator.DONE;
             characterStart = characterEnd, characterEnd = characterBreaks.next()) {
            if (withoutIndentation && text.charAt(characterStart) == ' ' &&
                !normalizedText.isEmpty() &&
                normalizedText.charAt(normalizedText.length() - 1) == '\n')
                continue;
            // The normalizations keep an ASCII character, and none is a mark.
            if (characterEnd - characterStart == 1 && text.charAt(characterStart) < 0x80) {
                textIndexes.add(characterStart);
                textEndIndexes.add(characterEnd);
                normalizedText.append(text.charAt(characterStart));
                continue;
            }
            String character = text.substring(characterStart, characterEnd);
            String normalizedCharacter = romanized ? AnyAscii.transliterate(character) :
                    Normalizer.normalize(withoutDiacritics ? withoutMarks(character) : character,
                            Normalizer.Form.NFC);
            for (int index = 0; index < normalizedCharacter.length(); index++) {
                textIndexes.add(characterStart);
                textEndIndexes.add(characterEnd);
            }
            normalizedText.append(normalizedCharacter);
        }
        textIndexes.add(text.length());
        return new NormalizedText(normalizedText.toString(), textIndexes, textEndIndexes);
    }

    private static String withoutMarks(String character) {
        StringBuilder withoutMarks = new StringBuilder();
        Normalizer.normalize(character, Normalizer.Form.NFD).codePoints()
                  .filter(codePoint -> !mark(codePoint))
                  .forEach(withoutMarks::appendCodePoint);
        return withoutMarks.toString();
    }
    private static boolean mark(int codePoint) {
        int type = Character.getType(codePoint);
        return type == Character.NON_SPACING_MARK || type == Character.ENCLOSING_MARK ||
               type == Character.COMBINING_SPACING_MARK;
    }

    /**
     * As in vim: at the end of the match, one character further after a match of no character.
     * From the end of its line or past it, the next search starts on the next line: the end of a
     * line is a match only before any other match of the line.
     */
    private static int nextSearchStart(String text, BreakIterator characterBreaks, Match match) {
        int next = match.endIndex() > match.startIndex() || match.startIndex() == text.length() ?
                match.endIndex() : characterBreaks.following(match.startIndex());
        int lineEnd = text.indexOf('\n', match.startIndex());
        if (lineEnd == -1)
            return next == text.length() ? text.length() + 1 : next;
        return next >= lineEnd ? lineEnd + 1 : next;
    }

    private boolean ignoreCase() {
        return switch (matchCase) {
            case EXACT -> false;
            case IGNORE -> true;
            case EXACT_IF_UPPERCASE -> !hasUppercaseLetter();
        };
    }

    /** In a regular expression, a letter after a backslash is not one: \S is a class. */
    private boolean hasUppercaseLetter() {
        return Pattern.compile(matchSyntax == MatchSyntax.REGULAR_EXPRESSION ?
                                       "(?<!\\\\)\\p{Lu}" : "\\p{Lu}")
                      .matcher(pattern).find();
    }

    /** An ASCII text also finds the text of other letters and scripts in ASCII letters. */
    private boolean romanizesText() {
        return ignoresDiacritics() && AnyAscii.isAscii(pattern);
    }

    private boolean ignoresDiacritics() {
        return matchCase == MatchCase.EXACT_IF_UPPERCASE && !hasUppercaseLetter() &&
               Normalizer.normalize(pattern, Normalizer.Form.NFD).codePoints()
                         .noneMatch(MatchPattern::mark);
    }

}
