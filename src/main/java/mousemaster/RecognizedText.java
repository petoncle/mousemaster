package mousemaster;

import mousemaster.HintMeshType.OcrUnit;
import mousemaster.platform.TextRecognizer.Word;
import mousemaster.platform.UiAutomation.UiElement;

import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.IntPredicate;
import java.util.function.IntUnaryOperator;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

public class RecognizedText {

    /**
     * A column is the median character width of the block, from its left edge. The first word of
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

    /** A gap is the empty lines between two paragraphs. */
    public enum TextObject {

        CHARACTER, WORD, LONG_WORD, LINE, SENTENCE, GAP, BLOCK

    }

    /** A region of the screen in the tree of the blocks, with its blocks. */
    private record Region(Rectangle rectangle, List<Integer> blockIndexes) {}

    static final Pattern sentenceEnd = Pattern.compile("[.!?][)\\]\"']*$");
    private static final double dividingGapMinWidestGapPercent = 0.6;
    /** How far a block can go back over the edge that it faces and still be on that side. */
    private static final int allowedFacingOverlapPixelCount = 4;
    private static final int allowedOffsetDifferencePixelCount = 2;
    private static final double minBestOffsetWordPercent = 0.25;

    private final List<TextBlock> blocks;
    private final List<List<Word>> lines;
    private final List<TextCharacter> characters = new ArrayList<>();
    private final List<Integer> characterIndexesInCenterYOrder;
    private final List<Integer> paragraphStartCharacterIndexes = new ArrayList<>();
    private final List<Integer> blockStartCharacterIndexes = new ArrayList<>();
    private final List<Rectangle> blockRectangles = new ArrayList<>();
    private final List<Integer> blockSmallestLineGaps = new ArrayList<>();
    /** For each block, the regions around it, from the smallest to all the text. */
    private final List<List<Region>> regionsAroundBlocks = new ArrayList<>();

