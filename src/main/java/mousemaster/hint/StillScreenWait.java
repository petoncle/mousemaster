package mousemaster.hint;

import mousemaster.platform.DesktopCapture;
import mousemaster.screen.Offset;
import mousemaster.screen.Rectangle;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static mousemaster.platform.DesktopCapture.bytesPerPixel;

public class StillScreenWait {

    enum State {WAITING, MOVED, UNCHANGED}

    public static final Duration captureInterval = Duration.ofMillis(40);
    public static final Duration maxWaitDuration = Duration.ofMillis(500);
    private static final double bandAreaHeightPercent = 0.125;
    private static final int minBandHeightPixelCount = 32;
    private static final int chunkCountInRow = 10;
    private static final double minChangedChunkPercent = 0.25;
    private static final double minBestOffsetChunkPercent = 0.25;
    static final int stillCaptureCount = 2;
    private static final long fnvOffsetBasis = 1469598103934665603L;
    private static final long fnvPrime = 1099511628211L;

    private final Duration maxWaitDurationBeforeMove;
    private DesktopCapture bandBeforeWheelEvent;
    private Instant waitStartTime;
    private Instant lastCaptureTime;
    private WaitCapture runningCapture;
    private boolean runningCaptureBeforeWheelEvent;
    private DesktopCapture lastBand;
    private boolean moved;
    private int unchangedCaptureCount;

    StillScreenWait(DesktopCapture bandBeforeWheelEvent, Instant now,
                    Duration maxWaitDurationBeforeMove) {
        this.bandBeforeWheelEvent = bandBeforeWheelEvent;
        waitStartTime = now;
        this.maxWaitDurationBeforeMove = maxWaitDurationBeforeMove;
    }

    static Rectangle bandRectangle(Rectangle area) {
        int height = Math.min(area.height(), Math.max(minBandHeightPixelCount,
                (int) (area.height() * bandAreaHeightPercent)));
        return new Rectangle(area.x(), area.y() + (area.height() - height) / 2, area.width(),
                height);
    }

    void restart(Instant now) {
        if (lastBand != null)
            bandBeforeWheelEvent = lastBand;
        waitStartTime = now;
        moved = false;
        unchangedCaptureCount = 0;
        runningCaptureBeforeWheelEvent = runningCapture != null;
    }

    boolean captureDue(Instant now) {
        return runningCapture == null &&
               (lastCaptureTime == null ||
                !now.isBefore(lastCaptureTime.plus(captureInterval)));
    }

    void setRunningCapture(WaitCapture capture) {
        runningCapture = capture;
    }

    State addDoneCapture() {
        if (runningCapture == null || !runningCapture.done())
            return State.WAITING;
        WaitCapture doneCapture = runningCapture;
        runningCapture = null;
        if (runningCaptureBeforeWheelEvent) {
            runningCaptureBeforeWheelEvent = false;
            lastCaptureTime = doneCapture.startTime();
            if (doneCapture.desktopCapture() != null)
                bandBeforeWheelEvent = lastBand = doneCapture.desktopCapture();
            return State.WAITING;
        }
        return add(doneCapture.desktopCapture(), doneCapture.startTime());
    }

    State add(DesktopCapture band, Instant now) {
        lastCaptureTime = now;
        if (band == null)
            return State.MOVED;
        if (!moved) {
            moved = bandBeforeWheelEvent == null || differ(bandBeforeWheelEvent, band);
            if (moved)
                waitStartTime = now;
        }
        else
            unchangedCaptureCount = differ(lastBand, band) ? 0 : unchangedCaptureCount + 1;
        lastBand = band;
        if (unchangedCaptureCount == stillCaptureCount)
            return State.MOVED;
        if (now.isBefore(waitStartTime.plus(moved ? maxWaitDuration : maxWaitDurationBeforeMove)))
            return State.WAITING;
        return moved ? State.MOVED : State.UNCHANGED;
    }

    /** A quarter or more of the chunks changed. */
    static boolean differ(DesktopCapture capture, DesktopCapture otherCapture) {
        ChunkComparison comparison = chunkComparison(capture, otherCapture);
        return comparison == null || comparison.changedChunkCount() > 0 &&
               comparison.changedChunkCount() >=
               minChangedChunkPercent * comparison.comparedChunkCount();
    }

