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
import mousemaster.qt.ImageChunks;
import mousemaster.renderer.IndicatorRenderer;
import mousemaster.renderer.IndicatorRenderer.WindowImage;
import mousemaster.renderer.LayeredWindow;
import mousemaster.screen.Rectangle;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * An indicator window or the layered window of a hint mesh: UpdateLayeredWindow moves it and
 * replaces its pixels in one call, which a Qt window cannot do. It is painted across cores, and
 * redraws and shows only where it changed. ShowWindow runs once and the window is never hidden:
 * a window that ShowWindow shows reaches the screen a frame after the others are updated.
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
    private Rectangle changedArea;
    /** The pixels outside it are transparent. */
    private Rectangle drawnArea;
    private double opacity = 1;
    private boolean cleared;
    private int shownAlpha;
    private boolean windowShown;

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
     * Draws the images, in z order, and tells whether {@link #show} has something to put on
     * the screen.
     */
    boolean draw(List<WindowImage> windowImages, List<Rectangle> screenRectangles) {
        Rectangle imagesRectangle = windowImages.isEmpty() ? null :
                Rectangle.union(windowImages.stream().map(WindowImage::rectangle).toList());
        Rectangle rectangle = imagesRectangle == null ?
                new Rectangle(this.rectangle.x(), this.rectangle.y(), 1, 1) :
                grows ? grownRectangle(this.rectangle, imagesRectangle, screenRectangles) :
                imagesRectangle;
        if (windowShown && rectangle.width() == this.rectangle.width() &&
            rectangle.height() == this.rectangle.height() &&
            sameInRectangle(windowImages, rectangle)) {
            boolean moved = !rectangle.equals(this.rectangle);
            if (moved)
                changedArea = rectangle;
            this.rectangle = rectangle;
            this.windowImages = windowImages;
            return moved;
        }
        Rectangle dirty = windowShown && rectangle.equals(this.rectangle) ?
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
        changedArea = changedArea == null ? area :
                Rectangle.union(List.of(changedArea, area)).intersection(rectangle);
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

    /** Whether {@link #show} has something to put on the screen. */
    boolean changed() {
        return changedArea != null || alpha() != shownAlpha;
    }

    /** When the window shows nothing, gives Windows what {@link #draw} changed: {@link #show}
     *  then only changes the alpha. */
    void preload() {
        if (shownAlpha == 0 && changedArea != null)
            updateLayeredWindow(0);
    }

    /** Whether the window shows on the screen: an alpha of 0 hides it. */
    boolean onScreen() {
        return windowShown && shownAlpha > 0;
    }

    /** Puts on the screen what {@link #draw} changed. */
    void show() {
        shownAlpha = alpha();
        updateLayeredWindow(shownAlpha);
        if (!windowShown) {
            windowShown = true;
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

    static Rectangle grownRectangle(Rectangle windowRectangle, Rectangle imagesRectangle,
                                    List<Rectangle> screenRectangles) {
        Rectangle screensRectangle = Rectangle.union(screenRectangles);
        Rectangle visibleImagesRectangle = imagesRectangle.intersection(screensRectangle);
        int left;
        int top;
        int right;
        int bottom;
        if (windowRectangle.contains(visibleImagesRectangle) &&
            4L * visibleImagesRectangle.width() * visibleImagesRectangle.height() >=
            (long) windowRectangle.width() * windowRectangle.height()) {
            left = windowRectangle.x();
            top = windowRectangle.y();
            right = windowRectangle.x() + windowRectangle.width();
            bottom = windowRectangle.y() + windowRectangle.height();
        }
        else {
            int horizontalMargin = visibleImagesRectangle.width() / 4;
            int verticalMargin = visibleImagesRectangle.height() / 4;
            left = Math.max(visibleImagesRectangle.x() - horizontalMargin, screensRectangle.x());
            top = Math.max(visibleImagesRectangle.y() - verticalMargin, screensRectangle.y());
            right = Math.min(
                    visibleImagesRectangle.x() + visibleImagesRectangle.width() + horizontalMargin,
                    screensRectangle.x() + screensRectangle.width());
            bottom = Math.min(
                    visibleImagesRectangle.y() + visibleImagesRectangle.height() + verticalMargin,
                    screensRectangle.y() + screensRectangle.height());
        }
        // The shell demotes the taskbar when a topmost window contains a whole screen.
        for (Rectangle screenRectangle : screenRectangles) {
            Rectangle rectangle = new Rectangle(left, top, right - left, bottom - top);
            if (!rectangle.contains(screenRectangle) ||
                visibleImagesRectangle.contains(screenRectangle))
                continue;
            if (visibleImagesRectangle.y() > screenRectangle.y())
                top = screenRectangle.y() + 1;
            else if (visibleImagesRectangle.y() + visibleImagesRectangle.height() <
                     screenRectangle.y() + screenRectangle.height())
                bottom = screenRectangle.y() + screenRectangle.height() - 1;
            else if (visibleImagesRectangle.x() > screenRectangle.x())
                left = screenRectangle.x() + 1;
            else
                right = screenRectangle.x() + screenRectangle.width() - 1;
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
        Rectangle dirty = changedArea;
        changedArea = null;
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
        deleteDib();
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

    private void deleteDib() {
        if (dib == null)
            return;
        GDI32.INSTANCE.SelectObject(memoryDc, previousBitmap);
        GDI32.INSTANCE.DeleteObject(dib);
        GDI32.INSTANCE.DeleteDC(memoryDc);
        dib = null;
        dibBuffer = null;
        dibWidth = 0;
        dibHeight = 0;
    }

    /** Frees the image of a window that shows nothing. {@link #draw} makes it again. */
    void releaseImage() {
        if (cleared && !changed() && !onScreen())
            deleteDib();
    }

}
