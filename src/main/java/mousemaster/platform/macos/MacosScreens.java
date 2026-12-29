package mousemaster.platform.macos;

import io.qt.core.QPoint;
import io.qt.core.QRect;
import io.qt.gui.QGuiApplication;
import io.qt.gui.QScreen;
import mousemaster.qt.QtManager;
import mousemaster.qt.TransparentWindow;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

public class MacosScreens {

    // Qt changes its screens only while it processes events.
    private static final Lock lastRectangleByQScreenLock = new ReentrantLock();
    private static long lastRectangleByQScreenEventProcessingCount = -1;
    private static Map<QScreen, Rectangle> lastRectangleByQScreen;

    public static Set<Screen> screens() {
        Set<Screen> screens = new HashSet<>();
        rectangleByQScreen().forEach((qScreen, rectangle) ->
                screens.add(screen(qScreen, rectangle)));
        return screens;
    }

    public static double scaleAt(QPoint pixelPoint) {
        return qScreenAt(rectangleByQScreen(), pixelPoint).devicePixelRatio();
    }

    public static Screen findActiveScreen(QPoint point) {
        Map<QScreen, Rectangle> rectangleByQScreen = rectangleByQScreen();
        QScreen qScreen = qScreenAt(rectangleByQScreen, point);
        return screen(qScreen, rectangleByQScreen.get(qScreen));
    }

    /**
     * A screen sits at a different place in each space, so a point is its offset into the screen
     * it is on, scaled, from that screen's origin in the other space.
     */
    public static QPoint logicalPoint(QPoint pixelPoint) {
        Map<QScreen, Rectangle> rectangleByQScreen = rectangleByQScreen();
        QScreen qScreen = qScreenAt(rectangleByQScreen, pixelPoint);
        double scale = qScreen.devicePixelRatio();
        QRect geometry = qScreen.geometry();
        Rectangle rectangle = rectangleByQScreen.get(qScreen);
        return new QPoint(
                geometry.x() + (int) Math.round((pixelPoint.x() - rectangle.x()) / scale),
                geometry.y() + (int) Math.round((pixelPoint.y() - rectangle.y()) / scale));
    }

    /** The Accessibility API and the window server answer in points. */
    public static Rectangle pixelRectangle(double x, double y, double width, double height) {
        QPoint topLeft = pixelPoint(new QPoint((int) x, (int) y));
        double scale = findActiveScreen(topLeft).scale();
        return new Rectangle(topLeft.x(), topLeft.y(), (int) Math.round(width * scale),
                (int) Math.round(height * scale));
    }

    public static QPoint pixelPoint(QPoint logicalPoint) {
        QScreen qScreen = QGuiApplication.screenAt(logicalPoint);
        if (qScreen == null)
            qScreen = QGuiApplication.primaryScreen();
        double scale = qScreen.devicePixelRatio();
        QRect geometry = qScreen.geometry();
        Rectangle rectangle = rectangleByQScreen().get(qScreen);
        return new QPoint(
                rectangle.x() + (int) Math.round((logicalPoint.x() - geometry.x()) * scale),
                rectangle.y() + (int) Math.round((logicalPoint.y() - geometry.y()) * scale));
    }

    private static Map<QScreen, Rectangle> rectangleByQScreen() {
        long eventProcessingCount = QtManager.eventProcessingCount();
        lastRectangleByQScreenLock.lock();
        try {
            if (eventProcessingCount != lastRectangleByQScreenEventProcessingCount) {
                lastRectangleByQScreen = Map.copyOf(TransparentWindow.rectangleByQScreen());
                lastRectangleByQScreenEventProcessingCount = eventProcessingCount;
            }
            return lastRectangleByQScreen;
        }
        finally {
            lastRectangleByQScreenLock.unlock();
        }
    }

    private static QScreen qScreenAt(Map<QScreen, Rectangle> rectangleByQScreen, QPoint point) {
        for (Map.Entry<QScreen, Rectangle> entry : rectangleByQScreen.entrySet())
            if (entry.getValue().contains(point.x(), point.y()))
                return entry.getKey();
        return QGuiApplication.primaryScreen();
    }

    private static Screen screen(QScreen qScreen, Rectangle rectangle) {
        return new Screen(rectangle, (int) qScreen.logicalDotsPerInch(),
                qScreen.devicePixelRatio());
    }

}
