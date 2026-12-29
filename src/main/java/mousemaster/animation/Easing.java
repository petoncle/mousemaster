package mousemaster.animation;

public sealed interface Easing {

    double apply(double t);

    record Polynomial(double exponent) implements Easing {
        public double apply(double t) { return Math.pow(t, exponent); }
    }

    record Smoothstep() implements Easing {
        public double apply(double t) { return t * t * (3 - 2 * t); }
    }

    record Smootherstep() implements Easing {
        public double apply(double t) { return t * t * t * (t * (6 * t - 15) + 10); }
    }

    record Logarithmic() implements Easing {
        public double apply(double t) { return Math.log(1 + t) / Math.log(2); }
    }

    record Exponential() implements Easing {
        public double apply(double t) { return (Math.exp(t) - 1) / (Math.E - 1); }
    }

    record Step() implements Easing {
        public double apply(double t) { return t < 1 ? 0 : 1; }
    }

    record ExponentialOut(double halvings) implements Easing {
        public double apply(double t) {
            return (1 - Math.pow(2, -halvings * t)) / (1 - Math.pow(2, -halvings));
        }
    }

}
