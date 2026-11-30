package mousemaster.platform.windows;

import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.GDI32;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinGDI;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.platform.win32.WinUser;
import com.sun.jna.ptr.PointerByReference;
import io.qt.gui.QPainter;
import mousemaster.Rectangle;
import mousemaster.Screen;
import mousemaster.qt.ImageChunks;
import mousemaster.renderer.LayeredWindow;
import mousemaster.renderer.IndicatorRenderer;
import mousemaster.renderer.IndicatorRenderer.WindowImage;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * An indicator window or the layered window of a hint mesh: UpdateLayeredWindow moves it and
 * replaces its pixels in one call, which a Qt window cannot do. It is painted across cores, and
 * redraws and sends only where it changed. It is shown once and never hidden: a window that
 * shows reaches the screen a frame after the others are updated.
 */
final class WindowsLayeredWindow implements LayeredWindow {

    private final boolean grows;
    private final WinDef.HWND hwnd;
    // Kept in a field: the callback must outlive the registration.
    private final WinUser.WindowProc windowProc;
    private WinDef.HDC memoryDc;
    private WinNT.HANDLE previousBitmap;
    private WinDef.HBITMAP dib;
    private ByteBuffer dibBuffer;
    private int dibWidth;
    private int dibHeight;
    private Rectangle rectangle = new Rectangle(0, 0, 1, 1);
    private List<WindowImage> windowImages = List.of();
    private Rectangle unsentArea;
    /** The pixels outside it are transparent. */
    private Rectangle drawnArea;
    private double opacity = 1;
    private boolean cleared;
    private int sentAlpha;
    private boolean showing;

    /** A window that grows keeps its rectangle while its images move and grow a little. */
    WindowsLayeredWindow(boolean grows) {
        this.grows = grows;
        WinUser.WNDCLASSEX windowClass = new WinUser.WNDCLASSEX();
        windowProc = WindowsLayeredWindow::windowProc;
        windowClass.lpszClassName = "MousemasterLayeredWindow";
        windowClass.lpfnWndProc = windowProc;
        User32.INSTANCE.RegisterClassEx(windowClass);
        hwnd = User32.INSTANCE.CreateWindowEx(0, windowClass.lpszClassName,
                "MousemasterLayered", WinUser.WS_POPUP, 0, 0, 1, 1, null, null,
                Kernel32.INSTANCE.GetModuleHandle(null), null);
    }

    WinDef.HWND hwnd() {
        return hwnd;
    }

    /** Nothing is painted: a redraw of every window on the desktop only validates it. */
    static WinDef.LRESULT windowProc(WinDef.HWND hwnd, int uMsg, WinDef.WPARAM wParam,
                                     WinDef.LPARAM lParam) {
        if (uMsg != WinUser.WM_PAINT)
            return User32.INSTANCE.DefWindowProc(hwnd, uMsg, wParam, lParam);
        ExtendedUser32.INSTANCE.ValidateRect(hwnd, null);
        return new WinDef.LRESULT(0);
    }

    /**
     * Draws the images, in z order, and tells whether {@link #send} has something to put on
     * the screen.
     */
    boolean draw(List<WindowImage> windowImages) {
        Rectangle imagesRectangle = windowImages.isEmpty() ? null :
                Rectangle.union(windowImages.stream().map(WindowImage::rectangle).toList());
        Rectangle rectangle = imagesRectangle == null ?
                new Rectangle(this.rectangle.x(), this.rectangle.y(), 1, 1) :
                grows ? grownRectangle(this.rectangle, imagesRectangle,
                        WindowsScreen.findScreens().stream().map(Screen::rectangle).toList()) :
                imagesRectangle;
        if (showing && rectangle.width() == this.rectangle.width() &&
            rectangle.height() == this.rectangle.height() &&
            sameInRectangle(windowImages, rectangle)) {
            boolean moved = !rectangle.equals(this.rectangle);
            if (moved)
                unsentArea = rectangle;
            this.rectangle = rectangle;
            this.windowImages = windowImages;
            return moved;
        }
        Rectangle dirty = showing && rectangle.equals(this.rectangle) ?
                IndicatorRenderer.changedRectangle(windowImages, this.windowImages) : rectangle;
        this.windowImages = windowImages;
        draw(rectangle, dirty, (painter, area) -> {
            Rectangle screenArea = new Rectangle(rectangle.x() + area.x(),
                    rectangle.y() + area.y(), area.width(), area.height());
            for (WindowImage windowImage : windowImages)
                if (!windowImage.rectangle().intersection(screenArea).isEmpty())
                    painter.drawImage(windowImage.x() - rectangle.x(),
                            windowImage.y() - rectangle.y(), windowImage.image());
        });
        return changed();
    }

