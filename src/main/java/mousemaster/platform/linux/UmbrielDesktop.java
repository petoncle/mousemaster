package mousemaster.platform.linux;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class UmbrielDesktop implements LinuxDesktop {

    private final WaylandWindowSystem windowSystem;
    private final WaylandSeat seat;
    private final LinuxMousePositionReader mousePositionReader;
    private final WaylandDesktopCapture desktopCapture;
    private final LinuxClipboard clipboard;
    private final UmbrielConnection umbrielConnection =
            new UmbrielConnection(List.of("windows", "keyboard_layout"));
    private int activeLayoutIndex;
    private List<String> layoutNames;
    private KeyboardLayout activeKeyboardLayout;
    /** Umbriel tells all the windows at each change. */
    private JsonArray windows;

    UmbrielDesktop(WaylandConnection connection) {
        // Umbriel drops the fraction of the logical size of a screen.
        windowSystem = new WaylandWindowSystem(connection, false, 0.25);
        seat = new WaylandSeat(connection);
        mousePositionReader = new WaylandMousePositionReader(windowSystem, seat);
        desktopCapture = new WaylandDesktopCapture(windowSystem);
        clipboard = new WaylandClipboard(connection, seat);
        windows = umbrielConnection.request("windows").getAsJsonArray();
        readKeyboardLayouts(umbrielConnection.request("keyboard-layouts").getAsJsonObject());
        updateActiveKeyboardLayout();
    }

    private void readKeyboardLayouts(JsonObject keyboardLayouts) {
        activeLayoutIndex = keyboardLayouts.get("current_index").getAsInt();
        layoutNames = keyboardLayouts.getAsJsonArray("names").asList().stream()
                                     .map(JsonElement::getAsString).toList();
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
        for (JsonObject event : umbrielConnection.receiveEvents()) {
            switch (event.get("event").getAsString()) {
                case "windows" -> windows = event.getAsJsonArray("data");
                case "keyboard_layout" -> readKeyboardLayouts(event.getAsJsonObject("data"));
            }
        }
        updateActiveKeyboardLayout();
    }

    private void updateActiveKeyboardLayout() {
        XkbKeymap keymap = seat.keymap();
        // Umbriel also gives us the keymap of a program that types, such as wtype.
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

    /** Umbriel does not tell when its input settings change. */
    @Override
    public boolean naturalScrolling() {
        JsonElement value = umbrielConnection.request("config-get",
                "input.mouse.natural_scroll").getAsJsonObject().get("value");
        return !value.isJsonNull() && value.getAsBoolean();
    }

    @Override
    public LinuxKeyRepeat keyRepeat() {
        return seat.keyRepeat();
    }

    @Override
    public LinuxActiveWindow activeWindow() {
        JsonObject window = activeAppWindow();
        if (window == null)
            return null;
        Integer processId = processId(window);
        return new LinuxActiveWindow(window.get("id").getAsString().hashCode(), processId,
                processId == null ? window.get("app_id").getAsString() : null);
    }

    /** Null when no window is active. */
    private JsonObject activeAppWindow() {
        for (JsonElement element : windows)
            if (element.getAsJsonObject().get("focused").getAsBoolean())
                return element.getAsJsonObject();
        return null;
    }

    /** Null for an app of X11 that does not tell its process. */
    private static Integer processId(JsonObject window) {
        int processId = window.get("pid").getAsInt();
        return processId > 0 ? processId : null;
    }

    @Override
    public Rectangle activeWindowRectangle() {
        JsonObject window = activeAppWindow();
        return window == null ? null : pixelRectangle(window);
    }

    private Rectangle pixelRectangle(JsonObject window) {
        return windowSystem.pixelRectangle(window.get("x").getAsInt(), window.get("y").getAsInt(),
                window.get("w").getAsInt(), window.get("h").getAsInt());
    }

    /** The floating windows are in front of the tiled ones. */
    @Override
    public List<LinuxAppWindow> windows() {
        List<JsonObject> shownWindows = new ArrayList<>();
        for (JsonElement element : windows) {
            JsonObject window = element.getAsJsonObject();
            if (window.get("visible").getAsBoolean() && !window.get("minimized").getAsBoolean())
                shownWindows.add(window);
        }
        shownWindows.sort(Comparator
                .comparing((JsonObject window) -> !window.get("floating").getAsBoolean())
                .thenComparing(window -> !window.get("focused").getAsBoolean()));
        List<LinuxAppWindow> appWindows = new ArrayList<>();
        for (JsonObject window : shownWindows) {
            Rectangle rectangle = pixelRectangle(window);
            // Umbriel tells neither the border nor the shadow.
            appWindows.add(new LinuxAppWindow(processId(window),
                    window.get("title").getAsString(), window.get("focused").getAsBoolean(),
                    rectangle, rectangle, rectangle));
        }
        return appWindows;
    }

}
