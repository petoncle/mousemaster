package mousemaster.platform.linux;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class NiriDesktop implements LinuxDesktop {

    private final WaylandWindowSystem windowSystem;
    private final WaylandSeat seat;
    private final LinuxMousePositionReader mousePositionReader;
    private final WaylandDesktopCapture desktopCapture;
    private final LinuxClipboard clipboard;
    private final WaylandVirtualPointer virtualPointer;
    private final NiriConnection niriConnection = new NiriConnection();
    private int activeLayoutIndex;
    private List<String> layoutNames;
    private KeyboardLayout activeKeyboardLayout;
    private LinuxActiveWindow activeWindow;

    NiriDesktop(WaylandConnection connection) {
        // The menus of niri show below its overlay layer.
        windowSystem = new WaylandWindowSystem(connection, false, 0.25);
        seat = new WaylandSeat(connection);
        mousePositionReader = new WaylandMousePositionReader(windowSystem, seat);
        desktopCapture = new WaylandDesktopCapture(windowSystem);
        clipboard = new WaylandClipboard(connection, seat);
        virtualPointer = connection.hasGlobal("zwlr_virtual_pointer_manager_v1") ?
                new WaylandVirtualPointer() : null;
        readLayouts();
        updateActiveKeyboardLayout();
        readActiveWindow();
    }

    private void readLayouts() {
        JsonObject layouts = niriConnection.request("KeyboardLayouts").getAsJsonObject();
        activeLayoutIndex = layouts.get("current_idx").getAsInt();
        layoutNames = layouts.getAsJsonArray("names").asList().stream()
                             .map(JsonElement::getAsString).toList();
    }

    private void readActiveWindow() {
        JsonElement window = niriConnection.request("FocusedWindow");
        activeWindow = window.isJsonNull() ? null :
                new LinuxActiveWindow(window.getAsJsonObject().get("id").getAsLong(),
                        processId(window.getAsJsonObject()), null);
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
        if (niriConnection.hasEvents()) {
            niriConnection.receiveEvents();
            readLayouts();
            readActiveWindow();
        }
        updateActiveKeyboardLayout();
    }

    private void updateActiveKeyboardLayout() {
        XkbKeymap keymap = seat.keymap();
        // niri also gives us the keymap of a program that types, such as wtype.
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
    public WaylandVirtualPointer virtualPointer() {
        return virtualPointer;
    }

    @Override
    public LinuxKeyRepeat keyRepeat() {
        return seat.keyRepeat();
    }

    @Override
    public LinuxActiveWindow activeWindow() {
        return activeWindow;
    }

    @Override
    public Rectangle activeWindowRectangle() {
        if (activeWindow == null)
            return null;
        for (LinuxAppWindow window : windows())
            if (window.active())
                return window.frameRectangle();
        return null;
    }

    /** niri 26.04 does not tell where a tiled window is. */
    @Override
    public List<LinuxAppWindow> windows() {
        Map<String, JsonObject> outputByName = new HashMap<>();
        for (Map.Entry<String, JsonElement> entry :
                niriConnection.request("Outputs").getAsJsonObject().entrySet())
            outputByName.put(entry.getKey(), entry.getValue().getAsJsonObject());
        Map<Long, JsonObject> outputByShownWorkspaceId = new HashMap<>();
        for (JsonElement element : niriConnection.request("Workspaces").getAsJsonArray()) {
            JsonObject workspace = element.getAsJsonObject();
            if (workspace.get("is_active").getAsBoolean() && !workspace.get("output").isJsonNull())
                outputByShownWorkspaceId.put(workspace.get("id").getAsLong(),
                        outputByName.get(workspace.get("output").getAsString()));
        }
        List<JsonObject> shownWindows = new ArrayList<>();
        for (JsonElement element : niriConnection.request("Windows").getAsJsonArray()) {
            JsonObject window = element.getAsJsonObject();
            if (!window.get("workspace_id").isJsonNull() &&
                outputByShownWorkspaceId.containsKey(window.get("workspace_id").getAsLong()) &&
                !window.getAsJsonObject("layout").get("tile_pos_in_workspace_view").isJsonNull())
                shownWindows.add(window);
        }
        shownWindows.sort(Comparator
                .comparing((JsonObject window) -> !window.get("is_floating").getAsBoolean())
                .thenComparing(window -> !window.get("is_focused").getAsBoolean()));
        List<LinuxAppWindow> windows = new ArrayList<>();
        for (JsonObject window : shownWindows) {
            JsonObject logicalOutput =
                    outputByShownWorkspaceId.get(window.get("workspace_id").getAsLong())
                                            .getAsJsonObject("logical");
            JsonObject layout = window.getAsJsonObject("layout");
            JsonArray tilePosition = layout.getAsJsonArray("tile_pos_in_workspace_view");
            double tileX = logicalOutput.get("x").getAsInt() + tilePosition.get(0).getAsDouble();
            double tileY = logicalOutput.get("y").getAsInt() + tilePosition.get(1).getAsDouble();
            JsonArray tileSize = layout.getAsJsonArray("tile_size");
            JsonArray windowOffset = layout.getAsJsonArray("window_offset_in_tile");
            JsonArray windowSize = layout.getAsJsonArray("window_size");
            Rectangle frameRectangle = windowSystem.pixelRectangle(tileX, tileY,
                    tileSize.get(0).getAsDouble(), tileSize.get(1).getAsDouble());
            Rectangle contentRectangle = windowSystem.pixelRectangle(
                    tileX + windowOffset.get(0).getAsDouble(),
                    tileY + windowOffset.get(1).getAsDouble(), windowSize.get(0).getAsInt(),
                    windowSize.get(1).getAsInt());
            // niri does not tell the shadow.
            windows.add(new LinuxAppWindow(processId(window),
                    window.get("title").isJsonNull() ? "" : window.get("title").getAsString(),
                    window.get("is_focused").getAsBoolean(), frameRectangle, contentRectangle,
                    frameRectangle));
        }
        return windows;
    }

    private static Integer processId(JsonObject window) {
        return window.get("pid").isJsonNull() ? null : window.get("pid").getAsInt();
    }

}
