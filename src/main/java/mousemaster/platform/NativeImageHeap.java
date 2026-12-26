package mousemaster.platform;

import org.graalvm.nativeimage.RuntimeOptions;

/** The Java heap of a native image: of the executable, or of a library in it. */
public class NativeImageHeap {

    public static final boolean inNativeImage =
            System.getProperty("org.graalvm.nativeimage.imagecode") != null;

    /** Runs a full collection and gives the free memory to the system. Other collections keep
     *  some of it for the next objects. */
    public static void shrink() {
        RuntimeOptions.set("MaxHeapFree", 1L);
        System.gc();
        RuntimeOptions.set("MaxHeapFree", 0L);
    }

    private static boolean maxNewSizeCanChange = true;

    /** A collection starts when the new objects reach this size, 0 for the default size. With
     *  GraalVM 25.0, the last release for Intel Macs, the size cannot change after startup. */
    public static void setMaxNewSize(long byteCount) {
        if (!maxNewSizeCanChange)
            return;
        try {
            RuntimeOptions.set("MaxNewSize", byteCount);
        } catch (IllegalStateException e) {
            maxNewSizeCanChange = false;
        }
    }

}
