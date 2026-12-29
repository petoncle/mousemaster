package mousemaster.animation;

import java.time.Duration;

/** An elapsed time is in seconds, and a time is a System.nanoTime() reading. */
public record AnimationConfiguration(Duration duration, Integer repeatCount,
                                     AnimationDirection direction, AnimationOverlap overlap) {

    /** Null when the animation repeats without end. */
    public Long endTime(long startTime) {
        return repeatCount == null ? null : startTime + repeatCount * duration.toNanos();
    }

    public boolean ended(double elapsedTime) {
        return repeatCount != null && elapsedTime >= repeatCount * (duration.toNanos() / 1e9);
    }

    public double progress(double elapsedTime) {
        double cycles = elapsedTime / (duration.toNanos() / 1e9);
        boolean ended = ended(elapsedTime);
        long cycle = ended ? repeatCount - 1 : (long) cycles;
        double progress = ended ? 1 : cycles - cycle;
        boolean backward = direction == AnimationDirection.ALTERNATE && cycle % 2 == 1;
        return backward ? 1 - progress : progress;
    }

}