    @Override
    public void draw(Rectangle rectangle, Rectangle dirty,
                     BiConsumer<QPainter, Rectangle> paintArea) {
        boolean moved = !rectangle.equals(this.rectangle);
        Rectangle area = moved ? rectangle : dirty.intersection(rectangle);
        // The first draw after a clear erases what the window held before.
        if (cleared && !moved && drawnArea != null)
            area = Rectangle.union(List.of(area, drawnArea)).intersection(rectangle);
        drawnArea = cleared || moved || drawnArea == null ? dirty.intersection(rectangle) :
                Rectangle.union(List.of(drawnArea, area));
        cleared = false;
        this.rectangle = rectangle;
        if (area.isEmpty())
            return;
        reserve(rectangle.width(), rectangle.height());
        ImageChunks.paintChunks(dibBuffer, dibWidth, new Rectangle(area.x() - rectangle.x(),
                area.y() - rectangle.y(), area.width(), area.height()), paintArea);
        unsentArea = unsentArea == null ? area :
                Rectangle.union(List.of(unsentArea, area)).intersection(rectangle);
    }

    /** Through the alpha: growing back to the size of a screen takes longer than a frame. */
    @Override
    public void clear() {
        cleared = true;
    }

    @Override
    public void setOpacity(double opacity) {
        this.opacity = opacity;
    }

    /** Whether {@link #send} has something to put on the screen. */
    boolean changed() {
        return unsentArea != null || alpha() != sentAlpha;
    }

    /** Sends what {@link #draw} changed while the window shows nothing. */
    void sendHidden() {
        if (sentAlpha == 0 && unsentArea != null)
            updateLayeredWindow(0);
    }

    /** Whether the window shows on the screen: an alpha of 0 hides it. */
    boolean onScreen() {
        return showing && sentAlpha > 0;
    }

    /** Puts on the screen what {@link #draw} changed. */
    void send() {
        sentAlpha = alpha();
        updateLayeredWindow(sentAlpha);
        if (!showing) {
            showing = true;
            User32.INSTANCE.ShowWindow(hwnd, WinUser.SW_SHOWNOACTIVATE);
        }
    }

    private boolean sameInRectangle(List<WindowImage> windowImages, Rectangle rectangle) {
        if (windowImages.size() != this.windowImages.size())
            return false;
        for (int index = 0; index < windowImages.size(); index++) {
            WindowImage windowImage = windowImages.get(index);
            WindowImage shownWindowImage = this.windowImages.get(index);
            if (windowImage.image() != shownWindowImage.image() ||
                windowImage.x() - rectangle.x() != shownWindowImage.x() - this.rectangle.x() ||
                windowImage.y() - rectangle.y() != shownWindowImage.y() - this.rectangle.y())
                return false;
        }
        return true;
    }

    /**
     * The images fill more than a quarter of a grown rectangle: the window keeps it while they
     * move and grow a little. It never covers a whole screen the images do not cover: the shell
     * would demote the taskbar under it.
     */
    static Rectangle grownRectangle(Rectangle windowRectangle, Rectangle imagesRectangle,
                                    List<Rectangle> screenRectangles) {
        Rectangle screens = Rectangle.union(screenRectangles);
        Rectangle visibleRectangle = imagesRectangle.intersection(screens);
        if (windowRectangle.contains(visibleRectangle) &&
            4L * visibleRectangle.width() * visibleRectangle.height() >=
            (long) windowRectangle.width() * windowRectangle.height() &&
            screenRectangles.stream().noneMatch(screen -> windowRectangle.contains(screen) &&
                                                          !visibleRectangle.contains(screen)))
            return windowRectangle;
        int horizontalMargin = visibleRectangle.width() / 4;
        int verticalMargin = visibleRectangle.height() / 4;
        int left = Math.max(visibleRectangle.x() - horizontalMargin, screens.x());
        int top = Math.max(visibleRectangle.y() - verticalMargin, screens.y());
        int right = Math.min(visibleRectangle.x() + visibleRectangle.width() + horizontalMargin,
                screens.x() + screens.width());
        int bottom = Math.min(visibleRectangle.y() + visibleRectangle.height() + verticalMargin,
                screens.y() + screens.height());
        for (Rectangle screen : screenRectangles) {
            Rectangle rectangle = new Rectangle(left, top, right - left, bottom - top);
            if (!rectangle.contains(screen) || visibleRectangle.contains(screen))
                continue;
            if (visibleRectangle.y() > screen.y())
                top = screen.y() + 1;
            else if (visibleRectangle.y() + visibleRectangle.height() <
                     screen.y() + screen.height())
                bottom = screen.y() + screen.height() - 1;
            else if (visibleRectangle.x() > screen.x())
                left = screen.x() + 1;
            else
                right = screen.x() + screen.width() - 1;
        }
        return new Rectangle(left, top, Math.max(1, right - left), Math.max(1, bottom - top));
    }

