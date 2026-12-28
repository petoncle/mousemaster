package mousemaster.platform.linux;

import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.NativeLong;
import com.sun.jna.Pointer;

/**
 * Asks the X server which process opened a window. An app in a sandbox, such as Flatpak, does not
 * know its process id outside of the sandbox, so its _NET_WM_PID is missing or wrong.
 */
final class X11ProcessReader {

    private static final byte queryClientIdsRequest = 4;
    private static final int processIdMask = 2;

    private final Pointer connection = Xcb.INSTANCE.xcb_connect(null, null);
    private final Memory extensionName = new Memory(16);
    private final Memory extension = new Memory(16);
    private final Memory requestType = new Memory(24);

    X11ProcessReader() {
        extensionName.setString(0, "X-Resource");
        extension.clear();
        extension.setPointer(0, extensionName);
        requestType.clear();
        requestType.setLong(0, 1);
        requestType.setPointer(8, extension);
        requestType.setByte(16, queryClientIdsRequest);
    }

    /** Null when the X server does not know the process, or when the app is gone. */
    Integer processId(NativeLong window) {
        try (Memory request = new Memory(16); Memory vectors = new Memory(48)) {
            request.clear();
            request.setInt(4, 1);
            request.setInt(8, window.intValue());
            request.setInt(12, processIdMask);
            // XCB needs two free vectors before the one of the request.
            vectors.setPointer(32, request);
            vectors.setLong(40, request.size());
            int requestNumber = Xcb.INSTANCE.xcb_send_request(connection, Xcb.checkedRequest,
                    vectors.share(32), requestType);
            Pointer reply = Xcb.INSTANCE.xcb_wait_for_reply(connection, requestNumber, null);
            if (reply == null)
                return null;
            int processCount = reply.getInt(8);
            Integer processId = processCount == 0 ? null : reply.getInt(44);
            Native.free(Pointer.nativeValue(reply));
            return processId;
        }
    }

}
