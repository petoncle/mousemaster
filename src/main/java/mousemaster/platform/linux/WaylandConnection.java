package mousemaster.platform.linux;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.TreeMap;

final class WaylandConnection {

    interface EventListener {

        EventListener none = (eventCode, arguments) -> {
        };

        void eventReceived(int eventCode, ByteBuffer arguments);

    }

    interface GlobalListener {

        void globalAdded(Global global);

        void globalRemoved(Global global);

    }

    /** A request does not close it. */
    record FileDescriptor(int number) {
    }

    record Global(int name, String interfaceName, int version) {
    }

    static final int noObject = 0;
    private static final int display = 1;
    private static final int headerSize = 8;
    private static final int synchronizeRequest = 0;
    private static final int getRegistryRequest = 1;
    private static final int bindRequest = 0;
    private static final int errorEvent = 0;
    private static final int globalEvent = 0;

    private final LinuxSocket socket;
    private final Map<Integer, EventListener> listenerByObject = new HashMap<>();
    private final ByteArrayOutputStream heldRequests = new ByteArrayOutputStream();
    private int requestHoldCount;
    private final Map<Integer, Global> globalByName = new TreeMap<>();
    private final List<GlobalListener> globalListeners = new ArrayList<>();
    private final int registry;
    private int lastObject = display;
    /** We use their ids again, because the compositor refuses very high ids. */
    private final Queue<Integer> deletedObjects = new ArrayDeque<>();
    private int requestedReplyCount;
    private int receivedReplyCount;
    private ByteBuffer unparsedBytes = ByteBuffer.allocate(0);

    static boolean available() {
        return System.getenv("WAYLAND_DISPLAY") != null;
    }

    WaylandConnection() {
        socket = new LinuxSocket(Path.of(System.getenv("XDG_RUNTIME_DIR"))
                                    .resolve(System.getenv("WAYLAND_DISPLAY")).toString());
        listenerByObject.put(display, (eventCode, arguments) -> {
            int object = arguments.getInt();
            if (eventCode == errorEvent)
                throw new IllegalStateException("Wayland error " + arguments.getInt() +
                                                " of the object " + object + ": " +
                                                readString(arguments));
            listenerByObject.remove(object);
            deletedObjects.add(object);
        });
        registry = newObject(this::registryEvent);
        request(display, getRegistryRequest, registry);
        waitForReplies();
    }

    private void registryEvent(int eventCode, ByteBuffer arguments) {
        int name = arguments.getInt();
        if (eventCode == globalEvent) {
            Global global = new Global(name, readString(arguments), arguments.getInt());
            globalByName.put(name, global);
            globalListeners.forEach(listener -> listener.globalAdded(global));
        }
        else {
            Global global = globalByName.remove(name);
            globalListeners.forEach(listener -> listener.globalRemoved(global));
        }
    }

    /** The listener also gets the globals that exist. */
    void addGlobalListener(GlobalListener listener) {
        globalListeners.add(listener);
        List.copyOf(globalByName.values()).forEach(listener::globalAdded);
    }

    /** Request the objects in the order of the calls. The compositor refuses ids out of order. */
    int newObject(EventListener listener) {
        int object = deletedObjects.isEmpty() ? ++lastObject : deletedObjects.remove();
        listenerByObject.put(object, listener);
        return object;
    }

    void addCompositorObject(int object, EventListener listener) {
        listenerByObject.put(object, listener);
    }

    boolean hasGlobal(String interfaceName) {
        return globalByName.values().stream()
                           .anyMatch(global -> global.interfaceName().equals(interfaceName));
    }

    int bind(String interfaceName, int maxVersion, EventListener listener) {
        for (Global global : globalByName.values())
            if (global.interfaceName().equals(interfaceName))
                return bindGlobal(global, maxVersion, listener);
        throw new IllegalStateException("The compositor has no " + interfaceName);
    }

    int bindGlobal(Global global, int maxVersion, EventListener listener) {
        int object = newObject(listener);
        request(registry, bindRequest, global.name(), global.interfaceName(),
                Math.min(global.version(), maxVersion), object);
        return object;
    }

