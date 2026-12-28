package mousemaster.renderer;

import io.qt.gui.QImage;
import io.qt.gui.QPainter;
import mousemaster.Rectangle;
import mousemaster.qt.TransparentWindow;

/** Paints as a window on the screen does. */
class OffScreenWindow extends TransparentWindow {

    private QImage paintedImage;

    /** Not the image of the backing store: on macOS, that one is the previous image. */
    QImage paintedImage() {
        return paintedImage;
    }

    @Override
    protected void paint(QPainter painter, Rectangle dirty) {
        paintedImage = (QImage) painter.paintEngine().paintDevice();
        super.paint(painter, dirty);
    }

    @Override
    protected void setVisibleOnScreen(boolean visible) {
    }

}
