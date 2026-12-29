package mousemaster.platform.linux;

import com.sun.jna.Memory;
import com.sun.jna.NativeLong;
import com.sun.jna.Pointer;
import mousemaster.platform.linux.DbusConnection.DbusException;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;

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
    private final X11WindowSystem windowSystem;
    private final NativeLong window;

    GnomeMousePositionReader(DbusConnection connection, X11WindowSystem windowSystem) {
        this.connection = connection;
        this.windowSystem = windowSystem;
        window = windowSystem.createWindow(pointerMotionMask);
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
            Rectangle rectangleOfAllScreens = windowSystem.rectangleOfAllScreens();
            return new Point(
                    Math.round((Double) positionInAllScreens.getFirst() *
                               rectangleOfAllScreens.width()),
                    Math.round((Double) positionInAllScreens.getLast() *
                               rectangleOfAllScreens.height()));
        }
        catch (DbusException e) {
            return readMousePositionWithWindow();
        }
    }

    private Point readMousePositionWithWindow() {
        Pointer display = windowSystem.display();
        windowSystem.cover(window, windowSystem.rectangleOfAllScreens());
        x11.XRaiseWindow(display, window);
        x11.XMapWindow(display, window);
        // No motion comes while a button is pressed or while an app shows a menu.
        boolean positionKnown = windowSystem.waitForEvent(window, motionEventCode,
                new Memory(Xlib.eventSize), Instant.now().plus(motionTimeout));
        x11.XUnmapWindow(display, window);
        x11.XFlush(display);
        return positionKnown ? windowSystem.readMousePosition() : null;
    }

}
