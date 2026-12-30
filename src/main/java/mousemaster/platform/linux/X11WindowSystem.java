package mousemaster.platform.linux;

import com.sun.jna.Memory;
import com.sun.jna.NativeLong;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.NativeLongByReference;
import com.sun.jna.ptr.PointerByReference;
import io.qt.gui.QImage;
import mousemaster.qt.WindowSurface;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;
import mousemaster.screen.ScreenManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

final class X11WindowSystem implements LinuxWindowSystem {

    private static final Logger logger = LoggerFactory.getLogger(X11WindowSystem.class);

    private static final Xlib x11 = Xlib.INSTANCE;
    private static final int trueColor = 4;
    private static final int allocNone = 0;
    private static final int backgroundPixelMask = 1 << 1;
    private static final int borderPixelMask = 1 << 3;
    private static final int overrideRedirectMask = 1 << 9;
    private static final int eventMaskMask = 1 << 11;
    private static final int colormapMask = 1 << 13;
    private static final int atomType = 4;
    private static final int cardinalType = 6;
    private static final int stringType = 31;
    private static final int classProperty = 67;
    private static final int viewable = 2;
    private static final int screenChangeMask = 1;
    private static final long fullOpacity = 0xffffffffL;

    /** Kept, because Xlib calls it for as long as the process runs. */
    private static final Xlib.ErrorHandler errorHandler = (errorDisplay, event) -> {
        logger.warn("X11 error " + (event.getByte(32) & 0xff) + " of the request " +
                    (event.getByte(33) & 0xff));
        return 0;
    };

    private final Pointer display = openDisplay();
    private final NativeLong rootWindow;
    private final Pointer visual;
    private final NativeLong colormap;
    private final NativeLong opacityProperty;
    private final NativeLong resourcesProperty;
    private final NativeLong managerMessage;
    private final X11SettingsReader settingsReader = new X11SettingsReader(display);
    private final int screenChangeEventCode;
    private final int firstXfixesEventCode;
    private final Memory nextEvent = new Memory(Xlib.eventSize);
    private final Set<NativeLong> ownWindows = new HashSet<>();
    private final List<X11EventListener> eventListeners = new ArrayList<>();
    private final List<X11Surface> surfaces = new ArrayList<>();
    private Map<Screen, String> nameByScreen = Map.of();
    /** Can be larger than all the screens. */
    private Rectangle rootWindowRectangle;
    private boolean compositorRunning = true;
    /** The first window is on top. */
    private NativeLong[] orderedWindows;
    private int gtkScale;
    private double logicalWidthOfAllScreens;

    X11WindowSystem() {
        rootWindow = x11.XDefaultRootWindow(display);
        Memory visualInfo = new Memory(64);
        if (x11.XMatchVisualInfo(display, x11.XDefaultScreen(display), 32, trueColor,
                visualInfo) == 0)
            throw new IllegalStateException("The X11 display has no transparent windows");
        visual = visualInfo.getPointer(0);
        colormap = x11.XCreateColormap(display, rootWindow, visual, allocNone);
        opacityProperty = atom("_NET_WM_WINDOW_OPACITY");
        resourcesProperty = atom("RESOURCE_MANAGER");
        managerMessage = atom("MANAGER");
        x11.XSelectInput(display, rootWindow,
                new NativeLong(Xlib.structureNotifyMask | Xlib.propertyChangeMask));
        IntByReference eventBase = new IntByReference();
        Xrandr.INSTANCE.XRRQueryExtension(display, eventBase, new IntByReference());
        screenChangeEventCode = eventBase.getValue();
        Xrandr.INSTANCE.XRRSelectInput(display, rootWindow, screenChangeMask);
        Xfixes.INSTANCE.XFixesQueryExtension(display, eventBase, new IntByReference());
        firstXfixesEventCode = eventBase.getValue();
        readScreens();
    }

    static Pointer openDisplay() {
        Pointer display = x11.XOpenDisplay(null);
        if (display == null)
            throw new IllegalStateException("Unable to connect to the X11 display");
        x11.XSetErrorHandler(errorHandler);
        return display;
    }

    Pointer display() {
        return display;
    }

    NativeLong rootWindow() {
        return rootWindow;
    }

    int firstXfixesEventCode() {
        return firstXfixesEventCode;
    }

