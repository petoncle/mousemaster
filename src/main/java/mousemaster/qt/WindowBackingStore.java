package mousemaster.qt;

import io.qt.core.QSize;
import io.qt.gui.QBackingStore;
import io.qt.gui.QImage;

/** The image that Qt paints a window in, as large as the window. */
public final class WindowBackingStore {

    private WindowBackingStore() {
    }

    /** Frees the image, unless the window shows something. */
    public static void release(TransparentWindow window) {
        QBackingStore backingStore = window.backingStore();
        if (backingStore != null && window.showsNothing())
            resize(backingStore, 1, 1);
    }

    /** Makes a released image again, before Qt does it when it paints the window. On Windows, Qt
     *  is slower: it fills the image on one core. */
    public static void reserve(TransparentWindow window) {
        QBackingStore backingStore = window.backingStore();
        if (backingStore == null)
            return;
        QSize size = backingStore.size();
        boolean released = size.width() == 1 && size.height() == 1;
        size.dispose();
        if (!released)
            return;
        resize(backingStore, window.width(), window.height());
        if (backingStore.paintDevice() instanceof QImage image) {
            if (window.surface() == null)
                ImageChunks.writePages(image);
            // On Linux, the memory of a new image can hold the pixels of an old one.
            else
                ImageChunks.clear(image);
        }
    }

    private static void resize(QBackingStore backingStore, int width, int height) {
        QSize size = new QSize(width, height);
        backingStore.resize(size);
        size.dispose();
    }

}
