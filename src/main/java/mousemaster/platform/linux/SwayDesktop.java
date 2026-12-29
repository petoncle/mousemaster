package mousemaster.platform.linux;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.platform.linux.WaylandConnection.EventListener;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;

import java.util.ArrayList;
import java.util.List;

final class SwayDesktop implements LinuxDesktop {

    private final WaylandWindowSystem windowSystem;
    private final WaylandSeat seat;
    private final LinuxMousePositionReader mousePositionReader;
    private final WaylandDesktopCapture desktopCapture;
    private final LinuxClipboard clipboard;
    private final SwayConnection swayConnection = new SwayConnection();
    private int activeLayoutIndex;
    private List<String> layoutNames;
    private boolean naturalScrolling;
    private KeyboardLayout activeKeyboardLayout;
    private LinuxActiveWindow activeWindow;

    SwayDesktop(WaylandConnection connection) {
        // Sway drops the fraction of the logical size of a screen. The last pixel can then be past
        // the edge, on the next screen.
        windowSystem = new WaylandWindowSystem(connection, true, 0.25);
        seat = new WaylandSeat(connection);
        int sourceManager = connection.bind("ext_output_image_capture_source_manager_v1", 1,
                EventListener.none);
        int captureManager =
                connection.bind("ext_image_copy_capture_manager_v1", 1, EventListener.none);
        mousePositionReader = new WaylandMousePositionReader(windowSystem, seat, sourceManager,
                captureManager);
        desktopCapture = new WaylandDesktopCapture(windowSystem, sourceManager, captureManager);
        clipboard = new WaylandClipboard(connection, seat);
        readInputs();
        updateActiveKeyboardLayout();
        readActiveWindow();
    }

    private void readInputs() {
        for (JsonElement element : swayConnection.inputs()) {
            JsonObject input = element.getAsJsonObject();
            if (!input.get("name").getAsString().equals(LinuxVirtualInputDevice.name))
                continue;
            if (input.has("libinput") && input.getAsJsonObject("libinput").has("natural_scroll"))
                naturalScrolling = input.getAsJsonObject("libinput").get("natural_scroll")
                                        .getAsString().equals("enabled");
            if (input.has("xkb_active_layout_index")) {
                activeLayoutIndex = input.get("xkb_active_layout_index").getAsInt();
                layoutNames = input.getAsJsonArray("xkb_layout_names").asList().stream()
                                   .map(name -> name.isJsonNull() ? null : name.getAsString())
                                   .toList();
            }
        }
    }

    private void readActiveWindow() {
        JsonObject window = focusedWindow(swayConnection.tree());
        activeWindow = window == null ? null :
                new LinuxActiveWindow(window.get("id").getAsLong(), window.get("pid").getAsInt());
    }

    private static JsonObject focusedWindow(JsonObject container) {
        if (container.get("focused").getAsBoolean())
            return container.has("pid") ? container : null;
        for (String childrenName : List.of("nodes", "floating_nodes"))
            for (JsonElement child : container.getAsJsonArray(childrenName)) {
                JsonObject window = focusedWindow(child.getAsJsonObject());
                if (window != null)
                    return window;
            }
        return null;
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
        if (swayConnection.hasEvents()) {
            swayConnection.receiveEvents();
            readInputs();
            readActiveWindow();
        }
        updateActiveKeyboardLayout();
    }

    private void updateActiveKeyboardLayout() {
        XkbKeymap keymap = seat.keymap();
        // Sway also gives us the keymap of a program that types, such as wtype.
        if (activeKeyboardLayout == null || keymap.layoutNames().equals(layoutNames))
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

    @Override
    public boolean naturalScrolling() {
        return naturalScrolling;
    }

    @Override
    public LinuxKeyRepeat keyRepeat() {
        return seat.keyRepeat();
    }

    @Override
    public LinuxActiveWindow activeWindow() {
        return activeWindow;
    }

    /** Sway does not tell when a window moves. */
    @Override
    public Rectangle activeWindowRectangle() {
        JsonObject window = focusedWindow(swayConnection.tree());
        if (window == null)
            return null;
        return pixelRectangle(rectangle(window, "rect"));
    }

    private Rectangle pixelRectangle(Rectangle rectangleInPoints) {
        return windowSystem.pixelRectangle(rectangleInPoints.x(), rectangleInPoints.y(),
                rectangleInPoints.width(), rectangleInPoints.height());
    }

    private static Rectangle rectangle(JsonObject window, String name) {
        JsonObject rectangle = window.getAsJsonObject(name);
        return new Rectangle(rectangle.get("x").getAsInt(), rectangle.get("y").getAsInt(),
                rectangle.get("width").getAsInt(), rectangle.get("height").getAsInt());
    }

    @Override
    public List<LinuxAppWindow> windows() {
        List<LinuxAppWindow> windows = new ArrayList<>();
        addWindows(swayConnection.tree(), windows);
        return windows;
    }

    /** The last floating window is in front, and the tiled windows are behind the floating ones. */
    private void addWindows(JsonObject container, List<LinuxAppWindow> windows) {
        for (String childrenName : List.of("floating_nodes", "nodes"))
            for (JsonElement child : container.getAsJsonArray(childrenName).asList().reversed())
                addWindows(child.getAsJsonObject(), windows);
        if (!container.has("pid") || !container.get("visible").getAsBoolean())
            return;
        Rectangle logicalFrameRectangle = rectangle(container, "rect");
        Rectangle logicalContentRectangleInFrame = rectangle(container, "window_rect");
        Rectangle contentRectangle = pixelRectangle(new Rectangle(
                logicalFrameRectangle.x() + logicalContentRectangleInFrame.x(),
                logicalFrameRectangle.y() + logicalContentRectangleInFrame.y(),
                logicalContentRectangleInFrame.width(),
                logicalContentRectangleInFrame.height()));
        // Sway does not tell the shadow.
        windows.add(new LinuxAppWindow(container.get("pid").getAsInt(),
                container.get("name").isJsonNull() ? "" : container.get("name").getAsString(),
                container.get("focused").getAsBoolean(),
                pixelRectangle(logicalFrameRectangle), contentRectangle, contentRectangle));
    }

}
