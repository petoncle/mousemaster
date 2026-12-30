package mousemaster.platform.linux;

import mousemaster.platform.linux.EvdevDevice.InputEvent;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.IntStream;

/**
 * The keyboard and the mouse are one device. A desktop can read the click of a second device before
 * the key that was sent first.
 */
final class LinuxVirtualInputDevice {

    static final String name = "mousemaster";
    static final String mouseName = name + " mouse";
    static final int axisSize = 1 << 20;
    private static final int capslockLed = 1;
    private static final int lastLed = 2;
    private static final int lastMouseButton = 0x11f;
    private static final int lastKeyBeforeButtons = 0xf8;
    private static final int firstKeyAfterButtons = 0x160;
    /**
     * The next codes are gamepad buttons. Wayland compositors lose the keyboard when it has the
     * codes from 0x242.
     */
    private static final int lastKeyAfterButtons = 0x21f;
    /** Faster than this, desktops lose keys. */
    private static final Duration minDurationBetweenPackets = Duration.ofNanos(500_000);
    private static final Duration maxCloseDuration = Duration.ofSeconds(1);

    private sealed interface Packet {
        Duration minDurationSinceLastPacket();
    }

    private record InputEventPacket(Duration minDurationSinceLastPacket, List<InputEvent> events,
                                    boolean containsKey) implements Packet {
    }

    private record VirtualPointerWheelPacket(Duration minDurationSinceLastPacket,
                                             boolean horizontal, int notchCount)
            implements Packet {
    }

    private record RelativeMovePacket(Duration minDurationSinceLastPacket, int x, int y)
            implements Packet {
    }

    private volatile Duration pauseDurationBeforeModifier = Duration.ZERO;
    private volatile WaylandVirtualPointer virtualPointer;
    private volatile Uinput relativeMouse;
    private final Uinput uinput = new Uinput();
    private final Set<Integer> pressedKeyCodes = ConcurrentHashMap.newKeySet();
    private final Set<Integer> pressedButtonCodes = ConcurrentHashMap.newKeySet();
    private final Lock pressLock = new ReentrantLock();
    private final Map<Integer, InputEvent> lastLedEventByCode = new HashMap<>();
    private volatile boolean capslockOn;
    private final Lock sendLock = new ReentrantLock();
    private final BlockingQueue<Packet> packets = new LinkedBlockingQueue<>();
    private final AtomicInteger pendingKeyPacketCount = new AtomicInteger();
    private final Thread sendThread = new Thread(this::sendPackets, "virtual-input-device");
    private volatile boolean closed;

    LinuxVirtualInputDevice() {
        uinput.enableCodes(EvdevDevice.keyEventType,
                IntStream.rangeClosed(1, lastKeyBeforeButtons));
        uinput.enableCodes(EvdevDevice.keyEventType,
                IntStream.rangeClosed(firstKeyAfterButtons, lastKeyAfterButtons));
        uinput.enableCodes(EvdevDevice.keyEventType,
                IntStream.rangeClosed(EvdevDevice.leftButton, lastMouseButton));
        uinput.enableCodes(EvdevDevice.relativeEventType,
                IntStream.of(EvdevDevice.wheel, EvdevDevice.horizontalWheel,
                        EvdevDevice.highResolutionWheel,
                        EvdevDevice.highResolutionHorizontalWheel));
        uinput.enableAbsoluteAxis(EvdevDevice.absoluteX, axisSize);
        uinput.enableAbsoluteAxis(EvdevDevice.absoluteY, axisSize);
        uinput.enableCodes(EvdevDevice.ledEventType, IntStream.rangeClosed(0, lastLed));
        uinput.create(name);
        sendThread.setDaemon(true);
        sendThread.start();
    }

    void setPauseDurationBeforeModifier(Duration pauseDurationBeforeModifier) {
        this.pauseDurationBeforeModifier = pauseDurationBeforeModifier;
    }

    void setVirtualPointer(WaylandVirtualPointer virtualPointer) {
        this.virtualPointer = virtualPointer;
    }

    void createRelativeMouse() {
        relativeMouse = new Uinput();
        // Desktops do not use a mouse that has no buttons.
        relativeMouse.enableCodes(EvdevDevice.keyEventType,
                IntStream.of(EvdevDevice.leftButton, EvdevDevice.rightButton));
        relativeMouse.enableCodes(EvdevDevice.relativeEventType,
                IntStream.of(EvdevDevice.relativeX, EvdevDevice.relativeY));
        relativeMouse.create(mouseName);
    }

