package mousemaster;

import mousemaster.HintMeshType.OcrUnit;
import mousemaster.platform.TextRecognizer.Word;
import mousemaster.platform.UiAutomation.UiElement;

import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The containers of the words that a TextRecognizer finds, and their characters in the order of
 * the text. A place is the center of a character, from the character nearest to the point.
 */
public class RecognizedText {

    public record TextCharacter(String text, Rectangle rectangle, int lineIndex,
                                boolean longWordStart, boolean keyword, boolean sentenceStart) {
    }

    private static final Pattern sentenceEnd = Pattern.compile("[.!?][)\\]\"']*$");

    private final List<TextContainer> containers;
    private final List<List<Word>> lines;
    private final List<TextCharacter> characters = new ArrayList<>();

    public RecognizedText(List<TextContainer> containers) {
        this.containers = containers;
        lines = containers.stream().flatMap(container -> container.lines().stream()).toList();
        int lineIndex = 0;
        for (TextContainer container : containers) {
            boolean sentenceStart = true;
            for (List<Word> line : container.lines()) {
                for (Word word : line) {
                    BreakIterator characterBreaks = BreakIterator.getCharacterInstance();
                    characterBreaks.setText(word.text());
                    int characterStart = characterBreaks.first();
                    for (int characterIndex = 0;
                         characterIndex < word.characterRectangles().size(); characterIndex++) {
                        int characterEnd = characterBreaks.next();
                        int codePoint = word.text().codePointAt(characterStart);
                        characters.add(new TextCharacter(
                                word.text().substring(characterStart, characterEnd),
                                word.characterRectangles().get(characterIndex), lineIndex,
                                characterIndex == 0,
                                Character.isLetterOrDigit(codePoint) || codePoint == '_',
                                characterIndex == 0 && sentenceStart));
                        characterStart = characterEnd;
                    }
                    sentenceStart = sentenceEnd.matcher(word.text()).find();
                }
                lineIndex++;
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

    public Point nextUnitStartCenter(OcrUnit ocrUnit, Point point) {
        int pointEndCharacterIndex = pointEndCharacterIndex(ocrUnit, point);
        int characterIndex = pointEndCharacterIndex;
        while (nextCharacterInSameUnit(ocrUnit, characterIndex))
            characterIndex++;
        // As in vim, w on the last word goes to its last character.
        if (characterIndex == characters.size() - 1 && characterIndex > pointEndCharacterIndex)
            return characterCenter(characterIndex);
        return characterCenter(characterIndex + 1);
    }

    public Point previousUnitStartCenter(OcrUnit ocrUnit, Point point) {
        int characterIndex = pointStartCharacterIndex(ocrUnit, point) - 1;
        while (characterIndex > 0 && nextCharacterInSameUnit(ocrUnit, characterIndex - 1))
            characterIndex--;
        return characterCenter(characterIndex);
    }

    public Point nextUnitEndCenter(OcrUnit ocrUnit, Point point) {
        int characterIndex = pointEndCharacterIndex(ocrUnit, point) + 1;
        while (nextCharacterInSameUnit(ocrUnit, characterIndex))
            characterIndex++;
        return characterCenter(characterIndex);
    }

    public Point previousUnitEndCenter(OcrUnit ocrUnit, Point point) {
        int pointStartCharacterIndex = pointStartCharacterIndex(ocrUnit, point);
        int characterIndex = pointStartCharacterIndex;
        while (characterIndex > 0 && nextCharacterInSameUnit(ocrUnit, characterIndex - 1))
            characterIndex--;
        // As in vim, ge on the first word goes to its first character.
        if (characterIndex == 0 && pointStartCharacterIndex > 0)
            return characterCenter(0);
        return characterCenter(characterIndex - 1);
    }

    public Point lineStartCenter(Point point) {
        return characterCenter(lineStartCharacterIndex(nearestCharacterIndex(point)));
    }

    public Point lineEndCenter(Point point) {
        return characterCenter(lineEndCharacterIndex(nearestCharacterIndex(point)));
    }

    /**
     * The first character of the line that ends past the horizontal middle of the line: the
     * middle column of a line of a fixed width font, as gM of vim.
     */
    public Point lineMiddleCenter(Point point) {
        if (characters.isEmpty())
            return null;
        int lineStartCharacterIndex = lineStartCharacterIndex(nearestCharacterIndex(point));
        int lineEndCharacterIndex = lineEndCharacterIndex(lineStartCharacterIndex);
        Rectangle first = characters.get(lineStartCharacterIndex).rectangle();
        Rectangle last = characters.get(lineEndCharacterIndex).rectangle();
        double middleX = (first.x() + last.x() + last.width()) / 2.0;
        int characterIndex = lineStartCharacterIndex;
        while (characterIndex < lineEndCharacterIndex) {
            Rectangle rectangle = characters.get(characterIndex).rectangle();
            if (rectangle.x() + rectangle.width() > middleX)
                break;
            characterIndex++;
        }
        return characterCenter(characterIndex);
    }

    public Point firstLineStartCenter() {
        return characterCenter(0);
    }

    /** The first character of the middle line, as M of vim: the second of four lines. */
    public Point middleLineStartCenter() {
        int middleLineIndex = (lines.size() - 1) / 2;
        for (int characterIndex = 0; characterIndex < characters.size(); characterIndex++)
            if (characters.get(characterIndex).lineIndex() == middleLineIndex)
                return characterCenter(characterIndex);
        return null;
    }

    public Point lastLineStartCenter() {
        return characterCenter(lineStartCharacterIndex(characters.size() - 1));
    }

    public Point lastCharacterCenter() {
        return characterCenter(characters.size() - 1);
    }

    /** As ) of vim: the first character of the next sentence, or else the last character. */
    public Point nextSentenceStartCenter(Point point) {
        int nearestCharacterIndex = nearestCharacterIndex(point);
        for (int characterIndex = nearestCharacterIndex + 1; characterIndex < characters.size();
             characterIndex++)
            if (characters.get(characterIndex).sentenceStart())
                return characterCenter(characterIndex);
        return nearestCharacterIndex < characters.size() - 1 ?
                characterCenter(characters.size() - 1) : null;
    }

    public Point previousSentenceStartCenter(Point point) {
        for (int characterIndex = nearestCharacterIndex(point) - 1; characterIndex >= 0;
             characterIndex--)
            if (characters.get(characterIndex).sentenceStart())
                return characterCenter(characterIndex);
        return null;
    }

    private int lineStartCharacterIndex(int characterIndex) {
        while (characterIndex > 0 && nextCharacterInSameLine(characterIndex - 1))
            characterIndex--;
        return characterIndex;
    }

    private int lineEndCharacterIndex(int characterIndex) {
        while (nextCharacterInSameLine(characterIndex))
            characterIndex++;
        return characterIndex;
    }

    /** With the line unit, the point is its whole line. */
    private int pointStartCharacterIndex(OcrUnit ocrUnit, Point point) {
        int characterIndex = nearestCharacterIndex(point);
        return ocrUnit == OcrUnit.LINE ? lineStartCharacterIndex(characterIndex) : characterIndex;
    }

    private int pointEndCharacterIndex(OcrUnit ocrUnit, Point point) {
        int characterIndex = nearestCharacterIndex(point);
        return ocrUnit == OcrUnit.LINE ? lineEndCharacterIndex(characterIndex) : characterIndex;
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
