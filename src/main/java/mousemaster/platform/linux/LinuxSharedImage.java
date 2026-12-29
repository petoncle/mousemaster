package mousemaster.platform.linux;

import com.sun.jna.Pointer;
import io.qt.gui.QImage;
import mousemaster.screen.Rectangle;

import java.nio.ByteBuffer;
import java.util.Collection;

final class LinuxSharedImage {

    private final Pointer pointer;
    private final ByteBuffer pixels;
    private final int width;

    LinuxSharedImage(Pointer pointer, int width, int height) {
        this.pointer = pointer;
        this.width = width;
        pixels = pointer.getByteBuffer(0, 4L * width * height);
    }

    void copy(QImage source, Collection<Rectangle> rectangles) {
        ByteBuffer sourcePixels = source.bits();
        for (Rectangle rectangle : rectangles)
            for (int y = rectangle.y(); y < rectangle.y() + rectangle.height(); y++) {
                int start = 4 * (y * width + rectangle.x());
                int sourceStart = 4 * (y * source.width() + rectangle.x());
                pixels.put(start, sourcePixels, sourceStart, 4 * rectangle.width());
            }
    }

    Pointer pointer() {
        return pointer;
    }

    ByteBuffer pixels() {
        return pixels;
    }

}
