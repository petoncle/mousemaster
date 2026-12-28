package mousemaster.platform.linux;

import com.sun.jna.Memory;
import com.sun.jna.NativeLong;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.NativeLongByReference;
import com.sun.jna.ptr.PointerByReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;

/**
 * X11 gives a new keyboard the settings of the system. All keys come from our virtual device, so it
 * needs the settings of the user, for example from setxkbmap, xmodmap and xset.
 */
final class X11VirtualDevice {

    private static final Logger logger = LoggerFactory.getLogger(X11VirtualDevice.class);

    private static final Xlib x11 = Xlib.INSTANCE;
    private static final int deviceInfoSize = 40;
    private static final int keyboardUse = 3;
    private static final int pointerUse = 4;
    private static final int allMapComponents = 0xff;
    private static final int allCompatibilityComponents = 3;
    private static final int allNames = 0x3fff;
    private static final NativeLong allIndicators = new NativeLong(0xffffffffL);
    private static final NativeLong allControls = new NativeLong(0xf8001fffL);
    private static final Duration maxDeviceChangeDuration = Duration.ofSeconds(2);
    private static final Duration deviceChangePollInterval = Duration.ofMillis(10);

    private final Pointer display = X11WindowSystem.openDisplay();
    private final NativeLong rootWindow = x11.XDefaultRootWindow(display);
    private final NativeLong layoutProperty =
            x11.XInternAtom(display, "_XKB_RULES_NAMES", false);
    private final NativeLong naturalScrollingProperty =
            x11.XInternAtom(display, "libinput Natural Scrolling Enabled", false);
    private final Pointer userKeyboard =
            x11.XkbGetMap(display, allMapComponents, Xlib.coreKeyboard);
    private final X11WindowSystem.Property userLayout =
            X11WindowSystem.readProperty(display, rootWindow, layoutProperty, false);
    /** Null when X11 does not have the device. */
    private Integer pointerId;

    /**
     * Create this object before LinuxVirtualInputDevice. The first key of that device replaces the
     * settings of the user.
     */
    X11VirtualDevice() {
        // Right after a restart, X11 can still have the device of the process before.
        waitForDevicePresence(false);
        x11.XkbGetIndicatorMap(display, allIndicators, userKeyboard);
        x11.XkbGetCompatMap(display, allCompatibilityComponents, userKeyboard);
        x11.XkbGetNames(display, allNames, userKeyboard);
        x11.XkbGetControls(display, allControls, userKeyboard);
    }

    void copyUserSettings() {
        waitForDevicePresence(true);
        pointerId = deviceId(pointerUse);
        Integer keyboardId = deviceId(keyboardUse);
        if (keyboardId == null) {
            logger.warn("X11 does not have the device " + LinuxVirtualInputDevice.name);
            return;
        }
        userKeyboard.setShort(10, keyboardId.shortValue());
        x11.XkbSetMap(display, allMapComponents, userKeyboard);
        x11.XkbSetIndicatorMap(display, allIndicators, userKeyboard);
        x11.XkbSetCompatMap(display, allCompatibilityComponents, userKeyboard, true);
        int keyTypeCount = userKeyboard.getPointer(32).getByte(1);
        x11.XkbSetNames(display, allNames, 0, keyTypeCount, userKeyboard);
        x11.XkbSetControls(display, allControls, userKeyboard);
        if (userLayout.bytes().length != 0) {
            Memory layout = new Memory(userLayout.bytes().length);
            layout.write(0, userLayout.bytes(), 0, userLayout.bytes().length);
            x11.XChangeProperty(display, rootWindow, layoutProperty, userLayout.type(), 8,
                    Xlib.replaceProperty, layout, userLayout.bytes().length);
        }
        x11.XSync(display, false);
    }

    private void waitForDevicePresence(boolean present) {
        Instant endTime = Instant.now().plus(maxDeviceChangeDuration);
        while (((deviceId(keyboardUse) != null) != present ||
                (deviceId(pointerUse) != null) != present) && Instant.now().isBefore(endTime)) {
            try {
                Thread.sleep(deviceChangePollInterval);
            }
            catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    /** Null when X11 does not have the device. */
    private Integer deviceId(int use) {
        IntByReference deviceCount = new IntByReference();
        Pointer devices = Xi.INSTANCE.XListInputDevices(display, deviceCount);
        Integer deviceId = null;
        for (int index = 0; index < deviceCount.getValue(); index++) {
            Pointer device = devices.share((long) deviceInfoSize * index);
            if (device.getInt(28) == use &&
                device.getPointer(16).getString(0).equals(LinuxVirtualInputDevice.name))
                deviceId = device.getInt(0);
        }
        Xi.INSTANCE.XFreeDeviceList(devices);
        return deviceId;
    }

    boolean naturalScrolling() {
        if (pointerId == null)
            return false;
        PointerByReference data = new PointerByReference();
        Xi.INSTANCE.XIGetProperty(display, pointerId, naturalScrollingProperty,
                new NativeLong(0), new NativeLong(1), 0, new NativeLong(0),
                new NativeLongByReference(), new IntByReference(), new NativeLongByReference(),
                new NativeLongByReference(), data);
        // The driver of the device is not libinput.
        if (data.getValue() == null)
            return false;
        boolean naturalScrolling = data.getValue().getByte(0) == 1;
        x11.XFree(data.getValue());
        return naturalScrolling;
    }

}
