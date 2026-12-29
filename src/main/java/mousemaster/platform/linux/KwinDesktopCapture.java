package mousemaster.platform.linux;

import io.qt.gui.QImage;
import mousemaster.platform.linux.DbusConnection.Variant;
import mousemaster.screen.Screen;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.util.Map;
import java.util.Set;

/** KWin leaves out the windows of the program that asks. */
final class KwinDesktopCapture {

    private static final String screenshotPath = "/org/kde/KWin/ScreenShot2";
    private static final String screenshotInterface = "org.kde.KWin.ScreenShot2";
    private static final Set<Integer> redFirstFormats =
            Set.of(QImage.Format.Format_RGBX8888.value(), QImage.Format.Format_RGBA8888.value(),
                    QImage.Format.Format_RGBA8888_Premultiplied.value());

    private final DbusConnection connection;
    private final WaylandWindowSystem windowSystem;

    KwinDesktopCapture(DbusConnection connection, WaylandWindowSystem windowSystem) {
        this.connection = connection;
        this.windowSystem = windowSystem;
    }

    LinuxCapturedImage capture(Screen screen) {
        int[] pipe = new int[2];
        Libc.INSTANCE.pipe2(pipe, Libc.closeOnExec);
        try (InputStream inputStream = new FileInputStream("/proc/self/fd/" + pipe[0])) {
            Map<?, ?> valueByName;
            try {
                valueByName = (Map<?, ?>) connection.call(KwinScript.kwinService,
                        screenshotPath, screenshotInterface, "CaptureScreen", "sa{sv}h",
                        windowSystem.output(screen).name(),
                        Map.of("native-resolution", new Variant("b", true)), pipe[1]).getFirst();
            }
            finally {
                // KWin keeps its own copy of the end that it writes to.
                Libc.INSTANCE.close(pipe[1]);
            }
            int width = (Integer) valueByName.get("width");
            int height = (Integer) valueByName.get("height");
            LinuxCapturedImage image = new LinuxCapturedImage(
                    ByteBuffer.wrap(inputStream.readNBytes(4 * width * height)), width, height);
            if (redFirstFormats.contains((Integer) valueByName.get("format")))
                image.swapRedAndBlue();
            return image;
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        finally {
            Libc.INSTANCE.close(pipe[0]);
        }
    }

}
