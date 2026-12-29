package mousemaster.pattern;

import mousemaster.pattern.MatchPattern.Fragment;
import mousemaster.pattern.MatchPattern.Match;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/** The rules of the speed search of IntelliJ IDEA (MinusculeMatcherImpl, with a * before the
 *  pattern), and its score. */
final class WordStartMatcher {

    /** Enough for "of the": with more words, a match joins texts that are far from each other. */
    private static final int maxSkippedWordCount = 2;
    private final char[] pattern;
    private final boolean ignoreCase;
    private final char[] upperCasePattern;
    private final char[] lowerCasePattern;
    private final boolean[] upperCase;
    private final boolean[] lowerCase;
    private final boolean[] wordSeparator;
    private final boolean mixedCase;
    private final boolean hasDots;
    private final boolean trailingSpace;
    private final char[] meaningfulCharacters;
    private final int firstPatternIndex;

    WordStartMatcher(String pattern, boolean ignoreCase) {
        String anywherePattern = pattern.startsWith("*") ? pattern : "*" + pattern;
        if (anywherePattern.endsWith("* "))
            anywherePattern = anywherePattern.substring(0, anywherePattern.length() - 2);
        this.pattern = anywherePattern.toCharArray();
        this.ignoreCase = ignoreCase;
        int length = this.pattern.length;
        upperCasePattern = new char[length];
        lowerCasePattern = new char[length];
        upperCase = new boolean[length];
        lowerCase = new boolean[length];
        wordSeparator = new boolean[length];
        boolean seenNonWildcard = false;
        boolean seenLowerCase = false;
        boolean seenUpperCaseAfterNonWildcard = false;
        boolean hasDots = false;
        StringBuilder meaningfulCharacters = new StringBuilder();
        int firstPatternIndex = length;
        for (int index = 0; index < length; index++) {
            char character = this.pattern[index];
            upperCasePattern[index] = Character.toUpperCase(character);
            lowerCasePattern[index] = Character.toLowerCase(character);
            upperCase[index] = Character.isUpperCase(character);
            lowerCase[index] = Character.isLowerCase(character);
            wordSeparator[index] = wordSeparator(character);
            seenLowerCase |= lowerCase[index];
            hasDots |= character == '.';
            seenUpperCaseAfterNonWildcard |= seenNonWildcard && upperCase[index];
            if (!wildcard(character)) {
                seenNonWildcard = true;
                meaningfulCharacters.append(character);
                firstPatternIndex = Math.min(firstPatternIndex, index);
            }
        }
        mixedCase = seenLowerCase && seenUpperCaseAfterNonWildcard;
        this.hasDots = hasDots;
        trailingSpace = length > 0 && this.pattern[length - 1] == ' ';
        this.meaningfulCharacters = meaningfulCharacters.toString().toCharArray();
        this.firstPatternIndex = firstPatternIndex;
    }

    /** A match on one line comes before the matches over a line break that overlap it. */
    List<Match> matches(CharSequence text) {
        if (meaningfulCharacters.length == 0)
            return List.of();
        List<Match> lineMatches = lineMatches(text);
        List<Match> matches = new ArrayList<>();
        BitSet failedSearches = new BitSet();
        int lineMatchIndex = 0;
        int from = 0;
        for (int lineStart = 0; lineStart <= text.length(); ) {
            Line line = new Line(text, lineStart, true, failedSearches);
            from = Math.max(from, lineStart);
            for (; lineMatchIndex < lineMatches.size() &&
                   lineMatches.get(lineMatchIndex).startIndex() < line.end; lineMatchIndex++) {
                matches.add(lineMatches.get(lineMatchIndex));
                from = lineMatches.get(lineMatchIndex).endIndex();
            }
            Match match = line.firstEndingMatch(from);
            if (match != null && (lineMatchIndex == lineMatches.size() ||
                                  match.endIndex() <=
                                  lineMatches.get(lineMatchIndex).startIndex())) {
                matches.add(match);
                from = match.endIndex();
            }
            lineStart = line.end + 1;
        }
        return matches;
    }

