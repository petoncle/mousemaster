package mousemaster.platform.linux;

import com.sun.jna.Pointer;
import mousemaster.screen.Point;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.ByteBuffer;
import java.time.Duration;
import java.time.Instant;

final class WaylandSeat {

    private static final Logger logger = LoggerFactory.getLogger(WaylandSeat.class);

    private static final int getPointerRequest = 0;
    private static final int getKeyboardRequest = 1;
    private static final int capabilitiesEvent = 0;
    private static final int enterEvent = 0;
    private static final int keymapEvent = 0;
    private static final int repeatInfoEvent = 5;
    private static final int xkbFormat = 1;
    private static final int pointerAndKeyboard = 3;
    private static final Duration deviceTimeout = Duration.ofSeconds(5);

    private final WaylandConnection connection;
    private final int object;
    private int pointer = WaylandConnection.noObject;
    private int keyboard = WaylandConnection.noObject;
    private int capabilities;
    private XkbKeymap keymap;
    private int enteredSurface = WaylandConnection.noObject;
    private Point enterPosition;
    private LinuxKeyRepeat keyRepeat = LinuxKeyRepeat.defaultKeyRepeat;

    WaylandSeat(WaylandConnection connection) {
        this.connection = connection;
        object = connection.bind("wl_seat", 5, (eventCode, arguments) -> {
            if (eventCode == capabilitiesEvent)
                capabilitiesChanged(arguments.getInt());
        });
        // The compositor finds our virtual device a moment after we make it.
        Instant endTime = Instant.now().plus(deviceTimeout);
        while (pointer == WaylandConnection.noObject) {
            if (Instant.now().isAfter(endTime))
                throw new IllegalStateException("The desktop does not find our virtual device");
            connection.waitForReplies();
        }
        while (keymap == null)
            connection.waitForReplies();
    }

    private void capabilitiesChanged(int newCapabilities) {
        boolean pointerOrKeyboardMissing =
                (capabilities & pointerAndKeyboard) != pointerAndKeyboard;
        capabilities = newCapabilities;
        if (!pointerOrKeyboardMissing ||
            (capabilities & pointerAndKeyboard) != pointerAndKeyboard)
            return;
        // On Sway, an old pointer or keyboard gets no events after a visit to another console.
        pointer = connection.newObject(this::pointerEvent);
        connection.request(object, getPointerRequest, pointer);
        keyboard = connection.newObject(this::keyboardEvent);
        connection.request(object, getKeyboardRequest, keyboard);
    }

    private void pointerEvent(int eventCode, ByteBuffer arguments) {
        if (eventCode != enterEvent)
            return;
        // The first argument is the serial number of the event.
        enteredSurface = arguments.getInt(4);
        arguments.position(8);
        enterPosition = new Point(arguments.getInt() / 256d, arguments.getInt() / 256d);
    }

    int keyboard() {
        return keyboard;
    }

    /** The last surface of our windows that the mouse entered. */
    int enteredSurface() {
        return enteredSurface;
    }

    /** A new surface can have the id of a surface that we destroyed. */
    void clearEnteredSurface() {
        enteredSurface = WaylandConnection.noObject;
    }

    /** In the points of the surface. */
    Point enterPosition() {
        return enterPosition;
    }

    private void keyboardEvent(int eventCode, ByteBuffer arguments) {
        if (eventCode == keymapEvent) {
            int format = arguments.getInt();
            int size = arguments.getInt();
            int fileDescriptor = connection.takeFileDescriptor();
            // On Sway, the virtual keyboard of a program that types has no keymap at first.
            if (format == xkbFormat) {
                Pointer text = Libc.INSTANCE.mmap(null, size, Libc.readProtection,
                        Libc.privateMapping, fileDescriptor, 0);
                if (keymap != null)
                    keymap.dispose();
                keymap = new XkbKeymap(Xkbcommon.INSTANCE.xkb_keymap_new_from_string(
                        XkbKeymap.context, text.getString(0, "UTF-8"), Xkbcommon.textFormat, 0));
                Libc.INSTANCE.munmap(text, size);
                logger.debug("Keymap of the layouts " + keymap.layoutNames());
            }
            Libc.INSTANCE.close(fileDescriptor);
        }
        else if (eventCode == repeatInfoEvent) {
            int repeatRate = arguments.getInt();
            Duration delay = Duration.ofMillis(arguments.getInt());
            // The rate is 0 when the desktop does not repeat keys, but a mode can repeat them.
            keyRepeat = repeatRate == 0 ? LinuxKeyRepeat.defaultKeyRepeat :
                    new LinuxKeyRepeat(delay, Duration.ofSeconds(1).dividedBy(repeatRate));
        }
    }

    int object() {
        return object;
    }

    int pointer() {
        return pointer;
    }

    XkbKeymap keymap() {
        return keymap;
    }

    LinuxKeyRepeat keyRepeat() {
        return keyRepeat;
    }

}
