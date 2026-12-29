package mousemaster.ocr;

import mousemaster.ocr.TextRecognizer.Word;
import mousemaster.platform.DesktopCapture;
import mousemaster.screen.Rectangle;

import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

/** The words that are together on the screen, such as a column, a sidebar or a card. */
public record TextBlock(List<List<Word>> lines) {

    private static final int allowedWordGapCharacterCount = 4;
    private static final int allowedWordGapToMedianWordGapRatio = 2;
    private static final int medianWordGapMinWordCount = 4;
    private static final double allowedSameRowLineGapToLineHeightRatio = 0.5;
    private static final int allowedLineGapToLineHeightRatio = 2;
    private static final double allowedLowerToUpperLineHeightRatio = 1.5;
    private static final double allowedTallerToShorterLineHeightRatio = 1.5;
    private static final double allowedAlignmentGapToCharacterWidthRatio = 0.5;
    private static final int lineNumberMinGapCharacterCount = 2;
    private static final int lineNumberMinAlignedLineCount = 2;
    private static final double innerGroupMinAreaPercent = 0.5;
    private static final int backgroundColorTolerance = 0x18;
    private static final int borderSampleCount = 64;
    private static final double borderMinColorSamplePercent = 0.9;
    private static final int borderContrast = 4;
    private static final double maxUnderlineDistanceToLineHeightRatio = 0.15;
    private static final double inkMinContrastPercent = 0.7;
    private static final double textMinContrastPercent = 0.3;
    private static final double maxInlineBoxPaddingToLineHeightRatio = 1;

    public static List<TextBlock> blocks(List<List<Word>> ocrLines, DesktopCapture capture) {
        List<Word> words = new ArrayList<>(ocrLines.stream().flatMap(List::stream).toList());
        if (words.isEmpty())
            return List.of();
        int wordCount = words.size();
        Rectangle[] wordRectangles = new Rectangle[wordCount];
        int[] ocrLineIndexByWordIndex = new int[wordCount];
        Rectangle[] ocrLineRectangles = new Rectangle[ocrLines.size()];
        Integer[] medianWordGapByOcrLineIndex = new Integer[ocrLines.size()];
        int[] topBorderYs = new int[ocrLines.size()];
        int[] bottomBorderYs = new int[ocrLines.size()];
        List<Integer> averageCharacterWidthByWordIndex = new ArrayList<>();
        int[] firstWordIndexByOcrLineIndex = new int[ocrLines.size()];
        for (int ocrLineIndex = 0, wordIndex = 0; ocrLineIndex < ocrLines.size();
             ocrLineIndex++) {
            firstWordIndexByOcrLineIndex[ocrLineIndex] = wordIndex;
            for (Word word : ocrLines.get(ocrLineIndex)) {
                wordRectangles[wordIndex] = scaledRectangle(word.rectangle(), capture);
                ocrLineIndexByWordIndex[wordIndex] = ocrLineIndex;
                averageCharacterWidthByWordIndex.add(wordRectangles[wordIndex].width() /
                                                     word.text().codePointCount(0,
                                                             word.text().length()));
                wordIndex++;
            }
        }
        int[] reachableLeftByWordIndex = new int[wordCount];
        int[] reachableRightByWordIndex = new int[wordCount];
        for (int ocrLineIndex = 0; ocrLineIndex < ocrLines.size(); ocrLineIndex++) {
            int firstWordIndex = firstWordIndexByOcrLineIndex[ocrLineIndex];
            List<Integer> leftToRightWordIndexes =
                    IntStream.range(firstWordIndex,
                                     firstWordIndex + ocrLines.get(ocrLineIndex).size())
                             .boxed()
                             .sorted(Comparator.comparingInt(
                                     wordIndex -> wordRectangles[wordIndex].x()))
                             .toList();
            reachableRightByWordIndex[leftToRightWordIndexes.getLast()] = capture.scaledWidth();
            for (int position = 1; position < leftToRightWordIndexes.size(); position++) {
                Rectangle leftWordRectangle =
                        wordRectangles[leftToRightWordIndexes.get(position - 1)];
                int rightWordIndex = leftToRightWordIndexes.get(position);
                int gapMiddleX = (leftWordRectangle.x() + leftWordRectangle.width() +
                                  wordRectangles[rightWordIndex].x()) / 2;
                reachableRightByWordIndex[leftToRightWordIndexes.get(position - 1)] = gapMiddleX;
                reachableLeftByWordIndex[rightWordIndex] = gapMiddleX;
            }
        }
        int[] wordBackgroundColors = new int[wordCount];
        IntStream.range(0, wordCount).parallel().forEach(wordIndex -> {
            Rectangle wordRectangle = wordRectangles[wordIndex];
            int wordRight = wordRectangle.x() + wordRectangle.width();
            int wordCharacterWidth = averageCharacterWidthByWordIndex.get(wordIndex);
            wordBackgroundColors[wordIndex] = medianColor(edgeColors(capture, wordRectangle));
            words.set(wordIndex, inkReachingWord(words.get(wordIndex), wordRectangle,
                    wordBackgroundColors[wordIndex],
                    Math.min(wordRectangle.x(), Math.max(reachableLeftByWordIndex[wordIndex],
                            wordRectangle.x() - wordCharacterWidth)),
                    Math.max(wordRight, Math.min(reachableRightByWordIndex[wordIndex],
                            wordRight + wordCharacterWidth)),
                    capture));
        });
        IntStream.range(0, ocrLines.size()).parallel().forEach(ocrLineIndex -> {
            int firstWordIndex = firstWordIndexByOcrLineIndex[ocrLineIndex];
            List<Rectangle> sortedWordRectangles = Arrays.stream(wordRectangles, firstWordIndex,
                    firstWordIndex + ocrLines.get(ocrLineIndex).size())
                    .sorted(Comparator.comparingInt(Rectangle::x)).toList();
            Rectangle ocrLineRectangle = Rectangle.union(sortedWordRectangles);
            int ocrLineBackgroundColor = medianColor(edgeColors(capture, ocrLineRectangle));
            ocrLineRectangles[ocrLineIndex] = ocrLineRectangle;
            medianWordGapByOcrLineIndex[ocrLineIndex] = medianWordGap(sortedWordRectangles);
            topBorderYs[ocrLineIndex] =
                    borderY(capture, ocrLineRectangle, ocrLineBackgroundColor, true);
            bottomBorderYs[ocrLineIndex] =
                    borderY(capture, ocrLineRectangle, ocrLineBackgroundColor, false);
        });
        int characterWidth = Math.max(1, median(averageCharacterWidthByWordIndex));
        // The rectangle of a word can be the one of its ink.
        Rectangle[] ocrLineTallWordRectangles = new Rectangle[wordCount];
        for (int wordIndex = 0; wordIndex < wordCount; wordIndex++) {
            Rectangle wordRectangle = wordRectangles[wordIndex];
            Rectangle ocrLineRectangle = ocrLineRectangles[ocrLineIndexByWordIndex[wordIndex]];
            ocrLineTallWordRectangles[wordIndex] = new Rectangle(wordRectangle.x(),
                    ocrLineRectangle.y(), wordRectangle.width(), ocrLineRectangle.height());
        }
        boolean[] wordIsLineNumber = detectLineNumbers(words, wordRectangles, characterWidth);
        List<List<Integer>> groups = new ArrayList<>();
        int[] groupIndexByWordIndex = new int[wordCount];
        for (int wordIndex = 0; wordIndex < wordCount; wordIndex++) {
            groups.add(new ArrayList<>(List.of(wordIndex)));
            groupIndexByWordIndex[wordIndex] = wordIndex;
        }
        int allowedLineWordGap = allowedWordGapCharacterCount * characterWidth;
        for (int wordIndex = 0; wordIndex < wordCount; wordIndex++) {
            for (int otherWordIndex = wordIndex + 1; otherWordIndex < wordCount;
                 otherWordIndex++) {
                int ocrLineIndex = ocrLineIndexByWordIndex[wordIndex];
                int otherOcrLineIndex = ocrLineIndexByWordIndex[otherWordIndex];
                Rectangle ocrLineTallWordRectangle = ocrLineTallWordRectangles[wordIndex];
                Rectangle otherOcrLineTallWordRectangle =
                        ocrLineTallWordRectangles[otherWordIndex];
                int wordBackgroundColor = wordBackgroundColors[wordIndex];
                int otherWordBackgroundColor = wordBackgroundColors[otherWordIndex];
                if (groupIndexByWordIndex[wordIndex] == groupIndexByWordIndex[otherWordIndex] ||
                    colorDifference(wordBackgroundColor, otherWordBackgroundColor) >
                    backgroundColorTolerance ||
                    wordIsLineNumber[wordIndex] != wordIsLineNumber[otherWordIndex])
                    continue;
                // The recognizer can end a line at the edge of an inline box, such as a code span.
                // The recognizer also reads an icon as a small character in a box of its shape.
                boolean oneWordInInlineBox =
                        ocrLineIndex != otherOcrLineIndex &&
                        sameRow(ocrLineTallWordRectangle, otherOcrLineTallWordRectangle) &&
                        Math.max(ocrLineTallWordRectangle.height(),
                                otherOcrLineTallWordRectangle.height()) <=
                        allowedTallerToShorterLineHeightRatio *
                        Math.min(ocrLineTallWordRectangle.height(),
                                otherOcrLineTallWordRectangle.height()) &&
                        near(ocrLineTallWordRectangle, otherOcrLineTallWordRectangle,
                                allowedLineWordGap, characterWidth) &&
                        (inInlineBox(capture, ocrLineTallWordRectangle,
                                otherOcrLineTallWordRectangle, wordBackgroundColor,
                                otherWordBackgroundColor) ||
                         inInlineBox(capture, otherOcrLineTallWordRectangle,
                                 ocrLineTallWordRectangle, otherWordBackgroundColor,
                                 wordBackgroundColor));
                int allowedWordGap = ocrLineIndex == otherOcrLineIndex || oneWordInInlineBox ?
                        allowedLineWordGap : allowedWordGap(ocrLineIndex, otherOcrLineIndex,
                                medianWordGapByOcrLineIndex, allowedLineWordGap);
                int otherNonBorderColor =
                        oneWordInInlineBox ? otherWordBackgroundColor : wordBackgroundColor;
                if (near(ocrLineTallWordRectangle, otherOcrLineTallWordRectangle,
                        allowedWordGap, characterWidth) &&
                    !borderBetween(wordRectangles[wordIndex], topBorderYs[ocrLineIndex],
                            bottomBorderYs[ocrLineIndex], wordRectangles[otherWordIndex],
                            topBorderYs[otherOcrLineIndex], bottomBorderYs[otherOcrLineIndex]) &&
                    (ocrLineIndex == otherOcrLineIndex ||
                     !columnBorderBetween(capture, ocrLineTallWordRectangle,
                             otherOcrLineTallWordRectangle, wordBackgroundColor,
                             otherNonBorderColor)) &&
                    !wordBetween(ocrLineTallWordRectangles, ocrLineTallWordRectangle,
                            otherOcrLineTallWordRectangle))
                    joinGroups(groups, groupIndexByWordIndex, wordIndex, otherWordIndex);
            }
        }
        joinHighlightedListItems(groups, groupIndexByWordIndex, ocrLineTallWordRectangles,
                wordBackgroundColors, wordIsLineNumber, characterWidth);
        groups.removeIf(List::isEmpty);
        mergeInnerGroups(groups, wordRectangles, wordIsLineNumber);
        Rectangle[] groupRectangles =
                groups.stream()
                      .map(group -> Rectangle.union(
                              group.stream().map(wordIndex -> wordRectangles[wordIndex]).toList()))
                      .toArray(Rectangle[]::new);
        List<Integer> groupIndexes =
                new ArrayList<>(IntStream.range(0, groups.size()).boxed().toList());
        sortGroupIndexes(groupIndexes, groupRectangles);
        List<TextBlock> blocks = new ArrayList<>();
        for (int groupIndex : groupIndexes)
            blocks.add(new TextBlock(
                    lines(groups.get(groupIndex).stream().map(words::get).toList())));
        return blocks;
    }