    private List<Match> lineMatches(CharSequence text) {
        List<Match> lineMatches = new ArrayList<>();
        BitSet failedSearches = new BitSet();
        for (int lineStart = 0; lineStart <= text.length(); ) {
            Line line = new Line(text, lineStart, false, failedSearches);
            for (Match match = line.firstEndingMatch(lineStart); match != null;
                 match = line.firstEndingMatch(match.endIndex()))
                lineMatches.add(match);
            lineStart = line.end + 1;
        }
        return lineMatches;
    }

    private static boolean wildcard(char character) {
        return character == ' ' || character == '*';
    }

    private static boolean wordSeparator(char character) {
        return Character.isWhitespace(character) || Character.isSpaceChar(character) ||
               character == '_' || character == '-' || character == ':' || character == '+' ||
               character == '.';
    }

    private static boolean equalsIgnoreCase(char a, char b) {
        return a == b || Character.toUpperCase(a) == Character.toUpperCase(b) ||
               Character.toLowerCase(a) == Character.toLowerCase(b);
    }

    private boolean wildcard(int patternIndex) {
        return patternIndex >= 0 && patternIndex < pattern.length &&
               wildcard(pattern[patternIndex]);
    }

    private boolean patternCharacterIs(int patternIndex, char character) {
        return patternIndex >= 0 && patternIndex < pattern.length &&
               pattern[patternIndex] == character;
    }

    private boolean characterEquals(int patternIndex, char character) {
        return pattern[patternIndex] == character ||
               ignoreCase && (lowerCasePattern[patternIndex] == character ||
                              upperCasePattern[patternIndex] == character);
    }

    private boolean upperCaseOrDigit(int patternIndex) {
        return upperCase[patternIndex] || Character.isDigit(pattern[patternIndex]);
    }

    private int patternIndexOf(char character, int from) {
        for (int patternIndex = from; patternIndex < pattern.length; patternIndex++)
            if (equalsIgnoreCase(pattern[patternIndex], character))
                return patternIndex;
        return -1;
    }

    /** evaluateCaseMatching of IntelliJ IDEA. */
    private int characterScore(int patternIndex, char character, boolean afterGap,
                               boolean wordStart, boolean wordStartMatchedUpperCase) {
        // Nothing in the pattern asks for that word.
        if (afterGap && wordStart && lowerCase[patternIndex])
            return -10;
        if (character == pattern[patternIndex]) {
            // The user pressed Shift for that letter.
            if (upperCase[patternIndex])
                return 50;
            return wordStart ? 1 : 0;
        }
        return wordStart || lowerCase[patternIndex] && wordStartMatchedUpperCase ? -1 : 0;
    }

    private boolean canStartAWord(int patternIndex) {
        return !mixedCase || !lowerCase[patternIndex] ||
               patternIndex > 0 && wordSeparator[patternIndex - 1];
    }

    /** The search adds each fragment before the others: the fragments are in reverse order. */
    private static List<Fragment> withFragmentBefore(List<Fragment> reversedFragments, int start,
                                                     int length) {
        if (!reversedFragments.isEmpty()) {
            Fragment firstFragment = reversedFragments.get(reversedFragments.size() - 1);
            if (firstFragment.startIndex() == start + length) {
                reversedFragments.set(reversedFragments.size() - 1,
                        new Fragment(start, firstFragment.endIndex()));
                return reversedFragments;
            }
        }
        reversedFragments.add(new Fragment(start, start + length));
        return reversedFragments;
    }

    private static List<Fragment> oneFragment(int start, int end) {
        List<Fragment> fragments = new ArrayList<>();
        fragments.add(new Fragment(start, end));
        return fragments;
    }

    private final class Line {

        private final CharSequence text;
        private final int start;
        private final int end;
        private final boolean lineBreaksAllowed;
        /** A search that failed does not run again: else the time doubles at each space of the
         *  pattern. */
        private final BitSet failedSearches;

        private Line(CharSequence text, int start, boolean lineBreaksAllowed,
                     BitSet failedSearches) {
            this.text = text;
            this.start = start;
            this.lineBreaksAllowed = lineBreaksAllowed;
            this.failedSearches = failedSearches;
            end = lineEnd(start);
        }

