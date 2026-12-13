package mousemaster;

import mousemaster.MatchPattern.Match;
import mousemaster.MatchPattern.Fragment;

import java.util.ArrayList;
import java.util.List;

/**
 * The syntax word-starts: a match has the pattern in one fragment anywhere, or in fragments that
 * each start a word of the line, in order. fs finds File System, fileSize, font-size and offset,
 * not files. These are the rules of the speed search of the lists of IntelliJ IDEA, and of its
 * Go to Class and Go to File (MinusculeMatcherImpl, with a * before the pattern).
 */
final class WordStartMatcher {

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

    /** Of the matches that end first, the one that starts last at a word start, else the one that
     *  starts last: sb finds status b in show status bar. */
    List<Match> lineMatches(CharSequence text, int lineStart, int lineEnd) {
        if (meaningfulCharacters.length == 0)
            return List.of();
        Line line = new Line(text, lineStart, lineEnd);
        List<Match> matches = new ArrayList<>();
        int from = lineStart;
        while (line.hasMeaningfulCharacters(from)) {
            Match lineMatch = null;
            for (int index = from; index < lineEnd &&
                                   (lineMatch == null || index < lineMatch.endIndex()); index++) {
                Match indexMatch = line.matchAt(index);
                if (indexMatch != null &&
                    (lineMatch == null || indexMatch.endIndex() < lineMatch.endIndex() ||
                     indexMatch.endIndex() == lineMatch.endIndex() &&
                     (line.wordStart(index) || !line.wordStart(lineMatch.startIndex()))))
                    lineMatch = indexMatch;
            }
            if (lineMatch == null)
                break;
            matches.add(lineMatch);
            from = lineMatch.endIndex();
        }
        return matches;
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

        private Line(CharSequence text, int start, int end) {
            this.text = text;
            this.start = start;
            this.end = end;
        }

        private boolean hasMeaningfulCharacters(int from) {
            int index = from;
            for (char meaningfulCharacter : meaningfulCharacters) {
                while (index < end && !equalsIgnoreCase(text.charAt(index), meaningfulCharacter))
                    index++;
                if (index == end)
                    return false;
                index++;
            }
            return true;
        }

        /** The match whose first fragment starts at index, or null. */
        private Match matchAt(int index) {
            int patternIndex = firstPatternIndex;
            int length = occursAt(patternIndex, index) && fragmentCanStart(patternIndex, index) ?
                    longestFragmentLength(patternIndex, index) : 0;
            List<Fragment> reversedFragments =
                    length == 0 ? null : fromLongestFragment(patternIndex, index, length);
            return reversedFragments == null ? null :
                    new Match(List.copyOf(reversedFragments.reversed()));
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
                    return space < 0 ? null : oneFragment(space, space + 1);
                }
                return new ArrayList<>();
            }
            return atOccurrences(patternIndex, nextOccurrence(index, patternIndex), true);
        }

        /** With anyCharacterBetween false, the occurrence skips no dot that the pattern lacks. */
        private List<Fragment> atOccurrences(int patternIndex, int index,
                                         boolean anyCharacterBetween) {
            int longestTriedLength = 0;
            while (index >= 0) {
                int length = fragmentCanStart(patternIndex, index) ?
                        longestFragmentLength(patternIndex, index) : 0;
                // A fragment no longer than one tried before cannot match the rest: the rest
                // has fewer characters.
                if (length > longestTriedLength || index + length == end && trailingSpace) {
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
            int minLength = inWord(patternIndex, index) ? 3 : 1;
            List<Fragment> reversedFragments =
                    upperCaseLater(patternIndex, index, longestLength, minLength);
            return reversedFragments != null ? reversedFragments :
                    longestFragmentThenRest(patternIndex, index, longestLength, minLength);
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
