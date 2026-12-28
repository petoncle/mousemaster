package mousemaster.platform.linux;

import mousemaster.Point;
import mousemaster.Rectangle;
import mousemaster.Screen;
import mousemaster.qt.WindowSurface;

import java.util.List;
import java.util.Map;
import java.util.Set;

interface LinuxWindowSystem {

    void update();

    Set<Screen> screens();

    /**
     * An app has its own unit for the positions of its elements. The scales are the possible sizes
     * of that unit in pixels.
     */
    Map<Screen, List<Double>> appScalesByScreen();

    WindowSurface createSurface();

    /** The last surface is on top. */
    void orderSurfaces(List<WindowSurface> orderedSurfaces);

    void raiseSurfaces();

    default boolean raisingDrawsWholeScreens() {
        return false;
    }

    /** Each coordinate is from 0 to 1. */
    Point positionInAllScreens(Point pixelPoint);

    Rectangle pixelRectangle(double logicalX, double logicalY, double logicalWidth,
                             double logicalHeight);

}
