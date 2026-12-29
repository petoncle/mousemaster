package mousemaster.platform.linux;

import mousemaster.screen.Rectangle;

record LinuxAppWindow(int processId, String title, boolean active, Rectangle frameRectangle,
                      Rectangle contentRectangle, Rectangle rectangleWithShadow) {
}
