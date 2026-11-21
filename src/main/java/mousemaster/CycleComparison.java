package mousemaster;

public enum CycleComparison {
    HOTSPOT, CELL;

    public static CycleComparison fromString(String value) {
        return switch (value) {
            case "hotspot" -> HOTSPOT;
            case "cell" -> CELL;
            default -> throw new IllegalArgumentException(
                    "Invalid cycle-comparison: " + value + ", must be 'hotspot' or 'cell'");
        };
    }
}