        private int lineEnd(int from) {
            int lineEnd = from;
            while (lineEnd < text.length() && text.charAt(lineEnd) != '\n')
                lineEnd++;
            return lineEnd;
        }

        private boolean hasMeaningfulCharacters(int from) {
            int charactersEnd = end;
            // Each fragment has a character at least, and can be on the next line.
            for (int fragmentCount = 1; fragmentCount < meaningfulCharacters.length &&
                                        lineFollows(charactersEnd); fragmentCount++)
                charactersEnd = lineEnd(charactersEnd + 1);
            int index = from;
            for (char character : meaningfulCharacters) {
                while (index < charactersEnd && !equalsIgnoreCase(text.charAt(index), character))
                    index++;
                if (index >= charactersEnd)
                    return false;
                index++;
            }
            return true;
        }

        /** Of the matches that end first, the one that starts last at a word start, else the one
         *  that starts last: sb finds status b in show status bar. Null without a match. */
        private Match firstEndingMatch(int from) {
            if (!hasMeaningfulCharacters(from))
                return null;
            List<Fragment> fragments = null;
            for (int index = from;
                 index < end && (fragments == null || index < fragments.getLast().endIndex());
                 index++) {
                List<Fragment> indexFragments = fragmentsAt(index);
                if (indexFragments != null &&
                    (fragments == null ||
                     indexFragments.getLast().endIndex() < fragments.getLast().endIndex() ||
                     indexFragments.getLast().endIndex() == fragments.getLast().endIndex() &&
                     (wordStart(index) || !wordStart(fragments.getFirst().startIndex()))))
                    fragments = indexFragments;
            }
            return fragments == null ? null : new Match(fragments, score(fragments), List.of());
        }

        private List<Fragment> fragmentsAt(int index) {
            int patternIndex = firstPatternIndex;
            int length = occursAt(patternIndex, index) && fragmentCanStart(patternIndex, index) ?
                    longestFragmentLength(patternIndex, index) : 0;
            List<Fragment> reversedFragments =
                    length == 0 ? null : fromLongestFragment(patternIndex, index, length);
            return reversedFragments == null ? null : List.copyOf(reversedFragments.reversed());
        }

        /** calculateHumpedMatchingScore of IntelliJ IDEA, with the line as the name. It leaves out
         *  the start and the end of the name, hard separators and the case of the first letter. */
        private int score(List<Fragment> fragments) {
            int characterScore = 0;
            int patternIndex = -1;
            int skippedWordCount = 0;
            int nextWordStart = start;
            boolean wordStartMatchedUpperCase = false;
            for (int fragmentIndex = 0; fragmentIndex < fragments.size(); fragmentIndex++) {
                Fragment fragment = fragments.get(fragmentIndex);
                for (int index = fragment.startIndex(); index < fragment.endIndex(); index++) {
                    boolean afterGap = index == fragment.startIndex() && fragmentIndex > 0;
                    boolean wordStart = false;
                    while (nextWordStart <= index) {
                        if (nextWordStart == index)
                            wordStart = true;
                        else if (afterGap)
                            skippedWordCount++;
                        // Each digit is a word.
                        nextWordStart = Character.isDigit(text.charAt(nextWordStart)) ?
                                nextWordStart + 1 : nextWord(nextWordStart);
                    }
                    char character = text.charAt(index) == '\n' ? ' ' : text.charAt(index);
                    patternIndex = patternIndexOf(character, patternIndex + 1);
                    if (patternIndex < 0)
                        break;
                    if (wordStart)
                        wordStartMatchedUpperCase =
                                character == pattern[patternIndex] && upperCase[patternIndex];
                    characterScore += characterScore(patternIndex, character, afterGap,
                            wordStart, wordStartMatchedUpperCase);
                }
            }
            int startIndex = fragments.getFirst().startIndex();
            boolean matchStartsAWord = startIndex == start ||
                                       wordStart(startIndex) && !wordStart(startIndex - 1);
            return (matchStartsAWord ? 1000 : 0) + characterScore - fragments.size() -
                   skippedWordCount * 10;
        }

