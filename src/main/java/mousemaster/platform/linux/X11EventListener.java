package mousemaster.platform.linux;

import com.sun.jna.Memory;

interface X11EventListener {

    void eventReceived(Memory event);

}
