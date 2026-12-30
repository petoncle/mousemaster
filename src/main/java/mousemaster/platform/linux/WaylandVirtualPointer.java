package mousemaster.platform.linux;

import mousemaster.platform.linux.WaylandConnection.EventListener;

import java.util.concurrent.TimeUnit;

/**
 * A compositor does not reverse its wheel for natural scrolling. Its connection is for the send
 * thread of {@link LinuxVirtualInputDevice}, which keeps the order of the wheel and the keys.
 */
final class WaylandVirtualPointer {

    private static final int createVirtualPointerRequest = 0;
    private static final int frameRequest = 4;
    private static final int axisSourceRequest = 5;
    private static final int axisDiscreteRequest = 7;
    private static final int wheelSource = 0;
    private static final int verticalAxis = 0;
    private static final int horizontalAxis = 1;
    /** The distance of a notch for libinput, in the fixed-point numbers of Wayland. */
    private static final int notchDistance = 15 * 256;

    private final WaylandConnection connection = new WaylandConnection();
    private final int object;

    WaylandVirtualPointer() {
        int manager =
                connection.bind("zwlr_virtual_pointer_manager_v1", 1, EventListener.none);
        object = connection.newObject(EventListener.none);
        connection.request(manager, createVirtualPointerRequest, WaylandConnection.noObject,
                object);
    }

    /** A positive notch count turns the wheel up or right, as in the kernel. */
    void sendWheel(boolean horizontal, int notchCount) {
        // A positive value of Wayland scrolls down.
        int waylandNotchCount = horizontal ? notchCount : -notchCount;
        connection.request(object, axisSourceRequest, wheelSource);
        connection.request(object, axisDiscreteRequest,
                (int) TimeUnit.NANOSECONDS.toMillis(System.nanoTime()),
                horizontal ? horizontalAxis : verticalAxis, waylandNotchCount * notchDistance,
                waylandNotchCount);
        connection.request(object, frameRequest);
    }

}
