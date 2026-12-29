package mousemaster.platform.linux;

import com.sun.jna.Memory;
import com.sun.jna.NativeLong;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.NativeLongByReference;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.LongBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

final class X11Desktop implements LinuxDesktop, X11EventListener {

    private static final Logger logger = LoggerFactory.getLogger(X11Desktop.class);
    private static final Xlib x11 = Xlib.INSTANCE;
    private static final int newKeyboardXkbType = 0;
    private static final int mapXkbType = 1;
    private static final int stateXkbType = 2;
    private static final int controlsXkbType = 3;
    private static final int xkbTypeMask =
            1 << newKeyboardXkbType | 1 << mapXkbType | 1 << stateXkbType |
            1 << controlsXkbType;
    private static final int cursorChangeMask = 1;
    private static final int allWorkspaces = -1;
    private static final int iconicState = 3;
    private static final Duration compositorStartTimeout = Duration.ofSeconds(5);
    private static final Duration compositorPollInterval = Duration.ofMillis(100);
    /** picom owns the selection of the compositor a moment before it draws the windows. */
    private static final Duration compositorDrawDelay = Duration.ofSeconds(1);

    private record WindowInset(int left, int right, int top, int bottom) {
    }

    private final X11VirtualDevice virtualDevice;
    private final X11WindowSystem windowSystem = new X11WindowSystem();
    private final Pointer display = windowSystem.display();
    private final LinuxMousePositionReader mousePositionReader = windowSystem::readMousePosition;
    private final int xkbEventCode;
    private final int cursorChangeEventCode;
    private final NativeLong compositorSelection =
            windowSystem.atom("_NET_WM_CM_S" + x11.XDefaultScreen(display));
    private final NativeLong activeWindowProperty = windowSystem.atom("_NET_ACTIVE_WINDOW");
    private final NativeLong orderedWindowsProperty =
            windowSystem.atom("_NET_CLIENT_LIST_STACKING");
    private final NativeLong windowsProperty = windowSystem.atom("_NET_CLIENT_LIST");
    private final NativeLong mapStateProperty = windowSystem.atom("WM_STATE");
    private final NativeLong stateProperty = windowSystem.atom("_NET_WM_STATE");
    private final NativeLong hiddenState = windowSystem.atom("_NET_WM_STATE_HIDDEN");
    private final NativeLong workspaceProperty = windowSystem.atom("_NET_WM_DESKTOP");
    private final NativeLong activeWorkspaceProperty = windowSystem.atom("_NET_CURRENT_DESKTOP");
    private final NativeLong workspaceOriginsProperty = windowSystem.atom("_NET_DESKTOP_VIEWPORT");
    private final NativeLong titleProperty = windowSystem.atom("_NET_WM_NAME");
    private final NativeLong frameExtentsProperty = windowSystem.atom("_NET_FRAME_EXTENTS");
    private final NativeLong shadowExtentsProperty = windowSystem.atom("_GTK_FRAME_EXTENTS");
    private final X11ProcessReader processReader = new X11ProcessReader();
    private final X11DesktopCapture desktopCapture = new X11DesktopCapture(windowSystem);
    private final LinuxClipboard clipboard = new X11Clipboard(windowSystem);
    private XkbKeymap keymap;
    private int activeLayoutIndex;
    /** Null when we do not wait for a new compositor. */
    private Instant compositorDrawTime;
    private LinuxKeyRepeat keyRepeat;
    private LinuxActiveWindow activeWindow;
    private Rectangle cursorRectangle;

    X11Desktop(X11VirtualDevice virtualDevice) {
        this.virtualDevice = virtualDevice;
        virtualDevice.copyUserSettings();
        waitForCompositor();
        IntByReference eventBase = new IntByReference();
        x11.XkbQueryExtension(display, new IntByReference(), eventBase, new IntByReference(),
                new IntByReference(1), new IntByReference(0));
        xkbEventCode = eventBase.getValue();
        x11.XkbSelectEvents(display, Xlib.coreKeyboard, xkbTypeMask, xkbTypeMask);
        cursorChangeEventCode = windowSystem.firstXfixesEventCode() + 1;
        Xfixes.INSTANCE.XFixesSelectCursorInput(display, windowSystem.rootWindow(),
                new NativeLong(cursorChangeMask));
        windowSystem.addEventListener(this);
        readKeyboard();
        readActiveWindow();
        readCursorRectangle();
    }

