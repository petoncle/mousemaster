package mousemaster.platform.linux;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class WayfireDesktop implements LinuxDesktop {

    private final WaylandWindowSystem windowSystem;
    private final WaylandSeat seat;
    /** Wayfire gives an old cursor position in a screen capture while an app shows a menu. */
    private final LinuxMousePositionReader mousePositionReader = this::readMousePosition;
    private final WaylandDesktopCapture desktopCapture;
    private final LinuxClipboard clipboard;
    private final WayfireConnection wayfireConnection = new WayfireConnection(
            List.of("view-focused", "view-geometry-changed", "view-set-output", "view-unmapped",
                    "keyboard-modifier-state-changed"));
    private int activeLayoutIndex;
    private List<String> layoutNames;
    /** The keymap that the layout index is for. */
    private XkbKeymap keymap;
    private KeyboardLayout activeKeyboardLayout;
    /** Null when no window is active. */
    private JsonObject activeView;

    WayfireDesktop(WaylandConnection connection) {
        // Wayfire drops the fraction of the logical size of a screen.
        windowSystem = new WaylandWindowSystem(connection, false, 0.25);
        seat = new WaylandSeat(connection);
        desktopCapture = new WaylandDesktopCapture(windowSystem);
        clipboard = new WaylandClipboard(connection, seat);
        activeView = appView(wayfireConnection.request("window-rules/get-focused-view")
                                              .getAsJsonObject().get("info"));
        updateActiveKeyboardLayout();
    }

    private void readKeyboardState() {
        readKeyboardState(
                wayfireConnection.request("wayfire/get-keyboard-state").getAsJsonObject());
    }

    private void readKeyboardState(JsonObject state) {
        activeLayoutIndex = state.get("layout-index").getAsInt();
        layoutNames = state.getAsJsonArray("possible-layouts").asList().stream()
                           .map(name -> name.isJsonNull() ? null : name.getAsString()).toList();
    }

    /** Null for a surface that is not the window of an app, such as a panel or a menu of X11. */
    private static JsonObject appView(JsonElement view) {
        return view.isJsonNull() ||
               !view.getAsJsonObject().get("role").getAsString().equals("toplevel") ? null :
                view.getAsJsonObject();
    }

    private Point readMousePosition() {
        JsonObject position =
                wayfireConnection.request("window-rules/get_cursor_position").getAsJsonObject()
                                 .getAsJsonObject("pos");
        Point logicalPoint =
                new Point(position.get("x").getAsDouble(), position.get("y").getAsDouble());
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
        for (JsonObject event : wayfireConnection.receiveEvents()) {
            switch (event.get("event").getAsString()) {
                case "keyboard-modifier-state-changed" ->
                        readKeyboardState(event.getAsJsonObject("state"));
                case "view-focused" -> activeView = appView(event.get("view"));
                case "view-unmapped" -> {
                    if (aboutActiveView(event))
                        activeView = null;
                }
                default -> {
                    if (aboutActiveView(event))
                        activeView = event.getAsJsonObject("view");
                }
            }
        }
        updateActiveKeyboardLayout();
    }

    private boolean aboutActiveView(JsonObject event) {
        return activeView != null && event.getAsJsonObject("view").get("id").getAsLong() ==
                                     activeView.get("id").getAsLong();
    }

    private void updateActiveKeyboardLayout() {
        XkbKeymap seatKeymap = seat.keymap();
        // A program that types, such as wtype, gives us a keymap whose layouts have no name.
        if (activeKeyboardLayout != null && seatKeymap.layoutNames().contains(null))
            return;
        // Wayfire activates the first layout of a new keymap, and does not tell it.
        if (seatKeymap != keymap) {
            keymap = seatKeymap;
            readKeyboardState();
        }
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

    /** Wayfire does not tell when its input settings change. */
    @Override
    public boolean naturalScrolling() {
        JsonObject data = new JsonObject();
        data.addProperty("option", "input/mouse_natural_scroll");
        return wayfireConnection.request("wayfire/get-config-option", data).getAsJsonObject()
                                .get("value").getAsString().equals("true");
    }

    @Override
    public LinuxKeyRepeat keyRepeat() {
        return seat.keyRepeat();
    }

    @Override
    public LinuxActiveWindow activeWindow() {
        if (activeView == null)
            return null;
        Integer processId = processId(activeView);
        return new LinuxActiveWindow(activeView.get("id").getAsLong(), processId,
                processId == null ? activeView.get("app-id").getAsString() : null);
    }

    /** Null for an app of X11 that does not tell its process. */
    private static Integer processId(JsonObject view) {
        int processId = view.get("pid").getAsInt();
        return processId > 0 ? processId : null;
    }

    @Override
    public Rectangle activeWindowRectangle() {
        WaylandWindowSystem.Output output = activeView == null ? null : output(activeView);
        return output == null ? null :
                pixelRectangle(output, rectangleInOutput(activeView, "geometry"));
    }

    /** Wayfire tells the position in the screen of the window. */
    private static Rectangle rectangleInOutput(JsonObject view, String name) {
        JsonObject rectangle = view.getAsJsonObject(name);
        return new Rectangle(rectangle.get("x").getAsInt(), rectangle.get("y").getAsInt(),
                rectangle.get("width").getAsInt(), rectangle.get("height").getAsInt());
    }

    private Rectangle pixelRectangle(WaylandWindowSystem.Output output,
                                     Rectangle rectangleInOutput) {
        Rectangle outputRectangle = output.logicalRectangle().rectangle();
        return windowSystem.pixelRectangle(outputRectangle.x() + rectangleInOutput.x(),
                outputRectangle.y() + rectangleInOutput.y(), rectangleInOutput.width(),
                rectangleInOutput.height());
    }

    /** Null when the window is on no screen. */
    private WaylandWindowSystem.Output output(JsonObject view) {
        if (!view.has("output-name") || view.get("output-name").isJsonNull())
            return null;
        for (WaylandWindowSystem.Output output : windowSystem.outputs())
            if (view.get("output-name").getAsString().equals(output.name()))
                return output;
        return null;
    }

    /** Wayfire raises the window that becomes active: the last active window is in front. */
    @Override
    public List<LinuxAppWindow> windows() {
        List<JsonObject> views = new ArrayList<>();
        for (JsonElement element :
                wayfireConnection.request("window-rules/list-views").getAsJsonArray()) {
            JsonObject view = appView(element);
            if (view != null && view.get("mapped").getAsBoolean() &&
                !view.get("minimized").getAsBoolean())
                views.add(view);
        }
        views.sort(Comparator.comparingLong(
                (JsonObject view) -> view.get("last-focus-timestamp").getAsLong()).reversed());
        List<LinuxAppWindow> windows = new ArrayList<>();
        for (JsonObject view : views) {
            WaylandWindowSystem.Output output = output(view);
            if (output == null)
                continue;
            Rectangle outputRectangle = output.logicalRectangle().rectangle();
            Rectangle frameInOutput = rectangleInOutput(view, "geometry");
            // Wayfire puts the windows of the other workspaces outside the screen.
            if (frameInOutput.intersection(new Rectangle(0, 0, outputRectangle.width(),
                    outputRectangle.height())).isEmpty())
                continue;
            // The surface of an app holds its own shadow, and the title bar of Wayfire is around
            // the surface.
            Rectangle surfaceInOutput = rectangleInOutput(view, "base-geometry");
            windows.add(new LinuxAppWindow(processId(view), view.get("title").getAsString(),
                    view.get("activated").getAsBoolean(), pixelRectangle(output, frameInOutput),
                    pixelRectangle(output, frameInOutput.intersection(surfaceInOutput)),
                    pixelRectangle(output,
                            Rectangle.union(List.of(frameInOutput, surfaceInOutput)))));
        }
        return windows;
    }

}
