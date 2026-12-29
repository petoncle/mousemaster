package mousemaster.ocr;

import mousemaster.screen.Rectangle;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextLineFinderTest {

    private static final int width = 200, height = 80;
    private final byte[] rgb = new byte[width * height * 3];

    TextLineFinderTest() {
        Arrays.fill(rgb, (byte) 255);
    }

    @Test
    void aMinusBeforeANumberIsInTheLineOfTheNumber() {
        fill(50, 27, 12, 4);
        for (int digit = 0; digit < 3; digit++)
            fill(65 + 14 * digit, 16, 10, 26);
        List<Rectangle> lines =
                TextLineFinder.lines(rgb, width, height, new ArrayList<>(), new ArrayList<>());
        assertEquals(1, lines.size());
        assertEquals(50, lines.getFirst().x());
    }

    @Test
    void aQuoteOfTwoStrokesIsInTheLineOfTheWordAfterIt() {
        fill(20, 20, 2, 6);
        fill(24, 20, 2, 6);
        for (int x = 28; x <= 70; x += 14)
            letter(x, 20, 10, 16);
        assertEquals(List.of(new Rectangle(20, 20, 60, 16)), linesFromTop());
    }

    @Test
    void anOpeningQuoteInAMonospaceCellIsInTheLineOfTheWordAfterIt() {
        fill(20, 20, 2, 6);
        fill(24, 20, 2, 6);
        for (int x = 32; x <= 74; x += 14)
            letter(x, 20, 10, 16);
        assertEquals(List.of(new Rectangle(20, 20, 64, 16)), linesFromTop());
    }

    @Test
    void aQuoteAboveAWordOfXHeightLettersIsInItsLine() {
        fill(20, 20, 2, 6);
        fill(24, 20, 2, 6);
        for (int x = 29; x <= 71; x += 14)
            letter(x, 25, 10, 10);
        assertEquals(List.of(new Rectangle(20, 20, 61, 15)), linesFromTop());
    }

    @Test
    void aQuoteAfterAPeriodIsInTheLineOfTheWordBeforeIt() {
        for (int x = 20; x <= 62; x += 14)
            letter(x, 20, 10, 16);
        fill(75, 33, 3, 3);
        fill(86, 20, 2, 6);
        fill(90, 20, 2, 6);
        assertEquals(List.of(new Rectangle(20, 20, 72, 16)), linesFromTop());
    }

    @Test
    void aLowQuoteIsInTheLineOfTheWordAfterIt() {
        fill(20, 31, 2, 6);
        fill(24, 31, 2, 6);
        for (int x = 29; x <= 71; x += 14)
            letter(x, 20, 10, 16);
        assertEquals(List.of(new Rectangle(20, 20, 61, 17)), linesFromTop());
    }

    @Test
    void aSmallIconBeforeAWordIsNotAQuote() {
        fillRed(20, 20, 2, 6);
        fillRed(24, 20, 2, 6);
        for (int x = 32; x <= 74; x += 14)
            letter(x, 20, 10, 16);
        assertEquals(2, linesFromTop().size());
    }

    @Test
    void twoNarrowStrokesLowBeforeAWordAreNotALowQuote() {
        fill(20, 31, 2, 6);
        fill(23, 31, 2, 6);
        for (int x = 29; x <= 71; x += 14)
            letter(x, 20, 10, 16);
        assertEquals(2, linesFromTop().size());
    }

    @Test
    void threeStrokesLowBeforeAWordAreNotALowQuote() {
        fill(20, 31, 2, 6);
        fill(24, 31, 2, 6);
        fill(28, 31, 2, 6);
        for (int x = 34; x <= 76; x += 14)
            letter(x, 20, 10, 16);
        assertEquals(2, linesFromTop().size());
    }

    @Test
    void aBadgeHighOverAnIconIsNotAQuote() {
        letter(20, 30, 18, 18);
        letter(39, 16, 14, 14);
        assertEquals(2, linesFromTop().size());
    }

    @Test
    void aLetterOfTheNextLineUnderALetterStaysInItsLine() {
        letter(20, 20, 10, 21);
        // Two touching letters, with the tall letter of the next line close under them.
        letter(32, 25, 32, 21);
        letter(40, 52, 9, 13);
        letter(66, 25, 30, 16);
        letter(108, 19, 22, 22);
        for (int x = 132; x <= 162; x += 15)
            letter(x, 25, 13, 16);
        for (int x : new int[]{18, 29, 51, 63, 75, 87, 99, 111})
            letter(x, 55, 10, 10);
        assertEquals(List.of(new Rectangle(20, 19, 155, 27), new Rectangle(18, 52, 103, 13)),
                linesFromTop());
    }

    @Test
    void aLetterOfTheNextLineUnderABracketStaysInItsLine() {
        letter(20, 20, 10, 27);
        for (int x = 32; x <= 102; x += 14)
            letter(x, 29, 12, 15);
        letter(116, 20, 10, 27);
        letter(114, 55, 16, 12);
        for (int x = 132; x <= 176; x += 11)
            letter(x, 57, 9, 10);
        assertEquals(List.of(new Rectangle(20, 21, 106, 26), new Rectangle(114, 55, 71, 12)),
                linesFromTop());
    }

    @Test
    void aButtonBeforeATextIsALineOfItsOwn() {
        letter(20, 20, 36, 35);
        fill(20, 53, 36, 2);
        letter(26, 24, 27, 25);
        fill(26, 47, 27, 2);
        letter(31, 30, 14, 14);
        letter(77, 31, 17, 13);
        letter(95, 34, 8, 10);
        letter(105, 31, 21, 13);
        assertEquals(List.of(new Rectangle(20, 20, 36, 35), new Rectangle(77, 31, 49, 13)),
                linesFromTop());
    }

    @Test
    void aLetterUnderATallLetterAtALineEndStaysInTheLine() {
        for (int x = 20; x <= 86; x += 11)
            letter(x, 31, 9, 13);
        fill(110, 22, 30, 2);
        fill(138, 22, 2, 30);
        letter(114, 31, 10, 13);
        assertEquals(List.of(new Rectangle(110, 22, 30, 30), new Rectangle(20, 24, 120, 26)),
                linesFromTop());
    }

    @Test
    void aLetterThatTouchesTheEdgeOfAHighlightStaysInItsLine() {
        for (int x = 20; x <= 64; x += 11)
            letter(x, 31, 9, 13);
        highlight(84, 26, 70, 23);
        // The letters at the edges are taller than the letters between them, as in "Jonathan".
        letter(84, 29, 9, 15);
        letter(96, 34, 9, 10);
        letter(108, 31, 9, 13);
        letter(120, 34, 9, 10);
        letter(132, 34, 9, 10);
        letter(145, 29, 9, 15);
        assertEquals(List.of(new Rectangle(20, 29, 134, 15)), linesFromTop());
    }

    @Test
    void aBarAtTheEdgeOfAHighlightIsNotALetter() {
        for (int x = 20; x <= 64; x += 11)
            letter(x, 31, 9, 13);
        highlight(84, 26, 70, 23);
        fill(84, 26, 2, 23);
        for (int x : new int[]{90, 102, 114, 126, 145})
            letter(x, 31, 9, 13);
        assertEquals(List.of(new Rectangle(20, 31, 134, 13)), linesFromTop());
    }

    @Test
    void aPictureAtTheEdgeOfACardIsNotALetter() {
        highlight(60, 10, 90, 44);
        letter(66, 16, 24, 32);
        for (int x : new int[]{96, 108, 120}) {
            letter(x, 16, 9, 10);
            letter(x, 36, 9, 10);
        }
        Rectangle picture = new Rectangle(140, 28, 10, 6);
        fill(picture.x(), picture.y(), picture.width(), picture.height());
        assertTrue(linesFromTop().stream()
                                 .allMatch(line -> line.intersection(picture).isEmpty()));
    }

    @Test
    void aSemicolonAtALineEndStaysInTheLine() {
        for (int x : new int[]{20, 53})
            letter(x, 30, 9, 14);
        for (int x : new int[]{31, 42, 64})
            letter(x, 34, 9, 10);
        fill(76, 34, 4, 4);
        // The tail overlaps the letters by less than half its height.
        fill(76, 42, 4, 7);
        assertEquals(List.of(new Rectangle(20, 30, 60, 19)), linesFromTop());
    }

    @Test
    void theCornersOfAButtonUnderALineAreNotSigns() {
        for (int x : new int[]{20, 42, 53, 64})
            letter(x, 34, 9, 10);
        letter(31, 30, 9, 14);
        fill(15, 43, 2, 5);
        fill(15, 46, 5, 2);
        fill(77, 43, 2, 5);
        fill(74, 46, 5, 2);
        Rectangle letterLine = linesFromTop().stream()
                                             .filter(line -> line.contains(24, 38))
                                             .findFirst()
                                             .orElseThrow();
        assertTrue(letterLine.y() + letterLine.height() <= 44);
    }

    @Test
    void anEqualsSignBetweenTwoWordsIsASign() {
        letter(20, 30, 9, 14);
        for (int x : new int[]{31, 42, 82, 93, 104})
            letter(x, 34, 9, 10);
        fill(62, 36, 9, 2);
        fill(62, 40, 9, 2);
        assertEquals(List.of(new Rectangle(62, 30, 9, 14)), signs());
    }

    @Test
    void twoEqualsSignsBetweenTwoWordsAreOneSign() {
        letter(20, 30, 9, 14);
        for (int x : new int[]{31, 42, 93, 104, 115})
            letter(x, 34, 9, 10);
        for (int x : new int[]{62, 73}) {
            fill(x, 36, 9, 2);
            fill(x, 40, 9, 2);
        }
        assertEquals(List.of(new Rectangle(62, 30, 20, 14)), signs());
    }

    @Test
    void aDotFarFromTheNextWordIsNotASign() {
        letter(20, 30, 9, 14);
        for (int x : new int[]{31, 42, 87, 98, 109})
            letter(x, 34, 9, 10);
        fill(62, 37, 4, 4);
        assertEquals(List.of(), signs());
    }

    @Test
    void aDotNarrowerThanALineIsNotASign() {
        letter(20, 30, 9, 14);
        for (int x : new int[]{31, 42, 82, 93, 104})
            letter(x, 34, 9, 10);
        fill(65, 37, 3, 3);
        assertEquals(List.of(), signs());
    }

    @Test
    void theFirstOfTwoDashesBeforeAWordIsNotASign() {
        letter(20, 30, 9, 14);
        for (int x : new int[]{31, 42, 92, 103, 114})
            letter(x, 34, 9, 10);
        fill(69, 38, 8, 2);
        fill(80, 38, 8, 2);
        assertEquals(List.of(), signs());
    }

    @Test
    void theDashesOfADashedSeparatorAreNotASign() {
        letter(20, 30, 9, 14);
        for (int x : new int[]{31, 42, 116, 127, 138})
            letter(x, 34, 9, 10);
        for (int x = 60; x <= 100; x += 10)
            fill(x, 38, 6, 2);
        assertEquals(List.of(), signs());
    }

    @Test
    void theDotsOfADottedSeparatorAboveAnIconAreNotItsMarks() {
        for (int x = 4; x < 196; x += 8)
            fill(x, 10, 4, 3);
        fill(33, 11, 1, 1);
        letter(20, 23, 30, 34);
        fill(20, 55, 30, 2);
        for (int x = 60; x <= 104; x += 11)
            letter(x, 33, 9, 14);
        fill(115, 44, 3, 3);
        assertEquals(List.of(new Rectangle(20, 23, 30, 34), new Rectangle(60, 33, 58, 14)),
                linesFromTop());
    }

    @Test
    void aDashUnderAWordBetweenTwoTallWordsIsNotASign() {
        letter(20, 20, 20, 40);
        letter(100, 20, 20, 40);
        for (int x : new int[]{55, 66, 77})
            letter(x, 22, 9, 10);
        fill(62, 45, 10, 2);
        assertEquals(List.of(), signs());
    }

    @Test
    void aLineOfTwoRowsThatTouchHasADivisionIntoItsRows() {
        for (int y : new int[]{4, 24, 38, 64})
            for (int x = 20; x <= 76; x += 14)
                letter(x, y, 10, 10);
        // A stroke of each letter of the second row reaches the letter under it.
        for (int x = 20; x <= 76; x += 14)
            fill(x, 34, 2, 4);
        List<TextLineFinder.LineDivision> lineDivisions = new ArrayList<>();
        TextLineFinder.lines(rgb, width, height, new ArrayList<>(), lineDivisions);
        assertEquals(List.of(new TextLineFinder.LineDivision(
                List.of(new Rectangle(20, 24, 66, 24)),
                List.of(new Rectangle(20, 24, 66, 10), new Rectangle(20, 34, 66, 14)))),
                lineDivisions);
    }

    @Test
    void aRowDoesNotGrowOverAFarLine() {
        for (int y : new int[]{4, 24, 38, 64})
            for (int x = 20; x <= 76; x += 14)
                letter(x, y, 10, 10);
        for (int x = 20; x <= 76; x += 14)
            fill(x, 34, 2, 4);
        for (int x = 130; x <= 158; x += 14)
            letter(x, 24, 10, 10);
        List<TextLineFinder.LineDivision> lineDivisions = new ArrayList<>();
        TextLineFinder.lines(rgb, width, height, new ArrayList<>(), lineDivisions);
        assertEquals(List.of(new TextLineFinder.LineDivision(
                List.of(new Rectangle(20, 24, 66, 24)),
                List.of(new Rectangle(20, 24, 66, 10), new Rectangle(20, 34, 66, 14)))),
                lineDivisions);
    }

    @Test
    void aRowDoesNotGrowOverAMuchTallerLine() {
        for (int y : new int[]{4, 24, 38, 64})
            for (int x = 20; x <= 76; x += 14)
                letter(x, y, 10, 10);
        for (int x = 20; x <= 76; x += 14)
            fill(x, 34, 2, 4);
        for (int y : new int[]{4, 64})
            for (int x = 130; x <= 158; x += 14)
                letter(x, y, 10, 10);
        letter(96, 16, 10, 40);
        List<TextLineFinder.LineDivision> lineDivisions = new ArrayList<>();
        TextLineFinder.lines(rgb, width, height, new ArrayList<>(), lineDivisions);
        assertEquals(List.of(new TextLineFinder.LineDivision(
                List.of(new Rectangle(20, 24, 66, 24)),
                List.of(new Rectangle(20, 24, 66, 10), new Rectangle(20, 34, 66, 14)))),
                lineDivisions);
    }

    @Test
    void aNarrowLineOfTwoRowsHasNoDivision() {
        for (int y : new int[]{4, 24, 38, 64})
            for (int x = 20; x <= 48; x += 14)
                letter(x, y, 10, 10);
        for (int x = 20; x <= 48; x += 14)
            fill(x, 34, 2, 4);
        List<TextLineFinder.LineDivision> lineDivisions = new ArrayList<>();
        TextLineFinder.lines(rgb, width, height, new ArrayList<>(), lineDivisions);
        assertEquals(List.of(), lineDivisions);
    }

    @Test
    void aLineOfAShortRowAndATallRowHasNoDivision() {
        for (int y : new int[]{4, 24, 64})
            for (int x = 20; x <= 76; x += 14)
                letter(x, y, 10, 10);
        for (int x = 20; x <= 76; x += 14) {
            letter(x, 38, 10, 14);
            fill(x, 34, 2, 4);
        }
        List<TextLineFinder.LineDivision> lineDivisions = new ArrayList<>();
        TextLineFinder.lines(rgb, width, height, new ArrayList<>(), lineDivisions);
        assertEquals(List.of(), lineDivisions);
    }

    @Test
    void theEdgesAndSidesOfAButtonWhoseCornersFadedAreNotLetters() {
        fill(26, 20, 148, 1);
        fill(26, 50, 148, 1);
        fill(20, 26, 1, 19);
        fill(179, 26, 1, 19);
        for (int x = 40; x <= 150; x += 11)
            letter(x, 30, 9, 13);
        assertEquals(List.of(new Rectangle(40, 30, 119, 13)), linesFromTop());
    }

    @Test
    void theSidesOfAButtonWithoutEdgesAreNotLetters() {
        fill(30, 26, 1, 19);
        fill(168, 26, 1, 19);
        for (int x : new int[]{31, 165})
            for (int y : new int[]{23, 46})
                fill(x, y, 2, 2);
        for (int x = 40; x <= 150; x += 11)
            letter(x, 30, 9, 13);
        assertEquals(List.of(new Rectangle(40, 30, 119, 13)), linesFromTop());
    }

    @Test
    void theCornersOfAButtonWithoutEdgesAndSidesDoNotJoinItsLabel() {
        for (int x = 40; x <= 150; x += 11)
            letter(x, 30, 9, 13);
        for (int[] corner : new int[][]{{35, 25}, {33, 23}, {162, 25}, {164, 23},
                                         {35, 46}, {33, 48}, {162, 46}, {164, 48}})
            fill(corner[0], corner[1], 2, 2);
        assertEquals(List.of(new Rectangle(40, 30, 119, 13)), linesFromTop());
    }

    @Test
    void aLetterJustAfterTheEndsOfTwoRulesStaysInItsLine() {
        fill(20, 20, 120, 1);
        fill(20, 50, 120, 1);
        for (int x = 30; x <= 118; x += 11)
            letter(x, 30, 9, 13);
        fill(143, 24, 2, 13);
        assertTrue(linesFromTop().stream().anyMatch(line -> line.contains(143, 30)));
    }

    @Test
    void aLetterFarAfterTheEndsOfTwoRulesStaysALetter() {
        fill(20, 20, 120, 1);
        fill(20, 60, 120, 1);
        for (int x = 30; x <= 118; x += 11)
            letter(x, 30, 9, 13);
        letter(150, 24, 9, 13);
        assertTrue(linesFromTop().stream().anyMatch(line -> line.contains(154, 30)));
    }

    @Test
    void theQuotesAroundAWordAreInItsLine() {
        for (int x = 40; x <= 150; x += 11)
            letter(x, 30, 9, 13);
        for (int x : new int[]{34, 37, 160, 163})
            fill(x, 28, 2, 4);
        assertEquals(List.of(new Rectangle(34, 28, 131, 15)), linesFromTop());
    }

    @Test
    void theMarksBesideALineWithAnotherLineBesideItStayInTheLine() {
        for (int x = 40; x <= 150; x += 11)
            letter(x, 30, 9, 13);
        for (int[] corner : new int[][]{{35, 25}, {33, 23}, {162, 25}, {164, 23},
                                         {35, 46}, {33, 48}, {162, 46}, {164, 48}})
            fill(corner[0], corner[1], 2, 2);
        letter(172, 52, 9, 10);
        letter(183, 52, 9, 10);
        assertTrue(linesFromTop().getFirst().contains(33, 23));
    }

    @Test
    void aRowOverAStripFarWiderThanTallIsALineOfItsOwn() {
        fill(2, 49, 196, 2);
        fill(2, 59, 196, 2);
        fill(2, 49, 2, 12);
        fill(196, 49, 2, 12);
        for (int x = 20; x <= 146; x += 9)
            letter(x, 40, 6, 6);
        assertTrue(linesFromTop().contains(new Rectangle(20, 40, 132, 6)));
    }

    @Test
    void aRowOnTheEdgeOfAStripFarWiderThanTallIsALineOfItsLetters() {
        fill(2, 40, 196, 2);
        fill(2, 40, 2, 12);
        fill(196, 40, 2, 12);
        for (int x = 20; x <= 104; x += 12)
            letter(x, 47, 10, 10);
        assertEquals(List.of(new Rectangle(20, 47, 94, 10)), linesFromTop());
    }

    @Test
    void theAccentsOverAWordWhoseLettersTouchAreInItsLine() {
        for (int x = 20; x <= 56; x += 12)
            letter(x, 34, 10, 10);
        for (int x = 72; x <= 180; x += 12)
            letter(x, 34, 10, 10);
        fill(72, 42, 118, 2);
        for (int x = 75; x <= 183; x += 24)
            fill(x, 26, 4, 6);
        assertEquals(List.of(new Rectangle(20, 26, 170, 18)), linesFromTop());
    }

    @Test
    void aRowJustUnderAHighlightIsALineOfItsOwn() {
        highlight(10, 10, 150, 22);
        for (int x = 20; x <= 68; x += 12)
            letter(x, 16, 10, 10);
        for (int x = 20; x <= 92; x += 12)
            letter(x, 34, 10, 10);
        assertEquals(List.of(new Rectangle(20, 16, 58, 10), new Rectangle(20, 34, 82, 10)),
                linesFromTop());
    }

    @Test
    void aRowJustUnderATallHighlightIsALineOfItsOwn() {
        highlight(10, 10, 150, 26);
        for (int x = 20; x <= 68; x += 12)
            letter(x, 18, 10, 10);
        for (int x = 20; x <= 92; x += 12)
            letter(x, 38, 10, 10);
        assertEquals(List.of(new Rectangle(20, 18, 58, 10), new Rectangle(20, 38, 82, 10)),
                linesFromTop());
    }

    @Test
    void aRowJustUnderAHighlightWithADotInItsCornerIsALineOfItsOwn() {
        highlight(10, 18, 150, 20);
        for (int row = 0; row < 8; row++)
            highlight(18 - row, 10 + row, 134 + 2 * row, 1);
        fill(10, 9, 2, 2);
        for (int x = 20; x <= 68; x += 12)
            letter(x, 22, 10, 10);
        for (int x = 20; x <= 92; x += 12)
            letter(x, 40, 10, 10);
        assertEquals(List.of(new Rectangle(20, 22, 58, 10), new Rectangle(20, 40, 82, 10)),
                linesFromTop());
    }

    @Test
    void aCommaBetweenTwoDigitsIsInTheLineOfTheDigits() {
        letter(20, 30, 9, 16);
        // The comma overlaps the digits by less than half its height.
        fill(32, 43, 3, 7);
        letter(38, 30, 9, 16);
        assertEquals(List.of(new Rectangle(20, 30, 27, 20)), linesFromTop());
    }

    @Test
    void aCommaBetweenTwoWordsIsInTheLineOfTheWords() {
        for (int x : new int[]{20, 31, 42})
            letter(x, 34, 9, 14);
        fill(54, 45, 3, 7);
        for (int x : new int[]{62, 73})
            letter(x, 34, 9, 14);
        assertEquals(List.of(new Rectangle(20, 34, 62, 18)), linesFromTop());
    }

    @Test
    void aFullWidthColonAfterALabelIsInTheLineOfTheLabel() {
        for (int x = 20; x <= 62; x += 14)
            letter(x, 30, 12, 13);
        fill(81, 33, 2, 2);
        fill(81, 38, 2, 2);
        for (int x : new int[]{100, 114})
            letter(x, 30, 12, 13);
        assertEquals(new Rectangle(20, 30, 63, 13), linesFromTop().getFirst());
    }

    @Test
    void aLoneDotAfterALabelIsNotInTheLineOfTheLabel() {
        for (int x = 20; x <= 62; x += 14)
            letter(x, 30, 12, 13);
        fill(81, 35, 3, 3);
        assertEquals(new Rectangle(20, 30, 54, 13), linesFromTop().getFirst());
    }

    @Test
    void aCornerUnderAGapOfARowIsNotInTheRow() {
        for (int x : new int[]{20, 34, 48})
            letter(x, 30, 9, 16);
        fill(29, 47, 5, 6);
        assertEquals(new Rectangle(20, 30, 37, 16), linesFromTop().getFirst());
    }

    @Test
    void theChevronOfAMenuIsNotInTheLineOfItsLabel() {
        for (int x = 20; x <= 62; x += 14)
            letter(x, 30, 12, 13);
        for (int column = 0; column < 7; column++)
            fill(81 + column, 35 + Math.min(column, 6 - column), 1, 1);
        assertEquals(new Rectangle(20, 30, 54, 13), linesFromTop().getFirst());
    }

    @Test
    void aColonBetweenTwoWordsIsASignOfItsOwn() {
        for (int x = 20; x <= 62; x += 14)
            letter(x, 30, 12, 13);
        fill(81, 33, 4, 3);
        fill(81, 38, 4, 3);
        for (int x : new int[]{96, 110})
            letter(x, 30, 12, 13);
        assertEquals(new Rectangle(20, 30, 54, 13), linesFromTop().getFirst());
    }

    @Test
    void aRowWhoseDescendersAreInTheNextRowTakesInTheLinesOfItsRow() {
        for (int x = 20; x <= 76; x += 14) {
            letter(x, 2, 10, 10);
            letter(x, 26, 10, 10);
            letter(x, 66, 10, 10);
        }
        // A stroke of each letter of the second row reaches the letter under it.
        for (int x = 20; x <= 76; x += 14) {
            fill(x, 36, 2, 6);
            letter(x, 42, 10, 14);
        }
        for (int x = 96; x <= 124; x += 14)
            letter(x, 22, 10, 14);
        List<TextLineFinder.LineDivision> lineDivisions = new ArrayList<>();
        TextLineFinder.lines(rgb, width, height, new ArrayList<>(), lineDivisions);
        assertEquals(List.of(new TextLineFinder.LineDivision(
                List.of(new Rectangle(20, 26, 66, 30), new Rectangle(96, 22, 38, 14)),
                List.of(new Rectangle(20, 22, 114, 14), new Rectangle(20, 36, 66, 20)))),
                lineDivisions);
    }

    @Test
    void theRowsOfALineOfTwoRowsBesideALineOfTwoRowsAreItsSlices() {
        for (int x = 20; x <= 170; x += 50)
            letter(x, 2, 10, 10);
        for (int x = 20; x <= 76; x += 14) {
            letter(x, 26, 10, 14);
            fill(x, 40, 2, 6);
            letter(x, 46, 10, 14);
        }
        // Red letters, in a line of their own, of the second row and of a row under it.
        for (int x = 96; x <= 124; x += 14) {
            fillRed(x, 44, 2, 30);
            fillRed(x + 8, 44, 2, 16);
            fillRed(x, 44, 10, 2);
            fillRed(x + 8, 64, 2, 10);
            fillRed(x, 64, 10, 2);
        }
        List<TextLineFinder.LineDivision> lineDivisions = new ArrayList<>();
        TextLineFinder.lines(rgb, width, height, new ArrayList<>(), lineDivisions);
        assertEquals(List.of(new TextLineFinder.LineDivision(
                List.of(new Rectangle(20, 26, 66, 34), new Rectangle(96, 44, 38, 30)),
                List.of(new Rectangle(20, 26, 66, 14), new Rectangle(20, 40, 114, 20),
                        new Rectangle(96, 60, 38, 14)))),
                lineDivisions);
    }

    @Test
    void theStartOfAWordWhoseLettersTouchIsNotAnIcon() {
        // A capital and the letters that touch it: one piece, longer than the rest of the word.
        fill(20, 18, 2, 17);
        fill(20, 18, 26, 2);
        fill(20, 33, 26, 2);
        fill(44, 24, 2, 11);
        letter(49, 24, 9, 10);
        assertEquals(List.of(new Rectangle(20, 18, 38, 17)), linesFromTop());
    }

    @Test
    void aWidePictureBeforeALongerTextIsALineOfItsOwn() {
        letter(20, 22, 50, 20);
        fill(20, 40, 50, 2);
        for (int x = 73; x <= 128; x += 11)
            letter(x, 27, 9, 10);
        assertEquals(List.of(new Rectangle(20, 22, 50, 20), new Rectangle(73, 27, 64, 10)),
                linesFromTop());
    }

    @Test
    void aWidePictureFarBeforeAShorterTextIsALineOfItsOwn() {
        letter(20, 22, 50, 20);
        fill(20, 40, 50, 2);
        for (int x = 76; x <= 87; x += 11)
            letter(x, 27, 9, 10);
        assertEquals(List.of(new Rectangle(20, 22, 50, 20), new Rectangle(76, 27, 20, 10)),
                linesFromTop());
    }

    @Test
    void aTallPictureCloseBeforeAShorterTextIsALineOfItsOwn() {
        letter(20, 14, 26, 26);
        fill(20, 38, 26, 2);
        letter(49, 22, 9, 11);
        for (int x = 20; x <= 130; x += 14)
            letter(x, 54, 10, 16);
        assertEquals(List.of(new Rectangle(20, 14, 26, 26), new Rectangle(49, 22, 9, 11),
                new Rectangle(20, 54, 108, 16)), linesFromTop());
    }

    @Test
    void aSmallIconCloseBeforeALongerTextIsALineOfItsOwn() {
        letter(20, 20, 14, 14);
        fill(20, 32, 14, 2);
        for (int x = 37; x <= 81; x += 11)
            letter(x, 22, 9, 10);
        assertEquals(List.of(new Rectangle(20, 20, 14, 14), new Rectangle(37, 22, 53, 10)),
                linesFromTop());
    }

    @Test
    void aWidePictureFarTallerThanMostLettersIsALineOfItsOwn() {
        letter(20, 14, 60, 28);
        fill(20, 40, 60, 2);
        letter(83, 22, 9, 12);
        letter(94, 22, 9, 12);
        for (int x = 20; x <= 97; x += 11)
            letter(x, 54, 9, 12);
        assertEquals(List.of(new Rectangle(20, 14, 60, 28), new Rectangle(83, 22, 20, 12),
                new Rectangle(20, 54, 86, 12)), linesFromTop());
    }

    private List<Rectangle> signs() {
        List<Rectangle> signRectangles = new ArrayList<>();
        TextLineFinder.lines(rgb, width, height, signRectangles, new ArrayList<>());
        return signRectangles;
    }

    private List<Rectangle> linesFromTop() {
        return TextLineFinder.lines(rgb, width, height, new ArrayList<>(), new ArrayList<>())
                             .stream()
                             .sorted(Comparator.comparingInt(Rectangle::y))
                             .toList();
    }

    /** Thin strokes, as letters have: the inside of a large filled shape reads as background. */
    private void letter(int x, int y, int letterWidth, int letterHeight) {
        fill(x, y, 2, letterHeight);
        fill(x + letterWidth - 2, y, 2, letterHeight);
        fill(x, y, letterWidth, 2);
    }

    /** The yellow of a search highlight, with no border. */
    private void highlight(int x, int y, int highlightWidth, int highlightHeight) {
        for (int row = y; row < y + highlightHeight; row++)
            for (int column = x; column < x + highlightWidth; column++) {
                rgb[(row * width + column) * 3 + 1] = (byte) 226;
                rgb[(row * width + column) * 3 + 2] = (byte) 147;
            }
    }

    private void fillRed(int x, int y, int fillWidth, int fillHeight) {
        for (int row = y; row < y + fillHeight; row++)
            for (int column = x; column < x + fillWidth; column++) {
                rgb[(row * width + column) * 3 + 1] = 0;
                rgb[(row * width + column) * 3 + 2] = 0;
            }
    }

    private void fill(int x, int y, int fillWidth, int fillHeight) {
        for (int row = y; row < y + fillHeight; row++)
            Arrays.fill(rgb, (row * width + x) * 3, (row * width + x + fillWidth) * 3, (byte) 0);
    }

}
