package mousemaster.platform.linux;

import mousemaster.platform.UiAutomation;
import mousemaster.platform.linux.LinuxAccessibility.AccessibleWindow;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;
import mousemaster.screen.ScreenManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

final class LinuxUiAutomation implements UiAutomation {

    private static final Logger logger = LoggerFactory.getLogger(LinuxUiAutomation.class);

    private static final Duration maxSearchDuration = Duration.ofSeconds(2);

    private record WindowCandidate(AccessibleWindow accessibleWindow, Rectangle windowRectangle,
                                   double scale) {

        double sizeDifference() {
            Rectangle appRectangle = accessibleWindow.rectangle();
            return Math.abs(appRectangle.width() * scale - windowRectangle.width()) +
                   Math.abs(appRectangle.height() * scale - windowRectangle.height());
        }

    }

    private final LinuxDesktop desktop;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "ui-automation");
        thread.setDaemon(true);
        return thread;
    });
    private LinuxAccessibility accessibility;

    LinuxUiAutomation(LinuxDesktop desktop) {
        this.desktop = desktop;
    }

    void enable() {
        if (accessibility != null)
            return;
        try {
            accessibility = new LinuxAccessibility();
        }
        catch (RuntimeException e) {
            logger.warn("No UI elements: the accessibility service at-spi2-core is missing", e);
        }
    }

    void close() {
        if (accessibility != null)
            accessibility.close();
    }

    @Override
    public Future<List<UiElement>> startFindActiveWindowUiElements() {
        List<LinuxAppWindow> activeWindows =
                desktop.windows().stream().filter(LinuxAppWindow::active).toList();
        return activeWindows.isEmpty() ? CompletableFuture.completedFuture(List.of()) :
                startFindUiElements(activeWindows, activeWindows.getFirst().frameRectangle());
    }

    @Override
    public Future<List<UiElement>> startFindUiElementsInArea(Rectangle area) {
        return startFindUiElements(desktop.windows(), area);
    }

    private Future<List<UiElement>> startFindUiElements(List<LinuxAppWindow> windows,
                                                        Rectangle area) {
        if (accessibility == null)
            return CompletableFuture.completedFuture(List.of());
        Map<Screen, List<Double>> appScalesByScreen =
                desktop.windowSystem().appScalesByScreen();
        Set<Screen> screens = appScalesByScreen.keySet();
        return CompletableFuture.supplyAsync(() -> {
            Instant endTime = Instant.now().plus(maxSearchDuration);
            List<UiElement> elements = new ArrayList<>();
            List<Rectangle> coveringRectangles = new ArrayList<>();
            Map<Integer, List<AccessibleWindow>> accessibleWindowsByProcessId = new HashMap<>();
            for (LinuxAppWindow window : windows) {
                Rectangle windowArea = window.frameRectangle().intersection(area);
                if (windowArea.isEmpty())
                    continue;
                List<AccessibleWindow> accessibleWindows =
                        accessibleWindowsByProcessId.computeIfAbsent(window.processId(),
                                processId -> accessibility.windows(processId, endTime));
                List<Rectangle> elementRectangles = List.of();
                if (!accessibleWindows.isEmpty()) {
                    Point center = window.contentRectangle().center();
                    WindowCandidate candidate = bestCandidate(window, accessibleWindows,
                            appScalesByScreen.get(ScreenManager.nearestScreenContaining(screens,
                                    center.x(), center.y())));
                    accessibleWindows.remove(candidate.accessibleWindow);
                    elementRectangles = elementRectangles(candidate, endTime);
                }
                for (Rectangle elementRectangle : elementRectangles) {
                    Rectangle rectangle = elementRectangle.intersection(windowArea);
                    if (rectangle.isEmpty() || coveringRectangles.stream().anyMatch(
                            coveringRectangle -> coveringRectangle.contains(rectangle)))
                        continue;
                    UiElement element = new UiElement(rectangle);
                    if (!UiAutomation.isTooCloseToExistingUiElements(elements,
                            element.centerX(), element.centerY(),
                            ScreenManager.nearestScreenContaining(screens, element.centerX(),
                                    element.centerY()).scale()))
                        elements.add(element);
                }
                coveringRectangles.add(window.frameRectangle());
            }
            return elements;
        }, executor);
    }

    /**
     * The rectangle of some apps includes the title bar or the shadow, and each app has its own
     * unit.
     */
    private static WindowCandidate bestCandidate(LinuxAppWindow window,
                                                 List<AccessibleWindow> accessibleWindows,
                                                 List<Double> appScales) {
        List<WindowCandidate> candidates = new ArrayList<>();
        for (AccessibleWindow accessibleWindow : accessibleWindows)
            for (Rectangle windowRectangle : List.of(window.contentRectangle(),
                    window.frameRectangle(), window.rectangleWithShadow()))
                for (double appScale : appScales)
                    candidates.add(
                            new WindowCandidate(accessibleWindow, windowRectangle, appScale));
        return Collections.min(candidates, Comparator.comparing((WindowCandidate candidate) ->
                !window.title().equals(candidate.accessibleWindow.title()))
                .thenComparingDouble(WindowCandidate::sizeDifference));
    }

    private List<Rectangle> elementRectangles(WindowCandidate candidate, Instant endTime) {
        double scale = candidate.scale;
        Point center = candidate.windowRectangle.center();
        Point appCenter = candidate.accessibleWindow.rectangle().center();
        return accessibility.elementRectangles(candidate.accessibleWindow, endTime).stream()
                            .map(rectangle -> Rectangle.covering(
                                    center.x() + (rectangle.x() - appCenter.x()) * scale,
                                    center.y() + (rectangle.y() - appCenter.y()) * scale,
                                    rectangle.width() * scale, rectangle.height() * scale))
                            .toList();
    }

}
