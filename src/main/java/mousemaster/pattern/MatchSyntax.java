package mousemaster.pattern;

public enum MatchSyntax {
    LITERAL,
    REGULAR_EXPRESSION,
    WORD_STARTS;

    public static MatchSyntax fromString(String value) {
        return switch (value) {
            case "literal" -> LITERAL;
            case "regular-expression" -> REGULAR_EXPRESSION;
            case "word-starts" -> WORD_STARTS;
            default -> throw new IllegalArgumentException(
                    "Invalid match syntax: " + value +
                    ", must be 'literal', 'regular-expression' or 'word-starts'");
        };
    }
}