    @Override
    public void update() {
        while (x11.XPending(display) != 0) {
            x11.XNextEvent(display, nextEvent);
            int eventCode = nextEvent.getInt(0);
            NativeLong propertyOrMessage = nextEvent.getNativeLong(40);
            // xrandr --setmonitor sends only the configure event of the root window. A program that
            // gives settings to the GTK apps sends a message when it starts.
            if (eventCode == screenChangeEventCode || eventCode == Xlib.configureEventCode ||
                eventCode == Xlib.clientMessageEventCode &&
                propertyOrMessage.equals(managerMessage) ||
                eventCode == Xlib.propertyEventCode &&
                (propertyOrMessage.equals(resourcesProperty) ||
                 propertyOrMessage.equals(settingsReader.settingsProperty())))
                readScreens();
            for (X11EventListener listener : eventListeners)
                listener.eventReceived(nextEvent);
        }
    }

    void addEventListener(X11EventListener listener) {
        eventListeners.add(listener);
    }

    boolean waitForEvent(NativeLong window, int eventCode, Memory event, Instant endTime) {
        x11.XFlush(display);
        while (!x11.XCheckTypedWindowEvent(display, window, eventCode, event)) {
            Duration remainingDuration = Duration.between(Instant.now(), endTime);
            if (remainingDuration.isNegative())
                return false;
            Libc.waitForInput(List.of(x11.XConnectionNumber(display)), remainingDuration);
        }
        return true;
    }

    NativeLong atom(String name) {
        return x11.XInternAtom(display, name, false);
    }

    /** The type is 0 when the window does not have the property. */
    record Property(NativeLong type, byte[] bytes) {
    }

    static Property readProperty(Pointer display, NativeLong window, NativeLong property,
                                 boolean delete) {
        NativeLongByReference type = new NativeLongByReference();
        IntByReference format = new IntByReference();
        NativeLongByReference valueCount = new NativeLongByReference();
        PointerByReference data = new PointerByReference();
        x11.XGetWindowProperty(display, window, property, new NativeLong(0),
                new NativeLong(Integer.MAX_VALUE / 4), delete ? 1 : 0, new NativeLong(0), type,
                format, valueCount, new NativeLongByReference(), data);
        if (data.getValue() == null)
            return new Property(type.getValue(), new byte[0]);
        // Xlib gives a value of 32 bits as a long.
        int valueSize = format.getValue() == 32 ? 8 : format.getValue() / 8;
        byte[] bytes = data.getValue().getByteArray(0,
                valueCount.getValue().intValue() * valueSize);
        x11.XFree(data.getValue());
        return new Property(type.getValue(), bytes);
    }

    Point readMousePosition() {
        IntByReference x = new IntByReference();
        IntByReference y = new IntByReference();
        x11.XQueryPointer(display, rootWindow, new NativeLongByReference(),
                new NativeLongByReference(), x, y, new IntByReference(), new IntByReference(),
                new IntByReference());
        return new Point(x.getValue(), y.getValue());
    }

    @Override
    public Set<Screen> screens() {
        return nameByScreen.keySet();
    }

