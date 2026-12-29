package mousemaster.register;

/** What the text of a field has to be: isfieldinvalid is pressed while it is not. */
public enum FieldSyntax {
    TEXT,
    MACRO_OUTPUT;

    public static FieldSyntax fromString(String value) {
        return switch (value) {
            case "text" -> TEXT;
            case "macro-output" -> MACRO_OUTPUT;
            default -> throw new IllegalArgumentException(
                    "Invalid field syntax: " + value + ", must be 'text' or 'macro-output'");
        };
    }
}
