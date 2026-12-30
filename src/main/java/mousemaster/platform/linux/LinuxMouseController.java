package mousemaster.platform.linux;

import mousemaster.Clock;
import mousemaster.hint.WheelNudge;
import mousemaster.platform.MouseController;
import mousemaster.screen.Point;
import mousemaster.screen.Screen;
import mousemaster.screen.ScreenManager;

import java.time.Duration;
import java.time.Instant;

final class LinuxMouseController implements MouseController {

    /** Some apps lose the second of two quick clicks when the first one is shorter. */
    private static final Duration minButtonHoldDuration = Duration.ofMillis(20);
    /** We see an event of a mouse before the desktop moves the cursor. */
    private static final Duration maxCursorDelay = Duration.ofMillis(100);
    private static final Duration mouseRestDuration = Duration.ofMillis(50);
    private static final Duration maxMenuOpeningDuration = Duration.ofSeconds(1);
    /** KDE and Hyprland tell the mouse position in whole points, which can have several pixels. */
    private static final int maxRoundingPixelCount = 3;
    /** A relative move of this length leaves a screen from its edge, also when it is slowed. */
    private static final int screenCrossingUnitCount = 8;

    private final Clock clock;
    private final LinuxVirtualInputDevice virtualDevice;
    private final LinuxPhysicalInput physicalInput;
    private final LinuxDesktop desktop;
    private final LinuxWindowSystem windowSystem;
    private final LinuxMousePositionReader positionReader;
    private Point position;
    private Instant lastReadTime;
    private Instant lastMoveTime;
    private Instant lastPressTime;
    private int verticalUnitCountSinceNotch;
    private int horizontalUnitCountSinceNotch;

    LinuxMouseController(Clock clock, LinuxVirtualInputDevice virtualDevice,
                         LinuxPhysicalInput physicalInput, LinuxDesktop desktop) {
        this.clock = clock;
        this.virtualDevice = virtualDevice;
        this.physicalInput = physicalInput;
        this.desktop = desktop;
        windowSystem = desktop.windowSystem();
        positionReader = desktop.mousePositionReader();
        lastMoveTime = clock.now();
        lastReadTime = lastMoveTime;
    }

    /** After our own move, the mouse is where we put it. The desktop moves it a moment later. */
    Point findMousePosition() {
        Instant now = clock.now();
        Instant lastPointerEventTime = physicalInput.lastPointerEventTime();
        boolean movedByUser = !lastPointerEventTime.isBefore(lastMoveTime);
        boolean positionStale;
        if (positionReader.disturbsDesktop())
            positionStale = movedByUser && lastReadTime.isBefore(lastPointerEventTime) &&
                            !virtualDevice.anyButtonPressed() &&
                            !physicalInput.pressingPhysicalButton();
        else {
            boolean movedOrReadRecently = now.isBefore(lastMoveTime.plus(maxCursorDelay)) ||
                                          now.isBefore(lastReadTime.plus(maxCursorDelay));
            positionStale = !movedOrReadRecently || movedByUser && lastReadTime.isBefore(
                    lastPointerEventTime.plus(maxCursorDelay));
        }
        if (position == null || positionStale) {
            lastReadTime = now;
            Point readPosition = positionReader.readMousePosition();
            if (readPosition == null) {
                if (position == null)
                    position = windowSystem.screens().iterator().next().rectangle().center();
            }
            else if (position == null || movedByUser ||
                     Math.abs(readPosition.x() - position.x()) > maxRoundingPixelCount ||
                     Math.abs(readPosition.y() - position.y()) > maxRoundingPixelCount)
                position = readPosition;
        }
        return position;
    }

    Point findRestingOrLastMousePosition(boolean indicatorEnabled) {
        boolean mouseResting = physicalInput.lastPointerEventTime().plus(mouseRestDuration)
                                            .isBefore(clock.now());
        return !positionReader.disturbsDesktop() || indicatorEnabled && mouseResting ?
                findMousePosition() : position;
    }

    @Override
    public void beginMove() {
    }

    @Override
    public void endMove() {
    }

    @Override
    public void moveBy(boolean xForward, double dx, boolean yForward, double dy) {
        long deltaX = (long) dx * (xForward ? 1 : -1);
        long deltaY = (long) dy * (yForward ? 1 : -1);
        if (deltaX == 0 && deltaY == 0)
            return;
        Point mousePosition = findMousePosition();
        double scale = ScreenManager.nearestScreenContaining(windowSystem.screens(),
                mousePosition.x(), mousePosition.y()).scale();
        moveTo(ScreenManager.movedPoint(windowSystem.screens(), mousePosition,
                Math.round(deltaX * scale), Math.round(deltaY * scale)));
    }

