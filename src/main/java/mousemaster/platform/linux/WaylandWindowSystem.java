package mousemaster.platform.linux;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import io.qt.core.QPoint;
import io.qt.core.QRect;
import io.qt.core.Qt;
import io.qt.gui.QImage;
import io.qt.gui.QPainter;
import mousemaster.platform.linux.WaylandConnection.EventListener;
import mousemaster.qt.WindowSurface;
import mousemaster.screen.LogicalRectangle;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;
import mousemaster.screen.ScreenManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.ByteBuffer;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

final class WaylandWindowSystem implements LinuxWindowSystem {

    private static final Logger logger = LoggerFactory.getLogger(WaylandWindowSystem.class);

    private static final int createSurfaceRequest = 0;
    private static final int createRegionRequest = 1;
    private static final int getSubsurfaceRequest = 1;
    private static final int createPoolRequest = 0;
    private static final int createBufferRequest = 0;
    private static final int destroyPoolRequest = 1;
    private static final int getViewportRequest = 1;
    private static final int setDestinationRequest = 2;
    private static final int getLayerSurfaceRequest = 0;
    private static final int getLogicalOutputRequest = 1;
    private static final int getAlphaModifierRequest = 1;
    private static final int setMultiplierRequest = 1;
    private static final int setAnchorRequest = 1;
    private static final int setExclusiveZoneRequest = 2;
    private static final int assignPopupRequest = 5;
    private static final int acknowledgeConfigureRequest = 6;
    private static final int destroyLayerSurfaceRequest = 7;
    private static final int setLayerRequest = 8;
    private static final int destroyRequest = 0;
    private static final int attachRequest = 1;
    private static final int setInputRegionRequest = 5;
    private static final int commitRequest = 6;
    private static final int damageBufferRequest = 9;
    private static final int placeAboveRequest = 2;
    private static final int setDesynchronizedRequest = 5;
    private static final int createPositionerRequest = 1;
    private static final int setPositionerSizeRequest = 1;
    private static final int setAnchorRectangleRequest = 2;
    private static final int getShellSurfaceRequest = 2;
    private static final int answerPingRequest = 3;
    private static final int getPopupRequest = 2;
    private static final int acknowledgeShellConfigureRequest = 4;
    private static final int getToplevelRequest = 1;
    private static final int setToplevelTagRequest = 1;
    private static final int geometryEvent = 0;
    private static final int modeEvent = 1;
    private static final int doneEvent = 2;
    private static final int logicalPositionEvent = 0;
    private static final int logicalSizeEvent = 1;
    private static final int logicalDoneEvent = 2;
    private static final int logicalNameEvent = 3;
    private static final int configureEvent = 0;
    private static final int toplevelCloseEvent = 1;
    static final int argbFormat = 0;
    private static final int topLayer = 2;
    private static final int overlayLayer = 3;
    private static final int allEdges = 15;
    private static final long fullOpacity = 0xffffffffL;
    /** Each scale is a multiple of 1/120. */
    private static final int scaleDenominator = 120;

    static final String layerShellInterface = "zwlr_layer_shell_v1";
    private static final Duration configureTimeout = Duration.ofSeconds(5);
    private static final Duration enterTimeout = Duration.ofMillis(200);

    private final WaylandConnection connection;
    private final int compositor;
    private final int subcompositor;
    private final int sharedMemory;
    private final int viewporter;
    private final int layerShell;
    private final int outputManager;
    /** Without it, each window applies its opacity to its pixels. */
    private final int alphaModifierManager;
    private final int shell;
    private final boolean menusCoverLayerSurfaces;
    /** Null when a layer surface covers each screen. */
    private final WaylandOverlayPlacer overlayPlacer;
    private final int toplevelTagManager;
    /** To the right and the bottom edge of each screen, in points. */
    private final double minMouseDistanceToEdge;
    private final Map<Integer, Output> outputByGlobalName = new LinkedHashMap<>();
    private Map<Output, Screen> screenByOutput = Map.of();
    private final Set<CoveringSurface> layerSurfaces = new HashSet<>();
    private List<WindowSurface> orderedSurfaces = List.of();
    /** They show again when their screen is back. */
    private final Set<Subsurface> closedSubsurfaces = new HashSet<>();

    /**
     * When the menus of the apps cover the layer surfaces, our windows go in a popup, which shows
     * above the menus that opened before it.
     */
    WaylandWindowSystem(WaylandConnection connection, boolean menusCoverLayerSurfaces,
                        double minMouseDistanceToEdge) {
        this(connection, menusCoverLayerSurfaces, null, minMouseDistanceToEdge);
    }

    /** For a desktop without layer surfaces: a window that the placer places covers each screen. */
    WaylandWindowSystem(WaylandConnection connection, WaylandOverlayPlacer overlayPlacer,
                        double minMouseDistanceToEdge) {
        this(connection, false, overlayPlacer, minMouseDistanceToEdge);
    }

