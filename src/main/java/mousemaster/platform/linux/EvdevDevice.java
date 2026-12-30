package mousemaster.platform.linux;

import com.sun.jna.Native;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

final class EvdevDevice {

    static final int keyEventType = 1;
    static final int ledEventType = 0x11;
    static final int relativeEventType = 2;
    static final int absoluteEventType = 3;
    static final int inputEventSize = 24;
    static final int leftButton = 0x110;
    static final int rightButton = 0x111;
    static final int middleButton = 0x112;
    static final int twoFingers = 0x14d;
    static final int relativeX = 0;
    static final int relativeY = 1;
    static final int absoluteX = 0;
    static final int absoluteY = 1;
    static final int wheel = 8;
    static final int horizontalWheel = 6;
    static final int highResolutionWheel = 11;
    static final int highResolutionHorizontalWheel = 12;
    private static final int switchEventType = 5;
    private static final int firstGameButton = 0x120;
    private static final int lastGameButton = 0x13f;
    private static final int touch = 0x14a;
    private static final int keyCount = 0x300;
    private static final int nameRequestNumber = 0x06;
    private static final int pressedKeyCodesRequestNumber = 0x18;
    private static final int codesRequestNumber = 0x20;
    private static final long grabRequest = 0x40044590;

    record InputEvent(int type, int code, int value) {

        boolean turnsWheel() {
            return type == relativeEventType &&
                   (code == wheel || code == horizontalWheel || code == highResolutionWheel ||
                    code == highResolutionHorizontalWheel);
        }

    }

    static final InputEvent frameEndEvent = new InputEvent(0, 0, 0);
    static final InputEvent eventsDroppedEvent = new InputEvent(0, 3, 0);

    private final Path path;
    private final int fileDescriptor;
    private final String name;
    private final BitSet keyCodes;
    private final BitSet relativeCodes;
    private final BitSet absoluteCodes;
    private final BitSet switchCodes;

    private EvdevDevice(Path path, int fileDescriptor) {
        this.path = path;
        this.fileDescriptor = fileDescriptor;
        byte[] nameBuffer = new byte[256];
        Libc.INSTANCE.ioctl(fileDescriptor, requestCode(nameRequestNumber, nameBuffer.length),
                nameBuffer);
        name = Native.toString(nameBuffer);
        keyCodes = bits(codesRequestNumber + keyEventType);
        relativeCodes = bits(codesRequestNumber + relativeEventType);
        absoluteCodes = bits(codesRequestNumber + absoluteEventType);
        switchCodes = bits(codesRequestNumber + switchEventType);
    }

    /** Null when the device is gone or the user has no permission to open it. */
    static EvdevDevice open(Path path) {
        int fileDescriptor = Libc.INSTANCE.open(path.toString(),
                Libc.readWrite | Libc.nonBlocking | Libc.closeOnExec);
        return fileDescriptor == -1 ? null : new EvdevDevice(path, fileDescriptor);
    }

    /** False for a Bluetooth keyboard, which is virtual too but in another directory. */
    static boolean madeByProgram(Path systemPath) throws IOException {
        return systemPath.toFile().getCanonicalPath().startsWith("/sys/devices/virtual/input/");
    }

    /** Works before we have the permission to open the device. */
    static BitSet readKeyCodes(Path systemPath) throws IOException {
        String[] words = Files.readString(systemPath.resolve("device/capabilities/key"))
                              .strip().split(" ");
        long[] keyCodeBits = new long[words.length];
        // The last word has the lowest key codes.
        for (int index = 0; index < words.length; index++)
            keyCodeBits[words.length - 1 - index] = Long.parseUnsignedLong(words[index], 16);
        return BitSet.valueOf(keyCodeBits);
    }

    private static long requestCode(int requestNumber, int length) {
        return 2L << 30 | (long) length << 16 | 'E' << 8 | requestNumber;
    }

    private BitSet bits(int requestNumber) {
        byte[] buffer = new byte[keyCount / 8];
        Libc.INSTANCE.ioctl(fileDescriptor, requestCode(requestNumber, buffer.length), buffer);
        return BitSet.valueOf(buffer);
    }

    boolean grab() {
        return Libc.INSTANCE.ioctl(fileDescriptor, grabRequest, 1) == 0;
    }

    void ungrab() {
        Libc.INSTANCE.ioctl(fileDescriptor, grabRequest, 0);
    }

    /** The kernel drops the key events that are not read yet. */
    BitSet readPressedKeyCodes() {
        return bits(pressedKeyCodesRequestNumber);
    }

    /** Null when the device is gone. */
    static List<InputEvent> readEvents(int fileDescriptor) {
        byte[] buffer = new byte[64 * inputEventSize];
        long length = Libc.INSTANCE.read(fileDescriptor, buffer, buffer.length);
        if (length == -1 && Native.getLastError() == Libc.againError)
            return List.of();
        if (length <= 0)
            return null;
        List<InputEvent> events = new ArrayList<>();
        ByteBuffer byteBuffer = ByteBuffer.wrap(buffer).order(ByteOrder.nativeOrder());
        for (int start = 0; start < length; start += inputEventSize)
            events.add(new InputEvent(byteBuffer.getShort(start + 16),
                    byteBuffer.getShort(start + 18), byteBuffer.getInt(start + 20)));
        return events;
    }

    static void writeEvents(int fileDescriptor, List<InputEvent> events) {
        ByteBuffer byteBuffer = ByteBuffer.allocate((events.size() + 1) * inputEventSize)
                                          .order(ByteOrder.nativeOrder());
        for (InputEvent event : events)
            byteBuffer.putLong(0).putLong(0).putShort((short) event.type())
                      .putShort((short) event.code()).putInt(event.value());
        Libc.INSTANCE.write(fileDescriptor, byteBuffer.array(), byteBuffer.capacity());
    }

    void close() {
        Libc.INSTANCE.close(fileDescriptor);
    }

    Path path() {
        return path;
    }

    int fileDescriptor() {
        return fileDescriptor;
    }

    String name() {
        return name;
    }

    BitSet keyCodes() {
        return keyCodes;
    }

    boolean hasRelativeAxis() {
        return !relativeCodes.isEmpty();
    }

    boolean hasSwitch() {
        return !switchCodes.isEmpty();
    }

    boolean hasGameButton() {
        return !keyCodes.get(firstGameButton, lastGameButton + 1).isEmpty();
    }

    boolean isPointer() {
        return (relativeCodes.get(relativeX) || absoluteCodes.get(absoluteX)) &&
               (keyCodes.get(leftButton) || keyCodes.get(touch)) &&
               !LinuxKeyCode.hasLetters(keyCodes);
    }

}
