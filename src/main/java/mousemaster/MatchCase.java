package mousemaster;

public enum MatchCase {
    LETTER,
    EXACT,
    IGNORE;

    public static MatchCase fromString(String value) {
        return switch (value) {
            case "letter" -> LETTER;
            case "exact" -> EXACT;
            case "ignore" -> IGNORE;
            default -> throw new IllegalArgumentException(
                    "Invalid match case: " + value + ", must be 'letter', 'exact' or 'ignore'");
        };
    }
}
