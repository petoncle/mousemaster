package mousemaster;

import java.text.BreakIterator;
import java.text.Normalizer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

public record MatchPattern(String pattern, MatchCase matchCase, MatchSyntax matchSyntax) {

    public record Match(int startIndex, int endIndex) {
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

    /** A pattern is invalid while it is typed: it matches nothing. */
    public List<Match> matches(String text) {
        NormalizedText normalizedText = normalizedText(text, ignoresDiacritics());
        String searchedText = normalizedText.text();
        Matcher matcher;
        try {
            matcher = Pattern.compile(regularExpression(),
                                      Pattern.MULTILINE | Pattern.UNICODE_CHARACTER_CLASS |
                                      caseFlags())
                             .matcher(new TimedText(searchedText));
        }
        catch (PatternSyntaxException e) {
            return List.of();
        }
        BreakIterator characterBreaks = null;
        List<Match> matches = new ArrayList<>();
        int searchStart = 0;
        try {
            while (searchStart <= searchedText.length() && matcher.find(searchStart)) {
                Match match = new Match(matcher.start(), matcher.end());
                matches.add(normalizedText.textMatch(match));
                if (match.endIndex() == match.startIndex() && characterBreaks == null) {
                    characterBreaks = BreakIterator.getCharacterInstance();
                    characterBreaks.setText(searchedText);
                }
                searchStart = nextSearchStart(searchedText, characterBreaks, match);
            }
        }
        catch (PatternMatchTimeout e) {
            return List.of();
        }
        return matches;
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
        return matchSyntax == MatchSyntax.LITERAL ? Pattern.quote(composedPattern) :
                composedPattern;
    }

    private record NormalizedText(String text, List<Integer> textIndexes) {

        private Match textMatch(Match match) {
            return new Match(textIndexes.get(match.startIndex()),
                    textIndexes.get(match.endIndex()));
        }

    }

    private static NormalizedText normalizedText(String text, boolean withoutDiacritics) {
        BreakIterator characterBreaks = BreakIterator.getCharacterInstance();
        characterBreaks.setText(text);
        StringBuilder normalizedText = new StringBuilder(text.length());
        List<Integer> textIndexes = new ArrayList<>(text.length() + 1);
        for (int characterStart = characterBreaks.first(), characterEnd = characterBreaks.next();
             characterEnd != BreakIterator.DONE;
             characterStart = characterEnd, characterEnd = characterBreaks.next()) {
            // The normalizations keep an ASCII character, and none is a mark.
            if (characterEnd - characterStart == 1 && text.charAt(characterStart) < 0x80) {
                textIndexes.add(characterStart);
                normalizedText.append(text.charAt(characterStart));
                continue;
            }
            String character = text.substring(characterStart, characterEnd);
            String normalizedCharacter = Normalizer.normalize(
                    withoutDiacritics ? withoutMarks(character) : character, Normalizer.Form.NFC);
            for (int index = 0; index < normalizedCharacter.length(); index++)
                textIndexes.add(characterStart);
            normalizedText.append(normalizedCharacter);
        }
        textIndexes.add(text.length());
        return new NormalizedText(normalizedText.toString(), textIndexes);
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

    private int caseFlags() {
        boolean ignoreCase = switch (matchCase) {
            case EXACT -> false;
            case IGNORE -> true;
            case LETTER -> !hasUppercaseLetter();
        };
        return ignoreCase ? Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE : 0;
    }

    /** In a regular expression, a letter after a backslash is not one: \S is a class. */
    private boolean hasUppercaseLetter() {
        return Pattern.compile(matchSyntax == MatchSyntax.LITERAL ? "\\p{Lu}" : "(?<!\\\\)\\p{Lu}")
                      .matcher(pattern).find();
    }

    private boolean ignoresDiacritics() {
        return matchCase == MatchCase.LETTER && !hasUppercaseLetter() &&
               Normalizer.normalize(pattern, Normalizer.Form.NFD).codePoints()
                         .noneMatch(MatchPattern::mark);
    }

}
