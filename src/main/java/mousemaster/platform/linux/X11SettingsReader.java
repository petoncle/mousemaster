package mousemaster.platform.linux;

import com.sun.jna.NativeLong;
import com.sun.jna.Pointer;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Reads the settings that a desktop gives to the GTK apps, in the XSETTINGS format. */
final class X11SettingsReader {

    private static final Xlib x11 = Xlib.INSTANCE;
    private static final int integerType = 0;
    private static final int stringType = 1;
    private static final int colorSize = 8;

    private final Pointer display;
    private final NativeLong settingsSelection;
    private final NativeLong settingsProperty;

    X11SettingsReader(Pointer display) {
        this.display = display;
        settingsSelection = x11.XInternAtom(display,
                "_XSETTINGS_S" + x11.XDefaultScreen(display), false);
        settingsProperty = x11.XInternAtom(display, "_XSETTINGS_SETTINGS", false);
    }

    NativeLong settingsProperty() {
        return settingsProperty;
    }

    Map<String, Integer> readIntegers() {
        NativeLong settingsWindow = x11.XGetSelectionOwner(display, settingsSelection);
        if (settingsWindow.longValue() == 0)
            return Map.of();
        x11.XSelectInput(display, settingsWindow, new NativeLong(Xlib.propertyChangeMask));
        ByteBuffer settings = ByteBuffer.wrap(
                X11WindowSystem.readProperty(display, settingsWindow, settingsProperty, false)
                               .bytes());
        // The desktop did not write its settings yet.
        if (!settings.hasRemaining())
            return Map.of();
        settings.order(settings.get(0) == 0 ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
        int settingCount = settings.getInt(8);
        settings.position(12);
        Map<String, Integer> integerByName = new HashMap<>();
        for (int index = 0; index < settingCount; index++) {
            int type = settings.get();
            settings.get();
            String name = readString(settings, settings.getShort());
            // The number of the last change.
            settings.getInt();
            switch (type) {
                case integerType -> integerByName.put(name, settings.getInt());
                case stringType -> readString(settings, settings.getInt());
                default -> settings.position(settings.position() + colorSize);
            }
        }
        return integerByName;
    }

    private static String readString(ByteBuffer settings, int length) {
        byte[] bytes = new byte[length];
        settings.get(bytes);
        settings.position((settings.position() + 3) / 4 * 4);
        return new String(bytes, StandardCharsets.UTF_8);
    }

}
