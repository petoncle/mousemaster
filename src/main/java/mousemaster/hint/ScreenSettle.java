package mousemaster.hint;

import mousemaster.platform.DesktopCapture;

import java.time.Duration;
import java.time.Instant;

public final class ScreenSettle {

    private Instant startTime;
    private final Duration minDuration;
    private DesktopCapture firstCapture;
    private Instant lastCaptureTime;
    private WaitCapture runningCapture;
    private DesktopCapture lastCapture;
    private boolean changed;
    private int unchangedCaptureCount;
    private Instant stillTime;
    private Instant lastChangeTime;
    private boolean changedAfterStill;

    public ScreenSettle(DesktopCapture firstCapture, Instant startTime, Duration minDuration) {
        this.firstCapture = firstCapture;
        lastCapture = firstCapture;
        this.startTime = startTime;
        this.minDuration = minDuration;
    }

    boolean watching(Instant now) {
        return changed || now.isBefore(startTime.plus(StillScreenWait.maxWaitDuration));
    }

    boolean captureDue(Instant now) {
        return runningCapture == null && watching(now) &&
               (lastCaptureTime == null ||
                !now.isBefore(lastCaptureTime.plus(StillScreenWait.captureInterval)));
    }

    /** True if capture started after the start of this settle and after its last capture. */
    boolean canUse(WaitCapture capture) {
        return !capture.startTime().isBefore(startTime) &&
               (lastCaptureTime == null || capture.startTime().isAfter(lastCaptureTime));
    }

    void restart(Instant now) {
        startTime = now;
    }

    void setRunningCapture(WaitCapture capture) {
        runningCapture = capture;
    }

    public void addDoneCapture() {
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
            lastChangeTime = time;
            return;
        }
        if (firstCapture == null)
            firstCapture = capture;
        else if (!changed) {
            changed = StillScreenWait.anyChunkChanged(firstCapture, capture);
            if (changed)
                lastChangeTime = time;
        }
        else if (StillScreenWait.anyChunkChanged(lastCapture, capture)) {
            changedAfterStill |= unchangedCaptureCount >= StillScreenWait.stillCaptureCount;
            unchangedCaptureCount = 0;
            lastChangeTime = time;
        }
        else if (++unchangedCaptureCount >= StillScreenWait.stillCaptureCount &&
                 !time.isBefore(startTime.plus(minDuration)) && stillTime == null)
            stillTime = time;
        lastCapture = capture;
    }

    public boolean changed() {
        return changed;
    }

    /** Null until the area is still after its change. */
    public Instant stillTime() {
        return stillTime;
    }

    public Instant lastChangeTime() {
        return lastChangeTime;
    }

    /** The area changed again after it was still. */
    public boolean changedAfterStill() {
        return changedAfterStill;
    }

}
