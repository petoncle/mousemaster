package mousemaster.platform.linux;

import com.sun.jna.Native;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.stream.IntStream;

final class Uinput {

    private static final long eventTypeRequest = 0x40045564;
    private static final Map<Integer, Long> codeRequestByEventType =
            Map.of(EvdevDevice.keyEventType, 0x40045565L,
                    EvdevDevice.relativeEventType, 0x40045566L,
                    EvdevDevice.absoluteEventType, 0x40045567L,
                    EvdevDevice.ledEventType, 0x40045569L);
    private static final long axisSetupRequest = 0x401c5504;
    private static final long setupRequest = 0x405c5503;
    private static final long createRequest = 0x5501;
    private static final int virtualBus = 6;
    private static final int setupSize = 92;
    private static final int axisSetupSize = 28;

    private final int fileDescriptor;

    Uinput() {
        fileDescriptor = Libc.INSTANCE.open("/dev/uinput",
                Libc.readWrite | Libc.nonBlocking | Libc.closeOnExec);
        if (fileDescriptor == -1)
            throw new IllegalStateException("Unable to open /dev/uinput (error " +
                                            Native.getLastError() + ")");
    }

    void enableCodes(int eventType, IntStream codes) {
        Libc.INSTANCE.ioctl(fileDescriptor, eventTypeRequest, eventType);
        codes.forEach(code -> Libc.INSTANCE.ioctl(fileDescriptor,
                codeRequestByEventType.get(eventType), code));
    }

    void enableAbsoluteAxis(int code, int size) {
        enableCodes(EvdevDevice.absoluteEventType, IntStream.of(code));
        request(axisSetupRequest,
                buffer(axisSetupSize).putShort((short) code).putInt(12, size - 1));
    }

    void create(String name) {
        request(setupRequest, buffer(setupSize).putShort((short) virtualBus)
                                               .put(8, name.getBytes(StandardCharsets.UTF_8)));
        request(createRequest, buffer(0));
    }

    private static ByteBuffer buffer(int size) {
        return ByteBuffer.allocate(size).order(ByteOrder.nativeOrder());
    }

    private void request(long requestCode, ByteBuffer buffer) {
        if (Libc.INSTANCE.ioctl(fileDescriptor, requestCode, buffer.array()) == -1)
            throw new IllegalStateException("Unable to create the virtual device (error " +
                                            Native.getLastError() + ")");
    }

    int fileDescriptor() {
        return fileDescriptor;
    }

}
