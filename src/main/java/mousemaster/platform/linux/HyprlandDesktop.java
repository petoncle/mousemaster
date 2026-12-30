package mousemaster.platform.linux;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.platform.linux.WaylandConnection.EventListener;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class HyprlandDesktop implements LinuxDesktop {

    private final WaylandWindowSystem windowSystem;
    private final WaylandSeat seat;
    /** Hyprland gives the cursor position of a screen capture in points instead of pixels. */
    private final LinuxMousePositionReader mousePositionReader = this::readMousePosition;
    private final WaylandDesktopCapture desktopCapture;
    private final LinuxClipboard clipboard;
    private final HyprlandConnection hyprlandConnection = new HyprlandConnection();
    private int activeLayoutIndex;
    private String activeLayoutName;
    private KeyboardLayout activeKeyboardLayout;
    private LinuxActiveWindow activeWindow;

    HyprlandDesktop(WaylandConnection connection) {
        // Hyprland makes the size of a screen in points whole: the last pixel is on the screen.
        windowSystem = new WaylandWindowSystem(connection, false, 0);
        seat = new WaylandSeat(connection);
        int sourceManager = connection.bind("ext_output_image_capture_source_manager_v1", 1,
                EventListener.none);
        int captureManager =
                connection.bind("ext_image_copy_capture_manager_v1", 1, EventListener.none);
        desktopCapture = new WaylandDesktopCapture(windowSystem, sourceManager, captureManager);
        clipboard = new WaylandClipboard(connection, seat);
        readActiveLayout();
        updateActiveKeyboardLayout();
        readActiveWindow();
    }

    private void readActiveLayout() {
        for (JsonElement element : hyprlandConnection.request("devices").getAsJsonObject()
                                                     .getAsJsonArray("keyboards")) {
            JsonObject keyboard = element.getAsJsonObject();
            if (keyboard.get("name").getAsString().equals(LinuxVirtualInputDevice.name)) {
                activeLayoutIndex = keyboard.get("active_layout_index").getAsInt();
                activeLayoutName = keyboard.get("active_keymap").getAsString();
            }
        }
    }

    private void readActiveWindow() {
        JsonObject window = hyprlandConnection.request("activewindow").getAsJsonObject();
        activeWindow = window.isEmpty() ? null :
                new LinuxActiveWindow(Long.decode(window.get("address").getAsString()),
                        window.get("pid").getAsInt());
    }

    private Point readMousePosition() {
        JsonObject position = hyprlandConnection.request("cursorpos").getAsJsonObject();
        Point logicalPoint = new Point(position.get("x").getAsInt(), position.get("y").getAsInt());
        return windowSystem.pixelPoint(logicalPoint, windowSystem.nearestOutput(logicalPoint));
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
        if (hyprlandConnection.hasEvents()) {
            hyprlandConnection.receiveEvents();
            readActiveLayout();
            readActiveWindow();
        }
        updateActiveKeyboardLayout();
    }

    private void updateActiveKeyboardLayout() {
        XkbKeymap keymap = seat.keymap();
        String keymapLayoutName =
                keymap.layoutNames().get(activeLayoutIndex % keymap.layoutNames().size());
        // Hyprland also gives us the keymap of a program that types, such as wtype.
        if (activeKeyboardLayout == null ||
            keymapLayoutName != null && keymapLayoutName.equals(activeLayoutName))
            activeKeyboardLayout = keymap.keyboardLayout(activeLayoutIndex);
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

    /** Hyprland does not tell when hyprctl changes a setting. */
    @Override
    public boolean naturalScrolling() {
        return hyprlandConnection.request("getoption input:natural_scroll").getAsJsonObject()
                                 .get("bool").getAsBoolean();
    }

    @Override
    public LinuxKeyRepeat keyRepeat() {
        return seat.keyRepeat();
    }

    @Override
    public LinuxActiveWindow activeWindow() {
        return activeWindow;
    }

    /** Hyprland does not tell when a window moves. */
    @Override
    public Rectangle activeWindowRectangle() {
        JsonObject window = hyprlandConnection.request("activewindow").getAsJsonObject();
        return window.isEmpty() ? null : pixelRectangle(window);
    }

    private Rectangle pixelRectangle(JsonObject window) {
        JsonArray position = window.getAsJsonArray("at");
        JsonArray size = window.getAsJsonArray("size");
        return windowSystem.pixelRectangle(position.get(0).getAsInt(),
                position.get(1).getAsInt(), size.get(0).getAsInt(), size.get(1).getAsInt());
    }

    /**
     * The windows of a special workspace are in front of the others. In a workspace, the last
     * floating window is in front, and a fullscreen window is in front of the tiled windows.
     */
    @Override
    public List<LinuxAppWindow> windows() {
        Set<String> shownWorkspaceAddresses = new HashSet<>();
        for (JsonElement element : hyprlandConnection.request("monitors").getAsJsonArray()) {
            JsonObject monitor = element.getAsJsonObject();
            shownWorkspaceAddresses.add(
                    monitor.getAsJsonObject("activeWorkspace").get("address").getAsString());
            shownWorkspaceAddresses.add(
                    monitor.getAsJsonObject("specialWorkspace").get("address").getAsString());
        }
        List<JsonObject> shownWindows = new ArrayList<>();
        for (JsonElement element :
                hyprlandConnection.request("clients").getAsJsonArray().asList().reversed()) {
            JsonObject window = element.getAsJsonObject();
            if (!window.get("hidden").getAsBoolean() && shownWorkspaceAddresses.contains(
                    window.getAsJsonObject("workspace").get("address").getAsString()))
                shownWindows.add(window);
        }
        shownWindows.sort(Comparator
                .comparing((JsonObject window) -> !window.getAsJsonObject("workspace")
                                                        .get("type").getAsString()
                                                        .equals("special"))
                .thenComparing(window -> !window.get("floating").getAsBoolean())
                .thenComparing(window -> window.get("fullscreen").getAsInt() == 0));
        List<LinuxAppWindow> windows = new ArrayList<>();
        for (JsonObject window : shownWindows) {
            boolean active = activeWindow != null &&
                             activeWindow.id() == Long.decode(window.get("address").getAsString());
            Rectangle rectangle = pixelRectangle(window);
            // Hyprland tells neither the border nor the shadow.
            windows.add(new LinuxAppWindow(window.get("pid").getAsInt(),
                    window.get("title").getAsString(), active, rectangle, rectangle, rectangle));
        }
        return windows;
    }

}
