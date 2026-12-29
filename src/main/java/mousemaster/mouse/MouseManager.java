package mousemaster.mouse;

import mousemaster.Clock;
import mousemaster.mode.Mode;
import mousemaster.mode.ModeListener;
import mousemaster.platform.MouseController;
import mousemaster.screen.Offset;
import mousemaster.screen.Point;
import mousemaster.screen.ScreenManager;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;

public class MouseManager implements ModeListener, MousePositionListener {

    private final ScreenManager screenManager;
    private final MouseController mouseController;
    private final Clock clock;
    private final Mover mover = new Mover();
    private Instant moveTime;
    private Mode currentMode;
    private Wheel wheel;
    private boolean leftPressing, middlePressing, rightPressing;
    private boolean leftJustPressed, middleJustPressed, rightJustPressed;
    private long sentButtonEventCount;
    private double wheelDuration;
    private double wheelDeltaDistance;
    private final Deque<Boolean> xWheelForwardStack = new ArrayDeque<>();
    private final Deque<Boolean> yWheelForwardStack = new ArrayDeque<>();

    private boolean wheelDecelerating;
    private double wheelDecelerationDuration;
    private double wheelVelocityAtDecelerationStart;
    private boolean wheelDecelerateXActive, wheelDecelerateXForward;
    private boolean wheelDecelerateYActive, wheelDecelerateYForward;
    private boolean lastWheelXActive, lastWheelXForward;
    private boolean lastWheelYActive, lastWheelYForward;

    public MouseManager(ScreenManager screenManager,
                        mousemaster.platform.MouseController mouseController, Clock clock) {
        this.screenManager = screenManager;
        this.mouseController = mouseController;
        this.clock = clock;
        moveTime = clock.now();
    }

    public void reset() {
        mover.reset();
        leftPressing = middlePressing = rightPressing = false;
        leftJustPressed = middleJustPressed = rightJustPressed = false;
        wheelDuration = 0;
        wheelDeltaDistance = 0;
        xWheelForwardStack.clear();
        yWheelForwardStack.clear();
        wheelDecelerating = false;
        wheelDecelerationDuration = 0;
    }

    public void setWheel(Wheel wheel) {
        this.wheel = wheel;
    }

    public boolean moving() {
        return mover.moving();
    }

    /** A count: a press and its release can be in one turn. */
    public long sentButtonEventCount() {
        return sentButtonEventCount;
    }

    public boolean leftPressing() {
        return leftPressing || leftJustPressed;
    }

    public boolean middlePressing() {
        return middlePressing || middleJustPressed;
    }

    public boolean rightPressing() {
        return rightPressing || rightJustPressed;
    }

    public boolean wheeling() {
        return !xWheelForwardStack.isEmpty() || !yWheelForwardStack.isEmpty() ||
               wheelDecelerating;
    }

    private boolean activelyWheeling() {
        return !xWheelForwardStack.isEmpty() || !yWheelForwardStack.isEmpty();
    }

    public void update() {
        leftJustPressed = middleJustPressed = rightJustPressed = false;
        updateMoves();
    }

    private void updateMoves() {
        Instant now = clock.now();
        if (!now.isAfter(moveTime))
            return;
        double delta = Duration.between(moveTime, now).toNanos() / 1e9;
        moveTime = now;
        if (mover.moving() || mover.jumping())
            mouseController.beginMove();
        else
            mouseController.endMove();
        Offset move = mover.move(delta);
        if (move != null)
            mouseController.moveBy(move.x() > 0, Math.abs(move.x()), move.y() > 0,
                    Math.abs(move.y()));
        Point jump = mover.jump(delta, leftPressing || middlePressing || rightPressing);
        if (jump != null) {
            mouseController.synchronousMoveTo((int) jump.x(), (int) jump.y());
            mover.moved((int) jump.x(), (int) jump.y());
        }
        if (activelyWheeling()) {
            wheelDeltaDistance += Mover.distance(wheel.velocity(), wheelDuration + delta) -
                                  Mover.distance(wheel.velocity(), wheelDuration);
            wheelDuration += delta;
            // Save direction for potential deceleration.
            lastWheelXActive = !xWheelForwardStack.isEmpty();
            if (lastWheelXActive)
                lastWheelXForward = xWheelForwardStack.peek();
            lastWheelYActive = !yWheelForwardStack.isEmpty();
            if (lastWheelYActive)
                lastWheelYForward = yWheelForwardStack.peek();
            long deltaDistance = (long) wheelDeltaDistance;
            wheelDeltaDistance -= deltaDistance;
            if (!xWheelForwardStack.isEmpty())
                mouseController.wheelHorizontallyBy(xWheelForwardStack.peek(), deltaDistance);
            if (!yWheelForwardStack.isEmpty())
                mouseController.wheelVerticallyBy(yWheelForwardStack.peek(), deltaDistance);
        }
        else if (wheelDecelerating) {
            double remainingDistance = Mover.remainingDecelerationDistance(wheel.velocity(),
                    wheelVelocityAtDecelerationStart, wheelDecelerationDuration + delta);
            wheelDeltaDistance += Mover.remainingDecelerationDistance(wheel.velocity(),
                    wheelVelocityAtDecelerationStart, wheelDecelerationDuration) -
                                  remainingDistance;
            wheelDecelerationDuration += delta;
            wheelDecelerating = remainingDistance != 0;
            long deltaDistance = (long) wheelDeltaDistance;
            wheelDeltaDistance = wheelDecelerating ? wheelDeltaDistance - deltaDistance : 0;
            if (wheelDecelerateXActive)
                mouseController.wheelHorizontallyBy(wheelDecelerateXForward, deltaDistance);
            if (wheelDecelerateYActive)
                mouseController.wheelVerticallyBy(wheelDecelerateYForward, deltaDistance);
        }
    }

