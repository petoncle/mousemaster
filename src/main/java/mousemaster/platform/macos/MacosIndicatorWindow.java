package mousemaster.platform.macos;

import io.qt.core.QRect;
import io.qt.gui.QColor;
import io.qt.gui.QPaintEvent;
import io.qt.gui.QPainter;
import mousemaster.Rectangle;
import mousemaster.Screen;
import mousemaster.qt.TransparentWindow;
import mousemaster.renderer.IndicatorRenderer;
import mousemaster.renderer.IndicatorRenderer.WindowImage;

import java.util.List;

/**
 * An indicator window on macOS: it covers a screen and draws images over each other.
 * It is shown once and never hidden: a window that shows reaches the screen a frame after the
 * others are updated.
 */
final class MacosIndicatorWindow extends TransparentWindow {

    private Screen screen;
    private List<WindowImage> windowImages = List.of();

    /** The images, in z order. Returns whether a repaint was scheduled. */
    boolean show(List<WindowImage> windowImages, Screen screen) {
        Rectangle dirty;
        if (screen.equals(this.screen))
            dirty = IndicatorRenderer.changedRectangle(windowImages, this.windowImages)
                                     .intersection(screen.rectangle());
        else {
            this.screen = screen;
            coverInPixels(screen);
            dirty = screen.rectangle();
        }
        this.windowImages = windowImages;
        if (!isVisible())
            show();
        if (dirty.isEmpty())
            return false;
        Rectangle screenRectangle = screen.rectangle();
        double scale = screen.scale();
        Rectangle dirtyInPoints = Rectangle.covering((dirty.x() - screenRectangle.x()) / scale,
                (dirty.y() - screenRectangle.y()) / scale, dirty.width() / scale,
                dirty.height() / scale);
        update(dirtyInPoints.x(), dirtyInPoints.y(), dirtyInPoints.width(),
                dirtyInPoints.height());
        return true;
    }

    @Override
    protected void paintEvent(QPaintEvent event) {
        QPainter painter = new QPainter(this);
        QRect area = event.rect();
        QColor transparent = new QColor(0, 0, 0, 0);
        painter.setCompositionMode(QPainter.CompositionMode.CompositionMode_Source);
        painter.fillRect(area, transparent);
        area.dispose();
        transparent.dispose();
        painter.setCompositionMode(QPainter.CompositionMode.CompositionMode_SourceOver);
        Rectangle screenRectangle = screen.rectangle();
        painter.scale(1 / screen.scale(), 1 / screen.scale());
        for (WindowImage windowImage : windowImages)
            painter.drawImage(windowImage.x() - screenRectangle.x(),
                    windowImage.y() - screenRectangle.y(), windowImage.image());
        painter.end();
        painter.dispose();
    }

}
