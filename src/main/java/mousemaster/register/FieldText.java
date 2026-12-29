package mousemaster.register;

import mousemaster.ocr.RecognizedText;
import mousemaster.ocr.RecognizedText.TextObject;

import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;

public record FieldText(String text, int caretIndex, int rangeOtherEndIndex) {

    public FieldText write(String typedText) {
        int rangeStartIndex = Math.min(caretIndex, rangeOtherEndIndex);
        int newCaretIndex = rangeStartIndex + typedText.length();
        return new FieldText(text.substring(0, rangeStartIndex) + typedText +
                             text.substring(Math.max(caretIndex, rangeOtherEndIndex)),
                newCaretIndex, newCaretIndex);
    }

    /** Writes the text without its start when the word before the range already has it. */
    public FieldText complete(String completedText) {
        int rangeStartIndex = Math.min(caretIndex, rangeOtherEndIndex);
        int wordStartIndex = rangeStartIndex;
        while (wordStartIndex > 0 &&
               RecognizedText.keyword(text.codePointBefore(wordStartIndex)))
            wordStartIndex = text.offsetByCodePoints(wordStartIndex, -1);
        String typedStart = text.substring(wordStartIndex, rangeStartIndex);
        return write(completedText.startsWith(typedStart) ?
                completedText.substring(typedStart.length()) : completedText);
    }

    public String rangeText() {
        return text.substring(Math.min(caretIndex, rangeOtherEndIndex),
                Math.max(caretIndex, rangeOtherEndIndex));
    }

    public FieldText deleteTo(int index) {
        if (caretIndex != rangeOtherEndIndex)
            return write("");
        return new FieldText(text, caretIndex, index).write("");
    }

    public FieldText moveCaretTo(int index, TextObject textObject, boolean rangeEnabled) {
        if (!rangeEnabled && caretIndex != rangeOtherEndIndex &&
            textObject == TextObject.CHARACTER && index != caretIndex)
            index = index < caretIndex ? Math.min(caretIndex, rangeOtherEndIndex) :
                    Math.max(caretIndex, rangeOtherEndIndex);
        return new FieldText(text, index, rangeEnabled ? rangeOtherEndIndex : index);
    }

    public int nextObjectStartIndex(TextObject textObject, int multiplier) {
        return objectStartIndexes(textObject).stream()
                                             .filter(startIndex -> startIndex > caretIndex)
                                             .skip(Math.max(1, multiplier) - 1)
                                             .findFirst()
                                             .orElse(text.length());
    }

    public int previousObjectStartIndex(TextObject textObject, int multiplier) {
        return objectStartIndexes(textObject).reversed()
                                             .stream()
                                             .filter(startIndex -> startIndex < caretIndex)
                                             .skip(Math.max(1, multiplier) - 1)
                                             .findFirst()
                                             .orElse(0);
    }

    public int nextObjectEndIndex(TextObject textObject, int multiplier) {
        return objectEndIndexes(textObject).stream()
                                           .filter(endIndex -> endIndex > caretIndex)
                                           .skip(Math.max(1, multiplier) - 1)
                                           .findFirst()
                                           .orElse(text.length());
    }

    public int previousObjectEndIndex(TextObject textObject, int multiplier) {
        return objectEndIndexes(textObject).reversed()
                                           .stream()
                                           .filter(endIndex -> endIndex < caretIndex)
                                           .skip(Math.max(1, multiplier) - 1)
                                           .findFirst()
                                           .orElse(0);
    }

    public int objectStartIndex(TextObject textObject, int multiplier) {
        int objectIndex = objectIndex(textObject, multiplier);
        return objectIndex < 0 ? caretIndex : objectStartIndexes(textObject).get(objectIndex);
    }

    public int objectEndIndex(TextObject textObject, int multiplier) {
        int objectIndex = objectIndex(textObject, multiplier);
        return objectIndex < 0 ? caretIndex : objectEndIndexes(textObject).get(objectIndex);
    }