    private static List<List<Word>> lines(List<Word> words) {
        int medianWordHeight =
                median(words.stream().map(word -> word.rectangle().height()).toList());
        List<List<Word>> lines = new ArrayList<>();
        List<Word> sortedWords = new ArrayList<>(words);
        sortedWords.sort(Comparator.comparingDouble(word -> word.rectangle().center().y()));
        for (Word word : sortedWords) {
            if (!lines.isEmpty()) {
                List<Rectangle> lineWordRectangles =
                        lines.getLast().stream().map(Word::rectangle).toList();
                // A picture read as a word can be as tall as two lines.
                List<Rectangle> textHeightWordRectangles =
                        lineWordRectangles.stream()
                                          .filter(lineWordRectangle ->
                                                  lineWordRectangle.height() <=
                                                  allowedTallerToShorterLineHeightRatio *
                                                  medianWordHeight)
                                          .toList();
                Rectangle lineRectangle = Rectangle.union(textHeightWordRectangles.isEmpty() ?
                        lineWordRectangles : textHeightWordRectangles);
                double centerY = word.rectangle().center().y();
                if (centerY >= lineRectangle.y() &&
                    centerY < lineRectangle.y() + lineRectangle.height()) {
                    lines.getLast().add(word);
                    continue;
                }
            }
            lines.add(new ArrayList<>(List.of(word)));
        }
        for (List<Word> line : lines)
            line.sort(Comparator.comparingInt(word -> word.rectangle().x()));
        return lines;
    }

