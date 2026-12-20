package mousemaster;

import java.time.Instant;

/** A wall clock correction must not change how long a key looks held. */
public class MonotonicClock implements Clock {

    private final Instant base = Instant.now();
    private final long baseNanos = System.nanoTime();

    @Override
    public Instant now() {
        return base.plusMillis((System.nanoTime() - baseNanos) / 1_000_000);
    }

}
