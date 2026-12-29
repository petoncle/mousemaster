package mousemaster.platform.linux;

import mousemaster.keyboard.KeyboardLayout;
import mousemaster.platform.linux.DbusConnection.DbusException;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.List;

final class KdeDesktop implements LinuxDesktop {

    private static final Logger logger = LoggerFactory.getLogger(KdeDesktop.class);
    private static final String layoutsInterface = "org.kde.KeyboardLayouts";

    private final DbusConnection dbusConnection = DbusConnection.openSessionBus();
    private final WaylandWindowSystem windowSystem;
    private final WaylandSeat seat;
    private final LinuxCompositorWindowReader windowReader;
    private final KwinScript kwinScript;
    private final KwinDesktopCapture desktopCapture;
    private final LinuxClipboard clipboard;
    private int activeLayoutIndex;

    KdeDesktop(WaylandConnection waylandConnection) {
        // KWin moves the mouse back to one point before the right and the bottom edge. A position
        // less than half a point before the edge can go to the next screen.
        windowSystem = new WaylandWindowSystem(waylandConnection, false, 0.75);
        seat = new WaylandSeat(waylandConnection);
        windowReader = new LinuxCompositorWindowReader(windowSystem);
        kwinScript = new KwinScript(dbusConnection, windowSystem, windowReader);
        desktopCapture = new KwinDesktopCapture(dbusConnection, windowSystem);
        clipboard = new WaylandClipboard(waylandConnection, seat);
        dbusConnection.addSignalListener(layoutsInterface, "layoutChanged",
                message -> activeLayoutIndex = (Integer) message.body().getFirst());
        dbusConnection.addSignalListener(layoutsInterface, "layoutListChanged",
                message -> readActiveLayoutIndex());
        readActiveLayoutIndex();
    }

    private void readActiveLayoutIndex() {
        try {
            activeLayoutIndex = (Integer) dbusConnection.call("org.kde.keyboard", "/Layouts",
                    layoutsInterface, "getLayout", "").getFirst();
        }
        catch (DbusException e) {
            logger.warn("Unable to read the active keyboard layout: " + e.getMessage());
        }
    }

    @Override
    public LinuxClipboard clipboard() {
        return clipboard;
    }

    @Override
    public void update() {
        windowSystem.update();
        dbusConnection.dispatchMessages();
    }

    @Override
    public LinuxWindowSystem windowSystem() {
        return windowSystem;
    }

    @Override
    public LinuxMousePositionReader mousePositionReader() {
        return kwinScript;
    }

    @Override
    public KeyboardLayout activeKeyboardLayout() {
        return seat.keymap().keyboardLayout(activeLayoutIndex);
    }

    @Override
    public LinuxKeyRepeat keyRepeat() {
        return seat.keyRepeat();
    }

    /**
     * Since 6.8, KDE gives our keys to the app through its on-screen keyboard. The modifiers do not
     * wait for them.
     */
    @Override
    public Duration pauseDurationBeforeModifier() {
        return Duration.ofMillis(20);
    }

    @Override
    public LinuxActiveWindow activeWindow() {
        return windowReader.activeWindow();
    }

    @Override
    public Rectangle activeWindowRectangle() {
        return windowReader.activeWindowRectangle();
    }

    @Override
    public List<LinuxAppWindow> windows() {
        return windowReader.windows();
    }

    @Override
    public LinuxCapturedImage capture(Screen screen) {
        return desktopCapture.capture(screen);
    }

    @Override
    public void close() {
        kwinScript.unload();
    }

}
