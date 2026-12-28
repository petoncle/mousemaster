package mousemaster.qt;

import io.qt.core.QCoreApplication;
import io.qt.core.QEvent;
import io.qt.core.QRect;
import io.qt.core.QRectF;
import io.qt.core.QSize;
import io.qt.core.Qt;
import io.qt.gui.QBackingStore;
import io.qt.gui.QBrush;
import io.qt.gui.QExposeEvent;
import io.qt.gui.QPaintDevice;
import io.qt.gui.QPainter;
import io.qt.gui.QPen;
import io.qt.gui.QGuiApplication;
import io.qt.gui.QRegion;
import io.qt.gui.QScreen;
import io.qt.gui.QSurfaceFormat;
import io.qt.gui.QWindow;
import mousemaster.Offset;
import mousemaster.Os;
import mousemaster.Rectangle;
import mousemaster.Screen;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class TransparentWindow extends PaintedArea {

    private final QtWindow qtWindow = new QtWindow();
    private boolean paintPosted;
    private QBrush backgroundColor;
    private Rectangle backgroundRectangle;
    private int backgroundRadius;
    private QBrush backgroundBorderColor;
    private int backgroundBorderThickness;
    private double pointsPerPixel = 1;
    private Rectangle screenRectangle;
    private QRect screenGeometry;
    private Runnable beforePaint = () -> {};

    public TransparentWindow() {
        super(null);
    }

    private final class QtWindow extends QWindow {

        private final QBackingStore backingStore = new QBackingStore(this);
        private QRegion dirtyRegion = new QRegion();
        /** Kept, because Qt Jambi ends the painter when Java frees its paint device. */
        private QPaintDevice paintDevice;

        QtWindow() {
            // WindowDoesNotAcceptFocus is not implemented for Windows.
            setFlags(Qt.WindowType.Window, Qt.WindowType.FramelessWindowHint);
            QSurfaceFormat format = new QSurfaceFormat();
            format.setAlphaBufferSize(8);
            setFormat(format);
            format.dispose();
        }

        @Override
        protected void exposeEvent(QExposeEvent event) {
            if (!isExposed())
                return;
            update();
            paint();
        }

        /** Not event(QEvent), which would need the native image to know every type of event. */
        @Override
        protected void customEvent(QEvent event) {
            paintPosted = false;
            paint();
        }

        void addDirty(Rectangle dirty) {
            QRect rect = new QRect(dirty.x(), dirty.y(), dirty.width(), dirty.height());
            QRegion oldDirtyRegion = dirtyRegion;
            dirtyRegion = oldDirtyRegion.united(rect);
            oldDirtyRegion.dispose();
            rect.dispose();
        }

        void clearDirty() {
            dirtyRegion.dispose();
            dirtyRegion = new QRegion();
        }

        private void paint() {
            if (dirtyRegion.isEmpty())
                return;
            beforePaint.run();
            QRegion paintedRegion = dirtyRegion;
            dirtyRegion = new QRegion();
            QSize size = size();
            backingStore.resize(size);
            size.dispose();
            backingStore.beginPaint(paintedRegion);
            paintDevice = backingStore.paintDevice();
            QPainter painter = new QPainter(paintDevice);
            for (QRect rect : paintedRegion)
                paintWithChildren(painter,
                        new Rectangle(rect.x(), rect.y(), rect.width(), rect.height()));
            painter.end();
            painter.dispose();
            backingStore.endPaint();
            backingStore.flush(paintedRegion);
            paintedRegion.dispose();
        }

    }

    /** Runs before each paint of the window, which Qt then puts on the screen. */
    public void setBeforePaint(Runnable beforePaint) {
        this.beforePaint = beforePaint;
    }

    @Override
    public TransparentWindow window() {
        return this;
    }

    @Override
    public double devicePixelRatio() {
        return qtWindow.devicePixelRatio();
    }

    public long winId() {
        return qtWindow.winId();
    }

    public QBackingStore backingStore() {
        return qtWindow.backingStore;
    }

    public double windowOpacity() {
        return qtWindow.opacity();
    }

    public void setWindowOpacity(double opacity) {
        qtWindow.setOpacity(opacity);
    }

    public void dispose() {
        qtWindow.backingStore.dispose();
        qtWindow.dispose();
    }

    @Override
    public void setVisible(boolean visible) {
        if (visible != isHidden())
            return;
        super.setVisible(visible);
        qtWindow.create();
        setVisibleOnScreen(visible);
    }

    protected void setVisibleOnScreen(boolean visible) {
        qtWindow.setVisible(visible);
    }

    /** The move first: Windows resizes a window that goes to a screen of another scale. */
    @Override
    public void setGeometry(int x, int y, int width, int height) {
        boolean resized = width != width() || height != height();
        geometry = new Rectangle(x, y, width, height);
        qtWindow.setPosition(x, y);
        qtWindow.resize(width, height);
        if (resized) {
            qtWindow.clearDirty();
            update();
        }
    }

    @Override
    public void update(Rectangle dirty) {
        Rectangle visible = dirty.intersection(bounds());
        if (isHidden() || visible.isEmpty())
            return;
        qtWindow.addDirty(visible);
        if (paintPosted)
            return;
        paintPosted = true;
        QCoreApplication.postEvent(qtWindow, new QEvent(QEvent.Type.User),
                Qt.EventPriority.LowEventPriority.value());
    }

    /** Paints now what the updates left to paint. */
    public void paintUpdates() {
        qtWindow.paint();
    }

    /** A null color paints nothing. */
    public void setBackground(QBrush color, Rectangle rectangle, int radius, QBrush borderColor,
                              int borderThickness) {
        if (Objects.equals(color, backgroundColor) &&
            Objects.equals(rectangle, backgroundRectangle) &&
            radius == backgroundRadius && Objects.equals(borderColor, backgroundBorderColor) &&
            borderThickness == backgroundBorderThickness)
            return;
        updateBackground();
        this.backgroundColor = color;
        this.backgroundRectangle = rectangle;
        this.backgroundRadius = radius;
        this.backgroundBorderColor = borderColor;
        this.backgroundBorderThickness = borderThickness;
        updateBackground();
    }

    @Override
    public void setChildrenOffset(Offset childrenOffset) {
        if (!backgroundCoversWindow())
            updateBackground();
        super.setChildrenOffset(childrenOffset);
        if (!backgroundCoversWindow())
            updateBackground();
    }

    private void updateBackground() {
        if (backgroundRectangle == null)
            return;
        Offset backgroundOffset = backgroundOffset();
        update(new Rectangle(backgroundOffset.x() + backgroundRectangle.x(),
                backgroundOffset.y() + backgroundRectangle.y(), backgroundRectangle.width(),
                backgroundRectangle.height()));
    }

    private Offset backgroundOffset() {
        return backgroundCoversWindow() ? new Offset(0, 0) : childrenOffset;
    }

    private boolean backgroundCoversWindow() {
        return bounds().equals(backgroundRectangle);
    }

    /** Inside the edge of the background, so that a background the size of the screen shows all
     *  of it. */
    public static void paintBorder(QPainter painter, QBrush color, int thickness, int x, int y,
                                   int width, int height, int radius) {
        if (color == null || thickness == 0)
            return;
        QPen pen = new QPen();
        pen.setBrush(color);
        pen.setWidth(thickness);
        painter.setPen(pen);
        painter.setBrush(Qt.BrushStyle.NoBrush);
        double inset = thickness / 2.0;
        QRectF rect = new QRectF(x + inset, y + inset, width - thickness, height - thickness);
        painter.drawRoundedRect(rect, Math.max(0, radius - inset), Math.max(0, radius - inset));
        rect.dispose();
        pen.dispose();
    }

    /**
     * Qt positions windows in points, which are pixels except on macOS. Each screen scales by
     * its own amount, so the window is told which screen it covers.
     */
    public void coverInPixels(Screen screen) {
        Rectangle rectangle = screen.rectangle();
        moveAndResizeInPixels(screen, rectangle.x(), rectangle.y(), rectangle.width(),
                rectangle.height());
    }

    /** Sizes scale, but a position is an offset into the screen: only that offset scales. */
    public void moveAndResizeInPixels(Screen screen, int x, int y, int width, int height) {
        pointsPerPixel = Os.macos ? screen.scale() : 1;
        screenRectangle = screen.rectangle();
        screenGeometry = logicalGeometry(screenRectangle);
        setGeometry(screenGeometry.x() + toPoints(x - screenRectangle.x()),
                screenGeometry.y() + toPoints(y - screenRectangle.y()), toPoints(width),
                toPoints(height));
    }

    /** Where Qt itself puts the screen, rather than a second guess at its arrangement. */
    private static QRect logicalGeometry(Rectangle screenRectangle) {
        for (Map.Entry<QScreen, Rectangle> entry : rectangleByQScreen().entrySet())
            if (entry.getValue().x() == screenRectangle.x() &&
                entry.getValue().y() == screenRectangle.y())
                return entry.getKey().geometry();
        return QGuiApplication.primaryScreen().geometry();
    }

    /**
     * The screens in pixels. The main screen is at its origin, and each other screen is placed
     * against the nearest screen already placed, from the start of the edge they share.
     */
    public static Map<QScreen, Rectangle> rectangleByQScreen() {
        List<QScreen> qScreens = QGuiApplication.screens();
        QScreen primaryQScreen = QGuiApplication.primaryScreen();
        QRect primaryGeometry = primaryQScreen.geometry();
        double primaryScale = primaryQScreen.devicePixelRatio();
        Map<QScreen, Rectangle> rectangleByQScreen = new HashMap<>();
        rectangleByQScreen.put(primaryQScreen,
                new Rectangle((int) Math.round(primaryGeometry.x() * primaryScale),
                        (int) Math.round(primaryGeometry.y() * primaryScale),
                        (int) Math.round(primaryGeometry.width() * primaryScale),
                        (int) Math.round(primaryGeometry.height() * primaryScale)));
        while (rectangleByQScreen.size() < qScreens.size()) {
            QScreen nearestQScreen = null;
            QScreen nearestPlacedQScreen = null;
            int nearestDistance = Integer.MAX_VALUE;
            for (QScreen qScreen : qScreens) {
                if (rectangleByQScreen.containsKey(qScreen))
                    continue;
                for (QScreen placedQScreen : rectangleByQScreen.keySet()) {
                    int distance = distance(qScreen.geometry(), placedQScreen.geometry());
                    if (distance < nearestDistance) {
                        nearestDistance = distance;
                        nearestQScreen = qScreen;
                        nearestPlacedQScreen = placedQScreen;
                    }
                }
            }
            QRect geometry = nearestQScreen.geometry();
            QRect placedGeometry = nearestPlacedQScreen.geometry();
            Rectangle placedRectangle = rectangleByQScreen.get(nearestPlacedQScreen);
            double scale = nearestQScreen.devicePixelRatio();
            double placedScale = nearestPlacedQScreen.devicePixelRatio();
            rectangleByQScreen.put(nearestQScreen, new Rectangle(
                    start(geometry.x(), geometry.width(), scale, placedGeometry.x(),
                            placedGeometry.width(), placedRectangle.x(),
                            placedRectangle.width(), placedScale),
                    start(geometry.y(), geometry.height(), scale, placedGeometry.y(),
                            placedGeometry.height(), placedRectangle.y(),
                            placedRectangle.height(), placedScale),
                    (int) Math.round(geometry.width() * scale),
                    (int) Math.round(geometry.height() * scale)));
        }
        return rectangleByQScreen;
    }

    private static int distance(QRect geometry, QRect otherGeometry) {
        return Math.max(
                Math.max(geometry.x() - otherGeometry.x() - otherGeometry.width(),
                        otherGeometry.x() - geometry.x() - geometry.width()),
                Math.max(geometry.y() - otherGeometry.y() - otherGeometry.height(),
                        otherGeometry.y() - geometry.y() - geometry.height()));
    }

    private static int start(int start, int size, double scale, int placedStart, int placedSize,
                             int placedPixelStart, int placedPixelSize, double placedScale) {
        if (start >= placedStart + placedSize)
            return placedPixelStart + placedPixelSize;
        if (start + size <= placedStart)
            return placedPixelStart - (int) Math.round(size * scale);
        int sharedStart = Math.max(start, placedStart);
        return placedPixelStart + (int) Math.round((sharedStart - placedStart) * placedScale) -
               (int) Math.round((sharedStart - start) * scale);
    }

    public int xInPixels() {
        return screenRectangle.x() + toPixels(x() - screenGeometry.x());
    }

    public int yInPixels() {
        return screenRectangle.y() + toPixels(y() - screenGeometry.y());
    }

    public int widthInPixels() {
        return toPixels(width());
    }

    public int heightInPixels() {
        return toPixels(height());
    }

    private int toPoints(int pixels) {
        return (int) Math.round(pixels / pointsPerPixel);
    }

    private int toPixels(int points) {
        return (int) Math.round(points * pointsPerPixel);
    }

    @Override
    protected void paint(QPainter painter, Rectangle dirty) {
        if (backgroundRectangle == null)
            return;
        Offset backgroundOffset = backgroundOffset();
        painter.translate(backgroundOffset.x(), backgroundOffset.y());
        paintBackground(painter, backgroundColor, backgroundRectangle, backgroundRadius,
                backgroundBorderColor, backgroundBorderThickness);
    }

    public static void paintBackground(QPainter painter, QBrush color, Rectangle rectangle,
                                       int radius, QBrush borderColor, int borderThickness) {
        painter.setRenderHint(QPainter.RenderHint.Antialiasing, radius > 0);
        if (color != null) {
            painter.setPen(Qt.PenStyle.NoPen);
            painter.setBrush(color);
            painter.drawRoundedRect(rectangle.x(), rectangle.y(), rectangle.width(),
                    rectangle.height(), radius, radius);
        }
        paintBorder(painter, borderColor, borderThickness, rectangle.x(), rectangle.y(),
                rectangle.width(), rectangle.height(), radius);
    }

    public boolean showsNothing() {
        return backgroundRectangle == null && children().stream().allMatch(PaintedArea::isHidden);
    }

    public void hideChildren() {
        children().forEach(PaintedArea::hide);
    }

    public void clearWindow() {
        children().forEach(child -> child.setParent(null));
    }

}
