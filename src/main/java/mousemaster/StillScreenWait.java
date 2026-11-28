package mousemaster;

import mousemaster.platform.DesktopCapture;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;

class StillScreenWait {

    enum State {WAITING, MOVED, UNCHANGED}

    private static final Duration captureInterval = Duration.ofMillis(40);
    private static final Duration maxWaitDuration = Duration.ofMillis(500);
    private static final double bandAreaHeightPercent = 0.125;
    private static final int minBandHeightPixelCount = 32;
    private static final int bytesPerPixel = 3;
    private static final int chunkCountInRow = 10;
    private static final double minChangedChunkPercent = 0.25;
    private static final int stillCaptureCount = 2;

    private DesktopCapture bandBeforeWheelEvent;
    private Instant waitStartTime;
    private Instant lastCaptureTime;
    private DesktopCapture lastBand;
    private boolean moved;
    private int unchangedCaptureCount;

    StillScreenWait(DesktopCapture bandBeforeWheelEvent, Instant now) {
        this.bandBeforeWheelEvent = bandBeforeWheelEvent;
        waitStartTime = now;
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
    }

    boolean captureDue(Instant now) {
        return lastCaptureTime == null ||
               !now.isBefore(lastCaptureTime.plus(captureInterval));
    }

    State add(DesktopCapture band, Instant now) {
        lastCaptureTime = now;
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
        if (now.isBefore(waitStartTime.plus(maxWaitDuration)))
            return State.WAITING;
        return moved ? State.MOVED : State.UNCHANGED;
    }

    static boolean differ(DesktopCapture capture, DesktopCapture otherCapture) {
        if (otherCapture.scaledWidth() != capture.scaledWidth() ||
            otherCapture.scaledHeight() != capture.scaledHeight())
            return true;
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
        return changedChunkCount > 0 &&
               changedChunkCount >= minChangedChunkPercent * comparedChunkCount;
    }

    private static boolean oneColor(byte[] rgb, int from, int to) {
        for (int index = from + bytesPerPixel; index < to; index++)
            if (rgb[index] != rgb[index - bytesPerPixel])
                return false;
        return true;
    }

}