    private WaylandWindowSystem(WaylandConnection connection, boolean menusCoverLayerSurfaces,
                                WaylandOverlayPlacer overlayPlacer, double minMouseDistanceToEdge) {
        this.connection = connection;
        this.menusCoverLayerSurfaces = menusCoverLayerSurfaces;
        this.overlayPlacer = overlayPlacer;
        this.minMouseDistanceToEdge = minMouseDistanceToEdge;
        compositor = connection.bind("wl_compositor", 4, EventListener.none);
        subcompositor = connection.bind("wl_subcompositor", 1, EventListener.none);
        sharedMemory = connection.bind("wl_shm", 1, EventListener.none);
        viewporter = connection.bind("wp_viewporter", 1, EventListener.none);
        layerShell = overlayPlacer == null ?
                connection.bind(layerShellInterface, 2, EventListener.none) :
                WaylandConnection.noObject;
        toplevelTagManager = overlayPlacer == null ? WaylandConnection.noObject :
                connection.bind("xdg_toplevel_tag_manager_v1", 1, EventListener.none);
        outputManager = connection.bind("zxdg_output_manager_v1", 2, EventListener.none);
        alphaModifierManager = connection.hasGlobal("wp_alpha_modifier_v1") ?
                connection.bind("wp_alpha_modifier_v1", 1, EventListener.none) :
                WaylandConnection.noObject;
        shell = connection.bind("xdg_wm_base", 1, this::answerPing);
        connection.addGlobalListener(new WaylandConnection.GlobalListener() {

            @Override
            public void globalAdded(WaylandConnection.Global global) {
                if (global.interfaceName().equals("wl_output"))
                    outputByGlobalName.put(global.name(), new Output(global));
            }

            @Override
            public void globalRemoved(WaylandConnection.Global global) {
                Output output = outputByGlobalName.remove(global.name());
                // The compositor closes a layer surface when its screen is gone, but not a window.
                if (overlayPlacer != null && output != null && output.coveringSurface != null)
                    output.coveringSurface.close();
                arrangeScreens();
            }

        });
        connection.waitForReplies();
        arrangeScreens();
    }

    private void answerPing(int eventCode, ByteBuffer arguments) {
        connection.request(shell, answerPingRequest, arguments.getInt());
    }

    WaylandConnection connection() {
        return connection;
    }

    Set<Output> outputs() {
        return screenByOutput.keySet();
    }

    Screen screen(Output output) {
        return screenByOutput.get(output);
    }

    Point pixelPoint(Point logicalPoint, Output output) {
        LogicalRectangle logicalRectangle = output.logicalRectangle();
        Screen screen = screenByOutput.get(output);
        return new Point(screen.rectangle().x() + Math.floor(
                pixelLength(logicalPoint.x() - logicalRectangle.rectangle().x(), screen)),
                screen.rectangle().y() + Math.floor(
                        pixelLength(logicalPoint.y() - logicalRectangle.rectangle().y(), screen)));
    }

    private static double pixelLength(double logicalLength, Screen screen) {
        // With a scale of 1.4, the product of the scale and a whole number is not exact.
        return logicalLength * scaleNumerator(screen) / scaleDenominator;
    }

    private static int scaleNumerator(Screen screen) {
        return (int) Math.round(scaleDenominator * screen.scale());
    }

    Output output(Screen screen) {
        for (Map.Entry<Output, Screen> entry : screenByOutput.entrySet())
            if (entry.getValue().equals(screen))
                return entry.getKey();
        throw new IllegalStateException("No output is " + screen);
    }

    @Override
    public Rectangle pixelRectangle(double logicalX, double logicalY, double logicalWidth,
                                    double logicalHeight) {
        Output output = nearestOutput(
                new Point(logicalX + logicalWidth / 2, logicalY + logicalHeight / 2));
        Screen screen = screenByOutput.get(output);
        double logicalXInScreen = logicalX - output.logicalRectangle().rectangle().x();
        double logicalYInScreen = logicalY - output.logicalRectangle().rectangle().y();
        return Rectangle.rounded(
                screen.rectangle().x() + pixelLength(logicalXInScreen, screen),
                screen.rectangle().y() + pixelLength(logicalYInScreen, screen),
                screen.rectangle().x() + pixelLength(logicalXInScreen + logicalWidth, screen),
                screen.rectangle().y() + pixelLength(logicalYInScreen + logicalHeight, screen));
    }

    Output nearestOutput(Point logicalPoint) {
        return screenByOutput.keySet().stream().min(Comparator.comparingDouble(
                output -> output.logicalRectangle().rectangle()
                                .squaredDistanceTo(logicalPoint.x(), logicalPoint.y())))
                             .orElseThrow();
    }

