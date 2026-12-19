package mousemaster;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
        List<Rectangle> lines = TextLineFinder.lines(rgb, width, height);
        assertEquals(1, lines.size());
        assertEquals(50, lines.getFirst().x());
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

    private List<Rectangle> linesFromTop() {
        return TextLineFinder.lines(rgb, width, height)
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

    private void fill(int x, int y, int fillWidth, int fillHeight) {
        for (int row = y; row < y + fillHeight; row++)
            Arrays.fill(rgb, (row * width + x) * 3, (row * width + x + fillWidth) * 3, (byte) 0);
    }

}