    /**
     * The n-th object, where the first is the object after the caret, or else the object before
     * it. -1 if there is none.
     */
    private int objectIndex(TextObject textObject, int multiplier) {
        List<Integer> startIndexes = objectStartIndexes(textObject);
        List<Integer> endIndexes = objectEndIndexes(textObject);
        int caretObjectIndex = endIndexes.indexOf(caretIndex);
        for (int objectIndex = 0; objectIndex < startIndexes.size(); objectIndex++)
            if (startIndexes.get(objectIndex) <= caretIndex &&
                caretIndex < endIndexes.get(objectIndex)) {
                caretObjectIndex = objectIndex;
                break;
            }
        return caretObjectIndex < 0 ? -1 : Math.min(caretObjectIndex + Math.max(1, multiplier) - 1,
                startIndexes.size() - 1);
    }

    private List<Integer> objectStartIndexes(TextObject textObject) {
        List<String> characters = characters();
        List<Integer> startIndexes = new ArrayList<>();
        int index = 0;
        for (int characterIndex = 0; characterIndex < characters.size(); characterIndex++) {
            if (objectStart(textObject, characters, characterIndex))
                startIndexes.add(index);
            index += characters.get(characterIndex).length();
        }
        return startIndexes;
    }

    private List<Integer> objectEndIndexes(TextObject textObject) {
        List<String> characters = characters();
        List<Integer> endIndexes = new ArrayList<>();
        int index = 0;
        for (int characterIndex = 0; characterIndex < characters.size(); characterIndex++) {
            index += characters.get(characterIndex).length();
            if (objectEnd(textObject, characters, characterIndex))
                endIndexes.add(index);
        }
        return endIndexes;
    }

    private List<String> characters() {
        BreakIterator characterBreaks = BreakIterator.getCharacterInstance();
        characterBreaks.setText(text);
        List<String> characters = new ArrayList<>();
        for (int startIndex = characterBreaks.first(), endIndex = characterBreaks.next();
             endIndex != BreakIterator.DONE;
             startIndex = endIndex, endIndex = characterBreaks.next())
            characters.add(text.substring(startIndex, endIndex));
        return characters;
    }

    private static boolean objectStart(TextObject textObject, List<String> characters,
                                       int characterIndex) {
        boolean longWordStart = !blank(characters, characterIndex) &&
                                (characterIndex == 0 || blank(characters, characterIndex - 1));
        return switch (textObject) {
            case CHARACTER -> true;
            case WORD -> longWordStart || !blank(characters, characterIndex) &&
                                          keyword(characters, characterIndex - 1) !=
                                          keyword(characters, characterIndex);
            case LONG_WORD -> longWordStart;
            case SENTENCE -> longWordStart && sentenceStart(characters, characterIndex);
            case LINE -> characterIndex == 0;
            case PARAGRAPH, GAP, BLOCK -> false;
        };
    }

    private static boolean objectEnd(TextObject textObject, List<String> characters,
                                     int characterIndex) {
        boolean longWordEnd = !blank(characters, characterIndex) &&
                              (characterIndex == characters.size() - 1 ||
                               blank(characters, characterIndex + 1));
        return switch (textObject) {
            case CHARACTER -> true;
            case WORD -> longWordEnd || !blank(characters, characterIndex) &&
                                        keyword(characters, characterIndex + 1) !=
                                        keyword(characters, characterIndex);
            case LONG_WORD -> longWordEnd;
            case SENTENCE -> {
                int nextIndex = characterIndex + 1;
                while (nextIndex < characters.size() && blank(characters, nextIndex))
                    nextIndex++;
                yield longWordEnd && (nextIndex == characters.size() ||
                                      sentenceStart(characters, nextIndex));
            }
            case LINE -> characterIndex == characters.size() - 1;
            case PARAGRAPH, GAP, BLOCK -> false;
        };
    }

    /** The first long word starts a sentence, and so does each long word after a sentence end. */
    private static boolean sentenceStart(List<String> characters, int longWordStartIndex) {
        int endIndex = longWordStartIndex;
        while (endIndex > 0 && blank(characters, endIndex - 1))
            endIndex--;
        int startIndex = endIndex;
        while (startIndex > 0 && !blank(characters, startIndex - 1))
            startIndex--;
        return startIndex == endIndex || RecognizedText.sentenceEnd.matcher(
                String.join("", characters.subList(startIndex, endIndex))).find();
    }

    private static boolean blank(List<String> characters, int characterIndex) {
        return Character.isWhitespace(characters.get(characterIndex).codePointAt(0));
    }

    private static boolean keyword(List<String> characters, int characterIndex) {
        return RecognizedText.keyword(characters.get(characterIndex).codePointAt(0));
    }
}