    private void readScreens() {
        // X11 has one scale for all the screens. The resolution of the text gives it.
        double scale = 1;
        String resources =
                new String(readProperty(display, rootWindow, resourcesProperty, false).bytes(),
                        StandardCharsets.ISO_8859_1);
        for (String line : resources.split("\n"))
            if (line.matches("Xft\\.dpi:\\s*[1-9]\\d{0,3}(\\.\\d+)?\\s*"))
                scale = Double.parseDouble(line.substring("Xft.dpi:".length()).strip()) / 96;
        Map<String, Integer> gtkSettings = settingsReader.readIntegers();
        gtkScale = gtkSettings.getOrDefault("Gdk/WindowScalingFactor", 1);
        // Xfce does not multiply the resolution of the text by the scale of its windows.
        if (!gtkSettings.containsKey("Gdk/UnscaledDPI"))
            scale *= gtkScale;
        IntByReference monitorCount = new IntByReference();
        Pointer monitors =
                Xrandr.INSTANCE.XRRGetMonitors(display, rootWindow, true, monitorCount);
        Map<Screen, String> newNameByScreen = new HashMap<>();
        for (int index = 0; index < monitorCount.getValue(); index++) {
            Pointer monitor = monitors.share(56L * index);
            Screen screen = new Screen(new Rectangle(monitor.getInt(20), monitor.getInt(24),
                    monitor.getInt(28), monitor.getInt(32)), 96, scale);
            Pointer name = x11.XGetAtomName(display, monitor.getNativeLong(0));
            newNameByScreen.put(screen, name.getString(0));
            x11.XFree(name);
        }
        Xrandr.INSTANCE.XRRFreeMonitors(monitors);
        // Screens that show the same picture can have different sizes.
        List<Screen> smallerScreens = newNameByScreen.keySet().stream().filter(
                screen -> newNameByScreen.keySet().stream().anyMatch(
                        otherScreen -> !otherScreen.equals(screen) &&
                                       otherScreen.rectangle().contains(screen.rectangle())))
                                                     .toList();
        smallerScreens.forEach(newNameByScreen::remove);
        if (!newNameByScreen.isEmpty() && !newNameByScreen.equals(nameByScreen)) {
            nameByScreen = newNameByScreen;
            logger.debug("Screens " + nameByScreen.keySet());
        }
        rootWindowRectangle = window(rootWindow).rectangle();
    }

    @Override
    public String name(Screen screen) {
        return nameByScreen.get(screen);
    }

    @Override
    public WindowSurface createSurface() {
        X11Surface surface = new X11Surface();
        surfaces.add(surface);
        return surface;
    }

    @Override
    public boolean showingWindows(Screen screen) {
        return !visibleSurfaces(screen).isEmpty();
    }

    private List<X11Surface> visibleSurfaces(Screen screen) {
        return surfaces.stream().filter(surface -> surface.visible &&
                                                   surface.rectangle.equals(screen.rectangle()))
                       .toList();
    }

    @Override
    public void hideWindows(Screen screen) {
        for (X11Surface surface : visibleSurfaces(screen))
            x11.XUnmapWindow(display, surface.window);
        x11.XSync(display, false);
    }

    @Override
    public void showWindows(Screen screen) {
        visibleSurfaces(screen).forEach(X11Surface::show);
        x11.XFlush(display);
    }

    /** Without a compositor, X11 shows our transparent windows black. */
    void setCompositorRunning(boolean compositorRunning) {
        if (compositorRunning != this.compositorRunning)
            logger.info(compositorRunning ? "Showing our windows: X11 has a compositor again" :
                    "Hiding our windows: X11 has no compositor");
        this.compositorRunning = compositorRunning;
        for (X11Surface surface : surfaces)
            if (!compositorRunning)
                x11.XUnmapWindow(display, surface.window);
            else if (surface.visible)
                surface.show();
        x11.XFlush(display);
    }

    @Override
    public void orderSurfaces(List<WindowSurface> orderedSurfaces) {
        orderedWindows = orderedSurfaces.reversed().stream()
                                        .map(surface -> ((X11Surface) surface).window)
                                        .toArray(NativeLong[]::new);
        raiseWindows();
        x11.XFlush(display);
    }

    @Override
    public void raiseSurfaces() {
        if (surfaces.stream().noneMatch(surface -> surface.visible))
            return;
        raiseWindows();
        x11.XFlush(display);
    }

    private void raiseWindows() {
        x11.XRaiseWindow(display, orderedWindows[0]);
        x11.XRestackWindows(display, orderedWindows, orderedWindows.length);
    }

    @Override
    public Point positionInAllScreens(Point pixelPoint) {
        return new Point(pixelPoint.x() / rootWindowRectangle.width(),
                pixelPoint.y() / rootWindowRectangle.height());
    }

    @Override
    public Point pixelPointOfPositionInAllScreens(Point positionInAllScreens) {
        return new Point(positionInAllScreens.x() * rootWindowRectangle.width(),
                positionInAllScreens.y() * rootWindowRectangle.height());
    }

    @Override
    public Point positionInScreen(Point pixelPoint) {
        Rectangle screenRectangle = ScreenManager.nearestScreenContaining(screens(), pixelPoint.x(),
                pixelPoint.y()).rectangle();
        return new Point((pixelPoint.x() - screenRectangle.x()) / screenRectangle.width(),
                (pixelPoint.y() - screenRectangle.y()) / screenRectangle.height());
    }

