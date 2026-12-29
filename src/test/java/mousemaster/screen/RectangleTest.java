package mousemaster.screen;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RectangleTest {

    @Test
    void unionContainsEveryRectangle() {
        assertEquals(new Rectangle(-10, 0, 30, 40),
                Rectangle.union(List.of(new Rectangle(0, 0, 20, 10),
                        new Rectangle(-10, 20, 5, 20))));
    }

    @Test
    void intersectionIsEmptyWhenApartOrEdgeToEdge() {
        assertEquals(new Rectangle(5, 5, 5, 5),
                new Rectangle(0, 0, 10, 10).intersection(
                        new Rectangle(5, 5, 10, 10)));
        assertTrue(new Rectangle(0, 0, 10, 10).intersection(new Rectangle(20, 0, 10, 10))
                                              .isEmpty());
        assertTrue(new Rectangle(0, 0, 10, 10).intersection(new Rectangle(10, 0, 10, 10))
                                              .isEmpty());
    }

    /** The pixel at x + width is the first pixel of the next rectangle. */
    @Test
    void aRectangleHasItsPixelsFromXToXPlusWidthMinusOne() {
        Rectangle rectangle = new Rectangle(0, 0, 10, 10);
        assertTrue(rectangle.contains(9, 9));
        assertFalse(rectangle.contains(10, 5));
        assertFalse(rectangle.contains(5, 10));
        assertTrue(rectangle.contains(new Rectangle(5, 5, 5, 5)));
        assertFalse(rectangle.contains(new Rectangle(5, 5, 6, 5)));
        assertEquals(new Point(9, 0), rectangle.nearestPixel(20, -5));
    }

    /** The ratio the hint selection is carried over on. */
    @Test
    void overlapRatioIsTheIntersectionOverTheLargerArea() {
        assertEquals(1, new Rectangle(0, 0, 10, 10).overlapRatio(
                new Rectangle(0, 0, 10, 10)));
        assertEquals(0.25, new Rectangle(0, 0, 10, 10).overlapRatio(
                new Rectangle(5, 5, 10, 10)));
        assertEquals(0, new Rectangle(0, 0, 10, 10).overlapRatio(
                new Rectangle(10, 10, 10, 10)));
    }

    @Test
    void areasThatOverlapDirectlyOrThroughOthersMerge() {
        assertEquals(List.of(List.of(0), List.of(1, 2, 3)), Rectangle.mergedAreaIndexes(List.of(
                new Rectangle(1000, 1000, 10, 10), new Rectangle(0, 0, 100, 100),
                new Rectangle(300, 0, 100, 100), new Rectangle(50, 0, 300, 50))));
    }

    @Test
    void eachEdgeOfARoundedRectangleGoesToTheNearestPixelBorder() {
        assertEquals(new Rectangle(126, -1, 250, 12),
                Rectangle.rounded(125.99999999999999, -1.2, 376.25, 10.5));
    }

}
