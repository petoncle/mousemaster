package mousemaster.platform.linux;

import mousemaster.screen.Rectangle;

import java.util.ArrayList;
import java.util.List;

final class LinuxCompositorWindowReader {

    private final LinuxWindowSystem windowSystem;
    private List<List<?>> windowValueLists = List.of();
    private List<?> activeWindowValues;

    LinuxCompositorWindowReader(LinuxWindowSystem windowSystem) {
        this.windowSystem = windowSystem;
    }

    /** The last window is on top. */
    void read(List<List<?>> windowValueLists) {
        this.windowValueLists = windowValueLists;
        activeWindowValues = null;
        for (List<?> windowValues : windowValueLists)
            if (active(windowValues))
                activeWindowValues = windowValues;
    }

    private static boolean active(List<?> windowValues) {
        return (Boolean) windowValues.get(3);
    }

    private static int processId(List<?> windowValues) {
        return ((Number) windowValues.get(1)).intValue();
    }

    private Rectangle pixelRectangle(List<?> windowValues, int start) {
        return windowSystem.pixelRectangle(((Number) windowValues.get(start)).doubleValue(),
                ((Number) windowValues.get(start + 1)).doubleValue(),
                ((Number) windowValues.get(start + 2)).doubleValue(),
                ((Number) windowValues.get(start + 3)).doubleValue());
    }

    List<LinuxAppWindow> windows() {
        List<LinuxAppWindow> windows = new ArrayList<>();
        for (List<?> windowValues : windowValueLists.reversed())
            if (processId(windowValues) != ProcessHandle.current().pid())
                windows.add(new LinuxAppWindow(processId(windowValues),
                        (String) windowValues.get(2), active(windowValues),
                        pixelRectangle(windowValues, 4), pixelRectangle(windowValues, 8),
                        pixelRectangle(windowValues, 12)));
        return windows;
    }

    LinuxActiveWindow activeWindow() {
        return activeWindowValues == null ? null :
                new LinuxActiveWindow(activeWindowValues.getFirst().hashCode(),
                        processId(activeWindowValues), null);
    }

    Rectangle activeWindowRectangle() {
        return activeWindowValues == null ? null : pixelRectangle(activeWindowValues, 4);
    }

}
