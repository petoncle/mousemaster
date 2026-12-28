package mousemaster.platform.linux;

import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;

final class X11SharedMemory {

    private static final int zPixmap = 2;

    private final Pointer display;
    private final Pointer pixels;
    private final Memory segment = new Memory(32);

    X11SharedMemory(Pointer display, long size) {
        this.display = display;
        int segmentId = Libc.INSTANCE.shmget(Libc.privateSegment, size,
                Libc.createSegment | Libc.ownerReadWrite);
        if (segmentId == -1)
            throw new IllegalStateException(
                    "Unable to create shared memory (error " + Native.getLastError() + ")");
        pixels = Libc.INSTANCE.shmat(segmentId, null, 0);
        if (Pointer.nativeValue(pixels) == -1) {
            int error = Native.getLastError();
            Libc.INSTANCE.shmctl(segmentId, Libc.removeSegment, null);
            throw new IllegalStateException("Unable to map shared memory (error " + error + ")");
        }
        segment.setInt(8, segmentId);
        segment.setPointer(16, pixels);
        segment.setInt(24, 0);
        Xext.INSTANCE.XShmAttach(display, segment);
        Xlib.INSTANCE.XSync(display, false);
        // The system frees the memory when we and the X server have both detached from it.
        Libc.INSTANCE.shmctl(segmentId, Libc.removeSegment, null);
    }

    Pointer pixels() {
        return pixels;
    }

    /** The caller frees it with XFree. */
    Pointer createImage(Pointer visual, int depth, int width, int height) {
        return Xext.INSTANCE.XShmCreateImage(display, visual, depth, zPixmap, pixels, segment,
                width, height);
    }

    void dispose() {
        Xext.INSTANCE.XShmDetach(display, segment);
        Xlib.INSTANCE.XSync(display, false);
        Libc.INSTANCE.shmdt(pixels);
    }

}
