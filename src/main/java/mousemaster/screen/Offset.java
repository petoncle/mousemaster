package mousemaster.screen;

public record Offset(int x, int y) {

    public static Offset between(Rectangle from, Rectangle to) {
        return new Offset(to.x() - from.x(), to.y() - from.y());
    }

    public Offset plus(Offset other) {
        return new Offset(x + other.x, y + other.y);
    }

    public boolean near(Offset other, int allowedDifferencePixelCount) {
        return Math.abs(x - other.x) <= allowedDifferencePixelCount &&
               Math.abs(y - other.y) <= allowedDifferencePixelCount;
    }

}
