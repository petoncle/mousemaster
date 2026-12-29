package mousemaster;

import mousemaster.mouse.MousePositionListener;
import mousemaster.platform.Platform;

import java.time.Duration;
import java.time.Instant;

/** Frees memory after a time without a key, a mouse move or an animation. Not earlier: the full
 *  collection stops every thread, which would delay a key or a frame of an animation. */
public class IdleMemoryReleaser implements MousePositionListener {

    private static final Duration idleDelay = Duration.ofSeconds(10);
    /** Below this growth since the last full collection, a pause does not start another. */
    private static final long minHeapGrowthByteCount = 16 * 1024 * 1024;
    /** While idle, a small collection starts each time the new objects reach this. */
    private static final long idleMaxNewByteCount = 16 * 1024 * 1024;

    private final Clock clock;
    private final Platform platform;
    private Instant lastInputTime;
    private boolean idle;
    private long shrunkHeapByteCount;

    public IdleMemoryReleaser(Clock clock, Platform platform) {
        this.clock = clock;
        this.platform = platform;
        lastInputTime = clock.now();
    }

    @Override
    public void mouseMoved(int x, int y) {
        inputReceived();
    }

    /** Before the input makes new objects. */
    public void inputReceived() {
        lastInputTime = clock.now();
        if (!idle)
            return;
        idle = false;
        if (NativeImageHeap.inNativeImage)
            NativeImageHeap.setMaxNewSize(0);
    }

    void update(boolean animating) {
        if (idle || animating ||
            clock.now().isBefore(lastInputTime.plus(idleDelay)))
            return;
        idle = true;
        platform.overlay().releaseUnusedImages();
        if (NativeImageHeap.inNativeImage)
            shrinkHeap();
        platform.compactNativeHeap();
    }

    private void shrinkHeap() {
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
