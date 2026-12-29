package mousemaster.indicator;

import java.util.Set;

public sealed interface IndicatorPosition {

    Set<IndicatorPosition> targetCellPositions = Set.of(
            PointIndicatorPosition.TARGET_CELL_TOP, PointIndicatorPosition.TARGET_CELL_BOTTOM,
            PointIndicatorPosition.TARGET_CELL_LEFT, PointIndicatorPosition.TARGET_CELL_RIGHT);

    Set<IndicatorPosition> activeWindowCornerPositions = Set.of(
            PointIndicatorPosition.ACTIVE_WINDOW_TOP_LEFT,
            PointIndicatorPosition.ACTIVE_WINDOW_TOP_RIGHT,
            PointIndicatorPosition.ACTIVE_WINDOW_BOTTOM_LEFT,
            PointIndicatorPosition.ACTIVE_WINDOW_BOTTOM_RIGHT);

    Set<IndicatorPosition> cornerPositions = Set.of(
            PointIndicatorPosition.ACTIVE_SCREEN_TOP_LEFT,
            PointIndicatorPosition.ACTIVE_SCREEN_TOP_RIGHT,
            PointIndicatorPosition.ACTIVE_SCREEN_BOTTOM_LEFT,
            PointIndicatorPosition.ACTIVE_SCREEN_BOTTOM_RIGHT,
            PointIndicatorPosition.ACTIVE_WINDOW_TOP_LEFT,
            PointIndicatorPosition.ACTIVE_WINDOW_TOP_RIGHT,
            PointIndicatorPosition.ACTIVE_WINDOW_BOTTOM_LEFT,
            PointIndicatorPosition.ACTIVE_WINDOW_BOTTOM_RIGHT);

    Set<IndicatorPosition> rightCornerPositions = Set.of(
            PointIndicatorPosition.ACTIVE_SCREEN_TOP_RIGHT,
            PointIndicatorPosition.ACTIVE_SCREEN_BOTTOM_RIGHT,
            PointIndicatorPosition.ACTIVE_WINDOW_TOP_RIGHT,
            PointIndicatorPosition.ACTIVE_WINDOW_BOTTOM_RIGHT);

    Set<IndicatorPosition> bottomCornerPositions = Set.of(
            PointIndicatorPosition.ACTIVE_SCREEN_BOTTOM_LEFT,
            PointIndicatorPosition.ACTIVE_SCREEN_BOTTOM_RIGHT,
            PointIndicatorPosition.ACTIVE_WINDOW_BOTTOM_LEFT,
            PointIndicatorPosition.ACTIVE_WINDOW_BOTTOM_RIGHT);

    enum PointIndicatorPosition implements IndicatorPosition {
        MOUSE,
        MOUSE_TOP_LEFT,
        MOUSE_TOP_RIGHT,
        MOUSE_BOTTOM_LEFT,
        MOUSE_BOTTOM_RIGHT,
        ACTIVE_SCREEN_CENTER,
        ACTIVE_SCREEN_TOP_LEFT,
        ACTIVE_SCREEN_TOP_RIGHT,
        ACTIVE_SCREEN_BOTTOM_LEFT,
        ACTIVE_SCREEN_BOTTOM_RIGHT,
        TARGET,
        TARGET_CELL_TOP,
        TARGET_CELL_BOTTOM,
        TARGET_CELL_LEFT,
        TARGET_CELL_RIGHT,
        LAST_SELECTED_HINT,
        ACTIVE_WINDOW_CENTER,
        ACTIVE_WINDOW_TOP_LEFT,
        ACTIVE_WINDOW_TOP_RIGHT,
        ACTIVE_WINDOW_BOTTOM_LEFT,
        ACTIVE_WINDOW_BOTTOM_RIGHT,
        LAST_OVERLAY_AREA_CENTER
    }

    /** The positions saved in the history, in the order they were saved. */
    record PositionHistoryIndicatorPosition(String positionHistoryName)
            implements IndicatorPosition {
    }

    static IndicatorPosition fromString(String value, Set<String> positionHistoryNames) {
        if (positionHistoryNames.contains(value))
            return new PositionHistoryIndicatorPosition(value);
        return switch (value) {
            case "mouse" -> PointIndicatorPosition.MOUSE;
            case "mouse-top-left" -> PointIndicatorPosition.MOUSE_TOP_LEFT;
            case "mouse-top-right" -> PointIndicatorPosition.MOUSE_TOP_RIGHT;
            case "mouse-bottom-left" -> PointIndicatorPosition.MOUSE_BOTTOM_LEFT;
            case "mouse-bottom-right" -> PointIndicatorPosition.MOUSE_BOTTOM_RIGHT;
            case "active-screen-center" -> PointIndicatorPosition.ACTIVE_SCREEN_CENTER;
            case "active-screen-top-left" -> PointIndicatorPosition.ACTIVE_SCREEN_TOP_LEFT;
            case "active-screen-top-right" -> PointIndicatorPosition.ACTIVE_SCREEN_TOP_RIGHT;
            case "active-screen-bottom-left" -> PointIndicatorPosition.ACTIVE_SCREEN_BOTTOM_LEFT;
            case "active-screen-bottom-right" -> PointIndicatorPosition.ACTIVE_SCREEN_BOTTOM_RIGHT;
            case "target" -> PointIndicatorPosition.TARGET;
            case "target-cell-top" -> PointIndicatorPosition.TARGET_CELL_TOP;
            case "target-cell-bottom" -> PointIndicatorPosition.TARGET_CELL_BOTTOM;
            case "target-cell-left" -> PointIndicatorPosition.TARGET_CELL_LEFT;
            case "target-cell-right" -> PointIndicatorPosition.TARGET_CELL_RIGHT;
            case "last-selected-hint" -> PointIndicatorPosition.LAST_SELECTED_HINT;
            case "active-window-center" -> PointIndicatorPosition.ACTIVE_WINDOW_CENTER;
            case "active-window-top-left" -> PointIndicatorPosition.ACTIVE_WINDOW_TOP_LEFT;
            case "active-window-top-right" -> PointIndicatorPosition.ACTIVE_WINDOW_TOP_RIGHT;
            case "active-window-bottom-left" -> PointIndicatorPosition.ACTIVE_WINDOW_BOTTOM_LEFT;
            case "active-window-bottom-right" -> PointIndicatorPosition.ACTIVE_WINDOW_BOTTOM_RIGHT;
            case "last-overlay-area-center" -> PointIndicatorPosition.LAST_OVERLAY_AREA_CENTER;
            case "center" -> throw new IllegalArgumentException(
                    "Invalid indicator position: center has been renamed mouse");
            case "top-left", "top-right", "bottom-left", "bottom-right" ->
                    throw new IllegalArgumentException(
                            "Invalid indicator position: " + value + " has been renamed mouse-" +
                            value);
            default -> throw new IllegalArgumentException(
                    "Invalid indicator position: " + value +
                    ", must be 'mouse', 'mouse-top-left', 'mouse-top-right', 'mouse-bottom-left', 'mouse-bottom-right', 'active-screen-center', 'active-screen-top-left', 'active-screen-top-right', 'active-screen-bottom-left', 'active-screen-bottom-right', 'target', 'target-cell-top', 'target-cell-bottom', 'target-cell-left', 'target-cell-right', 'last-selected-hint', 'active-window-center', 'active-window-top-left', 'active-window-top-right', 'active-window-bottom-left', 'active-window-bottom-right', 'last-overlay-area-center' or a position history");
        };
    }
}
