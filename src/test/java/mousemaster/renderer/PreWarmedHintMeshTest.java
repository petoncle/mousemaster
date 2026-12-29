package mousemaster.renderer;

import io.qt.core.QCoreApplication;
import io.qt.gui.QImage;
import mousemaster.MousemasterApplication;
import mousemaster.Os;
import mousemaster.configuration.Configuration;
import mousemaster.configuration.ConfigurationParser;
import mousemaster.configuration.PropertiesReader;
import mousemaster.hint.Hint;
import mousemaster.hint.HintMesh;
import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.qt.QtManager;
import mousemaster.qt.TransparentWindow;
import mousemaster.qt.WindowBackingStore;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;
import mousemaster.zoom.Zoom;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** A pre-warmed grid keeps its image for its first show; the stand-in elements of a pre-warmed
 *  element mesh are never on screen, so its image is not kept. */
class PreWarmedHintMeshTest {

    private static final Screen screen = new Screen(new Rectangle(0, 0, 1920, 1080), 96, 1);
    private static final Zoom zoom = new Zoom(1, screen.rectangle().center(), screen.rectangle());
    private static final List<String> keyNames =
            List.of("a", "b", "c", "d", "e", "f", "g", "h", "i", "j", "k", "l");

    private static boolean qtAvailable;

