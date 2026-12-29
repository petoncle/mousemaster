package mousemaster.screen;

public enum RectangleEdge {
    TOP,
    RIGHT,
    BOTTOM,
    LEFT;

    public static RectangleEdge fromString(String value) {
        return switch (value) {
            case "top" -> TOP;
            case "right" -> RIGHT;
            case "bottom" -> BOTTOM;
            case "left" -> LEFT;
            default -> throw new IllegalArgumentException(
                    "Invalid edge: " + value + ", must be 'top', 'right', 'bottom' or 'left'");
        };
    }
}
