package mousemaster.platform.linux;

import mousemaster.keyboard.KeyboardLayout;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A compositor whose own interfaces we do not know. */
final class LayerShellDesktop implements LinuxDesktop {

    private static final int toplevelEvent = 0;
    private static final int appIdEvent = 1;
    private static final int stateEvent = 4;
    private static final int closedEvent = 6;
    private static final int destroyRequest = 7;
    private static final int activatedState = 2;

    private final WaylandConnection connection;
    private final WaylandWindowSystem windowSystem;
    private final WaylandSeat seat;
    private final LinuxMousePositionReader mousePositionReader;
    private final WaylandDesktopCapture desktopCapture;
    private final LinuxClipboard clipboard;
    private final WaylandVirtualPointer virtualPointer;
    private final Map<Integer, String> appIdByToplevel = new HashMap<>();
    private int activeToplevel = WaylandConnection.noObject;
    private KeyboardLayout activeKeyboardLayout;

    LayerShellDesktop(WaylandConnection connection) {
        this.connection = connection;
        // The menus of River cover the layer surfaces. labwc, River and Wayfire drop the fraction
        // of the logical size of a screen.
        windowSystem = new WaylandWindowSystem(connection, true, 0.25);
        seat = new WaylandSeat(connection);
        mousePositionReader = new WaylandMousePositionReader(windowSystem, seat);
        desktopCapture = new WaylandDesktopCapture(windowSystem);
        clipboard = new WaylandClipboard(connection, seat);
        virtualPointer = connection.hasGlobal("zwlr_virtual_pointer_manager_v1") ?
                new WaylandVirtualPointer() : null;
        // Wayfire has it only with its foreign-toplevel plugin.
        if (connection.hasGlobal("zwlr_foreign_toplevel_manager_v1")) {
            connection.bind("zwlr_foreign_toplevel_manager_v1", 3, (eventCode, arguments) -> {
                if (eventCode == toplevelEvent)
                    addToplevel(arguments.getInt());
            });
            connection.waitForReplies();
        }
        updateActiveKeyboardLayout();
    }

    private void addToplevel(int toplevel) {
        connection.addCompositorObject(toplevel, (eventCode, arguments) -> {
            switch (eventCode) {
                case appIdEvent ->
                        appIdByToplevel.put(toplevel, WaylandConnection.readString(arguments));
                case stateEvent -> {
                    boolean active = false;
                    for (int stateCount = arguments.getInt() / Integer.BYTES; stateCount > 0;
                         stateCount--)
                        active |= arguments.getInt() == activatedState;
                    if (active)
                        activeToplevel = toplevel;
                    else if (activeToplevel == toplevel)
                        activeToplevel = WaylandConnection.noObject;
                }
                case closedEvent -> {
                    appIdByToplevel.remove(toplevel);
                    if (activeToplevel == toplevel)
                        activeToplevel = WaylandConnection.noObject;
                    connection.destroy(toplevel, destroyRequest);
                }
            }
        });
    }

    @Override
    public LinuxCapturedImage capture(Screen screen) {
        return desktopCapture.capture(screen);
    }

    @Override
    public void releaseCaptureImages() {
        desktopCapture.releaseImages();
    }

    @Override
    public boolean capturedOverlayShowing(Screen screen) {
        return windowSystem.showingWindows(screen);
    }

    @Override
    public LinuxClipboard clipboard() {
        return clipboard;
    }

    @Override
    public void update() {
        windowSystem.update();
        desktopCapture.update();
        updateActiveKeyboardLayout();
    }

    private void updateActiveKeyboardLayout() {
        XkbKeymap keymap = seat.keymap();
        // A program that types, such as wtype, gives us a keymap whose layouts have no name.
        if (activeKeyboardLayout == null || !keymap.layoutNames().contains(null))
            activeKeyboardLayout = keymap.keyboardLayout(0);
    }

    @Override
    public LinuxWindowSystem windowSystem() {
        return windowSystem;
    }

    @Override
    public LinuxMousePositionReader mousePositionReader() {
        return mousePositionReader;
    }

    @Override
    public KeyboardLayout activeKeyboardLayout() {
        return activeKeyboardLayout;
    }

    @Override
    public WaylandVirtualPointer virtualPointer() {
        return virtualPointer;
    }

    @Override
    public LinuxKeyRepeat keyRepeat() {
        return seat.keyRepeat();
    }

    @Override
    public LinuxActiveWindow activeWindow() {
        return activeToplevel == WaylandConnection.noObject ? null :
                new LinuxActiveWindow(activeToplevel, null, appIdByToplevel.get(activeToplevel));
    }

    @Override
    public Rectangle activeWindowRectangle() {
        return null;
    }

    @Override
    public List<LinuxAppWindow> windows() {
        return List.of();
    }

}
