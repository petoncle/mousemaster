package mousemaster.platform.linux;

import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Queue;

/** The sockets of Java cannot send file descriptors. */
final class LinuxSocket implements AutoCloseable {

    private static final int unixFamily = 1;
    private static final int streamType = 1;
    private static final int socketLevel = 1;
    private static final int fileDescriptorsMessage = 1;
    private static final int dontWait = 0x40;
    private static final int noSignal = 0x4000;
    private static final int closeReceivedOnExec = 0x40000000;
    private static final int controlHeaderSize = 16;
    private static final int maxFileDescriptorCount = 28;
    private static final int maxControlSize = controlHeaderSize + 4 * maxFileDescriptorCount;

    private final int fileDescriptor;
    private final Memory receivedBytes = new Memory(1 << 16);
    private final Memory receivedControl = new Memory(maxControlSize);
    private final Queue<Integer> receivedFileDescriptors = new ArrayDeque<>();

    LinuxSocket(String address) {
        fileDescriptor = Libc.INSTANCE.socket(unixFamily, streamType | Libc.closeOnExec, 0);
        byte[] addressBytes = address.getBytes(StandardCharsets.UTF_8);
        byte[] socketAddress = ByteBuffer.allocate(2 + addressBytes.length + 1)
                                         .order(ByteOrder.nativeOrder())
                                         .putShort((short) unixFamily)
                                         .put(addressBytes)
                                         .array();
        // An abstract address starts with a zero character and has none at its end.
        int length = address.startsWith("\0") ? socketAddress.length - 1 : socketAddress.length;
        if (Libc.INSTANCE.connect(fileDescriptor, socketAddress, length) == -1) {
            int error = Native.getLastError();
            Libc.INSTANCE.close(fileDescriptor);
            throw new IllegalStateException("Unable to connect to " + address + " (error " +
                                            error + ")");
        }
    }

    void send(ByteBuffer bytes, List<Integer> fileDescriptors) {
        try (Memory data = new Memory(bytes.remaining());
             Memory control = new Memory(maxControlSize)) {
            data.getByteBuffer(0, data.size()).put(bytes);
            int controlLength = controlHeaderSize + 4 * fileDescriptors.size();
            control.setLong(0, controlLength);
            control.setInt(8, socketLevel);
            control.setInt(12, fileDescriptorsMessage);
            for (int i = 0; i < fileDescriptors.size(); i++)
                control.setInt(controlHeaderSize + 4L * i, fileDescriptors.get(i));
            for (long sentByteCount = 0; sentByteCount < data.size(); ) {
                boolean withControl = sentByteCount == 0 && !fileDescriptors.isEmpty();
                try (Memory vector = vector(data.share(sentByteCount),
                        data.size() - sentByteCount);
                     Memory message = message(vector, withControl ? control : Pointer.NULL,
                             withControl ? Math.ceilDiv(controlLength, 8) * 8 : 0)) {
                    long length = Libc.INSTANCE.sendmsg(fileDescriptor, message, noSignal);
                    if (length == -1)
                        throw new IllegalStateException(
                                "Unable to write to a socket (error " + Native.getLastError() +
                                ")");
                    sentByteCount += length;
                }
            }
        }
    }

    private static Memory vector(Pointer data, long length) {
        Memory vector = new Memory(16);
        vector.setPointer(0, data);
        vector.setLong(8, length);
        return vector;
    }

    private static Memory message(Memory vector, Pointer control, long controlLength) {
        Memory message = new Memory(56);
        message.clear();
        message.setPointer(16, vector);
        message.setLong(24, 1);
        message.setPointer(32, control);
        message.setLong(40, controlLength);
        return message;
    }

    /** Null when there is nothing to read and wait is false. */
    ByteBuffer receive(boolean wait) {
        ByteBuffer bytes = receiveOnce(wait);
        if (bytes != null && !bytes.hasRemaining())
            throw new IllegalStateException("The other end of a socket is gone");
        return bytes;
    }

    /** Reads until the other end closes the socket. */
    ByteBuffer receiveAll() {
        ByteBuffer bytes = ByteBuffer.allocate(0);
        for (ByteBuffer received; (received = receiveOnce(true)).hasRemaining(); )
            bytes = joinedBytes(bytes, received);
        return bytes;
    }

    /** Empty when the other end is gone. Null when there is nothing to read and wait is false. */
    private ByteBuffer receiveOnce(boolean wait) {
        try (Memory vector = vector(receivedBytes, receivedBytes.size());
             Memory message = message(vector, receivedControl, receivedControl.size())) {
            long length = Libc.INSTANCE.recvmsg(fileDescriptor, message,
                    closeReceivedOnExec | (wait ? 0 : dontWait));
            if (length == -1 && Native.getLastError() == Libc.againError)
                return null;
            if (length <= 0)
                return ByteBuffer.allocate(0);
            if (message.getLong(40) >= controlHeaderSize)
                for (long i = controlHeaderSize; i < receivedControl.getLong(0); i += 4)
                    receivedFileDescriptors.add(receivedControl.getInt(i));
            ByteBuffer bytes = ByteBuffer.allocate((int) length).order(ByteOrder.nativeOrder());
            bytes.put(receivedBytes.getByteBuffer(0, length));
            return bytes.flip();
        }
    }

    static ByteBuffer joinedBytes(ByteBuffer bytes, ByteBuffer otherBytes) {
        return ByteBuffer.allocate(bytes.remaining() + otherBytes.remaining())
                         .order(ByteOrder.nativeOrder()).put(bytes).put(otherBytes).flip();
    }

    boolean hasInput() {
        return Libc.waitForInput(List.of(fileDescriptor), Duration.ZERO);
    }

    boolean waitForInput(Instant endTime) {
        Duration remainingDuration = Duration.between(Instant.now(), endTime);
        return !remainingDuration.isNegative() &&
               Libc.waitForInput(List.of(fileDescriptor), remainingDuration);
    }

    int takeFileDescriptor() {
        return receivedFileDescriptors.remove();
    }

    @Override
    public void close() {
        Libc.INSTANCE.close(fileDescriptor);
    }

}
