package mousemaster.platform.linux;

import io.qt.core.QRectF;
import io.qt.core.Qt;
import io.qt.gui.QImage;
import io.qt.gui.QPainter;
import mousemaster.qt.ImageChunks;
import mousemaster.qt.WindowSurface;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;
import mousemaster.screen.ScreenManager;
import mousemaster.zoom.Zoom;

import java.nio.ByteOrder;
import java.util.List;

final class LinuxZoomRenderer {

    private final LinuxDesktop desktop;
    private final WindowSurface surface;
    private Zoom renderedZoom;
    private Screen screen;
    private QImage screenImage;
    private QImage zoomedImage;

    LinuxZoomRenderer(LinuxDesktop desktop) {
        this.desktop = desktop;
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
            hide();
            screen = zoomScreen;
            screenImage = new QImage(screenRectangle.width(), screenRectangle.height(),
                    QImage.Format.Format_RGB32);
            zoomedImage = new QImage(screenRectangle.width(), screenRectangle.height(),
                    QImage.Format.Format_ARGB32_Premultiplied);
            surface.cover(screen);
            capture();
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
        LinuxCapturedImage capturedImage = desktop.capture(screen);
        ImageChunks.pixels(screenImage)
                   .put(capturedImage.pixels().duplicate().order(ByteOrder.LITTLE_ENDIAN)
                                     .asIntBuffer());
    }

    void hide() {
        if (screen == null)
            return;
        surface.hide();
        screenImage.dispose();
        zoomedImage.dispose();
        screen = null;
        renderedZoom = null;
    }

}