    /** An argument is an integer, a string or a file descriptor. */
    void request(int object, int requestCode, Object... arguments) {
        int size = headerSize;
        for (Object argument : arguments)
            size += switch (argument) {
                case String string -> 4 + paddedLength(string.getBytes(StandardCharsets.UTF_8));
                case FileDescriptor _ -> 0;
                default -> 4;
            };
        ByteBuffer bytes = ByteBuffer.allocate(size).order(ByteOrder.nativeOrder());
        bytes.putInt(object).putInt(size << 16 | requestCode);
        List<Integer> fileDescriptors = new ArrayList<>();
        for (Object argument : arguments) {
            switch (argument) {
                case String string -> {
                    byte[] stringBytes = string.getBytes(StandardCharsets.UTF_8);
                    bytes.putInt(stringBytes.length + 1).put(stringBytes);
                    bytes.position(bytes.position() + paddedLength(stringBytes) -
                                   stringBytes.length);
                }
                case FileDescriptor fileDescriptor ->
                        fileDescriptors.add(fileDescriptor.number());
                default -> bytes.putInt((Integer) argument);
            }
        }
        bytes.flip();
        if (requestHoldCount > 0) {
            heldRequests.writeBytes(bytes.array());
            return;
        }
        send(bytes, fileDescriptors);
    }

    private void send(ByteBuffer bytes, List<Integer> fileDescriptors) {
        try {
            socket.send(bytes, fileDescriptors);
        }
        catch (IllegalStateException e) {
            // The compositor tells the error before it disconnects us.
            handleEvents();
            dispatchEvents();
            throw e;
        }
    }

    /**
     * The compositor draws no frame between two held requests. A held request must have no file
     * descriptor.
     */
    void holdRequests() {
        requestHoldCount++;
    }

    void sendHeldRequests() {
        requestHoldCount--;
        if (requestHoldCount > 0)
            return;
        send(ByteBuffer.wrap(heldRequests.toByteArray()), List.of());
        heldRequests.reset();
    }

    /** An event that the compositor sent before the request does not reach the listener. */
    void destroy(int object, int destroyRequest) {
        listenerByObject.remove(object);
        request(object, destroyRequest);
    }

    /** A string ends with a zero character, on a multiple of 4 bytes. */
    private static int paddedLength(byte[] stringBytes) {
        return (stringBytes.length + 4) / 4 * 4;
    }

    static String readString(ByteBuffer arguments) {
        byte[] stringBytes = new byte[arguments.getInt()];
        arguments.get(stringBytes);
        arguments.position(Math.ceilDiv(arguments.position(), 4) * 4);
        return new String(stringBytes, StandardCharsets.UTF_8).replace("\0", "");
    }

    int takeFileDescriptor() {
        return socket.takeFileDescriptor();
    }

    void dispatchEvents() {
        for (ByteBuffer received; (received = socket.receive(false)) != null; ) {
            unparsedBytes = LinuxSocket.joinedBytes(unparsedBytes, received);
            handleEvents();
        }
    }

    private void handleEvents() {
        while (unparsedBytes.remaining() >= headerSize) {
            int start = unparsedBytes.position();
            int sizeAndCode = unparsedBytes.getInt(start + 4);
            int size = sizeAndCode >>> 16;
            if (unparsedBytes.remaining() < size)
                break;
            unparsedBytes.position(start + size);
            EventListener listener = listenerByObject.get(unparsedBytes.getInt(start));
            if (listener != null)
                listener.eventReceived(sizeAndCode & 0xffff,
                        unparsedBytes.slice(start + headerSize, size - headerSize)
                                .order(ByteOrder.nativeOrder()));
        }
    }

    void waitForEvents(Instant endTime) {
        if (!socket.waitForInput(endTime))
            throw new IllegalStateException("The compositor does not answer");
        dispatchEvents();
    }

    void waitForReplies() {
        int replyNumber = ++requestedReplyCount;
        request(display, synchronizeRequest,
                newObject((eventCode, arguments) -> receivedReplyCount = replyNumber));
        while (receivedReplyCount < replyNumber) {
            unparsedBytes = LinuxSocket.joinedBytes(unparsedBytes, socket.receive(true));
            handleEvents();
        }
    }

}
