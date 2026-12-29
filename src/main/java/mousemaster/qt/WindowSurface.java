package mousemaster.qt;

import io.qt.gui.QImage;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;

import java.util.List;

public interface WindowSurface {

    void cover(Screen screen);

    void draw(QImage image, List<Rectangle> changedRectangles);

    void setOpacity(double opacity);

    void hide();

    /** Frees the image of a hidden surface. draw() makes it again. */
    void releaseImage();

}
