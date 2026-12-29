package mousemaster.screen;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LogicalRectangleTest {

    private static LogicalRectangle logicalRectangle(int x, int y, int width, int height,
                                                     double scale) {
        return new LogicalRectangle(new Rectangle(x, y, width, height), scale,
                (int) Math.round(width * scale), (int) Math.round(height * scale));
    }

    @Test
    void aScreenStartsWhereTheOneBesideItEnds() {
        assertEquals(List.of(new Rectangle(0, 0, 3000, 2000), new Rectangle(3000, 0, 1920, 1080),
                        new Rectangle(-1280, 0, 1280, 720)),
                LogicalRectangle.pixelRectangles(
                        List.of(logicalRectangle(0, 0, 1500, 1000, 2),
                                logicalRectangle(1500, 0, 1920, 1080, 1),
                                logicalRectangle(-1280, 0, 1280, 720, 1))));
    }

    @Test
    void theSharedEdgeStartsAtTheSamePixel() {
        // The second screen starts 100 points below the first one, and the third one 100 above.
        assertEquals(List.of(new Rectangle(0, 0, 3000, 2000),
                        new Rectangle(3000, 200, 1920, 1080),
                        new Rectangle(-1800, -150, 1800, 1200)),
                LogicalRectangle.pixelRectangles(
                        List.of(logicalRectangle(0, 0, 1500, 1000, 2),
                                logicalRectangle(1500, 100, 1920, 1080, 1),
                                logicalRectangle(-1200, -100, 1200, 800, 1.5))));
    }

    @Test
    void aScreenFarFromTheFirstOneIsBesideTheOneBetweenThem() {
        assertEquals(List.of(new Rectangle(0, 0, 1000, 1000), new Rectangle(3000, 0, 1000, 1000),
                        new Rectangle(1000, 0, 2000, 2000)),
                LogicalRectangle.pixelRectangles(
                        List.of(logicalRectangle(0, 0, 1000, 1000, 1),
                                logicalRectangle(2000, 0, 1000, 1000, 1),
                                logicalRectangle(1000, 0, 1000, 1000, 2))));
    }

    @Test
    void mirroredScreensHaveTheSameRectangle() {
        assertEquals(List.of(new Rectangle(0, 0, 3000, 2000), new Rectangle(0, 0, 3000, 2000)),
                LogicalRectangle.pixelRectangles(
                        List.of(logicalRectangle(0, 0, 1500, 1000, 2),
                                logicalRectangle(0, 0, 1500, 1000, 2))));
    }

}
