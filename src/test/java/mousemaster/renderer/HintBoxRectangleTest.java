package mousemaster.renderer;

import io.qt.core.Qt;
import io.qt.gui.QImage;
import io.qt.gui.QPainter;
import io.qt.gui.QPixmap;
import io.qt.widgets.QApplication;
import mousemaster.Configuration;
import mousemaster.ConfigurationParser;
import mousemaster.Hint;
import mousemaster.HintMesh;
import mousemaster.Key;
import mousemaster.KeyboardLayout;
import mousemaster.Mousemaster;
import mousemaster.MousemasterApplication;
import mousemaster.Point;
import mousemaster.PropertiesReader;
import mousemaster.QtManager;
import mousemaster.Rectangle;
import mousemaster.Screen;
import mousemaster.Zoom;
import mousemaster.qt.TransparentWindow;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class HintBoxRectangleTest {

    private static final Screen screen = new Screen(new Rectangle(0, 0, 1920, 1080), 96, 1);
    private static final Zoom zoom = new Zoom(1, screen.rectangle().center(), screen.rectangle());

    private static boolean qtAvailable;

    @BeforeAll
    static void initializeQt() {
        MousemasterApplication.tempDirectory =
                System.getProperty("java.io.tmpdir") + "/mousemaster-hint-box-rectangle-test";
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

    private static HintMesh hintMesh(boolean grid) throws IOException {
        Configuration configuration = ConfigurationParser.parse(
                PropertiesReader.readPropertiesFile(new BufferedReader(new StringReader("""
                        idle-mode.to.hint-mode=+u
                        hint-mode.to.idle-mode=+esc
                        hint-mode.overlay.selection-keys=a b c d
                        """))),
                KeyboardLayout.keyboardLayoutByShortName.get("uk-qwerty"));
        List<Hint> hints = List.of("a", "b", "c", "d").stream().map(keyName -> {
            int index = "abcd".indexOf(keyName);
            Rectangle cell = new Rectangle(200 + index * 100, grid ? 200 : 400, 100, 60);
            return new Hint(cell.x() + 50, cell.y() + 30, grid ? 100 : -1, grid ? 60 : -1,
                    List.of(Key.ofName(keyName)), cell);
        }).toList();
        return new HintMesh.HintMeshBuilder()
                .visible(true)
                .hints(hints)
                .styleByFilter(configuration.modeMap().get("hint-mode").hintMesh()
                                            .styleByFilter())
                .build();
    }

    private static void show(HintMeshRenderer hintMeshRenderer, HintMesh hintMesh) {
        hintMeshRenderer.setHintMesh(hintMesh, zoom, false, Set.of(screen));
        for (int frame = 0; frame < 10 || hintMeshRenderer.buildPending(); frame++) {
            QApplication.processEvents();
            hintMeshRenderer.update(Mousemaster.FRAME_INTERVAL);
            hintMeshRenderer.runPendingWork();
        }
    }

    /** Another mesh is shown in between. */
    @Test
    void aGridShownFromItsCachedImageKeepsItsBoxes() throws IOException {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        HintMeshRenderer hintMeshRenderer = hintMeshRenderer();
        HintMesh grid = hintMesh(true);
        show(hintMeshRenderer, grid);
        assertNotNull(hintMeshRenderer.hintBoxRectangle(grid.hints().getFirst()));
        show(hintMeshRenderer, hintMesh(false));
        show(hintMeshRenderer, grid);
        assertNotNull(hintMeshRenderer.hintBoxRectangle(grid.hints().getFirst()));
        dispose(hintMeshRenderer);
    }

    @Test
    void aHintWithoutALabelHasABoxOnlyInAGrid() throws IOException {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        HintMeshRenderer hintMeshRenderer = hintMeshRenderer();
        HintMesh labeledHintMesh = hintMesh(false);
        Hint unlabeledHint = new Hint(700, 430, -1, -1, List.of(),
                new Rectangle(650, 400, 100, 60));
        HintMesh hintMesh = labeledHintMesh.builder()
                .hints(List.of(labeledHintMesh.hints().getFirst(), unlabeledHint))
                .build();
        show(hintMeshRenderer, hintMesh);
        assertNotNull(hintMeshRenderer.hintBoxRectangle(hintMesh.hints().getFirst()));
        assertNull(hintMeshRenderer.hintBoxRectangle(unlabeledHint));
        Hint unlabeledGridHint = new Hint(250, 230, 100, 60, List.of(),
                new Rectangle(200, 200, 100, 60));
        HintMesh gridHintMesh = hintMesh(true).builder().hints(List.of(unlabeledGridHint)).build();
        show(hintMeshRenderer, gridHintMesh);
        assertNotNull(hintMeshRenderer.hintBoxRectangle(unlabeledGridHint));
        dispose(hintMeshRenderer);
    }

    /** The box would be blue, on the red element box. */
    @Test
    void aHintWithoutALabelKeepsItsElementBox() throws IOException {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        Configuration configuration = ConfigurationParser.parse(
                PropertiesReader.readPropertiesFile(new BufferedReader(new StringReader("""
                        idle-mode.to.hint-mode=+u
                        hint-mode.to.idle-mode=+esc
                        hint-mode.overlay.selection-keys=a b
                        hint-mode.overlay.box-color=#0000FF
                        hint-mode.overlay.box-opacity=1
                        hint-mode.overlay.box-border-opacity=0
                        hint-mode.overlay.box-horizontal-padding=4
                        hint-mode.overlay.ui-element-box-color=#FF0000
                        hint-mode.overlay.ui-element-box-opacity=1
                        """))),
                KeyboardLayout.keyboardLayoutByShortName.get("us-qwerty"));
        HintMeshRenderer hintMeshRenderer = hintMeshRenderer();
        show(hintMeshRenderer, new HintMesh.HintMeshBuilder()
                .visible(true)
                .hints(List.of(new Hint(300, 220, -1, -1, List.of(),
                        new Rectangle(200, 200, 200, 40))))
                .backgroundArea(screen.rectangle())
                .styleByFilter(configuration.modeMap().get("hint-mode").hintMesh()
                                            .styleByFilter())
                .build());
        assertEquals(0xFFFF0000, color(hintMeshRenderer, new Point(300, 220)));
        dispose(hintMeshRenderer);
    }

    private static int color(HintMeshRenderer hintMeshRenderer, Point point) {
        QImage image = new QImage(screen.rectangle().width(), screen.rectangle().height(),
                QImage.Format.Format_ARGB32_Premultiplied);
        image.fill(0);
        QPainter painter = new QPainter(image);
        for (TransparentWindow window : hintMeshRenderer.windows()) {
            if (!window.isVisible())
                continue;
            QPixmap pixmap = window.grab();
            painter.drawPixmap(window.xInPixels(), window.yInPixels(), pixmap);
            pixmap.dispose();
        }
        painter.end();
        int color = image.pixel((int) point.x(), (int) point.y());
        painter.dispose();
        image.dispose();
        return color;
    }

    private static HintMeshRenderer hintMeshRenderer() {
        return new HintMeshRenderer(() -> {
            TransparentWindow window = new TransparentWindow();
            window.setAttribute(Qt.WidgetAttribute.WA_DontShowOnScreen);
            return window;
        }, null, () -> {
        });
    }

    private static void dispose(HintMeshRenderer hintMeshRenderer) {
        hintMeshRenderer.hideHintMesh(true);
        for (TransparentWindow window : hintMeshRenderer.windows())
            window.disposeLater();
    }

    /** A saved position is a hint without a cell. */
    @Test
    void theBoxOfAHintWithoutACellIsAtItsCenter() throws IOException {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        HintMeshRenderer hintMeshRenderer = hintMeshRenderer();
        Hint hint = new Hint(600, 700, -1, -1, List.of(Key.ofName("a")), null);
        show(hintMeshRenderer, hintMesh(false).builder().hints(List.of(hint)).build());
        Point boxCenter = hintMeshRenderer.hintBoxRectangle(hint).center();
        assertEquals(600, boxCenter.x(), 1);
        assertEquals(700, boxCenter.y(), 1);
        dispose(hintMeshRenderer);
    }

    @Test
    void theBoxOfAHintIsAtItsBoxCenter() throws IOException {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        HintMeshRenderer hintMeshRenderer = hintMeshRenderer();
        HintMesh hintMesh = hintMesh(false).builder()
                .boxCenterByCell(Map.of(new Rectangle(200, 400, 100, 60), new Point(600, 700)))
                .build();
        show(hintMeshRenderer, hintMesh);
        Point boxCenter = hintMeshRenderer.hintBoxRectangle(hintMesh.hints().getFirst()).center();
        assertEquals(600, boxCenter.x(), 1);
        assertEquals(700, boxCenter.y(), 1);
        dispose(hintMeshRenderer);
    }
}
