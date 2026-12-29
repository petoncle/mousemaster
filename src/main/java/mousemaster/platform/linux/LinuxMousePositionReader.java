package mousemaster.platform.linux;

import mousemaster.screen.Point;

interface LinuxMousePositionReader {

    /** Null when the desktop does not tell it. */
    Point readMousePosition();

    default boolean disturbsDesktop() {
        return false;
    }

}
