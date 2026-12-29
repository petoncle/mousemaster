package mousemaster.mouse;

import mousemaster.mouse.VelocityConfiguration.VelocityConfigurationBuilder;

public record MovementConfiguration(VelocityConfiguration velocity,
                                    boolean smoothJumpEnabled, double smoothJumpVelocity,
                                    double nudgeDistance, NudgeUnit nudgeUnit,
                                    boolean nudgeScrollsAtLastCell,
                                    boolean nudgeLeavesBlockAtLastCell, Follows follows) {

    public static class MovementConfigurationBuilder {

        private final VelocityConfigurationBuilder velocity = new VelocityConfigurationBuilder();
        private Boolean smoothJumpEnabled;
        private Double smoothJumpVelocity;
        private Double nudgeDistance;
        private NudgeUnit nudgeUnit;
        private Boolean nudgeScrollsAtLastCell;
        private Boolean nudgeLeavesBlockAtLastCell;
        private Follows follows;

        public VelocityConfigurationBuilder velocity() {
            return velocity;
        }

        public MovementConfigurationBuilder smoothJumpEnabled(Boolean smoothJumpEnabled) {
            this.smoothJumpEnabled = smoothJumpEnabled;
            return this;
        }

        public MovementConfigurationBuilder smoothJumpVelocity(Double smoothJumpVelocity) {
            this.smoothJumpVelocity = smoothJumpVelocity;
            return this;
        }

        public MovementConfigurationBuilder nudgeDistance(Double nudgeDistance) {
            this.nudgeDistance = nudgeDistance;
            return this;
        }

        public MovementConfigurationBuilder nudgeUnit(NudgeUnit nudgeUnit) {
            this.nudgeUnit = nudgeUnit;
            return this;
        }

        public MovementConfigurationBuilder nudgeScrollsAtLastCell(Boolean nudgeScrollsAtLastCell) {
            this.nudgeScrollsAtLastCell = nudgeScrollsAtLastCell;
            return this;
        }

        public Boolean nudgeScrollsAtLastCell() {
            return nudgeScrollsAtLastCell;
        }

        public MovementConfigurationBuilder nudgeLeavesBlockAtLastCell(
                Boolean nudgeLeavesBlockAtLastCell) {
            this.nudgeLeavesBlockAtLastCell = nudgeLeavesBlockAtLastCell;
            return this;
        }

        public Boolean nudgeLeavesBlockAtLastCell() {
            return nudgeLeavesBlockAtLastCell;
        }

        public MovementConfigurationBuilder follows(Follows follows) {
            this.follows = follows;
            return this;
        }

        public Follows follows() {
            return follows;
        }

        public Double smoothJumpVelocity() {
            return smoothJumpVelocity;
        }

        public Boolean smoothJumpEnabled() {
            return smoothJumpEnabled;
        }

        public Double nudgeDistance() {
            return nudgeDistance;
        }

        public NudgeUnit nudgeUnit() {
            return nudgeUnit;
        }

        public MovementConfiguration build() {
            return new MovementConfiguration(velocity.build(), smoothJumpEnabled,
                    smoothJumpVelocity, nudgeDistance, nudgeUnit, nudgeScrollsAtLastCell,
                    nudgeLeavesBlockAtLastCell, follows);
        }
    }
}
