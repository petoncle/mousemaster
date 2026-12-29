package mousemaster.mouse;

public record Wheel(VelocityConfiguration velocity, double nudgeDistance, NudgeUnit nudgeUnit) {

    public static class WheelBuilder {

        private final VelocityConfiguration.VelocityConfigurationBuilder velocity =
                new VelocityConfiguration.VelocityConfigurationBuilder();
        private Double nudgeDistance;
        private NudgeUnit nudgeUnit;

        public VelocityConfiguration.VelocityConfigurationBuilder velocity() {
            return velocity;
        }

        public WheelBuilder nudgeDistance(Double nudgeDistance) {
            this.nudgeDistance = nudgeDistance;
            return this;
        }

        public WheelBuilder nudgeUnit(NudgeUnit nudgeUnit) {
            this.nudgeUnit = nudgeUnit;
            return this;
        }

        public Double nudgeDistance() {
            return nudgeDistance;
        }

        public NudgeUnit nudgeUnit() {
            return nudgeUnit;
        }

        public Wheel build() {
            return new Wheel(velocity.build(), nudgeDistance, nudgeUnit);
        }
    }

}
