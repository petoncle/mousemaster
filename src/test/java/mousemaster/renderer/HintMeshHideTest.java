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
import mousemaster.keyboard.Key;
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
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** A grid with the default fade fades out when it hides with an animation, and is gone at once
 *  when it hides without one. A grid that shows during the fade-out of another one shows within its
 *  own fade. */
class HintMeshHideTest {

    private static final Screen screen = new Screen(new Rectangle(0, 0, 1920, 1080), 96, 1);
    private static final Zoom zoom = new Zoom(1, screen.rectangle().center(), screen.rectangle());

    private static boolean qtAvailable;
    private HintMeshRenderer hintMeshRenderer;

    @BeforeAll
    static void initializeQt() {
        MousemasterApplication.tempDirectory =
                System.getProperty("java.io.tmpdir") + "/mousemaster-hint-mesh-hide-test";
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
    void showAGrid() throws IOException {
        assumeTrue(qtAvailable, "Qt natives are unavailable here");
        hintMeshRenderer = new HintMeshRenderer(OffScreenWindow::new, null, () -> {
        });
        hintMeshRenderer.setHintMesh(grid(""), zoom, true, Set.of(screen));
        for (int frame = 0; frame < 10 || hintMeshRenderer.buildPending() ||
                                hintMeshRenderer.transitionAnimating(); frame++) {
            QGuiApplication.processEvents();
            hintMeshRenderer.update(Mousemaster.FRAME_INTERVAL);
            hintMeshRenderer.runPendingWork();
        }
    }

    @AfterEach
    void disposeTheWindows() {
        if (hintMeshRenderer == null)
            return;
        for (TransparentWindow window : hintMeshRenderer.windows())
            window.dispose();
    }

    private void runFrames(double seconds) {
        for (int frame = 0; frame < Math.round(seconds / Mousemaster.FRAME_INTERVAL); frame++) {
            QGuiApplication.processEvents();
            hintMeshRenderer.update(Mousemaster.FRAME_INTERVAL);
            hintMeshRenderer.runPendingWork();
        }
    }

    private static HintMesh grid(String properties) throws IOException {
        Configuration configuration = ConfigurationParser.parse(
                PropertiesReader.readPropertiesFile(new BufferedReader(new StringReader("""
                        idle-mode.to.hint-mode=+u
                        hint-mode.to.idle-mode=+esc
                        hint-mode.overlay.selection-keys=a b c d
                        """ + properties))),
                KeyboardLayout.keyboardLayoutByShortName.get("uk-qwerty"));
        List<Hint> hints = List.of("a", "b", "c", "d").stream().map(keyName -> {
            int index = "abcd".indexOf(keyName);
            Rectangle cell = new Rectangle(200 + index * 100, 200, 100, 60);
            return new Hint(cell.x() + 50, cell.y() + 30, 100, 60,
                    List.of(Key.ofName(keyName)), cell);
        }).toList();
        return new HintMesh.HintMeshBuilder()
                .visible(true)
                .hints(hints)
                .styleByFilter(configuration.modeMap().get("hint-mode").hintMesh()
                                            .styleByFilter())
                .build();
    }

    @Test
    void aHideWithAnAnimationFadesTheGridOut() {
        hintMeshRenderer.hideHintMesh(true);
        assertTrue(hintMeshRenderer.showing());
    }

    @Test
    void aHideWithoutAnAnimationRemovesTheGridAtOnce() {
        hintMeshRenderer.hideHintMesh(false);
        assertFalse(hintMeshRenderer.showing());
    }

    @Test
    void aGridThatShowsDuringAFadeOutShowsWithinItsOwnFade() throws IOException {
        hintMeshRenderer.setHintMesh(grid("hint-mode.overlay.fade-duration-millis=10000\n"), zoom,
                true, Set.of(screen));
        hintMeshRenderer.hideHintMesh(true);
        runFrames(2);
        // The default fade lasts 100 ms.
        hintMeshRenderer.setHintMesh(grid(""), zoom, true, Set.of(screen));
        runFrames(0.2);
        for (TransparentWindow window : hintMeshRenderer.windows())
            assertEquals(1, window.windowOpacity());
    }
}