        /** nextWord of IntelliJ IDEA. */
        private int nextWord(int index) {
            int character = Character.codePointAt(text, index);
            int characterLength = Character.charCount(character);
            if (!Character.isLetterOrDigit(character))
                return index + characterLength;
            int textEnd = text.length();
            int next = index;
            while (next < textEnd && Character.isDigit(Character.codePointAt(text, next)))
                next += Character.charCount(Character.codePointAt(text, next));
            if (next > index)
                return next;
            while (next < textEnd && Character.isUpperCase(Character.codePointAt(text, next)))
                next += Character.charCount(Character.codePointAt(text, next));
            if (next > index + characterLength) {
                // The last uppercase letter before a lowercase letter starts the next word.
                if (next == textEnd || !Character.isLetter(Character.codePointAt(text, next)))
                    return next;
                return next - Character.charCount(Character.codePointBefore(text, next));
            }
            if (next == index)
                next += characterLength;
            while (next < textEnd) {
                int codePoint = Character.codePointAt(text, next);
                if (!Character.isLetter(codePoint) || wordStart(next))
                    break;
                next += Character.charCount(codePoint);
            }
            return next;
        }

        private boolean occursAt(int patternIndex, int index) {
            if (!equalsIgnoreCase(text.charAt(index), pattern[patternIndex]))
                return false;
            if (patternCharacterIs(patternIndex - 1, '*') || wordSeparator[patternIndex])
                return true;
            return canStartAWord(patternIndex) &&
                   (!Character.isLetterOrDigit(pattern[patternIndex]) || wordStart(index));
        }

        private List<Fragment> afterWildcards(int patternIndex, int index) {
            if (index < 0)
                return null;
            if (!wildcard(patternIndex))
                return patternIndex == pattern.length ? new ArrayList<>() :
                        atIndex(patternIndex, index);
            do {
                patternIndex++;
            } while (wildcard(patternIndex));
            if (patternIndex == pattern.length) {
                // A trailing space matches the space after the last word, unless the pattern
                // ends with an uppercase letter or a digit.
                if (trailingSpace && index != end &&
                    (patternIndex < 2 || !upperCaseOrDigit(patternIndex - 2))) {
                    int space = indexOf(' ', index, end);
                    if (space >= 0)
                        return oneFragment(space, space + 1);
                    return lineFollows(end) ? new ArrayList<>() : null;
                }
                return new ArrayList<>();
            }
            List<Fragment> reversedFragments =
                    atOccurrences(patternIndex, nextOccurrence(index, patternIndex), true);
            if (reversedFragments != null)
                return reversedFragments;
            reversedFragments = onNextLine(patternIndex, index, true);
            return reversedFragments != null && index == end &&
                   patternCharacterIs(patternIndex - 1, ' ') ?
                    withFragmentBefore(reversedFragments, end, 1) : reversedFragments;
        }

        private List<Fragment> onNextLine(int patternIndex, int index,
                                          boolean anyCharacterBetween) {
            if (!lineFollows(end))
                return null;
            Line nextLine = new Line(text, end + 1, true, failedSearches);
            int occurrence = nextLine.nextOccurrence(nextLine.start, patternIndex);
            while (occurrence >= 0 && canSkipWords(index, occurrence) &&
                   (anyCharacterBetween ||
                    withoutSkippedDot(index, occurrence, patternIndex) >= 0)) {
                List<Fragment> reversedFragments =
                        nextLine.fragmentCanStart(patternIndex, occurrence) ?
                                nextLine.atIndex(patternIndex, occurrence) : null;
                if (reversedFragments != null)
                    return reversedFragments;
                occurrence = nextLine.nextOccurrence(occurrence + 1, patternIndex);
            }
            return null;
        }

        /** No match goes over an empty line. */
        private boolean lineFollows(int lineEnd) {
            return lineBreaksAllowed && lineEnd + 1 < text.length() &&
                   text.charAt(lineEnd + 1) != '\n';
        }

        /** The words that the fragment ends in and that to is in are not skipped. */
        private boolean canSkipWords(int fragmentEnd, int to) {
            int skippedWordCount = 0;
            boolean inFragmentWord = true;
            boolean letterOrDigit = false;
            for (int index = fragmentEnd - 1;
                 index < to && skippedWordCount <= maxSkippedWordCount; index++) {
                char character = text.charAt(index);
                if (character == ' ' || character == '\n') {
                    if (!inFragmentWord && letterOrDigit)
                        skippedWordCount++;
                    inFragmentWord = false;
                    letterOrDigit = false;
                }
                else
                    letterOrDigit |= Character.isLetterOrDigit(character);
            }
            return skippedWordCount <= maxSkippedWordCount;
        }

