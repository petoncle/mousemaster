package mousemaster.platform.linux;

import mousemaster.Rectangle;

record LinuxAppWindow(int processId, String title, boolean active, Rectangle frameRectangle,
                      Rectangle contentRectangle, Rectangle rectangleWithShadow) {
}