    @Override
    public Map<Screen, List<Double>> appScalesByScreen() {
        // KDE gives the X11 apps the largest scale of all the screens.
        return screens().stream().collect(Collectors.toMap(Function.identity(),
                screen -> List.of(screen.scale(), screen.scale() /
                                                  screens().stream().mapToDouble(Screen::scale)
                                                           .max().orElseThrow())));
    }

    private void arrangeScreens() {
        // A screen that comes back is last in the map, but gets its old pixels.
        List<Output> sizedOutputs =
                outputByGlobalName.values().stream().filter(Output::sizeKnown)
                                  .sorted(Comparator.comparingInt(
                                                  (Output output) -> output.logicalX)
                                                    .thenComparingInt(output -> output.logicalY))
                                  .toList();
        if (sizedOutputs.isEmpty())
            return;
        List<Rectangle> rectangles = LogicalRectangle.pixelRectangles(
                sizedOutputs.stream().map(Output::logicalRectangle).toList());
        Map<Output, Screen> newScreenByOutput = new LinkedHashMap<>();
        for (int index = 0; index < sizedOutputs.size(); index++)
            newScreenByOutput.put(sizedOutputs.get(index),
                    new Screen(rectangles.get(index), 96,
                            sizedOutputs.get(index).logicalRectangle().scale()));
        if (!newScreenByOutput.equals(screenByOutput))
            logger.debug("Screens " + newScreenByOutput.values());
        screenByOutput = newScreenByOutput;
        List<Subsurface> returningSubsurfaces =
                closedSubsurfaces.stream().filter(subsurface -> screenByOutput.containsValue(
                        subsurface.screen)).toList();
        returningSubsurfaces.forEach(closedSubsurfaces::remove);
        returningSubsurfaces.forEach(Subsurface::drawAgain);
    }

    @Override
    public void update() {
        connection.dispatchEvents();
    }

    @Override
    public Set<Screen> screens() {
        return Set.copyOf(screenByOutput.values());
    }

    @Override
    public WindowSurface createSurface() {
        return new Subsurface();
    }

    @Override
    public void orderSurfaces(List<WindowSurface> orderedSurfaces) {
        this.orderedSurfaces = List.copyOf(orderedSurfaces);
        for (Output output : outputByGlobalName.values())
            if (output.coveringSurface != null)
                output.coveringSurface.orderSubsurfaces();
    }

    @Override
    public Point positionInAllScreens(Point pixelPoint) {
        Point logicalPoint = logicalMousePoint(pixelPoint);
        Rectangle rectangleOfAllScreensInPoints = rectangleOfAllScreensInPoints();
        return new Point((logicalPoint.x() - rectangleOfAllScreensInPoints.x()) /
                         rectangleOfAllScreensInPoints.width(),
                (logicalPoint.y() - rectangleOfAllScreensInPoints.y()) /
                rectangleOfAllScreensInPoints.height());
    }

    @Override
    public Point pixelPointOfPositionInAllScreens(Point positionInAllScreens) {
        Rectangle rectangleOfAllScreensInPoints = rectangleOfAllScreensInPoints();
        Point logicalPoint = new Point(rectangleOfAllScreensInPoints.x() +
                                       positionInAllScreens.x() *
                                       rectangleOfAllScreensInPoints.width(),
                rectangleOfAllScreensInPoints.y() +
                positionInAllScreens.y() * rectangleOfAllScreensInPoints.height());
        return pixelPoint(logicalPoint, nearestOutput(logicalPoint));
    }

    private Rectangle rectangleOfAllScreensInPoints() {
        return Rectangle.union(screenByOutput.keySet().stream()
                                             .map(output -> output.logicalRectangle().rectangle())
                                             .toList());
    }

    @Override
    public Point positionInScreen(Point pixelPoint) {
        Point logicalPoint = logicalMousePoint(pixelPoint);
        Rectangle logicalRectangle = output(ScreenManager.nearestScreenContaining(screens(),
                pixelPoint.x(), pixelPoint.y())).logicalRectangle().rectangle();
        return new Point((logicalPoint.x() - logicalRectangle.x()) / logicalRectangle.width(),
                (logicalPoint.y() - logicalRectangle.y()) / logicalRectangle.height());
    }

    private Point logicalMousePoint(Point pixelPoint) {
        Screen screen = ScreenManager.nearestScreenContaining(screens(), pixelPoint.x(),
                pixelPoint.y());
        Rectangle screenRectangle = screen.rectangle();
        LogicalRectangle logicalRectangle = output(screen).logicalRectangle();
        return new Point(logicalRectangle.rectangle().x() +
                         Math.min((pixelPoint.x() - screenRectangle.x()) / screen.scale(),
                                 logicalRectangle.rectangle().width() - minMouseDistanceToEdge),
                logicalRectangle.rectangle().y() +
                Math.min((pixelPoint.y() - screenRectangle.y()) / screen.scale(),
                        logicalRectangle.rectangle().height() - minMouseDistanceToEdge));
    }

