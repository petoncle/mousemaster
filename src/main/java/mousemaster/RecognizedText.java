package mousemaster;

import mousemaster.HintMeshType.OcrUnit;
import mousemaster.platform.TextRecognizer.Word;
import mousemaster.platform.UiAutomation.UiElement;

import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;

/**
 * The containers of the words that a TextRecognizer finds, and their characters in the order of
 * the text. A place is the center of a character, from the character nearest to the point.
 */
public class RecognizedText {

    public record TextCharacter(String text, Rectangle rectangle, int lineIndex,
                                boolean longWordStart, boolean keyword) {
    }

    private final List<TextContainer> containers;
    private final List<List<Word>> lines;
    private final List<TextCharacter> characters = new ArrayList<>();

    public RecognizedText(List<TextContainer> containers) {
        this.containers = containers;
        lines = containers.stream().flatMap(container -> container.lines().stream()).toList();
        for (int lineIndex = 0; lineIndex < lines.size(); lineIndex++) {
            for (Word word : lines.get(lineIndex)) {
                BreakIterator characterBreaks = BreakIterator.getCharacterInstance();
                characterBreaks.setText(word.text());
                int characterStart = characterBreaks.first();
                for (int characterIndex = 0; characterIndex < word.characterRectangles().size();
                     characterIndex++) {
                    int characterEnd = characterBreaks.next();
                    int codePoint = word.text().codePointAt(characterStart);
                    characters.add(new TextCharacter(
                            word.text().substring(characterStart, characterEnd),
                            word.characterRectangles().get(characterIndex), lineIndex,
                            characterIndex == 0,
                            Character.isLetterOrDigit(codePoint) || codePoint == '_'));
                    characterStart = characterEnd;
                }
            }
        }
    }

    public List<TextContainer> containers() {
        return containers;
    }

    /** A word is letters, digits and _, or other characters. */
    public List<UiElement> elements(OcrUnit ocrUnit) {
        List<UiElement> elements = new ArrayList<>();
        switch (ocrUnit) {
            case CHARACTER -> {
                for (TextCharacter character : characters)
                    elements.add(new UiElement(character.rectangle()));
            }
            case WORD -> {
                int wordStartCharacterIndex = 0;
                for (int characterIndex = 0; characterIndex < characters.size();
                     characterIndex++) {
                    if (nextCharacterInSameWord(characterIndex))
                        continue;
                    Rectangle first = characters.get(wordStartCharacterIndex).rectangle();
                    Rectangle last = characters.get(characterIndex).rectangle();
                    elements.add(new UiElement(new Rectangle(first.x(), first.y(),
                            last.x() + last.width() - first.x(), first.height())));
                    wordStartCharacterIndex = characterIndex + 1;
                }
            }
            case LONG_WORD -> {
                for (List<Word> line : lines)
                    for (Word word : line)
                        elements.add(new UiElement(word.rectangle()));
            }
            case LINE -> {
                for (List<Word> line : lines)
                    elements.add(new UiElement(Rectangle.union(
                            line.stream().map(Word::rectangle).toList())));
            }
        }
        return elements;
    }

    /** The characters of the unit of the character nearest to the point. */
    public List<TextCharacter> unitCharacters(OcrUnit ocrUnit, Point point) {
        if (characters.isEmpty())
            return List.of();
        int nearestCharacterIndex = nearestCharacterIndex(point);
        int startCharacterIndex = nearestCharacterIndex;
        while (startCharacterIndex > 0 &&
               nextCharacterInSameUnit(ocrUnit, startCharacterIndex - 1))
            startCharacterIndex--;
        int endCharacterIndex = nearestCharacterIndex;
        while (nextCharacterInSameUnit(ocrUnit, endCharacterIndex))
            endCharacterIndex++;
        return characters.subList(startCharacterIndex, endCharacterIndex + 1);
    }

    public Point nextCharacterCenter(Point point) {
        return characterCenter(nearestCharacterIndex(point) + 1);
    }