    void setLogicalWidthOfAllScreens(double logicalWidthOfAllScreens) {
        this.logicalWidthOfAllScreens = logicalWidthOfAllScreens;
    }

    @Override
    public Rectangle pixelRectangle(double logicalX, double logicalY, double logicalWidth,
                                    double logicalHeight) {
        double scale = rectangleOfAllScreens().width() / logicalWidthOfAllScreens;
        return Rectangle.rounded(logicalX * scale, logicalY * scale,
                (logicalX + logicalWidth) * scale, (logicalY + logicalHeight) * scale);
    }

    @Override
    public Map<Screen, List<Double>> appScalesByScreen() {
        // The text of a GTK app can have a larger scale than its windows.
        return screens().stream().collect(Collectors.toMap(Function.identity(),
                screen -> List.of(screen.scale(), 1d, (double) gtkScale)));
    }

    Rectangle rectangleOfAllScreens() {
        return Rectangle.union(screens().stream().map(Screen::rectangle).toList());
    }

    NativeLong createWindow(int eventMask) {
        Memory attributes = new Memory(112);
        attributes.clear();
        attributes.setNativeLong(72, new NativeLong(eventMask));
        attributes.setInt(88, 1);
        attributes.setNativeLong(96, colormap);
        NativeLong window = x11.XCreateWindow(display, rootWindow, 0, 0, 1, 1, 0, 32,
                Xlib.inputOutput, visual,
                new NativeLong(backgroundPixelMask | borderPixelMask | overrideRedirectMask |
                               eventMaskMask | colormapMask), attributes);
        ownWindows.add(window);
        // The sample configuration of picom draws no blur and no shadow for such a window.
        Memory noShadow = new Memory(32);
        noShadow.clear();
        x11.XChangeProperty(display, window, atom("_GTK_FRAME_EXTENTS"),
                new NativeLong(cardinalType), 32, Xlib.replaceProperty, noShadow, 4);
        // KWin fades each override-redirect window in and out, except a utility window.
        Memory utilityType = new Memory(8);
        utilityType.setNativeLong(0, atom("_NET_WM_WINDOW_TYPE_UTILITY"));
        x11.XChangeProperty(display, window, atom("_NET_WM_WINDOW_TYPE"),
                new NativeLong(atomType), 32, Xlib.replaceProperty, utilityType, 1);
        Memory instanceAndClass = new Memory(2 * (LinuxVirtualInputDevice.name.length() + 1));
        instanceAndClass.setString(0, LinuxVirtualInputDevice.name);
        instanceAndClass.setString(instanceAndClass.size() / 2, LinuxVirtualInputDevice.name);
        x11.XChangeProperty(display, window, new NativeLong(classProperty),
                new NativeLong(stringType), 8, Xlib.replaceProperty, instanceAndClass,
                (int) instanceAndClass.size());
        return window;
    }

    void cover(NativeLong window, Rectangle rectangle) {
        // GNOME hides its top bar for a window that has the size of the screen.
        x11.XMoveResizeWindow(display, window, rectangle.x(), rectangle.y(), rectangle.width(),
                rectangle.height() + 1);
    }

    /** The last window is on top. */
    List<NativeLong> topLevelWindows() {
        PointerByReference children = new PointerByReference();
        IntByReference childCount = new IntByReference();
        x11.XQueryTree(display, rootWindow, new NativeLongByReference(),
                new NativeLongByReference(), children, childCount);
        if (children.getValue() == null)
            return List.of();
        List<NativeLong> windows = Arrays.stream(
                children.getValue().getLongArray(0, childCount.getValue()))
                                         .mapToObj(NativeLong::new).toList();
        x11.XFree(children.getValue());
        return windows;
    }

    /** The frame that the window manager put around the window, or the window without a frame. */
    NativeLong topLevelWindow(NativeLong window) {
        NativeLongByReference parent = new NativeLongByReference();
        PointerByReference children = new PointerByReference();
        if (x11.XQueryTree(display, window, new NativeLongByReference(), parent, children,
                new IntByReference()) == 0)
            return window;
        if (children.getValue() != null)
            x11.XFree(children.getValue());
        return parent.getValue().equals(rootWindow) ? window :
                topLevelWindow(parent.getValue());
    }

