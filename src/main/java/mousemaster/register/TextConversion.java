package mousemaster.register;

import mousemaster.pattern.MatchCase;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public enum TextConversion {

    UPPERCASE, LOWERCASE, TOGGLE_CASE, ROT13, INCREMENT_NUMBER, DECREMENT_NUMBER,
    INCREMENT_NUMBER_SEQUENCE, DECREMENT_NUMBER_SEQUENCE, JOIN, JOIN_WITHOUT_SPACE, INDENT,
    UNINDENT, RETAB, RETAB_ALL_BLANKS, END_WITH_LINE_BREAK;

    /** A minus before 0x or 0b is no sign: vim reads a hexadecimal or binary number unsigned. */
    private static final Pattern numberPattern =
            Pattern.compile("0[xX][0-9a-fA-F]+|0[bB][01]+|" +
                            "(?:-(?!0[xX][0-9a-fA-F]|0[bB][01]))?\\d+");
    private static final long largestUnsignedValue = 0xFFFF_FFFF_FFFF_FFFFL;
    private static final int latinLetterCount = 26;
    /** The 0x of a hexadecimal number, or the 0b of a binary number. */
    private static final int radixPrefixLength = 2;
    private static final Pattern lineBreakPattern = Pattern.compile("\r\n|\n|\r");
    private static final Pattern decimalNumberPattern = Pattern.compile("-?\\d+");
    private static final Pattern lastLineBreakPattern = Pattern.compile("(?:\r\n|\n|\r)\\z");
    private static final int tabColumnCount = 8;

    public boolean takesMultiplier() {
        return this == INCREMENT_NUMBER || this == DECREMENT_NUMBER ||
               this == INCREMENT_NUMBER_SEQUENCE || this == DECREMENT_NUMBER_SEQUENCE ||
               this == INDENT || this == UNINDENT;
    }

    /** Null for a number conversion of a text with no number, or a join of one line. */
    public String convert(String text, int multiplier, Indent indent) {
        int count = Math.max(1, multiplier);
        return switch (this) {
            case INCREMENT_NUMBER -> addToNumbers(text, count, 0);
            case DECREMENT_NUMBER -> addToNumbers(text, -count, 0);
            case INCREMENT_NUMBER_SEQUENCE -> addToNumbers(text, count, count);
            case DECREMENT_NUMBER_SEQUENCE -> addToNumbers(text, -count, -count);
            case JOIN -> joinedLines(text, true);
            case JOIN_WITHOUT_SPACE -> joinedLines(text, false);
            case INDENT -> indentedLines(text, count * indentColumnCount(indent),
                    indent.character());
            case UNINDENT -> indentedLines(text, -count * indentColumnCount(indent),
                    indent.character());
            case RETAB -> retabbedLines(text, false, indent.character());
            case RETAB_ALL_BLANKS -> retabbedLines(text, true, indent.character());
            case END_WITH_LINE_BREAK -> lastLineBreakPattern.matcher(text).find() ? text :
                    text + (text.contains("\r\n") ? "\r\n" : "\n");
            case UPPERCASE, LOWERCASE, TOGGLE_CASE, ROT13 -> {
                StringBuilder converted = new StringBuilder();
                text.codePoints()
                    .map(this::convertedCodePoint)
                    .forEach(converted::appendCodePoint);
                yield converted.toString();
            }
        };
    }

    /** Per code point, the text keeps its length: ß stays ß, where String.toUpperCase gives SS. */
    private int convertedCodePoint(int codePoint) {
        return switch (this) {
            case UPPERCASE -> Character.toUpperCase(codePoint);
            case LOWERCASE -> Character.toLowerCase(codePoint);
            case TOGGLE_CASE -> Character.isUpperCase(codePoint) ?
                    Character.toLowerCase(codePoint) : Character.toUpperCase(codePoint);
            case ROT13 -> codePoint >= 'a' && codePoint <= 'z' ?
                    'a' + (codePoint - 'a' + latinLetterCount / 2) % latinLetterCount :
                    codePoint >= 'A' && codePoint <= 'Z' ?
                            'A' + (codePoint - 'A' + latinLetterCount / 2) % latinLetterCount :
                            codePoint;
            case INCREMENT_NUMBER, DECREMENT_NUMBER, INCREMENT_NUMBER_SEQUENCE,
                 DECREMENT_NUMBER_SEQUENCE, JOIN, JOIN_WITHOUT_SPACE, INDENT, UNINDENT, RETAB,
                 RETAB_ALL_BLANKS, END_WITH_LINE_BREAK -> codePoint;
        };
    }

    /** The lines in the order of their text, or of their first number: a line without a number
     *  comes first. With a unique sort, the first of each run of equal lines stays. */
    public static String sortedLines(String text, Sort sort) {
        boolean ignoringCase = sort.matchCase() == MatchCase.IGNORE;
        Comparator<String> comparator = sort.key() == SortKey.NUMBER ?
                Comparator.comparing(TextConversion::firstNumber,
                        Comparator.nullsFirst(Comparator.naturalOrder())) :
                ignoringCase ? String.CASE_INSENSITIVE_ORDER : Comparator.naturalOrder();
        Matcher lastLineBreak = lastLineBreakPattern.matcher(text);
        String end = lastLineBreak.find() ? lastLineBreak.group() : "";
        String lineBreak = text.contains("\r\n") ? "\r\n" : "\n";
        List<String> lines = new ArrayList<>(List.of(lineBreakPattern.split(
                text.substring(0, text.length() - end.length()), -1)));
        lines.sort(comparator);
        if (sort.unique()) {
            List<String> uniqueLines = new ArrayList<>();
            for (String line : lines)
                if (uniqueLines.isEmpty() || !(ignoringCase ?
                        uniqueLines.getLast().equalsIgnoreCase(line) :
                        uniqueLines.getLast().equals(line)))
                    uniqueLines.add(line);
            lines = uniqueLines;
        }
        if (sort.order() == SortOrder.DESCENDING)
            Collections.reverse(lines);
        return String.join(lineBreak, lines) + end;
    }

    /** Null for a line with no decimal number. A minus before it makes it negative. */
    private static BigInteger firstNumber(String line) {
        Matcher matcher = decimalNumberPattern.matcher(line);
        return matcher.find() ? new BigInteger(matcher.group()) : null;
    }

    /** Each paragraph: its first line keeps its indent, and the next lines get none, as in vim. */
    public static String formattedLines(String text, int textWidth) {
        Matcher lastLineBreak = lastLineBreakPattern.matcher(text);
        String end = lastLineBreak.find() ? lastLineBreak.group() : "";
        String lineBreak = text.contains("\r\n") ? "\r\n" : "\n";
        List<String> formattedLines = new ArrayList<>();
        List<String> words = new ArrayList<>();
        String paragraphIndent = null;
        for (String line : lineBreakPattern.split(text.substring(0, text.length() - end.length()),
                -1)) {
            if (line.isBlank()) {
                addParagraphLines(formattedLines, paragraphIndent, words, textWidth);
                paragraphIndent = null;
                words.clear();
                formattedLines.add(line);
                continue;
            }
            if (paragraphIndent == null)
                paragraphIndent = line.substring(0, line.length() - line.stripLeading().length());
            words.addAll(List.of(line.strip().split("[ \t]+")));
        }
        addParagraphLines(formattedLines, paragraphIndent, words, textWidth);
        return String.join(lineBreak, formattedLines) + end;
    }

    private static void addParagraphLines(List<String> formattedLines, String indent,
                                          List<String> words, int textWidth) {
        if (words.isEmpty())
            return;
        StringBuilder line = new StringBuilder(indent);
        int lineColumnCount = columnCount(indent);
        boolean lineHasWord = false;
        for (String word : words) {
            if (lineHasWord && lineColumnCount + 1 + word.length() > textWidth) {
                formattedLines.add(line.toString());
                line = new StringBuilder();
                lineColumnCount = 0;
                lineHasWord = false;
            }
            if (lineHasWord) {
                line.append(' ');
                lineColumnCount++;
            }
            line.append(word);
            lineColumnCount += word.length();
            lineHasWord = true;
        }
        formattedLines.add(line.toString());
    }

    private static int columnCount(String text) {
        int columnCount = 0;
        for (char character : text.toCharArray())
            columnCount = character == '\t' ?
                    (columnCount / tabColumnCount + 1) * tabColumnCount : columnCount + 1;
        return columnCount;
    }

    private static String joinedLines(String text, boolean withSpace) {
        Matcher lastLineBreak = lastLineBreakPattern.matcher(text);
        String end = lastLineBreak.find() ? lastLineBreak.group() : "";
        String[] lines = lineBreakPattern.split(text.substring(0, text.length() - end.length()),
                -1);
        if (lines.length == 1)
            return null;
        StringBuilder joined = new StringBuilder(lines[0]);
        String previousLine = lines[0];
        for (int lineIndex = 1; lineIndex < lines.length; lineIndex++) {
            String line = withSpace ? lines[lineIndex].replaceFirst("^[ \t]+", "") :
                    lines[lineIndex];
            if (withSpace && !line.isEmpty() && !line.startsWith(")") && !joined.isEmpty() &&
                !previousLine.endsWith(" ") && !previousLine.endsWith("\t"))
                joined.append(' ');
            joined.append(line);
            previousLine = line;
        }
        return joined.append(end).toString();
    }

    private static int indentColumnCount(Indent indent) {
        return indent.length() * (indent.character() == IndentCharacter.TAB ? tabColumnCount : 1);
    }

    /** The lines of pasteSourceText, moved left or right so that the first one has the indent of
     *  the first line of text. Each line moves by the same number of columns. */
    public static String linesWithIndentOf(String text, String pasteSourceText,
                                    IndentCharacter indentCharacter) {
        return indentedLines(pasteSourceText,
                lineIndentColumnCount(text) - lineIndentColumnCount(pasteSourceText),
                indentCharacter);
    }

    /** As :retab of vim: a run of blanks with a tab, or of two spaces or more with allBlanks. */
    private static String retabbedLines(String text, boolean allBlanks,
                                        IndentCharacter indentCharacter) {
        StringBuilder retabbed = new StringBuilder();
        int columnCount = 0;
        int index = 0;
        while (index < text.length()) {
            char character = text.charAt(index);
            if (character != ' ' && character != '\t') {
                retabbed.append(character);
                columnCount = character == '\n' || character == '\r' ? 0 : columnCount + 1;
                index++;
                continue;
            }
            int blanksStart = index;
            int startColumnCount = columnCount;
            boolean tabFound = false;
            for (; index < text.length() && (text.charAt(index) == ' ' ||
                                             text.charAt(index) == '\t'); index++) {
                tabFound |= text.charAt(index) == '\t';
                columnCount = text.charAt(index) == '\t' ?
                        (columnCount / tabColumnCount + 1) * tabColumnCount : columnCount + 1;
            }
            if (!tabFound && !(allBlanks && index - blanksStart > 1)) {
                retabbed.append(text, blanksStart, index);
                continue;
            }
            int blankColumnCount = startColumnCount;
            if (indentCharacter == IndentCharacter.TAB) {
                for (int nextTabColumnCount = (blankColumnCount / tabColumnCount + 1) *
                                              tabColumnCount;
                     nextTabColumnCount <= columnCount;
                     nextTabColumnCount += tabColumnCount) {
                    retabbed.append('\t');
                    blankColumnCount = nextTabColumnCount;
                }
            }
            retabbed.append(" ".repeat(columnCount - blankColumnCount));
        }
        return retabbed.toString();
    }

    private static int lineIndentColumnCount(String line) {
        return columnCount(line.substring(0, indentEnd(line)));
    }

    private static int indentEnd(String line) {
        int indentEnd = 0;
        while (indentEnd < line.length() &&
               (line.charAt(indentEnd) == '\t' || line.charAt(indentEnd) == ' '))
            indentEnd++;
        return indentEnd;
    }

    private static String indentedLines(String text, int addedIndentColumnCount,
                                        IndentCharacter indentCharacter) {
        StringBuilder indented = new StringBuilder();
        Matcher lineBreak = lineBreakPattern.matcher(text);
        int lineStart = 0;
        while (true) {
            boolean lineBreakFound = lineBreak.find();
            String line = text.substring(lineStart,
                    lineBreakFound ? lineBreak.start() : text.length());
            indented.append(line.isEmpty() ? line :
                    indentedLine(line, addedIndentColumnCount, indentCharacter));
            if (!lineBreakFound)
                break;
            indented.append(lineBreak.group());
            lineStart = lineBreak.end();
        }
        return indented.toString();
    }

    private static String indentedLine(String line, int addedIndentColumnCount,
                                       IndentCharacter indentCharacter) {
        int newIndentColumnCount =
                Math.max(0, lineIndentColumnCount(line) + addedIndentColumnCount);
        String newIndent = indentCharacter == IndentCharacter.TAB ?
                "\t".repeat(newIndentColumnCount / tabColumnCount) +
                " ".repeat(newIndentColumnCount % tabColumnCount) :
                " ".repeat(newIndentColumnCount);
        return newIndent + line.substring(indentEnd(line));
    }

    /** Null when no line has a number. */
    private static String addToNumbers(String text, long amount, long step) {
        String[] lines = text.split("\n", -1);
        long lineAmount = amount;
        boolean changed = false;
        for (int lineIndex = 0; lineIndex < lines.length; lineIndex++) {
            String newLine = addToNumber(lines[lineIndex], lineAmount);
            if (newLine != null) {
                lines[lineIndex] = newLine;
                lineAmount += step;
                changed = true;
            }
        }
        return changed ? String.join("\n", lines) : null;
    }

    /** Null when the line has no number. */
    private static String addToNumber(String line, long amount) {
        Matcher matcher = numberPattern.matcher(line);
        if (!matcher.find())
            return null;
        String oldNumber = matcher.group();
        String newNumber = oldNumber.length() > radixPrefixLength &&
                           Character.isLetter(oldNumber.charAt(radixPrefixLength - 1)) ?
                addToUnsignedNumber(oldNumber, amount) : addToDecimalNumber(oldNumber, amount);
        return line.substring(0, matcher.start()) + newNumber + line.substring(matcher.end());
    }

    /** As vim, the sign turns when the 64-bit magnitude goes past 0 or past its largest value. */
    private static String addToDecimalNumber(String oldNumber, long amount) {
        boolean negative = oldNumber.startsWith("-");
        String oldDigits = negative ? oldNumber.substring(1) : oldNumber;
        Long oldMagnitude = unsignedValue(oldDigits, 10);
        if (oldMagnitude == null)
            return (negative ? "-" : "") + Long.toUnsignedString(largestUnsignedValue);
        boolean magnitudeDecreases = amount < 0 ^ negative;
        long newMagnitude = magnitudeDecreases ? oldMagnitude - Math.abs(amount) :
                oldMagnitude + Math.abs(amount);
        if (magnitudeDecreases && Long.compareUnsigned(newMagnitude, oldMagnitude) > 0) {
            newMagnitude = -newMagnitude;
            negative = !negative;
        }
        else if (!magnitudeDecreases && Long.compareUnsigned(newMagnitude, oldMagnitude) < 0) {
            newMagnitude = ~newMagnitude;
            negative = !negative;
        }
        String newDigits = Long.toUnsignedString(newMagnitude);
        if (oldDigits.length() > 1 && oldDigits.startsWith("0"))
            newDigits = "0".repeat(Math.max(0, oldDigits.length() - newDigits.length())) +
                        newDigits;
        return (negative && newMagnitude != 0 ? "-" : "") + newDigits;
    }

    private static String addToUnsignedNumber(String oldNumber, long amount) {
        boolean hexadecimal =
                Character.toLowerCase(oldNumber.charAt(radixPrefixLength - 1)) == 'x';
        String oldDigits = oldNumber.substring(radixPrefixLength);
        Long oldValue = unsignedValue(oldDigits, hexadecimal ? 16 : 2);
        long newValue = oldValue == null ? largestUnsignedValue : oldValue + amount;
        String newDigits = hexadecimal ? Long.toHexString(newValue) : Long.toBinaryString(newValue);
        for (int digitIndex = oldDigits.length() - 1; digitIndex >= 0; digitIndex--) {
            if (Character.isLetter(oldDigits.charAt(digitIndex))) {
                if (Character.isUpperCase(oldDigits.charAt(digitIndex)))
                    newDigits = newDigits.toUpperCase();
                break;
            }
        }
        return oldNumber.substring(0, radixPrefixLength) +
               "0".repeat(Math.max(0, oldDigits.length() - newDigits.length())) + newDigits;
    }

    /** Null when the digits go past the largest unsigned 64-bit value. */
    private static Long unsignedValue(String digits, int radix) {
        try {
            return Long.parseUnsignedLong(digits, radix);
        }
        catch (NumberFormatException e) {
            return null;
        }
    }

}
