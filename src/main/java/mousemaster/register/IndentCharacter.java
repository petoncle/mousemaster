package mousemaster.register;

public enum IndentCharacter {
    TAB,
    SPACE;

    public static IndentCharacter fromString(String value) {
        return switch (value) {
            case "tab" -> TAB;
            case "space" -> SPACE;
            default -> throw new IllegalArgumentException(
                    "Invalid indent character: " + value + ", must be 'tab' or 'space'");
        };
    }
}
