package mousemaster.platform.macos;

import com.sun.jna.NativeLibrary;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyRedactor;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.macro.MacroMoveDestination;
import mousemaster.macro.ResolvedKeyMacroMove;
import mousemaster.macro.ResolvedMacroMove;
import mousemaster.macro.StringMacroMove;
import mousemaster.platform.KeyboardController;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class MacosKeyboardController implements KeyboardController {

    private static final Logger logger =
            LoggerFactory.getLogger(MacosKeyboardController.class);

    private static final ObjectiveC objectiveC = ObjectiveC.INSTANCE;
    private static final Pointer keyRepeatDelay = objectiveC.sel_registerName("keyRepeatDelay");
    private static final Pointer keyRepeatInterval =
            objectiveC.sel_registerName("keyRepeatInterval");
    private static final Duration maxWaitDurationForHidEvent = Duration.ofMillis(200);
    /** The key hook knows an event by its virtual key code, and a modifier by its flag: Caps
     *  Lock has none. */
    private static final Set<MacosHidUsage> hidUsagesSeenByKeyHook = EnumSet.copyOf(
            MacosHidUsage.byVirtualKeyCode.values().stream()
                                          .filter(hidUsage -> hidUsage != MacosHidUsage.capslock)
                                          .toList());

    public KeyboardLayout activeKeyboardLayout;
    public KeyRedactor keyRedactor;
    public boolean keyHookInstalled;

    private final List<ResolvedMacroMove> sendInputQueue = new ArrayList<>();
    private final Set<Key> earlyReleasedQueuedKeys = new HashSet<>();
    private final Set<MacosHidUsage> pressedHidUsages = new HashSet<>();
    /** The OS gets an HID event of the virtual keyboard up to 15 ms later than a click sent at
     *  the same time. */
    private final List<HidEvent> pendingHidEvents = new ArrayList<>();
    private int hidSystemConnect;

    private record HidEvent(Key key, MacosHidUsage hidUsage, boolean press, long sendTime) {
    }

    @Override
    public void reset() {
        sendInputQueue.clear();
        earlyReleasedQueuedKeys.clear();
    }

    /** The OS repeats a key that the virtual keyboard holds. */
    @Override
    public void sendMovesInOrder(List<ResolvedMacroMove> moves, boolean startRepeat) {
        sendInputQueue.addAll(moves);
    }

    @Override
    public boolean keyEventsForOsPending() {
        return !sendInputQueue.isEmpty() || !pendingHidEvents.isEmpty();
    }

    public void hidEventReachedOs(MacosHidUsage hidUsage, boolean press) {
        for (HidEvent pendingHidEvent : pendingHidEvents) {
            if (pendingHidEvent.hidUsage() == hidUsage && pendingHidEvent.press() == press) {
                pendingHidEvents.remove(pendingHidEvent);
                return;
            }
        }
    }

    @Override
    public void keyPressedNotEaten(Key key) {
    }

    @Override
    public void keyReleasedNotEaten(Key key) {
    }

    @Override
    public void recordEarlyReleaseForQueuedPress(Key key) {
        for (ResolvedMacroMove move : sendInputQueue) {
            if (move instanceof ResolvedKeyMacroMove keyMove &&
                keyMove.press() && keyMove.key().equals(key) &&
                keyMove.destination() == MacroMoveDestination.OS) {
                earlyReleasedQueuedKeys.add(key);
                return;
            }
        }
    }

    /** Re-pressing the key means it is held after all, so the queued press stands. */
    @Override
    public void clearEarlyReleaseForQueuedPress(Key key) {
        earlyReleasedQueuedKeys.remove(key);
    }

    @Override
    public Duration keyRepeatDelay() {
        return Duration.ofNanos((long) (ObjectiveC.ReturningDouble.INSTANCE.objc_msgSend(
                objectiveC.objc_getClass("NSEvent"), keyRepeatDelay) * 1e9));
    }

    @Override
    public Duration keyRepeatInterval() {
        return Duration.ofNanos((long) (ObjectiveC.ReturningDouble.INSTANCE.objc_msgSend(
                objectiveC.objc_getClass("NSEvent"), keyRepeatInterval) * 1e9));
    }

    @Override
    public void update(double delta) {
        sendQueuedMoves();
        long now = System.nanoTime();
        while (!pendingHidEvents.isEmpty() && now - pendingHidEvents.getFirst().sendTime() >
                                              maxWaitDurationForHidEvent.toNanos()) {
            HidEvent pendingHidEvent = pendingHidEvents.removeFirst();
            logger.debug("Gave up waiting for the key hook to see " +
                         (pendingHidEvent.press() ? "+" : "-") +
                         keyRedactor.key(pendingHidEvent.key()));
        }
    }

    public void sendQueuedMoves() {
        for (ResolvedMacroMove move : sendInputQueue)
            send(move);
        sendInputQueue.clear();
    }

    private void send(ResolvedMacroMove move) {
        if (move instanceof StringMacroMove stringMove) {
            type(stringMove.string());
            return;
        }
        ResolvedKeyMacroMove keyMove = (ResolvedKeyMacroMove) move;
        send(keyMove.key(), keyMove.press());
        // The user released the key while its press was still queued, so send the release
        // too: the key is tapped instead of left held down.
        if (keyMove.press() && earlyReleasedQueuedKeys.remove(keyMove.key()))
            send(keyMove.key(), false);
    }

    /**
     * The virtual keyboard carries HID usages, which have no character, so typed text
     * goes out as Unicode Core Graphics events instead.
     */
    private void type(String string) {
        logger.trace("Typing " + string);
        for (int i = 0; i < string.length(); i++) {
            char[] characters = { string.charAt(i) };
            post(characters, true);
            post(characters, false);
        }
    }

    private void post(char[] characters, boolean press) {
        Pointer event = CoreGraphics.INSTANCE.CGEventCreateKeyboardEvent(null, (short) 0,
                press);
        CoreGraphics.INSTANCE.CGEventKeyboardSetUnicodeString(event, characters.length,
                characters);
        CoreGraphics.INSTANCE.CGEventPost(CoreGraphics.hidEventTap, event);
        CoreFoundation.INSTANCE.CFRelease(event);
    }

    /** CGEventSourceFlagsState gives the state up to 20 ms after IOHIDSetModifierLockState. */
    public boolean capslockOn() {
        byte[] state = new byte[1];
        return IOKit.INSTANCE.IOHIDGetModifierLockState(hidSystemConnect(),
                IOKit.capslockStateSelector, state) == 0 && state[0] != 0;
    }

    /**
     * The state the caps lock usage would set if the keyboard it came from had a led, which
     * only the physical keyboard has. Releasing it changes nothing, as on a real keyboard.
     */
    private boolean setCapslock(boolean press) {
        int connect = hidSystemConnect();
        if (connect == 0)
            return false;
        byte[] state = new byte[1];
        if (!press || IOKit.INSTANCE.IOHIDGetModifierLockState(connect,
                IOKit.capslockStateSelector, state) != 0)
            return true;
        logger.debug("Turning caps lock " + (state[0] == 0 ? "on" : "off"));
        int result = IOKit.INSTANCE.IOHIDSetModifierLockState(connect,
                IOKit.capslockStateSelector, (byte) (state[0] == 0 ? 1 : 0));
        if (result != 0)
            logger.debug("Unable to set the caps lock state, IOHIDSetModifierLockState " +
                         "returned " + result);
        return true;
    }

    private int hidSystemConnect() {
        if (hidSystemConnect != 0)
            return hidSystemConnect;
        Pointer matching = IOKit.INSTANCE.IOServiceMatching("IOHIDSystem");
        int service = IOKit.INSTANCE.IOServiceGetMatchingService(0, matching);
        if (service == 0) {
            logger.debug("No IOHIDSystem service, so caps lock is sent as a usage instead");
            return 0;
        }
        IntByReference connect = new IntByReference();
        // The native image would bake in a build time value, so it is read on first use.
        int machTaskSelf = NativeLibrary.getInstance("System")
                                        .getGlobalVariableAddress("mach_task_self_")
                                        .getInt(0);
        int result = IOKit.INSTANCE.IOServiceOpen(service, machTaskSelf,
                IOKit.paramConnectType, connect);
        IOKit.INSTANCE.IOObjectRelease(service);
        if (result != 0)
            logger.debug("Unable to open IOHIDSystem, IOServiceOpen returned " + result);
        return hidSystemConnect = connect.getValue();
    }

    public void send(Key key, boolean press) {
        if (key.equals(Key.capslock) && setCapslock(press))
            return;
        MacosHidUsage hidUsage =
                MacosHidUsage.hidUsageFromKey(key, activeKeyboardLayout);
        if (hidUsage == null) {
            logger.debug("Unable to map key " + key + " to a hid usage using " +
                         activeKeyboardLayout);
            return;
        }
        Driverkit.DKEvent event = new Driverkit.DKEvent();
        event.value = press ? 1 : 0;
        event.page = MacosHidUsage.keyboardPage;
        event.code = hidUsage.usage;
        int result = Driverkit.INSTANCE.send_key(event);
        if (result != 0) {
            logger.debug("Unable to send " + (press ? "+" : "-") +
                         keyRedactor.key(key) +
                         ", send_key returned " + result);
            return;
        }
        boolean pressedHidUsagesChanged = press ? pressedHidUsages.add(hidUsage) :
                pressedHidUsages.remove(hidUsage);
        // The virtual keyboard sends an event only for a press or a release that changes its state.
        // Secure keyboard entry hides the keys from the key hook, but not the modifiers.
        if (keyHookInstalled && pressedHidUsagesChanged &&
            hidUsagesSeenByKeyHook.contains(hidUsage) &&
            (MacosHidUsage.flagMaskByModifierKey.containsKey(key) ||
             !Carbon.INSTANCE.IsSecureEventInputEnabled()))
            pendingHidEvents.add(new HidEvent(key, hidUsage, press, System.nanoTime()));
    }

}
