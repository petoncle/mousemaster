package mousemaster.ocr;

import mousemaster.ocr.TextRecognizer.Word;
import mousemaster.pattern.MatchPattern;
import mousemaster.platform.UiAutomation.UiElement;
import mousemaster.screen.Offset;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;

import java.text.BreakIterator;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.IntPredicate;
import java.util.function.IntUnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

public class RecognizedText {

    /**
     * A column is the median character width of the block, from its left edge. The first word of
     * a line starts at its column, and a blank of one column separates two words of a line.
     */
    public record TextCharacter(String text, Rectangle cell,
                                /** As high as the letters of its word. */
                                Rectangle letterRectangle, int lineIndex,
                                boolean longWordStart, boolean keyword, boolean sentenceStart,
                                int blockLeft, int firstColumn, int lastColumn) {

        public boolean emptyLine() {
            return text.isEmpty();
        }

        public boolean blank() {
            return text.equals(" ");
        }

    }

    public enum BracketPair {

        PARENTHESES("(", ")"),
        SQUARE_BRACKETS("[", "]"),
        BRACES("{", "}"),
        ANGLE_BRACKETS("<", ">");

        private final String opening;
        private final String closing;

        BracketPair(String opening, String closing) {
            this.opening = opening;
            this.closing = closing;
        }

    }

    /** A gap is the empty lines between two paragraphs. */
    public enum TextObject {

        CHARACTER, WORD, LONG_WORD, LINE, SENTENCE, PARAGRAPH, GAP, BLOCK;

        public boolean linewise() {
            return this == LINE || this == PARAGRAPH || this == GAP || this == BLOCK;
        }

    }

    public record Range(Point otherEnd, Point target) {
    }

    /**
     * The first and the last new character of a change. A change that only removed text has no
     * new character: its start is the character after the removed text, and its end the character
     * before it.
     */
    public record TextChange(TextCharacter start, TextCharacter end) {
    }

    private static final Pattern tagPattern =
            Pattern.compile("<(/?)([A-Za-z][\\w:.-]*)[^<>]*>");
    public static final Pattern sentenceEnd = Pattern.compile("[.!?][)\\]\"']*$");
    private static final int minAllowedOffsetDifferencePixelCount = 2;
    private static final double allowedOffsetDifferenceWordHeightPercent = 0.15;
    private static final double minBestOffsetWordPercent = 0.25;
    private static final double minExpectedOffsetWordPercent = 0.3;
    private static final double minUnexpectedOffsetWordPercent = 0.1;
    private static final double minAreaOffsetWordPercent = 0.5;
    private static final double minOtherTextOffsetWordPercent = 0.7;
    /** A line beside the middle of two others, as in the cell of a table, is a row of its own. */
    private static final double maxRowOffsetLineHeightPercent = 0.33;

    private final List<TextBlock> blocks;
    private final List<List<Word>> lines;
    private final List<TextCharacter> characters;
    private final List<Integer> characterIndexesInCenterYOrder;
    private final int tallestCharacterHeight;
    private final int medianWordHeight;
    private final int allowedOffsetDifferencePixelCount;
    private final List<Integer> paragraphStartCharacterIndexes = new ArrayList<>();
    private final List<Integer> blockStartCharacterIndexes = new ArrayList<>();
    private final List<Rectangle> blockRectangles = new ArrayList<>();

