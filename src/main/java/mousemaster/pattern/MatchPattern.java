package mousemaster.pattern;

import com.anyascii.AnyAscii;
import mousemaster.ocr.RecognizedText;

import java.text.BreakIterator;
import java.text.Normalizer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
            int score,
            /** The groups of a regular expression. A group that matched nothing is empty. */
            List<Fragment> groups) {

        public Match(int startIndex, int endIndex) {
            this(List.of(new Fragment(startIndex, endIndex)), 0, List.of());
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
        Pattern compiledPattern = compiledRegularExpression();
        if (compiledPattern == null)
            return List.of();
        Matcher matcher = compiledPattern.matcher(new TimedText(searchedText));
        BreakIterator characterBreaks = null;
        List<Match> matches = new ArrayList<>();
        int searchStart = 0;
        while (searchStart <= searchedText.length() && matcher.find(searchStart)) {
            List<Fragment> groups = new ArrayList<>();
            for (int groupIndex = 1; groupIndex <= matcher.groupCount(); groupIndex++)
                groups.add(matcher.start(groupIndex) == -1 ?
                        new Fragment(matcher.start(), matcher.start()) :
                        new Fragment(matcher.start(groupIndex), matcher.end(groupIndex)));
            Match match = new Match(List.of(new Fragment(matcher.start(), matcher.end())), 0,
                    groups);
            matches.add(match);
            if (match.endIndex() == match.startIndex() && characterBreaks == null) {
                characterBreaks = BreakIterator.getCharacterInstance();
                characterBreaks.setText(searchedText);
            }
            searchStart = nextSearchStart(searchedText, characterBreaks, match);
        }
        return matches;
    }

    private Pattern compiledRegularExpression() {
        try {
            return Pattern.compile(regularExpression(),
                    Pattern.MULTILINE | Pattern.UNICODE_CHARACTER_CLASS |
                    (ignoreCase() ? Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE : 0));
        }
        catch (PatternSyntaxException e) {
            return null;
        }
    }

    public String replaced(String text, String replacement, ReplacedMatches replacedMatches) {
        Pattern compiledPattern = compiledRegularExpression();
        if (compiledPattern == null)
            return null;
        String lineBreak = text.contains("\r\n") ? "\r\n" : "\n";
        StringBuilder replaced = new StringBuilder();
        int replacedEndIndex = 0;
        int replacedLineStart = -1;
        for (Match match : matches(text)) {
            int lineStart = text.lastIndexOf('\n', match.startIndex() - 1) + 1;
            if (replacedMatches == ReplacedMatches.FIRST_OF_EACH_LINE &&
                lineStart == replacedLineStart)
                continue;
            String matchReplacement = matchReplacement(replacement, lineBreak, text, match,
                    compiledPattern.namedGroups());
            if (matchReplacement == null)
                return null;
            replaced.append(text, replacedEndIndex, match.startIndex()).append(matchReplacement);
            replacedEndIndex = match.endIndex();
            replacedLineStart = lineStart;
        }
        return replacedLineStart == -1 ? null :
                replaced.append(text, replacedEndIndex, text.length()).toString();
    }

    /**
     * The syntax of Matcher.appendReplacement, with \n and \t, and with the text of each group
     * as the text has it. Null for a replacement that is not valid.
     */
    private static String matchReplacement(String replacement, String lineBreak, String text,
                                           Match match, Map<String, Integer> groupIndexByName) {
        StringBuilder matchReplacement = new StringBuilder();
        int index = 0;
        while (index < replacement.length()) {
            char character = replacement.charAt(index++);
            if (character != '\\' && character != '$') {
                matchReplacement.append(character);
                continue;
            }
            if (index == replacement.length())
                return null;
            char next = replacement.charAt(index++);
            if (character == '\\') {
                if (next == 'n')
                    matchReplacement.append(lineBreak);
                else
                    matchReplacement.append(next == 't' ? '\t' : next);
                continue;
            }
            Integer groupIndex;
            if (next == '{') {
                int nameEndIndex = replacement.indexOf('}', index);
                groupIndex = nameEndIndex == -1 ? null :
                        groupIndexByName.get(replacement.substring(index, nameEndIndex));
                index = nameEndIndex + 1;
            }
            else {
                groupIndex = next >= '0' && next <= '9' ? next - '0' : null;
                while (groupIndex != null && index < replacement.length() &&
                       replacement.charAt(index) >= '0' && replacement.charAt(index) <= '9' &&
                       groupIndex * 10 + replacement.charAt(index) - '0' <=
                       match.groups().size())
                    groupIndex = groupIndex * 10 + replacement.charAt(index++) - '0';
            }
            if (groupIndex == null || groupIndex > match.groups().size())
                return null;
            Fragment group = groupIndex == 0 ?
                    new Fragment(match.startIndex(), match.endIndex()) :
                    match.groups().get(groupIndex - 1);
            matchReplacement.append(text, group.startIndex(), group.endIndex());
        }
        return matchReplacement.toString();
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
            return new Match(match.fragments().stream().map(this::textFragment).toList(),
                    match.score(), match.groups().stream().map(this::textFragment).toList());
        }

        private Fragment textFragment(Fragment fragment) {
            return new Fragment(textIndexes.get(fragment.startIndex()),
                    fragment.endIndex() == fragment.startIndex() ?
                            textIndexes.get(fragment.startIndex()) :
                            textEndIndexes.get(fragment.endIndex() - 1));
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