    @Override
    public String name(Screen screen) {
        return output(screen).name();
    }

    @Override
    public void hideWindows(Screen screen) {
        hideWindows(output(screen));
    }

    @Override
    public void showWindows(Screen screen) {
        showWindows(output(screen));
    }

    void hideWindows(Output output) {
        for (Subsurface subsurface : visibleSubsurfaces(output)) {
            connection.request(subsurface.surface, attachRequest, WaylandConnection.noObject, 0, 0);
            connection.request(subsurface.surface, commitRequest);
        }
    }

    void showWindows(Output output) {
        for (Subsurface subsurface : visibleSubsurfaces(output))
            subsurface.attachLastBuffer(List.of());
    }

    private static List<Subsurface> visibleSubsurfaces(Output output) {
        return output.coveringSurface == null ? List.of() : output.coveringSurface.subsurfaces;
    }

    @Override
    public boolean showingWindows(Screen screen) {
        return screenByOutput.containsValue(screen) &&
               !visibleSubsurfaces(output(screen)).isEmpty();
    }

    Buffer createBuffer(int width, int height, int format) {
        long size = 4L * width * height;
        int fileDescriptor = Libc.INSTANCE.memfd_create("mousemaster",
                Libc.memoryFileCloseOnExec);
        Libc.INSTANCE.ftruncate(fileDescriptor, size);
        Pointer pixels = Libc.INSTANCE.mmap(null, size,
                Libc.readProtection | Libc.writeProtection, Libc.sharedMapping, fileDescriptor,
                0);
        if (Pointer.nativeValue(pixels) == -1) {
            int error = Native.getLastError();
            Libc.INSTANCE.close(fileDescriptor);
            throw new IllegalStateException("Unable to map shared memory (error " + error + ")");
        }
        int pool = connection.newObject(EventListener.none);
        connection.request(sharedMemory, createPoolRequest, pool,
                new WaylandConnection.FileDescriptor(fileDescriptor), (int) size);
        Buffer buffer = new Buffer(new LinuxSharedImage(pixels, width, height), size);
        connection.request(pool, createBufferRequest, buffer.object, 0, width, height, 4 * width,
                format);
        connection.destroy(pool, destroyPoolRequest);
        Libc.INSTANCE.close(fileDescriptor);
        return buffer;
    }

    final class Buffer {

        private final LinuxSharedImage image;
        private final long size;
        private final int object;
        private final List<Rectangle> staleRectangles = new ArrayList<>();
        private boolean compositorReading;

        Buffer(LinuxSharedImage image, long size) {
            this.image = image;
            this.size = size;
            object = connection.newObject((eventCode, arguments) -> compositorReading = false);
        }

        int object() {
            return object;
        }

        ByteBuffer pixels() {
            return image.pixels();
        }

        void dispose() {
            connection.destroy(object, destroyRequest);
            Libc.INSTANCE.munmap(image.pointer(), size);
        }

    }

    final class Output {

        private final int object;
        private int pixelWidth;
        private int pixelHeight;
        private int logicalX;
        private int logicalY;
        private int logicalWidth;
        private int logicalHeight;
        private String name;
        private int transform;
        private CoveringSurface coveringSurface;

        Output(WaylandConnection.Global global) {
            object = connection.bindGlobal(global, 3, (eventCode, arguments) -> {
                switch (eventCode) {
                    case geometryEvent -> {
                        arguments.position(arguments.position() + 5 * Integer.BYTES);
                        WaylandConnection.readString(arguments);
                        WaylandConnection.readString(arguments);
                        transform = arguments.getInt();
                    }
                    case modeEvent -> {
                        boolean currentMode = (arguments.getInt() & 1) != 0;
                        if (currentMode) {
                            pixelWidth = arguments.getInt();
                            pixelHeight = arguments.getInt();
                        }
                    }
                    case doneEvent -> arrangeScreens();
                }
            });
            connection.request(outputManager, getLogicalOutputRequest,
                    connection.newObject((eventCode, arguments) -> {
                        switch (eventCode) {
                            case logicalPositionEvent -> {
                                logicalX = arguments.getInt();
                                logicalY = arguments.getInt();
                            }
                            case logicalSizeEvent -> {
                                logicalWidth = arguments.getInt();
                                logicalHeight = arguments.getInt();
                            }
                            case logicalNameEvent -> name = WaylandConnection.readString(arguments);
                            case logicalDoneEvent -> arrangeScreens();
                        }
                    }), object);
        }

        int object() {
            return object;
        }

        /**
         * The number of quarter turns, 4 more for a mirrored screen. Stale on Hyprland after the
         * screen turns.
         */
        int transform() {
            return transform;
        }

