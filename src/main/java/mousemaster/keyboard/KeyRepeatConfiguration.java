package mousemaster.keyboard;

import java.time.Duration;

/** A null delay or interval is the value of the OS. */
public record KeyRepeatConfiguration(boolean enabled, Duration delay, Duration interval) {

    public static class KeyRepeatConfigurationBuilder {
        private Boolean enabled;
        private Duration delay;
        private Duration interval;

        public KeyRepeatConfigurationBuilder enabled(Boolean enabled) {
            this.enabled = enabled;
            return this;
        }

        public KeyRepeatConfigurationBuilder delay(Duration delay) {
            this.delay = delay;
            return this;
        }

        public KeyRepeatConfigurationBuilder interval(Duration interval) {
            this.interval = interval;
            return this;
        }

        public Boolean enabled() {
            return enabled;
        }

        public Duration delay() {
            return delay;
        }

        public Duration interval() {
            return interval;
        }

        public KeyRepeatConfiguration build() {
            return new KeyRepeatConfiguration(enabled, delay, interval);
        }
    }

}