    private void startWheelDeceleration() {
        if (wheelDuration == 0)
            return;
        if (wheel.velocity().deceleration() <= 0) {
            wheelDuration = 0;
            return;
        }
        double velocity = Mover.velocity(wheel.velocity(), wheelDuration);
        wheelDuration = 0;
        if (Mover.remainingDecelerationDistance(wheel.velocity(), velocity, 0) == 0)
            return;
        wheelDecelerating = true;
        wheelDecelerationDuration = 0;
        wheelVelocityAtDecelerationStart = velocity;
        wheelDecelerateXActive = lastWheelXActive;
        wheelDecelerateXForward = lastWheelXForward;
        wheelDecelerateYActive = lastWheelYActive;
        wheelDecelerateYForward = lastWheelYForward;
    }

    private void cancelWheelDeceleration() {
        double currentVelocity = Mover.decelerationVelocity(wheel.velocity(),
                wheelVelocityAtDecelerationStart, wheelDecelerationDuration);
        wheelDecelerating = false;
        wheelDecelerationDuration = 0;
        wheelDuration = Mover.inverseVelocityDuration(wheel.velocity(), currentVelocity);
        wheelDeltaDistance = 0;
    }

    public void startMoveUp() {
        updateMoves();
        mover.startMoveUp();
    }

    public void startMoveDown() {
        updateMoves();
        mover.startMoveDown();
    }

    public void startMoveLeft() {
        updateMoves();
        mover.startMoveLeft();
    }

    public void startMoveRight() {
        updateMoves();
        mover.startMoveRight();
    }

    public void stopMoveUp() {
        updateMoves();
        mover.stopMoveUp();
    }

    public void stopMoveDown() {
        updateMoves();
        mover.stopMoveDown();
    }

    public void stopMoveLeft() {
        updateMoves();
        mover.stopMoveLeft();
    }

    public void stopMoveRight() {
        updateMoves();
        mover.stopMoveRight();
    }

    public void clickLeft() {
        updateMoves();
        if (!leftPressing)
            mouseController.pressLeft();
        mouseController.releaseLeft();
    }

    public void clickMiddle() {
        updateMoves();
        if (!middlePressing)
            mouseController.pressMiddle();
        mouseController.releaseMiddle();
    }

    public void clickRight() {
        updateMoves();
        if (!rightPressing)
            mouseController.pressRight();
        mouseController.releaseRight();
    }

    public void pressLeft() {
        updateMoves();
        if (leftPressing)
            return;
        releaseAll();
        leftPressing = leftJustPressed = true;
        sentButtonEventCount++;
        mouseController.pressLeft();
    }

    public void pressMiddle() {
        updateMoves();
        if (middlePressing)
            return;
        releaseAll();
        middlePressing = middleJustPressed = true;
        sentButtonEventCount++;
        mouseController.pressMiddle();
    }

    public void pressRight() {
        updateMoves();
        if (rightPressing)
            return;
        releaseAll();
        rightPressing = rightJustPressed = true;
        sentButtonEventCount++;
        mouseController.pressRight();
    }

    public void releaseLeft() {
        updateMoves();
        if (leftPressing) {
            sentButtonEventCount++;
            mouseController.releaseLeft();
        }
        leftPressing = false;
    }

    public void releaseMiddle() {
        updateMoves();
        if (middlePressing) {
            sentButtonEventCount++;
            mouseController.releaseMiddle();
        }
        middlePressing = false;
    }

    public void releaseRight() {
        updateMoves();
        if (rightPressing) {
            sentButtonEventCount++;
            mouseController.releaseRight();
        }
        rightPressing = false;
    }

    public void releaseAll() {
        releaseLeft();
        releaseMiddle();
        releaseRight();
    }

    public void toggleLeft() {
        if (leftPressing)
            releaseLeft();
        else
            pressLeft();
    }

    public void toggleMiddle() {
        if (middlePressing)
            releaseMiddle();
        else
            pressMiddle();
    }

    public void toggleRight() {
        if (rightPressing)
            releaseRight();
        else
            pressRight();
    }

