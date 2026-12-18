package mousemaster;

import mousemaster.platform.DesktopCapture;

import java.time.Instant;

final class ScreenSettle {

    private Instant startTime;
    private DesktopCapture firstCapture;
    private Instant lastCaptureTime;
    private WaitCapture runningCapture;
    private DesktopCapture lastCapture;
    private boolean changed;
    private int unchangedCaptureCount;
    private Instant stillTime;

    ScreenSettle(DesktopCapture firstCapture, Instant startTime) {
        this.firstCapture = firstCapture;
        lastCapture = firstCapture;
        this.startTime = startTime;
    }

    /** Each capture makes our windows flicker on Windows: they stop when the settle can end. */
    boolean captureDue(Instant now) {
        return runningCapture == null && stillTime == null &&
               (changed || now.isBefore(startTime.plus(StillScreenWait.maxWaitDuration))) &&
               (lastCaptureTime == null ||
                !now.isBefore(lastCaptureTime.plus(StillScreenWait.captureInterval)));
    }

    void restart(Instant now) {
        startTime = now;
    }

    void setRunningCapture(WaitCapture capture) {
        runningCapture = capture;
    }

    void addDoneCapture() {
        if (runningCapture == null || !runningCapture.done())
            return;
        WaitCapture doneCapture = runningCapture;
        runningCapture = null;
        lastCaptureTime = doneCapture.startTime();
        add(doneCapture.desktopCapture(), doneCapture.startTime());
    }

    void add(DesktopCapture capture, Instant time) {
        if (capture == null) {
            changed = true;
            unchangedCaptureCount = 0;
            return;
        }
        if (firstCapture == null)
            firstCapture = capture;
        else if (!changed)
            changed = StillScreenWait.anyChunkChanged(firstCapture, capture);
        else if (StillScreenWait.anyChunkChanged(lastCapture, capture))
            unchangedCaptureCount = 0;
        else if (++unchangedCaptureCount == StillScreenWait.stillCaptureCount)
            stillTime = time;
        lastCapture = capture;
    }

    boolean changed() {
        return changed;
    }

    /** Null until the area is still after its change. */
    Instant stillTime() {
        return stillTime;
    }

}