    private void sendPackets() {
        long lastPacketTime = System.nanoTime();
        try {
            while (!closed || !packets.isEmpty()) {
                Packet packet = packets.take();
                Thread.sleep(packet.minDurationSinceLastPacket().minusNanos(
                        System.nanoTime() - lastPacketTime));
                lastPacketTime = System.nanoTime();
                sendLock.lock();
                try {
                    switch (packet) {
                        case InputEventPacket inputEventPacket ->
                                EvdevDevice.writeEvents(uinput.fileDescriptor(),
                                        inputEventPacket.events());
                        case VirtualPointerWheelPacket virtualPointerWheelPacket ->
                                virtualPointer.sendWheel(virtualPointerWheelPacket.horizontal(),
                                        virtualPointerWheelPacket.notchCount());
                        case RelativeMovePacket relativeMovePacket ->
                                EvdevDevice.writeEvents(relativeMouse.fileDescriptor(), List.of(
                                        new InputEvent(EvdevDevice.relativeEventType,
                                                EvdevDevice.relativeX, relativeMovePacket.x()),
                                        new InputEvent(EvdevDevice.relativeEventType,
                                                EvdevDevice.relativeY, relativeMovePacket.y())));
                    }
                }
                finally {
                    sendLock.unlock();
                }
                if (packet instanceof InputEventPacket inputEventPacket &&
                    inputEventPacket.containsKey())
                    pendingKeyPacketCount.decrementAndGet();
            }
        }
        catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private void sendInOrder(InputEvent... events) {
        packets.add(new InputEventPacket(minDurationBetweenPackets, List.of(events), false));
    }

    void pauseInOrder(Duration duration) {
        packets.add(new InputEventPacket(duration, List.of(), false));
    }

    void close() {
        releaseKeys();
        closed = true;
        pauseInOrder(Duration.ZERO);
        try {
            sendThread.join(maxCloseDuration);
        }
        catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    boolean grabbedByOther(EvdevDevice device) {
        // The desktop does not get the events that we send while we grab the device.
        sendLock.lock();
        try {
            boolean grabbed = device.grab();
            if (grabbed)
                device.ungrab();
            return !grabbed;
        }
        finally {
            sendLock.unlock();
        }
    }

    void sendKeyInOrder(int keyCode, boolean press) {
        pressLock.lock();
        try {
            if (press)
                pressedKeyCodes.add(keyCode);
            else if (!pressedKeyCodes.remove(keyCode))
                return;
            if (LinuxKeyCode.modifierKeyCodes.contains(keyCode))
                pauseInOrder(pauseDurationBeforeModifier);
            pendingKeyPacketCount.incrementAndGet();
            packets.add(new InputEventPacket(minDurationBetweenPackets, List.of(
                    new InputEvent(EvdevDevice.keyEventType, keyCode, press ? 1 : 0)), true));
        }
        finally {
            pressLock.unlock();
        }
    }

    boolean anyKeyPending() {
        return pendingKeyPacketCount.get() > 0;
    }

    /** With another key in between, the release of a held modifier opens no launcher or menu. */
    void tapUnusedKey() {
        for (int keyCode : LinuxKeyCode.unusedKeyCodes) {
            if (keyPressed(keyCode))
                continue;
            sendKeyInOrder(keyCode, true);
            sendKeyInOrder(keyCode, false);
            return;
        }
    }

    void releaseKeys() {
        for (int keyCode : pressedKeyCodes)
            sendKeyInOrder(keyCode, false);
    }

    boolean keyPressed(int keyCode) {
        return pressedKeyCodes.contains(keyCode);
    }

    void sendButtonInOrder(int buttonCode, boolean press) {
        pressLock.lock();
        try {
            if (press)
                pressedButtonCodes.add(buttonCode);
            else
                pressedButtonCodes.remove(buttonCode);
            sendInOrder(new InputEvent(EvdevDevice.keyEventType, buttonCode, press ? 1 : 0));
        }
        finally {
            pressLock.unlock();
        }
    }

    boolean anyButtonPressed() {
        return !pressedButtonCodes.isEmpty();
    }

    void releaseButtons() {
        for (int buttonCode : pressedButtonCodes)
            sendButtonInOrder(buttonCode, false);
    }

    /** The position is over all the screens, from 0 to axisSize. */
    void sendPositionInOrder(int x, int y) {
        sendInOrder(new InputEvent(EvdevDevice.absoluteEventType, EvdevDevice.absoluteX, x),
                new InputEvent(EvdevDevice.absoluteEventType, EvdevDevice.absoluteY, y));
    }

    void sendRelativeMoveInOrder(int x, int y) {
        packets.add(new RelativeMovePacket(minDurationBetweenPackets, x, y));
    }

    void sendWheelInOrder(boolean horizontal, int notchCount, int unitCount) {
        if (virtualPointer != null) {
            if (notchCount != 0)
                packets.add(new VirtualPointerWheelPacket(minDurationBetweenPackets, horizontal,
                        notchCount));
            return;
        }
        if (unitCount == 0)
            return;
        InputEvent units = new InputEvent(EvdevDevice.relativeEventType,
                horizontal ? EvdevDevice.highResolutionHorizontalWheel :
                        EvdevDevice.highResolutionWheel, unitCount);
        if (notchCount == 0)
            sendInOrder(units);
        else
            sendInOrder(units, new InputEvent(EvdevDevice.relativeEventType,
                    horizontal ? EvdevDevice.horizontalWheel : EvdevDevice.wheel, notchCount));
    }

    List<InputEvent> readLedEvents() {
        List<InputEvent> ledEvents = EvdevDevice.readEvents(uinput.fileDescriptor()).stream()
                                                .filter(event -> event.type() ==
                                                                 EvdevDevice.ledEventType)
                                                .toList();
        for (InputEvent ledEvent : ledEvents) {
            lastLedEventByCode.put(ledEvent.code(), ledEvent);
            if (ledEvent.code() == capslockLed)
                capslockOn = ledEvent.value() != 0;
        }
        return ledEvents;
    }

    List<InputEvent> lastLedEvents() {
        return List.copyOf(lastLedEventByCode.values());
    }

    boolean capslockOn() {
        return capslockOn;
    }

    int fileDescriptor() {
        return uinput.fileDescriptor();
    }

}
