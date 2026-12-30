package mousemaster.platform.linux;

import mousemaster.platform.linux.WaylandConnection.EventListener;
import mousemaster.platform.linux.WaylandWindowSystem.Output;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;

import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The compositor tells the position of the cursor only to a program that captures the cursor. It
 * tells no position while an app hides the cursor, or when the graphics card does not draw the
 * cursor. Transparent windows then cover the screens until the mouse enters one.
 */
final class WaylandMousePositionReader implements LinuxMousePositionReader {

    private static final int createSourceRequest = 0;
    private static final int destroyRequest = 0;
    private static final int createCursorSessionRequest = 1;
    private static final int enterEvent = 0;
    private static final int leaveEvent = 1;
    private static final int positionEvent = 2;

    private final WaylandWindowSystem windowSystem;
    private final WaylandConnection connection;
    private final int sourceManager;
    private final int captureManager;
    private final WaylandSeat seat;
    private final Map<Output, CursorSession> cursorSessionByOutput = new HashMap<>();
    /** Null when the compositor tells no position. */
    private CursorSession cursorSession;

    WaylandMousePositionReader(WaylandWindowSystem windowSystem, WaylandSeat seat) {
        this.windowSystem = windowSystem;
        this.seat = seat;
        connection = windowSystem.connection();
        captureManager = connection.hasGlobal("ext_image_copy_capture_manager_v1") ?
                connection.bind("ext_image_copy_capture_manager_v1", 1, EventListener.none) :
                WaylandConnection.noObject;
        sourceManager = captureManager == WaylandConnection.noObject ?
                WaylandConnection.noObject :
                connection.bind("ext_output_image_capture_source_manager_v1", 1,
                        EventListener.none);
    }

    private final class CursorSession {

        private final Output output;
        private final int object;
        private boolean cursorShowing;
        private int x;
        private int y;

        CursorSession(Output output) {
            this.output = output;
            int source = connection.newObject(EventListener.none);
            connection.request(sourceManager, createSourceRequest, source, output.object());
            object = connection.newObject(this::cursorSessionEvent);
            connection.request(captureManager, createCursorSessionRequest, object, source,
                    seat.pointer());
            connection.destroy(source, destroyRequest);
        }

        private void cursorSessionEvent(int eventCode, ByteBuffer arguments) {
            switch (eventCode) {
                case enterEvent -> cursorShowing = true;
                case leaveEvent -> cursorShowing = false;
                case positionEvent -> {
                    x = arguments.getInt();
                    y = arguments.getInt();
                }
            }
            // The image of the cursor can be on two screens, but its hotspot is on one of them.
            if (cursorShowing && x >= 0 && y >= 0 && windowSystem.outputs().contains(output) &&
                x < windowSystem.screen(output).rectangle().width() &&
                y < windowSystem.screen(output).rectangle().height())
                cursorSession = this;
            else if (cursorSession == this)
                cursorSession = null;
        }

    }

    @Override
    public boolean disturbsDesktop() {
        return cursorSession == null;
    }

    @Override
    public Point readMousePosition() {
        if (captureManager == WaylandConnection.noObject)
            return windowSystem.readMousePositionWithWindows(seat);
        for (Output output : windowSystem.outputs())
            cursorSessionByOutput.computeIfAbsent(output, CursorSession::new);
        // A screen can go while we wait.
        connection.waitForReplies();
        for (Output output : List.copyOf(cursorSessionByOutput.keySet()))
            if (!windowSystem.outputs().contains(output)) {
                CursorSession goneCursorSession = cursorSessionByOutput.remove(output);
                connection.destroy(goneCursorSession.object, destroyRequest);
                if (cursorSession == goneCursorSession)
                    cursorSession = null;
            }
        if (cursorSession == null)
            return windowSystem.readMousePositionWithWindows(seat);
        Rectangle screenRectangle = windowSystem.screen(cursorSession.output).rectangle();
        return new Point(screenRectangle.x() + cursorSession.x,
                screenRectangle.y() + cursorSession.y);
    }

}
