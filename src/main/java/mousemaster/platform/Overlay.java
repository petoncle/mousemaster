package mousemaster.platform;

import io.qt.core.Qt;
import io.qt.gui.QGuiApplication;
import mousemaster.hint.Hint;
import mousemaster.hint.HintMesh;
import mousemaster.hint.HintMeshConfiguration;
import mousemaster.hint.HintRectangles;
import mousemaster.indicator.IndicatorPosition;
import mousemaster.indicator.IndicatorSnapshot;
import mousemaster.indicator.LayerAnchor;
import mousemaster.screen.Area;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;
import mousemaster.zoom.Zoom;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Future;

public interface Overlay {

    void update(double delta);

    void flushCache();

    void setTopmost();

    /** Frees images that are not in use. The next drawing makes them again. */
    default void releaseUnusedImages() {
    }

    void setMessagePump(Runnable pump);

    void preWarmFontsAndWindows(Set<HintMeshConfiguration> hintMeshConfigurations);

    void preWarmHintMesh(HintMesh hintMesh, Zoom zoom);

    Rectangle activeWindowRectangle();

    /** An open menu is a window of its own, and can go past the active window. */
    List<Rectangle> activeWindowPopupRectangles();

    /** 0 when the corners of the active window are square. */
    double activeWindowCornerRadius();

    long activeWindowId();

    void setIndicator(IndicatorSnapshot snapshot);

    /** Null when the mouse position is unknown. */
    LayerAnchor layerAnchor(Map<IndicatorPosition, List<Point>> pointsByPosition,
                            Map<Area, List<Rectangle>> rectanglesByArea,
                            Map<Point, HintRectangles> hintRectanglesByPoint);

    /** The rectangle of the box drawn for the hint, in screen pixels, null when none is drawn. */
    Rectangle hintBoxRectangle(Hint hint);

    /** Captures the desktop inside the capture rectangle, excluding mousemaster's own windows. */
    DesktopCapture captureDesktop(Rectangle captureRectangle, int scaledWidth, int scaledHeight);

    /** The main thread must not wait for it: update() completes it. */
    Future<DesktopCapture> startDesktopCapture(Rectangle captureRectangle, int scaledWidth,
                                               int scaledHeight);

    /** The changes of the desktop that the capture streams report. */
    DesktopChanges desktopChanges();

    /** Makes the capture streams report the frames that they hold now. */
    default void reportDesktopChanges() {
    }

    /** While watching, the capture streams report the changes of the desktop: a scan can then
     *  reuse the text of an area that did not change. */
    void watchDesktop();

    void unwatchDesktop();

    /** Whether an overlay that captures include shows now: a capture hides it for a moment,
     *  which makes it flicker. */
    default boolean capturedOverlayShowing() {
        return false;
    }

    /** Builds a hint mesh that update() would otherwise only build on the next frame. */
    void runPendingHintMeshWork();

    void hideIndicator();

    void setHintMesh(HintMesh hintMesh, Zoom zoom, boolean animate);

    void hideHintMesh(boolean animate);

    boolean hintTransitionAnimating();

    boolean hintMeshBuildPending();

    /** A deferred build runs. It pumps messages, so a key event can come during it. */
    boolean hintMeshBuildRunning();

    void animateHintMatch(Hint hint);

    void stopHintMatchAnimation();

    boolean canZoom(Rectangle screenRectangle);

    default boolean osThemeDark() {
        return QGuiApplication.styleHints().colorScheme() == Qt.ColorScheme.Dark;
    }

    /** One blink of a caret, which shows for its first half: zero when a caret does not blink. */
    default Duration caretFlashTime() {
        return Duration.ofMillis(QGuiApplication.styleHints().cursorFlashTime());
    }

    void setZoom(Zoom zoom);
}
