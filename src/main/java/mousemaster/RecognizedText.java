package mousemaster;

import mousemaster.HintMeshType.OcrUnit;
import mousemaster.platform.TextRecognizer.Word;
import mousemaster.platform.UiAutomation.UiElement;

import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntUnaryOperator;
import java.util.regex.Pattern;

public class RecognizedText {

    /**
     * A column is the median character width of the container, from its left edge. The first word of
     * a line starts at its column, and one blank column separates two words of a line.
     */
    public record TextCharacter(String text, Rectangle rectangle, int lineIndex,
                                boolean longWordStart, boolean keyword, boolean sentenceStart,
                                int firstColumn, int lastColumn) {

        public boolean emptyLine() {
            return text.isEmpty();
        }

    }

    public enum BracketPair {

        PARENTHESES("(", ")"),
        SQUARE_BRACKETS("[", "]"),
        BRACES("{", "}");

        private final String opening;
        private final String closing;

        BracketPair(String opening, String closing) {
            this.opening = opening;
            this.closing = closing;
        }

    }

    private static final Pattern sentenceEnd = Pattern.compile("[.!?][)\\]\"']*$");

    private final List<TextContainer> containers;
    private final List<List<Word>> lines;
    private final List<TextCharacter> characters = new ArrayList<>();
    private int lineCount;

    public RecognizedText(List<TextContainer> containers) {
        this.containers = containers;
        lines = containers.stream()
                          .flatMap(container -> container.lines().stream())
                          .filter(line -> !line.isEmpty())
                          .toList();
        for (TextContainer container : containers) {
            List<List<Word>> containerLines =
                    container.lines().stream().filter(line -> !line.isEmpty()).toList();
            List<Rectangle> lineRectangles = containerLines.stream()
                                                           .map(line -> Rectangle.union(
                                                                   line.stream()
                                                                       .map(Word::rectangle)
                                                                       .toList()))
                                                           .toList();
            int smallestLineGap = Integer.MAX_VALUE;
            for (int lineIndex = 1; lineIndex < lineRectangles.size(); lineIndex++)
                smallestLineGap = Math.min(smallestLineGap, Math.max(0,
                        lineGap(lineRectangles.get(lineIndex - 1), lineRectangles.get(lineIndex))));
            int containerLeft = lineRectangles.stream().mapToInt(Rectangle::x).min().orElse(0);
            int[] characterWidths =
                    containerLines.stream()
                                  .flatMap(List::stream)
                                  .flatMap(word -> word.characterRectangles().stream())
                                  .mapToInt(Rectangle::width)
                                  .sorted()
                                  .toArray();
            double columnWidth = Math.max(1, characterWidths[characterWidths.length / 2]);
            boolean sentenceStart = true;
            for (int containerLineIndex = 0; containerLineIndex < containerLines.size();
                 containerLineIndex++) {
                List<Word> line = containerLines.get(containerLineIndex);
                if (containerLineIndex > 0) {
                    Rectangle above = lineRectangles.get(containerLineIndex - 1);
                    int pitch = above.height() + smallestLineGap;
                    int emptyLineCount = lineGap(above, lineRectangles.get(containerLineIndex)) /
                                         Math.max(1, pitch);
                    for (int emptyLineIndex = 1; emptyLineIndex <= emptyLineCount;
                         emptyLineIndex++)
                        characters.add(new TextCharacter("", new Rectangle(containerLeft,
                                above.y() + emptyLineIndex * pitch,
                                line.getFirst().characterRectangles().getFirst().width(),
                                above.height()), lineCount++, true, false, true, 1, 1));
                    if (emptyLineCount > 0)
                        sentenceStart = true;
                }
                int nextColumn = 1;
                for (Word word : line) {
                    BreakIterator characterBreaks = BreakIterator.getCharacterInstance();
                    characterBreaks.setText(word.text());
                    int characterStart = characterBreaks.first();
                    for (int characterIndex = 0;
                         characterIndex < word.characterRectangles().size(); characterIndex++) {
                        int characterEnd = characterBreaks.next();
                        int codePoint = word.text().codePointAt(characterStart);
                        Rectangle rectangle = word.characterRectangles().get(characterIndex);
                        int firstColumn = characterIndex > 0 ? nextColumn :
                                nextColumn == 1 ? (int) Math.round(
                                        (rectangle.x() - containerLeft) / columnWidth) + 1 :
                                        nextColumn + 1;
                        int lastColumn = firstColumn - 1 +
                                (int) Math.max(1, Math.round(rectangle.width() / columnWidth));
                        nextColumn = lastColumn + 1;
                        characters.add(new TextCharacter(
                                word.text().substring(characterStart, characterEnd), rectangle,
                                lineCount, characterIndex == 0,
                                Character.isLetterOrDigit(codePoint) || codePoint == '_',
                                characterIndex == 0 && sentenceStart, firstColumn, lastColumn));
                        characterStart = characterEnd;
                    }
                    sentenceStart = sentenceEnd.matcher(word.text()).find();
                }
                lineCount++;
            }
        }
    }