    static boolean anyChunkChanged(DesktopCapture capture, DesktopCapture otherCapture) {
        ChunkComparison comparison = chunkComparison(capture, otherCapture);
        return comparison == null || comparison.changedChunkCount() > 0;
    }

    private record ChunkComparison(int comparedChunkCount, int changedChunkCount) {
    }

    /** Null when the captures differ in size. */
    private static ChunkComparison chunkComparison(DesktopCapture capture,
                                                   DesktopCapture otherCapture) {
        if (otherCapture.scaledWidth() != capture.scaledWidth() ||
            otherCapture.scaledHeight() != capture.scaledHeight())
            return null;
        byte[] rgb = capture.scaledRgb();
        byte[] otherRgb = otherCapture.scaledRgb();
        int width = capture.scaledWidth();
        int chunkWidth = Math.ceilDiv(width, chunkCountInRow);
        int comparedChunkCount = 0;
        int changedChunkCount = 0;
        for (int y = 0; y < capture.scaledHeight(); y++)
            for (int chunkX = 0; chunkX < width; chunkX += chunkWidth) {
                int from = (y * width + chunkX) * bytesPerPixel;
                int to = (y * width + Math.min(width, chunkX + chunkWidth)) * bytesPerPixel;
                if (oneColor(rgb, from, to) && oneColor(otherRgb, from, to))
                    continue;
                comparedChunkCount++;
                if (!Arrays.equals(rgb, from, to, otherRgb, from, to))
                    changedChunkCount++;
            }
        return new ChunkComparison(comparedChunkCount, changedChunkCount);
    }

    private static boolean oneColor(byte[] rgb, int from, int to) {
        for (int index = from + bytesPerPixel; index < to; index++)
            if (rgb[index] != rgb[index - bytesPerPixel])
                return false;
        return true;
    }

    static Offset offset(DesktopCapture before, DesktopCapture after, boolean horizontal) {
        int rowCount = horizontal ? after.scaledWidth() : after.scaledHeight();
        int rowLength = horizontal ? after.scaledHeight() : after.scaledWidth();
        int chunkLength = Math.ceilDiv(rowLength, chunkCountInRow);
        long[][] beforeHashes = chunkHashes(before, horizontal, chunkLength);
        long[][] afterHashes = chunkHashes(after, horizontal, chunkLength);
        boolean[][] afterChunkIsOneColor = detectOneColorChunks(after, horizontal, chunkLength);
        List<Map<Long, List<Integer>>> rowIndexesByHashOfEachChunk = new ArrayList<>();
        for (int chunkIndex = 0; chunkIndex < beforeHashes[0].length; chunkIndex++) {
            Map<Long, List<Integer>> rowIndexesByHash = new HashMap<>();
            for (int rowIndex = 0; rowIndex < rowCount; rowIndex++)
                rowIndexesByHash.computeIfAbsent(beforeHashes[rowIndex][chunkIndex],
                        hash -> new ArrayList<>()).add(rowIndex);
            rowIndexesByHashOfEachChunk.add(rowIndexesByHash);
        }
        Map<Integer, Double> voteByRowOffset = new HashMap<>();
        for (int rowIndex = 0; rowIndex < rowCount; rowIndex++)
            for (int chunkIndex = 0; chunkIndex < afterHashes[rowIndex].length; chunkIndex++) {
                if (!chunkMoved(beforeHashes, afterHashes, afterChunkIsOneColor, rowIndex,
                        chunkIndex))
                    continue;
                List<Integer> beforeRowIndexes = rowIndexesByHashOfEachChunk.get(chunkIndex)
                        .getOrDefault(afterHashes[rowIndex][chunkIndex], List.of());
                for (int beforeRowIndex : beforeRowIndexes)
                    voteByRowOffset.merge(rowIndex - beforeRowIndex, 1d / beforeRowIndexes.size(),
                            Double::sum);
            }
        Integer bestRowOffset = null;
        for (Map.Entry<Integer, Double> entry : voteByRowOffset.entrySet())
            if (bestRowOffset == null || entry.getValue() > voteByRowOffset.get(bestRowOffset))
                bestRowOffset = entry.getKey();
        if (bestRowOffset == null)
            return null;
        int inCaptureChunkCount = 0;
        int bestOffsetChunkCount = 0;
        for (int rowIndex = 0; rowIndex < rowCount; rowIndex++) {
            int beforeRowIndex = rowIndex - bestRowOffset;
            if (beforeRowIndex < 0 || beforeRowIndex >= rowCount)
                continue;
            for (int chunkIndex = 0; chunkIndex < afterHashes[rowIndex].length; chunkIndex++) {
                if (!chunkMoved(beforeHashes, afterHashes, afterChunkIsOneColor, rowIndex,
                        chunkIndex))
                    continue;
                inCaptureChunkCount++;
                if (afterHashes[rowIndex][chunkIndex] == beforeHashes[beforeRowIndex][chunkIndex])
                    bestOffsetChunkCount++;
            }
        }
        if (bestOffsetChunkCount < minBestOffsetChunkPercent * inCaptureChunkCount)
            return null;
        return horizontal ? new Offset(bestRowOffset, 0) : new Offset(0, bestRowOffset);
    }

