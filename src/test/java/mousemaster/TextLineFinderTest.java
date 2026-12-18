package mousemaster;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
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

    private void fill(int x, int y, int fillWidth, int fillHeight) {
        for (int row = y; row < y + fillHeight; row++)
            Arrays.fill(rgb, (row * width + x) * 3, (row * width + x + fillWidth) * 3, (byte) 0);
    }

}
