package mousemaster.vision;

import java.util.stream.IntStream;

import static mousemaster.platform.DesktopCapture.bytesPerPixel;

/**
 * Content against background: a channel far enough from the median of a window around it,
 * that median kept as the window slides after Huang, Yang and Tang. Per channel, so a
 * colour that keeps the brightness still reads as content.
 */
public class InkDetector {

    private static final int channelLevels = 64;
    /** Measured as the median run of ink: 2 on all ten screens tried. */
    public static final int strokeWidth = 2;
    /** Wider than a stroke, so a stroke stays a minority of its own window. */
    private static final int backgroundRadius = 3 * strokeWidth;
    /** Levels of 255 from the background. Empirical; Otsu chose 82 here, which
     *  drops grey text on white, and a dark theme draws its outlines 39 apart. */
    public static final int inkThreshold = 36;
    private static final int horizontalDilation = strokeWidth;
    private static final int verticalDilation = strokeWidth / 2;
    /** Rows of the window the median is taken over, a stroke apart: any further and a
     *  stroke could fall between two of them and leave the background it sits on. */
    private static final int backgroundStep = strokeWidth;
    /** Rows sharing one background, a stroke apart for the same reason. */
    private static final int backgroundRows = strokeWidth;

    public static long[] ink(byte[] rgb, int width, int height) {
        int words = Dilation.words(width);
        long[] ink = new long[words * height];
        int bandCount = (height + backgroundRows - 1) / backgroundRows;
        byte[] backgrounds = new byte[bandCount * width * bytesPerPixel];
        long[] slideChanges = slideChanges(rgb, width, height);
        IntStream.range(0, bandCount).parallel().forEach(band -> {
            int y = band * backgroundRows;
            int top = Math.max(0, y - backgroundRadius);
            int bottom = Math.min(height - 1, y + backgroundRadius);
            Background[] backgroundByChannel =
                    {new Background(), new Background(), new Background()};
            long[] windowSlideChanges = new long[words];
            for (int windowY = top; windowY <= bottom; windowY += backgroundStep)
                for (int word = 0; word < words; word++)
                    windowSlideChanges[word] |=
                            slideChanges[windowY / backgroundStep * words + word];
            for (int x = 0; x <= Math.min(width - 1, backgroundRadius); x++)
                for (int windowY = top; windowY <= bottom; windowY += backgroundStep)
                    count(backgroundByChannel, rgb, (windowY * width + x) * bytesPerPixel, 1);
            for (int x = 0; x < width; x++) {
                for (int channel = 0; channel < bytesPerPixel; channel++) {
                    int median = backgroundByChannel[channel].median();
                    backgrounds[(band * width + x) * bytesPerPixel + channel] = (byte) median;
                    for (int row = y; row < Math.min(height, y + backgroundRows);
                         row++) {
                        if (Math.abs((rgb[(row * width + x) * bytesPerPixel + channel] & 0xff) -
                                     value(median)) > inkThreshold)
                            Dilation.set(ink, words, x, row);
                    }
                }
                int leaving = x - backgroundRadius;
                int entering = x + backgroundRadius + 1;
                if (leaving >= 0 && entering < width) {
                    if (Dilation.isSet(windowSlideChanges, words, x, 0))
                        for (int windowY = top; windowY <= bottom; windowY += backgroundStep)
                            if (Dilation.isSet(slideChanges, words, x,
                                    windowY / backgroundStep))
                                slide(backgroundByChannel, rgb,
                                        (windowY * width + leaving) * bytesPerPixel,
                                        (windowY * width + entering) * bytesPerPixel);
                    continue;
                }
                for (int windowY = top; windowY <= bottom; windowY += backgroundStep) {
                    if (leaving >= 0)
                        count(backgroundByChannel, rgb,
                                (windowY * width + leaving) * bytesPerPixel, -1);
                    if (entering < width)
                        count(backgroundByChannel, rgb,
                                (windowY * width + entering) * bytesPerPixel, 1);
                }
            }
        });
        addBackgroundEdges(backgrounds, bandCount, width, height, ink);
        return ink;
    }

    /** A mask of the rows that the windows take. A bit marks each column where the window, sliding
     *  to the next column, changes a level of the row. Without the bit, the slide keeps the counts
     *  of the row. */
    private static long[] slideChanges(byte[] rgb, int width, int height) {
        int words = Dilation.words(width);
        int windowRowCount = (height + backgroundStep - 1) / backgroundStep;
        long[] slideChanges = new long[windowRowCount * words];
        IntStream.range(0, windowRowCount).parallel().forEach(windowRow -> {
            for (int x = backgroundRadius; x + backgroundRadius + 1 < width; x++) {
                int leavingIndex = (windowRow * backgroundStep * width + x - backgroundRadius) *
                                   bytesPerPixel;
                int enteringIndex = leavingIndex + (2 * backgroundRadius + 1) * bytesPerPixel;
                for (int channel = 0; channel < bytesPerPixel; channel++)
                    if (level(rgb[leavingIndex + channel]) !=
                        level(rgb[enteringIndex + channel])) {
                        Dilation.set(slideChanges, words, x, windowRow);
                        break;
                    }
            }
        });
        return slideChanges;
    }

