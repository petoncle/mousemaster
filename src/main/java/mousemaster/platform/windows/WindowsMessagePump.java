package mousemaster.platform.windows;

import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.WinUser;
import com.sun.jna.win32.StdCallLibrary;

/**
 * Handles the messages of the windows and the hooks of the thread that calls it. The main loop
 * calls it all the time: a WinUser.MSG and the type mapper of W32APIOptions would allocate at
 * each call.
 */
class WindowsMessagePump {

    interface MessageUser32 extends StdCallLibrary {
        MessageUser32 INSTANCE = Native.load("user32", MessageUser32.class);

        boolean PeekMessageW(Pointer lpMsg, Pointer hWnd, int wMsgFilterMin, int wMsgFilterMax,
                             int wRemoveMsg);

        boolean TranslateMessage(Pointer lpMsg);

        Pointer DispatchMessageW(Pointer lpMsg);
    }

    private final Memory message = new Memory(new WinUser.MSG().size());

    void pump() {
        while (MessageUser32.INSTANCE.PeekMessageW(message, null, 0, 0,
                ExtendedUser32.PM_REMOVE)) {
            MessageUser32.INSTANCE.TranslateMessage(message);
            MessageUser32.INSTANCE.DispatchMessageW(message);
        }
    }

}
