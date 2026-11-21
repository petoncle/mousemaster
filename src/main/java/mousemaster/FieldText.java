package mousemaster;

import java.text.BreakIterator;

public record FieldText(String text, int caretIndex, int rangeOtherEndIndex) {

    public FieldText write(String typedText) {
        int rangeStartIndex = Math.min(caretIndex, rangeOtherEndIndex);
        int newCaretIndex = rangeStartIndex + typedText.length();
        return new FieldText(text.substring(0, rangeStartIndex) + typedText +
                             text.substring(Math.max(caretIndex, rangeOtherEndIndex)),
                newCaretIndex, newCaretIndex);
    }

    public String rangeText() {
        return text.substring(Math.min(caretIndex, rangeOtherEndIndex),
                Math.max(caretIndex, rangeOtherEndIndex));
    }

    public FieldText deleteTo(FieldPlace place) {
        if (caretIndex != rangeOtherEndIndex)
            return write("");
        return new FieldText(text, caretIndex, index(place)).write("");
    }

    public FieldText moveCaretTo(FieldPlace place, boolean rangeEnabled) {
        if (!rangeEnabled && caretIndex != rangeOtherEndIndex &&
            (place == FieldPlace.CHARACTER_LEFT || place == FieldPlace.CHARACTER_RIGHT)) {
            int rangeEndIndex = place == FieldPlace.CHARACTER_LEFT ?
                    Math.min(caretIndex, rangeOtherEndIndex) :
                    Math.max(caretIndex, rangeOtherEndIndex);
            return new FieldText(text, rangeEndIndex, rangeEndIndex);
        }
        int placeIndex = index(place);
        return new FieldText(text, placeIndex, rangeEnabled ? rangeOtherEndIndex : placeIndex);
    }

    private int index(FieldPlace place) {
        BreakIterator characterBreaks = BreakIterator.getCharacterInstance();
        characterBreaks.setText(text);
        BreakIterator wordBreaks = BreakIterator.getWordInstance();
        wordBreaks.setText(text);
        return switch (place) {
            case CHARACTER_LEFT -> Math.max(0, characterBreaks.preceding(caretIndex));
            case CHARACTER_RIGHT -> {
                int characterEndIndex = characterBreaks.following(caretIndex);
                yield characterEndIndex == BreakIterator.DONE ? text.length() :
                        characterEndIndex;
            }
            case WORD_LEFT -> {
                int wordStartIndex = 0;
                for (int startIndex = wordBreaks.first(), endIndex = wordBreaks.next();
                     endIndex != BreakIterator.DONE && startIndex < caretIndex;
                     startIndex = endIndex, endIndex = wordBreaks.next())
                    if (Character.isLetterOrDigit(text.codePointAt(startIndex)))
                        wordStartIndex = startIndex;
                yield wordStartIndex;
            }
            case WORD_RIGHT -> {
                for (int startIndex = wordBreaks.first(), endIndex = wordBreaks.next();
                     endIndex != BreakIterator.DONE;
                     startIndex = endIndex, endIndex = wordBreaks.next())
                    if (endIndex > caretIndex &&
                        Character.isLetterOrDigit(text.codePointAt(startIndex)))
                        yield endIndex;
                yield text.length();
            }
            case START -> 0;
            case END -> text.length();
        };
    }
}