    /** The rectangle includes the border. */
    record Window(NativeLong id, Rectangle rectangle, int borderWidth, Pointer visual, int depth,
                  boolean drawable, boolean visible) {
    }

    /** Null when the window is gone. */
    Window window(NativeLong id) {
        Memory attributes = new Memory(136);
        if (x11.XGetWindowAttributes(display, id, attributes) == 0)
            return null;
        int borderWidth = attributes.getInt(16);
        return new Window(id, new Rectangle(attributes.getInt(0), attributes.getInt(4),
                attributes.getInt(8) + 2 * borderWidth, attributes.getInt(12) + 2 * borderWidth),
                borderWidth, attributes.getPointer(24), attributes.getInt(20),
                attributes.getInt(40) == Xlib.inputOutput, attributes.getInt(92) == viewable);
    }

    boolean isOwnWindow(NativeLong window) {
        return ownWindows.contains(window);
    }

    private final class X11Surface implements WindowSurface {

        private final NativeLong window;
        private final Pointer graphicsContext;
        private Rectangle rectangle = new Rectangle(0, 0, 1, 1);
        private LinuxSharedImage sharedImage;
        private X11SharedMemory memory;
        private Pointer image;
        private boolean visible;

        X11Surface() {
            window = createWindow(0);
            graphicsContext = x11.XCreateGC(display, window, new NativeLong(0), null);
            NativeLong emptyRegion = Xfixes.INSTANCE.XFixesCreateRegion(display, null, 0);
            Xfixes.INSTANCE.XFixesSetWindowShapeRegion(display, window, Xext.inputShape, 0, 0,
                    emptyRegion);
            Xfixes.INSTANCE.XFixesDestroyRegion(display, emptyRegion);
        }

        @Override
        public void cover(Screen screen) {
            if (screen.rectangle().equals(rectangle))
                return;
            createImage(screen.rectangle());
            X11WindowSystem.this.cover(window, rectangle);
            x11.XFlush(display);
        }

        private void createImage(Rectangle screenRectangle) {
            X11SharedMemory screenMemory = new X11SharedMemory(display,
                    4L * screenRectangle.width() * screenRectangle.height());
            disposeImage();
            rectangle = screenRectangle;
            memory = screenMemory;
            image = memory.createImage(visual, 32, rectangle.width(), rectangle.height());
            sharedImage =
                    new LinuxSharedImage(memory.pixels(), rectangle.width(), rectangle.height());
        }

        private void disposeImage() {
            if (memory == null)
                return;
            x11.XFree(image);
            memory.dispose();
            memory = null;
        }

        @Override
        public void releaseImage() {
            if (!visible)
                disposeImage();
        }

        @Override
        public void draw(QImage source, List<Rectangle> changedRectangles) {
            if (memory == null)
                createImage(rectangle);
            // The X server can still read the pixels of the last draw.
            x11.XSync(display, false);
            List<Rectangle> drawnRectangles = visible ? changedRectangles :
                    List.of(new Rectangle(0, 0, rectangle.width(), rectangle.height()));
            sharedImage.copy(source, drawnRectangles);
            if (!visible) {
                visible = true;
                show();
            }
            else
                for (Rectangle drawnRectangle : drawnRectangles)
                    putImage(drawnRectangle);
            x11.XFlush(display);
        }

        private void show() {
            if (!compositorRunning)
                return;
            raiseWindows();
            x11.XMapWindow(display, window);
            putImage(new Rectangle(0, 0, rectangle.width(), rectangle.height()));
        }

        private void putImage(Rectangle drawnRectangle) {
            Xext.INSTANCE.XShmPutImage(display, window, graphicsContext, image,
                    drawnRectangle.x(), drawnRectangle.y(), drawnRectangle.x(),
                    drawnRectangle.y(), drawnRectangle.width(), drawnRectangle.height(), false);
        }

        @Override
        public void setOpacity(double opacity) {
            Memory value = new Memory(8);
            value.setLong(0, Math.round(opacity * fullOpacity));
            x11.XChangeProperty(display, window, opacityProperty, new NativeLong(cardinalType),
                    32, Xlib.replaceProperty, value, 1);
            x11.XFlush(display);
        }

        @Override
        public void hide() {
            visible = false;
            x11.XUnmapWindow(display, window);
            x11.XFlush(display);
        }

    }

}
