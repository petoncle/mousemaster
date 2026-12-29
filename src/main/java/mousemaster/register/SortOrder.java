package mousemaster.register;

public enum SortOrder {
    ASCENDING,
    DESCENDING;

    public static SortOrder fromString(String value) {
        return switch (value) {
            case "ascending" -> ASCENDING;
            case "descending" -> DESCENDING;
            default -> throw new IllegalArgumentException(
                    "Invalid sort order: " + value + ", must be 'ascending' or 'descending'");
        };
    }
}