    /**
     * The word with a rectangle that reaches the ink of its first and last characters, which the
     * recognizer can cut, up to fromX and toX, and with the rectangles of its characters.
     */
    private static Word inkReachingWord(Word word, Rectangle wordRectangle,
                                        int wordBackgroundColor, int fromX, int toX,
                                        DesktopCapture capture) {
        int wordRight = wordRectangle.x() + wordRectangle.width();
        int[] columnContrasts = new int[toX - fromX];
        for (int x = fromX; x < toX; x++)
            for (int y = wordRectangle.y(); y < wordRectangle.y() + wordRectangle.height(); y++)
                columnContrasts[x - fromX] = Math.max(columnContrasts[x - fromX],
                        colorDifference(color(capture, x, y), wordBackgroundColor));
        double[] minInkContrasts = minInkContrasts(columnContrasts,
                Math.max(1, wordRectangle.width() / characterCount(word.text())));
        int inkLeft = wordRectangle.x(), inkRight = wordRight;
        while (inkLeft > fromX &&
               columnContrasts[inkLeft - 1 - fromX] > minInkContrasts[inkLeft - 1 - fromX])
            inkLeft--;
        while (inkRight < toX &&
               columnContrasts[inkRight - fromX] > minInkContrasts[inkRight - fromX])
            inkRight++;
        // The recognizer can give a narrow letter, such as i, the width of an average letter.
        int[] ownInk = ownInk(columnContrasts, fromX, toX, inkLeft, inkRight,
                word.characterRectangles().isEmpty() ? null : Rectangle.union(
                        word.characterRectangles().stream()
                            .map(characterRectangle -> scaledRectangle(characterRectangle, capture))
                            .toList()));
        inkLeft = ownInk[0];
        inkRight = ownInk[1];
        Rectangle desktopInkRectangle = capture.desktopRectangle(inkLeft, 0, inkRight, 0);
        int left = inkLeft != wordRectangle.x() ? desktopInkRectangle.x() : word.rectangle().x();
        int right = inkRight != wordRight ?
                desktopInkRectangle.x() + desktopInkRectangle.width() :
                word.rectangle().x() + word.rectangle().width();
        Word reachingWord = new Word(word.text(), new Rectangle(left, word.rectangle().y(),
                right - left, word.rectangle().height()), word.characterRectangles());
        Rectangle reachingWordRectangle = new Rectangle(inkLeft, wordRectangle.y(),
                inkRight - inkLeft, wordRectangle.height());
        return new Word(word.text(), reachingWord.rectangle(),
                characterRectangles(reachingWord, reachingWordRectangle,
                        ink(reachingWordRectangle, columnContrasts, fromX, minInkContrasts),
                        columnContrasts, fromX, capture));
    }

    /** The left and right of the ink, without the ink of the words on each side. */
    private static int[] ownInk(int[] columnContrasts, int fromX, int toX, int left, int right,
                                Rectangle charactersRectangle) {
        List<int[]> runs = new ArrayList<>();
        for (int x = left; x < right; x++) {
            if (columnContrasts[x - fromX] <= backgroundColorTolerance)
                continue;
            if (!runs.isEmpty() && runs.getLast()[1] == x)
                runs.getLast()[1] = x + 1;
            else
                runs.add(new int[]{x, x + 1});
        }
        if (runs.isEmpty())
            return new int[]{left, right};
        int firstRunIndex = 0, lastRunIndex = runs.size() - 1;
        if (charactersRectangle != null) {
            if (lastRunIndex > firstRunIndex && runs.get(lastRunIndex)[1] == toX &&
                runs.get(lastRunIndex)[0] >= charactersRectangle.x() + charactersRectangle.width())
                lastRunIndex--;
            if (lastRunIndex > firstRunIndex && runs.get(firstRunIndex)[0] == fromX &&
                runs.get(firstRunIndex)[1] <= charactersRectangle.x())
                firstRunIndex++;
        }
        return new int[]{runs.get(firstRunIndex)[0], runs.get(lastRunIndex)[1]};
    }

    /**
     * A column is a gap when its contrast is less than 70% of the text on each side, within two
     * characters: a word can have letters of two colors, as the key and the value of a line. A
     * side with less than 30% of the contrast of the other side has no text, as after the last
     * letter: then the other side counts alone.
     */
    private static double[] minInkContrasts(int[] columnContrasts, int characterWidth) {
        double[] minInkContrasts = new double[columnContrasts.length];
        for (int x = 0; x < columnContrasts.length; x++) {
            int leftContrast = 0, rightContrast = 0;
            for (int leftX = Math.max(0, x - 2 * characterWidth); leftX < x; leftX++)
                leftContrast = Math.max(leftContrast, columnContrasts[leftX]);
            for (int rightX = x + 1;
                 rightX <= Math.min(columnContrasts.length - 1, x + 2 * characterWidth);
                 rightX++)
                rightContrast = Math.max(rightContrast, columnContrasts[rightX]);
            int weakerContrast = Math.min(leftContrast, rightContrast);
            int strongerContrast = Math.max(leftContrast, rightContrast);
            minInkContrasts[x] = inkMinContrastPercent *
                                 (weakerContrast < textMinContrastPercent * strongerContrast ?
                                         strongerContrast : weakerContrast);
        }
        return minInkContrasts;
    }

    /**
     * Divides the word at the gaps in its ink. A character read in an empty gap gets the gap, as
     * the _ in "X_Deadline", where an icon is read as X_. Else _ takes the D, D takes the e, and so
     * on. columnContrasts starts at columnContrastsX.
     */
    private static List<Rectangle> characterRectangles(Word word, Rectangle wordRectangle,
                                                       List<Rectangle> ink, int[] columnContrasts,
                                                       int columnContrastsX,
                                                       DesktopCapture capture) {
        int characterCount = characterCount(word.text());
        int wordRight = wordRectangle.x() + wordRectangle.width();
        List<Double> characterLeftXs = new ArrayList<>();
        int segmentStartIndex = 0;
        int segmentLeft = wordRectangle.x();
        if (word.characterRectangles().size() == characterCount) {
            double[] centers = word.characterRectangles().stream()
                    .map(characterRectangle -> scaledRectangle(characterRectangle, capture))
                    .mapToDouble(characterRectangle -> characterRectangle.x() +
                                                       characterRectangle.width() / 2.0)
                    .toArray();
            double characterWidth = (double) wordRectangle.width() / characterCount;
            for (int inkIndex = 0; inkIndex < ink.size() - 1; inkIndex++) {
                int gapLeft = ink.get(inkIndex).x() + ink.get(inkIndex).width();
                int gapRight = ink.get(inkIndex + 1).x();
                if (widestBackgroundRun(columnContrasts, columnContrastsX, gapLeft, gapRight) <
                    characterWidth)
                    continue;
                double gapMiddle = (gapLeft + gapRight) / 2.0;
                int gapCharacterIndex = -1;
                for (int characterIndex = segmentStartIndex; characterIndex < characterCount;
                     characterIndex++)
                    if (centers[characterIndex] >= gapLeft && centers[characterIndex] < gapRight &&
                        (gapCharacterIndex == -1 ||
                         Math.abs(centers[characterIndex] - gapMiddle) <
                         Math.abs(centers[gapCharacterIndex] - gapMiddle)))
                        gapCharacterIndex = characterIndex;
                if (gapCharacterIndex == -1)
                    continue;
                characterLeftXs.addAll(characterLeftXs(inkBetween(ink, segmentLeft, gapLeft),
                        columnContrasts, columnContrastsX, gapCharacterIndex - segmentStartIndex,
                        segmentLeft, gapLeft));
                characterLeftXs.add((double) gapLeft);
                segmentStartIndex = gapCharacterIndex + 1;
                segmentLeft = gapRight;
            }
        }
        characterLeftXs.addAll(characterLeftXs(inkBetween(ink, segmentLeft, wordRight),
                columnContrasts, columnContrastsX, characterCount - segmentStartIndex,
                segmentLeft, wordRight));
        List<Integer> characterEdgeXs = new ArrayList<>();
        for (double characterLeftX : characterLeftXs)
            characterEdgeXs.add(desktopX(word, wordRectangle, characterLeftX));
        characterEdgeXs.add(word.rectangle().x() + word.rectangle().width());
        List<Rectangle> characterRectangles = new ArrayList<>();
        for (int characterIndex = 0; characterIndex < characterCount; characterIndex++)
            characterRectangles.add(new Rectangle(characterEdgeXs.get(characterIndex),
                    word.rectangle().y(), characterEdgeXs.get(characterIndex + 1) -
                                          characterEdgeXs.get(characterIndex),
                    word.rectangle().height()));
        return characterRectangles;
    }

