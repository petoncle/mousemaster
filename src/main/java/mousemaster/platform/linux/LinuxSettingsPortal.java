package mousemaster.platform.linux;

import mousemaster.platform.linux.DbusConnection.DbusException;
import mousemaster.platform.linux.DbusConnection.Message;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class LinuxSettingsPortal {

    private record Setting(String namespace, String name) {
    }

    private static final Logger logger = LoggerFactory.getLogger(LinuxSettingsPortal.class);

    private static final String appearanceNamespace = "org.freedesktop.appearance";
    static final String desktopInterfaceNamespace = "org.gnome.desktop.interface";
    static final String inputSourcesNamespace = "org.gnome.desktop.input-sources";
    static final String mouseNamespace = "org.gnome.desktop.peripherals.mouse";
    private static final String settingsInterface = "org.freedesktop.portal.Settings";
    private static final int preferDark = 1;
    private static final Duration defaultCaretFlashTime = Duration.ofSeconds(1);

    private final DbusConnection connection = DbusConnection.openSessionBus();
    private final Map<Setting, Object> valueBySetting = new HashMap<>();
    private final int readAllSerial;
    private boolean replyHandled;

    LinuxSettingsPortal() {
        connection.addSignalListener(settingsInterface, "SettingChanged", this::settingChanged);
        // We do not wait for the reply. A desktop without these settings can take long to send it.
        readAllSerial = connection.startCall("org.freedesktop.portal.Desktop",
                "/org/freedesktop/portal/desktop", settingsInterface, "ReadAll", "as",
                List.of(appearanceNamespace, desktopInterfaceNamespace, inputSourcesNamespace,
                        mouseNamespace));
    }

    private void settingChanged(Message message) {
        List<Object> arguments = message.body();
        valueBySetting.put(
                new Setting((String) arguments.get(0), (String) arguments.get(1)),
                arguments.get(2));
    }

    void update() {
        connection.dispatchMessages();
        readReply();
    }

    void waitForSettings() {
        update();
        Instant endTime = Instant.now().plus(DbusConnection.replyTimeout);
        try {
            while (!replyHandled) {
                connection.waitForMessages(endTime);
                readReply();
            }
        }
        catch (DbusException e) {
            logger.info("The settings of the desktop are late: " + e.getMessage());
        }
    }

    private void readReply() {
        if (replyHandled || !connection.hasReply(readAllSerial))
            return;
        replyHandled = true;
        try {
            Map<?, ?> valueByNameByNamespace = (Map<?, ?>) connection.waitForReply(readAllSerial,
                    Instant.now()).getFirst();
            valueByNameByNamespace.forEach((namespace, valueByName) ->
                    ((Map<?, ?>) valueByName).forEach((name, value) -> valueBySetting.putIfAbsent(
                            new Setting((String) namespace, (String) name), value)));
        }
        catch (DbusException e) {
            logger.info("The desktop shares no settings: " + e.getMessage());
        }
    }

    /** Null when the desktop does not share the setting. */
    Object value(String namespace, String name) {
        return valueBySetting.get(new Setting(namespace, name));
    }

    boolean osThemeDark() {
        return Integer.valueOf(preferDark).equals(value(appearanceNamespace, "color-scheme"));
    }

    Duration caretFlashTime() {
        if (Boolean.FALSE.equals(value(desktopInterfaceNamespace, "cursor-blink")))
            return Duration.ZERO;
        return value(desktopInterfaceNamespace, "cursor-blink-time") instanceof Integer millis ?
                Duration.ofMillis(millis) : defaultCaretFlashTime;
    }

}