    public Point previousCharacterCenter(Point point) {
        return characterCenter(nearestCharacterIndex(point) - 1);
    }

    public Point nextWordStartCenter(Point point) {
        int nearestCharacterIndex = nearestCharacterIndex(point);
        int characterIndex = nearestCharacterIndex;
        while (nextCharacterInSameWord(characterIndex))
            characterIndex++;
        // As in vim, w on the last word goes to its last character.
        if (characterIndex == characters.size() - 1 && characterIndex > nearestCharacterIndex)
            return characterCenter(characterIndex);
        return characterCenter(characterIndex + 1);
    }

    public Point previousWordStartCenter(Point point) {
        int characterIndex = nearestCharacterIndex(point) - 1;
        while (characterIndex > 0 && nextCharacterInSameWord(characterIndex - 1))
            characterIndex--;
        return characterCenter(characterIndex);
    }

    public Point nextWordEndCenter(Point point) {
        int characterIndex = nearestCharacterIndex(point) + 1;
        while (nextCharacterInSameWord(characterIndex))
            characterIndex++;
        return characterCenter(characterIndex);
    }

    public Point previousWordEndCenter(Point point) {
        int nearestCharacterIndex = nearestCharacterIndex(point);
        int characterIndex = nearestCharacterIndex;
        while (characterIndex > 0 && nextCharacterInSameWord(characterIndex - 1))
            characterIndex--;
        // As in vim, ge on the first word goes to its first character.
        if (characterIndex == 0 && nearestCharacterIndex > 0)
            return characterCenter(0);
        return characterCenter(characterIndex - 1);
    }

    public Point lineStartCenter(Point point) {
        int characterIndex = nearestCharacterIndex(point);
        while (characterIndex > 0 && nextCharacterInSameLine(characterIndex - 1))
            characterIndex--;
        return characterCenter(characterIndex);
    }

    public Point lineEndCenter(Point point) {
        int characterIndex = nearestCharacterIndex(point);
        while (nextCharacterInSameLine(characterIndex))
            characterIndex++;
        return characterCenter(characterIndex);
    }

    private int nearestCharacterIndex(Point point) {
        int nearestCharacterIndex = 0;
        double nearestDistance = Double.MAX_VALUE;
        for (int characterIndex = 0; characterIndex < characters.size(); characterIndex++) {
            Point nearestPixel = characters.get(characterIndex).rectangle()
                                           .nearestPixel(point.x(), point.y());
            double distance = Math.hypot(nearestPixel.x() - point.x(),
                    nearestPixel.y() - point.y());
            if (distance < nearestDistance) {
                nearestCharacterIndex = characterIndex;
                nearestDistance = distance;
            }
        }
        return nearestCharacterIndex;
    }

    /** Null past the first or the last character. */
    private Point characterCenter(int characterIndex) {
        if (characterIndex < 0 || characterIndex >= characters.size())
            return null;
        return characters.get(characterIndex).rectangle().center();
    }

    private boolean nextCharacterInSameWord(int characterIndex) {
        if (characterIndex + 1 >= characters.size())
            return false;
        TextCharacter nextCharacter = characters.get(characterIndex + 1);
        return !nextCharacter.longWordStart() &&
               nextCharacter.keyword() == characters.get(characterIndex).keyword();
    }

    private boolean nextCharacterInSameLine(int characterIndex) {
        return characterIndex + 1 < characters.size() &&
               characters.get(characterIndex + 1).lineIndex() ==
               characters.get(characterIndex).lineIndex();
    }

    private boolean nextCharacterInSameUnit(OcrUnit ocrUnit, int characterIndex) {
        return switch (ocrUnit) {
            case CHARACTER -> false;
            case WORD -> nextCharacterInSameWord(characterIndex);
            case LONG_WORD -> characterIndex + 1 < characters.size() &&
                              !characters.get(characterIndex + 1).longWordStart();
            case LINE -> nextCharacterInSameLine(characterIndex);
        };
    }

}
