package mousemaster.platform.windows;

import mousemaster.screen.Point;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

@EnabledOnOs(OS.WINDOWS)
class WindowsMouseControllerTest {

    @Test
    void theCenterOfTheCursorIsTheSameAtEachCall() {
        WindowsMouseController mouse = new WindowsMouseController(mousePosition -> {});
        Point center = mouse.cursorVisualCenter();
        assumeFalse(center.equals(new Point(0, 0)), "No cursor, or a cursor around its hotspot");
        assertEquals(center, mouse.cursorVisualCenter());
        assertEquals(center, mouse.cursorVisualCenter());
    }

}
