package mousemaster.platform.linux;

import mousemaster.platform.linux.WaylandConnection.EventListener;
import mousemaster.screen.Screen;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class WaylandDesktopCapture {

    private static final int createSourceRequest = 0;
    private static final int createSessionRequest = 0;
    private static final int createFrameRequest = 0;
    private static final int destroySessionRequest = 1;
    private static final int destroyRequest = 0;
    private static final int attachBufferRequest = 1;
    private static final int damageBufferRequest = 2;
    private static final int captureRequest = 3;
    private static final int xrgbFormat = 1;
    private static final int abgrFormat = 0x34324241;
    private static final int xbgrFormat = 0x34324258;
    private static final int tenBitArgbFormat = 0x30335241;
    private static final int tenBitXrgbFormat = 0x30335258;
    private static final int tenBitAbgrFormat = 0x30334241;
    private static final int tenBitXbgrFormat = 0x30334258;
    private static final Set<Integer> tenBitFormats =
            Set.of(tenBitArgbFormat, tenBitXrgbFormat, tenBitAbgrFormat, tenBitXbgrFormat);
    private static final Set<Integer> blueFirstFormats =
            Set.of(WaylandWindowSystem.argbFormat, xrgbFormat, tenBitArgbFormat,
                    tenBitXrgbFormat);
    private static final Set<Integer> redFirstFormats =
            Set.of(abgrFormat, xbgrFormat, tenBitAbgrFormat, tenBitXbgrFormat);
    private static final int sizeEvent = 0;
    private static final int formatEvent = 1;
    private static final int constraintsDoneEvent = 4;
    private static final int stoppedEvent = 5;
    private static final int transformEvent = 0;
    private static final int readyEvent = 3;
    private static final int failedEvent = 4;
    private static final Duration captureTimeout = Duration.ofSeconds(1);

    private record BufferKey(Screen screen, int width, int height, int format) {
    }

    private final WaylandWindowSystem windowSystem;
    private final WaylandConnection connection;
    private final int sourceManager;
    private final int captureManager;
    private final Map<BufferKey, WaylandWindowSystem.Buffer> bufferByKey = new HashMap<>();

    WaylandDesktopCapture(WaylandWindowSystem windowSystem, int sourceManager,
                          int captureManager) {
        this.windowSystem = windowSystem;
        connection = windowSystem.connection();
        this.sourceManager = sourceManager;
        this.captureManager = captureManager;
    }

    /** Each capture has a session. Only its first frame comes without a change of the screen. */
    private final class Session {

        private final Screen screen;
        private final int object;
        private int width;
        private int height;
        private Integer format;
        /** The number of quarter turns, 4 more for a mirrored screen. */
        private int transform;
        private boolean constraintsKnown;
        private boolean frameReady;
        private boolean failed;

        Session(Screen screen) {
            this.screen = screen;
            int source = connection.newObject(EventListener.none);
            connection.request(sourceManager, createSourceRequest, source,
                    windowSystem.output(screen).object());
            object = connection.newObject(this::sessionEvent);
            connection.request(captureManager, createSessionRequest, object, source, 0);
            connection.destroy(source, destroyRequest);
        }

        private void sessionEvent(int eventCode, ByteBuffer arguments) {
            switch (eventCode) {
                case sizeEvent -> {
                    width = arguments.getInt();
                    height = arguments.getInt();
                }
                case formatEvent -> {
                    int offeredFormat = arguments.getInt();
                    if (blueFirstFormats.contains(offeredFormat) ||
                        redFirstFormats.contains(offeredFormat))
                        format = offeredFormat;
                }
                case constraintsDoneEvent -> constraintsKnown = true;
                case stoppedEvent -> failed = true;
            }
        }

        private void frameEvent(int eventCode, ByteBuffer arguments) {
            switch (eventCode) {
                case transformEvent -> transform = arguments.getInt();
                case readyEvent -> frameReady = true;
                case failedEvent -> failed = true;
            }
        }

        /** The compositor sends no frame of a screen that is off. */
        LinuxCapturedImage capture() {
            Instant endTime = Instant.now().plus(captureTimeout);
            while (!constraintsKnown && !failed)
                connection.waitForEvents(endTime);
            if (failed)
                throw new IllegalStateException("The compositor captures no screen");
            if (format == null)
                throw new IllegalStateException("The compositor captures in no known format");
            WaylandWindowSystem.Buffer buffer = bufferByKey.computeIfAbsent(
                    new BufferKey(screen, width, height, format),
                    _ -> windowSystem.createBuffer(width, height, format));
            int frame = connection.newObject(this::frameEvent);
            connection.request(object, createFrameRequest, frame);
            try {
                connection.request(frame, attachBufferRequest, buffer.object());
                connection.request(frame, damageBufferRequest, 0, 0, width, height);
                connection.request(frame, captureRequest);
                while (!frameReady && !failed)
                    connection.waitForEvents(endTime);
            }
            finally {
                connection.destroy(frame, destroyRequest);
            }
            if (failed)
                throw new IllegalStateException("The compositor gives no image of the screen");
            LinuxCapturedImage image = new LinuxCapturedImage(buffer.pixels(), width, height);
            if (tenBitFormats.contains(format))
                image.reduceColorsTo8Bits();
            if (redFirstFormats.contains(format))
                image.swapRedAndBlue();
            return transform == 0 ? image : uprightImage(buffer.pixels());
        }

        void dispose() {
            connection.destroy(object, destroySessionRequest);
        }

        private LinuxCapturedImage uprightImage(ByteBuffer pixels) {
            boolean mirrored = transform >= 4;
            int turnCount = transform % 4;
            int uprightWidth = turnCount % 2 == 0 ? width : height;
            int uprightHeight = turnCount % 2 == 0 ? height : width;
            IntBuffer sourcePixels = pixels.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
            ByteBuffer uprightPixels =
                    ByteBuffer.allocate(4 * width * height).order(ByteOrder.LITTLE_ENDIAN);
            IntBuffer destinationPixels = uprightPixels.asIntBuffer();
            for (int y = 0; y < uprightHeight; y++)
                for (int x = 0; x < uprightWidth; x++) {
                    int turnedX = mirrored ? uprightWidth - 1 - x : x;
                    destinationPixels.put(sourcePixels.get(switch (turnCount) {
                        case 0 -> y * width + turnedX;
                        case 1 -> (height - 1 - turnedX) * width + y;
                        case 2 -> (height - 1 - y) * width + width - 1 - turnedX;
                        default -> turnedX * width + width - 1 - y;
                    }));
                }
            return new LinuxCapturedImage(uprightPixels, uprightWidth, uprightHeight);
        }

    }

    void update() {
        Set<Screen> screens = windowSystem.screens();
        for (BufferKey key : List.copyOf(bufferByKey.keySet()))
            if (!screens.contains(key.screen))
                bufferByKey.remove(key).dispose();
    }

    void releaseImages() {
        bufferByKey.values().forEach(WaylandWindowSystem.Buffer::dispose);
        bufferByKey.clear();
    }

    LinuxCapturedImage capture(Screen screen) {
        // The screen can change during the capture, but not its output.
        WaylandWindowSystem.Output output = windowSystem.output(screen);
        windowSystem.hideWindows(output);
        Session session = new Session(screen);
        try {
            return session.capture();
        }
        finally {
            session.dispose();
            windowSystem.showWindows(output);
        }
    }

}
