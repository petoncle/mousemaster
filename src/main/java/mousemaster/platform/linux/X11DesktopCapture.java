package mousemaster.platform.linux;

import com.sun.jna.NativeLong;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.NativeLongByReference;
import mousemaster.platform.linux.X11WindowSystem.Window;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * An image of the screen also shows our own windows, so we read the windows of the apps one by one.
 * With a compositor, a window that another one covers still has its whole image.
 */
final class X11DesktopCapture {

    private static final Xlib x11 = Xlib.INSTANCE;
    private static final int transparentDepth = 32;
    /** Each color of a pixel has 10 bits. */
    private static final int tenBitDepth = 30;
    private static final NativeLong allPlanes = new NativeLong(-1);
    private static final NativeLong nameProperty = new NativeLong(39);

    private final X11WindowSystem windowSystem;
    private final Pointer display;
    /** The image behind the windows on a desktop that has no window for it. */
    private final NativeLong wallpaperProperty;

    X11DesktopCapture(X11WindowSystem windowSystem) {
        this.windowSystem = windowSystem;
        display = windowSystem.display();
        wallpaperProperty = windowSystem.atom("_XROOTPMAP_ID");
    }

    LinuxCapturedImage capture(Screen screen) {
        Rectangle rectangle = screen.rectangle();
        ByteBuffer pixels = ByteBuffer.allocate(4 * rectangle.width() * rectangle.height())
                                      .order(ByteOrder.LITTLE_ENDIAN);
        X11SharedMemory memory = new X11SharedMemory(display, pixels.capacity());
        for (Window window : windowsShowingIn(rectangle)) {
            Rectangle shownRectangle = window.rectangle().intersection(rectangle);
            Pointer image = memory.createImage(window.visual(), window.depth(),
                    shownRectangle.width(), shownRectangle.height());
            // The window can be gone by now.
            if (Xext.INSTANCE.XShmGetImage(display, window.id(), image,
                    shownRectangle.x() - window.rectangle().x() - window.borderWidth(),
                    shownRectangle.y() - window.rectangle().y() - window.borderWidth(),
                    allPlanes)) {
                ByteBuffer windowPixels = memory.pixels().getByteBuffer(0,
                        4L * shownRectangle.width() * shownRectangle.height());
                if (window.depth() == tenBitDepth)
                    new LinuxCapturedImage(windowPixels, shownRectangle.width(),
                            shownRectangle.height()).reduceColorsTo8Bits();
                draw(windowPixels, window.depth() == transparentDepth, pixels, rectangle,
                        shownRectangle);
            }
            x11.XFree(image);
        }
        memory.dispose();
        return new LinuxCapturedImage(pixels, rectangle.width(), rectangle.height());
    }

    /** The last window is on top. */
    private Deque<Window> windowsShowingIn(Rectangle rectangle) {
        Deque<Window> windows = new ArrayDeque<>();
        boolean covered = false;
        for (NativeLong id : windowSystem.topLevelWindows().reversed()) {
            if (covered)
                break;
            if (windowSystem.isOwnWindow(id))
                continue;
            Window window = windowSystem.window(id);
            if (window != null && isGuardWindow(window))
                break;
            if (window == null || !window.visible() || !window.drawable() ||
                window.rectangle().intersection(rectangle).isEmpty())
                continue;
            windows.addFirst(window);
            covered = window.depth() != transparentDepth && window.rectangle().contains(rectangle);
        }
        byte[] wallpaper = X11WindowSystem.readProperty(display, windowSystem.rootWindow(),
                wallpaperProperty, false).bytes();
        if (!covered && wallpaper.length == 8) {
            Window rootWindow = windowSystem.window(windowSystem.rootWindow());
            NativeLong wallpaperId = new NativeLong(
                    ByteBuffer.wrap(wallpaper).order(ByteOrder.nativeOrder()).getLong());
            IntByReference width = new IntByReference();
            IntByReference height = new IntByReference();
            // After a change of the screens, the wallpaper can have the old size.
            if (x11.XGetGeometry(display, wallpaperId, new NativeLongByReference(),
                    new IntByReference(), new IntByReference(), width, height,
                    new IntByReference(), new IntByReference()) != 0)
                windows.addFirst(new Window(wallpaperId,
                        new Rectangle(0, 0, width.getValue(), height.getValue()), 0,
                        rootWindow.visual(), rootWindow.depth(), true, true));
        }
        return windows;
    }

    /** GNOME and Cinnamon keep the minimized windows below this window, still visible to X11. */
    private boolean isGuardWindow(Window window) {
        return !window.drawable() && new String(
                X11WindowSystem.readProperty(display, window.id(), nameProperty, false).bytes(),
                StandardCharsets.ISO_8859_1).endsWith(" guard window");
    }

    private static void draw(ByteBuffer source, boolean transparent, ByteBuffer destination,
                             Rectangle destinationRectangle, Rectangle shownRectangle) {
        IntBuffer sourcePixels = source.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
        IntBuffer destinationPixels = destination.asIntBuffer();
        for (int y = 0; y < shownRectangle.height(); y++) {
            int sourceStart = y * shownRectangle.width();
            int destinationStart = (shownRectangle.y() - destinationRectangle.y() + y) *
                                   destinationRectangle.width() + shownRectangle.x() -
                                   destinationRectangle.x();
            if (!transparent) {
                destinationPixels.put(destinationStart, sourcePixels, sourceStart,
                        shownRectangle.width());
                continue;
            }
            for (int x = 0; x < shownRectangle.width(); x++)
                destinationPixels.put(destinationStart + x,
                        blended(sourcePixels.get(sourceStart + x),
                                destinationPixels.get(destinationStart + x)));
        }
    }

    /** The colors of the upper pixel are already multiplied by its opacity. */
    private static int blended(int upper, int lower) {
        int lowerWeight = 255 - (upper >>> 24);
        if (lowerWeight == 0)
            return upper;
        int blended = 0;
        for (int shift = 0; shift < 24; shift += 8)
            blended |= Math.min(255, (upper >>> shift & 255) +
                                     (lower >>> shift & 255) * lowerWeight / 255) << shift;
        return blended;
    }

}
