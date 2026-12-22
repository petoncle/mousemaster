package mousemaster.platform.macos;

import mousemaster.Mousemaster;

import java.time.Duration;
import java.util.concurrent.locks.LockSupport;

/** An application answers an accessibility request only between its other work: the main loop
 *  must not wait for it. */
class MacosFocusedWindowReader {

    private static final Duration idleDuration = Duration.ofSeconds(1);

    private final Thread thread = new Thread(this::run, "focused-window-reader");
    private volatile int latestProcessId;
    private volatile long latestRequestTime = System.nanoTime() - idleDuration.toNanos();
    private volatile MacosFocusedWindow latestFocusedWindow;

    MacosFocusedWindowReader() {
        thread.setDaemon(true);
        thread.start();
    }

    MacosFocusedWindow requestFocusedWindow() {
        long now = System.nanoTime();
        boolean idle = now - latestRequestTime >= idleDuration.toNanos();
        latestProcessId = MacosAccessibility.frontmostProcessId();
        latestRequestTime = now;
        if (idle) {
            latestFocusedWindow = MacosAccessibility.readFocusedWindow(latestProcessId);
            LockSupport.unpark(thread);
        }
        return latestFocusedWindow;
    }

    private void run() {
        while (true) {
            if (System.nanoTime() - latestRequestTime >= idleDuration.toNanos()) {
                LockSupport.park(this);
                continue;
            }
            latestFocusedWindow = MacosAccessibility.readFocusedWindow(latestProcessId);
            LockSupport.parkNanos(this, (long) (Mousemaster.FRAME_INTERVAL * 1e9));
        }
    }

}
