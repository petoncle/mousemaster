package mousemaster.platform.windows;

import mousemaster.MousemasterApplication;
import mousemaster.qt.QtManager;
import mousemaster.screen.Rectangle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WindowsLayeredWindowTest {

    private static final Rectangle SCREEN_RECTANGLE = new Rectangle(0, 0, 3840, 2160);
    private static final Rectangle NEW_WINDOW_RECTANGLE = new Rectangle(0, 0, 1, 1);

    @Test
    void theWindowGrowsByAQuarterOfEachSideOfItsImages() {
        assertEquals(new Rectangle(900, 950, 600, 300),
                WindowsLayeredWindow.grownRectangle(NEW_WINDOW_RECTANGLE,
                        new Rectangle(1000, 1000, 400, 200), List.of(SCREEN_RECTANGLE)));
    }

    @Test
    void aWideWindowKeepsItsRectangleWhileItsImagesGrowALittle() {
        Rectangle windowRectangle = WindowsLayeredWindow.grownRectangle(NEW_WINDOW_RECTANGLE,
                new Rectangle(0, 2000, 3840, 160), List.of(SCREEN_RECTANGLE));
        assertEquals(windowRectangle, WindowsLayeredWindow.grownRectangle(windowRectangle,
                new Rectangle(0, 1990, 3840, 170), List.of(SCREEN_RECTANGLE)));
    }

    @Test
    void theWindowShrinksWhenItsImagesFillLessThanAQuarterOfIt() {
        assertEquals(new Rectangle(75, 75, 150, 150),
                WindowsLayeredWindow.grownRectangle(new Rectangle(0, 0, 1000, 1000),
                        new Rectangle(100, 100, 100, 100), List.of(SCREEN_RECTANGLE)));
    }

    @Test
    void theWindowStaysInsideTheScreens() {
        assertEquals(new Rectangle(0, 0, 250, 250),
                WindowsLayeredWindow.grownRectangle(NEW_WINDOW_RECTANGLE,
                        new Rectangle(0, 0, 200, 200), List.of(SCREEN_RECTANGLE)));
    }

    @Test
    void theWindowLeavesARowOfAScreenItsImagesDoNotCover() {
        assertEquals(new Rectangle(0, 1, 3840, 2159),
                WindowsLayeredWindow.grownRectangle(NEW_WINDOW_RECTANGLE,
                        new Rectangle(0, 100, 3840, 2060), List.of(SCREEN_RECTANGLE)));
    }

    @Test
    void theWindowLeavesARowOfAScreenItsImagesNoLongerCover() {
        assertEquals(new Rectangle(0, 1, 3840, 2159),
                WindowsLayeredWindow.grownRectangle(SCREEN_RECTANGLE,
                        new Rectangle(0, 100, 3840, 2060), List.of(SCREEN_RECTANGLE)));
    }

    @Test
    void theWindowCoversAScreenItsImagesCover() {
        assertEquals(SCREEN_RECTANGLE, WindowsLayeredWindow.grownRectangle(NEW_WINDOW_RECTANGLE,
                SCREEN_RECTANGLE, List.of(SCREEN_RECTANGLE)));
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void theFirstDrawAfterAClearErasesWhatTheWindowHeld() {
        MousemasterApplication.tempDirectory =
                System.getProperty("java.io.tmpdir") + "/mousemaster-layered-window-test";
        try {
            QtManager.initialize();
        } catch (Throwable alreadyInitializedByAnotherTest) {
        }
        WindowsLayeredWindow window = new WindowsLayeredWindow(false);
        Rectangle rectangle = new Rectangle(0, 0, 1000, 1000);
        Rectangle first = new Rectangle(100, 100, 50, 50);
        window.draw(rectangle, first, (painter, area) -> {
        });
        window.clear();
        Rectangle second = new Rectangle(600, 600, 50, 50);
        assertTrue(paintedArea(window, rectangle, second).contains(first));
        window.clear();
        Rectangle paintedArea = paintedArea(window, rectangle, new Rectangle(600, 700, 50, 50));
        assertTrue(paintedArea.contains(second));
        assertTrue(paintedArea.intersection(first).isEmpty());
    }

    /** The window is never shown: its image goes to Windows with an alpha of 0. */
    @Test
    @EnabledOnOs(OS.WINDOWS)
    void aWindowDrawsAgainAfterItsImageIsReleased() {
        MousemasterApplication.tempDirectory =
                System.getProperty("java.io.tmpdir") + "/mousemaster-layered-window-test";
        try {
            QtManager.initialize();
        } catch (Throwable alreadyInitializedByAnotherTest) {
        }
        WindowsLayeredWindow window = new WindowsLayeredWindow(false);
        Rectangle rectangle = new Rectangle(0, 0, 1000, 1000);
        Rectangle first = new Rectangle(100, 100, 50, 50);
        paintedArea(window, rectangle, first);
        window.clear();
        window.preload();
        assertFalse(window.changed());
        window.releaseImage();
        assertTrue(paintedArea(window, rectangle, new Rectangle(600, 600, 50, 50)).contains(first));
    }

    private static Rectangle paintedArea(WindowsLayeredWindow window, Rectangle rectangle,
                                         Rectangle dirty) {
        List<Rectangle> areas = Collections.synchronizedList(new ArrayList<>());
        window.draw(rectangle, dirty, (painter, area) -> areas.add(area));
        return Rectangle.union(areas);
    }

}
