package mousemaster;

import mousemaster.platform.NativeImageHeap;

import java.time.Duration;
import java.time.Instant;

/** Keeps the Java heap small while no key and no mouse move comes. The full collection stops every
 *  thread, which would delay a key or a frame of an animation. */
class HeapShrinker implements MousePositionListener {

    private static final Duration idleDelay = Duration.ofSeconds(10);
    /** Below this growth since the last full collection, a pause does not start another. */
    private static final long minHeapGrowthByteCount = 16 * 1024 * 1024;
    /** While idle, a small collection starts each time the new objects reach this. */
    private static final long idleMaxNewByteCount = 16 * 1024 * 1024;

    private final Clock clock;
    private Instant lastInputTime;
    private boolean idle;
    private long shrunkHeapByteCount;

    HeapShrinker(Clock clock) {
        this.clock = clock;
        lastInputTime = clock.now();
    }

    @Override
    public void mouseMoved(int x, int y) {
        inputReceived();
    }

    /** Before the input makes new objects. */
    void inputReceived() {
        lastInputTime = clock.now();
        if (!idle)
            return;
        idle = false;
        NativeImageHeap.setMaxNewSize(0);
    }

    void update(boolean animating) {
        if (!NativeImageHeap.inNativeImage || idle || animating ||
            clock.now().isBefore(lastInputTime.plus(idleDelay)))
            return;
        idle = true;
        if (usedHeapByteCount() - shrunkHeapByteCount >= minHeapGrowthByteCount) {
            NativeImageHeap.shrink();
            shrunkHeapByteCount = usedHeapByteCount();
        }
        NativeImageHeap.setMaxNewSize(idleMaxNewByteCount);
    }

    private static long usedHeapByteCount() {
        return Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
    }

}
