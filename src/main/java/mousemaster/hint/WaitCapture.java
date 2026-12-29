package mousemaster.hint;

import mousemaster.platform.DesktopCapture;

import java.time.Instant;
import java.util.concurrent.Future;

/** The main loop, where the keyboard hook runs, does not wait for it. */
public record WaitCapture(Future<DesktopCapture> capture, Instant startTime) {

    public boolean done() {
        return capture.isDone();
    }

    /** Null when the capture failed. */
    public DesktopCapture desktopCapture() {
        return capture.state() == Future.State.SUCCESS ? capture.resultNow() : null;
    }

}