    private static int widestBackgroundRun(int[] columnContrasts, int columnContrastsX, int left,
                                           int right) {
        int widestRun = 0, run = 0;
        for (int x = left; x < right; x++) {
            run = columnContrasts[x - columnContrastsX] == 0 ? run + 1 : 0;
            widestRun = Math.max(widestRun, run);
        }
        return widestRun;
    }

    private static List<Rectangle> inkBetween(List<Rectangle> ink, int left, int right) {
        return new ArrayList<>(ink.stream()
                .filter(inkRectangle -> inkRectangle.x() >= left &&
                                        inkRectangle.x() + inkRectangle.width() <= right)
                .toList());
    }

    private static int characterCount(String text) {
        BreakIterator characterBreaks = BreakIterator.getCharacterInstance();
        characterBreaks.setText(text);
        int characterCount = 0;
        while (characterBreaks.next() != BreakIterator.DONE)
            characterCount++;
        return characterCount;
    }

    /** The runs of columns of the word with more contrast than their minInkContrasts.
     *  columnContrasts and minInkContrasts start at columnContrastsX. */
    private static List<Rectangle> ink(Rectangle wordRectangle, int[] columnContrasts,
                                       int columnContrastsX, double[] minInkContrasts) {
        int wordRight = wordRectangle.x() + wordRectangle.width();
        List<Rectangle> ink = new ArrayList<>();
        for (int x = wordRectangle.x(); x < wordRight; x++) {
            if (columnContrasts[x - columnContrastsX] <= minInkContrasts[x - columnContrastsX])
                continue;
            if (!ink.isEmpty() && ink.getLast().x() + ink.getLast().width() == x)
                ink.set(ink.size() - 1, new Rectangle(ink.getLast().x(), wordRectangle.y(),
                        ink.getLast().width() + 1, wordRectangle.height()));
            else
                ink.add(new Rectangle(x, wordRectangle.y(), 1, wordRectangle.height()));
        }
        if (ink.isEmpty())
            ink.add(wordRectangle);
        return ink;
    }

    /**
     * A gap is weaker when its emptiest column has more contrast: a gap inside a letter, as the
     * thin top of an n, keeps some ink, and a gap between two letters has almost none. Of two
     * gaps of the same contrast, the narrower is weaker.
     */
    private static void joinWeakestGaps(List<Rectangle> ink, int[] columnContrasts,
                                        int columnContrastsX, int characterCount) {
        while (ink.size() > characterCount) {
            int weakestGapInkIndex = 0, weakestGapContrast = -1, weakestGap = 0;
            for (int inkIndex = 0; inkIndex < ink.size() - 1; inkIndex++) {
                int gapX = ink.get(inkIndex).x() + ink.get(inkIndex).width();
                int gap = ink.get(inkIndex + 1).x() - gapX;
                int gapContrast = Integer.MAX_VALUE;
                for (int x = gapX; x < gapX + gap; x++)
                    gapContrast = Math.min(gapContrast, columnContrasts[x - columnContrastsX]);
                if (gapContrast > weakestGapContrast ||
                    gapContrast == weakestGapContrast && gap < weakestGap) {
                    weakestGapInkIndex = inkIndex;
                    weakestGapContrast = gapContrast;
                    weakestGap = gap;
                }
            }
            ink.set(weakestGapInkIndex, Rectangle.union(List.of(ink.get(weakestGapInkIndex),
                    ink.remove(weakestGapInkIndex + 1))));
        }
    }

    private static int[] characterCountByInkIndex(List<Rectangle> ink, int characterCount) {
        int[] characterCountByInkIndex = new int[ink.size()];
        Arrays.fill(characterCountByInkIndex, 1);
        for (int sharedCharacterCount = ink.size(); sharedCharacterCount < characterCount;
             sharedCharacterCount++) {
            int widestCharacterInkIndex = 0;
            for (int inkIndex = 1; inkIndex < ink.size(); inkIndex++)
                if (ink.get(inkIndex).width() * characterCountByInkIndex[widestCharacterInkIndex] >
                    ink.get(widestCharacterInkIndex).width() * characterCountByInkIndex[inkIndex])
                    widestCharacterInkIndex = inkIndex;
            characterCountByInkIndex[widestCharacterInkIndex]++;
        }
        return characterCountByInkIndex;
    }

    /** The left edges of characterCount characters that divide ink at its strongest gaps. */
    private static List<Double> characterLeftXs(List<Rectangle> ink, int[] columnContrasts,
                                                int columnContrastsX, int characterCount,
                                                int left, int right) {
        if (characterCount == 0)
            return List.of();
        joinWeakestGaps(ink, columnContrasts, columnContrastsX, characterCount);
        int[] characterCountByInkIndex = characterCountByInkIndex(ink, characterCount);
        List<Double> characterLeftXs = new ArrayList<>();
        for (int inkIndex = 0; inkIndex < ink.size(); inkIndex++) {
            Rectangle inkRectangle = ink.get(inkIndex);
            double inkLeft = inkIndex == 0 ? left :
                    (ink.get(inkIndex - 1).x() + ink.get(inkIndex - 1).width() +
                     inkRectangle.x()) / 2.0;
            double inkRight = inkIndex == ink.size() - 1 ? right :
                    (inkRectangle.x() + inkRectangle.width() + ink.get(inkIndex + 1).x()) / 2.0;
            for (int characterIndex = 0; characterIndex < characterCountByInkIndex[inkIndex];
                 characterIndex++)
                characterLeftXs.add(inkLeft + (inkRight - inkLeft) * characterIndex /
                                              characterCountByInkIndex[inkIndex]);
        }
        return characterLeftXs;
    }

    /** x is in the pixels of the capture, and wordRectangle is the word in them. */
    private static int desktopX(Word word, Rectangle wordRectangle, double x) {
        return (int) Math.round(word.rectangle().x() +
                (x - wordRectangle.x()) * word.rectangle().width() / wordRectangle.width());
    }