    public RecognizedText(List<TextBlock> blocks) {
        this.blocks = blocks;
        List<TextCharacter> characters = new ArrayList<>();
        int lineCount = 0;
        lines = blocks.stream()
                          .flatMap(block -> block.lines().stream())
                          .filter(line -> !line.isEmpty())
                          .toList();
        int[] wordHeights = lines.stream().flatMap(List::stream)
                                 .mapToInt(word -> word.rectangle().height()).sorted().toArray();
        medianWordHeight = wordHeights.length == 0 ? 0 : wordHeights[wordHeights.length / 2];
        allowedOffsetDifferencePixelCount = Math.max(minAllowedOffsetDifferencePixelCount,
                (int) Math.round(allowedOffsetDifferenceWordHeightPercent * medianWordHeight));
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
            List<Rectangle> lineCells = lineCells(lineRectangles, smallestLineGap);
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
                Rectangle lineCell = lineCells.get(blockLineIndex);
                if (blockLineIndex > 0) {
                    int emptyLineCount = emptyLineCount(lineRectangles.get(blockLineIndex - 1),
                            lineRectangles.get(blockLineIndex), smallestLineGap);
                    Rectangle aboveCell = lineCells.get(blockLineIndex - 1);
                    int emptyTop = aboveCell.y() + aboveCell.height();
                    int emptyHeight = lineCell.y() - emptyTop;
                    for (int emptyLineIndex = 0; emptyLineIndex < emptyLineCount;
                         emptyLineIndex++) {
                        int top = emptyTop + emptyHeight * emptyLineIndex / emptyLineCount;
                        int bottom =
                                emptyTop + emptyHeight * (emptyLineIndex + 1) / emptyLineCount;
                        Rectangle emptyLineCell = new Rectangle(blockLeft, top,
                                line.getFirst().characterRectangles().getFirst().width(),
                                bottom - top);
                        characters.add(new TextCharacter("", emptyLineCell, emptyLineCell,
                                lineCount++, true, false, true, blockLeft, 1, 1));
                    }
                    if (emptyLineCount > 0) {
                        sentenceStart = true;
                        paragraphStartCharacterIndexes.add(characters.size());
                    }
                }
                int nextColumn = 1;
                for (Word word : line) {
                    if (nextColumn > 1) {
                        Rectangle firstCharacterRectangle = word.characterRectangles().getFirst();
                        characters.add(new TextCharacter(" ",
                                blankRectangle(characters.getLast().cell(),
                                        new Rectangle(firstCharacterRectangle.x(), lineCell.y(), 1,
                                                lineCell.height())),
                                blankRectangle(characters.getLast().letterRectangle(),
                                        firstCharacterRectangle),
                                lineCount, false, false, false, blockLeft, nextColumn,
                                nextColumn));
                    }
                    BreakIterator characterBreaks = BreakIterator.getCharacterInstance();
                    characterBreaks.setText(word.text());
                    int characterStart = characterBreaks.first();
                    for (int characterIndex = 0;
                         characterIndex < word.characterRectangles().size(); characterIndex++) {
                        int characterEnd = characterBreaks.next();
                        int codePoint = word.text().codePointAt(characterStart);
                        Rectangle characterRectangle =
                                word.characterRectangles().get(characterIndex);
                        Rectangle cell = new Rectangle(characterRectangle.x(),
                                lineCell.y(), characterRectangle.width(), lineCell.height());
                        int firstColumn = characterIndex > 0 ? nextColumn :
                                nextColumn == 1 ? (int) Math.round(
                                        (cell.x() - blockLeft) / columnWidth) + 1 :
                                        nextColumn + 1;
                        int lastColumn = firstColumn - 1 +
                                (int) Math.max(1, Math.round(cell.width() / columnWidth));
                        nextColumn = lastColumn + 1;
                        characters.add(new TextCharacter(
                                word.text().substring(characterStart, characterEnd), cell,
                                characterRectangle, lineCount, characterIndex == 0,
                                keyword(codePoint),
                                characterIndex == 0 && sentenceStart, blockLeft, firstColumn,
                                lastColumn));
                        characterStart = characterEnd;
                    }
                    sentenceStart = sentenceEnd.matcher(word.text()).find();
                }
                lineCount++;
            }
        }
        this.characters = List.copyOf(characters);
        characterIndexesInCenterYOrder = IntStream.range(0, characters.size()).boxed().sorted(
                Comparator.comparingDouble(characterIndex ->
                        characters.get(characterIndex).cell().center().y())).toList();
        tallestCharacterHeight = characters.stream()
                                           .mapToInt(character -> character.cell().height())
                                           .max()
                                           .orElse(0);
        for (int blockIndex = 0; blockIndex < blockStartCharacterIndexes.size();
             blockIndex++) {
            blockRectangles.add(Rectangle.union(characters.subList(
                    blockStartCharacterIndexes.get(blockIndex),
                    blockIndex + 1 < blockStartCharacterIndexes.size() ?
                            blockStartCharacterIndexes.get(blockIndex + 1) :
                            characters.size()).stream().map(TextCharacter::cell).toList()));
        }
    }

    public static boolean keyword(int codePoint) {
        return Character.isLetterOrDigit(codePoint) || codePoint == '_';
    }

    private static int lineGap(Rectangle above, Rectangle below) {
        return below.y() - above.y() - above.height();
    }

    private static int emptyLineCount(Rectangle above, Rectangle below, int smallestLineGap) {
        return lineGap(above, below) / Math.max(1, above.height() + smallestLineGap);
    }

    /**
     * The rectangles of the lines as tall as their cells: the cells of two lines meet in the
     * middle of the gap between them, or midway between their centers when they overlap, as a
     * tall button next to a line. Next to the first line, the last line and empty lines, a cell
     * reaches half of the smallest gap, and the empty lines share the rest. A block of one line
     * keeps its rectangle.
     */
    private static List<Rectangle> lineCells(List<Rectangle> lineRectangles,
                                             int smallestLineGap) {
        if (lineRectangles.size() < 2)
            return lineRectangles;
        int[] tops = new int[lineRectangles.size()];
        int[] bottoms = new int[lineRectangles.size()];
        tops[0] = lineRectangles.getFirst().y() - smallestLineGap / 2;
        for (int lineIndex = 1; lineIndex < lineRectangles.size(); lineIndex++) {
            Rectangle above = lineRectangles.get(lineIndex - 1);
            Rectangle line = lineRectangles.get(lineIndex);
            int gap = lineGap(above, line);
            if (emptyLineCount(above, line, smallestLineGap) > 0) {
                bottoms[lineIndex - 1] = above.y() + above.height() + smallestLineGap -
                                         smallestLineGap / 2;
                tops[lineIndex] = line.y() - smallestLineGap / 2;
            }
            else {
                bottoms[lineIndex - 1] = gap >= 0 ? above.y() + above.height() + gap / 2 :
                        (int) Math.round((above.center().y() + line.center().y()) / 2);
                tops[lineIndex] = bottoms[lineIndex - 1];
            }
        }
        Rectangle lastLine = lineRectangles.getLast();
        bottoms[lineRectangles.size() - 1] = lastLine.y() + lastLine.height() + smallestLineGap -
                                             smallestLineGap / 2;
        List<Rectangle> lineCells = new ArrayList<>();
        for (int lineIndex = 0; lineIndex < lineRectangles.size(); lineIndex++)
            lineCells.add(new Rectangle(lineRectangles.get(lineIndex).x(), tops[lineIndex],
                    lineRectangles.get(lineIndex).width(), bottoms[lineIndex] - tops[lineIndex]));
        return lineCells;
    }

    public List<TextBlock> blocks() {
        return blocks;
    }

    public List<TextCharacter> charactersIn(Rectangle area) {
        return characters.stream()
                         .filter(character -> area.contains(character.cell()))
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
        Iterator<Rectangle> blockRectangleIterator = blockRectangles.iterator();
        List<UiElement> elements = new ArrayList<>();
        for (int characterIndex = 0; characterIndex < characters.size(); characterIndex++) {
            if (!objectStart(textObject, characterIndex))
                continue;
            Rectangle first = characters.get(characterIndex).cell();
            Rectangle last = characters.get(objectEndCharacterIndex(textObject, characterIndex))
                                       .cell();
            elements.add(new UiElement(characters.get(characterIndex).emptyLine() ? first :
                    switch (ocrUnit) {
                        case CHARACTER, WORD, LONG_WORD, LINE -> new Rectangle(first.x(),
                                first.y(), last.x() + last.width() - first.x(),
                                first.height());
                        case BLOCK -> blockRectangleIterator.next();
                    }));
        }
        return elements;
    }

    public record TextMatch(List<Rectangle> matchCells, List<Rectangle> matchLetterRectangles,
                            /** As high as the match letter rectangle of the same line. */
                            List<Rectangle> fragmentLetterRectangles, int score) {

        /** The text of the match that is in no fragment. */
        public List<Rectangle> gapLetterRectangles() {
            List<Rectangle> gapLetterRectangles = new ArrayList<>();
            for (Rectangle matchLetterRectangle : matchLetterRectangles) {
                int gapX = matchLetterRectangle.x();
                for (Rectangle fragmentLetterRectangle : fragmentLetterRectangles) {
                    if (fragmentLetterRectangle.y() != matchLetterRectangle.y())
                        continue;
                    if (fragmentLetterRectangle.x() > gapX)
                        gapLetterRectangles.add(new Rectangle(gapX, matchLetterRectangle.y(),
                                fragmentLetterRectangle.x() - gapX, matchLetterRectangle.height()));
                    gapX = fragmentLetterRectangle.x() + fragmentLetterRectangle.width();
                }
                int matchRight = matchLetterRectangle.x() + matchLetterRectangle.width();
                if (matchRight > gapX)
                    gapLetterRectangles.add(new Rectangle(gapX, matchLetterRectangle.y(),
                            matchRight - gapX, matchLetterRectangle.height()));
            }
            return gapLetterRectangles;
        }

    }

    public List<TextMatch> textMatches(MatchPattern matchPattern) {
        List<TextMatch> textMatches = new ArrayList<>();
        for (MatchText matchText : blockTexts())
            for (MatchPattern.Match match : matchPattern.matches(matchText.text())) {
                List<List<TextCharacter>> matchLines =
                        lines(matchCharacters(matchText, match.startIndex(), match.endIndex()));
                if (matchLines.isEmpty())
                    continue;
                List<Rectangle> matchCells = new ArrayList<>();
                Map<Integer, Rectangle> matchLetterRectangleByLineIndex = new TreeMap<>();
                for (List<TextCharacter> matchLine : matchLines) {
                    matchCells.add(Rectangle.union(
                            matchLine.stream().map(TextCharacter::cell).toList()));
                    matchLetterRectangleByLineIndex.put(matchLine.getFirst().lineIndex(),
                            Rectangle.union(matchLine.stream()
                                                     .map(TextCharacter::letterRectangle)
                                                     .toList()));
                }
                List<Rectangle> matchLetterRectangles =
                        List.copyOf(matchLetterRectangleByLineIndex.values());
                textMatches.add(new TextMatch(matchCells, matchLetterRectangles,
                        match.fragments().size() == 1 ? matchLetterRectangles :
                                fragmentLetterRectangles(matchText, match,
                                        matchLetterRectangleByLineIndex),
                        match.score()));
            }
        return textMatches;
    }

    private static List<Rectangle> fragmentLetterRectangles(
            MatchText matchText, MatchPattern.Match match,
            Map<Integer, Rectangle> matchLetterRectangleByLineIndex) {
        List<Rectangle> fragmentLetterRectangles = new ArrayList<>();
        for (MatchPattern.Fragment fragment : match.fragments())
            for (List<TextCharacter> fragmentLine : lines(
                    matchCharacters(matchText, fragment.startIndex(), fragment.endIndex()))) {
                Rectangle fragmentCell = Rectangle.union(
                        fragmentLine.stream().map(TextCharacter::cell).toList());
                Rectangle matchLetterRectangle = matchLetterRectangleByLineIndex.get(
                        fragmentLine.getFirst().lineIndex());
                fragmentLetterRectangles.add(new Rectangle(fragmentCell.x(),
                        matchLetterRectangle.y(), fragmentCell.width(),
                        matchLetterRectangle.height()));
            }
        return fragmentLetterRectangles;
    }

    public List<TextCharacter> characters() {
        return characters;
    }

    public static List<List<TextCharacter>> lines(List<TextCharacter> characters) {
        Map<Integer, List<TextCharacter>> charactersByLineIndex = new LinkedHashMap<>();
        for (TextCharacter character : characters)
            charactersByLineIndex.computeIfAbsent(character.lineIndex(),
                    lineIndex -> new ArrayList<>()).add(character);
        return List.copyOf(charactersByLineIndex.values());
    }

    private static List<TextCharacter> matchCharacters(MatchText matchText, int matchStartIndex,
                                                       int matchEndIndex) {
        List<TextCharacter> characters = matchText.characters();
        int[] characterTextIndexes = matchText.characterTextIndexes();
        int firstIndex = firstIndexFailing(characters.size(),
                index -> characterTextIndexes[index] < matchStartIndex);
        int endIndex = firstIndexFailing(characters.size(),
                index -> characterTextIndexes[index] < matchEndIndex);
        if (firstIndex < endIndex)
            return characters.subList(firstIndex, endIndex);
        String text = matchText.text();
        int lineEnd = text.indexOf('\n', matchStartIndex);
        if (firstIndex < characters.size() &&
            (lineEnd == -1 || characterTextIndexes[firstIndex] <= lineEnd))
            return List.of(characters.get(firstIndex));
        if (firstIndex > 0 &&
            text.lastIndexOf('\n', matchStartIndex - 1) < characterTextIndexes[firstIndex - 1])
            return List.of(characters.get(firstIndex - 1));
        return List.of();
    }

    /** The line of the first character of each match. */
    public Set<Integer> matchLineIndexes(MatchPattern matchPattern) {
        Set<Integer> matchLineIndexes = new HashSet<>();
        for (MatchText matchText : blockTexts())
            for (MatchPattern.Match match : matchPattern.matches(matchText.text())) {
                List<TextCharacter> matchCharacters =
                        matchCharacters(matchText, match.startIndex(), match.endIndex());
                if (!matchCharacters.isEmpty())
                    matchLineIndexes.add(matchCharacters.getFirst().lineIndex());
            }
        return matchLineIndexes;
    }

    public boolean hasMatch(MatchPattern matchPattern) {
        for (MatchText matchText : blockTexts())
            if (!matchPattern.matches(matchText.text()).isEmpty())
                return true;
        return false;
    }

    private record MatchText(String text, List<TextCharacter> characters,
                             int[] characterTextIndexes) {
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
        int[] characterTextIndexes = new int[characters.size()];
        int lineIndex = characters.getFirst().lineIndex();
        int column = firstLineStartColumn;
        for (int characterIndex = 0; characterIndex < characters.size(); characterIndex++) {
            TextCharacter character = characters.get(characterIndex);
            if (character.lineIndex() != lineIndex) {
                text.append('\n');
                lineIndex = character.lineIndex();
                column = lineStartColumn;
            }
            text.repeat(' ', character.firstColumn() - column);
            characterTextIndexes[characterIndex] = text.length();
            text.append(character.text());
            column = character.lastColumn() + 1;
        }
        return new MatchText(text.toString(), characters, characterTextIndexes);
    }

    /** A negative characterCount moves back. */
    public Rectangle movedCharacterRectangle(Rectangle cell, int characterCount) {
        for (int characterIndex = 0; characterIndex < characters.size(); characterIndex++) {
            Point center = characters.get(characterIndex).cell().center();
            if (cell.contains(center.x(), center.y()))
                return characters.get(movedCharacterIndex(characterIndex,
                        Math.abs(characterCount), characterCount > 0, true)).cell();
        }
        return cell;
    }

    /**
     * The character after the last character of the cell. After the last character of a line, a
     * rectangle of its size after it. A cell with no character stays.
     */
    public Rectangle nextCharacterRectangle(Rectangle cell) {
        int lastCharacterIndex = -1;
        for (int characterIndex = 0; characterIndex < characters.size(); characterIndex++) {
            Point center = characters.get(characterIndex).cell().center();
            if (cell.contains(center.x(), center.y()))
                lastCharacterIndex = characterIndex;
        }
        if (lastCharacterIndex == -1)
            return cell;
        if (nextCharacterInSameLine(lastCharacterIndex))
            return characters.get(lastCharacterIndex + 1).cell();
        Rectangle rectangle = characters.get(lastCharacterIndex).cell();
        return new Rectangle(rectangle.x() + rectangle.width(), rectangle.y(), rectangle.width(),
                rectangle.height());
    }

    private static Rectangle blankRectangle(Rectangle before, Rectangle after) {
        int left = before.x() + before.width();
        int top = Math.min(before.y(), after.y());
        int bottom = Math.max(before.y() + before.height(), after.y() + after.height());
        return new Rectangle(left, top, Math.max(1, after.x() - left), bottom - top);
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
                    characterIndex + 1).stream().map(TextCharacter::cell).toList()));
            lineStartCharacterIndex = characterIndex + 1;
        }
        return lineRectangles;
    }

    private record BlockLine(Rectangle lineRectangle, Rectangle blockRectangle) {
    }

    /**
     * The nearest line below or above the character nearest to the point, in the blocks that share
     * columns with its block, else in the nearest block on that side. Of the blocks side by side
     * with the block of that line, the line is in the one nearest to columnX. Null if there is
     * none.
     */
    public Rectangle nudgedLineRectangle(Point point, boolean forward, double columnX) {
        int pointCharacterIndex = nearestCharacterIndex(point);
        Rectangle character = characters.get(pointCharacterIndex).cell();
        Rectangle blockRectangle = blockRectangles.get(blockIndex(pointCharacterIndex));
        List<BlockLine> sideLines = new ArrayList<>();
        int lineStartCharacterIndex = 0;
        for (int characterIndex = 0; characterIndex < characters.size(); characterIndex++) {
            if (nextCharacterInSameLine(characterIndex))
                continue;
            Rectangle lineRectangle = Rectangle.union(characters.subList(lineStartCharacterIndex,
                    characterIndex + 1).stream().map(TextCharacter::cell).toList());
            Rectangle lineBlockRectangle = blockRectangles.get(blockIndex(characterIndex));
            double centerY = lineRectangle.center().y();
            boolean onThatSide = forward ? centerY >= character.y() + character.height() :
                    centerY < character.y();
            if (onThatSide)
                sideLines.add(new BlockLine(lineRectangle, lineBlockRectangle));
            lineStartCharacterIndex = characterIndex + 1;
        }
        List<BlockLine> blockLines = sideLines.stream().filter(
                blockLine -> gap(blockRectangle.x(), blockRectangle.width(),
                        blockLine.blockRectangle().x(),
                        blockLine.blockRectangle().width()) == 0).toList();
        if (blockLines.isEmpty()) {
            Rectangle nudgedBlock = nudgedBlockRectangle(blockRectangle, point, false, forward);
            blockLines = sideLines.stream()
                                  .filter(blockLine -> blockLine.blockRectangle()
                                                                .equals(nudgedBlock))
                                  .toList();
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

    /**
     * True when the points are in two blocks, and the block of the first one has at least as many
     * lines as the area has after it.
     */
    public boolean viewportMayEndBetween(Point point, Point nextPoint, double columnX,
                                         Rectangle area) {
        int blockIndex = blockIndex(nearestCharacterIndex(point));
        if (blockIndex(nearestCharacterIndex(nextPoint)) == blockIndex)
            return false;
        long remainingLineCount = blocks.get(blockIndex).lines().stream()
                                        .filter(line -> !line.isEmpty()).count();
        Point linePoint = nextPoint;
        while (area.contains(linePoint.x(), linePoint.y())) {
            if (remainingLineCount-- == 0)
                return false;
            Rectangle nextLine =
                    nudgedLineRectangle(linePoint, nextPoint.y() > point.y(), columnX);
            if (nextLine == null)
                return true;
            linePoint = nextLine.center();
        }
        return true;
    }

    public List<TextCharacter> objectCharacters(TextObject textObject, Point point) {
        if (characters.isEmpty())
            return List.of();
        int characterIndex = nearestCharacterIndex(point);
        return characters.subList(objectStartCharacterIndex(textObject, characterIndex),
                objectEndCharacterIndex(textObject, characterIndex) + 1);
    }

    public Point lineCharacterCenter(Point point, long characterCount, boolean forward) {
        return movedCharacterCenter(point, characterCount, forward, false);
    }

    public int lineCharacterIndex(Point point) {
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

    public boolean pastLastObjectStart(TextObject textObject, Point point) {
        if (characters.isEmpty())
            return false;
        int characterIndex = nearestCharacterIndex(point);
        return !objectStart(textObject, characterIndex) &&
               nextStartCharacterIndex(textObject, characterIndex) == -1;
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
        if (!inObject(textObject, characterIndex) && !characters.get(characterIndex).blank())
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

    /** A blank before the start of a sentence is in no sentence. */
    private boolean inObject(TextObject textObject, int characterIndex) {
        TextCharacter character = characters.get(characterIndex);
        return switch (textObject) {
            case CHARACTER, LINE, BLOCK -> true;
            case WORD, LONG_WORD -> !character.blank();
            case SENTENCE -> !character.blank() ||
                             !characters.get(characterIndex + 1).sentenceStart();
            case PARAGRAPH -> !character.emptyLine();
            case GAP -> character.emptyLine();
        };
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

    public boolean atLineStart(Point point) {
        if (characters.isEmpty())
            return false;
        int characterIndex = nearestCharacterIndex(point);
        return objectStartCharacterIndex(TextObject.LINE, characterIndex) == characterIndex;
    }

    public boolean onEmptyLine(Point point) {
        return !characters.isEmpty() && characters.get(nearestCharacterIndex(point)).emptyLine();
    }

    public TextCharacter nearestCharacter(Point point) {
        return characters.get(nearestCharacterIndex(point));
    }

    public Rectangle nearestCharacterRectangle(Point point) {
        return nearestCharacter(point).cell();
    }

    /**
     * The change from this text to newText that is nearest to point, null without a change. A
     * line that changed in place is a change, and so is a run of lines where lines came or went.
     * A change leaves out the characters that stayed at its start and at its end. The lines of the
     * two texts pair in their order on the screen: after a change, the reader can read the blocks
     * in another order.
     */
    public TextChange nearestChange(RecognizedText newText, Point point) {
        List<List<TextCharacter>> oldLines = linesInScreenOrder(characters);
        List<List<TextCharacter>> newLines = linesInScreenOrder(newText.characters);
        TextChange nearestChange = null;
        double nearestSquaredDistance = Double.MAX_VALUE;
        for (LineChange lineChange : lineChanges(oldLines, newLines)) {
            TextChange change = characterChange(oldLines, newLines, lineChange);
            if (change == null)
                continue;
            double squaredDistance = Math.min(
                    change.start().cell().squaredDistanceTo(point.x(), point.y()),
                    change.end().cell().squaredDistanceTo(point.x(), point.y()));
            if (squaredDistance < nearestSquaredDistance) {
                nearestChange = change;
                nearestSquaredDistance = squaredDistance;
            }
        }
        return nearestChange;
    }

    public Map<TextCharacter, TextCharacter> newCharacterByCharacter(RecognizedText newText) {
        List<List<TextCharacter>> oldLines = linesInScreenOrder(characters);
        List<List<TextCharacter>> newLines = linesInScreenOrder(newText.characters);
        Map<TextCharacter, TextCharacter> newCharacterByCharacter = new IdentityHashMap<>();
        int oldLineIndex = 0;
        int newLineIndex = 0;
        for (LineChange lineChange : lineChanges(oldLines, newLines)) {
            for (; oldLineIndex < lineChange.oldStartLineIndex(); oldLineIndex++, newLineIndex++)
                putCommonCharacters(oldLines.get(oldLineIndex), newLines.get(newLineIndex),
                        newCharacterByCharacter);
            putCommonCharacters(
                    lineCharacters(oldLines, lineChange.oldStartLineIndex(),
                            lineChange.oldEndLineIndex()),
                    lineCharacters(newLines, lineChange.newStartLineIndex(),
                            lineChange.newEndLineIndex()),
                    newCharacterByCharacter);
            oldLineIndex = lineChange.oldEndLineIndex();
            newLineIndex = lineChange.newEndLineIndex();
        }
        for (; oldLineIndex < oldLines.size(); oldLineIndex++, newLineIndex++)
            putCommonCharacters(oldLines.get(oldLineIndex), newLines.get(newLineIndex),
                    newCharacterByCharacter);
        return newCharacterByCharacter;
    }

    private static void putCommonCharacters(
            List<TextCharacter> oldCharacters, List<TextCharacter> newCharacters,
            Map<TextCharacter, TextCharacter> newCharacterByCharacter) {
        int commonStartLength = commonStartLength(oldCharacters, newCharacters);
        int commonEndLength = commonEndLength(oldCharacters, newCharacters, commonStartLength);
        for (int index = 0; index < commonStartLength; index++)
            newCharacterByCharacter.put(oldCharacters.get(index), newCharacters.get(index));
        for (int endDistance = 1; endDistance <= commonEndLength; endDistance++)
            newCharacterByCharacter.put(oldCharacters.get(oldCharacters.size() - endDistance),
                    newCharacters.get(newCharacters.size() - endDistance));
    }

    private record LineChange(int oldStartLineIndex, int oldEndLineIndex, int newStartLineIndex,
                              int newEndLineIndex) {
    }

    private static List<LineChange> lineChanges(List<List<TextCharacter>> oldLines,
                                                List<List<TextCharacter>> newLines) {
        // The longest common run of lines, not contiguous: the lines out of it changed.
        int[][] commonLineCounts = new int[oldLines.size() + 1][newLines.size() + 1];
        for (int oldLineIndex = oldLines.size() - 1; oldLineIndex >= 0; oldLineIndex--)
            for (int newLineIndex = newLines.size() - 1; newLineIndex >= 0; newLineIndex--)
                commonLineCounts[oldLineIndex][newLineIndex] =
                        sameText(oldLines.get(oldLineIndex), newLines.get(newLineIndex)) ?
                                commonLineCounts[oldLineIndex + 1][newLineIndex + 1] + 1 :
                                Math.max(commonLineCounts[oldLineIndex + 1][newLineIndex],
                                        commonLineCounts[oldLineIndex][newLineIndex + 1]);
        List<LineChange> lineChanges = new ArrayList<>();
        int oldLineIndex = 0;
        int newLineIndex = 0;
        while (oldLineIndex < oldLines.size() || newLineIndex < newLines.size()) {
            int changeOldLineIndex = oldLineIndex;
            int changeNewLineIndex = newLineIndex;
            while ((oldLineIndex < oldLines.size() || newLineIndex < newLines.size()) &&
                   !(oldLineIndex < oldLines.size() && newLineIndex < newLines.size() &&
                     sameText(oldLines.get(oldLineIndex), newLines.get(newLineIndex)))) {
                if (newLineIndex == newLines.size() || oldLineIndex < oldLines.size() &&
                    commonLineCounts[oldLineIndex + 1][newLineIndex] >=
                    commonLineCounts[oldLineIndex][newLineIndex + 1])
                    oldLineIndex++;
                else
                    newLineIndex++;
            }
            int oldLineCount = oldLineIndex - changeOldLineIndex;
            if (oldLineCount == newLineIndex - changeNewLineIndex)
                for (int offset = 0; offset < oldLineCount; offset++)
                    lineChanges.add(new LineChange(changeOldLineIndex + offset,
                            changeOldLineIndex + offset + 1, changeNewLineIndex + offset,
                            changeNewLineIndex + offset + 1));
            else
                lineChanges.add(new LineChange(changeOldLineIndex, oldLineIndex,
                        changeNewLineIndex, newLineIndex));
            oldLineIndex++;
            newLineIndex++;
        }
        return lineChanges;
    }

    /**
     * The lines from top to bottom, in rows: a row has the lines whose middle is in the cells of
     * its top line, from left to right.
     */
    private static List<List<TextCharacter>> linesInScreenOrder(List<TextCharacter> characters) {
        List<List<TextCharacter>> lines = new ArrayList<>(lines(characters));
        lines.sort(Comparator.comparingDouble(line -> line.getFirst().cell().center().y()));
        List<List<TextCharacter>> orderedLines = new ArrayList<>();
        int rowStart = 0;
        for (int lineIndex = 1; lineIndex <= lines.size(); lineIndex++) {
            Rectangle rowCell = lines.get(rowStart).getFirst().cell();
            if (lineIndex < lines.size() &&
                lines.get(lineIndex).getFirst().cell().center().y() <
                rowCell.y() + rowCell.height())
                continue;
            List<List<TextCharacter>> row = new ArrayList<>(lines.subList(rowStart, lineIndex));
            row.sort(Comparator.comparingInt(line -> line.getFirst().cell().x()));
            orderedLines.addAll(row);
            rowStart = lineIndex;
        }
        return orderedLines;
    }

    private static TextChange characterChange(List<List<TextCharacter>> oldLines,
                                              List<List<TextCharacter>> newLines,
                                              LineChange lineChange) {
        List<TextCharacter> oldCharacters = lineCharacters(oldLines,
                lineChange.oldStartLineIndex(), lineChange.oldEndLineIndex());
        List<TextCharacter> newCharacters = lineCharacters(newLines,
                lineChange.newStartLineIndex(), lineChange.newEndLineIndex());
        int commonStartLength = commonStartLength(oldCharacters, newCharacters);
        int commonEndLength = commonEndLength(oldCharacters, newCharacters, commonStartLength);
        int newCharacterEndIndex = newCharacters.size() - commonEndLength;
        if (commonStartLength < newCharacterEndIndex)
            return new TextChange(newCharacters.get(commonStartLength),
                    newCharacters.get(newCharacterEndIndex - 1));
        TextCharacter before = commonStartLength > 0 ? newCharacters.get(commonStartLength - 1) :
                lineChange.newStartLineIndex() > 0 ?
                        newLines.get(lineChange.newStartLineIndex() - 1).getLast() :
                        null;
        TextCharacter after = commonStartLength < newCharacters.size() ?
                newCharacters.get(commonStartLength) :
                lineChange.newEndLineIndex() < newLines.size() ?
                        newLines.get(lineChange.newEndLineIndex()).getFirst() : null;
        if (before == null && after == null)
            return null;
        boolean removalAtLineEnd = commonStartLength > 0 &&
                                   (commonStartLength == newCharacters.size() ||
                                    afterLineBreak(newCharacters, commonStartLength));
        return new TextChange(after == null || removalAtLineEnd ? before : after,
                before == null ? after : before);
    }

    private static List<TextCharacter> lineCharacters(List<List<TextCharacter>> lines,
                                                      int startLineIndex, int endLineIndex) {
        return lines.subList(startLineIndex, endLineIndex).stream().flatMap(List::stream)
                    .toList();
    }

    private static int commonStartLength(List<TextCharacter> oldCharacters,
                                         List<TextCharacter> newCharacters) {
        int commonStartLength = 0;
        while (commonStartLength < Math.min(oldCharacters.size(), newCharacters.size()) &&
               sameCharacter(oldCharacters, commonStartLength, newCharacters, commonStartLength))
            commonStartLength++;
        return commonStartLength;
    }

    private static int commonEndLength(List<TextCharacter> oldCharacters,
                                       List<TextCharacter> newCharacters, int commonStartLength) {
        int commonEndLength = 0;
        while (commonEndLength <
               Math.min(oldCharacters.size(), newCharacters.size()) - commonStartLength &&
               sameCharacter(oldCharacters, oldCharacters.size() - 1 - commonEndLength,
                       newCharacters, newCharacters.size() - 1 - commonEndLength))
            commonEndLength++;
        return commonEndLength;
    }

    /** A line break counts as a character: the join of two lines is a change. */
    private static boolean sameCharacter(List<TextCharacter> characters, int characterIndex,
                                         List<TextCharacter> otherCharacters,
                                         int otherCharacterIndex) {
        return characters.get(characterIndex).text()
                         .equals(otherCharacters.get(otherCharacterIndex).text()) &&
               afterLineBreak(characters, characterIndex) ==
               afterLineBreak(otherCharacters, otherCharacterIndex);
    }

    private static boolean afterLineBreak(List<TextCharacter> characters, int characterIndex) {
        return characterIndex > 0 && characters.get(characterIndex - 1).lineIndex() !=
                                     characters.get(characterIndex).lineIndex();
    }

    private static boolean sameText(List<TextCharacter> line, List<TextCharacter> otherLine) {
        if (line.size() != otherLine.size())
            return false;
        for (int characterIndex = 0; characterIndex < line.size(); characterIndex++)
            if (!line.get(characterIndex).text().equals(otherLine.get(characterIndex).text()))
                return false;
        return true;
    }

    public int nearestCharacterIndex(Point point) {
        int startOrderIndex = firstIndexFailing(characterIndexesInCenterYOrder.size(),
                orderIndex -> characters.get(characterIndexesInCenterYOrder.get(orderIndex))
                                        .cell().center().y() < point.y());
        int nearestCharacterIndex = 0;
        boolean nearestInLine = false;
        double nearestSquaredDistance = Double.MAX_VALUE, nearestCenterSquaredDistance = 0;
        for (int step : new int[]{1, -1}) {
            for (int orderIndex = step == 1 ? startOrderIndex : startOrderIndex - 1;
                 orderIndex >= 0 && orderIndex < characterIndexesInCenterYOrder.size();
                 orderIndex += step) {
                int characterIndex = characterIndexesInCenterYOrder.get(orderIndex);
                Rectangle rectangle = characters.get(characterIndex).cell();
                double leastVerticalDistance = Math.abs(rectangle.center().y() - point.y()) -
                                               tallestCharacterHeight / 2d;
                if (leastVerticalDistance > 0 &&
                    leastVerticalDistance * leastVerticalDistance > nearestSquaredDistance)
                    break;
                Rectangle blockRectangle = blockRectangles.get(blockIndex(characterIndex));
                boolean inLine = point.y() >= rectangle.y() &&
                                 point.y() <= rectangle.y() + rectangle.height() &&
                                 point.x() >= blockRectangle.x() &&
                                 point.x() <= blockRectangle.x() + blockRectangle.width();
                double squaredDistance = rectangle.squaredDistanceTo(point.x(), point.y());
                // Words can overlap, as when the reader reads a glyph twice: of the characters
                // that the point is in, it is on the one whose center is nearest.
                double centerSquaredDistance = squaredDistance > 0 ? 0 :
                        Math.pow(rectangle.center().x() - point.x(), 2) +
                        Math.pow(rectangle.center().y() - point.y(), 2);
                if (inLine && !nearestInLine ||
                    inLine == nearestInLine &&
                    (squaredDistance < nearestSquaredDistance ||
                     squaredDistance == nearestSquaredDistance &&
                     (centerSquaredDistance < nearestCenterSquaredDistance ||
                      centerSquaredDistance == nearestCenterSquaredDistance &&
                      characterIndex < nearestCharacterIndex))) {
                    nearestCharacterIndex = characterIndex;
                    nearestInLine = inLine;
                    nearestSquaredDistance = squaredDistance;
                    nearestCenterSquaredDistance = centerSquaredDistance;
                }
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
        Offset offset = mostVotedOffset(voteByOffset(blockWords, newRectanglesByWordText));
        return offset == null || offsetWordPercent(offset, blockWords, newRectanglesByWordText,
                scannedArea) < minBestOffsetWordPercent ? null : offset;
    }

    /**
     * Zero when most words of the area did not move. Null when less than half of the words that
     * moved agree on an offset. expectedOffset can be null: an offset near it needs fewer words.
     */
    public Offset areaOffsetIn(RecognizedText newText, Rectangle area, Offset expectedOffset) {
        Map<String, List<Rectangle>> newRectanglesByWordText = newText.rectanglesByWordText();
        List<Word> areaWords = lines.stream().flatMap(List::stream)
                                    .filter(word -> area.contains(word.rectangle().center().x(),
                                            word.rectangle().center().y()))
                                    .toList();
        List<Word> movedWords = areaWords.stream()
                                         .filter(word -> !unmoved(word, newRectanglesByWordText))
                                         .toList();
        // A few words can have a copy in the new text: those that a long scroll leaves, or those
        // that the recognizer reads in another way.
        Offset offset = agreedOffset(movedWords, newRectanglesByWordText, area, expectedOffset,
                minAreaOffsetWordPercent, expectedOffset == null ? 0 :
                        minUnexpectedOffsetWordPercent * areaWords.size());
        if (offset != null)
            return offset;
        return wordWeight(movedWords, newRectanglesByWordText) <
               minAreaOffsetWordPercent * wordWeight(areaWords, newRectanglesByWordText) ?
                new Offset(0, 0) : null;
    }

    /**
     * The line nearest to the point, and lineCount lines above and below it in the columns of its
     * block: that line can be the only one of its block.
     */
    public RecognizedText nearbyText(Point point, int lineCount) {
        int characterIndex = nearestCharacterIndex(point);
        Rectangle character = characters.get(characterIndex).cell();
        Rectangle block = blockRectangles.get(blockIndex(characterIndex));
        int distance = lineCount * character.height();
        Rectangle area = new Rectangle(block.x(), character.y() - distance, block.width(),
                character.height() + 2 * distance);
        return new RecognizedText(List.of(new TextBlock(lines.stream().filter(
                line -> !area.intersection(Rectangle.union(
                        line.stream().map(Word::rectangle).toList())).isEmpty()).toList())));
    }

    /**
     * The offset of the words of this text in newText. If enough of them are at expectedOffset,
     * that is the offset, even if more of them moved, as the lines below a paste do. Without an
     * expectedOffset (null), newText can be another text, and more of the words must agree. Null
     * if no offset has enough of the words.
     */
    public Offset offsetOfAllWordsIn(RecognizedText newText, Rectangle area,
                                     Offset expectedOffset) {
        List<Word> words = lines.stream().flatMap(List::stream).toList();
        Map<String, List<Rectangle>> newRectanglesByWordText = newText.rectanglesByWordText();
        if (expectedOffset != null &&
            offsetWordPercent(expectedOffset, words, newRectanglesByWordText, area) >=
            minExpectedOffsetWordPercent)
            return expectedOffset;
        return agreedOffset(words, newRectanglesByWordText, area, expectedOffset,
                expectedOffset == null ? minOtherTextOffsetWordPercent :
                        minAreaOffsetWordPercent, words.size() / 2d);
    }

    /**
     * The offset with the most votes, if newText has enough of the words there, or the one near
     * expectedOffset, which can be null, if newText has as many of them there. Null without one.
     */
    private Offset agreedOffset(List<Word> words,
                                Map<String, List<Rectangle>> newRectanglesByWordText,
                                Rectangle area, Offset expectedOffset, double minWordPercent,
                                double minWordCount) {
        Map<Offset, Double> voteByOffset = voteByOffset(words, newRectanglesByWordText);
        Offset votedOffset = mostVotedOffset(voteByOffset);
        double votedWordPercent = votedOffset == null ||
                offsetWords(votedOffset, words, newRectanglesByWordText).size() < minWordCount ? 0 :
                offsetWordPercent(votedOffset, words, newRectanglesByWordText, area);
        if (votedWordPercent < minWordPercent)
            votedOffset = null;
        if (expectedOffset == null)
            return votedOffset;
        voteByOffset.keySet().removeIf(
                otherOffset -> !otherOffset.near(expectedOffset, medianWordHeight));
        Offset nearExpectedOffset = mostVotedOffset(voteByOffset);
        double nearExpectedWordPercent = nearExpectedOffset == null ? 0 :
                offsetWordPercent(nearExpectedOffset, words, newRectanglesByWordText, area);
        return nearExpectedWordPercent >= minExpectedOffsetWordPercent &&
               (votedOffset == null || nearExpectedWordPercent >= votedWordPercent) ?
                nearExpectedOffset : votedOffset;
    }

    /** A scroll keeps the height of a word: a caret beside a word can make its box taller. */
    private Map<Offset, Double> voteByOffset(
            List<Word> words, Map<String, List<Rectangle>> newRectanglesByWordText) {
        Map<Offset, Double> voteByOffset = new HashMap<>();
        for (Word word : words) {
            List<Rectangle> newRectangles =
                    newRectanglesByWordText.getOrDefault(word.text(), List.of());
            for (Rectangle newRectangle : newRectangles)
                if (Math.abs(newRectangle.height() - word.rectangle().height()) <=
                    allowedOffsetDifferencePixelCount)
                    voteByOffset.merge(Offset.between(word.rectangle(), newRectangle),
                            1d / newRectangles.size(), Double::sum);
        }
        return voteByOffset;
    }

    private Offset mostVotedOffset(Map<Offset, Double> voteByOffset) {
        if (voteByOffset.isEmpty())
            return null;
        Map<Offset, Double> voteByCell = new HashMap<>();
        voteByOffset.forEach((offset, vote) -> voteByCell.merge(cell(offset), vote, Double::sum));
        Offset mostVotedOffset = Collections.max(voteByOffset.entrySet(),
                Map.Entry.comparingByValue()).getKey();
        double bestNearOffsetVote = nearOffsetVote(voteByOffset, mostVotedOffset);
        for (Offset offset : voteByOffset.keySet()) {
            // The margin is for the sums in another order: an offset that ties is not skipped.
            if (nearCellVote(voteByCell, offset) * (1 + 1e-9) < bestNearOffsetVote)
                continue;
            double nearOffsetVote = nearOffsetVote(voteByOffset, offset);
            if (nearOffsetVote > bestNearOffsetVote) {
                mostVotedOffset = offset;
                bestNearOffsetVote = nearOffsetVote;
            }
        }
        Offset bestNearOffset = mostVotedOffset;
        return voteByOffset.keySet().stream()
                           .filter(offset -> offset.near(bestNearOffset,
                                   allowedOffsetDifferencePixelCount))
                           .max(Comparator.comparingDouble(voteByOffset::get))
                           .orElse(null);
    }

    /** Of the words that the offset leaves in the area, those that the new text has there. */
    private double offsetWordPercent(Offset offset, List<Word> words,
                                     Map<String, List<Rectangle>> newRectanglesByWordText,
                                     Rectangle area) {
        List<Word> areaWords = words.stream().filter(word -> {
            Point center = word.rectangle().center();
            return area.contains(center.x() + offset.x(), center.y() + offset.y());
        }).toList();
        return areaWords.isEmpty() ? 0 :
                wordWeight(offsetWords(offset, areaWords, newRectanglesByWordText),
                        newRectanglesByWordText) /
                wordWeight(areaWords, newRectanglesByWordText);
    }

    /** The words that the new text has at the offset. */
    private List<Word> offsetWords(Offset offset, List<Word> words,
                                   Map<String, List<Rectangle>> newRectanglesByWordText) {
        return words.stream().filter(
                word -> newRectanglesByWordText.getOrDefault(word.text(), List.of()).stream()
                        .anyMatch(newRectangle -> Offset.between(word.rectangle(), newRectangle)
                                .near(offset, allowedOffsetDifferencePixelCount))).toList();
    }

    /**
     * A word that the new text has n times counts 1/n: the lines of a log or of a table have many
     * words in common.
     */
    private static double wordWeight(List<Word> words,
                                     Map<String, List<Rectangle>> newRectanglesByWordText) {
        return words.stream()
                    .mapToDouble(word -> 1d / newRectanglesByWordText.getOrDefault(word.text(),
                            List.of(word.rectangle())).size())
                    .sum();
    }

    /**
     * The box around the lines that have a word that moved by the offset, in the two texts. A
     * word moved if the other text has it at the offset and not at its place. Null without such
     * a word.
     */
    public Rectangle movedTextRectangle(RecognizedText newText, Offset offset) {
        List<Rectangle> rectangles = new ArrayList<>(movedLineRectangles(newText, offset));
        rectangles.addAll(newText.movedLineRectangles(this, new Offset(-offset.x(), -offset.y())));
        return rectangles.isEmpty() ? null : Rectangle.union(rectangles);
    }

    private List<Rectangle> movedLineRectangles(RecognizedText otherText, Offset offset) {
        Map<String, List<Rectangle>> otherRectanglesByWordText = otherText.rectanglesByWordText();
        return lines.stream()
                    .filter(line -> line.stream().anyMatch(
                            word -> moved(word, otherRectanglesByWordText, offset)))
                    .map(line -> Rectangle.union(line.stream().map(Word::rectangle).toList()))
                    .toList();
    }

    /** A } can move to where another } was: only a word that each text has once counts. */
    public boolean unmovedWordIn(RecognizedText newText, Rectangle area,
                                 Rectangle excludedArea) {
        Map<String, List<Rectangle>> rectanglesByWordText = rectanglesByWordText();
        Map<String, List<Rectangle>> newRectanglesByWordText = newText.rectanglesByWordText();
        for (List<Word> line : lines)
            for (Word word : line) {
                Point center = word.rectangle().center();
                if (area.contains(center.x(), center.y()) &&
                    !excludedArea.contains(center.x(), center.y()) &&
                    rectanglesByWordText.get(word.text()).size() == 1 &&
                    newRectanglesByWordText.getOrDefault(word.text(), List.of()).size() == 1 &&
                    unmoved(word, newRectanglesByWordText))
                    return true;
            }
        return false;
    }

    private boolean unmoved(Word word, Map<String, List<Rectangle>> newRectanglesByWordText) {
        return newRectanglesByWordText.getOrDefault(word.text(), List.of()).stream()
                                      .anyMatch(newRectangle -> Offset.between(word.rectangle(),
                                              newRectangle).near(new Offset(0, 0),
                                              allowedOffsetDifferencePixelCount));
    }

    private boolean moved(Word word, Map<String, List<Rectangle>> otherRectanglesByWordText,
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
     * The center of a character of a line among the lines that have a character in the area, or
     * of the last of these lines. The character has that index in its line, or it is the last
     * one. Null without such a line.
     */
    public Point characterCenterInLine(Rectangle area, int areaLineIndex,
                                       int lineCharacterIndex) {
        List<Integer> startCharacterIndexes = new ArrayList<>();
        for (int characterIndex = 0; characterIndex < characters.size(); characterIndex++) {
            TextCharacter character = characters.get(characterIndex);
            Point center = character.cell().center();
            if (!area.contains(center.x(), center.y()) || !startCharacterIndexes.isEmpty() &&
                characters.get(startCharacterIndexes.getLast()).lineIndex() ==
                character.lineIndex())
                continue;
            startCharacterIndexes.add(objectStartCharacterIndex(TextObject.LINE, characterIndex));
        }
        if (startCharacterIndexes.isEmpty())
            return null;
        int startCharacterIndex = startCharacterIndexes.get(
                Math.min(Math.max(0, areaLineIndex), startCharacterIndexes.size() - 1));
        return characterCenter(Math.min(startCharacterIndex + lineCharacterIndex,
                objectEndCharacterIndex(TextObject.LINE, startCharacterIndex)));
    }

    public Rectangle nearestCharacterRectangle(Point point, Rectangle area) {
        Rectangle nearestRectangle = null;
        double nearestSquaredDistance = Double.MAX_VALUE;
        for (TextCharacter character : characters) {
            Rectangle rectangle = character.cell();
            if (!area.contains(rectangle.center().x(), rectangle.center().y()))
                continue;
            double squaredDistance = rectangle.squaredDistanceTo(point.x(), point.y());
            if (squaredDistance < nearestSquaredDistance) {
                nearestRectangle = rectangle;
                nearestSquaredDistance = squaredDistance;
            }
        }
        return nearestRectangle;
    }

    /** A cell is as wide as the near offsets of an offset, so they are in at most 4 cells. */
    private Offset cell(Offset offset) {
        int cellSize = 2 * allowedOffsetDifferencePixelCount + 1;
        return new Offset(Math.floorDiv(offset.x(), cellSize),
                Math.floorDiv(offset.y(), cellSize));
    }

    /** At least the near offset vote: the votes of the cells of the near offsets. */
    private double nearCellVote(Map<Offset, Double> voteByCell, Offset offset) {
        Offset firstCell = cell(new Offset(offset.x() - allowedOffsetDifferencePixelCount,
                offset.y() - allowedOffsetDifferencePixelCount));
        Offset lastCell = cell(new Offset(offset.x() + allowedOffsetDifferencePixelCount,
                offset.y() + allowedOffsetDifferencePixelCount));
        double nearCellVote = 0;
        for (int x = firstCell.x(); x <= lastCell.x(); x++)
            for (int y = firstCell.y(); y <= lastCell.y(); y++)
                nearCellVote += voteByCell.getOrDefault(new Offset(x, y), 0d);
        return nearCellVote;
    }

    private double nearOffsetVote(Map<Offset, Double> voteByOffset, Offset offset) {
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
        return characters.get(characterIndex).cell().center();
    }

    /** The characters between two objects, as the blank between two words, are one object. */
    private boolean nextCharacterInSameObject(TextObject textObject, int characterIndex) {
        if (characterIndex + 1 >= characters.size())
            return false;
        if (!inObject(textObject, characterIndex))
            return !inObject(textObject, characterIndex + 1);
        if (!inObject(textObject, characterIndex + 1))
            return false;
        TextCharacter nextCharacter = characters.get(characterIndex + 1);
        return switch (textObject) {
            case CHARACTER -> false;
            case WORD -> !nextCharacter.longWordStart() &&
                         nextCharacter.keyword() == characters.get(characterIndex).keyword();
            case LONG_WORD -> !nextCharacter.longWordStart();
            case LINE -> nextCharacterInSameLine(characterIndex);
            case SENTENCE -> !nextCharacter.sentenceStart();
            case PARAGRAPH -> Collections.binarySearch(paragraphStartCharacterIndexes,
                    characterIndex + 1) < 0;
            case GAP -> true;
            case BLOCK -> Collections.binarySearch(blockStartCharacterIndexes,
                    characterIndex + 1) < 0;
        };
    }

    public int linePitch(Point point) {
        int characterIndex = nearestCharacterIndex(point);
        return characters.get(characterIndex).cell().height();
    }

    public double columnPitch(Point point) {
        int characterIndex = nearestCharacterIndex(point);
        return (double) characters.get(characterIndex).cell().width() /
               columnWidth(characterIndex);
    }

    public Rectangle textRectangle() {
        return Rectangle.union(blockRectangles);
    }

    public List<TextCharacter> rangeCharacters(Point point, Point otherPoint, TextObject unit,
                                               boolean rangeRectangleEnabled,
                                               boolean rangeEndIncluded,
                                               boolean rectangleReachesLineEnd) {
        if (characters.isEmpty())
            return List.of();
        int characterIndex = nearestCharacterIndex(point);
        int otherCharacterIndex = nearestCharacterIndex(otherPoint);
        int firstCharacterIndex = Math.min(characterIndex, otherCharacterIndex);
        int lastCharacterIndex = Math.max(characterIndex, otherCharacterIndex);
        if (!rangeRectangleEnabled)
            return characters.subList(objectStartCharacterIndex(unit, firstCharacterIndex),
                    !rangeEndIncluded && characterIndex != otherCharacterIndex ?
                            objectStartCharacterIndex(unit, lastCharacterIndex) :
                            objectEndCharacterIndex(unit, lastCharacterIndex) + 1);
        Rectangle rangeRectangle =
                Rectangle.union(List.of(characters.get(characterIndex).cell(),
                        characters.get(otherCharacterIndex).cell()));
        List<TextCharacter> rangeCharacters = new ArrayList<>();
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
            for (TextCharacter character : characters.subList(
                    blockStartCharacterIndexes.get(blockIndex), blockEndIndex)) {
                Point center = character.cell().center();
                if (blockRangeRectangle.contains(center.x(), center.y()))
                    rangeCharacters.add(character);
            }
        }
        return rangeCharacters;
    }

    /** Null without text, or when the range cannot grow past an end of the text. */
    public Range objectRange(TextObject textObject, boolean outer, Point target, Point otherEnd,
                             int multiplier) {
        if (characters.isEmpty())
            return null;
        int targetIndex = nearestCharacterIndex(target);
        int otherEndIndex = nearestCharacterIndex(otherEnd);
        int count = Math.max(1, multiplier);
        int first = objectStartCharacterIndex(textObject, targetIndex);
        int last = objectEndCharacterIndex(textObject, targetIndex);
        boolean rangeBecomesObject = targetIndex == otherEndIndex ||
                textObject.linewise() && characters.get(targetIndex).lineIndex() ==
                                     characters.get(otherEndIndex).lineIndex() &&
                (Math.min(targetIndex, otherEndIndex) > first ||
                 Math.max(targetIndex, otherEndIndex) < last);
        if (rangeBecomesObject) {
            boolean inObject = inObject(textObject, targetIndex);
            if (outer && last + 1 < characters.size() &&
                inObject(textObject, last + 1) != inObject)
                last = objectEndCharacterIndex(textObject, last + 1);
            else if (outer && first > 0 && inObject(textObject, first - 1) != inObject)
                first = objectStartCharacterIndex(textObject, first - 1);
            int maxLast = textObject == TextObject.CHARACTER ?
                    objectEndCharacterIndex(TextObject.LINE, targetIndex) : characters.size() - 1;
            for (int objectIndex = 1; objectIndex < count && last < maxLast; objectIndex++)
                last = objectEdgeCharacterIndex(textObject, outer, last + 1, true);
            return new Range(characterCenter(first), characterCenter(last));
        }
        boolean forward = targetIndex > otherEndIndex;
        int end = !textObject.linewise() ? targetIndex : forward ?
                objectEndCharacterIndex(TextObject.LINE, targetIndex) :
                objectStartCharacterIndex(TextObject.LINE, targetIndex);
        for (int objectIndex = 0; objectIndex < count; objectIndex++) {
            int nextCharacterIndex = end + (forward ? 1 : -1);
            if (nextCharacterIndex < 0 || nextCharacterIndex >= characters.size())
                break;
            end = objectEdgeCharacterIndex(textObject, outer, nextCharacterIndex, forward);
        }
        return end == targetIndex ? null : new Range(otherEnd, characterCenter(end));
    }

    /**
     * The last character of the object at the character, or its first one backward. The outer
     * object adds the blank or the gap on that side.
     */
    private int objectEdgeCharacterIndex(TextObject textObject, boolean outer, int characterIndex,
                                         boolean forward) {
        int end = forward ? objectEndCharacterIndex(textObject, characterIndex) :
                objectStartCharacterIndex(textObject, characterIndex);
        int nextCharacterIndex = end + (forward ? 1 : -1);
        if (outer && nextCharacterIndex >= 0 && nextCharacterIndex < characters.size() &&
            inObject(textObject, nextCharacterIndex) != inObject(textObject, characterIndex))
            return forward ? objectEndCharacterIndex(textObject, nextCharacterIndex) :
                    objectStartCharacterIndex(textObject, nextCharacterIndex);
        return end;
    }

    private record MatchCharacterIndexes(int first, int last) {
    }

    /** Null if there is no such match. */
    public Range matchRange(List<TextMatch> textMatches, boolean forward, Point target,
                            Point otherEnd, int multiplier, boolean wrapEnabled) {
        List<MatchCharacterIndexes> matches = new ArrayList<>();
        for (TextMatch textMatch : textMatches) {
            int first = -1;
            int last = -1;
            for (int characterIndex = 0; characterIndex < characters.size(); characterIndex++) {
                Point center = characterCenter(characterIndex);
                if (first == -1 &&
                    textMatch.matchCells().getFirst().contains(center.x(), center.y()))
                    first = characterIndex;
                if (textMatch.matchCells().getLast().contains(center.x(), center.y()))
                    last = characterIndex;
            }
            if (first != -1)
                matches.add(new MatchCharacterIndexes(first, last));
        }
        if (matches.isEmpty())
            return null;
        matches.sort(Comparator.comparingInt(MatchCharacterIndexes::first));
        int step = forward ? 1 : -1;
        int targetIndex = nearestCharacterIndex(target);
        boolean rangeBecomesMatch = targetIndex == nearestCharacterIndex(otherEnd);
        int searchStartIndex = rangeBecomesMatch ? targetIndex : targetIndex + step;
        int matchIndex = -1;
        for (int index = 0; index < matches.size(); index++) {
            MatchCharacterIndexes match = matches.get(index);
            if (forward && match.last() >= searchStartIndex) {
                matchIndex = index;
                break;
            }
            if (!forward && match.first() <= searchStartIndex)
                matchIndex = index;
        }
        if (matchIndex == -1 && !wrapEnabled)
            return null;
        if (matchIndex == -1)
            matchIndex = forward ? 0 : matches.size() - 1;
        int count = Math.max(1, multiplier);
        if (rangeBecomesMatch) {
            MatchCharacterIndexes match = matches.get(matchIndex);
            MatchCharacterIndexes lastMatch = matches.get(
                    Math.clamp(matchIndex + step * (count - 1), 0, matches.size() - 1));
            return forward ?
                    new Range(characterCenter(match.first()), characterCenter(lastMatch.last())) :
                    new Range(characterCenter(match.last()), characterCenter(lastMatch.first()));
        }
        int lastMatchIndex = matchIndex + step * (count - 1);
        MatchCharacterIndexes lastMatch = matches.get(wrapEnabled ?
                Math.floorMod(lastMatchIndex, matches.size()) :
                Math.clamp(lastMatchIndex, 0, matches.size() - 1));
        return new Range(otherEnd,
                characterCenter(forward ? lastMatch.last() : lastMatch.first()));
    }

    /** Null if there is no such pair. */
    public Range bracketRange(BracketPair bracketPair, boolean outer, Point target,
                              Point otherEnd, int multiplier) {
        if (characters.isEmpty())
            return null;
        int targetIndex = nearestCharacterIndex(target);
        int otherEndIndex = nearestCharacterIndex(otherEnd);
        int first = Math.min(targetIndex, otherEndIndex);
        int last = Math.max(targetIndex, otherEndIndex);
        int count = Math.max(1, multiplier);
        int openingIndex = characters.get(first).text().equals(bracketPair.opening) ? first :
                unmatchedBracketCharacterIndex(first - 1, bracketPair, false);
        if (openingIndex < 0 && first == last) {
            int lineEndIndex = objectEndCharacterIndex(TextObject.LINE, first);
            do
                first++;
            while (first <= lineEndIndex &&
                   !characters.get(first).text().equals(bracketPair.opening));
            openingIndex = first <= lineEndIndex ? first : -1;
            last = first;
        }
        for (; openingIndex >= 0;
             openingIndex = unmatchedBracketCharacterIndex(openingIndex - 1, bracketPair, false)) {
            int closingIndex = unmatchedBracketCharacterIndex(openingIndex + 1, bracketPair, true);
            int objectFirst = outer ? openingIndex : openingIndex + 1;
            int objectLast = outer ? closingIndex : closingIndex - 1;
            if (objectGrowsRange(objectFirst, objectLast, first, last) && --count == 0)
                return new Range(characterCenter(objectFirst), characterCenter(objectLast));
        }
        return null;
    }

    /** A range of one character takes any object. A longer range grows to a larger object. */
    private static boolean objectGrowsRange(int objectFirst, int objectLast, int first,
                                            int last) {
        return objectFirst <= objectLast &&
               (first == last || objectFirst <= first && objectLast >= last &&
                                 (objectFirst < first || objectLast > last));
    }

    /** Null if there is no such pair. */
    public Range quoteRange(String quote, boolean outer, Point target, Point otherEnd,
                            int multiplier) {
        if (characters.isEmpty())
            return null;
        int targetIndex = nearestCharacterIndex(target);
        int otherEndIndex = nearestCharacterIndex(otherEnd);
        int lineStartIndex = objectStartCharacterIndex(TextObject.LINE, targetIndex);
        int lineEndIndex = objectEndCharacterIndex(TextObject.LINE, targetIndex);
        List<Integer> quoteIndexes = new ArrayList<>();
        for (int characterIndex = lineStartIndex; characterIndex <= lineEndIndex; characterIndex++)
            if (characters.get(characterIndex).text().equals(quote) &&
                (characterIndex == lineStartIndex ||
                 !characters.get(characterIndex - 1).text().equals("\\")))
                quoteIndexes.add(characterIndex);
        int quoteCountBefore = 0;
        while (quoteCountBefore < quoteIndexes.size() &&
               quoteIndexes.get(quoteCountBefore) < targetIndex)
            quoteCountBefore++;
        int openingQuote = quoteCountBefore - quoteCountBefore % 2;
        if (openingQuote + 1 >= quoteIndexes.size())
            return null;
        int openingIndex = quoteIndexes.get(openingQuote);
        int closingIndex = quoteIndexes.get(openingQuote + 1);
        int first = Math.min(targetIndex, otherEndIndex);
        int last = Math.max(targetIndex, otherEndIndex);
        boolean withQuotes = outer || multiplier >= 2 ||
                             first < last && first == openingIndex + 1 &&
                             last == closingIndex - 1;
        int objectFirst = withQuotes ? openingIndex : openingIndex + 1;
        int objectLast = withQuotes ? closingIndex : closingIndex - 1;
        if (outer && objectLast < lineEndIndex && characters.get(objectLast + 1).blank())
            objectLast++;
        else if (outer && objectFirst > lineStartIndex &&
                 characters.get(objectFirst - 1).blank())
            objectFirst--;
        return objectFirst > objectLast ? null :
                new Range(characterCenter(objectFirst), characterCenter(objectLast));
    }

    /** Null if there is no such pair. */
    public Range tagRange(boolean outer, Point target, Point otherEnd, int multiplier) {
        if (characters.isEmpty())
            return null;
        int targetIndex = nearestCharacterIndex(target);
        int otherEndIndex = nearestCharacterIndex(otherEnd);
        int first = Math.min(targetIndex, otherEndIndex);
        int last = Math.max(targetIndex, otherEndIndex);
        int blockIndex = blockIndex(targetIndex);
        int blockStartIndex = blockStartCharacterIndexes.get(blockIndex);
        if (blockIndex(first) != blockIndex || blockIndex(last) != blockIndex)
            return null;
        MatchText blockText = blockText(characters.subList(blockStartIndex,
                blockIndex + 1 < blockStartCharacterIndexes.size() ?
                        blockStartCharacterIndexes.get(blockIndex + 1) : characters.size()));
        int[] textIndexes = blockText.characterTextIndexes();
        int firstTextIndex = textIndexes[first - blockStartIndex];
        int lastTextIndex = textIndexes[last - blockStartIndex];
        int count = Math.max(1, multiplier);
        for (TagPair tagPair : tagPairs(blockText.text())) {
            if (tagPair.openingStart() > firstTextIndex || tagPair.closingEnd() <= lastTextIndex)
                continue;
            for (boolean withTags : outer ? List.of(true) :
                    first == last ? List.of(false) : List.of(false, true)) {
                int textStart = withTags ? tagPair.openingStart() : tagPair.openingEnd();
                int textEnd = withTags ? tagPair.closingEnd() : tagPair.closingStart();
                int objectFirst = blockStartIndex + firstIndexFailing(textIndexes.length,
                        index -> textIndexes[index] < textStart);
                int objectLast = blockStartIndex + firstIndexFailing(textIndexes.length,
                        index -> textIndexes[index] < textEnd) - 1;
                if (objectGrowsRange(objectFirst, objectLast, first, last) && --count == 0)
                    return new Range(characterCenter(objectFirst), characterCenter(objectLast));
            }
        }
        return null;
    }

    private record TagPair(int openingStart, int openingEnd, int closingStart, int closingEnd) {
    }

    private record OpeningTag(String name, int start, int end) {
    }

    /**
     * In the order of their closing tags: a pair comes after the pairs in it. A tag with no
     * closing tag, as <br>, is in no pair.
     */
    private static List<TagPair> tagPairs(String text) {
        List<TagPair> tagPairs = new ArrayList<>();
        Deque<OpeningTag> openingTags = new ArrayDeque<>();
        Matcher tag = tagPattern.matcher(text);
        while (tag.find()) {
            String name = tag.group(2);
            if (tag.group(1).isEmpty()) {
                openingTags.push(new OpeningTag(name, tag.start(), tag.end()));
                continue;
            }
            if (openingTags.stream().noneMatch(openingTag -> openingTag.name().equals(name)))
                continue;
            OpeningTag openingTag;
            do
                openingTag = openingTags.pop();
            while (!openingTag.name().equals(name));
            tagPairs.add(new TagPair(openingTag.start(), openingTag.end(), tag.start(),
                    tag.end()));
        }
        return tagPairs;
    }

    public static String rangeText(List<List<TextCharacter>> rangeLines, TextObject unit,
                                   boolean rangeRectangleEnabled) {
        if (rangeRectangleEnabled)
            return rectangleText(rangeLines);
        StringBuilder text = new StringBuilder();
        for (int lineIndex = 0; lineIndex < rangeLines.size(); lineIndex++) {
            List<TextCharacter> line = rangeLines.get(lineIndex);
            int startColumn =
                    lineIndex == 0 && !unit.linewise() ? line.getFirst().firstColumn() : 1;
            if (lineIndex > 0)
                text.append('\n');
            text.append(columnText(line, startColumn, startColumn).text());
        }
        if (unit.linewise())
            text.append('\n');
        return text.toString();
    }

    /** Blocks above each other have the same blockColumnIndex. */
    private record RectangleLine(List<TextCharacter> characters, int blockColumnIndex) {
    }

    /** A line of text for each row of the screen, with a tab between blocks side by side. */
    private static String rectangleText(List<List<TextCharacter>> rangeLines) {
        List<TreeMap<Integer, List<TextCharacter>>> rows = rectangleRows(rangeLines);
        Map<Integer, Integer> leftColumnByBlockColumnIndex = new HashMap<>();
        for (TreeMap<Integer, List<TextCharacter>> row : rows)
            row.forEach((blockColumnIndex, line) -> leftColumnByBlockColumnIndex.merge(
                    blockColumnIndex, line.getFirst().firstColumn(), Math::min));
        StringBuilder text = new StringBuilder();
        for (int rowIndex = 0; rowIndex < rows.size(); rowIndex++) {
            TreeMap<Integer, List<TextCharacter>> row = rows.get(rowIndex);
            if (rowIndex > 0)
                text.append('\n');
            for (int blockColumnIndex = 0; blockColumnIndex <= row.lastKey();
                 blockColumnIndex++) {
                if (blockColumnIndex > 0)
                    text.append('\t');
                if (!row.containsKey(blockColumnIndex))
                    continue;
                int leftColumn = leftColumnByBlockColumnIndex.get(blockColumnIndex);
                text.append(columnText(row.get(blockColumnIndex), leftColumn, leftColumn).text());
            }
        }
        return text.toString();
    }

    /** The lines of each row of the screen, by blockColumnIndex. */
    private static List<TreeMap<Integer, List<TextCharacter>>> rectangleRows(
            List<List<TextCharacter>> rangeLines) {
        List<List<TextCharacter>> sortedRangeLines = new ArrayList<>(rangeLines);
        sortedRangeLines.sort(Comparator.comparingInt(line -> line.getFirst().blockLeft()));
        List<RectangleLine> rectangleLines = new ArrayList<>();
        int blockColumnIndex = -1;
        int right = Integer.MIN_VALUE;
        for (List<TextCharacter> line : sortedRangeLines) {
            if (line.getFirst().blockLeft() >= right)
                blockColumnIndex++;
            rectangleLines.add(new RectangleLine(line, blockColumnIndex));
            Rectangle lastCharacter = line.getLast().cell();
            right = Math.max(right, lastCharacter.x() + lastCharacter.width());
        }
        rectangleLines.sort(Comparator.comparingDouble(
                line -> line.characters().getFirst().cell().center().y()));
        List<TreeMap<Integer, List<TextCharacter>>> rows = new ArrayList<>();
        double rowCenterY = 0;
        for (RectangleLine line : rectangleLines) {
            Rectangle character = line.characters().getFirst().cell();
            if (rows.isEmpty() || rows.getLast().containsKey(line.blockColumnIndex()) ||
                character.center().y() - rowCenterY >
                maxRowOffsetLineHeightPercent * character.height()) {
                rows.add(new TreeMap<>());
                rowCenterY = character.center().y();
            }
            rows.getLast().put(line.blockColumnIndex(), line.characters());
        }
        return rows;
    }

    public record RangeSize(int lineCount, int columnCount) {
    }

    /** Blocks side by side add their columns. */
    public static RangeSize rangeSize(List<List<TextCharacter>> rangeLines,
                                      boolean rangeRectangleEnabled) {
        List<TreeMap<Integer, List<TextCharacter>>> rows = rectangleRows(rangeLines);
        Map<Integer, List<TextCharacter>> charactersByBlockColumnIndex = new HashMap<>();
        for (TreeMap<Integer, List<TextCharacter>> row : rows)
            row.forEach((blockColumnIndex, line) -> charactersByBlockColumnIndex.computeIfAbsent(
                    blockColumnIndex, index -> new ArrayList<>()).addAll(line));
        int columnCount = 0;
        for (List<TextCharacter> characters : charactersByBlockColumnIndex.values())
            columnCount +=
                    characters.stream().mapToInt(TextCharacter::lastColumn).max().getAsInt() -
                    characters.stream().mapToInt(TextCharacter::firstColumn).min().getAsInt() + 1;
        return new RangeSize(rangeRectangleEnabled ? rows.size() : rangeLines.size(), columnCount);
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

    private int blockIndex(int characterIndex) {
        int blockIndex =
                Collections.binarySearch(blockStartCharacterIndexes, characterIndex);
        return blockIndex >= 0 ? blockIndex : -blockIndex - 2;
    }

    /**
     * The nearest block on that side of the block: it overlaps the block by at most half of the
     * shorter of the two in that direction. The blocks that share rows with the block come
     * first, or columns for up and down. The nearest has the smallest gap to it plus two times
     * its gap to the row of the point, or its column for up and down. Null if there is none.
     */
    /**
     * In the block beside the block of the point, the line nearest to the point: the center of its
     * first character, or of its last one backward. Null without a block on that side.
     */
    public Point nudgedBlockLineCharacterCenter(Point point, boolean forward) {
        if (characters.isEmpty())
            return null;
        Rectangle block = nudgedBlockRectangle(
                blockRectangles.get(blockIndex(nearestCharacterIndex(point))), point, true,
                forward);
        if (block == null)
            return null;
        int blockIndex = blockRectangles.indexOf(block);
        int blockEndIndex = blockIndex + 1 < blockStartCharacterIndexes.size() ?
                blockStartCharacterIndexes.get(blockIndex + 1) : characters.size();
        int nearestCharacterIndex = blockStartCharacterIndexes.get(blockIndex);
        for (int characterIndex = nearestCharacterIndex + 1; characterIndex < blockEndIndex;
             characterIndex++)
            if (Math.abs(characters.get(characterIndex).cell().center().y() - point.y()) <
                Math.abs(characters.get(nearestCharacterIndex).cell().center().y() -
                         point.y()))
                nearestCharacterIndex = characterIndex;
        return characterCenter(forward ?
                objectStartCharacterIndex(TextObject.LINE, nearestCharacterIndex) :
                objectEndCharacterIndex(TextObject.LINE, nearestCharacterIndex));
    }

    public Rectangle nudgedBlockRectangle(Rectangle block, Point point, boolean horizontal,
                                          boolean forward) {
        for (boolean sharingRowsOrColumns : List.of(true, false)) {
            Rectangle nearestBlock = null;
            long nearestDistance = 0;
            for (Rectangle otherBlock : blockRectangles) {
                int facingGap = facingGap(block, otherBlock, horizontal, forward);
                int shorterLength = horizontal ? Math.min(block.width(), otherBlock.width()) :
                        Math.min(block.height(), otherBlock.height());
                int sideGap = horizontal ?
                        gap(block.y(), block.height(), otherBlock.y(), otherBlock.height()) :
                        gap(block.x(), block.width(), otherBlock.x(), otherBlock.width());
                int pointGap = horizontal ?
                        gap((int) point.y(), 1, otherBlock.y(), otherBlock.height()) :
                        gap((int) point.x(), 1, otherBlock.x(), otherBlock.width());
                if (facingGap < -shorterLength / 2 || sharingRowsOrColumns && sideGap > 0)
                    continue;
                long distance = Math.max(0, facingGap) + 2L * pointGap;
                if (nearestBlock == null || distance < nearestDistance) {
                    nearestBlock = otherBlock;
                    nearestDistance = distance;
                }
            }
            if (nearestBlock != null)
                return nearestBlock;
        }
        return null;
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
                                        .cell().center().y() < cell.y());
             orderIndex < characterIndexesInCenterYOrder.size(); orderIndex++) {
            TextCharacter character =
                    characters.get(characterIndexesInCenterYOrder.get(orderIndex));
            Point center = character.cell().center();
            if (center.y() >= cell.y() + cell.height())
                break;
            if (cell.contains(center.x(), center.y()))
                cellCharacters.add(character);
        }
        if (cellCharacters.isEmpty())
            return point;
        for (TextCharacter character : cellCharacters)
            if (character.cell().nearestPixel(point.x(), point.y()).equals(point))
                return character.cell().center();
        Map<Integer, Double> lineDistanceByLineIndex = new HashMap<>();
        for (TextCharacter character : cellCharacters) {
            Rectangle rectangle = character.cell();
            lineDistanceByLineIndex.merge(character.lineIndex(), Math.abs(Math.clamp(point.y(),
                    rectangle.y(), rectangle.y() + rectangle.height()) - point.y()), Math::min);
        }
        int nearestLineIndex = Collections.min(lineDistanceByLineIndex.entrySet(),
                Map.Entry.comparingByValue()).getKey();
        return cellCharacters.stream()
                             .filter(character -> character.lineIndex() == nearestLineIndex)
                             .min(Comparator.comparingDouble(character ->
                                     Math.abs(character.cell().center().x() - point.x())))
                             .orElseThrow()
                             .cell()
                             .center();
    }

    /** The first index whose test fails, when the test passes for each index before it only. */
    public static int firstIndexFailing(int size, IntPredicate test) {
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

    private boolean nextCharacterInSameLine(int characterIndex) {
        return characterIndex + 1 < characters.size() &&
               characters.get(characterIndex + 1).lineIndex() ==
               characters.get(characterIndex).lineIndex();
    }

}
