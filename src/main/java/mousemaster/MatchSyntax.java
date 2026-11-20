package mousemaster;

public enum MatchSyntax {
    LITERAL;

    public static MatchSyntax fromString(String value) {
        return switch (value) {
            case "literal" -> LITERAL;
            default -> throw new IllegalArgumentException(
                    "Invalid match syntax: " + value + ", must be 'literal'");
        };
    }
}
