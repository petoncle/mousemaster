package mousemaster.hint;

import mousemaster.platform.DesktopCapture;

import java.time.Instant;

class ScreenChangeWait {

    enum State {WAITING, SETTLED, UNCHANGED}

    static final int thumbnailDownscale = 8;

    private final DesktopCapture thumbnailOfScan;
    private Instant waitStartTime;
    private Instant lastCaptureTime;
    private WaitCapture runningCapture;
    private DesktopCapture lastThumbnail;
    private boolean changeFound;
    private boolean moved;
    private int unchangedCaptureCount;
    private boolean settled;
    private Instant stillTime;

    ScreenChangeWait(DesktopCapture thumbnailOfScan, Instant now) {
        this.thumbnailOfScan = thumbnailOfScan;
        waitStartTime = now;
    }

    /** A capture that started before the input does not count. */
    void restart(Instant now) {
        waitStartTime = now;
        unchangedCaptureCount = 0;
        runningCapture = null;
    }

    boolean captureDue(Instant now) {
        return !settled && runningCapture == null &&
               (lastCaptureTime == null ||
                !now.isBefore(lastCaptureTime.plus(StillScreenWait.captureInterval)));
    }

    void setRunningCapture(WaitCapture capture) {
        runningCapture = capture;
    }

    State addDoneCapture() {
        if (runningCapture == null || !runningCapture.done())
            return State.WAITING;
        WaitCapture doneCapture = runningCapture;
        runningCapture = null;
        return add(doneCapture.desktopCapture(), doneCapture.startTime());
    }

    boolean moved() {
        return moved;
    }

    boolean settled() {
        return settled;
    }

    /** The start of the capture that found the area still, null until then. */
    Instant stillTime() {
        return stillTime;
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
        if (unchangedCaptureCount >= StillScreenWait.stillCaptureCount)
            stillTime = now;
        else if (now.isBefore(waitStartTime.plus(StillScreenWait.maxWaitDuration)))
            return State.WAITING;
        settled = changedFromScan;
        return changedFromScan ? State.SETTLED : State.UNCHANGED;
    }

}
