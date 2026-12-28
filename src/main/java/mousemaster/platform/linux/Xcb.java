package mousemaster.platform.linux;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;

public interface Xcb extends Library {

    Xcb INSTANCE = Native.load("xcb", Xcb.class);
    int checkedRequest = 1;

    Pointer xcb_connect(String displayName, Pointer screen);

    void xcb_disconnect(Pointer connection);

    int xcb_send_request(Pointer connection, int flags, Pointer vectors, Pointer requestType);

    Pointer xcb_wait_for_reply(Pointer connection, int requestNumber, Pointer error);

}