    private static int lineGap(Rectangle above, Rectangle below) {
        return below.y() - above.y() - above.height();
    }

    public List<TextContainer> containers() {
        return containers;
    }

    /**
     * A word is letters, digits and _, or other characters. With the character unit, each empty
     * line is an element too.
     */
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
                    if (!characters.get(characterIndex).emptyLine())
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

    public List<Rectangle> lineRectangles() {
        List<Rectangle> lineRectangles = new ArrayList<>();
        int lineStartCharacterIndex = 0;
        for (int characterIndex = 0; characterIndex < characters.size(); characterIndex++) {
            if (nextCharacterInSameLine(characterIndex))
                continue;
            lineRectangles.add(Rectangle.union(characters.subList(lineStartCharacterIndex,
                    characterIndex + 1).stream().map(TextCharacter::rectangle).toList()));
            lineStartCharacterIndex = characterIndex + 1;
        }
        return lineRectangles;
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

    public Point lineCharacterCenter(Point point, long characterCount, boolean forward) {
        return movedCharacterCenter(point, characterCount, forward, false);
    }

    public Point nextUnitStartCenter(OcrUnit ocrUnit, Point point, int multiplier) {
        if (ocrUnit == OcrUnit.CHARACTER)
            return movedCharacterCenter(point, Math.max(1, multiplier), true, true);
        return centerAfterSteps(point, Math.max(1, multiplier),
                characterIndex -> nextUnitStartCharacterIndex(ocrUnit, characterIndex));
    }

    public Point previousUnitStartCenter(OcrUnit ocrUnit, Point point, int multiplier) {
        if (ocrUnit == OcrUnit.CHARACTER)
            return movedCharacterCenter(point, Math.max(1, multiplier), false, true);
        return centerAfterSteps(point, Math.max(1, multiplier),
                characterIndex -> previousUnitStartCharacterIndex(ocrUnit, characterIndex));
    }

    public Point nextUnitEndCenter(OcrUnit ocrUnit, Point point, int multiplier) {
        return centerAfterSteps(point, Math.max(1, multiplier),
                characterIndex -> nextUnitEndCharacterIndex(ocrUnit, characterIndex));
    }

    public Point previousUnitEndCenter(OcrUnit ocrUnit, Point point, int multiplier) {
        return centerAfterSteps(point, Math.max(1, multiplier),
                characterIndex -> previousUnitEndCharacterIndex(ocrUnit, characterIndex));
    }

    /** The line of the point is the first line: with a multiplier of 3, the line 2 lines after. */
    public Point lineStartCenter(Point point, int multiplier) {
        return characterCenter(lineStartCharacterIndex(characterIndexAfterSteps(
                nearestCharacterIndex(point), multiplier - 1,
                characterIndex -> nextUnitStartCharacterIndex(OcrUnit.LINE, characterIndex))));
    }

    public Point lineEndCenter(Point point, int multiplier) {
        return characterCenter(lineEndCharacterIndex(characterIndexAfterSteps(
                nearestCharacterIndex(point), multiplier - 1,
                characterIndex -> nextUnitStartCharacterIndex(OcrUnit.LINE, characterIndex))));
    }

    /** As gM of vim: the character at a percent of the columns of the line, 50 by default. */
    public Point lineMiddleCenter(Point point, int multiplier) {
        if (characters.isEmpty())
            return null;
        int lineStartCharacterIndex = lineStartCharacterIndex(nearestCharacterIndex(point));
        TextCharacter last = characters.get(lineEndCharacterIndex(lineStartCharacterIndex));
        int columnIndex =
                percentIndex(multiplier, last.lastColumn());
        return columnIndex < 0 ? null :
                characterCenter(columnCharacterIndex(lineStartCharacterIndex, columnIndex + 1));
    }

    /** As | of vim: the character at a column of the line, the first one by default. */
    public Point lineColumnCenter(Point point, int multiplier) {
        return characterCenter(columnCharacterIndex(
                lineStartCharacterIndex(nearestCharacterIndex(point)), multiplier));
    }

    public Point firstLineStartCenter(int multiplier) {
        return characterCenter(characterIndexAfterSteps(0, multiplier - 1,
                characterIndex -> nextUnitStartCharacterIndex(OcrUnit.LINE, characterIndex)));
    }

    /**
     * As M of vim, and as % of vim with a multiplier: the first character of the line at a percent
     * of the lines, 50 by default. Of four lines, 50 percent is the second.
     */
    public Point middleLineStartCenter(int multiplier) {
        int lineIndex = percentIndex(multiplier, lineCount);
        for (int characterIndex = 0; characterIndex < characters.size(); characterIndex++)
            if (characters.get(characterIndex).lineIndex() == lineIndex)
                return characterCenter(characterIndex);
        return null;
    }

    public Point lastLineStartCenter(int multiplier) {
        return characterCenter(lineStartCharacterIndex(characterIndexAfterSteps(
                characters.size() - 1, multiplier - 1,
                characterIndex -> previousUnitStartCharacterIndex(OcrUnit.LINE, characterIndex))));
    }

    /** As go of vim: the character n, the first one by default. */
    public Point firstCharacterCenter(int multiplier) {
        return characters.isEmpty() ? null : characterCenter(
                movedCharacterIndex(0, Math.max(1, multiplier) - 1, true, true));
    }

    public Point middleCharacterCenter(int multiplier) {
        if (characters.isEmpty())
            return null;
        int characterCount = 1;
        for (int characterIndex = 0; characterIndex < characters.size() - 1; characterIndex++)
            characterCount += characterStepCount(characterIndex);
        int stepCount = percentIndex(multiplier, characterCount);
        return stepCount < 0 ? null :
                characterCenter(movedCharacterIndex(0, stepCount, true, true));
    }

    public Point lastCharacterCenter(int multiplier) {
        return characters.isEmpty() ? null : characterCenter(movedCharacterIndex(
                characters.size() - 1, Math.max(1, multiplier) - 1, false, true));
    }

    private static int percentIndex(int multiplier, int count) {
        int percent = multiplier == 0 ? 50 : multiplier;
        return percent > 100 ? -1 : Math.ceilDiv(percent * count, 100) - 1;
    }

    public Point matchingBracketCenter(Point point) {
        int characterIndex = nearestCharacterIndex(point);
        int lineEndCharacterIndex = lineEndCharacterIndex(characterIndex);
        for (; characterIndex <= lineEndCharacterIndex && characterIndex < characters.size();
             characterIndex++) {
            String text = characters.get(characterIndex).text();
            for (BracketPair bracketPair : BracketPair.values()) {
                if (text.equals(bracketPair.opening))
                    return characterCenter(
                            unmatchedBracketCharacterIndex(characterIndex + 1, bracketPair, true));
                if (text.equals(bracketPair.closing))
                    return characterCenter(
                            unmatchedBracketCharacterIndex(characterIndex - 1, bracketPair, false));
            }
        }
        return null;
    }

    public Point outerStartCenter(BracketPair bracketPair, Point point, int multiplier) {
        return centerAfterSteps(point, Math.max(1, multiplier),
                characterIndex -> unmatchedBracketCharacterIndex(characterIndex - 1, bracketPair,
                        false));
    }

    public Point outerEndCenter(BracketPair bracketPair, Point point, int multiplier) {
        return centerAfterSteps(point, Math.max(1, multiplier),
                characterIndex -> unmatchedBracketCharacterIndex(characterIndex + 1, bracketPair,
                        true));
    }

    /** As } of vim: the first empty line of the next gap, or else the last character. */
    public Point nextGapStartCenter(Point point, int multiplier) {
        return centerAfterAllSteps(point, Math.max(1, multiplier), this::nextGapStartCharacterIndex);
    }

    /** As { of vim: the last empty line of the gap before, or else the first character. */
    public Point previousGapEndCenter(Point point, int multiplier) {
        return centerAfterAllSteps(point, Math.max(1, multiplier), this::previousGapEndCharacterIndex);
    }

    /** As ) of vim: the first character of the next sentence, or else the last character. */
    public Point nextSentenceStartCenter(Point point, int multiplier) {
        return centerAfterAllSteps(point, Math.max(1, multiplier),
                this::nextSentenceStartCharacterIndex);
    }

    public Point previousSentenceStartCenter(Point point, int multiplier) {
        return centerAfterAllSteps(point, Math.max(1, multiplier),
                this::previousSentenceStartCharacterIndex);
    }

    private int characterIndexAfterSteps(int characterIndex, int stepCount, IntUnaryOperator step) {
        for (int stepIndex = 0; stepIndex < stepCount; stepIndex++) {
            int nextCharacterIndex = step.applyAsInt(characterIndex);
            if (nextCharacterIndex < 0)
                break;
            characterIndex = nextCharacterIndex;
        }
        return characterIndex;
    }

    /** Null if the first step finds no character. */
    private Point centerAfterSteps(Point point, int stepCount, IntUnaryOperator step) {
        int characterIndex = nearestCharacterIndex(point);
        int steppedCharacterIndex = characterIndexAfterSteps(characterIndex, stepCount, step);
        return steppedCharacterIndex == characterIndex ? null :
                characterCenter(steppedCharacterIndex);
    }

    /** As ) of vim with a count: null if a step finds no character. */
    private Point centerAfterAllSteps(Point point, int stepCount, IntUnaryOperator step) {
        int characterIndex = nearestCharacterIndex(point);
        for (int stepIndex = 0; stepIndex < stepCount && characterIndex >= 0; stepIndex++)
            characterIndex = step.applyAsInt(characterIndex);
        return characterCenter(characterIndex);
    }

    /** Null if the character does not move. */
    private Point movedCharacterCenter(Point point, long characterCount, boolean forward,
                                       boolean acrossLines) {
        int characterIndex = nearestCharacterIndex(point);
        int movedCharacterIndex =
                movedCharacterIndex(characterIndex, characterCount, forward, acrossLines);
        return movedCharacterIndex == characterIndex ? null : characterCenter(movedCharacterIndex);
    }

    private int movedCharacterIndex(int characterIndex, long characterCount, boolean forward,
                                    boolean acrossLines) {
        int direction = forward ? 1 : -1;
        for (long movedCount = 0; movedCount < characterCount; ) {
            int nextCharacterIndex = characterIndex + direction;
            if (nextCharacterIndex < 0 || nextCharacterIndex >= characters.size() ||
                !acrossLines && characters.get(nextCharacterIndex).lineIndex() !=
                                characters.get(characterIndex).lineIndex())
                break;
            movedCount += characterStepCount(Math.min(characterIndex, nextCharacterIndex));
            characterIndex = nextCharacterIndex;
        }
        return characterIndex;
    }

    private int characterStepCount(int characterIndex) {
        TextCharacter character = characters.get(characterIndex);
        TextCharacter next = characters.get(characterIndex + 1);
        return next.lineIndex() == character.lineIndex() ?
                next.firstColumn() - character.lastColumn() : 1;
    }

    /** The character of the line at the column, or the character after a blank there. */
    private int columnCharacterIndex(int lineStartCharacterIndex, long column) {
        int characterIndex = lineStartCharacterIndex;
        while (nextCharacterInSameLine(characterIndex)) {
            TextCharacter character = characters.get(characterIndex);
            if (character.lastColumn() >= column)
                break;
            characterIndex++;
        }
        return characterIndex;
    }

    /** -1 past the last character. */
    private int nextUnitStartCharacterIndex(OcrUnit ocrUnit, int characterIndex) {
        int pointEndCharacterIndex = pointEndCharacterIndex(ocrUnit, characterIndex);
        int unitEndCharacterIndex = pointEndCharacterIndex;
        while (nextCharacterInSameUnit(ocrUnit, unitEndCharacterIndex))
            unitEndCharacterIndex++;
        // As in vim, w on the last word goes to its last character.
        if (unitEndCharacterIndex == characters.size() - 1 &&
            unitEndCharacterIndex > pointEndCharacterIndex)
            return unitEndCharacterIndex;
        return unitEndCharacterIndex + 1 < characters.size() ? unitEndCharacterIndex + 1 : -1;
    }

    private int previousUnitStartCharacterIndex(OcrUnit ocrUnit, int characterIndex) {
        int unitStartCharacterIndex = pointStartCharacterIndex(ocrUnit, characterIndex) - 1;
        while (unitStartCharacterIndex > 0 &&
               nextCharacterInSameUnit(ocrUnit, unitStartCharacterIndex - 1))
            unitStartCharacterIndex--;
        return unitStartCharacterIndex;
    }

    private int nextUnitEndCharacterIndex(OcrUnit ocrUnit, int characterIndex) {
        int unitEndCharacterIndex = pointEndCharacterIndex(ocrUnit, characterIndex) + 1;
        // As in vim, e goes over an empty line.
        while (ocrUnit != OcrUnit.LINE && unitEndCharacterIndex < characters.size() &&
               characters.get(unitEndCharacterIndex).emptyLine())
            unitEndCharacterIndex++;
        while (nextCharacterInSameUnit(ocrUnit, unitEndCharacterIndex))
            unitEndCharacterIndex++;
        return unitEndCharacterIndex < characters.size() ? unitEndCharacterIndex : -1;
    }

    private int previousUnitEndCharacterIndex(OcrUnit ocrUnit, int characterIndex) {
        int pointStartCharacterIndex = pointStartCharacterIndex(ocrUnit, characterIndex);
        int unitStartCharacterIndex = pointStartCharacterIndex;
        while (unitStartCharacterIndex > 0 &&
               nextCharacterInSameUnit(ocrUnit, unitStartCharacterIndex - 1))
            unitStartCharacterIndex--;
        // As in vim, ge on the first word goes to its first character.
        if (unitStartCharacterIndex == 0 && pointStartCharacterIndex > 0)
            return 0;
        return unitStartCharacterIndex - 1;
    }

    private int unmatchedBracketCharacterIndex(int characterIndex, BracketPair bracketPair,
                                               boolean forward) {
        String bracket = forward ? bracketPair.closing : bracketPair.opening;
        String otherBracket = forward ? bracketPair.opening : bracketPair.closing;
        int direction = forward ? 1 : -1;
        int depth = 0;
        for (; characterIndex >= 0 && characterIndex < characters.size();
             characterIndex += direction) {
            String text = characters.get(characterIndex).text();
            if (text.equals(otherBracket))
                depth++;
            else if (text.equals(bracket) && depth-- == 0)
                return characterIndex;
        }
        return -1;
    }

    private int nextGapStartCharacterIndex(int characterIndex) {
        for (int gapCharacterIndex = characterIndex + 1; gapCharacterIndex < characters.size();
             gapCharacterIndex++)
            if (characters.get(gapCharacterIndex).emptyLine() &&
                !characters.get(gapCharacterIndex - 1).emptyLine())
                return gapCharacterIndex;
        return characterIndex < characters.size() - 1 ? characters.size() - 1 : -1;
    }

    private int previousGapEndCharacterIndex(int characterIndex) {
        for (int gapCharacterIndex = characterIndex - 1; gapCharacterIndex >= 0;
             gapCharacterIndex--)
            if (characters.get(gapCharacterIndex).emptyLine() &&
                !characters.get(gapCharacterIndex + 1).emptyLine())
                return gapCharacterIndex;
        return characterIndex > 0 ? 0 : -1;
    }

    private int nextSentenceStartCharacterIndex(int characterIndex) {
        for (int startCharacterIndex = characterIndex + 1;
             startCharacterIndex < characters.size(); startCharacterIndex++)
            if (characters.get(startCharacterIndex).sentenceStart())
                return startCharacterIndex;
        return characterIndex < characters.size() - 1 ? characters.size() - 1 : -1;
    }

    private int previousSentenceStartCharacterIndex(int characterIndex) {
        for (int startCharacterIndex = characterIndex - 1; startCharacterIndex >= 0;
             startCharacterIndex--)
            if (characters.get(startCharacterIndex).sentenceStart())
                return startCharacterIndex;
        return -1;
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

    private int pointStartCharacterIndex(OcrUnit ocrUnit, int characterIndex) {
        return ocrUnit == OcrUnit.LINE ? lineStartCharacterIndex(characterIndex) : characterIndex;
    }

    private int pointEndCharacterIndex(OcrUnit ocrUnit, int characterIndex) {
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