    /** Cuts into rows, else into columns, at each gap that no group crosses, and sorts each. */
    private static void sortGroupIndexes(List<Integer> groupIndexes,
                                         Rectangle[] groupRectangles) {
        if (groupIndexes.size() < 2)
            return;
        for (boolean horizontal : List.of(false, true)) {
            List<Integer> sortedGroupIndexes = new ArrayList<>(groupIndexes);
            sortedGroupIndexes.sort(Comparator.comparingInt(
                    groupIndex -> horizontal ? groupRectangles[groupIndex].x() :
                            groupRectangles[groupIndex].y()));
            List<List<Integer>> rowsOrColumns = new ArrayList<>();
            int end = 0;
            for (int groupIndex : sortedGroupIndexes) {
                Rectangle groupRectangle = groupRectangles[groupIndex];
                int start = horizontal ? groupRectangle.x() : groupRectangle.y();
                if (rowsOrColumns.isEmpty() || start > end)
                    rowsOrColumns.add(new ArrayList<>());
                rowsOrColumns.getLast().add(groupIndex);
                end = Math.max(end, start + (horizontal ? groupRectangle.width() :
                        groupRectangle.height()));
            }
            if (rowsOrColumns.size() == 1)
                continue;
            groupIndexes.clear();
            for (List<Integer> rowOrColumn : rowsOrColumns) {
                sortGroupIndexes(rowOrColumn, groupRectangles);
                groupIndexes.addAll(rowOrColumn);
            }
            return;
        }
        int topIndex = 0;
        for (int i = 1; i < groupIndexes.size(); i++) {
            Rectangle groupRectangle = groupRectangles[groupIndexes.get(i)];
            Rectangle topGroupRectangle = groupRectangles[groupIndexes.get(topIndex)];
            if (groupRectangle.y() < topGroupRectangle.y() ||
                groupRectangle.y() == topGroupRectangle.y() &&
                groupRectangle.x() < topGroupRectangle.x())
                topIndex = i;
        }
        int topGroupIndex = groupIndexes.remove(topIndex);
        sortGroupIndexes(groupIndexes, groupRectangles);
        groupIndexes.addFirst(topGroupIndex);
    }

    /** The scaled pixels of the capture that the rectangle touches. A rounding error can put the
     *  last edge of the capture just past it. */
    private static Rectangle scaledRectangle(Rectangle rectangle, DesktopCapture capture) {
        Rectangle captureRectangle = capture.rectangle();
        double xRatio = (double) capture.scaledWidth() / captureRectangle.width();
        double yRatio = (double) capture.scaledHeight() / captureRectangle.height();
        int x = (int) Math.floor((rectangle.x() - captureRectangle.x()) * xRatio);
        int y = (int) Math.floor((rectangle.y() - captureRectangle.y()) * yRatio);
        int right = Math.min(capture.scaledWidth(), (int) Math.ceil(
                (rectangle.x() + rectangle.width() - captureRectangle.x()) * xRatio));
        int bottom = Math.min(capture.scaledHeight(), (int) Math.ceil(
                (rectangle.y() + rectangle.height() - captureRectangle.y()) * yRatio));
        return new Rectangle(x, y, right - x, bottom - y);
    }

    private static Integer medianWordGap(List<Rectangle> sortedWordRectangles) {
        if (sortedWordRectangles.size() < medianWordGapMinWordCount)
            return null;
        List<Integer> gaps = new ArrayList<>();
        for (int i = 1; i < sortedWordRectangles.size(); i++) {
            Rectangle previousWordRectangle = sortedWordRectangles.get(i - 1);
            gaps.add(sortedWordRectangles.get(i).x() - previousWordRectangle.x() -
                     previousWordRectangle.width());
        }
        return median(gaps);
    }

    static int median(List<Integer> values) {
        return values.stream().sorted().toList().get(values.size() / 2);
    }

    private static int allowedWordGap(int ocrLineIndex, int otherOcrLineIndex,
                                      Integer[] medianWordGapByOcrLineIndex,
                                      int allowedLineWordGap) {
        int allowedWordGap = allowedLineWordGap;
        for (Integer medianWordGap : new Integer[]{medianWordGapByOcrLineIndex[ocrLineIndex],
                medianWordGapByOcrLineIndex[otherOcrLineIndex]}) {
            if (medianWordGap != null)
                allowedWordGap = Math.min(allowedWordGap,
                        allowedWordGapToMedianWordGapRatio * medianWordGap);
        }
        return allowedWordGap;
    }

    private static boolean near(Rectangle rectangle, Rectangle otherRectangle, int allowedWordGap,
                                int characterWidth) {
        int wordGap = Math.max(rectangle.x(), otherRectangle.x()) -
                   Math.min(rectangle.x() + rectangle.width(),
                           otherRectangle.x() + otherRectangle.width());
        int lineGap = Math.max(rectangle.y(), otherRectangle.y()) -
                   Math.min(rectangle.y() + rectangle.height(),
                           otherRectangle.y() + otherRectangle.height());
        if (lineGap <= allowedSameRowLineGapToLineHeightRatio *
                       Math.min(rectangle.height(), otherRectangle.height()))
            return wordGap <= allowedWordGap;
        Rectangle upper = rectangle.y() < otherRectangle.y() ? rectangle : otherRectangle;
        Rectangle lower = upper == rectangle ? otherRectangle : rectangle;
        return wordGap <= -Math.min(characterWidth, Math.min(upper.width(), lower.width())) &&
               lineGap <=
               allowedLineGapToLineHeightRatio * Math.max(upper.height(), lower.height()) &&
               lower.height() <= allowedLowerToUpperLineHeightRatio * upper.height();
    }

    static int colorDifference(int color, int otherColor) {
        int colorDifference = 0;
        for (int shift = 0; shift <= 16; shift += 8)
            colorDifference = Math.max(colorDifference,
                    Math.abs((color >> shift & 0xFF) - (otherColor >> shift & 0xFF)));
        return colorDifference;
    }

    public static int backgroundColor(DesktopCapture capture, Rectangle rectangle) {
        return medianColor(edgeColors(capture, rectangle));
    }

    public static boolean[] blankColumns(DesktopCapture capture, Rectangle rectangle) {
        int backgroundColor = backgroundColor(capture, rectangle);
        boolean[] blankColumns = new boolean[rectangle.width()];
        for (int x = rectangle.x(); x < rectangle.x() + rectangle.width(); x++)
            blankColumns[x - rectangle.x()] = blankColumn(capture, rectangle, x, backgroundColor);
        return blankColumns;
    }

    /** Whether the column x of the rectangle has only its background color. */
    public static boolean blankColumn(DesktopCapture capture, Rectangle rectangle, int x,
                                      int backgroundColor) {
        for (int y = rectangle.y(); y < rectangle.y() + rectangle.height(); y++)
            if (colorDifference(color(capture, x, y), backgroundColor) > backgroundColorTolerance)
                return false;
        return true;
    }

