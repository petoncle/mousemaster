package mousemaster.platform.linux;

import mousemaster.keyboard.KeyboardLayout;
import mousemaster.platform.linux.DbusConnection.DbusException;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

final class GnomeDesktop implements LinuxDesktop {

    private static final Logger logger = LoggerFactory.getLogger(GnomeDesktop.class);

    static final String shellService = "org.gnome.Shell";
    static final String extensionInterface = "mousemaster.GnomeExtension";
    static final String extensionPath = "/mousemaster";

    /** The name is for example fr, or fr+oss for a variant. */
    private record LayoutSource(String name, String options) {
    }

    private final DbusConnection dbusConnection = DbusConnection.openSessionBus();
    /** For the clipboard, and for our windows when the extension cannot place them. */
    private final X11WindowSystem x11WindowSystem = new X11WindowSystem();
    /**
     * GNOME draws the X11 windows at a whole scale and shrinks them on a screen with a scale such
     * as 1.5. Our Wayland windows are sharp, but only the extension can put them above the apps.
     */
    private final LinuxWindowSystem windowSystem;
    private final LinuxCompositorWindowReader windowReader;
    private final LinuxMousePositionReader mousePositionReader;
    private final LinuxClipboard clipboard = new X11Clipboard(x11WindowSystem);
    private final WaylandConnection waylandConnection;
    private final LinuxSettingsPortal settingsPortal;
    private final WaylandSeat seat;
    private final MutterDesktopCapture desktopCapture;
    private final Map<LayoutSource, KeyboardLayout> keyboardLayoutBySource = new HashMap<>();
    /** Empty when the extension does not tell it. */
    private String activeLayoutName = "";

    GnomeDesktop(WaylandConnection waylandConnection, LinuxSettingsPortal settingsPortal) {
        this.waylandConnection = waylandConnection;
        this.settingsPortal = settingsPortal;
        settingsPortal.waitForSettings();
        seat = new WaylandSeat(waylandConnection);
        windowSystem = extensionPlacesOverlay() ?
                new WaylandWindowSystem(waylandConnection, this::placeOverlay, 0) :
                x11WindowSystem;
        windowReader = new LinuxCompositorWindowReader(windowSystem);
        mousePositionReader =
                new GnomeMousePositionReader(dbusConnection, x11WindowSystem, windowSystem);
        desktopCapture = new MutterDesktopCapture(dbusConnection, windowSystem);
        dbusConnection.addSignalListener(extensionInterface, "windowsChanged",
                message -> readWindows(message.body()));
        dbusConnection.addSignalListener(extensionInterface, "keyboardLayoutChanged",
                message -> activeLayoutName = (String) message.body().getFirst());
        try {
            readWindows(dbusConnection.call(shellService, extensionPath, extensionInterface,
                    "windows", ""));
            activeLayoutName = (String) dbusConnection.call(shellService, extensionPath,
                    extensionInterface, "keyboardLayout", "").getFirst();
        }
        catch (DbusException e) {
            logger.warn("The active app and the UI hints need the GNOME extension of " +
                        "mousemaster, which is not enabled: " + e.getMessage());
        }
    }

    private boolean extensionPlacesOverlay() {
        try {
            return (Boolean) dbusConnection.call(shellService, extensionPath, extensionInterface,
                    "placesOverlay", "").getFirst();
        }
        catch (DbusException e) {
            return false;
        }
    }

    private boolean placeOverlay(String tag, String outputName) {
        try {
            dbusConnection.call(shellService, extensionPath, extensionInterface, "placeOverlay",
                    "ss", tag, outputName);
            return true;
        }
        catch (DbusException e) {
            logger.warn("The GNOME extension of mousemaster cannot place our window: " +
                        e.getMessage());
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    private void readWindows(List<Object> widthAndWindows) {
        x11WindowSystem.setLogicalWidthOfAllScreens((Double) widthAndWindows.getFirst());
        windowReader.read((List<List<?>>) widthAndWindows.getLast());
    }

    @Override
    public List<LinuxAppWindow> windows() {
        return windowReader.windows();
    }

    @Override
    public LinuxClipboard clipboard() {
        return clipboard;
    }

    @Override
    public void update() {
        x11WindowSystem.update();
        waylandConnection.dispatchEvents();
        dbusConnection.dispatchMessages();
        desktopCapture.update();
    }

    @Override
    public LinuxWindowSystem windowSystem() {
        return windowSystem;
    }

    @Override
    public LinuxMousePositionReader mousePositionReader() {
        return mousePositionReader;
    }

    /**
     * The index of the active layout in the keymap of GNOME also depends on the language of the
     * system, so we make the layout from its name.
     */
    @Override
    public KeyboardLayout activeKeyboardLayout() {
        String layoutName =
                activeLayoutName.isEmpty() ? mostRecentLayoutName() : activeLayoutName;
        if (layoutName == null)
            return seat.keymap().keyboardLayout(0);
        String options = inputSetting("xkb-options").stream().map(String::valueOf)
                                                    .collect(Collectors.joining(","));
        return keyboardLayoutBySource.computeIfAbsent(new LayoutSource(layoutName, options),
                this::createKeyboardLayout);
    }

    /**
     * GNOME does not update mru-sources when the active layout changes with the active window, or
     * when the user removes the active layout.
     */
    private String mostRecentLayoutName() {
        List<?> sources = inputSetting("sources");
        // An input method keeps the layout that was active before it.
        return Stream.concat(inputSetting("mru-sources").stream().filter(sources::contains),
                             sources.stream())
                     .map(source -> (List<?>) source)
                     .filter(typeAndName -> typeAndName.getFirst().equals("xkb"))
                     .map(typeAndName -> (String) typeAndName.getLast())
                     .findFirst().orElse(null);
    }

    @Override
    public boolean naturalScrolling() {
        return Boolean.TRUE.equals(
                settingsPortal.value(LinuxSettingsPortal.mouseNamespace, "natural-scroll"));
    }

    private List<?> inputSetting(String name) {
        return settingsPortal.value(LinuxSettingsPortal.inputSourcesNamespace, name)
                       instanceof List<?> values ? values : List.of();
    }

    private KeyboardLayout createKeyboardLayout(LayoutSource source) {
        String[] layoutAndVariant = source.name.split("\\+");
        XkbKeymap keymap = XkbKeymap.keymapOfLayout(layoutAndVariant[0],
                layoutAndVariant.length == 1 ? null : layoutAndVariant[1], source.options);
        if (keymap == null)
            return seat.keymap().keyboardLayout(0);
        KeyboardLayout keyboardLayout = keymap.keyboardLayout(0);
        keymap.dispose();
        return keyboardLayout;
    }

    @Override
    public LinuxKeyRepeat keyRepeat() {
        return seat.keyRepeat();
    }

    @Override
    public LinuxActiveWindow activeWindow() {
        return windowReader.activeWindow();
    }

    @Override
    public LinuxCapturedImage capture(Screen screen) {
        return desktopCapture.capture(screen);
    }

    @Override
    public boolean capturedOverlayShowing(Screen screen) {
        return windowSystem.showingWindows(screen);
    }

    @Override
    public Rectangle activeWindowRectangle() {
        return windowReader.activeWindowRectangle();
    }

}
