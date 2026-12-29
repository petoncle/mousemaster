package mousemaster.keyboard;

import mousemaster.Clock;

import java.time.Instant;
import java.util.function.Supplier;

/** While a key event runs, the time is the time of the key event. */
public class KeyEventClock implements Clock {

    private final Clock clock;
    private Instant keyEventTime;

    public KeyEventClock(Clock clock) {
        this.clock = clock;
    }

    @Override
    public Instant now() {
        return keyEventTime != null ? keyEventTime : clock.now();
    }

    public void runAt(Instant time, Runnable run) {
        getAt(time, () -> {
            run.run();
            return null;
        });
    }

    public <T> T getAt(Instant time, Supplier<T> get) {
        Instant previousKeyEventTime = keyEventTime;
        keyEventTime = time;
        try {
            return get.get();
        }
        finally {
            keyEventTime = previousKeyEventTime;
        }
    }

}