    public static int inkContrast(DesktopCapture capture, Rectangle rectangle, int fromX, int toX,
                                  int backgroundColor) {
        int inkContrast = 0;
        for (int y = rectangle.y(); y < rectangle.y() + rectangle.height(); y++)
            for (int x = fromX; x < toX; x++)
                inkContrast = Math.max(inkContrast,
                        colorDifference(color(capture, x, y), backgroundColor));
        return inkContrast;
    }

    static int[] edgeColors(DesktopCapture capture, Rectangle rectangle) {
        int left = Math.max(0, rectangle.x() - 1), top = Math.max(0, rectangle.y() - 1);
        int right = Math.min(capture.scaledWidth(), rectangle.x() + rectangle.width() + 1);
        int bottom = Math.min(capture.scaledHeight(), rectangle.y() + rectangle.height() + 1);
        int[] colors = new int[2 * (right - left) + 2 * (bottom - top)];
        int colorIndex = 0;
        for (int x = left; x < right; x++) {
            colors[colorIndex++] = color(capture, x, top);
            colors[colorIndex++] = color(capture, x, bottom - 1);
        }
        for (int y = top; y < bottom; y++) {
            colors[colorIndex++] = color(capture, left, y);
            colors[colorIndex++] = color(capture, right - 1, y);
        }
        return colors;
    }

    static int color(DesktopCapture capture, int x, int y) {
        int pixelIndex = (y * capture.scaledWidth() + x) * 3;
        byte[] rgb = capture.scaledRgb();
        return (rgb[pixelIndex] & 0xFF) << 16 | (rgb[pixelIndex + 1] & 0xFF) << 8 |
               rgb[pixelIndex + 2] & 0xFF;
    }

    static int medianColor(int[] colors) {
        int medianColor = 0;
        int[] colorCountByValue = new int[256];
        for (int shift = 16; shift >= 0; shift -= 8) {
            Arrays.fill(colorCountByValue, 0);
            long valueSum = 0;
            for (int color : colors) {
                int channelValue = color >> shift & 0xFF;
                colorCountByValue[channelValue]++;
                valueSum += channelValue;
            }
            int value;
            if (2 * valueSum < 255L * colors.length) {
                value = 0;
                for (int colorCountUpToValue = colorCountByValue[0];
                     colorCountUpToValue * 2 <= colors.length;
                     colorCountUpToValue += colorCountByValue[value])
                    value++;
            }
            else {
                value = 255;
                for (int colorCountFromValue = colorCountByValue[255];
                     colorCountFromValue * 2 < colors.length;
                     colorCountFromValue += colorCountByValue[value])
                    value--;
            }
            medianColor |= value << shift;
        }
        return medianColor;
    }

    private static int borderY(DesktopCapture capture, Rectangle ocrLineRectangle,
                               int backgroundColor, boolean top) {
        int left = Math.max(0, ocrLineRectangle.x());
        int right = Math.min(capture.scaledWidth(), ocrLineRectangle.x() + ocrLineRectangle.width());
        int sampleStep = Math.max(1, (right - left) / borderSampleCount);
        double allowedBorderDistance = allowedLineGapToLineHeightRatio *
                                       allowedLowerToUpperLineHeightRatio *
                                       ocrLineRectangle.height();
        int maxUnderlineDistance =
                (int) Math.ceil(maxUnderlineDistanceToLineHeightRatio * ocrLineRectangle.height());
        for (int distance = 1; distance <= allowedBorderDistance; distance++) {
            int y = top ? ocrLineRectangle.y() - distance :
                    ocrLineRectangle.y() + ocrLineRectangle.height() - 1 + distance;
            if (y < 0 || y >= capture.scaledHeight())
                break;
            int sampleCount = 0, borderColorSampleCount = 0, borderColor = -1;
            for (int x = left; x < right; x += sampleStep) {
                sampleCount++;
                int color = color(capture, x, y);
                if (colorDifference(color, backgroundColor) <= borderContrast)
                    continue;
                if (borderColor == -1)
                    borderColor = color;
                if (colorDifference(color, borderColor) <= borderContrast)
                    borderColorSampleCount++;
            }
            if (sampleCount > 0 &&
                borderColorSampleCount >= borderMinColorSamplePercent * sampleCount &&
                !underline(capture, y, left, right, maxUnderlineDistance, backgroundColor,
                        borderColor))
                return y;
        }
        return top ? Integer.MIN_VALUE : Integer.MAX_VALUE;
    }

    /** An underline ends where its letters end; past them a border goes on, a box side goes up. */
    private static boolean underline(DesktopCapture capture, int y, int left, int right,
                                     int maxUnderlineDistance, int backgroundColor,
                                     int underlineColor) {
        for (int step : List.of(-1, 1)) {
            int sampleCount = 0, lineSampleCount = 0;
            for (int distance = maxUnderlineDistance; distance < 2 * maxUnderlineDistance;
                 distance++) {
                int x = (step < 0 ? left - 1 : right) + step * distance;
                if (x < 0 || x >= capture.scaledWidth())
                    break;
                for (int sideY = Math.max(0, y - 2 * maxUnderlineDistance);
                     sideY <= y - maxUnderlineDistance; sideY++)
                    if (colorDifference(color(capture, x, sideY), backgroundColor) >
                        borderContrast)
                        return false;
                sampleCount++;
                if (colorDifference(color(capture, x, y), backgroundColor) > borderContrast)
                    lineSampleCount++;
            }
            if (sampleCount > 0 && lineSampleCount >= borderMinColorSamplePercent * sampleCount)
                return false;
        }
        int underlineContrast = colorDifference(underlineColor, backgroundColor);
        for (int inkY = Math.max(0, y - maxUnderlineDistance); inkY < y; inkY++)
            for (int x = left; x < right; x++)
                if (colorDifference(color(capture, x, inkY), backgroundColor) >=
                    underlineContrast)
                    return true;
        return false;
    }

    private static boolean borderBetween(Rectangle rectangle, int topBorderY,
                                         int bottomBorderY, Rectangle otherRectangle,
                                         int otherTopBorderY, int otherBottomBorderY) {
        boolean rectangleUpper = rectangle.y() < otherRectangle.y();
        Rectangle upper = rectangleUpper ? rectangle : otherRectangle;
        Rectangle lower = rectangleUpper ? otherRectangle : rectangle;
        int upperBottom = upper.y() + upper.height();
        if (lower.y() < upperBottom)
            return false;
        return (rectangleUpper ? bottomBorderY : otherBottomBorderY) < lower.y() ||
               (rectangleUpper ? otherTopBorderY : topBorderY) >= upperBottom;
    }

    /** A column of one color across the rows of the two rectangles, between them, is a border,
     *  such as the one between two cells of a table. */
    private static boolean columnBorderBetween(DesktopCapture capture, Rectangle rectangle,
                                               Rectangle otherRectangle, int backgroundColor,
                                               int otherNonBorderColor) {
        Rectangle left = rectangle.x() < otherRectangle.x() ? rectangle : otherRectangle;
        Rectangle right = left == rectangle ? otherRectangle : rectangle;
        int top = Math.max(0, Math.max(left.y(), right.y()));
        int bottom = Math.min(capture.scaledHeight(),
                Math.min(left.y() + left.height(), right.y() + right.height()));
        for (int x = Math.max(0, left.x() + left.width());
             x < Math.min(capture.scaledWidth(), right.x()) && top < bottom; x++) {
            int borderColor = color(capture, x, top);
            // An inline box and its anti-aliased edge have the colors between the backgrounds.
            if (colorBetween(borderColor, backgroundColor, otherNonBorderColor))
                continue;
            boolean border = true;
            for (int y = top + 1; y < bottom && border; y++)
                border = colorDifference(color(capture, x, y), borderColor) <= borderContrast;
            if (border)
                return true;
        }
        return false;
    }

