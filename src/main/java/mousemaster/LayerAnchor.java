package mousemaster;

import java.util.List;
import java.util.Map;
import java.util.Set;

public record LayerAnchor(Rectangle mouseRectangle, Point cursorVisualCenter,
                          Screen activeScreen, Set<Screen> screens,
                          Map<IndicatorPosition, List<Point>> pointsByPosition,
                          Map<Area, Rectangle> rectangleByArea,
                          Map<Point, HintRectangles> hintRectanglesByPoint) {
}
