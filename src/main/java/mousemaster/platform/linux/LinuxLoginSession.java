package mousemaster.platform.linux;

import mousemaster.platform.linux.DbusConnection.Message;

import java.util.List;
import java.util.Map;

final class LinuxLoginSession {

    private static final String logindService = "org.freedesktop.login1";
    private static final String userInterface = "org.freedesktop.login1.User";
    private static final String sessionInterface = "org.freedesktop.login1.Session";

    private final DbusConnection connection =
            new DbusConnection("unix:path=/run/dbus/system_bus_socket");
    private final String sessionPath;
    private boolean active;
    private boolean locked;

    LinuxLoginSession() {
        String userPath = (String) connection.call(logindService, "/org/freedesktop/login1",
                "org.freedesktop.login1.Manager", "GetUser", "u", Libc.INSTANCE.getuid())
                                             .getFirst();
        sessionPath = sessionPath(userPath);
        connection.addSignalListener(DbusConnection.propertiesInterface, "PropertiesChanged",
                this::propertiesChanged);
        active = (Boolean) property(sessionPath, sessionInterface, "Active");
        locked = (Boolean) property(sessionPath, sessionInterface, "LockedHint");
    }

    /** The display session can be a text login of the user on another console. */
    private String sessionPath(String userPath) {
        for (Object idAndPath : (List<?>) property(userPath, userInterface, "Sessions")) {
            String path = (String) ((List<?>) idAndPath).getLast();
            String seat = (String) ((List<?>) property(path, sessionInterface, "Seat")).getFirst();
            if (!seat.isEmpty() && (Boolean) property(path, sessionInterface, "Active"))
                return path;
        }
        return (String) ((List<?>) property(userPath, userInterface, "Display")).getLast();
    }

    private Object property(String objectPath, String interfaceName, String name) {
        return connection.call(logindService, objectPath, DbusConnection.propertiesInterface,
                "Get", "ss", interfaceName, name).getFirst();
    }

    private void propertiesChanged(Message message) {
        if (!sessionPath.equals(message.path()))
            return;
        Map<?, ?> changedValueByName = (Map<?, ?>) message.body().get(1);
        if (changedValueByName.containsKey("Active"))
            active = (Boolean) changedValueByName.get("Active");
        if (changedValueByName.containsKey("LockedHint"))
            locked = (Boolean) changedValueByName.get("LockedHint");
    }

    void update() {
        connection.dispatchMessages();
    }

    boolean grabPaused() {
        return !active || locked;
    }

}
