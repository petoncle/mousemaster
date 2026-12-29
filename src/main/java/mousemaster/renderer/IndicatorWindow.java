package mousemaster.renderer;

import io.qt.gui.QPainter;
import mousemaster.qt.TransparentWindow;
import mousemaster.qt.WindowSurface;
import mousemaster.renderer.IndicatorRenderer.WindowImage;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;

import java.util.List;

public final class IndicatorWindow extends TransparentWindow {

    private Screen screen;
    private List<WindowImage> windowImages = List.of();

    public IndicatorWindow(WindowSurface surface) {
        super(surface);
    }

    /** The images, in z order. */
    void show(List<WindowImage> windowImages, Screen screen) {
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
        show();
        if (dirty.isEmpty())
            return;
        Rectangle screenRectangle = screen.rectangle();
        double scale = pixelsPerPoint();
        update(Rectangle.covering((dirty.x() - screenRectangle.x()) / scale,
                (dirty.y() - screenRectangle.y()) / scale, dirty.width() / scale,
                dirty.height() / scale));
    }

    @Override
    public boolean showsNothing() {
        return windowImages.isEmpty();
    }

    /** Not hide(): a window that Qt shows again reaches the screen a frame after the others. */
    void clearImages() {
        show(List.of(), screen);
    }

    @Override
    protected void paint(QPainter painter, Rectangle dirty) {
        Rectangle screenRectangle = screen.rectangle();
        painter.scale(1 / pixelsPerPoint(), 1 / pixelsPerPoint());
        for (WindowImage windowImage : windowImages)
            painter.drawImage(windowImage.x() - screenRectangle.x(),
                    windowImage.y() - screenRectangle.y(), windowImage.image());
    }

}
