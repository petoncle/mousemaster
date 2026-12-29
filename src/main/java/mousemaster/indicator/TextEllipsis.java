package mousemaster.indicator;

public enum TextEllipsis {
    NONE,
    START,
    MIDDLE,
    END;

    public static TextEllipsis fromString(String value) {
        return switch (value) {
            case "none" -> NONE;
            case "start" -> START;
            case "middle" -> MIDDLE;
            case "end" -> END;
            default -> throw new IllegalArgumentException(
                    "Invalid text ellipsis: " + value +
                    ", must be 'none', 'start', 'middle' or 'end'");
        };
    }
}
