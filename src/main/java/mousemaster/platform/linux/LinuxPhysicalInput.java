package mousemaster.platform.linux;

import com.sun.jna.Native;
import mousemaster.Clock;
import mousemaster.platform.linux.EvdevDevice.InputEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.IntStream;
import java.util.stream.Stream;

final class LinuxPhysicalInput {

    private static final Logger logger = LoggerFactory.getLogger(LinuxPhysicalInput.class);

    private static final Path deviceDirectory = Path.of("/dev/input");
    private static final Path systemDirectory = Path.of("/sys/class/input");
    private static final Duration pollInterval = Duration.ofMillis(100);
    private static final Duration maxLoopIterationDuration = Duration.ofSeconds(2);
    /**
     * A key remapper grabs the physical keyboards soon after it makes its own keyboard, and later
     * each keyboard that the user plugs in. We wait then, and also when its keyboard is gone,
     * because the remapper can restart.
     */
    private static final Duration remapperStartDuration = Duration.ofSeconds(3);
    private static final Duration ownDeviceCheckInterval = Duration.ofSeconds(1);
    private static final String virtualMouseName = LinuxVirtualInputDevice.name + " mouse";
    private static final String espansoDeviceName = "Espanso virtual device";
    private static final int relativeCodeCount = 13;
    private static final int inotifyCreated = 0x100;
    /** The permissions of a new device come after the device. */
    private static final int inotifyAttributesChanged = 0x4;

    record KeyCodeEvent(Instant time, int keyCode, boolean press) {
    }

    private final Clock clock;
    private final LinuxVirtualInputDevice virtualDevice;
    private final LinkedBlockingDeque<KeyCodeEvent> keyCodeEvents = new LinkedBlockingDeque<>();
    private final Map<Path, EvdevDevice> keyboardByPath = new HashMap<>();
    private final Map<Path, Instant> createTimeByPath = new HashMap<>();
    private final Set<EvdevDevice> remapperKeyboards = new HashSet<>();
    private boolean remapperFound;
    private final Map<EvdevDevice, BitSet> pressedKeyCodesByGrabbedKeyboard = new HashMap<>();
    private final Map<Path, EvdevDevice> pointerByPath = new HashMap<>();
    private volatile Instant lastPointerEventTime;
    private volatile boolean pressingPhysicalButton;
    final AtomicBoolean mouseWheeled = new AtomicBoolean();
    /**
     * Sends the moves and the wheel events of a keyboard that is also a mouse. The desktop does not
     * get them from a keyboard that we grab.
     */
    private Uinput virtualMouse;
    private EvdevDevice ownDevice;
    private Instant lastOwnDeviceCheckTime = Instant.EPOCH;
    private boolean ownDeviceGrabbedByOther;
    private volatile boolean grabPaused;
    private volatile boolean stopped;
    private volatile Instant lastLoopIterationTime;
    final AtomicBoolean mainThreadUnresponsive = new AtomicBoolean();
    private Instant regrabTime;

    LinuxPhysicalInput(Clock clock, LinuxVirtualInputDevice virtualDevice) {
        this.clock = clock;
        this.virtualDevice = virtualDevice;
        lastPointerEventTime = clock.now();
        lastLoopIterationTime = lastPointerEventTime;
        regrabTime = lastPointerEventTime;
    }

