package mousemaster.renderer;

import io.qt.gui.QImage;
import io.qt.gui.QPainter;
import mousemaster.MousemasterApplication;
import mousemaster.qt.PaintedArea;
import mousemaster.qt.QtManager;
import mousemaster.screen.Rectangle;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.ref.WeakReference;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class TransparentWindowTest {

    private static boolean qtAvailable;
    private boolean painterActive;

    @BeforeAll
    static void initializeQt() {
        MousemasterApplication.tempDirectory =
                System.getProperty("java.io.tmpdir") + "/mousemaster-transparent-window-test";
        try {
            QtManager.initialize();
        } catch (Throwable alreadyInitializedByAnotherTest) {
        }
        try {
            new QImage(1, 1, QImage.Format.Format_ARGB32_Premultiplied).dispose();
            qtAvailable = true;
        } catch (Throwable e) {
            qtAvailable = false;
        }
    }

    @Test
    void aGarbageCollectionDuringAPaintLeavesThePainterActive() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        OffScreenWindow window = new OffScreenWindow();
        PaintedArea area = new PaintedArea(window) {
            @Override
            protected void paint(QPainter painter, Rectangle dirty) {
                collectGarbage();
                painterActive = painter.isActive();
            }
        };
        window.setGeometry(0, 0, 100, 100);
        area.setGeometry(0, 0, 100, 100);
        area.show();
        window.show();
        window.update();
        window.paintUpdates();
        window.dispose();
        assertTrue(painterActive);
    }

    private static void collectGarbage() {
        WeakReference<Object> garbage = new WeakReference<>(new Object());
        while (garbage.get() != null)
            System.gc();
        try {
            // Qt Jambi frees the native objects of the garbage on another thread.
            Thread.sleep(100);
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        }
    }

}