    private static boolean chunkMoved(long[][] beforeHashes, long[][] afterHashes,
                                     boolean[][] afterChunkIsOneColor, int rowIndex,
                                     int chunkIndex) {
        return !afterChunkIsOneColor[rowIndex][chunkIndex] &&
               afterHashes[rowIndex][chunkIndex] != beforeHashes[rowIndex][chunkIndex];
    }

    private static long[][] chunkHashes(DesktopCapture capture, boolean horizontal,
                                       int chunkLength) {
        int rowCount = horizontal ? capture.scaledWidth() : capture.scaledHeight();
        int rowLength = horizontal ? capture.scaledHeight() : capture.scaledWidth();
        long[][] hashes = new long[rowCount][Math.ceilDiv(rowLength, chunkLength)];
        for (int rowIndex = 0; rowIndex < rowCount; rowIndex++)
            for (int chunkIndex = 0; chunkIndex < hashes[rowIndex].length; chunkIndex++) {
                long hash = fnvOffsetBasis;
                for (int indexInRow = chunkIndex * chunkLength;
                     indexInRow < Math.min(rowLength, (chunkIndex + 1) * chunkLength); indexInRow++)
                    hash = (hash ^ pixel(capture, horizontal, rowIndex, indexInRow)) * fnvPrime;
                hashes[rowIndex][chunkIndex] = hash;
            }
        return hashes;
    }

    private static boolean[][] detectOneColorChunks(DesktopCapture capture, boolean horizontal,
                                                   int chunkLength) {
        int rowCount = horizontal ? capture.scaledWidth() : capture.scaledHeight();
        int rowLength = horizontal ? capture.scaledHeight() : capture.scaledWidth();
        boolean[][] chunkIsOneColor =
                new boolean[rowCount][Math.ceilDiv(rowLength, chunkLength)];
        for (int rowIndex = 0; rowIndex < rowCount; rowIndex++)
            for (int chunkIndex = 0; chunkIndex < chunkIsOneColor[rowIndex].length; chunkIndex++) {
                int firstColor = pixel(capture, horizontal, rowIndex, chunkIndex * chunkLength);
                chunkIsOneColor[rowIndex][chunkIndex] = true;
                for (int indexInRow = chunkIndex * chunkLength + 1;
                     indexInRow < Math.min(rowLength, (chunkIndex + 1) * chunkLength); indexInRow++)
                    if (pixel(capture, horizontal, rowIndex, indexInRow) != firstColor) {
                        chunkIsOneColor[rowIndex][chunkIndex] = false;
                        break;
                    }
            }
        return chunkIsOneColor;
    }

    private static int pixel(DesktopCapture capture, boolean horizontal, int rowIndex,
                             int indexInRow) {
        int x = horizontal ? rowIndex : indexInRow;
        int y = horizontal ? indexInRow : rowIndex;
        int index = (y * capture.scaledWidth() + x) * bytesPerPixel;
        byte[] rgb = capture.scaledRgb();
        return (rgb[index] & 0xFF) << 16 | (rgb[index + 1] & 0xFF) << 8 | rgb[index + 2] & 0xFF;
    }

}
