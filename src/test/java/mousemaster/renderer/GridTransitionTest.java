package mousemaster.renderer;

import io.qt.gui.QGuiApplication;
import io.qt.gui.QImage;
import mousemaster.Mousemaster;
import mousemaster.MousemasterApplication;
import mousemaster.configuration.Configuration;
import mousemaster.configuration.ConfigurationParser;
import mousemaster.configuration.PropertiesReader;
import mousemaster.hint.Hint;
import mousemaster.hint.HintMesh;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.qt.QtManager;
import mousemaster.qt.TransparentWindow;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;
import mousemaster.zoom.Zoom;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class GridTransitionTest {

    private static final Screen screen = new Screen(new Rectangle(0, 0, 1920, 1080), 96, 1);
    private static final Zoom zoom = new Zoom(1, screen.rectangle().center(), screen.rectangle());

    private static boolean qtAvailable;
    private HintMeshRenderer hintMeshRenderer;

    @BeforeAll
    static void initializeQt() {
        MousemasterApplication.tempDirectory =
                System.getProperty("java.io.tmpdir") + "/mousemaster-grid-transition-test";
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

    @BeforeEach
    void createTheRenderer() {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        hintMeshRenderer = new HintMeshRenderer(OffScreenWindow::new, null, () -> {
        });
    }

    @AfterEach
    void disposeTheWindows() {
        if (hintMeshRenderer == null)
            return;
        for (TransparentWindow window : hintMeshRenderer.windows())
            window.dispose();
    }

    private static HintMesh grid(double top, double cellHeight) throws IOException {
        Configuration configuration = ConfigurationParser.parse(
                PropertiesReader.readPropertiesFile(new BufferedReader(new StringReader("""
                        idle-mode.to.grid-mode=+g
                        grid-mode.to.idle-mode=+esc
                        grid-mode.overlay.grid-max-row-count=2
                        grid-mode.overlay.grid-max-column-count=2
                        grid-mode.overlay.box-opacity=0.1
                        grid-mode.overlay.box-border-thickness=1
                        grid-mode.overlay.box-border-opacity=1
                        grid-mode.overlay.background-opacity=0.1
                        """))),
                KeyboardLayout.keyboardLayoutByShortName.get("us-qwerty"));
        List<Hint> hints = new ArrayList<>();
        for (int row = 0; row < 2; row++)
            for (int column = 0; column < 2; column++)
                hints.add(new Hint(450 + column * 100, top + (row + 0.5) * cellHeight, 100,
                        cellHeight, List.of(), null));
        return new HintMesh.HintMeshBuilder()
                .visible(true)
                .hints(hints)
                .styleByFilter(configuration.modeMap().get("grid-mode").hintMesh()
                                            .styleByFilter())
                .build();
    }

    @Test
    void aGridWithHalfPixelCellsMovesWithItsBorder() throws IOException {
        assertBoxesMoveWithTheirBorder(grid(600, 33.75), grid(667.5, 33.75));
    }

    @Test
    void aGridMovedTwiceMovesWithItsBorder() throws IOException {
        assertBoxesMoveWithTheirBorder(grid(600, 100), grid(400, 100), grid(200, 100));
    }

    @Test
    void aGridShrunkDuringItsMoveMovesWithItsBorder() throws IOException {
        assertBoxesMoveWithTheirBorder(grid(600, 100), grid(400, 100), grid(400, 50));
    }

    @Test
    void aBackgroundOfTheSizeOfTheScreenStays() throws IOException {
        showUntilTheTransitionEnds(gridWithBackground(600, screen.rectangle()));
        hintMeshRenderer.setHintMesh(gridWithBackground(400, screen.rectangle()), zoom, true,
                Set.of(screen));
        while (hintMeshRenderer.transitionAnimating()) {
            hintMeshRenderer.update(Mousemaster.FRAME_INTERVAL);
            assertEquals(screen.rectangle().height(), paintedRows(1, 255).size());
        }
    }

    @Test
    void aBackgroundOfTheSizeOfTheGridMovesWithIt() throws IOException {
        showUntilTheTransitionEnds(gridWithBackground(600, new Rectangle(390, 590, 220, 220)));
        hintMeshRenderer.setHintMesh(gridWithBackground(400, new Rectangle(390, 390, 220, 220)),
                zoom, true, Set.of(screen));
        while (hintMeshRenderer.transitionAnimating()) {
            hintMeshRenderer.update(Mousemaster.FRAME_INTERVAL);
            List<Integer> borderRows = paintedRows(255, 255);
            List<Integer> backgroundRows = paintedRows(1, 254);
            assertEquals(borderRows.getFirst() - 10, backgroundRows.getFirst());
            assertEquals(borderRows.getLast() + 10, backgroundRows.getLast());
        }
    }

    private static HintMesh gridWithBackground(double top, Rectangle backgroundArea)
            throws IOException {
        return new HintMesh.HintMeshBuilder(grid(top, 100)).backgroundArea(backgroundArea)
                                                            .build();
    }

    private void showUntilTheTransitionEnds(HintMesh grid) {
        hintMeshRenderer.setHintMesh(grid, zoom, true, Set.of(screen));
        while (hintMeshRenderer.transitionAnimating())
            hintMeshRenderer.update(Mousemaster.FRAME_INTERVAL);
    }

    private void assertBoxesMoveWithTheirBorder(HintMesh grid, HintMesh... newGrids) {
        showUntilTheTransitionEnds(grid);
        for (HintMesh newGrid : newGrids) {
            int oldBorderTop = paintedRows(255, 255).getFirst();
            hintMeshRenderer.setHintMesh(newGrid, zoom, true, Set.of(screen));
            assertEquals(oldBorderTop, paintedRows(255, 255).getFirst());
            for (int frame = 0; frame < 3; frame++)
                assertBoxesInsideTheirBorderAfterAFrame();
        }
        while (hintMeshRenderer.transitionAnimating())
            assertBoxesInsideTheirBorderAfterAFrame();
        Hint firstHint = newGrids[newGrids.length - 1].hints().getFirst();
        assertEquals(Math.round(firstHint.centerY() - firstHint.cellHeight() / 2),
                (int) paintedRows(255, 255).getFirst());
    }

    private void assertBoxesInsideTheirBorderAfterAFrame() {
        hintMeshRenderer.update(Mousemaster.FRAME_INTERVAL);
        List<Integer> borderRows = paintedRows(255, 255);
        List<Integer> boxRows = paintedRows(1, 254);
        assertEquals(borderRows.getFirst() + 1, boxRows.getFirst());
        assertEquals(borderRows.getLast() - 1, boxRows.getLast());
    }

    private List<Integer> paintedRows(int minAlpha, int maxAlpha) {
        QGuiApplication.processEvents();
        QImage image = ((OffScreenWindow) hintMeshRenderer.windows().iterator().next())
                .paintedImage();
        return IntStream.range(0, image.height()).filter(y -> {
            int alpha = image.pixel(440, y) >>> 24;
            return alpha >= minAlpha && alpha <= maxAlpha;
        }).boxed().toList();
    }

}
