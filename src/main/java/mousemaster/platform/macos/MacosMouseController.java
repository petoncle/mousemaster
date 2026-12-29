package mousemaster.platform.macos;

import com.sun.jna.Pointer;
import io.qt.core.QPoint;
import io.qt.core.QRect;
import io.qt.gui.QCursor;
import io.qt.gui.QGuiApplication;
import io.qt.gui.QScreen;
import mousemaster.platform.MouseController;
import mousemaster.screen.Point;
import mousemaster.screen.ScreenManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.Set;

public class MacosMouseController implements MouseController {

    private static final Logger logger = LoggerFactory.getLogger(MacosMouseController.class);

    private static final ObjectiveC objectiveC = ObjectiveC.INSTANCE;
    private static final Pointer doubleClickInterval =
            objectiveC.sel_registerName("doubleClickInterval");
    private static final int ownProcessId = (int) ProcessHandle.current().pid();
    /**
     * TextEdit and Firefox lose one of two quick clicks held less than about 15 ms. 20 ms keeps
     * a margin.
     */
    private static final Duration minButtonHoldDuration = Duration.ofMillis(20);

    private final CoreGraphics coreGraphics = CoreGraphics.INSTANCE;
    private final Set<Integer> pressedButtons = new LinkedHashSet<>();
    private final CoreGraphics.EventTapCallback moveHookCallback = this::moveHookCallback;
    private final Pointer moveHook;
    private QPoint movedTo;
    private QPoint movedToPoint;
    private int lastPressedButton;
    private QPoint lastPressPosition;
    private long lastPressTime;
    private int clickState;

    public MacosMouseController() {
        enableHideCursorInBackground();
        moveHook = coreGraphics.CGEventTapCreate(CoreGraphics.sessionEventTap,
                CoreGraphics.headInsertEventTap, CoreGraphics.eventTapOptionListenOnly,
                1L << CoreGraphics.mouseMoved | 1L << CoreGraphics.leftMouseDragged |
                1L << CoreGraphics.rightMouseDragged | 1L << CoreGraphics.otherMouseDragged,
                moveHookCallback, null);
        if (moveHook == null) {
            logger.info("Unable to see the moves of the pointer by the user and other apps");
            return;
        }
        CoreFoundation coreFoundation = CoreFoundation.INSTANCE;
        coreFoundation.CFRunLoopAddSource(coreFoundation.CFRunLoopGetMain(),
                coreFoundation.CFMachPortCreateRunLoopSource(null, moveHook, 0),
                CoreFoundation.runLoopCommonModes);
    }

    /** The pointer only goes to whole points, every other pixel of a 2x screen: while it stays
     *  where mousemaster put it, it is on the pixel it was put on. */
    public QPoint findMousePosition() {
        QPoint position = QCursor.pos();
        return movedByOther(position) ? MacosScreens.pixelPoint(position) : movedTo;
    }

    /**
     * A move event that mousemaster posted can reach macOS after a later warp, and take the
     * pointer back for a moment. With the hook, only the moves of the user and of other apps
     * count.
     */
    private boolean movedByOther(QPoint position) {
        return movedToPoint == null || moveHook == null && !position.equals(movedToPoint);
    }

    /** Called on the loop thread, while Qt processes events. */
    private Pointer moveHookCallback(Pointer proxy, int type, Pointer event, Pointer userInfo) {
        boolean disabled = type == CoreGraphics.eventTapDisabledByTimeout ||
                           type == CoreGraphics.eventTapDisabledByUserInput;
        if (disabled)
            coreGraphics.CGEventTapEnable(moveHook, true);
        // A disabled hook can have missed a move.
        if (disabled || coreGraphics.CGEventGetIntegerValueField(event,
                CoreGraphics.eventSourceUnixProcessId) != ownProcessId) {
            movedTo = null;
            movedToPoint = null;
        }
        return event;
    }

    /**
     * A button down at the HID level that mousemaster did not press itself, which the
     * Windows mouse hook recognizes as a not injected event.
     */
    public boolean pressingPhysicalButton() {
        for (int button : new int[]{CoreGraphics.leftButton, CoreGraphics.rightButton,
                CoreGraphics.centerButton}) {
            if (!pressedButtons.contains(button) &&
                coreGraphics.CGEventSourceButtonState(CoreGraphics.hidSystemState, button))
                return true;
        }
        return false;
    }

