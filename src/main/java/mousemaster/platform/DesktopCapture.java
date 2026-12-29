package mousemaster.platform;

import mousemaster.qt.ImageChunks;
import mousemaster.screen.Rectangle;

import java.util.List;

/**
 * @param scaledRgb the capture scaled for the detection model, three bytes per pixel
 */
public record DesktopCapture(Rectangle rectangle, byte[] scaledRgb,
                             int scaledWidth, int scaledHeight) {

    public static final int bytesPerPixel = 3;

    /** The pixels of a captured frame, read where the frame is. */
    public interface BgraRows {
        /** Copies the B8G8R8A8 pixels of the rows from fromY until toY, in the columns from x
         *  until x + width, into band, one row after the other. */
        void read(int x, int width, int fromY, int toY, byte[] band);
    }

    /** Averages each source block of the captured rows into one rgb pixel. */
    public static byte[] boxDownscaledRgb(BgraRows rows, Rectangle rectangle,
                                          int scaledWidth, int scaledHeight) {
        byte[] rgb = new byte[scaledWidth * scaledHeight * bytesPerPixel];
        int[] columns = new int[scaledWidth + 1];
        for (int scaledX = 0; scaledX <= scaledWidth; scaledX++)
            columns[scaledX] = scaledX * rectangle.width() / scaledWidth;
        int bandPitch = rectangle.width() * 4;
        int maxBandHeight = (rectangle.height() + scaledHeight - 1) / scaledHeight;
        ImageChunks.overRange(scaledHeight, rectangle.width() * maxBandHeight, (from, to) -> {
            byte[] band = new byte[maxBandHeight * bandPitch];
            for (int scaledY = from; scaledY < to; scaledY++) {
                int fromY = rectangle.y() + scaledY * rectangle.height() / scaledHeight;
                int bandHeight = Math.max(1,
                        rectangle.y() + (scaledY + 1) * rectangle.height() / scaledHeight - fromY);
                rows.read(rectangle.x(), rectangle.width(), fromY, fromY + bandHeight, band);
                for (int scaledX = 0; scaledX < scaledWidth; scaledX++) {
                    int fromX = columns[scaledX];
                    int toX = Math.max(fromX + 1, columns[scaledX + 1]);
                    int red = 0, green = 0, blue = 0;
                    if (bandHeight == 3 && toX - fromX == 3) {
                        // The 3 by 3 block of a scale of 3, its columns unrolled.
                        int sample = fromX * 4;
                        for (int y = 0; y < 3; y++, sample += bandPitch) {
                            blue += (band[sample] & 0xff) + (band[sample + 4] & 0xff)
                                    + (band[sample + 8] & 0xff);
                            green += (band[sample + 1] & 0xff) + (band[sample + 5] & 0xff)
                                     + (band[sample + 9] & 0xff);
                            red += (band[sample + 2] & 0xff) + (band[sample + 6] & 0xff)
                                   + (band[sample + 10] & 0xff);
                        }
                    }
                    else {
                        for (int y = 0; y < bandHeight; y++) {
                            int row = y * bandPitch;
                            for (int x = fromX; x < toX; x++) {
                                int sample = row + x * 4;
                                blue += band[sample] & 0xff;
                                green += band[sample + 1] & 0xff;
                                red += band[sample + 2] & 0xff;
                            }
                        }
                    }
                    // A division by multiplication, exact for any sum under 2^32 / samples.
                    long inverse = (1L << 32) / (bandHeight * (toX - fromX)) + 1;
                    int scaledPixel = (scaledY * scaledWidth + scaledX) * bytesPerPixel;
                    rgb[scaledPixel] = (byte) (red * inverse >>> 32);
                    rgb[scaledPixel + 1] = (byte) (green * inverse >>> 32);
                    rgb[scaledPixel + 2] = (byte) (blue * inverse >>> 32);
                }
            }
        });
        return rgb;
    }

    public DesktopCapture withBlackOutside(List<Rectangle> keptRectangles) {
        if (keptRectangles.stream().anyMatch(keptRectangle -> keptRectangle.contains(rectangle)))
            return this;
        byte[] keptRgb = new byte[scaledRgb.length];
        for (Rectangle keptRectangle : keptRectangles) {
            Rectangle keptRectangleInCapture = keptRectangle.intersection(rectangle);
            if (keptRectangleInCapture.isEmpty())
                continue;
            int fromX = (keptRectangleInCapture.x() - rectangle.x()) * scaledWidth /
                        rectangle.width();
            int toX = Math.ceilDiv((keptRectangleInCapture.x() + keptRectangleInCapture.width() -
                                    rectangle.x()) * scaledWidth, rectangle.width());
            int fromY = (keptRectangleInCapture.y() - rectangle.y()) * scaledHeight /
                        rectangle.height();
            int toY = Math.ceilDiv((keptRectangleInCapture.y() + keptRectangleInCapture.height() -
                                    rectangle.y()) * scaledHeight, rectangle.height());
            for (int y = fromY; y < toY; y++) {
                int rowStart = (y * scaledWidth + fromX) * bytesPerPixel;
                System.arraycopy(scaledRgb, rowStart, keptRgb, rowStart,
                        (toX - fromX) * bytesPerPixel);
            }
        }
        return new DesktopCapture(rectangle, keptRgb, scaledWidth, scaledHeight);
    }

    /** The rectangle on the desktop of the area of the scaled pixels. */
    public Rectangle desktopRectangle(double left, double top, double right, double bottom) {
        double xRatio = (double) rectangle.width() / scaledWidth;
        double yRatio = (double) rectangle.height() / scaledHeight;
        int x = (int) Math.floor(rectangle.x() + left * xRatio);
        int y = (int) Math.floor(rectangle.y() + top * yRatio);
        return new Rectangle(x, y, (int) Math.ceil(rectangle.x() + right * xRatio) - x,
                (int) Math.ceil(rectangle.y() + bottom * yRatio) - y);
    }

}