    static boolean colorBetween(int color, int oneColor, int otherColor) {
        for (int shift = 0; shift <= 16; shift += 8) {
            int value = color >> shift & 0xFF;
            int one = oneColor >> shift & 0xFF, other = otherColor >> shift & 0xFF;
            if (value < Math.min(one, other) - borderContrast ||
                value > Math.max(one, other) + borderContrast)
                return false;
        }
        return true;
    }

    private static boolean inInlineBox(DesktopCapture capture, Rectangle rectangle,
                                       Rectangle otherRectangle, int backgroundColor,
                                       int otherBackgroundColor) {
        if (colorDifference(backgroundColor, otherBackgroundColor) <= borderContrast)
            return false;
        int maxPadding =
                (int) Math.ceil(maxInlineBoxPaddingToLineHeightRatio * rectangle.height());
        int right = rectangle.x() + rectangle.width();
        int bottom = rectangle.y() + rectangle.height();
        boolean otherOnLeft = otherRectangle.x() < rectangle.x();
        boolean boxEndsAbove = false, boxEndsBelow = false, boxEndsBetweenWords = false;
        for (int distance = 1;
             distance <= maxPadding && !(boxEndsAbove && boxEndsBelow && boxEndsBetweenWords);
             distance++) {
            boxEndsAbove |= hasColor(capture, rectangle.x(), rectangle.y() - distance, right,
                    rectangle.y() - distance + 1, otherBackgroundColor);
            boxEndsBelow |= hasColor(capture, rectangle.x(), bottom - 1 + distance, right,
                    bottom + distance, otherBackgroundColor);
            int sideX = otherOnLeft ? rectangle.x() - distance : right - 1 + distance;
            boolean betweenWords = otherOnLeft ?
                    sideX >= otherRectangle.x() + otherRectangle.width() :
                    sideX < otherRectangle.x();
            if (boxEndsBetweenWords || !betweenWords || sideX < 0 ||
                sideX >= capture.scaledWidth())
                continue;
            int sideColor = color(capture, sideX, (rectangle.y() + bottom) / 2);
            // A button has a border, and the recognizer can read two of them side by side as a ".
            if (!colorBetween(sideColor, backgroundColor, otherBackgroundColor) &&
                hasColor(capture, sideX, rectangle.y(), sideX + 1, bottom, sideColor))
                return false;
            boxEndsBetweenWords = hasColor(capture, sideX, rectangle.y(), sideX + 1, bottom,
                    otherBackgroundColor);
        }
        return boxEndsAbove && boxEndsBelow && boxEndsBetweenWords;
    }

    private static boolean hasColor(DesktopCapture capture, int left, int top, int right,
                                    int bottom, int color) {
        if (left < 0 || top < 0 || right > capture.scaledWidth() ||
            bottom > capture.scaledHeight() || left >= right || top >= bottom)
            return false;
        int colorPixelCount = 0;
        for (int y = top; y < bottom; y++)
            for (int x = left; x < right; x++)
                if (colorDifference(color(capture, x, y), color) <= borderContrast)
                    colorPixelCount++;
        return colorPixelCount >= borderMinColorSamplePercent * (right - left) * (bottom - top);
    }

    private static boolean wordBetween(Rectangle[] ocrLineTallWordRectangles,
                                       Rectangle rectangle, Rectangle otherRectangle) {
        Rectangle upper = rectangle.y() < otherRectangle.y() ? rectangle : otherRectangle;
        Rectangle lower = upper == rectangle ? otherRectangle : rectangle;
        int upperBottom = upper.y() + upper.height();
        int left = Math.max(upper.x(), lower.x());
        int right = Math.min(upper.x() + upper.width(), lower.x() + lower.width());
        if (upperBottom > lower.y() || left >= right)
            return false;
        for (Rectangle candidate : ocrLineTallWordRectangles)
            if (candidate.y() >= upperBottom && candidate.y() + candidate.height() <= lower.y() &&
                candidate.x() < right && candidate.x() + candidate.width() > left)
                return true;
        return false;
    }

    private static boolean[] detectLineNumbers(List<Word> words, Rectangle[] wordRectangles,
                                               int characterWidth) {
        int wordCount = words.size();
        boolean[] wordIsNumber = new boolean[wordCount];
        for (int wordIndex = 0; wordIndex < wordCount; wordIndex++)
            wordIsNumber[wordIndex] =
                    words.get(wordIndex).text().chars().allMatch(Character::isDigit);
        boolean[] wordStartsRow = new boolean[wordCount];
        boolean[] wordStartsText = new boolean[wordCount];
        for (int wordIndex = 0; wordIndex < wordCount; wordIndex++) {
            Rectangle wordRectangle = wordRectangles[wordIndex];
            wordStartsRow[wordIndex] = wordStartsText[wordIndex] = true;
            for (int otherWordIndex = 0; otherWordIndex < wordCount; otherWordIndex++) {
                Rectangle otherWordRectangle = wordRectangles[otherWordIndex];
                if (otherWordRectangle.x() + otherWordRectangle.width() <= wordRectangle.x() &&
                    sameRow(otherWordRectangle, wordRectangle)) {
                    wordStartsRow[wordIndex] = false;
                    if (!wordIsNumber[otherWordIndex])
                        wordStartsText[wordIndex] = false;
                }
            }
        }
        boolean[] wordIsNumberBeforeAlignedText = new boolean[wordCount];
        for (int wordIndex = 0; wordIndex < wordCount; wordIndex++) {
            if (!wordIsNumber[wordIndex] || !wordStartsRow[wordIndex])
                continue;
            Rectangle wordRectangle = wordRectangles[wordIndex];
            int right = wordRectangle.x() + wordRectangle.width();
            Rectangle nextWordRectangle = null;
            for (Rectangle candidate : wordRectangles)
                if (candidate.x() > right && sameRow(candidate, wordRectangle) &&
                    (nextWordRectangle == null || candidate.x() < nextWordRectangle.x()))
                    nextWordRectangle = candidate;
            if (nextWordRectangle == null ||
                nextWordRectangle.x() - right < lineNumberMinGapCharacterCount * characterWidth)
                continue;
            int alignedLineCount = 0;
            for (int otherWordIndex = 0; otherWordIndex < wordCount; otherWordIndex++)
                if (wordStartsText[otherWordIndex] &&
                    Math.abs(wordRectangles[otherWordIndex].x() - nextWordRectangle.x()) <=
                    allowedAlignmentGapToCharacterWidthRatio * characterWidth &&
                    !sameRow(wordRectangles[otherWordIndex], wordRectangle))
                    alignedLineCount++;
            wordIsNumberBeforeAlignedText[wordIndex] =
                    alignedLineCount >= lineNumberMinAlignedLineCount;
        }
        boolean[] wordIsLineNumber = new boolean[wordCount];
        for (int wordIndex = 0; wordIndex < wordCount; wordIndex++) {
            if (!wordIsNumber[wordIndex] || !wordStartsRow[wordIndex])
                continue;
            Rectangle wordRectangle = wordRectangles[wordIndex];
            for (int otherWordIndex = 0; otherWordIndex < wordCount; otherWordIndex++) {
                Rectangle otherWordRectangle = wordRectangles[otherWordIndex];
                if (wordIsNumberBeforeAlignedText[otherWordIndex] &&
                    Math.abs(wordRectangle.x() + wordRectangle.width() - otherWordRectangle.x() -
                             otherWordRectangle.width()) <=
                    allowedAlignmentGapToCharacterWidthRatio * characterWidth)
                    wordIsLineNumber[wordIndex] = true;
            }
        }
        return wordIsLineNumber;
    }

