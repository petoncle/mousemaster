package mousemaster.mouse;

import mousemaster.animation.Easing;
import mousemaster.screen.Offset;
import mousemaster.screen.Point;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;

/** Moves a point in a direction, with an acceleration and a deceleration, or in a smooth jump
 *  to a position. */
public class Mover {

    private static final double DRAG_START_DURATION = 0.03;
    private static final int DRAG_START_DISTANCE = 4;

    private MovementConfiguration configuration;
    private double moveDuration;
    private double deltaDistanceX, deltaDistanceY;
    // Forward means right or down.
    private final Deque<Boolean> xMoveForwardStack = new ArrayDeque<>();
    private final Deque<Boolean> yMoveForwardStack = new ArrayDeque<>();

    private boolean decelerating;
    private double decelerationDuration;
    private double velocityAtDecelerationStart;
    private boolean decelerateXActive, decelerateXForward;
    private boolean decelerateYActive, decelerateYForward;
    // Saved direction from last update frame (used when starting deceleration).
    private boolean lastMoveXActive, lastMoveXForward;
    private boolean lastMoveYActive, lastMoveYForward;

    private int x, y;
    private boolean jumping;
    private double jumpDuration;
    private int jumpX, jumpY;
    private int jumpBeginX, jumpBeginY;
    private int jumpEndX, jumpEndY;
    private double jumpScale;

    public void reset() {
        moveDuration = 0;
        deltaDistanceX = deltaDistanceY = 0;
        xMoveForwardStack.clear();
        yMoveForwardStack.clear();
        decelerating = false;
        decelerationDuration = 0;
        jumping = false;
        jumpDuration = 0;
    }

    public boolean moving() {
        return !xMoveForwardStack.isEmpty() || !yMoveForwardStack.isEmpty() ||
               decelerating;
    }

    public boolean moving(boolean horizontal, boolean forward) {
        if (horizontal)
            return xMoveForwardStack.contains(forward);
        return yMoveForwardStack.contains(forward);
    }

    private boolean activelyMoving() {
        return !xMoveForwardStack.isEmpty() || !yMoveForwardStack.isEmpty();
    }

    /** The offset to move by in this frame, or null when it does not move. */
    public Offset move(double delta) {
        if (activelyMoving()) {
            double moveDistance = distance(configuration.velocity(), moveDuration + delta) -
                                  distance(configuration.velocity(), moveDuration);
            moveDuration += delta;
            // Save direction for potential deceleration.
            lastMoveXActive = !xMoveForwardStack.isEmpty();
            if (lastMoveXActive)
                lastMoveXForward = xMoveForwardStack.peek();
            lastMoveYActive = !yMoveForwardStack.isEmpty();
            if (lastMoveYActive)
                lastMoveYForward = yMoveForwardStack.peek();
            if (!xMoveForwardStack.isEmpty() && !yMoveForwardStack.isEmpty()) {
                deltaDistanceX += moveDistance / Math.sqrt(2);
                deltaDistanceY += moveDistance / Math.sqrt(2);
            }
            else if (!xMoveForwardStack.isEmpty()) {
                deltaDistanceX += moveDistance;
                deltaDistanceY = 0;
            }
            else {
                deltaDistanceX = 0;
                deltaDistanceY += moveDistance;
            }
            if (!jumping)
                return pollWholePixelOffset(
                        !xMoveForwardStack.isEmpty() && xMoveForwardStack.peek(),
                        !yMoveForwardStack.isEmpty() && yMoveForwardStack.peek());
        }
        else if (decelerating) {
            double remainingDistance = remainingDecelerationDistance(configuration.velocity(),
                    velocityAtDecelerationStart, decelerationDuration + delta);
            double moveDistance = remainingDecelerationDistance(configuration.velocity(),
                    velocityAtDecelerationStart, decelerationDuration) - remainingDistance;
            decelerationDuration += delta;
            decelerating = remainingDistance != 0;
            if (decelerateXActive && decelerateYActive) {
                deltaDistanceX += moveDistance / Math.sqrt(2);
                deltaDistanceY += moveDistance / Math.sqrt(2);
            }
            else if (decelerateXActive) {
                deltaDistanceX += moveDistance;
                deltaDistanceY = 0;
            }
            else {
                deltaDistanceX = 0;
                deltaDistanceY += moveDistance;
            }
            Offset offset = jumping ? null :
                    pollWholePixelOffset(decelerateXActive && decelerateXForward,
                            decelerateYActive && decelerateYForward);
            if (!decelerating)
                deltaDistanceX = deltaDistanceY = 0;
            return offset;
        }
        return null;
    }

