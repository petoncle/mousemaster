package mousemaster;

public record Offset(int x, int y) {

    static Offset between(Rectangle from, Rectangle to) {
        return new Offset(to.x() - from.x(), to.y() - from.y());
    }

    boolean near(Offset other, int allowedDifferencePixelCount) {
        return Math.abs(x - other.x) <= allowedDifferencePixelCount &&
               Math.abs(y - other.y) <= allowedDifferencePixelCount;
    }

}
