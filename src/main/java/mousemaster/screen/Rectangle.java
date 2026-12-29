package mousemaster.screen;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record Rectangle(int x, int y, int width, int height) {
    public static boolean rectangleContains(int rectX, int rectY, int rectWidth,
                                            int rectHeight, double pointX, double pointY) {
        return pointX >= rectX && pointX < rectX + rectWidth && pointY >= rectY &&
               pointY < rectY + rectHeight;
    }

    public static double rectangleEdgeDistanceTo(int rectX, int rectY, int rectWidth,
                                                 int rectHeight, double pointX, double pointY) {
        double closestX = Math.max(rectX, Math.min(pointX, rectX + rectWidth));
        double closestY = Math.max(rectY, Math.min(pointY, rectY + rectHeight));
        return Math.hypot(closestX - pointX, closestY - pointY);
    }

    public Point center() {
        int centerX;
        int centerY;
        centerX = x() + width() / 2;
        centerY = y() + height() / 2;
        return new Point(centerX, centerY);
    }

    /** The last pixel is x + width - 1: x + width is the first pixel of the next rectangle. */
    public Point nearestPixel(double pointX, double pointY) {
        return new Point(Math.clamp(pointX, x, x + Math.max(0, width - 1)),
                Math.clamp(pointY, y, y + Math.max(0, height - 1)));
    }

    public double squaredDistanceTo(double pointX, double pointY) {
        double deltaX = Math.clamp(pointX, x, x + Math.max(0, width - 1)) - pointX;
        double deltaY = Math.clamp(pointY, y, y + Math.max(0, height - 1)) - pointY;
        return deltaX * deltaX + deltaY * deltaY;
    }

    public boolean contains(double pointX, double pointY) {
        return rectangleContains(x, y, width, height, pointX, pointY);
    }

    /** The fraction of from-to after which the segment leaves the rectangle. */
    public double exit(Point from, Point to) {
        double deltaX = to.x() - from.x();
        double deltaY = to.y() - from.y();
        double exitX = deltaX > 0 ? (x + width - from.x()) / deltaX :
                deltaX < 0 ? (x - from.x()) / deltaX : Double.POSITIVE_INFINITY;
        double exitY = deltaY > 0 ? (y + height - from.y()) / deltaY :
                deltaY < 0 ? (y - from.y()) / deltaY : Double.POSITIVE_INFINITY;
        return Math.min(exitX, exitY);
    }

    public boolean contains(Rectangle other) {
        return other.x >= x && other.x + other.width <= x + width && other.y >= y &&
               other.y + other.height <= y + height;
    }

    public boolean isEmpty() {
        return width == 0 || height == 0;
    }

    public long area() {
        return (long) width * height;
    }

    public Rectangle intersection(Rectangle other) {
        int left = Math.max(this.x, other.x);
        int top = Math.max(this.y, other.y);
        // A rectangle can end past Integer.MAX_VALUE.
        long right = Math.min((long) this.x + this.width, (long) other.x + other.width);
        long bottom = Math.min((long) this.y + this.height, (long) other.y + other.height);
        return new Rectangle(left, top, (int) Math.max(0, right - left),
                (int) Math.max(0, bottom - top));
    }

    public static Rectangle covering(double x, double y, double width, double height) {
        int left = (int) Math.floor(x);
        int top = (int) Math.floor(y);
        return new Rectangle(left, top, (int) Math.ceil(x + width) - left,
                (int) Math.ceil(y + height) - top);
    }

    /** Each edge goes to the nearest border between two pixels. */
    public static Rectangle rounded(double left, double top, double right, double bottom) {
        int roundedLeft = (int) Math.round(left);
        int roundedTop = (int) Math.round(top);
        return new Rectangle(roundedLeft, roundedTop, (int) Math.round(right) - roundedLeft,
                (int) Math.round(bottom) - roundedTop);
    }

    /** The indexes of the areas, by merged area: areas that overlap, directly or through others,
     *  merge. */
    public static List<List<Integer>> mergedAreaIndexes(List<Rectangle> areas) {
        int[] parents = new int[areas.size()];
        for (int index = 0; index < parents.length; index++)
            parents[index] = index;
        Integer[] indexesByLeft = new Integer[areas.size()];
        for (int index = 0; index < indexesByLeft.length; index++)
            indexesByLeft[index] = index;
        Arrays.sort(indexesByLeft, Comparator.comparingInt(index -> areas.get(index).x()));
        for (int i = 0; i < indexesByLeft.length; i++) {
            Rectangle area = areas.get(indexesByLeft[i]);
            for (int j = i + 1; j < indexesByLeft.length; j++) {
                Rectangle otherArea = areas.get(indexesByLeft[j]);
                if (otherArea.x() >= area.x() + area.width())
                    break;
                if (otherArea.y() < area.y() + area.height() &&
                    area.y() < otherArea.y() + otherArea.height())
                    parents[root(parents, indexesByLeft[i])] = root(parents, indexesByLeft[j]);
            }
        }
        Map<Integer, List<Integer>> indexesByRoot = new LinkedHashMap<>();
        for (int index = 0; index < parents.length; index++)
            indexesByRoot.computeIfAbsent(root(parents, index), groupRoot -> new ArrayList<>())
                         .add(index);
        return List.copyOf(indexesByRoot.values());
    }

    private static int root(int[] parents, int index) {
        while (parents[index] != index)
            index = parents[index] = parents[parents[index]];
        return index;
    }

    public static Rectangle union(Collection<Rectangle> rectangles) {
        int left = Integer.MAX_VALUE, top = Integer.MAX_VALUE;
        int right = Integer.MIN_VALUE, bottom = Integer.MIN_VALUE;
        for (Rectangle rectangle : rectangles) {
            left = Math.min(left, rectangle.x);
            top = Math.min(top, rectangle.y);
            right = Math.max(right, rectangle.x + rectangle.width);
            bottom = Math.max(bottom, rectangle.y + rectangle.height);
        }
        return new Rectangle(left, top, right - left, bottom - top);
    }

    public double overlapRatio(Rectangle other) {
        Rectangle intersection = intersection(other);
        if (intersection.isEmpty())
            return 0;
        long largerArea = Math.max(area(), other.area());
        if (largerArea == 0)
            return 0;
        return (double) intersection.area() / largerArea;
    }

    public boolean sharesEdgeWith(Rectangle other) {
        // Check for shared top/bottom edge.
        if ((this.y == other.y + other.height) || (this.y + this.height == other.y)) {
            if ((this.x < other.x + other.width) && (other.x < this.x + this.width)) {
                return true;
            }
        }
        // Check for shared left/right edge.
        if ((this.x == other.x + other.width) || (this.x + this.width == other.x)) {
            if ((this.y < other.y + other.height) && (other.y < this.y + this.height)) {
                return true;
            }
        }
        // Check if the right edges align.
        if (this.x + this.width == other.x + other.width) {
            if ((this.y < other.y + other.height) && (other.y < this.y + this.height)) {
                return true;
            }
        }
        // Check if the bottom edges align.
        if (this.y + this.height == other.y + other.height) {
            if ((this.x < other.x + other.width) && (other.x < this.x + this.width)) {
                return true;
            }
        }
        return false;
    }

}
