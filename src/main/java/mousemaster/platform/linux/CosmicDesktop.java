package mousemaster.platform.linux;

import mousemaster.keyboard.KeyboardLayout;
import mousemaster.platform.linux.WaylandConnection.EventListener;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class CosmicDesktop implements LinuxDesktop {

    private static final int toplevelEvent = 0;
    private static final int closedEvent = 0;
    private static final int titleEvent = 2;
    private static final int appIdEvent = 3;
    private static final int destroyRequest = 0;
    private static final int getCosmicToplevelRequest = 1;
    private static final int outputLeaveEvent = 5;
    private static final int stateEvent = 8;
    private static final int geometryEvent = 9;
    private static final int workspaceEnterEvent = 10;
    private static final int workspaceLeaveEvent = 11;
    private static final int getKeyboardLayoutRequest = 0;
    private static final int workspaceEvent = 1;
    private static final int workspaceStateEvent = 3;
    private static final int workspaceRemovedEvent = 5;
    private static final int activeWorkspaceState = 1;
    private static final int minimizedState = 1;
    private static final int activatedState = 2;
    private static final Pattern naturalScrollingPattern =
            Pattern.compile("natural_scroll: *Some\\((true|false)\\)");

    private final WaylandConnection connection;
    private final WaylandWindowSystem windowSystem;
    private final WaylandSeat seat;
    private final LinuxMousePositionReader mousePositionReader;
    private final WaylandDesktopCapture desktopCapture;
    private final LinuxClipboard clipboard;
    private final int toplevelInfo;
    /** The last window that became active is first. */
    private final List<TopLevelWindow> topLevelWindows = new ArrayList<>();
    private final Set<Integer> activeWorkspaces = new HashSet<>();
    private final Path inputSettingsPath;
    private int activeLayoutIndex;
    private KeyboardLayout activeKeyboardLayout;

    CosmicDesktop(WaylandConnection connection) {
        this.connection = connection;
        // The menus of COSMIC show below its overlay layer.
        windowSystem = new WaylandWindowSystem(connection, false, 0.25);
        seat = new WaylandSeat(connection);
        mousePositionReader = new WaylandMousePositionReader(windowSystem, seat);
        desktopCapture = new WaylandDesktopCapture(windowSystem);
        clipboard = new WaylandClipboard(connection, seat);
        String configurationDirectory = System.getenv("XDG_CONFIG_HOME");
        if (configurationDirectory == null || configurationDirectory.isEmpty())
            configurationDirectory = System.getProperty("user.home") + "/.config";
        inputSettingsPath = Path.of(configurationDirectory,
                "cosmic/com.system76.CosmicComp/v1/input_default");
        connection.bind("ext_workspace_manager_v1", 1, (eventCode, arguments) -> {
            if (eventCode == workspaceEvent)
                addWorkspace(arguments.getInt());
        });
        toplevelInfo = connection.bind("zcosmic_toplevel_info_v1", 3, EventListener.none);
        connection.bind("ext_foreign_toplevel_list_v1", 1, (eventCode, arguments) -> {
            if (eventCode == toplevelEvent)
                topLevelWindows.add(new TopLevelWindow(arguments.getInt()));
        });
        int keyboardLayoutManager =
                connection.bind("zcosmic_keyboard_layout_manager_v1", 1, EventListener.none);
        connection.request(keyboardLayoutManager, getKeyboardLayoutRequest,
                connection.newObject((eventCode, arguments) ->
                        activeLayoutIndex = arguments.getInt()), seat.keyboard());
        connection.waitForReplies();
        updateActiveKeyboardLayout();
    }

    private void addWorkspace(int workspace) {
        connection.addCompositorObject(workspace, (eventCode, arguments) -> {
            switch (eventCode) {
                case workspaceStateEvent -> {
                    if ((arguments.getInt() & activeWorkspaceState) != 0)
                        activeWorkspaces.add(workspace);
                    else
                        activeWorkspaces.remove(workspace);
                }
                case workspaceRemovedEvent -> activeWorkspaces.remove(workspace);
            }
        });
    }

    private final class TopLevelWindow {

        private final int foreignToplevel;
        private final int cosmicToplevel;
        private final Set<Integer> workspaces = new HashSet<>();
        private String title = "";
        private String appId;
        private boolean active;
        private boolean minimized;
        private int outputObject = WaylandConnection.noObject;
        private Rectangle logicalRectangleInOutput;

        TopLevelWindow(int foreignToplevel) {
            this.foreignToplevel = foreignToplevel;
            connection.addCompositorObject(foreignToplevel, this::foreignToplevelEvent);
            cosmicToplevel = connection.newObject(this::cosmicToplevelEvent);
            connection.request(toplevelInfo, getCosmicToplevelRequest, cosmicToplevel,
                    foreignToplevel);
        }

        private void foreignToplevelEvent(int eventCode, ByteBuffer arguments) {
            switch (eventCode) {
                case closedEvent -> {
                    topLevelWindows.remove(this);
                    connection.destroy(cosmicToplevel, destroyRequest);
                    connection.destroy(foreignToplevel, destroyRequest);
                }
                case titleEvent -> title = WaylandConnection.readString(arguments);
                case appIdEvent -> appId = WaylandConnection.readString(arguments);
            }
        }

        private void cosmicToplevelEvent(int eventCode, ByteBuffer arguments) {
            switch (eventCode) {
                case outputLeaveEvent -> {
                    if (arguments.getInt() == outputObject)
                        outputObject = WaylandConnection.noObject;
                }
                case stateEvent -> {
                    List<Integer> states = new ArrayList<>();
                    for (int stateCount = arguments.getInt() / Integer.BYTES; stateCount > 0;
                         stateCount--)
                        states.add(arguments.getInt());
                    minimized = states.contains(minimizedState);
                    boolean wasActive = active;
                    active = states.contains(activatedState);
                    if (active && !wasActive) {
                        topLevelWindows.remove(this);
                        topLevelWindows.addFirst(this);
                    }
                }
                case workspaceEnterEvent -> workspaces.add(arguments.getInt());
                case workspaceLeaveEvent -> workspaces.remove(arguments.getInt());
                case geometryEvent -> {
                    outputObject = arguments.getInt();
                    logicalRectangleInOutput = new Rectangle(arguments.getInt(),
                            arguments.getInt(), arguments.getInt(), arguments.getInt());
                }
            }
        }

        /** True also when COSMIC tells no workspace of the window. */
        boolean shown() {
            return !minimized && (workspaces.isEmpty() ||
                                  workspaces.stream().anyMatch(activeWorkspaces::contains));
        }

        /** Null when the window is on no screen. */
        Rectangle rectangle() {
            for (WaylandWindowSystem.Output output : windowSystem.outputs()) {
                if (output.object() != outputObject)
                    continue;
                Rectangle outputRectangle = output.logicalRectangle().rectangle();
                return windowSystem.pixelRectangle(
                        outputRectangle.x() + logicalRectangleInOutput.x(),
                        outputRectangle.y() + logicalRectangleInOutput.y(),
                        logicalRectangleInOutput.width(), logicalRectangleInOutput.height());
            }
            return null;
        }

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
    public boolean positionCoversOnlyPointerScreen() {
        return true;
    }

    /** COSMIC does not tell when its input settings change. */
    @Override
    public boolean naturalScrolling() {
        try {
            if (!Files.exists(inputSettingsPath))
                return false;
            Matcher matcher = naturalScrollingPattern.matcher(Files.readString(inputSettingsPath));
            return matcher.find() && matcher.group(1).equals("true");
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public LinuxKeyRepeat keyRepeat() {
        return seat.keyRepeat();
    }

    @Override
    public LinuxActiveWindow activeWindow() {
        for (TopLevelWindow topLevelWindow : topLevelWindows)
            if (topLevelWindow.active)
                return new LinuxActiveWindow(topLevelWindow.cosmicToplevel, null,
                        topLevelWindow.appId);
        return null;
    }

    @Override
    public Rectangle activeWindowRectangle() {
        for (TopLevelWindow topLevelWindow : topLevelWindows)
            if (topLevelWindow.active)
                return topLevelWindow.rectangle();
        return null;
    }

    @Override
    public List<LinuxAppWindow> windows() {
        List<LinuxAppWindow> windows = new ArrayList<>();
        for (TopLevelWindow topLevelWindow : topLevelWindows) {
            Rectangle rectangle = topLevelWindow.rectangle();
            if (!topLevelWindow.shown() || rectangle == null)
                continue;
            // COSMIC tells neither the border nor the shadow, nor the process.
            windows.add(new LinuxAppWindow(null, topLevelWindow.title, topLevelWindow.active,
                    rectangle, rectangle, rectangle));
        }
        return windows;
    }

}