        String name() {
            return name;
        }

        boolean sizeKnown() {
            return pixelWidth != 0 && logicalWidth != 0;
        }

        LogicalRectangle logicalRectangle() {
            // Hyprland does not send the new transform when the screen turns.
            boolean rotated = (pixelWidth > pixelHeight) != (logicalWidth > logicalHeight);
            int width = rotated ? pixelHeight : pixelWidth;
            int height = rotated ? pixelWidth : pixelHeight;
            // The compositor rounds the logical size.
            long scaleNumerator =
                    Math.round((double) scaleDenominator * width / logicalWidth);
            return new LogicalRectangle(
                    new Rectangle(logicalX, logicalY, logicalWidth, logicalHeight),
                    (double) scaleNumerator / scaleDenominator, width, height);
        }

    }

    /** Covers its screen and holds our windows: a layer surface, or a placed window. */
    private final class CoveringSurface {

        private final Output output;
        private final int surface = connection.newObject(EventListener.none);
        /** The layer surface, or the shell surface of the window. */
        private final int object;
        /** The window that the placer places, or none. */
        private final int toplevel;
        private final int viewport;
        private final List<Subsurface> subsurfaces = new ArrayList<>();
        private final Buffer buffer;
        private Popup popup;
        private boolean configured;
        private boolean closed;

        CoveringSurface(Output output, boolean clickThrough) {
            this.output = output;
            connection.request(compositor, createSurfaceRequest, surface);
            if (overlayPlacer == null) {
                object = connection.newObject(this::layerSurfaceEvent);
                connection.request(layerShell, getLayerSurfaceRequest, object, surface,
                        output.object, overlayLayer, "mousemaster");
                connection.request(object, setAnchorRequest, allEdges);
                connection.request(object, setExclusiveZoneRequest, -1);
                toplevel = WaylandConnection.noObject;
            }
            else {
                object = connection.newObject(this::shellSurfaceEvent);
                connection.request(shell, getShellSurfaceRequest, object, surface);
                toplevel = connection.newObject(this::toplevelEvent);
                connection.request(object, getToplevelRequest, toplevel);
                connection.request(toplevelTagManager, setToplevelTagRequest, toplevel, tag());
            }
            if (clickThrough)
                makeClickThrough(surface);
            connection.request(surface, commitRequest);
            LogicalRectangle logicalRectangle = output.logicalRectangle();
            viewport = createViewport(surface, logicalRectangle.rectangle().width(),
                    logicalRectangle.rectangle().height());
            buffer = createBuffer(1, 1, argbFormat);
            Instant endTime = Instant.now().plus(configureTimeout);
            while (!configured && !closed)
                connection.waitForEvents(endTime);
            if (closed)
                return;
            // A window that maps before its placement takes the focus.
            if (overlayPlacer != null && !overlayPlacer.place(tag(), output.name())) {
                closed = true;
                return;
            }
            connection.request(surface, attachRequest, buffer.object, 0, 0);
            connection.request(surface, commitRequest);
            if (overlayPlacer != null)
                return;
            layerSurfaces.add(this);
            if (!menusCoverLayerSurfaces || !clickThrough)
                return;
            popup = new Popup(this);
            while (!popup.configured && !closed)
                connection.waitForEvents(endTime);
            if (closed)
                return;
            connection.request(popup.surface, attachRequest, buffer.object, 0, 0);
            connection.request(popup.surface, commitRequest);
        }

        int parentSurface() {
            return popup == null ? surface : popup.surface;
        }

        /** For example mousemaster-DP-1. */
        private String tag() {
            return "mousemaster-" + output.name();
        }

        private void layerSurfaceEvent(int eventCode, ByteBuffer arguments) {
            if (eventCode == configureEvent) {
                connection.request(object, acknowledgeConfigureRequest, arguments.getInt());
                configured = true;
                return;
            }
            close();
        }

        private void shellSurfaceEvent(int eventCode, ByteBuffer arguments) {
            connection.request(object, acknowledgeShellConfigureRequest, arguments.getInt());
            configured = true;
        }

        private void toplevelEvent(int eventCode, ByteBuffer arguments) {
            if (eventCode == toplevelCloseEvent)
                close();
        }

        /** Its windows show again when their screen is back. */
        void close() {
            closed = true;
            List<Subsurface> visibleSubsurfaces = List.copyOf(subsurfaces);
            visibleSubsurfaces.forEach(Subsurface::destroySurface);
            closedSubsurfaces.addAll(visibleSubsurfaces);
        }

        void orderSubsurfaces() {
            int lowerSurface = parentSurface();
            for (WindowSurface orderedSurface : orderedSurfaces) {
                Subsurface subsurface = (Subsurface) orderedSurface;
                if (!subsurfaces.contains(subsurface))
                    continue;
                connection.request(subsurface.object, placeAboveRequest, lowerSurface);
                lowerSurface = subsurface.surface;
            }
            connection.request(parentSurface(), commitRequest);
        }

