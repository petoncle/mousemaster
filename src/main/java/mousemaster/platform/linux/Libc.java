package mousemaster.platform.linux;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.time.Duration;
import java.util.List;

public interface Libc extends Library {

    Libc INSTANCE = Native.load("c", Libc.class);

    int readWrite = 2;
    int nonBlocking = 0x800;
    int closeOnExec = 0x80000;
    int againError = 11;
    short pollIn = 1;
    int privateSegment = 0;
    int createSegment = 0x200;
    int ownerReadWrite = 0x180;
    int removeSegment = 0;

    int open(String path, int flags);

    int close(int fileDescriptor);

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

}
