package mousemaster.screen;

import java.util.List;

/** The rectangle of a screen in points, with its scale and its size in pixels. */
public record LogicalRectangle(Rectangle rectangle, double scale, int pixelWidth,
                               int pixelHeight) {

    /**
     * The rectangle of each {@link Screen}. The first screen starts at its position times its
     * scale. Each other screen is beside the nearest screen that already has its pixel rectangle.
     */
    public static List<Rectangle> pixelRectangles(List<LogicalRectangle> logicalRectangles) {
        LogicalRectangle firstLogicalRectangle = logicalRectangles.getFirst();
        Rectangle[] pixelRectangles = new Rectangle[logicalRectangles.size()];
        pixelRectangles[0] = new Rectangle(
                (int) Math.round(firstLogicalRectangle.rectangle.x() * firstLogicalRectangle.scale),
                (int) Math.round(firstLogicalRectangle.rectangle.y() * firstLogicalRectangle.scale),
                firstLogicalRectangle.pixelWidth, firstLogicalRectangle.pixelHeight);
        for (int arrangedCount = 1; arrangedCount < logicalRectangles.size(); arrangedCount++) {
            int nearestIndex = 0;
            int nearestArrangedIndex = 0;
            int nearestDistance = Integer.MAX_VALUE;
            for (int index = 0; index < logicalRectangles.size(); index++) {
                if (pixelRectangles[index] != null)
                    continue;
                for (int arrangedIndex = 0; arrangedIndex < logicalRectangles.size();
                     arrangedIndex++) {
                    if (pixelRectangles[arrangedIndex] == null)
                        continue;
                    int distance = distance(logicalRectangles.get(index).rectangle,
                            logicalRectangles.get(arrangedIndex).rectangle);
                    if (distance < nearestDistance) {
                        nearestDistance = distance;
                        nearestIndex = index;
                        nearestArrangedIndex = arrangedIndex;
                    }
                }
            }
            LogicalRectangle logicalRectangle = logicalRectangles.get(nearestIndex);
            LogicalRectangle arrangedLogicalRectangle = logicalRectangles.get(nearestArrangedIndex);
            Rectangle rectangle = logicalRectangle.rectangle;
            Rectangle arrangedRectangle = arrangedLogicalRectangle.rectangle;
            Rectangle arrangedPixelRectangle = pixelRectangles[nearestArrangedIndex];
            pixelRectangles[nearestIndex] = new Rectangle(
                    pixelStart(rectangle.x(), rectangle.width(), logicalRectangle.scale,
                            logicalRectangle.pixelWidth, arrangedRectangle.x(),
                            arrangedRectangle.width(), arrangedPixelRectangle.x(),
                            arrangedPixelRectangle.width(), arrangedLogicalRectangle.scale),
                    pixelStart(rectangle.y(), rectangle.height(), logicalRectangle.scale,
                            logicalRectangle.pixelHeight, arrangedRectangle.y(),
                            arrangedRectangle.height(), arrangedPixelRectangle.y(),
                            arrangedPixelRectangle.height(), arrangedLogicalRectangle.scale),
                    logicalRectangle.pixelWidth, logicalRectangle.pixelHeight);
        }
        return List.of(pixelRectangles);
    }

    private static int distance(Rectangle rectangle, Rectangle otherRectangle) {
        return Math.max(
                Math.max(rectangle.x() - otherRectangle.x() - otherRectangle.width(),
                        otherRectangle.x() - rectangle.x() - rectangle.width()),
                Math.max(rectangle.y() - otherRectangle.y() - otherRectangle.height(),
                        otherRectangle.y() - rectangle.y() - rectangle.height()));
    }

    private static int pixelStart(int start, int size, double scale, int pixelSize,
                                  int arrangedStart, int arrangedSize, int arrangedPixelStart,
                                  int arrangedPixelSize, double arrangedScale) {
        if (start >= arrangedStart + arrangedSize)
            return arrangedPixelStart + arrangedPixelSize;
        if (start + size <= arrangedStart)
            return arrangedPixelStart - pixelSize;
        int sharedStart = Math.max(start, arrangedStart);
        return arrangedPixelStart +
               (int) Math.round((sharedStart - arrangedStart) * arrangedScale) -
               (int) Math.round((sharedStart - start) * scale);
    }

}
