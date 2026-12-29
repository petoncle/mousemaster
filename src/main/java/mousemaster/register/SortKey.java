package mousemaster.register;

public enum SortKey {
    TEXT,
    NUMBER;

    public static SortKey fromString(String value) {
        return switch (value) {
            case "text" -> TEXT;
            case "number" -> NUMBER;
            default -> throw new IllegalArgumentException(
                    "Invalid sort key: " + value + ", must be 'text' or 'number'");
        };
    }
}