    @BeforeAll
    static void initializeQt() {
        MousemasterApplication.tempDirectory =
                System.getProperty("java.io.tmpdir") + "/mousemaster-pre-warmed-hint-mesh-test";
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

    /** 144 hints of two keys in cells of 160x90, the cells of a grid or the elements of a UI. */
    private static HintMesh hintMesh(boolean grid) throws IOException {
        List<String> lines = PropertiesReader.readPropertiesFile(new BufferedReader(
                new StringReader("""
                        idle-mode.to.hint-mode=+u
                        hint-mode.to.idle-mode=+esc
                        hint-mode.overlay.selection-keys=a b c d e f g h i j k l
                        """)));
        Configuration configuration = ConfigurationParser.parse(lines,
                KeyboardLayout.keyboardLayoutByShortName.get("uk-qwerty"));
        List<Hint> hints = new ArrayList<>();
        for (int row = 0; row < keyNames.size(); row++)
            for (int column = 0; column < keyNames.size(); column++) {
                Rectangle cell = new Rectangle(column * 160, row * 90, 160, 90);
                hints.add(new Hint(cell.x() + 80, cell.y() + 45, grid ? 160 : -1, grid ? 90 : -1,
                        List.of(Key.ofName(keyNames.get(row)), Key.ofName(keyNames.get(column))),
                        cell));
            }
        return new HintMesh.HintMeshBuilder()
                .visible(true)
                .hints(hints)
                .styleByFilter(configuration.modeMap().get("hint-mode").hintMesh()
                                            .styleByFilter())
                .build();
    }

    private static HintMeshRenderer hintMeshRenderer(List<TransparentWindow> windows) {
        return new HintMeshRenderer(() -> {
            TransparentWindow window = new OffScreenWindow();
            windows.add(window);
            return window;
        }, null, () -> {
        });
    }

    private static void waitForPackedImages(HintMeshRenderer hintMeshRenderer)
            throws InterruptedException {
        while (hintMeshRenderer.packingPixmaps()) {
            Thread.sleep(1);
            hintMeshRenderer.update(0);
        }
    }

    private static QImage windowImage(TransparentWindow window) {
        for (int event = 0; event < 10; event++)
            QCoreApplication.processEvents();
        return ((QImage) window.backingStore().paintDevice()).copy();
    }

    private static boolean buildPendingAfterPreWarmedShow(boolean grid) throws IOException {
        HintMesh hintMesh = hintMesh(grid);
        HintMeshRenderer hintMeshRenderer = hintMeshRenderer(new ArrayList<>());
        hintMeshRenderer.preWarmHintMesh(hintMesh, zoom, Set.of(screen));
        hintMeshRenderer.setHintMesh(hintMesh, zoom, false, Set.of(screen));
        boolean buildPending = hintMeshRenderer.buildPending();
        hintMeshRenderer.hideHintMesh(true);
        hintMeshRenderer.flushCache();
        return buildPending;
    }

    @Test
    void aPreWarmedGridShowsItsCachedImage() throws IOException {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        assertFalse(buildPendingAfterPreWarmedShow(true));
    }

    /** The image of the window once the grid shows, from its pixmaps or its packed image. */
    private static QImage windowImage(boolean packed, boolean released) throws Exception {
        List<TransparentWindow> windows = new ArrayList<>();
        HintMeshRenderer hintMeshRenderer = hintMeshRenderer(windows);
        HintMesh hintMesh = hintMesh(true);
        hintMeshRenderer.preWarmHintMesh(hintMesh, zoom, Set.of(screen));
        if (packed)
            waitForPackedImages(hintMeshRenderer);
        if (released) {
            TransparentWindow window = windows.getFirst();
            window.show();
            QCoreApplication.processEvents();
            WindowBackingStore.release(window);
            assertEquals(1, window.backingStore().size().width());
        }
        hintMeshRenderer.setHintMesh(hintMesh, zoom, false, Set.of(screen));
        assertFalse(hintMeshRenderer.buildPending());
        windowImage(windows.getFirst());
        // The window shows the grid now: it keeps its image.
        WindowBackingStore.release(windows.getFirst());
        QImage image = windowImage(windows.getFirst());
        hintMeshRenderer.hideHintMesh(true);
        hintMeshRenderer.flushCache();
        return image;
    }

    @Test
    void aPackedGridShowsThePixelsOfItsPixmaps() throws Exception {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        QImage pixmapsImage = windowImage(false, false);
        QImage packedImage = windowImage(true, false);
        assertNotEquals(0, pixmapsImage.pixel(80, 45));
        assertTrue(pixmapsImage.equals(packedImage));
    }

    private static HintMesh gridPart(HintMesh grid, Rectangle area) {
        return grid.builder().hints(grid.hints().stream()
                .filter(hint -> area.contains((int) hint.centerX(), (int) hint.centerY()))
                .toList()).build();
    }

    /** The image of the window at each frame of the transition between two parts of the grid. */
    private static List<QImage> transitionImages(Rectangle oldArea, Rectangle newArea,
                                                 boolean packed) throws Exception {
        List<TransparentWindow> windows = new ArrayList<>();
        HintMeshRenderer hintMeshRenderer = hintMeshRenderer(windows);
        HintMesh oldGrid = gridPart(hintMesh(true), oldArea);
        HintMesh newGrid = gridPart(hintMesh(true), newArea);
        for (HintMesh hintMesh : List.of(newGrid, oldGrid)) {
            hintMeshRenderer.setHintMesh(hintMesh, zoom, false, Set.of(screen));
            hintMeshRenderer.runPendingWork();
            windowImage(windows.getFirst());
        }
        if (packed) {
            waitForPackedImages(hintMeshRenderer);
            hintMeshRenderer.hideHintMesh(true);
            hintMeshRenderer.setHintMesh(oldGrid, zoom, false, Set.of(screen));
            windowImage(windows.getFirst());
        }
        List<QImage> images = new ArrayList<>();
        hintMeshRenderer.setHintMesh(newGrid, zoom, true, Set.of(screen));
        while (hintMeshRenderer.transitionAnimating()) {
            images.add(windowImage(windows.getFirst()));
            hintMeshRenderer.update(0.02);
        }
        images.add(windowImage(windows.getFirst()));
        hintMeshRenderer.hideHintMesh(true);
        hintMeshRenderer.flushCache();
        return images;
    }

    private static void assertPackedTransitionShowsThePixelsOfItsPixmaps(Rectangle oldArea,
                                                                         Rectangle newArea)
            throws Exception {
        List<QImage> pixmapImages = transitionImages(oldArea, newArea, false);
        List<QImage> packedImages = transitionImages(oldArea, newArea, true);
        assertTrue(pixmapImages.size() > 3);
        assertFalse(pixmapImages.get(1).equals(pixmapImages.get(2)));
        assertEquals(pixmapImages.size(), packedImages.size());
        for (int frame = 0; frame < pixmapImages.size(); frame++)
            assertTrue(pixmapImages.get(frame).equals(packedImages.get(frame)), "frame " + frame);
    }

    @Test
    void aPackedGridShrinksWithThePixelsOfItsPixmaps() throws Exception {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        assertPackedTransitionShowsThePixelsOfItsPixmaps(screen.rectangle(),
                new Rectangle(480, 270, 960, 540));
    }

    @Test
    void aPackedGridMovesWithThePixelsOfItsPixmaps() throws Exception {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        assertPackedTransitionShowsThePixelsOfItsPixmaps(new Rectangle(480, 270, 960, 540),
                new Rectangle(0, 0, 1280, 720));
    }

    @Test
    void aWindowWithAReleasedImageShowsTheSameGrid() throws Exception {
        assumeTrue(qtAvailable && Os.windows, "Qt natives are unavailable here");
        QImage image = windowImage(true, false);
        QImage releasedImage = windowImage(true, true);
        assertEquals(screen.rectangle().width(), releasedImage.width());
        assertTrue(image.equals(releasedImage));
    }

    @Test
    void aPreWarmedElementMeshKeepsNoImage() throws IOException {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        assertTrue(buildPendingAfterPreWarmedShow(false));
    }
}