    @Override
    public void synchronousMoveTo(int x, int y) {
        moveTo(new Point(x, y));
    }

    private void moveTo(Point point) {
        Screen screen = ScreenManager.nearestScreenContaining(windowSystem.screens(), point.x(),
                point.y());
        if (desktop.positionCoversOnlyPointerScreen())
            crossToScreen(screen, point);
        position = screen.rectangle().nearestPixel(Math.round(point.x()), Math.round(point.y()));
        lastMoveTime = clock.now();
        // A desktop that rounds the position would round the middle of a pixel to the next pixel.
        Point pixelPoint = new Point(position.x() + 0.25, position.y() + 0.25);
        if (desktop.positionCoversOnlyPointerScreen())
            sendPositionInOrder(windowSystem.positionInScreen(pixelPoint));
        else
            sendPositionInOrder(windowSystem.positionInAllScreens(pixelPoint));
    }

    private void crossToScreen(Screen screen, Point point) {
        Point pointerPosition = findMousePosition();
        Screen pointerScreen = ScreenManager.nearestScreenContaining(windowSystem.screens(),
                pointerPosition.x(), pointerPosition.y());
        if (pointerScreen.equals(screen))
            return;
        Point edgePixel = pointerScreen.rectangle().nearestPixel(Math.round(point.x()),
                Math.round(point.y()));
        sendPositionInOrder(windowSystem.positionInScreen(
                new Point(edgePixel.x() + 0.25, edgePixel.y() + 0.25)));
        virtualDevice.sendRelativeMoveInOrder(
                (int) Math.signum(point.x() - edgePixel.x()) * screenCrossingUnitCount,
                (int) Math.signum(point.y() - edgePixel.y()) * screenCrossingUnitCount);
    }

    /** From 0 to 1 over the screens. */
    private void sendPositionInOrder(Point position) {
        virtualDevice.sendPositionInOrder(
                (int) Math.round(position.x() * LinuxVirtualInputDevice.axisSize),
                (int) Math.round(position.y() * LinuxVirtualInputDevice.axisSize));
    }

    @Override
    public void pressLeft() {
        press(EvdevDevice.leftButton);
    }

    @Override
    public void pressMiddle() {
        press(EvdevDevice.middleButton);
    }

    @Override
    public void pressRight() {
        press(EvdevDevice.rightButton);
    }

    private void press(int buttonCode) {
        lastPressTime = clock.now();
        virtualDevice.sendButtonInOrder(buttonCode, true);
    }

    @Override
    public void releaseLeft() {
        release(EvdevDevice.leftButton);
    }

    @Override
    public void releaseMiddle() {
        release(EvdevDevice.middleButton);
    }

    @Override
    public void releaseRight() {
        release(EvdevDevice.rightButton);
    }

    private void release(int buttonCode) {
        virtualDevice.sendButtonInOrder(buttonCode, false);
    }

    boolean menuMayBeOpening() {
        return lastPressTime != null &&
               clock.now().isBefore(lastPressTime.plus(maxMenuOpeningDuration));
    }

    @Override
    public boolean buttonPressedTooRecently() {
        return virtualDevice.anyButtonPressed() &&
               clock.now().isBefore(lastPressTime.plus(minButtonHoldDuration));
    }

    @Override
    public void wheelHorizontallyBy(boolean forward, double delta) {
        int unitCount = forward == desktop.naturalScrolling() ? -(int) delta : (int) delta;
        int unitCountSinceNotch = horizontalUnitCountSinceNotch + unitCount;
        horizontalUnitCountSinceNotch = unitCountSinceNotch % WheelNudge.notchUnitCount;
        virtualDevice.sendWheelInOrder(true, unitCountSinceNotch / WheelNudge.notchUnitCount,
                unitCount);
    }

    @Override
    public void wheelVerticallyBy(boolean forward, double delta) {
        // A positive wheel value scrolls up in the kernel.
        int unitCount = forward == desktop.naturalScrolling() ? (int) delta : -(int) delta;
        int unitCountSinceNotch = verticalUnitCountSinceNotch + unitCount;
        verticalUnitCountSinceNotch = unitCountSinceNotch % WheelNudge.notchUnitCount;
        virtualDevice.sendWheelInOrder(false, unitCountSinceNotch / WheelNudge.notchUnitCount,
                unitCount);
    }

    @Override
    public int wheelScrollLineCount() {
        return 3;
    }

    @Override
    public boolean scrollUnitIsPixel() {
        return false;
    }

    @Override
    public void showCursor() {
    }

    @Override
    public void hideCursor() {
    }

    @Override
    public boolean supportsRenderAsCursor() {
        return false;
    }

}
