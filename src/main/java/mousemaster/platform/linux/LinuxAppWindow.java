package mousemaster.platform.linux;

import mousemaster.screen.Rectangle;

/** The process id is null when the desktop does not tell it. */
record LinuxAppWindow(Integer processId, String title, boolean active, Rectangle frameRectangle,
                      Rectangle contentRectangle, Rectangle rectangleWithShadow) {
}