        void dispose() {
            layerSurfaces.remove(this);
            connection.holdRequests();
            // When a layer surface goes, Sway takes the keyboard from the app if another screen has
            // one of ours in the overlay layer.
            moveLayerSurfaces(topLayer);
            if (popup != null)
                popup.dispose();
            connection.destroy(viewport, destroyRequest);
            if (toplevel == WaylandConnection.noObject)
                connection.destroy(object, destroyLayerSurfaceRequest);
            else {
                connection.destroy(toplevel, destroyRequest);
                connection.destroy(object, destroyRequest);
            }
            connection.destroy(surface, destroyRequest);
            moveLayerSurfaces(overlayLayer);
            connection.sendHeldRequests();
            buffer.dispose();
        }

    }

    private void moveLayerSurfaces(int layer) {
        for (CoveringSurface coveringSurface : layerSurfaces) {
            connection.request(coveringSurface.object, setLayerRequest, layer);
            connection.request(coveringSurface.surface, commitRequest);
        }
    }

    private final class Popup {

        private final int surface = connection.newObject(EventListener.none);
        private final int shellSurface = connection.newObject(this::shellSurfaceEvent);
        private final int object;
        private final int viewport;
        private boolean configured;

        Popup(CoveringSurface coveringSurface) {
            connection.request(compositor, createSurfaceRequest, surface);
            connection.request(shell, getShellSurfaceRequest, shellSurface, surface);
            LogicalRectangle logicalRectangle = coveringSurface.output.logicalRectangle();
            int width = logicalRectangle.rectangle().width();
            int height = logicalRectangle.rectangle().height();
            int positioner = connection.newObject(EventListener.none);
            connection.request(shell, createPositionerRequest, positioner);
            connection.request(positioner, setPositionerSizeRequest, width, height);
            connection.request(positioner, setAnchorRectangleRequest, 0, 0, width, height);
            object = connection.newObject(EventListener.none);
            connection.request(shellSurface, getPopupRequest, object,
                    WaylandConnection.noObject, positioner);
            connection.destroy(positioner, destroyRequest);
            connection.request(coveringSurface.object, assignPopupRequest, object);
            makeClickThrough(surface);
            viewport = createViewport(surface, width, height);
            connection.request(surface, commitRequest);
        }

        private void shellSurfaceEvent(int eventCode, ByteBuffer arguments) {
            connection.request(shellSurface, acknowledgeShellConfigureRequest,
                    arguments.getInt());
            configured = true;
        }

        void dispose() {
            connection.destroy(viewport, destroyRequest);
            connection.destroy(object, destroyRequest);
            connection.destroy(shellSurface, destroyRequest);
            connection.destroy(surface, destroyRequest);
        }

    }

    /** Null when the screen is gone. */
    private CoveringSurface createCoveringSurface(Output output) {
        CoveringSurface coveringSurface = new CoveringSurface(output, true);
        if (!coveringSurface.closed && screenByOutput.containsKey(output))
            return coveringSurface;
        coveringSurface.dispose();
        return null;
    }

    private void raiseSubsurfaces(Output output) {
        CoveringSurface newCoveringSurface = createCoveringSurface(output);
        if (newCoveringSurface == null)
            return;
        CoveringSurface oldCoveringSurface = output.coveringSurface;
        // The screen can go while we wait for the new layer surface.
        if (oldCoveringSurface == null) {
            newCoveringSurface.dispose();
            return;
        }
        connection.holdRequests();
        for (Subsurface subsurface : List.copyOf(oldCoveringSurface.subsurfaces)) {
            connection.destroy(subsurface.object, destroyRequest);
            oldCoveringSurface.subsurfaces.remove(subsurface);
            subsurface.addTo(newCoveringSurface);
        }
        newCoveringSurface.orderSubsurfaces();
        oldCoveringSurface.dispose();
        output.coveringSurface = newCoveringSurface;
        connection.sendHeldRequests();
    }

    @Override
    public boolean raisingDrawsWholeScreens() {
        return menusCoverLayerSurfaces;
    }

    @Override
    public void raiseSurfaces() {
        if (menusCoverLayerSurfaces)
            for (Output output : screenByOutput.keySet())
                if (output.coveringSurface != null)
                    raiseSubsurfaces(output);
    }

