package mousemaster.hint;

public enum HintFilter {
    NONE, MATCHES;

    public static HintFilter fromString(String value) {
        return switch (value) {
            case "none" -> NONE;
            case "matches" -> MATCHES;
            default -> throw new IllegalArgumentException(
                    "Invalid filter: " + value + ", must be 'none' or 'matches'");
        };
    }
}