    private Offset pollWholePixelOffset(boolean xForward, boolean yForward) {
        int distanceX = (int) deltaDistanceX;
        int distanceY = (int) deltaDistanceY;
        if (distanceX == 0 && distanceY == 0)
            return null;
        deltaDistanceX -= distanceX;
        deltaDistanceY -= distanceY;
        return new Offset(xForward ? distanceX : -distanceX, yForward ? distanceY : -distanceY);
    }

    /** The position of the jump in this frame, or null when it does not move. */
    public Point jump(double delta, boolean dragging) {
        if (!jumping)
            return null;
        jumpDuration += delta;
        double jumpVelocity = configuration.smoothJumpVelocity() * jumpScale; // Pixels per second.
        double jumpDistance =
                Math.hypot(jumpEndX - jumpBeginX, jumpEndY - jumpBeginY);
        double percent = Math.min(1, jumpDuration / (jumpDistance / jumpVelocity));
        percent = new Easing.Smootherstep().apply(percent);
        // A dragged window follows the cursor only once the app has anchored on it.
        if (jumpDuration < DRAG_START_DURATION && dragging)
            percent = Math.min(percent, DRAG_START_DISTANCE / jumpDistance);
        int nextJumpX = (int) (jumpBeginX + (jumpEndX - jumpBeginX) * percent);
        int nextJumpY = (int) (jumpBeginY + (jumpEndY - jumpBeginY) * percent);
        // Merge the user movement in.
        if (percent != 1) {
            if (jumpX == jumpEndX) {
                int movingDeltaX = xMoveForwardStack.isEmpty() ? 0 :
                        (int) Math.round((int) deltaDistanceX * jumpScale *
                                         (xMoveForwardStack.peek() ? 1 : -1));
                deltaDistanceX -= (int) deltaDistanceX;
                nextJumpX += movingDeltaX;
                jumpEndX += movingDeltaX;
            }
            if (jumpY == jumpEndY) {
                int movingDeltaY = yMoveForwardStack.isEmpty() ? 0 :
                        (int) Math.round((int) deltaDistanceY * jumpScale *
                                         (yMoveForwardStack.peek() ? 1 : -1));
                deltaDistanceY -= (int) deltaDistanceY;
                nextJumpY += movingDeltaY;
                jumpEndY += movingDeltaY;
            }
        }
        Point position = null;
        if (nextJumpX != jumpX || nextJumpY != jumpY) {
            position = new Point(nextJumpX, nextJumpY);
            jumpX = nextJumpX;
            jumpY = nextJumpY;
        }
        // An odd pixel never comes back and the jump would warp the mouse to it
        // forever (Retina screen).
        if (percent == 1) {
            jumping = false;
            jumpDuration = 0;
        }
        return position;
    }

    private double moveVelocity() {
        return velocity(configuration.velocity(), moveDuration);
    }