    /** Moves the window off the leaving pixel and onto the entering pixel of a row, at their
     *  indexes in rgb. */
    private static void slide(Background[] backgroundByChannel, byte[] rgb, int leavingIndex,
                              int enteringIndex) {
        for (int channel = 0; channel < bytesPerPixel; channel++) {
            int leavingLevel = level(rgb[leavingIndex + channel]);
            int enteringLevel = level(rgb[enteringIndex + channel]);
            if (leavingLevel != enteringLevel)
                backgroundByChannel[channel].replace(leavingLevel, enteringLevel);
        }
    }

    private static void count(Background[] backgroundByChannel, byte[] rgb, int pixel,
                              int delta) {
        for (int channel = 0; channel < bytesPerPixel; channel++)
            backgroundByChannel[channel].count(level(rgb[pixel + channel]), delta);
    }

    /** The median of the window, kept as it slides rather than searched for each pixel. */
    private static final class Background {

        private final int[] histogram = new int[channelLevels];
        private int median;
        private int below;
        private int count;

        private void replace(int leavingLevel, int enteringLevel) {
            histogram[leavingLevel]--;
            histogram[enteringLevel]++;
            if (leavingLevel < median)
                below--;
            if (enteringLevel < median)
                below++;
        }

        private void count(int level, int delta) {
            histogram[level] += delta;
            count += delta;
            if (level < median)
                below += delta;
        }

        private int median() {
            while (median > 0 && below * 2 >= count)
                below -= histogram[--median];
            while (median < channelLevels - 1 && (below + histogram[median]) * 2 < count)
                below += histogram[median++];
            return median;
        }
    }

    private static int level(byte channel) {
        return (channel & 0xff) * channelLevels / 256;
    }

    private static int value(int level) {
        return (level * 256 + 128) / channelLevels;
    }

    /** The rows of a band share its background: only its last row can have another
     *  background below it. */
    private static void addBackgroundEdges(byte[] backgrounds, int bandCount, int width,
                                           int height, long[] ink) {
        int step = inkThreshold * channelLevels / 256;
        int words = Dilation.words(width);
        IntStream.range(0, bandCount).parallel().forEach(band -> {
            int bandTop = band * backgroundRows;
            int bandEnd = Math.min(height, bandTop + backgroundRows);
            for (int x = 0; x < width; x++) {
                int backgroundIndex = band * width + x;
                boolean changesRight = x + 1 < width &&
                                       changes(backgrounds, backgroundIndex,
                                               backgroundIndex + 1, step);
                boolean changesBelow = band + 1 < bandCount &&
                                       changes(backgrounds, backgroundIndex,
                                               backgroundIndex + width, step);
                for (int y = bandTop; y < bandEnd; y++)
                    if (changesRight || changesBelow && y == bandEnd - 1)
                        Dilation.set(ink, words, x, y);
            }
        });
    }

    private static boolean changes(byte[] backgrounds, int backgroundIndex,
                                   int neighborBackgroundIndex, int step) {
        for (int channel = 0; channel < bytesPerPixel; channel++)
            if (Math.abs(backgrounds[backgroundIndex * bytesPerPixel + channel] -
                         backgrounds[neighborBackgroundIndex * bytesPerPixel + channel]) > step)
                return true;
        return false;
    }

    public static long[] dilated(long[] ink, int width, int height) {
        return Dilation.dilated(ink, width, height, horizontalDilation, verticalDilation);
    }

    public static long[] downsampledInk(long[] ink, int width, int height,
                                        int downsampleFactor, int downsampledWidth,
                                        int downsampledHeight) {
        int words = Dilation.words(width);
        int downsampledWords = Dilation.words(downsampledWidth);
        long[] downsampled = new long[downsampledWords * downsampledHeight];
        IntStream.range(0, downsampledHeight).parallel().forEach(downsampledY -> {
            int toY = Math.min(height, (downsampledY + 1) * downsampleFactor);
            for (int downsampledX = 0; downsampledX < downsampledWidth; downsampledX++) {
                int toX = Math.min(width, (downsampledX + 1) * downsampleFactor);
                for (int y = downsampledY * downsampleFactor; y < toY; y++) {
                    for (int x = downsampledX * downsampleFactor; x < toX; x++) {
                        if (Dilation.isSet(ink, words, x, y)) {
                            Dilation.set(downsampled, downsampledWords, downsampledX,
                                    downsampledY);
                            y = toY;
                            break;
                        }
                    }
                }
            }
        });
        return downsampled;
    }

}
