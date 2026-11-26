package mousemaster;

public enum MatchSyntax {
    LITERAL,
    REGULAR_EXPRESSION;

    public static MatchSyntax fromString(String value) {
        return switch (value) {
            case "literal" -> LITERAL;
            case "regular-expression" -> REGULAR_EXPRESSION;
            default -> throw new IllegalArgumentException(
                    "Invalid match syntax: " + value +
                    ", must be 'literal' or 'regular-expression'");
        };
    }
}