    /**
     * Null when the mouse enters no window in time, for example while an app shows a menu. Also
     * null when the screen of the mouse is gone.
     */
    Point readMousePositionWithWindows(WaylandSeat seat) {
        seat.clearEnteredSurface();
        Map<Integer, CoveringSurface> coveringSurfaceBySurface = new HashMap<>();
        List<Output> outputs = List.copyOf(screenByOutput.keySet());
        for (Output output : outputs) {
            CoveringSurface coveringSurface = new CoveringSurface(output, false);
            coveringSurfaceBySurface.put(coveringSurface.surface, coveringSurface);
        }
        // Sway looks for the window under the mouse before a new window has its image. It looks
        // again when another window opens.
        new CoveringSurface(outputs.getFirst(), false).dispose();
        Instant endTime = Instant.now().plus(enterTimeout);
        while (!coveringSurfaceBySurface.containsKey(seat.enteredSurface()) &&
               Instant.now().isBefore(endTime))
            connection.waitForReplies();
        CoveringSurface enteredCoveringSurface =
                coveringSurfaceBySurface.get(seat.enteredSurface());
        coveringSurfaceBySurface.values().forEach(CoveringSurface::dispose);
        if (enteredCoveringSurface == null ||
            !screenByOutput.containsKey(enteredCoveringSurface.output))
            return null;
        Output output = enteredCoveringSurface.output;
        LogicalRectangle logicalRectangle = output.logicalRectangle();
        return pixelPoint(new Point(logicalRectangle.rectangle().x() + seat.enterPosition().x(),
                logicalRectangle.rectangle().y() + seat.enterPosition().y()), output);
    }

    private void makeClickThrough(int surface) {
        int emptyRegion = connection.newObject(EventListener.none);
        connection.request(compositor, createRegionRequest, emptyRegion);
        connection.request(surface, setInputRegionRequest, emptyRegion);
        connection.destroy(emptyRegion, destroyRequest);
    }

    /** With the viewport, a buffer of any size covers the surface. */
    private int createViewport(int surface, int logicalWidth, int logicalHeight) {
        int viewport = connection.newObject(EventListener.none);
        connection.request(viewporter, getViewportRequest, viewport, surface);
        connection.request(viewport, setDestinationRequest, logicalWidth, logicalHeight);
        return viewport;
    }

    private final class Subsurface implements WindowSurface {

        private final List<Buffer> buffers = new ArrayList<>();
        private Screen screen;
        private double opacity = 1;
        private QImage image;
        /** The image with the opacity, when the compositor cannot apply the opacity. */
        private QImage fadedImage;
        private Buffer lastBuffer;
        private CoveringSurface coveringSurface;
        private int surface;
        private int object;
        private int viewport;
        private int alphaModifier;

        @Override
        public void cover(Screen screen) {
            if (screen.equals(this.screen))
                return;
            hide();
            this.screen = screen;
            releaseImage();
        }

        @Override
        public void releaseImage() {
            if (coveringSurface != null)
                return;
            buffers.forEach(Buffer::dispose);
            buffers.clear();
        }

        @Override
        public void draw(QImage image, List<Rectangle> changedRectangles) {
            this.image = image;
            connection.dispatchEvents();
            drawImage(changedRectangles);
        }

        /** Shows the image again when its screen is back, with the opacity of now. */
        private void drawAgain() {
            drawImage(List.of());
        }

        private void drawImage(List<Rectangle> changedRectangles) {
            Rectangle screenRectangle = screen.rectangle();
            Rectangle imageRectangle =
                    new Rectangle(0, 0, screenRectangle.width(), screenRectangle.height());
            boolean hidden = coveringSurface == null;
            List<Rectangle> drawnRectangles =
                    hidden ? List.of(imageRectangle) : changedRectangles;
            for (Buffer buffer : buffers)
                buffer.staleRectangles.addAll(drawnRectangles);
            Buffer buffer = null;
            for (Buffer existingBuffer : buffers)
                if (!existingBuffer.compositorReading)
                    buffer = existingBuffer;
            if (buffer == null) {
                buffer = createBuffer(drawnSize(imageRectangle.width()),
                        drawnSize(imageRectangle.height()), argbFormat);
                buffer.staleRectangles.add(imageRectangle);
                buffers.add(buffer);
            }
            buffer.image.copy(imageWithOpacity(buffer.staleRectangles), buffer.staleRectangles);
            buffer.staleRectangles.clear();
            lastBuffer = buffer;
            if (hidden)
                show();
            else
                attachLastBuffer(drawnRectangles);
        }

        private QImage imageWithOpacity(List<Rectangle> rectangles) {
            if (alphaModifierManager != WaylandConnection.noObject || opacity == 1) {
                disposeFadedImage();
                return image;
            }
            if (fadedImage == null || fadedImage.width() != image.width() ||
                fadedImage.height() != image.height()) {
                disposeFadedImage();
                fadedImage = new QImage(image.width(), image.height(), image.format());
            }
            QPainter painter = new QPainter(fadedImage);
            for (Rectangle rectangle : rectangles) {
                QRect rect = new QRect(rectangle.x(), rectangle.y(), rectangle.width(),
                        rectangle.height());
                painter.setCompositionMode(QPainter.CompositionMode.CompositionMode_Source);
                painter.setOpacity(1);
                painter.fillRect(rect, Qt.GlobalColor.transparent);
                painter.setCompositionMode(QPainter.CompositionMode.CompositionMode_SourceOver);
                painter.setOpacity(opacity);
                painter.drawImage(new QPoint(rectangle.x(), rectangle.y()), image, rect);
            }
            painter.end();
            painter.dispose();
            return fadedImage;
        }