    private static boolean sameRow(Rectangle rectangle, Rectangle otherRectangle) {
        return Math.min(rectangle.y() + rectangle.height(),
                otherRectangle.y() + otherRectangle.height()) >
               Math.max(rectangle.y(), otherRectangle.y());
    }

    private static void joinHighlightedListItems(List<List<Integer>> groups,
                                                 int[] groupIndexByWordIndex,
                                                 Rectangle[] ocrLineTallWordRectangles,
                                                 int[] wordBackgroundColors,
                                                 boolean[] wordIsLineNumber, int characterWidth) {
        for (int itemWordIndex = 0; itemWordIndex < ocrLineTallWordRectangles.length;
             itemWordIndex++) {
            Rectangle ocrLineTallItemRectangle = ocrLineTallWordRectangles[itemWordIndex];
            List<Integer> aboveWordIndexes = new ArrayList<>(), belowWordIndexes = new ArrayList<>();
            for (int wordIndex = 0; wordIndex < ocrLineTallWordRectangles.length; wordIndex++) {
                Rectangle ocrLineTallWordRectangle = ocrLineTallWordRectangles[wordIndex];
                if (wordIndex == itemWordIndex ||
                    wordIsLineNumber[wordIndex] != wordIsLineNumber[itemWordIndex] ||
                    sameRow(ocrLineTallWordRectangle, ocrLineTallItemRectangle) ||
                    Math.abs(ocrLineTallWordRectangle.x() - ocrLineTallItemRectangle.x()) >
                    allowedAlignmentGapToCharacterWidthRatio * characterWidth ||
                    !near(ocrLineTallWordRectangle, ocrLineTallItemRectangle,
                            allowedWordGapCharacterCount * characterWidth, characterWidth))
                    continue;
                (ocrLineTallWordRectangle.y() < ocrLineTallItemRectangle.y() ? aboveWordIndexes :
                        belowWordIndexes).add(wordIndex);
            }
            for (int aboveWordIndex : aboveWordIndexes)
                for (int belowWordIndex : belowWordIndexes)
                    if (colorDifference(wordBackgroundColors[aboveWordIndex],
                            wordBackgroundColors[belowWordIndex]) <= backgroundColorTolerance &&
                        colorDifference(wordBackgroundColors[aboveWordIndex],
                                wordBackgroundColors[itemWordIndex]) > backgroundColorTolerance) {
                        joinGroups(groups, groupIndexByWordIndex, aboveWordIndex, itemWordIndex);
                        joinGroups(groups, groupIndexByWordIndex, itemWordIndex, belowWordIndex);
                    }
        }
    }

    private static void mergeInnerGroups(List<List<Integer>> groups, Rectangle[] wordRectangles,
                                         boolean[] wordIsLineNumber) {
        boolean merged = true;
        while (merged) {
            merged = false;
            search:
            for (int groupIndex = 0; groupIndex < groups.size(); groupIndex++) {
                for (int otherGroupIndex = groupIndex + 1; otherGroupIndex < groups.size();
                     otherGroupIndex++) {
                    List<Integer> group = groups.get(groupIndex);
                    List<Integer> otherGroup = groups.get(otherGroupIndex);
                    if (wordIsLineNumber[group.getFirst()] ==
                        wordIsLineNumber[otherGroup.getFirst()] &&
                        isInnerGroup(group, otherGroup, wordRectangles)) {
                        group.addAll(groups.remove(otherGroupIndex));
                        merged = true;
                        break search;
                    }
                }
            }
        }
    }

    private static boolean isInnerGroup(List<Integer> group, List<Integer> otherGroup,
                                        Rectangle[] wordRectangles) {
        Rectangle groupRectangle = Rectangle.union(
                group.stream().map(wordIndex -> wordRectangles[wordIndex]).toList());
        Rectangle otherGroupRectangle = Rectangle.union(
                otherGroup.stream().map(wordIndex -> wordRectangles[wordIndex]).toList());
        boolean groupInner = groupRectangle.width() * groupRectangle.height() <=
                             otherGroupRectangle.width() * otherGroupRectangle.height();
        Rectangle inner = groupInner ? groupRectangle : otherGroupRectangle;
        Rectangle outer = groupInner ? otherGroupRectangle : groupRectangle;
        Rectangle intersection = inner.intersection(outer);
        if (intersection.width() * intersection.height() <
            innerGroupMinAreaPercent * inner.width() * inner.height())
            return false;
        int innerRight = inner.x() + inner.width(), innerBottom = inner.y() + inner.height();
        boolean above = false, below = false, left = false, right = false;
        for (int wordIndex : groupInner ? otherGroup : group) {
            Rectangle wordRectangle = wordRectangles[wordIndex];
            int wordRectangleRight = wordRectangle.x() + wordRectangle.width();
            int wordRectangleBottom = wordRectangle.y() + wordRectangle.height();
            boolean inColumns = wordRectangle.x() < innerRight && wordRectangleRight > inner.x();
            boolean inRows = wordRectangle.y() < innerBottom && wordRectangleBottom > inner.y();
            above |= inColumns && wordRectangleBottom <= inner.y();
            below |= inColumns && wordRectangle.y() >= innerBottom;
            left |= inRows && wordRectangleRight <= inner.x();
            right |= inRows && wordRectangle.x() >= innerRight;
        }
        return above && below || left && right;
    }

    private static void joinGroups(List<List<Integer>> groups, int[] groupIndexByWordIndex,
                                   int wordIndex, int otherWordIndex) {
        int groupIndex = groupIndexByWordIndex[wordIndex];
        int otherGroupIndex = groupIndexByWordIndex[otherWordIndex];
        if (groupIndex == otherGroupIndex)
            return;
        List<Integer> otherGroup = groups.get(otherGroupIndex);
        for (int otherGroupWordIndex : otherGroup)
            groupIndexByWordIndex[otherGroupWordIndex] = groupIndex;
        groups.get(groupIndex).addAll(otherGroup);
        otherGroup.clear();
    }

}
