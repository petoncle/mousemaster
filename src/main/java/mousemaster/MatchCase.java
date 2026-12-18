package mousemaster;

public enum MatchCase {
    SMART,
    EXACT,
    IGNORE;

    public static MatchCase fromString(String value) {
        return switch (value) {
            case "smart" -> SMART;
            case "exact" -> EXACT;
            case "ignore" -> IGNORE;
            default -> throw new IllegalArgumentException(
                    "Invalid match case: " + value + ", must be 'smart', 'exact' or 'ignore'");
        };
    }
}
