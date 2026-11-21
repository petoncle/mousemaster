package mousemaster;

import mousemaster.MovementConfiguration.MovementConfigurationBuilder;

public record HotspotConfiguration(double cellXPercent, double cellYPercent,
                                     int cellCharacterOffset,
                                     MovementConfiguration movement) {

    public static class HotspotConfigurationBuilder {

        private Double cellXPercent;
        private Double cellYPercent;
        private Integer cellCharacterOffset;
        private final MovementConfigurationBuilder movement = new MovementConfigurationBuilder();

        public HotspotConfigurationBuilder cellXPercent(Double cellXPercent) {
            this.cellXPercent = cellXPercent;
            return this;
        }

        public HotspotConfigurationBuilder cellYPercent(Double cellYPercent) {
            this.cellYPercent = cellYPercent;
            return this;
        }

        public HotspotConfigurationBuilder cellCharacterOffset(Integer cellCharacterOffset) {
            this.cellCharacterOffset = cellCharacterOffset;
            return this;
        }

        public Double cellXPercent() {
            return cellXPercent;
        }

        public Double cellYPercent() {
            return cellYPercent;
        }

        public Integer cellCharacterOffset() {
            return cellCharacterOffset;
        }

        public MovementConfigurationBuilder movement() {
            return movement;
        }

        public HotspotConfiguration build() {
            return new HotspotConfiguration(cellXPercent, cellYPercent, cellCharacterOffset,
                    movement.build());
        }
    }

}