    static double distance(VelocityConfiguration velocityConfiguration, double duration) {
        double maxVelocity = velocityConfiguration.maxVelocity();
        double initialVelocity = velocityConfiguration.initialVelocity();
        double acceleration = velocityConfiguration.acceleration();
        if (initialVelocity >= maxVelocity)
            return maxVelocity * duration;
        if (acceleration <= 0)
            return initialVelocity * duration;
        double range = maxVelocity - initialVelocity;
        double T = switch (velocityConfiguration.accelerationEasing()) {
            case Easing.Polynomial p -> Math.pow(range / acceleration, 1 / p.exponent());
            case Easing.Logarithmic l -> Math.exp(range / acceleration) - 1;
            case Easing.Exponential e -> Math.log(1 + range / acceleration);
            case Easing.Smoothstep s -> range / acceleration;
            case Easing.Smootherstep s -> range / acceleration;
            case Easing.ExponentialOut e -> range / acceleration;
            case Easing.Step s -> range / acceleration;
        };
        double t = Math.min(duration, T);
        double u = t / T;
        double accelerationDistance = switch (velocityConfiguration.accelerationEasing()) {
            case Easing.Polynomial p ->
                    acceleration * Math.pow(t, p.exponent() + 1) / (p.exponent() + 1);
            case Easing.Logarithmic l -> acceleration * ((1 + t) * Math.log(1 + t) - t);
            case Easing.Exponential e -> acceleration * (Math.exp(t) - 1 - t);
            case Easing.Smoothstep s -> range * t * u * u * (1 - u / 2);
            case Easing.Smootherstep s -> range * t * u * u * u * (u * (u - 3) + 2.5);
            case Easing.ExponentialOut e -> range *
                    (t - T * (1 - Math.pow(2, -e.halvings() * u)) /
                         (e.halvings() * Math.log(2))) /
                    (1 - Math.pow(2, -e.halvings()));
            case Easing.Step s -> 0;
        };
        return initialVelocity * t + accelerationDistance + maxVelocity * (duration - t);
    }

    static double velocity(VelocityConfiguration velocityConfiguration, double duration) {
        double maxVelocity = velocityConfiguration.maxVelocity();
        double initialVelocity = velocityConfiguration.initialVelocity();
        if (initialVelocity >= maxVelocity)
            return maxVelocity;
        double acceleration = velocityConfiguration.acceleration();
        double range = maxVelocity - initialVelocity;
        return switch (velocityConfiguration.accelerationEasing()) {
            case Easing.Polynomial p ->
                    Math.min(maxVelocity,
                            initialVelocity + acceleration * Math.pow(duration, p.exponent()));
            case Easing.Logarithmic l ->
                    Math.min(maxVelocity,
                            initialVelocity + acceleration * Math.log(1 + duration));
            case Easing.Exponential e ->
                    Math.min(maxVelocity,
                            initialVelocity + acceleration * (Math.exp(duration) - 1));
            case Easing.Smoothstep s -> {
                double T = range / acceleration;
                double u = Math.min(1, duration / T);
                yield initialVelocity + range * s.apply(u);
            }
            case Easing.Smootherstep s -> {
                double T = range / acceleration;
                double u = Math.min(1, duration / T);
                yield initialVelocity + range * s.apply(u);
            }
            case Easing.ExponentialOut e -> {
                double T = range / acceleration;
                double u = Math.min(1, duration / T);
                yield initialVelocity + range * e.apply(u);
            }
            case Easing.Step s -> {
                double T = range / acceleration;
                double u = Math.min(1, duration / T);
                yield initialVelocity + range * s.apply(u);
            }
        };
    }

    /**
     * Find the duration that would produce the given velocity with the given velocityConfiguration.
     */
    static double inverseVelocityDuration(VelocityConfiguration velocityConfiguration, double velocity) {
        double initialVelocity = velocityConfiguration.initialVelocity();
        double maxVelocity = velocityConfiguration.maxVelocity();
        double acceleration = velocityConfiguration.acceleration();
        if (velocity <= initialVelocity || acceleration <= 0)
            return 0;
        double x = (velocity - initialVelocity) / acceleration;
        return switch (velocityConfiguration.accelerationEasing()) {
            case Easing.Polynomial p -> Math.pow(x, 1.0 / p.exponent());
            case Easing.Logarithmic l -> Math.exp(x) - 1;
            case Easing.Exponential e -> Math.log(1 + x);
            case Easing.Smoothstep s -> {
                double range = maxVelocity - initialVelocity;
                double T = range / acceleration;
                double normalizedV = Math.min(1, (velocity - initialVelocity) / range);
                // Newton's method to invert smoothstep: solve 3u² - 2u³ = normalizedV
                double u = 0.5;
                for (int i = 0; i < 10; i++) {
                    double g = 3 * u * u - 2 * u * u * u - normalizedV;
                    double gPrime = 6 * u - 6 * u * u;
                    if (Math.abs(gPrime) < 1e-10) break;
                    u -= g / gPrime;
                    u = Math.max(0, Math.min(1, u));
                }
                yield u * T;
            }
            case Easing.Smootherstep s -> {
                double range = maxVelocity - initialVelocity;
                double T = range / acceleration;
                double normalizedV = Math.min(1, (velocity - initialVelocity) / range);
                // Newton's method to invert smootherstep: solve 6u⁵ - 15u⁴ + 10u³ = normalizedV
                double u = 0.5;
                for (int i = 0; i < 10; i++) {
                    double u2 = u * u, u3 = u2 * u, u4 = u3 * u, u5 = u4 * u;
                    double g = 6 * u5 - 15 * u4 + 10 * u3 - normalizedV;
                    double gPrime = 30 * u4 - 60 * u3 + 30 * u2;
                    if (Math.abs(gPrime) < 1e-10) break;
                    u -= g / gPrime;
                    u = Math.max(0, Math.min(1, u));
                }
                yield u * T;
            }
            case Easing.ExponentialOut e -> {
                double range = maxVelocity - initialVelocity;
                double T = range / acceleration;
                double normalizedV = Math.min(1, (velocity - initialVelocity) / range);
                yield Math.min(T, -Math.log(1 - normalizedV *
                                            (1 - Math.pow(2, -e.halvings()))) /
                                  (Math.log(2) * e.halvings()) * T);
            }
            case Easing.Step s -> (maxVelocity - initialVelocity) / acceleration;
        };
    }

