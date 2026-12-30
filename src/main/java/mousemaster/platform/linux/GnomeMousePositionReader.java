package mousemaster.platform.linux;

import com.sun.jna.Memory;
import com.sun.jna.NativeLong;
import com.sun.jna.Pointer;
import mousemaster.platform.linux.DbusConnection.DbusException;
import mousemaster.screen.Point;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Without our GNOME extension, GNOME tells the mouse position only while the mouse is over an X11
 * window. A transparent X11 window then covers the desktop until the position comes.
 */
final class GnomeMousePositionReader implements LinuxMousePositionReader {

    private static final Xlib x11 = Xlib.INSTANCE;
    private static final int pointerMotionMask = 1 << 6;
    private static final int motionEventCode = 6;
    private static final Duration motionTimeout = Duration.ofMillis(500);

    private final DbusConnection connection;
    private final X11WindowSystem x11WindowSystem;
    /** The window system of our windows, which gives the pixels. */
    private final LinuxWindowSystem windowSystem;
    private final NativeLong window;

    GnomeMousePositionReader(DbusConnection connection, X11WindowSystem x11WindowSystem,
                             LinuxWindowSystem windowSystem) {
        this.connection = connection;
        this.x11WindowSystem = x11WindowSystem;
        this.windowSystem = windowSystem;
        window = x11WindowSystem.createWindow(pointerMotionMask);
    }

    @Override
    public boolean disturbsDesktop() {
        return true;
    }

    @Override
    public Point readMousePosition() {
        try {
            List<Object> positionInAllScreens = connection.call(GnomeDesktop.shellService,
                    GnomeDesktop.extensionPath, GnomeDesktop.extensionInterface, "mousePosition",
                    "");
            return roundedPixelPoint(new Point((Double) positionInAllScreens.getFirst(),
                    (Double) positionInAllScreens.getLast()));
        }
        catch (DbusException e) {
            return readMousePositionWithWindow();
        }
    }

    private Point roundedPixelPoint(Point positionInAllScreens) {
        Point pixelPoint = windowSystem.pixelPointOfPositionInAllScreens(positionInAllScreens);
        return new Point(Math.round(pixelPoint.x()), Math.round(pixelPoint.y()));
    }

    private Point readMousePositionWithWindow() {
        Pointer display = x11WindowSystem.display();
        x11WindowSystem.cover(window, x11WindowSystem.rectangleOfAllScreens());
        x11.XRaiseWindow(display, window);
        x11.XMapWindow(display, window);
        // No motion comes while a button is pressed or while an app shows a menu.
        boolean positionKnown = x11WindowSystem.waitForEvent(window, motionEventCode,
                new Memory(Xlib.eventSize), Instant.now().plus(motionTimeout));
        x11.XUnmapWindow(display, window);
        x11.XFlush(display);
        return positionKnown ? roundedPixelPoint(x11WindowSystem.positionInAllScreens(
                x11WindowSystem.readMousePosition())) : null;
    }

}
