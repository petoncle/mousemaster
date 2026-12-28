package mousemaster.platform.linux;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

public interface Libc extends Library {

    Libc INSTANCE = Native.load("c", Libc.class);

    int readWrite = 2;
    int nonBlocking = 0x800;
    int closeOnExec = 0x80000;
    int againError = 11;
    short pollIn = 1;
    int memoryFileCloseOnExec = 1;
    int readProtection = 1;
    int writeProtection = 2;
    int sharedMapping = 1;
    int privateMapping = 2;
    int privateSegment = 0;
    int createSegment = 0x200;
    int ownerReadWrite = 0x180;
    int removeSegment = 0;

    int open(String path, int flags);

    int close(int fileDescriptor);

    int pipe2(int[] fileDescriptors, int flags);

    long read(int fileDescriptor, byte[] buffer, long length);

    long write(int fileDescriptor, byte[] buffer, long length);

    int ioctl(int fileDescriptor, long request, int argument);

    int ioctl(int fileDescriptor, long request, byte[] argument);

    int poll(byte[] pollFileDescriptors, long count, int timeoutMillis);

    int inotify_init1(int flags);

    int inotify_add_watch(int fileDescriptor, String path, int mask);

    int getuid();

    int socket(int family, int type, int protocol);

    int connect(int fileDescriptor, byte[] address, int length);

    long sendmsg(int fileDescriptor, Pointer message, int flags);

    long recvmsg(int fileDescriptor, Pointer message, int flags);

    int memfd_create(String name, int flags);

    int ftruncate(int fileDescriptor, long length);

    Pointer mmap(Pointer address, long length, int protection, int flags, int fileDescriptor,
                 long offset);

    int munmap(Pointer address, long length);

    int shmget(int key, long size, int flags);

    Pointer shmat(int segmentId, Pointer address, int flags);

    int shmdt(Pointer address);

    int shmctl(int segmentId, int command, Pointer buffer);

    /** Ends the process without the C++ destructors that are Qt tearing itself down. */
    void _exit(int status);

    int execv(String path, String[] argv);

    int malloc_trim(long padding);

    static boolean waitForInput(List<Integer> fileDescriptors, Duration timeout) {
        ByteBuffer pollFileDescriptors = ByteBuffer.allocate(8 * fileDescriptors.size())
                                                   .order(ByteOrder.nativeOrder());
        for (int fileDescriptor : fileDescriptors)
            pollFileDescriptors.putInt(fileDescriptor).putShort(pollIn).putShort((short) 0);
        return INSTANCE.poll(pollFileDescriptors.array(), fileDescriptors.size(),
                (int) timeout.toMillis()) > 0;
    }

    static byte[] readAll(int fileDescriptor, Duration timeout) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[1 << 16];
        Instant endTime = Instant.now().plus(timeout);
        for (Duration remainingDuration = timeout; !remainingDuration.isNegative();
             remainingDuration = Duration.between(Instant.now(), endTime)) {
            if (!waitForInput(List.of(fileDescriptor), remainingDuration))
                break;
            int length = (int) INSTANCE.read(fileDescriptor, buffer, buffer.length);
            if (length <= 0)
                return bytes.toByteArray();
            bytes.write(buffer, 0, length);
        }
        return new byte[0];
    }

}
