package mousemaster.zoom;

import mousemaster.animation.Transition;
import mousemaster.screen.AreaCenter;
import mousemaster.screen.Rectangle;

public record ZoomConfiguration(double percent, ZoomAreaSize areaSize, AreaCenter center,
                                Transition transition) {

    /** The effective zoom, given the last selected hint cell (null if none). PERCENT uses percent;
     *  LAST_SELECTED_HINT_CELL fits the cell scaled by width/heightPercent into the screen. */
    public double percent(Rectangle cell, Rectangle screenRectangle) {
        if (areaSize.source() != ZoomAreaSizeSource.LAST_SELECTED_HINT_CELL || cell == null)
            return percent;
        return Math.clamp(Math.min(
                screenRectangle.width() / (cell.width() * areaSize.widthPercent()),
                screenRectangle.height() / (cell.height() * areaSize.heightPercent())), 1, 100);
    }

    public static class ZoomConfigurationBuilder {
        private Double percent;
        private ZoomAreaSizeSource areaSizeSource;
        private Double areaWidthPercent;
        private Double areaHeightPercent;
        private AreaCenter center;
        private final Transition.TransitionBuilder transition = new Transition.TransitionBuilder();

        public ZoomConfigurationBuilder percent(Double percent) {
            this.percent = percent;
            return this;
        }

        public ZoomConfigurationBuilder areaSizeSource(ZoomAreaSizeSource areaSizeSource) {
            this.areaSizeSource = areaSizeSource;
            return this;
        }

        public ZoomConfigurationBuilder areaWidthPercent(Double areaWidthPercent) {
            this.areaWidthPercent = areaWidthPercent;
            return this;
        }

        public ZoomConfigurationBuilder areaHeightPercent(Double areaHeightPercent) {
            this.areaHeightPercent = areaHeightPercent;
            return this;
        }

        public ZoomConfigurationBuilder center(AreaCenter center) {
            this.center = center;
            return this;
        }

        public Double percent() {
            return percent;
        }

        public ZoomAreaSizeSource areaSizeSource() {
            return areaSizeSource;
        }

        public Double areaWidthPercent() {
            return areaWidthPercent;
        }

        public Double areaHeightPercent() {
            return areaHeightPercent;
        }

        public AreaCenter center() {
            return center;
        }

        public Transition.TransitionBuilder transition() {
            return transition;
        }

        public ZoomConfiguration build() {
            return new ZoomConfiguration(percent,
                    new ZoomAreaSize(areaSizeSource, areaWidthPercent, areaHeightPercent),
                    center, transition.build());
        }

    }
}
