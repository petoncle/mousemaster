package mousemaster.platform.linux;

import java.time.Duration;

record LinuxKeyRepeat(Duration delay, Duration interval) {

    /** The defaults of X11. */
    static final LinuxKeyRepeat defaultKeyRepeat =
            new LinuxKeyRepeat(Duration.ofMillis(660), Duration.ofMillis(40));

}