        /** With anyCharacterBetween false, the occurrence skips no dot that the pattern lacks. */
        private List<Fragment> atOccurrences(int patternIndex, int index,
                                         boolean anyCharacterBetween) {
            int longestTriedLength = 0;
            while (index >= 0) {
                int length = fragmentCanStart(patternIndex, index) ?
                        longestFragmentLength(patternIndex, index) : 0;
                // A fragment no longer than one tried before cannot match the rest: the rest
                // has fewer characters. Near the line break, the rest can be on the next line.
                if (length > longestTriedLength ||
                    lineFollows(end) && canSkipWords(index + length, end + 1)) {
                    if (!inWord(patternIndex, index))
                        longestTriedLength = length;
                    List<Fragment> reversedFragments =
                            fromLongestFragment(patternIndex, index, length);
                    if (reversedFragments != null)
                        return reversedFragments;
                }
                int next = nextOccurrence(index + 1, patternIndex);
                index = anyCharacterBetween ? next :
                        withoutSkippedDot(index + 1, next, patternIndex);
            }
            return null;
        }

        private int nextOccurrence(int from, int patternIndex) {
            return !patternCharacterIs(patternIndex - 1, '*') && !wordSeparator[patternIndex] ?
                    wordStartOccurrence(patternIndex, from) : occurrence(from, patternIndex);
        }

        private int withoutSkippedDot(int from, int next, int patternIndex) {
            if (next < 0)
                return -1;
            if (hasDots && !patternCharacterIs(patternIndex - 1, '.') &&
                indexOf('.', from, next) != -1)
                return -1;
            return next;
        }

        private boolean fragmentCanStart(int patternIndex, int index) {
            return !upperCase[patternIndex] || Character.isUpperCase(text.charAt(index)) ||
                   wordStart(index) || !mixedCase && ignoreCase;
        }

        private List<Fragment> atIndex(int patternIndex, int index) {
            int length = longestFragmentLength(patternIndex, index);
            return length == 0 ? null : fromLongestFragment(patternIndex, index, length);
        }

        private int longestFragmentLength(int patternIndex, int index) {
            if (index >= end || !characterEquals(patternIndex, text.charAt(index)))
                return 0;
            int length = 1;
            while (index + length < end && patternIndex + length < pattern.length) {
                char character = text.charAt(index + length);
                if (!characterEquals(patternIndex + length, character)) {
                    // Two digits of the pattern do not skip a digit.
                    if (Character.isDigit(pattern[patternIndex + length]) &&
                        Character.isDigit(pattern[patternIndex + length - 1]) &&
                        Character.isDigit(character))
                        return 0;
                    break;
                }
                length++;
            }
            return length;
        }

        private List<Fragment> fromLongestFragment(int patternIndex, int index, int longestLength) {
            int searchIndex = index * pattern.length + patternIndex;
            if (failedSearches.get(searchIndex))
                return null;
            int minLength = inWord(patternIndex, index) ? 3 : 1;
            List<Fragment> reversedFragments =
                    upperCaseLater(patternIndex, index, longestLength, minLength);
            if (reversedFragments == null)
                reversedFragments =
                        longestFragmentThenRest(patternIndex, index, longestLength, minLength);
            if (reversedFragments == null)
                failedSearches.set(searchIndex);
            return reversedFragments;
        }

        private boolean inWord(int patternIndex, int index) {
            return patternCharacterIs(patternIndex - 1, '*') && !wildcard(patternIndex + 1) &&
                   Character.isLetterOrDigit(text.charAt(index)) && !wordStart(index);
        }