    private void waitForCompositor() {
        Xfixes.INSTANCE.XFixesSelectSelectionInput(display, windowSystem.rootWindow(),
                compositorSelection, new NativeLong(
                        Xfixes.ownerChangeMask | Xfixes.ownerWindowDestroyedMask |
                        Xfixes.ownerClientClosedMask));
        Instant endTime = Instant.now().plus(compositorStartTimeout);
        while (x11.XGetSelectionOwner(display, compositorSelection).longValue() == 0) {
            if (Instant.now().isAfter(endTime))
                throw new IllegalStateException(
                        "X11 has no compositor: start one, picom for instance");
            try {
                Thread.sleep(compositorPollInterval);
            }
            catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    @Override
    public void eventReceived(Memory event) {
        int eventCode = event.getInt(0);
        if (eventCode == cursorChangeEventCode)
            readCursorRectangle();
        else if (eventCode == windowSystem.firstXfixesEventCode() &&
                 event.getNativeLong(56).equals(compositorSelection)) {
            boolean compositorRunning = event.getNativeLong(48).longValue() != 0;
            compositorDrawTime =
                    compositorRunning ? Instant.now().plus(compositorDrawDelay) : null;
            if (!compositorRunning)
                windowSystem.setCompositorRunning(false);
        }
        else if (eventCode == Xlib.propertyEventCode) {
            NativeLong changedProperty = event.getNativeLong(40);
            if (changedProperty.equals(activeWindowProperty))
                readActiveWindow();
        }
        else if (eventCode == xkbEventCode) {
            int xkbType = event.getInt(40);
            if (xkbType == stateXkbType)
                activeLayoutIndex = event.getInt(52);
            else
                readKeyboard();
        }
    }

    private void readKeyboard() {
        Pointer connection = Xcb.INSTANCE.xcb_connect(null, null);
        XkbcommonX11 xkb = XkbcommonX11.INSTANCE;
        xkb.xkb_x11_setup_xkb_extension(connection, (short) 1, (short) 0, 0, null, null, null,
                null);
        Pointer newKeymap = xkb.xkb_x11_keymap_new_from_device(XkbKeymap.context, connection,
                xkb.xkb_x11_get_core_keyboard_device_id(connection), 0);
        Xcb.INSTANCE.xcb_disconnect(connection);
        if (newKeymap == null && keymap == null)
            throw new IllegalStateException("Unable to read the keyboard layouts of X11");
        if (newKeymap == null) {
            logger.warn("Unable to read the new keyboard layouts of X11");
            return;
        }
        if (keymap != null)
            keymap.dispose();
        keymap = new XkbKeymap(newKeymap);
        Memory state = new Memory(18);
        x11.XkbGetState(display, Xlib.coreKeyboard, state);
        activeLayoutIndex = state.getByte(0);
        IntByReference delayMillis = new IntByReference();
        IntByReference intervalMillis = new IntByReference();
        x11.XkbGetAutoRepeatRate(display, Xlib.coreKeyboard, delayMillis, intervalMillis);
        keyRepeat = new LinuxKeyRepeat(Duration.ofMillis(delayMillis.getValue()),
                Duration.ofMillis(intervalMillis.getValue()));
    }

    private void readActiveWindow() {
        long[] windows = propertyValues(windowSystem.rootWindow(), activeWindowProperty);
        // When no window is active, qtile gives the root window.
        if (windows.length == 0 || windows[0] == 0 ||
            windows[0] == windowSystem.rootWindow().longValue()) {
            activeWindow = null;
            return;
        }
        activeWindow = new LinuxActiveWindow(windows[0],
                processReader.processId(new NativeLong(windows[0])));
    }

    private long[] propertyValues(NativeLong window, NativeLong property) {
        byte[] bytes = X11WindowSystem.readProperty(display, window, property, false).bytes();
        LongBuffer valueBuffer =
                ByteBuffer.wrap(bytes).order(ByteOrder.nativeOrder()).asLongBuffer();
        long[] values = new long[valueBuffer.remaining()];
        valueBuffer.get(values);
        return values;
    }

    @Override
    public void update() {
        windowSystem.update();
        if (compositorDrawTime != null && Instant.now().isAfter(compositorDrawTime)) {
            compositorDrawTime = null;
            windowSystem.setCompositorRunning(true);
        }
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
        return keymap.keyboardLayout(activeLayoutIndex);
    }

    @Override
    public boolean naturalScrolling() {
        return virtualDevice.naturalScrolling();
    }

    @Override
    public LinuxKeyRepeat keyRepeat() {
        return keyRepeat;
    }

    @Override
    public LinuxActiveWindow activeWindow() {
        return activeWindow;
    }

    @Override
    public LinuxCapturedImage capture(Screen screen) {
        return desktopCapture.capture(screen);
    }

    @Override
    public LinuxClipboard clipboard() {
        return clipboard;
    }

    @Override
    public Rectangle activeWindowRectangle() {
        if (activeWindow == null)
            return null;
        NativeLong window = new NativeLong(activeWindow.id());
        return frameRectangle(window, rectangleWithShadow(window));
    }

    private void readCursorRectangle() {
        Pointer image = Xfixes.INSTANCE.XFixesGetCursorImage(display);
        if (image == null)
            return;
        int width = image.getShort(4);
        int height = image.getShort(6);
        int[] pixels = Arrays.stream(image.getPointer(24).getLongArray(0, width * height))
                             .mapToInt(pixel -> (int) pixel).toArray();
        Rectangle drawnRectangle = new LinuxCursorImage(width, height, image.getShort(8),
                image.getShort(10), pixels).drawnRectangle();
        // An app hides the cursor with an empty image, for example while the user types.
        if (!drawnRectangle.isEmpty())
            cursorRectangle = drawnRectangle;
        x11.XFree(image);
    }

    @Override
    public Rectangle cursorRectangle() {
        return cursorRectangle;
    }

    @Override
    public List<LinuxAppWindow> windows() {
        List<LinuxAppWindow> windows = new ArrayList<>();
        for (NativeLong window : orderedWindows()) {
            X11WindowSystem.Window appWindow = windowSystem.window(window);
            if (appWindow == null || !appWindow.visible() || minimizedOrInOtherWorkspace(window))
                continue;
            Integer processId = processReader.processId(window);
            if (processId == null)
                continue;
            String title = new String(
                    X11WindowSystem.readProperty(display, window, titleProperty, false).bytes(),
                    StandardCharsets.UTF_8);
            boolean active = activeWindow != null && activeWindow.id() == window.longValue();
            Rectangle rectangleWithShadow = rectangleWithShadow(window);
            windows.addFirst(new LinuxAppWindow(processId, title, active,
                    frameRectangle(window, rectangleWithShadow).intersection(
                            rectangleWithInset(inputRectangle(window, rectangleWithShadow),
                                    windowInset(window, frameExtentsProperty))),
                    rectangleWithoutInset(rectangleWithShadow,
                            windowInset(window, shadowExtentsProperty)),
                    rectangleWithShadow));
        }
        return windows;
    }

    /** The last window is on top. */
    private List<NativeLong> orderedWindows() {
        long[] windows = propertyValues(windowSystem.rootWindow(), orderedWindowsProperty);
        if (windows.length != 0)
            return Arrays.stream(windows).mapToObj(NativeLong::new).toList();
        // dwm, LeftWM and spectrwm do not tell the order.
        Map<NativeLong, NativeLong> windowByTopLevelWindow = new HashMap<>();
        for (long id : propertyValues(windowSystem.rootWindow(), windowsProperty)) {
            NativeLong window = new NativeLong(id);
            windowByTopLevelWindow.put(windowSystem.topLevelWindow(window), window);
        }
        return windowSystem.topLevelWindows().stream().map(windowByTopLevelWindow::get)
                           .filter(Objects::nonNull).toList();
    }

    /** A large part of a window, for example of a dock, can be transparent to clicks. */
    private Rectangle inputRectangle(NativeLong window, Rectangle windowRectangle) {
        IntByReference rectangleCount = new IntByReference();
        Pointer rectangles = Xext.INSTANCE.XShapeGetRectangles(display, window, Xext.inputShape,
                rectangleCount, new IntByReference());
        if (rectangles == null)
            return new Rectangle(windowRectangle.x(), windowRectangle.y(), 0, 0);
        List<Rectangle> inputRectangles = new ArrayList<>();
        for (int index = 0; index < rectangleCount.getValue(); index++) {
            Pointer rectangle = rectangles.share(8L * index);
            inputRectangles.add(new Rectangle(windowRectangle.x() + rectangle.getShort(0),
                    windowRectangle.y() + rectangle.getShort(2),
                    Short.toUnsignedInt(rectangle.getShort(4)),
                    Short.toUnsignedInt(rectangle.getShort(6))));
        }
        x11.XFree(rectangles);
        return Rectangle.union(inputRectangles);
    }

    /** To X11, such a window can still be visible. */
    private boolean minimizedOrInOtherWorkspace(NativeLong window) {
        long[] workspaces = propertyValues(window, workspaceProperty);
        long[] activeWorkspaces =
                propertyValues(windowSystem.rootWindow(), activeWorkspaceProperty);
        if (workspaces.length != 0 && activeWorkspaces.length != 0 &&
            (int) workspaces[0] != allWorkspaces && workspaces[0] != activeWorkspaces[0] &&
            onSameScreen(workspaces[0], activeWorkspaces[0]))
            return true;
        long[] mapStates = propertyValues(window, mapStateProperty);
        if (mapStates.length != 0 && mapStates[0] == iconicState)
            return true;
        return Arrays.stream(propertyValues(window, stateProperty))
                     .anyMatch(state -> state == hiddenState.longValue());
    }

    /** With i3, bspwm or awesome, each screen shows a workspace of its own. */
    private boolean onSameScreen(long workspace, long otherWorkspace) {
        long[] origins = propertyValues(windowSystem.rootWindow(), workspaceOriginsProperty);
        // Some window managers do not tell the origin of each workspace.
        if (Math.max(workspace, otherWorkspace) >= origins.length / 2)
            return false;
        int start = 2 * (int) workspace;
        int otherStart = 2 * (int) otherWorkspace;
        return origins[start] == origins[otherStart] &&
               origins[start + 1] == origins[otherStart + 1];
    }

    private Rectangle frameRectangle(NativeLong window, Rectangle rectangleWithShadow) {
        return rectangleWithoutInset(rectangleWithInset(rectangleWithShadow,
                windowInset(window, frameExtentsProperty)),
                windowInset(window, shadowExtentsProperty));
    }

    private Rectangle rectangleWithShadow(NativeLong window) {
        IntByReference x = new IntByReference();
        IntByReference y = new IntByReference();
        IntByReference width = new IntByReference();
        IntByReference height = new IntByReference();
        x11.XGetGeometry(display, window, new NativeLongByReference(), new IntByReference(),
                new IntByReference(), width, height, new IntByReference(), new IntByReference());
        x11.XTranslateCoordinates(display, window, windowSystem.rootWindow(), 0, 0, x, y,
                new NativeLongByReference());
        return new Rectangle(x.getValue(), y.getValue(), width.getValue(), height.getValue());
    }

    private WindowInset windowInset(NativeLong window, NativeLong property) {
        long[] values = propertyValues(window, property);
        return values.length < 4 ? new WindowInset(0, 0, 0, 0) :
                new WindowInset((int) values[0], (int) values[1], (int) values[2],
                        (int) values[3]);
    }

    private static Rectangle rectangleWithInset(Rectangle rectangle, WindowInset windowInset) {
        return new Rectangle(rectangle.x() - windowInset.left, rectangle.y() - windowInset.top,
                rectangle.width() + windowInset.left + windowInset.right,
                rectangle.height() + windowInset.top + windowInset.bottom);
    }

    private static Rectangle rectangleWithoutInset(Rectangle rectangle, WindowInset windowInset) {
        return new Rectangle(rectangle.x() + windowInset.left, rectangle.y() + windowInset.top,
                rectangle.width() - windowInset.left - windowInset.right,
                rectangle.height() - windowInset.top - windowInset.bottom);
    }

}
