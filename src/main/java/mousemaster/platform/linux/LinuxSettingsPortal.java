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
    private static final String desktopInterfaceNamespace = "org.gnome.desktop.interface";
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
                List.of(appearanceNamespace, desktopInterfaceNamespace));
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
    private Object value(String namespace, String name) {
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
