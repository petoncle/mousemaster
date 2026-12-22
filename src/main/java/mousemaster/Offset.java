package mousemaster;

public record Offset(int x, int y) {

    static Offset between(Rectangle from, Rectangle to) {
        return new Offset(to.x() - from.x(), to.y() - from.y());
    }

    Offset plus(Offset other) {
        return new Offset(x + other.x, y + other.y);
    }

    boolean near(Offset other, int allowedDifferencePixelCount) {
        return Math.abs(x - other.x) <= allowedDifferencePixelCount &&
               Math.abs(y - other.y) <= allowedDifferencePixelCount;
    }

}