    /** Warping bypasses pointer acceleration, so there is nothing to neutralize. */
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
        QPoint position = findMousePosition();
        double scale = MacosScreens.findActiveScreen(position).scale();
        Point movedPoint = ScreenManager.movedPoint(MacosScreens.screens(),
                new Point(position.x(), position.y()), Math.round(deltaX * scale),
                Math.round(deltaY * scale));
        moveTo(Math.round(movedPoint.x()), Math.round(movedPoint.y()));
    }

    @Override
    public void synchronousMoveTo(int x, int y) {
        moveTo(x, y);
    }

    /**
     * Warping alone leaves apps tracking the pointer unaware and does not extend a
     * selection, so the matching move event is posted too.
     */
    private void moveTo(long x, long y) {
        QPoint requested = new QPoint((int) x, (int) y);
        QPoint target = onScreen(x, y);
        movedTo = target.equals(MacosScreens.logicalPoint(requested)) ? requested :
                MacosScreens.pixelPoint(target);
        movedToPoint = target;
        CoreGraphics.CGPoint.ByValue point =
                new CoreGraphics.CGPoint.ByValue(target.x(), target.y());
        coreGraphics.CGWarpMouseCursorPosition(point);
        post(coreGraphics.CGEventCreateMouseEvent(null, moveEventType(), point,
                pressedButtons.isEmpty() ? CoreGraphics.leftButton :
                        pressedButtons.iterator().next()));
    }

    /** Warping accepts coordinates on no screen, so an off-screen target is brought back. */
    private QPoint onScreen(long x, long y) {
        QPoint target = MacosScreens.logicalPoint(new QPoint((int) x, (int) y));
        if (QGuiApplication.screenAt(target) != null)
            return target;
        QScreen screen = QGuiApplication.screenAt(
                MacosScreens.logicalPoint(findMousePosition()));
        if (screen == null)
            screen = QGuiApplication.primaryScreen();
        QRect geometry = screen.geometry();
        return new QPoint(
                Math.clamp(target.x(), geometry.left(), geometry.right()),
                Math.clamp(target.y(), geometry.top(), geometry.bottom()));
    }

    private int moveEventType() {
        if (pressedButtons.contains(CoreGraphics.leftButton))
            return CoreGraphics.leftMouseDragged;
        if (pressedButtons.contains(CoreGraphics.rightButton))
            return CoreGraphics.rightMouseDragged;
        if (pressedButtons.contains(CoreGraphics.centerButton))
            return CoreGraphics.otherMouseDragged;
        return CoreGraphics.mouseMoved;
    }

    @Override
    public void pressLeft() {
        button(CoreGraphics.leftMouseDown, CoreGraphics.leftButton, true);
    }

    @Override
    public void pressMiddle() {
        button(CoreGraphics.otherMouseDown, CoreGraphics.centerButton, true);
    }

    @Override
    public void pressRight() {
        button(CoreGraphics.rightMouseDown, CoreGraphics.rightButton, true);
    }

    @Override
    public void releaseLeft() {
        button(CoreGraphics.leftMouseUp, CoreGraphics.leftButton, false);
    }

    @Override
    public void releaseMiddle() {
        button(CoreGraphics.otherMouseUp, CoreGraphics.centerButton, false);
    }

    @Override
    public void releaseRight() {
        button(CoreGraphics.rightMouseUp, CoreGraphics.rightButton, false);
    }

    @Override
    public boolean buttonPressedTooRecently() {
        return !pressedButtons.isEmpty() &&
               System.nanoTime() - lastPressTime < minButtonHoldDuration.toNanos();
    }

    private void button(int type, int button, boolean press) {
        QPoint pointerPosition = QCursor.pos();
        QPoint position = movedByOther(pointerPosition) ? pointerPosition : movedToPoint;
        if (press) {
            pressedButtons.add(button);
            long pressTime = System.nanoTime();
            double doubleClickSeconds = ObjectiveC.ReturningDouble.INSTANCE.objc_msgSend(
                    objectiveC.objc_getClass("NSEvent"), doubleClickInterval);
            if (button == lastPressedButton && position.equals(lastPressPosition) &&
                pressTime - lastPressTime <= doubleClickSeconds * 1e9)
                clickState++;
            else
                clickState = 1;
            lastPressedButton = button;
            lastPressPosition = position;
            lastPressTime = pressTime;
        }
        else
            pressedButtons.remove(button);
        Pointer event = coreGraphics.CGEventCreateMouseEvent(null, type,
                new CoreGraphics.CGPoint.ByValue(position.x(), position.y()), button);
        coreGraphics.CGEventSetIntegerValueField(event, CoreGraphics.mouseEventClickState,
                clickState);
        post(event);
    }

    @Override
    public void wheelHorizontallyBy(boolean forward, double delta) {
        wheelBy(0, forward ? -(int) delta : (int) delta);
    }

    @Override
    public void wheelVerticallyBy(boolean forward, double delta) {
        wheelBy(forward ? -(int) delta : (int) delta, 0);
    }

    @Override
    public int wheelScrollLineCount() {
        return 0;
    }

    @Override
    public boolean scrollUnitIsPixel() {
        return true;
    }

    /** Wheel 1 is the vertical axis and wheel 2 the horizontal one, and both grow the
     * opposite way from Windows: a positive delta scrolls up and left. */
    private void wheelBy(int vertical, int horizontal) {
        if (vertical == 0 && horizontal == 0)
            return;
        post(coreGraphics.CGEventCreateScrollWheelEvent2(null,
                CoreGraphics.scrollEventUnitPixel, 2, vertical, horizontal, 0));
    }

    /** Without this property, macOS ignores CGDisplayHideCursor while another app is in front. */
    private void enableHideCursorInBackground() {
        SkyLight skyLight = SkyLight.INSTANCE;
        int connection = skyLight.SLSMainConnectionID();
        Pointer key = CoreFoundation.INSTANCE.CFStringCreateWithCString(null,
                "SetsCursorInBackground", CoreFoundation.utf8Encoding);
        skyLight.SLSSetConnectionProperty(connection, connection, key,
                CoreFoundation.INSTANCE.booleanTrue);
    }

    @Override
    public void showCursor() {
        coreGraphics.CGDisplayShowCursor(coreGraphics.CGMainDisplayID());
    }

    @Override
    public void hideCursor() {
        coreGraphics.CGDisplayHideCursor(coreGraphics.CGMainDisplayID());
    }

    /** The private CGS cursor API is inert on macOS 26, so the indicator is drawn in a window. */
    @Override
    public boolean supportsRenderAsCursor() {
        return false;
    }

    private void post(Pointer event) {
        // An event made with no source has the modifiers of the combined session state. That
        // state can get a key of the virtual keyboard after the key hook sees it.
        coreGraphics.CGEventSetFlags(event,
                coreGraphics.CGEventSourceFlagsState(CoreGraphics.hidSystemState));
        coreGraphics.CGEventPost(CoreGraphics.hidEventTap, event);
        CoreFoundation.INSTANCE.CFRelease(event);
    }

}