    private int alpha() {
        return cleared ? 0 : (int) Math.round(255 * opacity);
    }

    private void updateLayeredWindow(int alpha) {
        WinUser.BLENDFUNCTION blend = new WinUser.BLENDFUNCTION();
        blend.BlendOp = WinUser.AC_SRC_OVER;
        blend.SourceConstantAlpha = (byte) alpha;
        blend.AlphaFormat = WinUser.AC_SRC_ALPHA;
        Rectangle dirty = unsentArea;
        unsentArea = null;
        if (dirty == null) {
            User32.INSTANCE.UpdateLayeredWindow(hwnd, null, null, null, null, null, 0, blend,
                    WinUser.ULW_ALPHA);
            return;
        }
        WinDef.POINT position = new WinDef.POINT(rectangle.x(), rectangle.y());
        if (dirty.equals(rectangle)) {
            User32.INSTANCE.UpdateLayeredWindow(hwnd, null, position,
                    new WinUser.SIZE(rectangle.width(), rectangle.height()), memoryDc,
                    new WinDef.POINT(0, 0), 0, blend, WinUser.ULW_ALPHA);
            return;
        }
        WinUser.SIZE size = new WinUser.SIZE(rectangle.width(), rectangle.height());
        WinDef.POINT source = new WinDef.POINT(0, 0);
        WinDef.RECT dirtyRect = new WinDef.RECT();
        dirtyRect.left = dirty.x() - rectangle.x();
        dirtyRect.top = dirty.y() - rectangle.y();
        dirtyRect.right = dirtyRect.left + dirty.width();
        dirtyRect.bottom = dirtyRect.top + dirty.height();
        position.write();
        size.write();
        source.write();
        blend.write();
        dirtyRect.write();
        ExtendedUser32.UPDATELAYEREDWINDOWINFO info =
                new ExtendedUser32.UPDATELAYEREDWINDOWINFO();
        info.cbSize = info.size();
        info.pptDst = position.getPointer();
        info.psize = size.getPointer();
        info.hdcSrc = memoryDc;
        info.pptSrc = source.getPointer();
        info.pblend = blend.getPointer();
        info.dwFlags = WinUser.ULW_ALPHA;
        info.prcDirty = dirtyRect.getPointer();
        ExtendedUser32.INSTANCE.UpdateLayeredWindowIndirect(hwnd, info);
    }

    /** The DIB only grows. */
    private void reserve(int width, int height) {
        if (dib != null && width <= dibWidth && height <= dibHeight)
            return;
        width = Math.max(width, dibWidth);
        height = Math.max(height, dibHeight);
        if (dib != null) {
            GDI32.INSTANCE.SelectObject(memoryDc, previousBitmap);
            GDI32.INSTANCE.DeleteObject(dib);
            GDI32.INSTANCE.DeleteDC(memoryDc);
        }
        WinGDI.BITMAPINFO bitmapInfo = new WinGDI.BITMAPINFO();
        bitmapInfo.bmiHeader.biSize = bitmapInfo.bmiHeader.size();
        bitmapInfo.bmiHeader.biWidth = width;
        bitmapInfo.bmiHeader.biHeight = -height;
        bitmapInfo.bmiHeader.biPlanes = 1;
        bitmapInfo.bmiHeader.biBitCount = 32;
        bitmapInfo.bmiHeader.biCompression = WinGDI.BI_RGB;
        memoryDc = GDI32.INSTANCE.CreateCompatibleDC(null);
        PointerByReference bits = new PointerByReference();
        dib = ExtendedGDI32.INSTANCE.CreateDIBSection(memoryDc, bitmapInfo,
                WinGDI.DIB_RGB_COLORS, bits, null, 0);
        previousBitmap = GDI32.INSTANCE.SelectObject(memoryDc, dib);
        Pointer dibBits = bits.getValue();
        dibBuffer = dibBits.getByteBuffer(0, 4L * width * height);
        dibWidth = width;
        dibHeight = height;
    }

}
