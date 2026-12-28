package mousemaster.platform.linux;

import java.time.Duration;

interface LinuxClipboard {

    Duration readTimeout = Duration.ofMillis(500);

    /** Goes up when another app copies, not when we copy. */
    long changeCount();

    String text();

    void setText(String text);

}