    static double decelerationVelocity(VelocityConfiguration velocityConfiguration,
            double velocityAtStart, double duration) {
        return velocityAtStart *
               Math.exp(-velocityConfiguration.deceleration() * duration);
    }

    /** A deceleration ends when less than a pixel of it remains, and that rest moves at once. */
    static double remainingDecelerationDistance(VelocityConfiguration velocityConfiguration,
            double velocityAtStart, double duration) {
        double remainingDistance = decelerationVelocity(velocityConfiguration, velocityAtStart,
                duration) / velocityConfiguration.deceleration();
        return remainingDistance < 1 ? 0 : remainingDistance;
    }

    private void startDeceleration() {
        if (moveDuration == 0)
            return;
        if (configuration.velocity().deceleration() <= 0) {
            moveDuration = 0;
            return;
        }
        double velocity = moveVelocity();
        moveDuration = 0;
        if (remainingDecelerationDistance(configuration.velocity(), velocity, 0) == 0)
            return;
        decelerating = true;
        decelerationDuration = 0;
        velocityAtDecelerationStart = velocity;
        decelerateXActive = lastMoveXActive;
        decelerateXForward = lastMoveXForward;
        decelerateYActive = lastMoveYActive;
        decelerateYForward = lastMoveYForward;
    }

    private void cancelDeceleration() {
        double currentVelocity = decelerationVelocity(configuration.velocity(),
                velocityAtDecelerationStart, decelerationDuration);
        decelerating = false;
        decelerationDuration = 0;
        moveDuration = inverseVelocityDuration(configuration.velocity(), currentVelocity);
        deltaDistanceX = deltaDistanceY = 0;
    }

    public void startMoveUp() {
        if (decelerating)
            cancelDeceleration();
        if (!yMoveForwardStack.isEmpty() && yMoveForwardStack.contains(false))
            return;
        yMoveForwardStack.push(false);
    }

    public void startMoveDown() {
        if (decelerating)
            cancelDeceleration();
        if (!yMoveForwardStack.isEmpty() && yMoveForwardStack.contains(true))
            return;
        yMoveForwardStack.push(true);
    }

    public void startMoveLeft() {
        if (decelerating)
            cancelDeceleration();
        if (!xMoveForwardStack.isEmpty() && xMoveForwardStack.contains(false))
            return;
        xMoveForwardStack.push(false);
    }

    public void startMoveRight() {
        if (decelerating)
            cancelDeceleration();
        if (!xMoveForwardStack.isEmpty() && xMoveForwardStack.contains(true))
            return;
        xMoveForwardStack.push(true);
    }

    public void stopMoveUp() {
        removeFirst(yMoveForwardStack, false);
        if (yMoveForwardStack.isEmpty() || yMoveForwardStack.peek() != false)
            deltaDistanceY = 0;
        if (xMoveForwardStack.isEmpty() && yMoveForwardStack.isEmpty())
            startDeceleration();
    }

