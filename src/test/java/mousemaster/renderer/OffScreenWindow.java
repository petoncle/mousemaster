package mousemaster.renderer;

import io.qt.gui.QImage;
import io.qt.gui.QPainter;
import mousemaster.Os;
import mousemaster.qt.TransparentWindow;
import mousemaster.qt.WindowSurface;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;

import java.util.List;

/** Paints as a window on the screen does. */
class OffScreenWindow extends TransparentWindow {

    private QImage paintedImage;

    OffScreenWindow() {
        super(Os.windows || Os.macos ? null : new HiddenSurface());
    }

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

    /** On Linux, only a window with a surface clears its image before it paints. */
    private static class HiddenSurface implements WindowSurface {

        @Override
        public void cover(Screen screen) {
        }

        @Override
        public void draw(QImage image, List<Rectangle> changedRectangles) {
        }

        @Override
        public void setOpacity(double opacity) {
        }

        @Override
        public void hide() {
        }

        @Override
        public void releaseImage() {
        }

    }

}