        private void disposeFadedImage() {
            if (fadedImage == null)
                return;
            fadedImage.dispose();
            fadedImage = null;
        }

        /** A surface has a whole number of points. */
        private int logicalSize(int pixelSize) {
            int logicalSize = Math.ceilDiv(scaleDenominator * pixelSize, scaleNumerator(screen));
            // The compositors do not agree on the rounding of half a pixel.
            return logicalSize * scaleNumerator(screen) % scaleDenominator ==
                   scaleDenominator / 2 ? logicalSize + 1 : logicalSize;
        }

        /**
         * Can be larger than the screen. The compositor makes a buffer of another size smaller or
         * larger, and our text is then not sharp.
         */
        private int drawnSize(int pixelSize) {
            return (int) Math.round(pixelLength(logicalSize(pixelSize), screen));
        }

        private void attachLastBuffer(List<Rectangle> drawnRectangles) {
            for (Rectangle drawnRectangle : drawnRectangles)
                connection.request(surface, damageBufferRequest, drawnRectangle.x(),
                        drawnRectangle.y(), drawnRectangle.width(), drawnRectangle.height());
            connection.request(surface, attachRequest, lastBuffer.object, 0, 0);
            connection.request(surface, commitRequest);
            lastBuffer.compositorReading = true;
        }

        private void show() {
            closedSubsurfaces.remove(this);
            if (!screenByOutput.containsValue(screen)) {
                closedSubsurfaces.add(this);
                return;
            }
            Output output = output(screen);
            if (output.coveringSurface == null)
                output.coveringSurface = createCoveringSurface(output);
            else if (menusCoverLayerSurfaces)
                raiseSubsurfaces(output);
            if (output.coveringSurface == null) {
                closedSubsurfaces.add(this);
                return;
            }
            surface = connection.newObject(EventListener.none);
            connection.request(compositor, createSurfaceRequest, surface);
            addTo(output.coveringSurface);
            makeClickThrough(surface);
            viewport = createViewport(surface, logicalSize(screen.rectangle().width()),
                    logicalSize(screen.rectangle().height()));
            if (alphaModifierManager != WaylandConnection.noObject) {
                alphaModifier = connection.newObject(EventListener.none);
                connection.request(alphaModifierManager, getAlphaModifierRequest, alphaModifier,
                        surface);
                setOpacity(opacity);
            }
            coveringSurface.orderSubsurfaces();
            attachLastBuffer(List.of(new Rectangle(0, 0, screen.rectangle().width(),
                    screen.rectangle().height())));
        }

        private void addTo(CoveringSurface coveringSurface) {
            this.coveringSurface = coveringSurface;
            coveringSurface.subsurfaces.add(this);
            object = connection.newObject(EventListener.none);
            connection.request(subcompositor, getSubsurfaceRequest, object, surface,
                    coveringSurface.parentSurface());
            connection.request(object, setDesynchronizedRequest);
        }

        @Override
        public void setOpacity(double opacity) {
            double oldOpacity = this.opacity;
            this.opacity = opacity;
            if (coveringSurface == null)
                return;
            if (alphaModifierManager != WaylandConnection.noObject) {
                connection.request(alphaModifier, setMultiplierRequest,
                        (int) Math.round(opacity * fullOpacity));
                connection.request(surface, commitRequest);
            }
            else if (opacity != oldOpacity)
                draw(image, List.of(new Rectangle(0, 0, screen.rectangle().width(),
                        screen.rectangle().height())));
        }

        @Override
        public void hide() {
            closedSubsurfaces.remove(this);
            image = null;
            disposeFadedImage();
            destroySurface();
        }

        /** Keeps the image, to show it again when the screen is back. */
        private void destroySurface() {
            if (coveringSurface == null)
                return;
            if (alphaModifierManager != WaylandConnection.noObject)
                connection.destroy(alphaModifier, destroyRequest);
            connection.destroy(viewport, destroyRequest);
            connection.destroy(object, destroyRequest);
            connection.destroy(surface, destroyRequest);
            coveringSurface.subsurfaces.remove(this);
            if (coveringSurface.subsurfaces.isEmpty()) {
                coveringSurface.dispose();
                coveringSurface.output.coveringSurface = null;
            }
            coveringSurface = null;
        }

    }

}