    static void removeFirst(Deque<Boolean> moveForward, boolean forward) {
        Iterator<Boolean> iterator = moveForward.iterator();
        while (iterator.hasNext()) {
            if (iterator.next() == forward) {
                iterator.remove();
                break;
            }
        }
    }

    public void stopMoveDown() {
        removeFirst(yMoveForwardStack, true);
        if (yMoveForwardStack.isEmpty() || yMoveForwardStack.peek() != true)
            deltaDistanceY = 0;
        if (xMoveForwardStack.isEmpty() && yMoveForwardStack.isEmpty())
            startDeceleration();
    }

    public void stopMoveLeft() {
        removeFirst(xMoveForwardStack, false);
        if (xMoveForwardStack.isEmpty() || xMoveForwardStack.peek() != false)
            deltaDistanceX = 0;
        if (xMoveForwardStack.isEmpty() && yMoveForwardStack.isEmpty())
            startDeceleration();
    }

    public void stopMoveRight() {
        removeFirst(xMoveForwardStack, true);
        if (xMoveForwardStack.isEmpty() || xMoveForwardStack.peek() != true)
            deltaDistanceX = 0;
        if (xMoveForwardStack.isEmpty() && yMoveForwardStack.isEmpty())
            startDeceleration();
    }

    /** Starts a smooth jump, or returns the position to go to at once. */
    public Point moveTo(int x, int y, double scale) {
        if (x == this.x && y == this.y) {
            jumping = false;
            jumpDuration = 0;
            return null;
        }
        if (jumping && x == jumpEndX && y == jumpEndY)
            return null;
        if (!configuration.smoothJumpEnabled())
            return new Point(x, y);
        // If already jumping but one direction changes, then reset velocity.
        if (jumping(true, true) && x < jumpEndX || jumping(true, false) && x > jumpEndX ||
            jumping(false, true) && y < jumpEndY ||
            jumping(false, false) && y > jumpEndY) {
            jumpDuration = 0;
        }
        jumpBeginX = this.x;
        jumpBeginY = this.y;
        jumpX = this.x;
        jumpY = this.y;
        jumping = true;
        jumpEndX = x;
        jumpEndY = y;
        jumpScale = scale;
        return null;
    }

    public boolean jumping() {
        return jumping;
    }

    public boolean jumping(boolean horizontal, boolean forward) {
        if (!jumping)
            return false;
        if (horizontal)
            return forward ? jumpX < jumpEndX : jumpX > jumpEndX;
        return forward ? jumpY < jumpEndY : jumpY > jumpEndY;
    }

    public int jumpEndX() {
        return jumpEndX;
    }

    public int jumpEndY() {
        return jumpEndY;
    }

    public void modeChanged(MovementConfiguration newConfiguration) {
        if (configuration != null && moveDuration != 0 && activelyMoving() &&
            !newConfiguration.velocity().equals(configuration.velocity())) {
            double moveVelocity = moveVelocity();
            moveDuration = inverseVelocityDuration(newConfiguration.velocity(), moveVelocity);
            deltaDistanceX = deltaDistanceY = 0;
        }
        if (decelerating) {
            double currentVelocity = decelerationVelocity(configuration.velocity(),
                    velocityAtDecelerationStart, decelerationDuration);
            if (currentVelocity <= 0) {
                decelerating = false;
            }
            else {
                velocityAtDecelerationStart = currentVelocity;
                decelerationDuration = 0;
            }
        }
        configuration = newConfiguration;
        if (jumping && !configuration.smoothJumpEnabled()) {
            jumping = false;
            jumpDuration = 0;
        }
    }

    /** Without a deceleration. */
    public void stopMoves() {
        stopMoveDown();
        stopMoveUp();
        stopMoveLeft();
        stopMoveRight();
        decelerating = false;
    }

    public void moved(int x, int y) {
        this.x = x;
        this.y = y;
        jumpX = x;
        jumpY = y;
        if (x == jumpEndX && y == jumpEndY) {
            jumping = false;
            jumpDuration = 0;
        }
    }

}
