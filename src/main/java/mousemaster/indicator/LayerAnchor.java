package mousemaster.indicator;

import mousemaster.hint.HintRectangles;
import mousemaster.screen.Area;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;
import mousemaster.screen.Screen;

import java.util.List;
import java.util.Map;
import java.util.Set;

public record LayerAnchor(Rectangle mouseRectangle, Point cursorVisualCenter,
                          Screen activeScreen, Set<Screen> screens,
                          Map<IndicatorPosition, List<Point>> pointsByPosition,
                          Map<Area, List<Rectangle>> rectanglesByArea,
                          Map<Point, HintRectangles> hintRectanglesByPoint) {
}
