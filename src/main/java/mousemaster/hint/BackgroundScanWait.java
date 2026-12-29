package mousemaster.hint;

import mousemaster.platform.DesktopChanges;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;

class BackgroundScanWait {

    private static final Duration checkInterval = Duration.ofMillis(100);
    private static final Duration settleDuration = Duration.ofMillis(500);

    private final HintMeshType type;
    private List<Rectangle> lastCheckRectangles;
    private long lastCheckFrameNumber;
    private Instant lastCheckTime;
    /** Null when no change waits for a background scan. */
    private Instant lastChangeTime;

    BackgroundScanWait(HintMeshType type, List<Rectangle> scanRectangles, long frameNumber) {
        this.type = type;
        lastCheckRectangles = scanRectangles;
        lastCheckFrameNumber = frameNumber;
    }

    HintMeshType type() {
        return type;
    }

    boolean checkDue(Instant now) {
        return lastCheckTime == null || !now.isBefore(lastCheckTime.plus(checkInterval));
    }

    boolean checkScanDue(List<Rectangle> scanRectangles, DesktopChanges desktopChanges,
                         Set<Screen> screens, Instant now) {
        lastCheckTime = now;
        long frameNumber = desktopChanges.lastFrameNumber();
        if (!scanRectangles.equals(lastCheckRectangles) ||
            desktopChanges.changedAfter(lastCheckFrameNumber, scanRectangles, screens))
            lastChangeTime = now;
        lastCheckRectangles = scanRectangles;
        lastCheckFrameNumber = frameNumber;
        if (lastChangeTime == null || now.isBefore(lastChangeTime.plus(settleDuration)))
            return false;
        lastChangeTime = null;
        return true;
    }

}
