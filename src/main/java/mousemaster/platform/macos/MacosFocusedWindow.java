package mousemaster.platform.macos;

import mousemaster.screen.Rectangle;

/**
 * @param hash the hash of the window's accessibility element, the same at each read of the window
 * @param frame null when the window reports no frame
 * @param windowId 0 when the window server has no window for it
 */
record MacosFocusedWindow(int processId, long hash, Rectangle frame, int windowId,
                          boolean fullScreen) {
}