    void start() {
        try (Stream<Path> paths = Files.list(deviceDirectory)) {
            if (paths.noneMatch(path -> path.getFileName().toString().startsWith("event") &&
                                        Files.isReadable(path)))
                throw new IllegalStateException(
                        "No permission to read the devices of " + deviceDirectory);
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        updateLastLoopIterationTime();
        Thread thread = new Thread(this::run);
        thread.setName("physical-input");
        thread.setDaemon(true);
        thread.start();
    }

    KeyCodeEvent poll(Duration timeout) {
        try {
            return keyCodeEvents.poll(timeout.toMillis(), TimeUnit.MILLISECONDS);
        }
        catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    void addFirst(KeyCodeEvent event) {
        keyCodeEvents.addFirst(event);
    }

    void updateLastLoopIterationTime() {
        lastLoopIterationTime = clock.now();
    }

    void setGrabPaused(boolean grabPaused) {
        this.grabPaused = grabPaused;
    }

    Instant lastPointerEventTime() {
        return lastPointerEventTime;
    }

    boolean pressingPhysicalButton() {
        return pressingPhysicalButton;
    }

    void stop() {
        stopped = true;
    }

    private void run() {
        int inotify = Libc.INSTANCE.inotify_init1(Libc.nonBlocking | Libc.closeOnExec);
        Libc.INSTANCE.inotify_add_watch(inotify, deviceDirectory.toString(),
                inotifyCreated | inotifyAttributesChanged);
        try {
            openDevices();
            if (keyboardByPath.isEmpty())
                logger.warn("No keyboard that the user can read is in " + deviceDirectory);
            while (!stopped) {
                updateGrab();
                List<EvdevDevice> keyboards = List.copyOf(keyboardByPath.values());
                List<EvdevDevice> pointers = List.copyOf(pointerByPath.values());
                List<Integer> fileDescriptors = new ArrayList<>();
                fileDescriptors.add(inotify);
                fileDescriptors.add(virtualDevice.fileDescriptor());
                for (EvdevDevice keyboard : keyboards)
                    fileDescriptors.add(keyboard.fileDescriptor());
                for (EvdevDevice pointer : pointers)
                    fileDescriptors.add(pointer.fileDescriptor());
                if (!Libc.waitForInput(fileDescriptors, pollInterval))
                    continue;
                List<InputEvent> ledEvents = virtualDevice.readLedEvents();
                if (!ledEvents.isEmpty())
                    for (EvdevDevice keyboard : keyboards)
                        EvdevDevice.writeEvents(keyboard.fileDescriptor(), ledEvents);
                for (EvdevDevice keyboard : keyboards)
                    readKeyboardEvents(keyboard);
                for (EvdevDevice pointer : pointers)
                    readPointerEvents(pointer);
                // Last, because a new device can have the path of a device that we remove above.
                readDeviceChanges(inotify);
            }
        }
        finally {
            releaseKeyboards();
            virtualDevice.releaseKeys();
        }
    }

    private void readDeviceChanges(int inotify) {
        byte[] buffer = new byte[4096];
        long length = Libc.INSTANCE.read(inotify, buffer, buffer.length);
        if (length <= 0)
            return;
        ByteBuffer changes = ByteBuffer.wrap(buffer, 0, (int) length)
                                       .order(ByteOrder.nativeOrder());
        while (changes.hasRemaining()) {
            int start = changes.position();
            int type = changes.getInt(start + 4);
            int nameLength = changes.getInt(start + 12);
            byte[] nameBytes = new byte[nameLength];
            changes.position(start + 16).get(nameBytes);
            String name = Native.toString(nameBytes);
            if (type == inotifyCreated && name.startsWith("event")) {
                createTimeByPath.put(deviceDirectory.resolve(name), clock.now());
                releaseKeyboardsIfRemapperStarted(systemDirectory.resolve(name));
            }
        }
        openDevices();
    }

    private void releaseKeyboardsIfRemapperStarted(Path systemPath) {
        try {
            String name = Files.readString(systemPath.resolve("device/name")).strip();
            if (!EvdevDevice.madeByProgram(systemPath) ||
                isOwnOrEspansoDevice(name) ||
                !LinuxKeyCode.hasLetters(EvdevDevice.readKeyCodes(systemPath)))
                return;
            logger.info("Releasing the keyboards for " + remapperStartDuration.toSeconds() +
                        " seconds: " + name + " started");
            regrabTime = clock.now().plus(remapperStartDuration);
            releaseKeyboards();
        }
        catch (IOException e) {
            logger.debug("The new device " + systemPath + " is already gone");
        }
    }

    /**
     * Espanso reads each keyboard except its own. If we sent the text that it types, it would
     * replace the same word again, without end.
     */
    private static boolean isOwnOrEspansoDevice(String deviceName) {
        return deviceName.startsWith(LinuxVirtualInputDevice.name) ||
               deviceName.equals(espansoDeviceName);
    }

    private void openDevices() {
        try (DirectoryStream<Path> paths = Files.newDirectoryStream(deviceDirectory, "event*")) {
            for (Path path : paths) {
                if (keyboardByPath.containsKey(path) || pointerByPath.containsKey(path) ||
                    ownDevice != null && ownDevice.path().equals(path))
                    continue;
                EvdevDevice device = EvdevDevice.open(path);
                if (device == null)
                    continue;
                if (device.name().equals(LinuxVirtualInputDevice.name) && ownDevice == null) {
                    ownDevice = device;
                    continue;
                }
                if (isOwnOrEspansoDevice(device.name())) {
                    device.close();
                    continue;
                }
                if (device.isPointer()) {
                    pointerByPath.put(path, device);
                    continue;
                }
                boolean hasLetters = LinuxKeyCode.hasLetters(device.keyCodes());
                // Some laptops have one device for their hotkeys and for the switch of the tablet
                // mode, and a Wii Remote has arrow keys. The desktop needs the switch, and a game
                // needs the buttons.
                boolean hotkeyOrGameDevice =
                        (device.hasSwitch() || device.hasGameButton()) && !hasLetters;
                if (!LinuxKeyCode.hasKeyboardKey(device.keyCodes()) || hotkeyOrGameDevice) {
                    device.close();
                    continue;
                }
                keyboardByPath.put(path, device);
                // Bluetooth headphones have a virtual device with the keys of a remote control.
                if (hasLetters &&
                    EvdevDevice.madeByProgram(systemDirectory.resolve(path.getFileName()))) {
                    remapperKeyboards.add(device);
                    remapperFound = true;
                    // A remapper that just started has possibly not grabbed the keyboards yet.
                    Instant createTime = Instant.ofEpochMilli(path.toFile().lastModified());
                    if (Instant.now().isBefore(createTime.plus(remapperStartDuration)))
                        regrabTime = clock.now().plus(remapperStartDuration);
                }
                EvdevDevice.writeEvents(device.fileDescriptor(), virtualDevice.lastLedEvents());
                if (!device.hasRelativeAxis() || virtualMouse != null)
                    continue;
                virtualMouse = new Uinput();
                // Desktops do not use a mouse that has no buttons.
                virtualMouse.enableCodes(EvdevDevice.keyEventType,
                        IntStream.of(EvdevDevice.leftButton, EvdevDevice.rightButton));
                virtualMouse.enableCodes(EvdevDevice.relativeEventType,
                        IntStream.range(0, relativeCodeCount));
                virtualMouse.create(virtualMouseName);
            }
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void updateGrab() {
        Instant now = clock.now();
        if (!mainThreadUnresponsive.get() && !keyCodeEvents.isEmpty() &&
            now.isAfter(lastLoopIterationTime.plus(maxLoopIterationDuration))) {
            logger.warn("Releasing the keyboards: the main thread is not responding");
            keyCodeEvents.clear();
            releaseKeyboards();
            virtualDevice.releaseKeys();
            virtualDevice.releaseButtons();
            mainThreadUnresponsive.set(true);
        }
        if (ownDevice != null &&
            !now.isBefore(lastOwnDeviceCheckTime.plus(ownDeviceCheckInterval))) {
            lastOwnDeviceCheckTime = now;
            boolean ownDeviceWasGrabbedByOther = ownDeviceGrabbedByOther;
            // A remapper that takes our keys sends them back to us, and we would send them again.
            ownDeviceGrabbedByOther = virtualDevice.grabbedByOther(ownDevice);
            if (ownDeviceGrabbedByOther && !ownDeviceWasGrabbedByOther)
                logger.warn("Releasing the keyboards: another program takes the keys of the " +
                            "device " + LinuxVirtualInputDevice.name +
                            ", configure it to ignore this device");
        }
        if (grabPaused || mainThreadUnresponsive.get() || ownDeviceGrabbedByOther ||
            now.isBefore(regrabTime)) {
            releaseKeyboards();
            return;
        }
        for (EvdevDevice keyboard : keyboardByPath.values()) {
            Instant createTime = createTimeByPath.get(keyboard.path());
            if (remapperFound && createTime != null &&
                now.isBefore(createTime.plus(remapperStartDuration)))
                continue;
            // The desktop would never see the release of a key that is pressed now.
            if (pressedKeyCodesByGrabbedKeyboard.containsKey(keyboard) ||
                !keyboard.readPressedKeyCodes().isEmpty() || !keyboard.grab())
                continue;
            if (!keyboard.readPressedKeyCodes().isEmpty()) {
                keyboard.ungrab();
                continue;
            }
            logger.info("Grabbed the keyboard " + keyboard.name());
            pressedKeyCodesByGrabbedKeyboard.put(keyboard, new BitSet());
        }
    }

    private void releaseKeyboards() {
        if (pressedKeyCodesByGrabbedKeyboard.isEmpty())
            return;
        pressedKeyCodesByGrabbedKeyboard.forEach((keyboard, pressedKeyCodes) -> {
            keyboard.ungrab();
            addReleases(pressedKeyCodes);
        });
        pressedKeyCodesByGrabbedKeyboard.clear();
        updatePressingPhysicalButton();
        logger.info("Released the keyboards");
    }

    private void addReleases(BitSet keyCodes) {
        keyCodes.stream().forEach(
                keyCode -> keyCodeEvents.add(new KeyCodeEvent(clock.now(), keyCode, false)));
    }

    private void readKeyboardEvents(EvdevDevice keyboard) {
        List<InputEvent> inputEvents = EvdevDevice.readEvents(keyboard.fileDescriptor());
        BitSet pressedKeyCodes = pressedKeyCodesByGrabbedKeyboard.get(keyboard);
        Instant time = clock.now();
        if (inputEvents == null) {
            logger.info("The keyboard " + keyboard.name() + " is gone");
            keyboardByPath.remove(keyboard.path());
            if (remapperKeyboards.remove(keyboard))
                regrabTime = time.plus(remapperStartDuration);
            pressedKeyCodesByGrabbedKeyboard.remove(keyboard);
            keyboard.close();
            if (pressedKeyCodes != null)
                addReleases(pressedKeyCodes);
            updatePressingPhysicalButton();
            return;
        }
        List<InputEvent> relativeEvents = inputEvents.stream().filter(
                event -> event.type() == EvdevDevice.relativeEventType).toList();
        if (!relativeEvents.isEmpty())
            lastPointerEventTime = time;
        if (relativeEvents.stream().anyMatch(InputEvent::turnsWheel))
            mouseWheeled.set(true);
        if (pressedKeyCodes == null)
            return;
        if (inputEvents.contains(EvdevDevice.eventsDroppedEvent)) {
            BitSet releasedKeyCodes = (BitSet) pressedKeyCodes.clone();
            releasedKeyCodes.andNot(keyboard.readPressedKeyCodes());
            pressedKeyCodes.andNot(releasedKeyCodes);
            addReleases(releasedKeyCodes);
            updatePressingPhysicalButton();
            return;
        }
        if (!relativeEvents.isEmpty())
            // ydotool moves to the corner in one frame, then to the position in the next one.
            EvdevDevice.writeEvents(virtualMouse.fileDescriptor(), inputEvents.stream().filter(
                    event -> event.type() == EvdevDevice.relativeEventType ||
                             event.equals(EvdevDevice.frameEndEvent)).toList());
        for (InputEvent inputEvent : inputEvents) {
            if (inputEvent.type() != EvdevDevice.keyEventType)
                continue;
            // A repeat. The desktop repeats the keys of the virtual device itself.
            if (inputEvent.value() == 2)
                continue;
            boolean press = inputEvent.value() == 1;
            if (press == pressedKeyCodes.get(inputEvent.code()))
                continue;
            pressedKeyCodes.set(inputEvent.code(), press);
            keyCodeEvents.add(new KeyCodeEvent(time, inputEvent.code(), press));
        }
        updatePressingPhysicalButton();
    }

    private void readPointerEvents(EvdevDevice pointer) {
        List<InputEvent> inputEvents = EvdevDevice.readEvents(pointer.fileDescriptor());
        if (inputEvents == null) {
            pointerByPath.remove(pointer.path());
            pointer.close();
            updatePressingPhysicalButton();
            return;
        }
        if (inputEvents.isEmpty())
            return;
        lastPointerEventTime = clock.now();
        boolean twoFingersMoving = pointer.readPressedKeyCodes().get(EvdevDevice.twoFingers) &&
                                   inputEvents.stream().anyMatch(event -> event.type() ==
                                           EvdevDevice.absoluteEventType);
        if (twoFingersMoving || inputEvents.stream().anyMatch(InputEvent::turnsWheel))
            mouseWheeled.set(true);
        updatePressingPhysicalButton();
    }

    private void updatePressingPhysicalButton() {
        pressingPhysicalButton = Stream.concat(
                pointerByPath.values().stream().map(EvdevDevice::readPressedKeyCodes),
                pressedKeyCodesByGrabbedKeyboard.values().stream()).anyMatch(
                pressedKeyCodes -> !pressedKeyCodes.get(EvdevDevice.leftButton,
                        EvdevDevice.middleButton + 1).isEmpty());
    }

}
