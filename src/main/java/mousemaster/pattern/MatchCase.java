package mousemaster.pattern;

public enum MatchCase {
    EXACT_IF_UPPERCASE,
    EXACT,
    IGNORE;

    public static MatchCase fromString(String value) {
        return switch (value) {
            case "exact-if-uppercase" -> EXACT_IF_UPPERCASE;
            case "exact" -> EXACT;
            case "ignore" -> IGNORE;
            default -> throw new IllegalArgumentException(
                    "Invalid match case: " + value + ", must be 'exact-if-uppercase', 'exact' or 'ignore'");
        };
    }
}
