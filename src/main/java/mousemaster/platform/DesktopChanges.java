package mousemaster.platform;

import mousemaster.Rectangle;
import mousemaster.Screen;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

/**
 * The frames that the capture streams of the screens deliver, each with the rectangles of the
 * desktop that it changed. When no frame changed an area after a frame number, the area is as it
 * was at that frame number.
 */
public final class DesktopChanges {

    /** The rectangles that a frame changed, in desktop pixels. */
    private record Change(long frameNumber, List<Rectangle> rectangles) {
    }

    private static final int keptChangeCount = 1024;

    private final Lock lock = new ReentrantLock();
    private final Deque<Change> changes = new ArrayDeque<>();
    /** The frame number after which the stream of each screen reports every change of it. */
    private final Map<Rectangle, Long> watchFrameNumberByScreenRectangle = new HashMap<>();
    private long lastFrameNumber;
    /** The last frame number of the changes no longer kept. */
    private long forgottenFrameNumber;

    public long lastFrameNumber() {
        lock.lock();
        try {
            return lastFrameNumber;
        }
        finally {
            lock.unlock();
        }
    }

    /** The stream of the screen reports every change of it from the next frame on. */
    public void watch(Rectangle screenRectangle) {
        lock.lock();
        try {
            if (!watchFrameNumberByScreenRectangle.containsKey(screenRectangle))
                watchFrameNumberByScreenRectangle.put(screenRectangle, ++lastFrameNumber);
        }
        finally {
            lock.unlock();
        }
    }

    public void unwatch(Rectangle screenRectangle) {
        lock.lock();
        try {
            watchFrameNumberByScreenRectangle.remove(screenRectangle);
        }
        finally {
            lock.unlock();
        }
    }

    public void add(List<Rectangle> rectangles) {
        lock.lock();
        try {
            changes.addLast(new Change(++lastFrameNumber, rectangles));
            if (changes.size() > keptChangeCount)
                forgottenFrameNumber = changes.removeFirst().frameNumber();
        }
        finally {
            lock.unlock();
        }
    }

    /** Whether the desktop inside the area may have changed after the frame number: a frame
     *  changed it, a screen with a part of the area was not watched from that frame number on,
     *  or the changes after that frame number are no longer kept. */
    public boolean changedAfter(long frameNumber, Rectangle area, Set<Screen> screens) {
        lock.lock();
        try {
            if (frameNumber < forgottenFrameNumber)
                return true;
            for (Screen screen : screens) {
                Long watchFrameNumber =
                        watchFrameNumberByScreenRectangle.get(screen.rectangle());
                if (!area.intersection(screen.rectangle()).isEmpty() &&
                    (watchFrameNumber == null || watchFrameNumber > frameNumber))
                    return true;
            }
            for (Change change : changes)
                if (change.frameNumber() > frameNumber)
                    for (Rectangle rectangle : change.rectangles())
                        if (!rectangle.intersection(area).isEmpty())
                            return true;
            return false;
        }
        finally {
            lock.unlock();
        }
    }

}
