package mousemaster.platform.linux;

import mousemaster.keyboard.KeyboardLayout;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;

import java.time.Duration;
import java.util.List;

interface LinuxDesktop {

    LinuxWindowSystem windowSystem();

    LinuxMousePositionReader mousePositionReader();

    void update();

    KeyboardLayout activeKeyboardLayout();

    LinuxKeyRepeat keyRepeat();

    default Duration pauseDurationBeforeModifier() {
        return Duration.ZERO;
    }

    /** True when the position of our device covers only the screen of the pointer. */
    default boolean positionCoversOnlyPointerScreen() {
        return false;
    }

    /** Null when the wheel goes through our input device. */
    default WaylandVirtualPointer virtualPointer() {
        return null;
    }

    /** True when the desktop reverses the direction of the wheel. */
    default boolean naturalScrolling() {
        return false;
    }

    /** Null when no window is active, or when the desktop does not tell which one is. */
    LinuxActiveWindow activeWindow();

    /** Null when no window is active, or when the desktop does not tell it. */
    Rectangle activeWindowRectangle();

    /** Front to back. Empty when the desktop does not tell them. */
    List<LinuxAppWindow> windows();

    /** Without our own windows. */
    LinuxCapturedImage capture(Screen screen);

    /** Frees the images that the captures reuse. */
    default void releaseCaptureImages() {
    }

    default boolean capturedOverlayShowing(Screen screen) {
        return false;
    }

    LinuxClipboard clipboard();

    /** Relative to the hotspot. Null when the desktop does not tell it. */
    default Rectangle cursorRectangle() {
        return null;
    }

    /** Undoes what the desktop would keep after our process. */
    default void close() {
    }

}