        private List<Fragment> longestFragmentThenRest(int patternIndex, int index,
                                                       int longestLength, int minLength) {
            if (patternIndex + longestLength >= pattern.length)
                return oneFragment(index, index + longestLength);
            for (int fragmentLength = longestLength;
                 fragmentLength >= minLength ||
                 fragmentLength > 0 && wildcard(patternIndex + fragmentLength);
                 fragmentLength--) {
                int restPatternIndex = patternIndex + fragmentLength;
                List<Fragment> reversedFragments;
                if (wildcard(restPatternIndex))
                    reversedFragments = afterWildcards(restPatternIndex, index + fragmentLength);
                else {
                    int next = withoutSkippedDot(index + fragmentLength,
                            nextOccurrence(index + fragmentLength + 1, restPatternIndex),
                            restPatternIndex);
                    reversedFragments = next < 0 ? null :
                            atOccurrences(restPatternIndex, next, false);
                    if (reversedFragments == null)
                        reversedFragments = onNextLine(restPatternIndex, index + fragmentLength,
                                false);
                }
                if (reversedFragments != null)
                    return withFragmentBefore(reversedFragments, index, fragmentLength);
            }
            return null;
        }

        /** CU finds the U of CurrentUser: the fragment stops at an uppercase word start. */
        private List<Fragment> upperCaseLater(int patternIndex, int index, int longestLength,
                                              int minLength) {
            for (int fragmentLength = minLength; fragmentLength < longestLength; fragmentLength++) {
                int restPatternIndex = patternIndex + fragmentLength;
                if (upperCase[restPatternIndex] &&
                    pattern[restPatternIndex] != text.charAt(index + fragmentLength)) {
                    List<Fragment> reversedFragments = afterWildcards(restPatternIndex,
                            wordStartOccurrence(restPatternIndex, index + fragmentLength));
                    if (reversedFragments != null)
                        return withFragmentBefore(reversedFragments, index, fragmentLength);
                }
            }
            return null;
        }

        private int wordStartOccurrence(int patternIndex, int from) {
            if (from >= end || !canStartAWord(patternIndex))
                return -1;
            boolean symbol = !Character.isLetterOrDigit(pattern[patternIndex]);
            for (int index = from; ; index++) {
                index = occurrence(index, patternIndex);
                if (index < 0 || symbol || wordStart(index))
                    return index;
            }
        }

        private int occurrence(int from, int patternIndex) {
            for (int index = from; index < end; index++)
                if (equalsIgnoreCase(text.charAt(index), pattern[patternIndex]))
                    return index;
            return -1;
        }

        private int indexOf(char character, int from, int to) {
            for (int index = from; index < to; index++)
                if (text.charAt(index) == character)
                    return index;
            return -1;
        }

        /** isWordStart of IntelliJ IDEA. */
        private boolean wordStart(int index) {
            int character = Character.codePointAt(text, index);
            int previous = index > start ? Character.codePointBefore(text, index) : -1;
            if (Character.isUpperCase(character)) {
                if (previous != -1 && Character.isUpperCase(previous)) {
                    int next = index + Character.charCount(character);
                    return next < end &&
                           Character.isLowerCase(Character.codePointAt(text, next));
                }
                return true;
            }
            if (Character.isDigit(character))
                return true;
            if (!Character.isLetter(character))
                return false;
            if (Character.isIdeographic(character))
                return true;
            return previous == -1 || !Character.isLetterOrDigit(previous) ||
                   kanaBreak(character, previous);
        }

        private static boolean kanaBreak(int character, int previous) {
            if (!maybeKana(character) && !maybeKana(previous))
                return false;
            Character.UnicodeScript script = Character.UnicodeScript.of(character);
            Character.UnicodeScript previousScript = Character.UnicodeScript.of(previous);
            if (script == previousScript)
                return false;
            return (kana(script) || kana(previousScript)) &&
                   script != Character.UnicodeScript.COMMON &&
                   previousScript != Character.UnicodeScript.COMMON;
        }

        private static boolean maybeKana(int codePoint) {
            return codePoint >= 0x3040 && codePoint <= 0x3358 ||
                   codePoint >= 0xFF66 && codePoint <= 0xFF9D;
        }

        private static boolean kana(Character.UnicodeScript script) {
            return script == Character.UnicodeScript.KATAKANA ||
                   script == Character.UnicodeScript.HIRAGANA;
        }

    }

}
