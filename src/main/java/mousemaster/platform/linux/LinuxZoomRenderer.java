package mousemaster.platform.linux;

import io.qt.core.QRectF;
import io.qt.core.Qt;
import io.qt.gui.QImage;
import io.qt.gui.QPainter;
import mousemaster.Clock;
import mousemaster.hint.StillScreenWait;
import mousemaster.qt.ImageChunks;
import mousemaster.qt.WindowSurface;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;
import mousemaster.screen.ScreenManager;
import mousemaster.zoom.Zoom;

import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.time.Instant;
import java.util.List;

final class LinuxZoomRenderer {

    private final LinuxDesktop desktop;
    private final Clock clock;
    private final WindowSurface surface;
    private Zoom renderedZoom;
    private Screen screen;
    private QImage screenImage;
    private QImage zoomedImage;
    /** Null when the capture of the screen is still. A desktop can animate the change of a
     *  screen, and the zoom keeps its capture. */
    private Instant stillCaptureWaitStartTime;

    LinuxZoomRenderer(LinuxDesktop desktop, Clock clock) {
        this.desktop = desktop;
        this.clock = clock;
        surface = desktop.windowSystem().createSurface();
    }

    WindowSurface surface() {
        return surface;
    }

    void render(Zoom zoom) {
        Rectangle screenRectangle = zoom.screenRectangle();
        Screen zoomScreen = ScreenManager.nearestScreenContaining(
                desktop.windowSystem().screens(), screenRectangle.x(), screenRectangle.y());
        if (!zoomScreen.rectangle().equals(screenRectangle))
            throw new IllegalStateException("The screen of the zoom is gone");
        if (!zoomScreen.equals(screen)) {
            boolean screenChanged = screen != null;
            hide();
            screen = zoomScreen;
            screenImage = new QImage(screenRectangle.width(), screenRectangle.height(),
                    QImage.Format.Format_RGB32);
            zoomedImage = new QImage(screenRectangle.width(), screenRectangle.height(),
                    QImage.Format.Format_ARGB32_Premultiplied);
            surface.cover(screen);
            capture();
            if (screenChanged) {
                stillCaptureWaitStartTime = clock.now();
                return;
            }
        }
        else if (stillCaptureWaitStartTime != null) {
            if (!captureAgainIsStill() && clock.now().isBefore(
                    stillCaptureWaitStartTime.plus(StillScreenWait.maxWaitDuration)))
                return;
            stillCaptureWaitStartTime = null;
        }
        // No new capture where it would make our windows flicker.
        else if (!desktop.capturedOverlayShowing(screen))
            capture();
        else if (zoom.equals(renderedZoom))
            return;
        renderedZoom = zoom;
        QPainter painter = new QPainter(zoomedImage);
        painter.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform);
        painter.setCompositionMode(QPainter.CompositionMode.CompositionMode_Source);
        painter.drawImage(
                new QRectF(0, 0, screenRectangle.width(), screenRectangle.height()),
                screenImage,
                new QRectF(zoom.unzoomedX(screenRectangle.x()) - screenRectangle.x(),
                        zoom.unzoomedY(screenRectangle.y()) - screenRectangle.y(),
                        screenRectangle.width() / zoom.percent(),
                        screenRectangle.height() / zoom.percent()));
        // Some captures leave the opacity of their pixels out.
        painter.setCompositionMode(QPainter.CompositionMode.CompositionMode_DestinationOver);
        painter.fillRect(zoomedImage.rect(), Qt.GlobalColor.black);
        painter.end();
        painter.dispose();
        surface.draw(zoomedImage, List.of(new Rectangle(0, 0, screenRectangle.width(),
                screenRectangle.height())));
    }

    private void capture() {
        ImageChunks.pixels(screenImage).put(capturedPixels());
    }

    private boolean captureAgainIsStill() {
        IntBuffer capturedPixels = capturedPixels();
        boolean still = capturedPixels.equals(ImageChunks.pixels(screenImage));
        ImageChunks.pixels(screenImage).put(capturedPixels);
        return still;
    }

    private IntBuffer capturedPixels() {
        return desktop.capture(screen).pixels().duplicate().order(ByteOrder.LITTLE_ENDIAN)
                      .asIntBuffer();
    }

    void hide() {
        if (screen == null)
            return;
        surface.hide();
        screenImage.dispose();
        zoomedImage.dispose();
        screen = null;
        renderedZoom = null;
        stillCaptureWaitStartTime = null;
    }

}
