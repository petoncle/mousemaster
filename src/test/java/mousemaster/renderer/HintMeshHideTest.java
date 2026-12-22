package mousemaster.renderer;

import io.qt.core.Qt;
import io.qt.gui.QImage;
import io.qt.widgets.QApplication;
import mousemaster.Configuration;
import mousemaster.ConfigurationParser;
import mousemaster.Hint;
import mousemaster.HintMesh;
import mousemaster.Key;
import mousemaster.KeyboardLayout;
import mousemaster.Mousemaster;
import mousemaster.MousemasterApplication;
import mousemaster.PropertiesReader;
import mousemaster.QtManager;
import mousemaster.Rectangle;
import mousemaster.Screen;
import mousemaster.Zoom;
import mousemaster.qt.TransparentWindow;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** A grid with the default fade fades out when it hides with an animation, and is gone at once
 *  when it hides without one. */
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
        hintMeshRenderer = new HintMeshRenderer(() -> {
            TransparentWindow window = new TransparentWindow();
            window.setAttribute(Qt.WidgetAttribute.WA_DontShowOnScreen);
            return window;
        }, null, () -> {
        });
        hintMeshRenderer.setHintMesh(grid(), zoom, true, Set.of(screen));
        for (int frame = 0; frame < 10 || hintMeshRenderer.buildPending() ||
                                hintMeshRenderer.transitionAnimating(); frame++) {
            QApplication.processEvents();
            hintMeshRenderer.update(Mousemaster.FRAME_INTERVAL);
            hintMeshRenderer.runPendingWork();
        }
    }

    @AfterEach
    void disposeTheWindows() {
        if (hintMeshRenderer == null)
            return;
        for (TransparentWindow window : hintMeshRenderer.windows())
            window.disposeLater();
    }

    private static HintMesh grid() throws IOException {
        Configuration configuration = ConfigurationParser.parse(
                PropertiesReader.readPropertiesFile(new BufferedReader(new StringReader("""
                        idle-mode.to.hint-mode=+u
                        hint-mode.to.idle-mode=+esc
                        hint-mode.overlay.selection-keys=a b c d
                        """))),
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
}
