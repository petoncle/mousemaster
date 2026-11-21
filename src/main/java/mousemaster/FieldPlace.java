package mousemaster;

public enum FieldPlace {
    CHARACTER_LEFT, CHARACTER_RIGHT, WORD_LEFT, WORD_RIGHT, START, END;

    public static FieldPlace fromString(String value) {
        return switch (value) {
            case "character-left" -> CHARACTER_LEFT;
            case "character-right" -> CHARACTER_RIGHT;
            case "word-left" -> WORD_LEFT;
            case "word-right" -> WORD_RIGHT;
            case "start" -> START;
            case "end" -> END;
            default -> throw new IllegalArgumentException("Invalid field place: " + value +
                    ", must be character-left, character-right, word-left, word-right, start" +
                    " or end");
        };
    }
}