    public void startWheelUp() {
        updateMoves();
        if (wheelDecelerating)
            cancelWheelDeceleration();
        if (!yWheelForwardStack.isEmpty() && yWheelForwardStack.peek() == false)
            return;
        yWheelForwardStack.push(false);
    }

    public void startWheelDown() {
        updateMoves();
        if (wheelDecelerating)
            cancelWheelDeceleration();
        if (!yWheelForwardStack.isEmpty() && yWheelForwardStack.peek() == true)
            return;
        yWheelForwardStack.push(true);
    }

    public void startWheelLeft() {
        updateMoves();
        if (wheelDecelerating)
            cancelWheelDeceleration();
        if (!xWheelForwardStack.isEmpty() && xWheelForwardStack.peek() == false)
            return;
        xWheelForwardStack.push(false);
    }

    public void startWheelRight() {
        updateMoves();
        if (wheelDecelerating)
            cancelWheelDeceleration();
        if (!xWheelForwardStack.isEmpty() && xWheelForwardStack.peek() == true)
            return;
        xWheelForwardStack.push(true);
    }

    public void stopWheelUp() {
        updateMoves();
        Mover.removeFirst(yWheelForwardStack, false);
        if (xWheelForwardStack.isEmpty() && yWheelForwardStack.isEmpty())
            startWheelDeceleration();
    }

    public void wheelBy(boolean horizontal, boolean forward, int unitCount) {
        if (horizontal)
            mouseController.wheelHorizontallyBy(forward, unitCount);
        else
            mouseController.wheelVerticallyBy(forward, unitCount);
    }

    public int wheelScrollLineCount() {
        return mouseController.wheelScrollLineCount();
    }

    public boolean scrollUnitIsPixel() {
        return mouseController.scrollUnitIsPixel();
    }

    public void stopWheelDown() {
        updateMoves();
        Mover.removeFirst(yWheelForwardStack, true);
        if (xWheelForwardStack.isEmpty() && yWheelForwardStack.isEmpty())
            startWheelDeceleration();
    }

    public void stopWheelLeft() {
        updateMoves();
        Mover.removeFirst(xWheelForwardStack, false);
        if (xWheelForwardStack.isEmpty() && yWheelForwardStack.isEmpty())
            startWheelDeceleration();
    }

    public void stopWheelRight() {
        updateMoves();
        Mover.removeFirst(xWheelForwardStack, true);
        if (xWheelForwardStack.isEmpty() && yWheelForwardStack.isEmpty())
            startWheelDeceleration();
    }

    public void showCursor() {
        mouseController.showCursor();
    }

    public void hideCursor() {
        mouseController.hideCursor();
    }

    public boolean supportsRenderAsCursor() {
        return mouseController.supportsRenderAsCursor();
    }

    public void moveTo(int x, int y) {
        updateMoves();
        Point position = mover.moveTo(x, y,
                screenManager.nearestScreenContaining(x, y).scale());
        if (position == null)
            return;
        moveImmediatelyTo((int) position.x(), (int) position.y());
    }

    public void moveImmediatelyTo(int x, int y) {
        updateMoves();
        mouseController.beginMove();
        mouseController.synchronousMoveTo(x, y);
        // The platform reports the move later: a move back before then is not one to skip.
        mover.moved(x, y);
    }

    public boolean jumping() {
        return mover.jumping();
    }

    public boolean jumping(boolean horizontal, boolean forward) {
        return mover.jumping(horizontal, forward);
    }

    public int jumpEndX() {
        return mover.jumpEndX();
    }

    public int jumpEndY() {
        return mover.jumpEndY();
    }

    @Override
    public void modeChanged(Mode newMode) {
        updateMoves();
        currentMode = newMode;
        if (mover.jumping() && !newMode.mouse().smoothJumpEnabled())
            moveImmediatelyTo(mover.jumpEndX(), mover.jumpEndY());
        mover.modeChanged(newMode.mouse());
        if (wheel != null && wheelDuration != 0 && activelyWheeling() &&
            !newMode.wheel().velocity().equals(wheel.velocity())) {
            double wheelVelocity = Mover.velocity(wheel.velocity(), wheelDuration);
            wheelDuration = Mover.inverseVelocityDuration(newMode.wheel().velocity(), wheelVelocity);
        }
        if (wheelDecelerating) {
            double currentVelocity = Mover.decelerationVelocity(wheel.velocity(),
                    wheelVelocityAtDecelerationStart, wheelDecelerationDuration);
            if (currentVelocity <= 0) {
                wheelDecelerating = false;
            }
            else {
                wheelVelocityAtDecelerationStart = currentVelocity;
                wheelDecelerationDuration = 0;
            }
        }
        setWheel(newMode.wheel());
    }

    public void stopCommands() {
        updateMoves();
        mover.stopMoves();
        stopWheelDown();
        stopWheelUp();
        stopWheelLeft();
        stopWheelRight();
        wheelDecelerating = false;
        releaseAll();
    }

    @Override
    public void modeTimedOut() {
        // No op.
    }

    @Override
    public void mouseMoved(int x, int y) {
        mover.moved(x, y);
    }

}
