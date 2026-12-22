package mousemaster;

import mousemaster.platform.DesktopCapture;

import java.time.Instant;
import java.util.concurrent.Future;

/** The main loop, where the keyboard hook runs, does not wait for it. */
record WaitCapture(Future<DesktopCapture> capture, Instant startTime) {

    boolean done() {
        return capture.isDone();
    }

    /** Null when the capture failed. */
    DesktopCapture desktopCapture() {
        return capture.state() == Future.State.SUCCESS ? capture.resultNow() : null;
    }

}