    public RecognizedText(List<TextBlock> blocks) {
        this.blocks = blocks;
        int lineCount = 0;
        lines = blocks.stream()
                          .flatMap(block -> block.lines().stream())
                          .filter(line -> !line.isEmpty())
                          .toList();
        for (TextBlock block : blocks) {
            List<List<Word>> blockLines =
                    block.lines().stream().filter(line -> !line.isEmpty()).toList();
            List<Rectangle> lineRectangles = blockLines.stream()
                                                           .map(line -> Rectangle.union(
                                                                   line.stream()
                                                                       .map(Word::rectangle)
                                                                       .toList()))
                                                           .toList();
            int smallestLineGap = Integer.MAX_VALUE;
            for (int lineIndex = 1; lineIndex < lineRectangles.size(); lineIndex++)
                smallestLineGap = Math.min(smallestLineGap, Math.max(0,
                        lineGap(lineRectangles.get(lineIndex - 1), lineRectangles.get(lineIndex))));
            blockSmallestLineGaps.add(lineRectangles.size() > 1 ? smallestLineGap : 0);
            int blockLeft = lineRectangles.stream().mapToInt(Rectangle::x).min().orElse(0);
            int[] characterWidths =
                    blockLines.stream()
                                  .flatMap(List::stream)
                                  .flatMap(word -> word.characterRectangles().stream())
                                  .mapToInt(Rectangle::width)
                                  .sorted()
                                  .toArray();
            double columnWidth = Math.max(1, characterWidths[characterWidths.length / 2]);
            boolean sentenceStart = true;
            paragraphStartCharacterIndexes.add(characters.size());
            blockStartCharacterIndexes.add(characters.size());
            for (int blockLineIndex = 0; blockLineIndex < blockLines.size();
                 blockLineIndex++) {
                List<Word> line = blockLines.get(blockLineIndex);
                if (blockLineIndex > 0) {
                    Rectangle above = lineRectangles.get(blockLineIndex - 1);
                    int pitch = above.height() + smallestLineGap;
                    int emptyLineCount = lineGap(above, lineRectangles.get(blockLineIndex)) /
                                         Math.max(1, pitch);
                    for (int emptyLineIndex = 1; emptyLineIndex <= emptyLineCount;
                         emptyLineIndex++)
                        characters.add(new TextCharacter("", new Rectangle(blockLeft,
                                above.y() + emptyLineIndex * pitch,
                                line.getFirst().characterRectangles().getFirst().width(),
                                above.height()), lineCount++, true, false, true, 1, 1));
                    if (emptyLineCount > 0) {
                        sentenceStart = true;
                        paragraphStartCharacterIndexes.add(characters.size());
                    }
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
                                        (rectangle.x() - blockLeft) / columnWidth) + 1 :
                                        nextColumn + 1;
                        int lastColumn = firstColumn - 1 +
                                (int) Math.max(1, Math.round(rectangle.width() / columnWidth));
                        nextColumn = lastColumn + 1;
                        characters.add(new TextCharacter(
                                word.text().substring(characterStart, characterEnd), rectangle,
                                lineCount, characterIndex == 0,
                                keyword(codePoint),
                                characterIndex == 0 && sentenceStart, firstColumn, lastColumn));
                        characterStart = characterEnd;
                    }
                    sentenceStart = sentenceEnd.matcher(word.text()).find();
                }
                lineCount++;
            }
        }
        characterIndexesInCenterYOrder = IntStream.range(0, characters.size()).boxed().sorted(
                Comparator.comparingDouble(characterIndex ->
                        characters.get(characterIndex).rectangle().center().y())).toList();
        for (int blockIndex = 0; blockIndex < blockStartCharacterIndexes.size();
             blockIndex++) {
            blockRectangles.add(Rectangle.union(characters.subList(
                    blockStartCharacterIndexes.get(blockIndex),
                    blockIndex + 1 < blockStartCharacterIndexes.size() ?
                            blockStartCharacterIndexes.get(blockIndex + 1) :
                            characters.size()).stream().map(TextCharacter::rectangle).toList()));
            regionsAroundBlocks.add(new ArrayList<>());
        }
        addRegions(IntStream.range(0, blockRectangles.size()).boxed().toList());
    }

    /**
     * Adds the region of the blocks, then divides it into rows or into columns, at each gap
     * that goes across it and is 60 percent of its widest gap or more, and adds these regions in
     * the same way. Of the rows and the columns, the division whose smallest region has the most
     * blocks, else the one at the widest gap: a division does not take one block away
     * from the others when the other division does not have to.
     */
    private void addRegions(List<Integer> blockIndexes) {
        if (blockIndexes.size() < 2)
            return;
        Region region = new Region(Rectangle.union(
                blockIndexes.stream().map(blockRectangles::get).toList()),
                blockIndexes);
        for (int blockIndex : blockIndexes)
            regionsAroundBlocks.get(blockIndex).addFirst(region);
        List<List<Integer>> rows = dividedBlockIndexes(blockIndexes, false);
        List<List<Integer>> columns = dividedBlockIndexes(blockIndexes, true);
        if (rows.size() == 1 && columns.size() == 1)
            return;
        int rowMinSize = rows.stream().mapToInt(List::size).min().orElse(0);
        int columnMinSize = columns.stream().mapToInt(List::size).min().orElse(0);
        boolean intoColumns = rows.size() == 1 || columns.size() > 1 &&
                (columnMinSize > rowMinSize || columnMinSize == rowMinSize &&
                 widestGap(blockIndexes, true) > widestGap(blockIndexes, false));
        for (List<Integer> regionBlockIndexes : intoColumns ? columns : rows)
            addRegions(regionBlockIndexes);
    }

    /** One list for each row or each column. */
    private List<List<Integer>> dividedBlockIndexes(List<Integer> blockIndexes,
                                                    boolean horizontal) {
        List<Integer> order = sortedBlockIndexes(blockIndexes, horizontal);
        int[] gaps = gaps(order, horizontal);
        int widestGap = widestGap(blockIndexes, horizontal);
        List<List<Integer>> dividedBlockIndexes = new ArrayList<>();
        for (int orderIndex = 0; orderIndex < order.size(); orderIndex++) {
            boolean dividingGap = widestGap > 0 &&
                    gaps[orderIndex] >= widestGap * dividingGapMinWidestGapPercent;
            if (orderIndex == 0 || dividingGap)
                dividedBlockIndexes.add(new ArrayList<>());
            dividedBlockIndexes.getLast().add(order.get(orderIndex));
        }
        return dividedBlockIndexes;
    }

    private int widestGap(List<Integer> blockIndexes, boolean horizontal) {
        return Arrays.stream(gaps(sortedBlockIndexes(blockIndexes, horizontal),
                horizontal)).max().orElse(0);
    }

    private List<Integer> sortedBlockIndexes(List<Integer> blockIndexes, boolean horizontal) {
        return blockIndexes.stream().sorted(Comparator.comparingInt(blockIndex ->
                horizontal ? blockRectangles.get(blockIndex).x() :
                        blockRectangles.get(blockIndex).y())).toList();
    }

    /** The gap before each block, along the axis, after the blocks before it. */
    private int[] gaps(List<Integer> sortedBlockIndexes, boolean horizontal) {
        int[] gaps = new int[sortedBlockIndexes.size()];
        int end = Integer.MIN_VALUE;
        for (int orderIndex = 0; orderIndex < sortedBlockIndexes.size(); orderIndex++) {
            Rectangle rectangle = blockRectangles.get(sortedBlockIndexes.get(orderIndex));
            int start = horizontal ? rectangle.x() : rectangle.y();
            if (orderIndex > 0)
                gaps[orderIndex] = Math.max(0, start - end);
            end = Math.max(end, start + (horizontal ? rectangle.width() : rectangle.height()));
        }
        return gaps;
    }

    static boolean keyword(int codePoint) {
        return Character.isLetterOrDigit(codePoint) || codePoint == '_';
    }

    private static int lineGap(Rectangle above, Rectangle below) {
        return below.y() - above.y() - above.height();
    }

    public List<TextBlock> blocks() {
        return blocks;
    }

    public List<TextCharacter> charactersIn(Rectangle area) {
        return characters.stream()
                         .filter(character -> area.contains(character.rectangle()))
                         .toList();
    }

    public List<UiElement> elements(OcrUnit ocrUnit) {
        TextObject textObject = switch (ocrUnit) {
            case CHARACTER -> TextObject.CHARACTER;
            case WORD -> TextObject.WORD;
            case LONG_WORD -> TextObject.LONG_WORD;
            case LINE -> TextObject.LINE;
            case BLOCK -> TextObject.BLOCK;
        };
        Iterator<Word> words = lines.stream().flatMap(List::stream).iterator();
        Iterator<List<Word>> wordLines = lines.iterator();
        Iterator<Rectangle> blockRectangleIterator = blockRectangles.iterator();
        List<UiElement> elements = new ArrayList<>();
        for (int characterIndex = 0; characterIndex < characters.size(); characterIndex++) {
            if (!objectStart(textObject, characterIndex))
                continue;
            Rectangle first = characters.get(characterIndex).rectangle();
            Rectangle last = characters.get(objectEndCharacterIndex(textObject, characterIndex))
                                       .rectangle();
            elements.add(new UiElement(characters.get(characterIndex).emptyLine() ? first :
                    switch (ocrUnit) {
                        case CHARACTER, WORD -> new Rectangle(first.x(), first.y(),
                                last.x() + last.width() - first.x(), first.height());
                        case LONG_WORD -> words.next().rectangle();
                        case LINE -> Rectangle.union(
                                wordLines.next().stream().map(Word::rectangle).toList());
                        case BLOCK -> blockRectangleIterator.next();
                    }));
        }
        return elements;
    }

    public List<UiElement> matchElements(MatchPattern matchPattern) {
        List<UiElement> elements = new ArrayList<>();
        for (MatchText matchText : blockTexts())
            for (MatchPattern.Match match : matchPattern.matches(matchText.text())) {
                Rectangle rectangle = matchRectangle(matchText, match);
                if (rectangle != null)
                    elements.add(new UiElement(rectangle));
            }
        return elements;
    }

    private static Rectangle matchRectangle(MatchText matchText, MatchPattern.Match match) {
        TreeMap<Integer, TextCharacter> characterByIndex = matchText.characterByIndex();
        List<TextCharacter> matchedCharacters = List.copyOf(
                characterByIndex.subMap(match.startIndex(), match.endIndex()).values());
        if (!matchedCharacters.isEmpty()) {
            int lineIndex = matchedCharacters.getFirst().lineIndex();
            return Rectangle.union(matchedCharacters
                    .stream()
                    .filter(character -> character.lineIndex() == lineIndex)
                    .map(TextCharacter::rectangle)
                    .toList());
        }
        Map.Entry<Integer, TextCharacter> before = characterByIndex.lowerEntry(match.startIndex());
        Map.Entry<Integer, TextCharacter> after = characterByIndex.ceilingEntry(match.endIndex());
        if (match.startIndex() < match.endIndex() && before != null && after != null &&
            before.getValue().lineIndex() == after.getValue().lineIndex())
            return blankRectangle(before.getValue().rectangle(), after.getValue().rectangle());
        String text = matchText.text();
        int lineEnd = text.indexOf('\n', match.startIndex());
        Map.Entry<Integer, TextCharacter> next = characterByIndex.ceilingEntry(match.startIndex());
        if (next != null && (lineEnd == -1 || next.getKey() <= lineEnd))
            return next.getValue().rectangle();
        if (before != null && text.lastIndexOf('\n', match.startIndex() - 1) < before.getKey())
            return before.getValue().rectangle();
        return null;
    }

    public Set<String> charactersAfterMatches(MatchPattern matchPattern) {
        Set<String> charactersAfterMatches = new HashSet<>();
        BreakIterator characterBreaks = BreakIterator.getCharacterInstance();
        for (MatchText matchText : blockTexts()) {
            String text = matchText.text();
            characterBreaks.setText(text);
            for (MatchPattern.Match match : matchPattern.matches(text))
                if (match.endIndex() < text.length())
                    charactersAfterMatches.add(text.substring(match.endIndex(),
                            characterBreaks.following(match.endIndex())));
        }
        return charactersAfterMatches;
    }

    private record MatchText(String text, TreeMap<Integer, TextCharacter> characterByIndex) {
    }

    private List<MatchText> blockTexts() {
        List<MatchText> blockTexts = new ArrayList<>();
        for (int index = 0; index < blockStartCharacterIndexes.size(); index++)
            blockTexts.add(blockText(characters.subList(
                    blockStartCharacterIndexes.get(index),
                    index + 1 < blockStartCharacterIndexes.size() ?
                            blockStartCharacterIndexes.get(index + 1) : characters.size())));
        return blockTexts;
    }

    private static MatchText blockText(List<TextCharacter> blockCharacters) {
        return columnText(blockCharacters, 1, 1);
    }

    private static MatchText columnText(List<TextCharacter> characters,
                                        int firstLineStartColumn, int lineStartColumn) {
        StringBuilder text = new StringBuilder();
        TreeMap<Integer, TextCharacter> characterByIndex = new TreeMap<>();
        int lineIndex = characters.getFirst().lineIndex();
        int column = firstLineStartColumn;
        for (TextCharacter character : characters) {
            if (character.lineIndex() != lineIndex) {
                text.append('\n');
                lineIndex = character.lineIndex();
                column = lineStartColumn;
            }
            text.repeat(' ', character.firstColumn() - column);
            characterByIndex.put(text.length(), character);
            text.append(character.text());
            column = character.lastColumn() + 1;
        }
        return new MatchText(text.toString(), characterByIndex);
    }

    public List<TextCharacter> paragraphCharacters(Point point) {
        if (characters.isEmpty())
            return List.of();
        int characterIndex = nearestCharacterIndex(point);
        if (characters.get(characterIndex).emptyLine())
            return objectCharacters(TextObject.GAP, point);
        int paragraphIndex = 0;
        while (paragraphIndex + 1 < paragraphStartCharacterIndexes.size() &&
               paragraphStartCharacterIndexes.get(paragraphIndex + 1) <= characterIndex)
            paragraphIndex++;
        return characters.subList(paragraphStartCharacterIndexes.get(paragraphIndex),
                                 paragraphEndCharacterIndex(paragraphIndex))
                         .stream()
                         .filter(character -> !character.emptyLine())
                         .toList();
    }

    private int paragraphEndCharacterIndex(int paragraphIndex) {
        return paragraphIndex + 1 < paragraphStartCharacterIndexes.size() ?
                paragraphStartCharacterIndexes.get(paragraphIndex + 1) : characters.size();
    }

    public boolean blank(Rectangle cell) {
        return characters.stream().map(character -> character.rectangle().center())
                         .noneMatch(center -> cell.contains(center.x(), center.y()));
    }

    /** A negative characterCount moves back; in a blank, -1 and 1 are the characters around it. */
    public Rectangle movedCharacterRectangle(Rectangle cell, int characterCount) {
        for (int characterIndex = 0; characterIndex < characters.size(); characterIndex++) {
            Point center = characters.get(characterIndex).rectangle().center();
            if (cell.contains(center.x(), center.y()))
                return characters.get(movedCharacterIndex(characterIndex,
                        Math.abs(characterCount), characterCount > 0, true)).rectangle();
        }
        Point cellCenter = cell.center();
        for (int characterIndex = 0; characterIndex + 1 < characters.size(); characterIndex++) {
            TextCharacter character = characters.get(characterIndex);
            TextCharacter next = characters.get(characterIndex + 1);
            if (next.lineIndex() == character.lineIndex() &&
                blankRectangle(character.rectangle(), next.rectangle())
                        .contains(cellCenter.x(), cellCenter.y()))
                return characters.get(characterCount < 0 ?
                        movedCharacterIndex(characterIndex, -characterCount - 1, false, true) :
                        movedCharacterIndex(characterIndex + 1, characterCount - 1, true, true))
                                 .rectangle();
        }
        return cell;
    }

    /**
     * The character after the last character of the cell, or the blank after it. After the last
     * character of a line, a rectangle of its size after it.
     */
    public Rectangle nextCharacterRectangle(Rectangle cell) {
        int lastCharacterIndex = -1;
        for (int characterIndex = 0; characterIndex < characters.size(); characterIndex++) {
            Point center = characters.get(characterIndex).rectangle().center();
            if (cell.contains(center.x(), center.y()))
                lastCharacterIndex = characterIndex;
        }
        if (lastCharacterIndex == -1)
            return movedCharacterRectangle(cell, 1);
        TextCharacter character = characters.get(lastCharacterIndex);
        Rectangle rectangle = character.rectangle();
        if (!nextCharacterInSameLine(lastCharacterIndex))
            return new Rectangle(rectangle.x() + rectangle.width(), rectangle.y(),
                    rectangle.width(), rectangle.height());
        TextCharacter nextCharacter = characters.get(lastCharacterIndex + 1);
        return nextCharacter.firstColumn() > character.lastColumn() + 1 ?
                blankRectangle(rectangle, nextCharacter.rectangle()) :
                nextCharacter.rectangle();
    }

    private static Rectangle blankRectangle(Rectangle before, Rectangle after) {
        int left = before.x() + before.width();
        int top = Math.min(before.y(), after.y());
        int bottom = Math.max(before.y() + before.height(), after.y() + after.height());
        return new Rectangle(left, top, after.x() - left, bottom - top);
    }

    public boolean empty() {
        return characters.isEmpty();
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

    private record BlockLine(Rectangle lineRectangle, Rectangle blockRectangle) {
    }

    /**
     * The nearest line below or above the character nearest to the point, in the blocks that share
     * columns with its block. Of the blocks side by side with the block of that line, the line is
     * in the one nearest to columnX. Null if there is none.
     */
    public Rectangle nudgedLineRectangle(Point point, boolean forward, double columnX) {
        int pointCharacterIndex = nearestCharacterIndex(point);
        Rectangle character = characters.get(pointCharacterIndex).rectangle();
        Rectangle blockRectangle = blockRectangles.get(blockIndex(pointCharacterIndex));
        List<BlockLine> blockLines = new ArrayList<>();
        int lineStartCharacterIndex = 0;
        for (int characterIndex = 0; characterIndex < characters.size(); characterIndex++) {
            if (nextCharacterInSameLine(characterIndex))
                continue;
            Rectangle lineRectangle = Rectangle.union(characters.subList(lineStartCharacterIndex,
                    characterIndex + 1).stream().map(TextCharacter::rectangle).toList());
            Rectangle lineBlockRectangle = blockRectangles.get(blockIndex(characterIndex));
            double centerY = lineRectangle.center().y();
            boolean onThatSide = forward ? centerY >= character.y() + character.height() :
                    centerY < character.y();
            if (onThatSide && gap(blockRectangle.x(), blockRectangle.width(),
                    lineBlockRectangle.x(), lineBlockRectangle.width()) == 0)
                blockLines.add(new BlockLine(lineRectangle, lineBlockRectangle));
            lineStartCharacterIndex = characterIndex + 1;
        }
        Comparator<BlockLine> byLineDistance = Comparator.comparingDouble(
                blockLine -> Math.abs(blockLine.lineRectangle().center().y() - point.y()));
        BlockLine nearestLine = blockLines.stream().min(byLineDistance).orElse(null);
        if (nearestLine == null)
            return null;
        Rectangle rowBlock = nearestLine.blockRectangle();
        return blockLines.stream()
                         .filter(blockLine -> gap(rowBlock.y(), rowBlock.height(),
                                 blockLine.blockRectangle().y(),
                                 blockLine.blockRectangle().height()) == 0)
                         .min(Comparator.comparingDouble((BlockLine blockLine) -> {
                                            Rectangle block = blockLine.blockRectangle();
                                            return Math.abs(Math.clamp(columnX, block.x(),
                                                    block.x() + block.width()) - columnX);
                                        })
                                        .thenComparing(byLineDistance))
                         .orElseThrow()
                         .lineRectangle();
    }

    public List<TextCharacter> objectCharacters(TextObject textObject, Point point) {
        int characterIndex = objectCharacterIndex(textObject, point, 1);
        return characterIndex < 0 ? List.of() :
                characters.subList(objectStartCharacterIndex(textObject, characterIndex),
                        objectEndCharacterIndex(textObject, characterIndex) + 1);
    }

    public Point lineCharacterCenter(Point point, long characterCount, boolean forward) {
        return movedCharacterCenter(point, characterCount, forward, false);
    }

    /** 0 for the first character of the line of the character nearest to the point. */
    public int lineCharacterNumber(Point point) {
        int characterIndex = nearestCharacterIndex(point);
        return characterIndex - objectStartCharacterIndex(TextObject.LINE, characterIndex);
    }

    public Point nextObjectStartCenter(TextObject textObject, Point point, int multiplier) {
        if (textObject == TextObject.CHARACTER)
            return movedCharacterCenter(point, Math.max(1, multiplier), true, true);
        return centerAfterSteps(point, Math.max(1, multiplier),
                characterIndex -> foundOrLastCharacterIndex(
                        nextStartCharacterIndex(textObject, characterIndex),
                        pointEndCharacterIndex(textObject, characterIndex)));
    }

    public Point previousObjectStartCenter(TextObject textObject, Point point, int multiplier) {
        if (textObject == TextObject.CHARACTER)
            return movedCharacterCenter(point, Math.max(1, multiplier), false, true);
        return centerAfterSteps(point, Math.max(1, multiplier),
                characterIndex -> foundOrFirstCharacterIndex(
                        previousStartCharacterIndex(textObject, characterIndex),
                        pointStartCharacterIndex(textObject, characterIndex)));
    }

    public Point nextObjectEndCenter(TextObject textObject, Point point, int multiplier) {
        return centerAfterSteps(point, Math.max(1, multiplier),
                characterIndex -> foundOrLastCharacterIndex(
                        nextEndCharacterIndex(textObject, characterIndex),
                        pointEndCharacterIndex(textObject, characterIndex)));
    }

    public Point previousObjectEndCenter(TextObject textObject, Point point, int multiplier) {
        return centerAfterSteps(point, Math.max(1, multiplier),
                characterIndex -> foundOrFirstCharacterIndex(
                        previousEndCharacterIndex(textObject, characterIndex),
                        pointStartCharacterIndex(textObject, characterIndex)));
    }

    /** The multiplier counts the object at the point as the first. */
    public Point objectStartCenter(TextObject textObject, Point point, int multiplier) {
        int characterIndex = objectCharacterIndex(textObject, point, multiplier);
        return characterIndex < 0 ? null :
                characterCenter(objectStartCharacterIndex(textObject, characterIndex));
    }

    public Point objectEndCenter(TextObject textObject, Point point, int multiplier) {
        int characterIndex = objectCharacterIndex(textObject, point, multiplier);
        return characterIndex < 0 ? null :
                characterCenter(objectEndCharacterIndex(textObject, characterIndex));
    }

    /** The multiplier is a percent of the columns of the object. */
    public Point objectMiddleCenter(TextObject textObject, Point point, int multiplier) {
        int characterIndex = objectCharacterIndex(textObject, point, 1);
        if (characterIndex < 0)
            return null;
        int startCharacterIndex = objectStartCharacterIndex(textObject, characterIndex);
        int endCharacterIndex = objectEndCharacterIndex(textObject, characterIndex);
        int columnIndex = percentIndex(multiplier,
                columnCount(textObject, startCharacterIndex, endCharacterIndex));
        return columnIndex < 0 ? null : characterCenter(columnCharacterIndex(textObject,
                startCharacterIndex, endCharacterIndex, columnIndex + 1));
    }

    /** The multiplier is a column of the object. */
    public Point objectColumnCenter(TextObject textObject, Point point, int multiplier) {
        int characterIndex = objectCharacterIndex(textObject, point, 1);
        return characterIndex < 0 ? null : characterCenter(columnCharacterIndex(textObject,
                objectStartCharacterIndex(textObject, characterIndex),
                objectEndCharacterIndex(textObject, characterIndex), multiplier));
    }

    /** The multiplier gives the n-th object. */
    public Point firstObjectCenter(TextObject textObject, int multiplier) {
        if (characters.isEmpty())
            return null;
        if (textObject == TextObject.CHARACTER)
            return characterCenter(
                    movedCharacterIndex(0, Math.max(1, multiplier) - 1, true, true));
        List<Integer> startCharacterIndexes = objectStartCharacterIndexes(textObject);
        return startCharacterIndexes.isEmpty() ? null : characterCenter(startCharacterIndexes.get(
                Math.min(Math.max(1, multiplier), startCharacterIndexes.size()) - 1));
    }

    /** The multiplier is a percent of the objects. */
    public Point middleObjectCenter(TextObject textObject, int multiplier) {
        if (characters.isEmpty())
            return null;
        if (textObject == TextObject.CHARACTER) {
            int characterCount = 1;
            for (int characterIndex = 0; characterIndex < characters.size() - 1; characterIndex++)
                characterCount += characterStepCount(characterIndex);
            int stepCount = percentIndex(multiplier, characterCount);
            return stepCount < 0 ? null :
                    characterCenter(movedCharacterIndex(0, stepCount, true, true));
        }
        List<Integer> startCharacterIndexes = objectStartCharacterIndexes(textObject);
        int objectIndex = percentIndex(multiplier, startCharacterIndexes.size());
        return objectIndex < 0 ? null : characterCenter(startCharacterIndexes.get(objectIndex));
    }

    public Point lastObjectCenter(TextObject textObject, int multiplier) {
        if (characters.isEmpty())
            return null;
        if (textObject == TextObject.CHARACTER)
            return characterCenter(movedCharacterIndex(characters.size() - 1,
                    Math.max(1, multiplier) - 1, false, true));
        List<Integer> startCharacterIndexes = objectStartCharacterIndexes(textObject);
        return startCharacterIndexes.isEmpty() ? null : characterCenter(startCharacterIndexes.get(
                startCharacterIndexes.size() -
                Math.min(Math.max(1, multiplier), startCharacterIndexes.size())));
    }

    private static int percentIndex(int multiplier, int count) {
        int percent = multiplier == 0 ? 50 : multiplier;
        return percent > 100 ? -1 : Math.ceilDiv(percent * count, 100) - 1;
    }

    public Point matchingBracketCenter(Point point) {
        if (characters.isEmpty())
            return null;
        int characterIndex = nearestCharacterIndex(point);
        int lineEndCharacterIndex = objectEndCharacterIndex(TextObject.LINE, characterIndex);
        for (; characterIndex <= lineEndCharacterIndex; characterIndex++) {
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

    public Point bracketOuterStartCenter(BracketPair bracketPair, Point point, int multiplier) {
        return centerAfterSteps(point, Math.max(1, multiplier),
                characterIndex -> unmatchedBracketCharacterIndex(characterIndex - 1, bracketPair,
                        false));
    }

    public Point bracketOuterEndCenter(BracketPair bracketPair, Point point, int multiplier) {
        return centerAfterSteps(point, Math.max(1, multiplier),
                characterIndex -> unmatchedBracketCharacterIndex(characterIndex + 1, bracketPair,
                        true));
    }

    private int characterIndexAfterSteps(int characterIndex, int stepCount,
                                         IntUnaryOperator step) {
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
        if (characters.isEmpty())
            return null;
        int characterIndex = nearestCharacterIndex(point);
        int steppedCharacterIndex = characterIndexAfterSteps(characterIndex, stepCount, step);
        return steppedCharacterIndex == characterIndex ? null :
                characterCenter(steppedCharacterIndex);
    }

    private int nextStartCharacterIndex(TextObject textObject, int characterIndex) {
        return firstCharacterIndexAfter(pointEndCharacterIndex(textObject, characterIndex),
                startCharacterIndex -> objectStart(textObject, startCharacterIndex));
    }

    private int nextEndCharacterIndex(TextObject textObject, int characterIndex) {
        return firstCharacterIndexAfter(pointEndCharacterIndex(textObject, characterIndex),
                endCharacterIndex -> objectEnd(textObject, endCharacterIndex));
    }

    private int previousStartCharacterIndex(TextObject textObject, int characterIndex) {
        return lastCharacterIndexBefore(pointStartCharacterIndex(textObject, characterIndex),
                startCharacterIndex -> objectStart(textObject, startCharacterIndex));
    }

    private int previousEndCharacterIndex(TextObject textObject, int characterIndex) {
        return lastCharacterIndexBefore(pointStartCharacterIndex(textObject, characterIndex),
                endCharacterIndex -> objectEnd(textObject, endCharacterIndex));
    }

    /** -1 if no character after it passes the test. */
    private int firstCharacterIndexAfter(int characterIndex, IntPredicate test) {
        for (int nextCharacterIndex = characterIndex + 1; nextCharacterIndex < characters.size();
             nextCharacterIndex++)
            if (test.test(nextCharacterIndex))
                return nextCharacterIndex;
        return -1;
    }

    /** -1 if no character before it passes the test. */
    private int lastCharacterIndexBefore(int characterIndex, IntPredicate test) {
        for (int previousCharacterIndex = characterIndex - 1; previousCharacterIndex >= 0;
             previousCharacterIndex--)
            if (test.test(previousCharacterIndex))
                return previousCharacterIndex;
        return -1;
    }

    private int foundOrLastCharacterIndex(int foundCharacterIndex, int pointEndCharacterIndex) {
        return foundCharacterIndex >= 0 || pointEndCharacterIndex == characters.size() - 1 ?
                foundCharacterIndex : characters.size() - 1;
    }

    private int foundOrFirstCharacterIndex(int foundCharacterIndex, int pointStartCharacterIndex) {
        return foundCharacterIndex >= 0 || pointStartCharacterIndex == 0 ? foundCharacterIndex : 0;
    }

    private int pointStartCharacterIndex(TextObject textObject, int characterIndex) {
        return textObject == TextObject.LINE ?
                objectStartCharacterIndex(textObject, characterIndex) : characterIndex;
    }

    private int pointEndCharacterIndex(TextObject textObject, int characterIndex) {
        return textObject == TextObject.LINE ?
                objectEndCharacterIndex(textObject, characterIndex) : characterIndex;
    }

    private int objectCharacterIndex(TextObject textObject, Point point, int multiplier) {
        if (characters.isEmpty())
            return -1;
        int characterIndex = nearestCharacterIndex(point);
        if (!inObject(textObject, characterIndex))
            return -1;
        return characterIndexAfterSteps(characterIndex, multiplier - 1,
                nextCharacterIndex -> nextStartCharacterIndex(textObject, nextCharacterIndex));
    }

    private int objectStartCharacterIndex(TextObject textObject, int characterIndex) {
        while (characterIndex > 0 && nextCharacterInSameObject(textObject, characterIndex - 1))
            characterIndex--;
        return characterIndex;
    }

    private int objectEndCharacterIndex(TextObject textObject, int characterIndex) {
        while (nextCharacterInSameObject(textObject, characterIndex))
            characterIndex++;
        return characterIndex;
    }

    private List<Integer> objectStartCharacterIndexes(TextObject textObject) {
        List<Integer> startCharacterIndexes = new ArrayList<>();
        for (int characterIndex = 0; characterIndex < characters.size(); characterIndex++)
            if (objectStart(textObject, characterIndex))
                startCharacterIndexes.add(characterIndex);
        return startCharacterIndexes;
    }

    private boolean objectStart(TextObject textObject, int characterIndex) {
        return inObject(textObject, characterIndex) && (characterIndex == 0 ||
                !nextCharacterInSameObject(textObject, characterIndex - 1));
    }

    private boolean objectEnd(TextObject textObject, int characterIndex) {
        return inObject(textObject, characterIndex) &&
               !nextCharacterInSameObject(textObject, characterIndex);
    }

    private boolean inObject(TextObject textObject, int characterIndex) {
        return textObject != TextObject.GAP || characters.get(characterIndex).emptyLine();
    }

    /** A line starts at the left edge of its block, so that its indent counts. */
    private int columnCount(TextObject textObject, int startCharacterIndex,
                            int endCharacterIndex) {
        int columnCount =
                objectFirstColumn(textObject, startCharacterIndex) - 1 +
                columnWidth(endCharacterIndex);
        for (int characterIndex = startCharacterIndex; characterIndex < endCharacterIndex;
             characterIndex++)
            columnCount += columnStepCount(characterIndex);
        return columnCount;
    }

    private int columnCharacterIndex(TextObject textObject, int startCharacterIndex,
                                     int endCharacterIndex, long column) {
        int characterIndex = startCharacterIndex;
        long characterColumn = objectFirstColumn(textObject, startCharacterIndex);
        while (characterIndex < endCharacterIndex &&
               characterColumn + columnWidth(characterIndex) <= column) {
            characterColumn += columnStepCount(characterIndex);
            characterIndex++;
        }
        return characterIndex;
    }

    private int objectFirstColumn(TextObject textObject, int startCharacterIndex) {
        return textObject == TextObject.LINE ?
                characters.get(startCharacterIndex).firstColumn() : 1;
    }

    private int columnWidth(int characterIndex) {
        TextCharacter character = characters.get(characterIndex);
        return character.lastColumn() - character.firstColumn() + 1;
    }

    private int columnStepCount(int characterIndex) {
        return nextCharacterInSameLine(characterIndex) ?
                characters.get(characterIndex + 1).firstColumn() -
                characters.get(characterIndex).firstColumn() : columnWidth(characterIndex);
    }

    /** Null if the character does not move. */
    private Point movedCharacterCenter(Point point, long characterCount, boolean forward,
                                       boolean acrossLines) {
        if (characters.isEmpty())
            return null;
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

    public Rectangle nearestCharacterRectangle(Point point) {
        return characters.get(nearestCharacterIndex(point)).rectangle();
    }

    public int nearestCharacterIndex(Point point) {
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

    public Offset offsetIn(RecognizedText newText, Point point, Rectangle scannedArea) {
        if (characters.isEmpty())
            return null;
        List<Word> blockWords = blocks.get(blockIndex(nearestCharacterIndex(point))).lines()
                                      .stream()
                                      .flatMap(List::stream)
                                      .toList();
        Map<String, List<Rectangle>> newRectanglesByWordText = newText.rectanglesByWordText();
        Map<Offset, Double> voteByOffset = new HashMap<>();
        for (Word word : blockWords) {
            List<Rectangle> newRectangles =
                    newRectanglesByWordText.getOrDefault(word.text(), List.of());
            for (Rectangle newRectangle : newRectangles)
                voteByOffset.merge(Offset.between(word.rectangle(), newRectangle),
                        1d / newRectangles.size(), Double::sum);
        }
        Offset bestOffset = null;
        double bestNearOffsetVote = 0;
        for (Map.Entry<Offset, Double> entry : voteByOffset.entrySet()) {
            double nearOffsetVote = nearOffsetVote(voteByOffset, entry.getKey());
            if (nearOffsetVote > bestNearOffsetVote ||
                nearOffsetVote == bestNearOffsetVote &&
                entry.getValue() > voteByOffset.get(bestOffset)) {
                bestOffset = entry.getKey();
                bestNearOffsetVote = nearOffsetVote;
            }
        }
        if (bestOffset == null)
            return null;
        int inAreaWordCount = 0;
        int bestOffsetWordCount = 0;
        for (Word word : blockWords) {
            Point center = word.rectangle().center();
            if (!scannedArea.contains(center.x() + bestOffset.x(), center.y() + bestOffset.y()))
                continue;
            inAreaWordCount++;
            for (Rectangle newRectangle :
                    newRectanglesByWordText.getOrDefault(word.text(), List.of()))
                if (Offset.between(word.rectangle(), newRectangle).near(bestOffset,
                        allowedOffsetDifferencePixelCount)) {
                    bestOffsetWordCount++;
                    break;
                }
        }
        return bestOffsetWordCount < minBestOffsetWordPercent * inAreaWordCount ? null :
                bestOffset;
    }

    /**
     * The box around the blocks that have a word that moved by the offset, in the two texts. A
     * word moved if the other text has it at the offset and not at its place. Null without such
     * a word.
     */
    public Rectangle movedTextRectangle(RecognizedText newText, Offset offset) {
        List<Rectangle> rectangles = new ArrayList<>(movedBlockRectangles(newText, offset));
        rectangles.addAll(newText.movedBlockRectangles(this, new Offset(-offset.x(), -offset.y())));
        return rectangles.isEmpty() ? null : Rectangle.union(rectangles);
    }

    private List<Rectangle> movedBlockRectangles(RecognizedText otherText, Offset offset) {
        Map<String, List<Rectangle>> otherRectanglesByWordText = otherText.rectanglesByWordText();
        List<Rectangle> rectangles = new ArrayList<>();
        for (int blockIndex = 0; blockIndex < blocks.size(); blockIndex++) {
            boolean moved = blocks.get(blockIndex).lines().stream().flatMap(List::stream)
                                  .anyMatch(word -> moved(word, otherRectanglesByWordText,
                                          offset));
            if (moved)
                rectangles.add(blockRectangles.get(blockIndex));
        }
        return rectangles;
    }

    private static boolean moved(Word word,
                                 Map<String, List<Rectangle>> otherRectanglesByWordText,
                                 Offset offset) {
        boolean atOffset = false;
        for (Rectangle otherRectangle :
                otherRectanglesByWordText.getOrDefault(word.text(), List.of())) {
            Offset wordOffset = Offset.between(word.rectangle(), otherRectangle);
            if (wordOffset.near(new Offset(0, 0), allowedOffsetDifferencePixelCount))
                return false;
            atOffset |= wordOffset.near(offset, allowedOffsetDifferencePixelCount);
        }
        return atOffset;
    }

    private Map<String, List<Rectangle>> rectanglesByWordText() {
        Map<String, List<Rectangle>> rectanglesByWordText = new HashMap<>();
        for (List<Word> line : lines)
            for (Word word : line)
                rectanglesByWordText.computeIfAbsent(word.text(), text -> new ArrayList<>())
                                    .add(word.rectangle());
        return rectanglesByWordText;
    }

    /**
     * The center of a character of line n among the lines that have a character in the area, or
     * of the last of these lines. The character has that number in its line, or it is the last
     * one. Null without such a line.
     */
    public Point characterCenterInLine(Rectangle area, int lineNumber, int characterNumber) {
        List<Integer> startCharacterIndexes = new ArrayList<>();
        for (int characterIndex = 0; characterIndex < characters.size(); characterIndex++) {
            TextCharacter character = characters.get(characterIndex);
            Point center = character.rectangle().center();
            if (!area.contains(center.x(), center.y()) || !startCharacterIndexes.isEmpty() &&
                characters.get(startCharacterIndexes.getLast()).lineIndex() ==
                character.lineIndex())
                continue;
            startCharacterIndexes.add(objectStartCharacterIndex(TextObject.LINE, characterIndex));
        }
        if (startCharacterIndexes.isEmpty())
            return null;
        int startCharacterIndex = startCharacterIndexes.get(
                Math.min(Math.max(1, lineNumber), startCharacterIndexes.size()) - 1);
        return characterCenter(Math.min(startCharacterIndex + characterNumber,
                objectEndCharacterIndex(TextObject.LINE, startCharacterIndex)));
    }

    public Point nearestCharacterCenter(Point point, Rectangle area) {
        Point nearestCenter = null;
        double nearestDistance = Double.MAX_VALUE;
        for (TextCharacter character : characters) {
            Point center = character.rectangle().center();
            if (!area.contains(center.x(), center.y()))
                continue;
            Point nearestPixel = character.rectangle().nearestPixel(point.x(), point.y());
            double distance = Math.hypot(nearestPixel.x() - point.x(),
                    nearestPixel.y() - point.y());
            if (distance < nearestDistance) {
                nearestCenter = center;
                nearestDistance = distance;
            }
        }
        return nearestCenter;
    }

    private static double nearOffsetVote(Map<Offset, Double> voteByOffset, Offset offset) {
        double nearOffsetVote = 0;
        for (int x = offset.x() - allowedOffsetDifferencePixelCount;
             x <= offset.x() + allowedOffsetDifferencePixelCount; x++)
            for (int y = offset.y() - allowedOffsetDifferencePixelCount;
                 y <= offset.y() + allowedOffsetDifferencePixelCount; y++)
                nearOffsetVote += voteByOffset.getOrDefault(new Offset(x, y), 0d);
        return nearOffsetVote;
    }

    /** Null past the first or the last character. */
    private Point characterCenter(int characterIndex) {
        if (characterIndex < 0 || characterIndex >= characters.size())
            return null;
        return characters.get(characterIndex).rectangle().center();
    }

    private boolean nextCharacterInSameObject(TextObject textObject, int characterIndex) {
        if (characterIndex + 1 >= characters.size())
            return false;
        TextCharacter nextCharacter = characters.get(characterIndex + 1);
        return switch (textObject) {
            case CHARACTER -> false;
            case WORD -> nextCharacterInSameWord(characterIndex);
            case LONG_WORD -> !nextCharacter.longWordStart();
            case LINE -> nextCharacterInSameLine(characterIndex);
            case SENTENCE -> !nextCharacter.sentenceStart();
            case GAP -> characters.get(characterIndex).emptyLine() && nextCharacter.emptyLine();
            case BLOCK -> Collections.binarySearch(blockStartCharacterIndexes,
                    characterIndex + 1) < 0;
        };
    }

    public int linePitch(Point point) {
        int characterIndex = nearestCharacterIndex(point);
        return characters.get(characterIndex).rectangle().height() +
               blockSmallestLineGaps.get(blockIndex(characterIndex));
    }

    public double columnPitch(Point point) {
        int characterIndex = nearestCharacterIndex(point);
        return (double) characters.get(characterIndex).rectangle().width() /
               columnWidth(characterIndex);
    }

    public Rectangle textRectangle() {
        return Rectangle.union(blockRectangles);
    }

    public List<TextCharacter> rangeCharacters(Point point, Point otherPoint, TextObject unit,
                                               boolean rangeRectangleEnabled,
                                               boolean rectangleReachesLineEnd) {
        if (characters.isEmpty())
            return List.of();
        int characterIndex = nearestCharacterIndex(point);
        int otherCharacterIndex = nearestCharacterIndex(otherPoint);
        int firstCharacterIndex = Math.min(characterIndex, otherCharacterIndex);
        int lastCharacterIndex = Math.max(characterIndex, otherCharacterIndex);
        if (!rangeRectangleEnabled)
            return characters.subList(objectStartCharacterIndex(unit, firstCharacterIndex),
                    objectEndCharacterIndex(unit, lastCharacterIndex) + 1);
        Rectangle rangeRectangle =
                Rectangle.union(List.of(characters.get(characterIndex).rectangle(),
                        characters.get(otherCharacterIndex).rectangle()));
        List<TextCharacter> rangeCharacters = new ArrayList<>();
        int leftColumn = 0;
        for (int blockIndex = 0; blockIndex < blocks.size(); blockIndex++) {
            Rectangle block = blockRectangles.get(blockIndex);
            if (gap(block.x(), block.width(), rangeRectangle.x(), rangeRectangle.width()) > 0)
                continue;
            int right = rangeRectangle.x() + rangeRectangle.width();
            if (rectangleReachesLineEnd)
                right = Math.max(right, block.x() + block.width());
            Rectangle blockRangeRectangle = new Rectangle(rangeRectangle.x(), rangeRectangle.y(),
                    right - rangeRectangle.x(), rangeRectangle.height());
            int blockEndIndex = blockIndex + 1 < blockStartCharacterIndexes.size() ?
                    blockStartCharacterIndexes.get(blockIndex + 1) : characters.size();
            List<TextCharacter> blockRangeCharacters =
                    characters.subList(blockStartCharacterIndexes.get(blockIndex), blockEndIndex)
                              .stream()
                              .filter(character -> blockRangeRectangle.contains(
                                      character.rectangle().center().x(),
                                      character.rectangle().center().y()))
                              .toList();
            int blockLeftColumn = blockRangeCharacters.stream()
                                                      .mapToInt(TextCharacter::firstColumn)
                                                      .min()
                                                      .orElse(0);
            if (rangeCharacters.isEmpty())
                leftColumn = blockLeftColumn;
            // The columns of a block count from its left edge: these align with the first block.
            for (TextCharacter character : blockRangeCharacters)
                rangeCharacters.add(new TextCharacter(character.text(), character.rectangle(),
                        character.lineIndex(), character.longWordStart(), character.keyword(),
                        character.sentenceStart(),
                        character.firstColumn() - blockLeftColumn + leftColumn,
                        character.lastColumn() - blockLeftColumn + leftColumn));
        }
        return rangeCharacters;
    }

    public static String rangeText(List<List<TextCharacter>> rangeLines, TextObject unit,
                                   boolean rangeRectangleEnabled) {
        int leftColumn = rangeLines.stream()
                                   .flatMap(List::stream)
                                   .mapToInt(TextCharacter::firstColumn)
                                   .min()
                                   .orElseThrow();
        boolean fullLines = !rangeRectangleEnabled && (unit == TextObject.LINE ||
                                                       unit == TextObject.GAP ||
                                                       unit == TextObject.BLOCK);
        StringBuilder text = new StringBuilder();
        for (int lineIndex = 0; lineIndex < rangeLines.size(); lineIndex++) {
            List<TextCharacter> line = rangeLines.get(lineIndex);
            int startColumn = rangeRectangleEnabled ? leftColumn :
                    lineIndex == 0 && !fullLines ? line.getFirst().firstColumn() : 1;
            if (lineIndex > 0)
                text.append('\n');
            text.append(columnText(line, startColumn, startColumn).text());
        }
        if (fullLines)
            text.append('\n');
        return text.toString();
    }

    public RecognizedText textIn(Rectangle area) {
        List<TextBlock> areaBlocks = new ArrayList<>();
        for (TextBlock block : blocks) {
            List<List<Word>> areaLines = new ArrayList<>();
            for (List<Word> line : block.lines()) {
                if (line.isEmpty())
                    continue;
                Point center =
                        Rectangle.union(line.stream().map(Word::rectangle).toList()).center();
                if (area.contains(center.x(), center.y()))
                    areaLines.add(line);
            }
            if (!areaLines.isEmpty())
                areaBlocks.add(new TextBlock(areaLines));
        }
        return new RecognizedText(areaBlocks);
    }

    /** The smallest region around the block of the character nearest to the point. */
    public Rectangle regionRectangle(Point point) {
        int blockIndex = blockIndex(nearestCharacterIndex(point));
        List<Region> regions = regionsAroundBlocks.get(blockIndex);
        return regions.isEmpty() ? blockRectangles.get(blockIndex) :
                regions.getFirst().rectangle();
    }

    private int blockIndex(int characterIndex) {
        int blockIndex =
                Collections.binarySearch(blockStartCharacterIndexes, characterIndex);
        return blockIndex >= 0 ? blockIndex : -blockIndex - 2;
    }

    /**
     * The block on that side. In the smallest region around the block, the nearest of
     * the other regions that it is divided into, else in the next larger region, and so on. In
     * that region, its nearest block on that side, else its first block. Null if there is
     * none.
     */
    public Rectangle nudgedBlockRectangle(Rectangle blockRectangle, boolean horizontal,
                                          boolean forward) {
        int blockIndex = blockRectangles.indexOf(blockRectangle);
        for (Region region : regionsAroundBlocks.get(blockIndex)) {
            List<Region> neighborRegions = new ArrayList<>(childRegions(region));
            neighborRegions.removeIf(neighborRegion ->
                    neighborRegion.blockIndexes().contains(blockIndex));
            Region neighborRegion =
                    regionOnThatSide(blockRectangle, neighborRegions, horizontal, forward);
            if (neighborRegion == null)
                continue;
            List<Region> blockRegions = neighborRegion.blockIndexes().stream()
                                                          .map(this::blockRegion)
                                                          .toList();
            Region blockRegion =
                    regionOnThatSide(blockRectangle, blockRegions, horizontal, forward);
            return (blockRegion != null ? blockRegion : blockRegions.getFirst())
                    .rectangle();
        }
        return null;
    }

    /** The regions that the region is divided into, with a region for each block alone. */
    private List<Region> childRegions(Region region) {
        Set<Region> childRegions = new LinkedHashSet<>();
        for (int blockIndex : region.blockIndexes()) {
            List<Region> regions = regionsAroundBlocks.get(blockIndex);
            int regionIndex = regions.indexOf(region);
            childRegions.add(regionIndex == 0 ? blockRegion(blockIndex) :
                    regions.get(regionIndex - 1));
        }
        return List.copyOf(childRegions);
    }

    private Region blockRegion(int blockIndex) {
        return new Region(blockRectangles.get(blockIndex), List.of(blockIndex));
    }

    /**
     * Of the regions fully on that side, those that share rows or columns with the origin first,
     * the nearest one: the smallest gap to it plus two times the gap to its side. Else, of those
     * that overlap the origin, the one whose center is the nearest on that side. Null if there is
     * none.
     */
    private static Region regionOnThatSide(Rectangle origin, List<Region> regions,
                                           boolean horizontal, boolean forward) {
        for (boolean sharingRowsOrColumns : List.of(true, false)) {
            Region nearestRegion = null;
            long nearestDistance = 0;
            for (Region region : regions) {
                Rectangle rectangle = region.rectangle();
                int facingGap = facingGap(origin, rectangle, horizontal, forward);
                int sideGap = horizontal ?
                        gap(origin.y(), origin.height(), rectangle.y(), rectangle.height()) :
                        gap(origin.x(), origin.width(), rectangle.x(), rectangle.width());
                if (facingGap < -allowedFacingOverlapPixelCount ||
                    sharingRowsOrColumns && sideGap > 0)
                    continue;
                long distance = facingGap + 2L * sideGap;
                if (nearestRegion == null || distance < nearestDistance) {
                    nearestRegion = region;
                    nearestDistance = distance;
                }
            }
            if (nearestRegion != null)
                return nearestRegion;
        }
        Point center = origin.center();
        Region nearestRegion = null;
        double nearestDistance = 0;
        for (Region region : regions) {
            Point regionCenter = region.rectangle().center();
            double ahead = (forward ? 1 : -1) * (horizontal ? regionCenter.x() - center.x() :
                    regionCenter.y() - center.y());
            double distance =
                    Math.hypot(regionCenter.x() - center.x(), regionCenter.y() - center.y());
            if (!origin.intersection(region.rectangle()).isEmpty() && ahead > 0 &&
                (nearestRegion == null || distance < nearestDistance)) {
                nearestRegion = region;
                nearestDistance = distance;
            }
        }
        return nearestRegion;
    }

    /** The gap between the edge of the origin on that side and the edge of the other one. */
    private static int facingGap(Rectangle origin, Rectangle other, boolean horizontal,
                                 boolean forward) {
        if (horizontal)
            return forward ? other.x() - (origin.x() + origin.width()) :
                    origin.x() - (other.x() + other.width());
        return forward ? other.y() - (origin.y() + origin.height()) :
                origin.y() - (other.y() + other.height());
    }

    /** 0 when the two spans overlap. */
    private static int gap(int start, int length, int otherStart, int otherLength) {
        return Math.max(0, Math.max(start, otherStart) -
                           Math.min(start + length, otherStart + otherLength));
    }

    /**
     * The center of the character of the cell that the point is on. Else of the character that is
     * on the line nearest to the point, and the nearest to the point on that line. The point if
     * no character is in the cell.
     */
    public Point cellCharacterCenter(Rectangle cell, Point point) {
        List<TextCharacter> cellCharacters = new ArrayList<>();
        for (int orderIndex = firstIndexFailing(characterIndexesInCenterYOrder.size(),
                     index -> characters.get(characterIndexesInCenterYOrder.get(index))
                                        .rectangle().center().y() < cell.y());
             orderIndex < characterIndexesInCenterYOrder.size(); orderIndex++) {
            TextCharacter character =
                    characters.get(characterIndexesInCenterYOrder.get(orderIndex));
            Point center = character.rectangle().center();
            if (center.y() >= cell.y() + cell.height())
                break;
            if (cell.contains(center.x(), center.y()))
                cellCharacters.add(character);
        }
        if (cellCharacters.isEmpty())
            return point;
        for (TextCharacter character : cellCharacters)
            if (character.rectangle().nearestPixel(point.x(), point.y()).equals(point))
                return character.rectangle().center();
        Map<Integer, Double> lineDistanceByLineIndex = new HashMap<>();
        for (TextCharacter character : cellCharacters) {
            Rectangle rectangle = character.rectangle();
            lineDistanceByLineIndex.merge(character.lineIndex(), Math.abs(Math.clamp(point.y(),
                    rectangle.y(), rectangle.y() + rectangle.height()) - point.y()), Math::min);
        }
        int nearestLineIndex = Collections.min(lineDistanceByLineIndex.entrySet(),
                Map.Entry.comparingByValue()).getKey();
        return cellCharacters.stream()
                             .filter(character -> character.lineIndex() == nearestLineIndex)
                             .min(Comparator.comparingDouble(character ->
                                     Math.abs(character.rectangle().center().x() - point.x())))
                             .orElseThrow()
                             .rectangle()
                             .center();
    }

    /** The first index whose test fails, when the test passes for each index before it only. */
    static int firstIndexFailing(int size, IntPredicate test) {
        int low = 0;
        int high = size;
        while (low < high) {
            int middle = (low + high) / 2;
            if (test.test(middle))
                low = middle + 1;
            else
                high = middle;
        }
        return low;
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

}
