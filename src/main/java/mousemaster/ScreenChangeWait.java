package mousemaster;

import mousemaster.platform.DesktopCapture;

import java.time.Instant;

class ScreenChangeWait {

    enum State {WAITING, SETTLED, UNCHANGED}

    static final int thumbnailDownscale = 8;

    private final DesktopCapture thumbnailOfScan;
    private Instant waitStartTime;
    private Instant lastCaptureTime;
    private DesktopCapture lastThumbnail;
    private boolean changeFound;
    private boolean moved;
    private int unchangedCaptureCount;
    private boolean settled;

    ScreenChangeWait(DesktopCapture thumbnailOfScan, Instant now) {
        this.thumbnailOfScan = thumbnailOfScan;
        waitStartTime = now;
    }

    /** Another input starts the wait again. A change that the wait found before still counts. A
     *  settled wait does not start again. */
    void restart(Instant now) {
        waitStartTime = now;
        unchangedCaptureCount = 0;
    }

    boolean captureDue(Instant now) {
        return !settled && (lastCaptureTime == null ||
                            !now.isBefore(lastCaptureTime.plus(StillScreenWait.captureInterval)));
    }

    boolean moved() {
        return moved;
    }

    boolean settled() {
        return settled;
    }

    /** SETTLED and UNCHANGED compare with the scan: a menu that opens and closes is no change. */
    State add(DesktopCapture thumbnail, Instant now) {
        lastCaptureTime = now;
        if (thumbnail == null) {
            settled = true;
            return State.SETTLED;
        }
        boolean changedFromScan = thumbnailOfScan == null ||
                                  StillScreenWait.anyChunkChanged(thumbnailOfScan, thumbnail);
        if (!changeFound) {
            changeFound = changedFromScan;
            if (changeFound)
                waitStartTime = now;
        }
        else
            unchangedCaptureCount = StillScreenWait.anyChunkChanged(lastThumbnail, thumbnail) ?
                    0 : unchangedCaptureCount + 1;
        moved |= thumbnailOfScan == null ||
                 StillScreenWait.differ(thumbnailOfScan, thumbnail);
        lastThumbnail = thumbnail;
        if (unchangedCaptureCount < StillScreenWait.stillCaptureCount &&
            now.isBefore(waitStartTime.plus(StillScreenWait.maxWaitDuration)))
            return State.WAITING;
        settled = changedFromScan;
        return changedFromScan ? State.SETTLED : State.UNCHANGED;
    }

}
