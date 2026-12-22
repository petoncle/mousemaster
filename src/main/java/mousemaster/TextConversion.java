package mousemaster;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public enum TextConversion {

    UPPERCASE, LOWERCASE, TOGGLE_CASE, ROT13, INCREMENT_NUMBER, DECREMENT_NUMBER;

    /** A minus before 0x or 0b is no sign: vim reads a hexadecimal or binary number unsigned. */
    private static final Pattern numberPattern =
            Pattern.compile("0[xX][0-9a-fA-F]+|0[bB][01]+|" +
                            "(?:-(?!0[xX][0-9a-fA-F]|0[bB][01]))?\\d+");
    private static final long largestUnsignedValue = 0xFFFF_FFFF_FFFF_FFFFL;
    private static final int latinLetterCount = 26;
    /** The 0x of a hexadecimal number, or the 0b of a binary number. */
    private static final int radixPrefixLength = 2;

    public boolean takesMultiplier() {
        return this == INCREMENT_NUMBER || this == DECREMENT_NUMBER;
    }

    /** Null for a number conversion of a text with no number. */
    public String convert(String text, int multiplier) {
        if (takesMultiplier())
            return addToNumbers(text, this == INCREMENT_NUMBER ? Math.max(1, multiplier) :
                    -Math.max(1, multiplier));
        StringBuilder converted = new StringBuilder();
        text.codePoints().map(this::convertedCodePoint).forEach(converted::appendCodePoint);
        return converted.toString();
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
            case INCREMENT_NUMBER, DECREMENT_NUMBER -> codePoint;
        };
    }

    /** Null when no line has a number. */
    private static String addToNumbers(String text, long amount) {
        String[] lines = text.split("\n", -1);
        boolean changed = false;
        for (int lineIndex = 0; lineIndex < lines.length; lineIndex++) {
            String newLine = addToNumber(lines[lineIndex], amount);
            if (newLine != null) {
                lines[lineIndex] = newLine;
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
