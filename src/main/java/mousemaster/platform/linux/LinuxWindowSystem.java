package mousemaster.platform.linux;

import mousemaster.qt.WindowSurface;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;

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

    /** The inverse of positionInAllScreens. */
    Point pixelPointOfPositionInAllScreens(Point positionInAllScreens);

    /** Each coordinate is from 0 to 1, over the screen of the pixel. */
    Point positionInScreen(Point pixelPoint);

    Rectangle pixelRectangle(double logicalX, double logicalY, double logicalWidth,
                             double logicalHeight);

    /** For example DP-1. */
    String name(Screen screen);

    boolean showingWindows(Screen screen);

    /** For a capture of what our windows on the screen cover. */
    void hideWindows(Screen screen);

    void showWindows(Screen screen);

}
