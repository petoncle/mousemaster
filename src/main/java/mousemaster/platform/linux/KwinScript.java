package mousemaster.platform.linux;

import mousemaster.platform.linux.DbusConnection.Message;
import mousemaster.screen.Point;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

final class KwinScript implements LinuxMousePositionReader {

    static final String kwinService = "org.kde.KWin";
    private static final String scriptingInterface = "org.kde.kwin.Scripting";
    private static final String name = "mousemaster";
    private static final String script = """
            function soon(send) {
                const timer = new QTimer();
                timer.interval = 5;
                timer.singleShot = true;
                timer.timeout.connect(send);
                return () => {
                    if (!timer.active)
                        timer.start();
                };
            }
            function sendMousePosition() {
                callDBus("%1$s", "/", "mousemaster.KwinScript", "mouseMoved",
                        workspace.cursorPos.x, workspace.cursorPos.y);
            }
            workspace.cursorPosChanged.connect(soon(sendMousePosition));

            function onCurrentDesktop(window) {
                // Newer versions of KWin have a current desktop for each screen.
                const currentDesktop = workspace.currentDesktopForScreen ?
                        workspace.currentDesktopForScreen(window.output) :
                        workspace.currentDesktop;
                return (window.desktops.length == 0 ||
                        window.desktops.includes(currentDesktop)) &&
                       (window.activities.length == 0 ||
                        window.activities.includes(workspace.currentActivity));
            }
            // KWin tells other programs that it shows the desktop, but not its scripts.
            function sendWindows() {
                callDBus("org.kde.KWin", "/KWin", "org.freedesktop.DBus.Properties", "Get",
                        "org.kde.KWin", "showingDesktop", sendShownWindows);
            }
            function sendShownWindows(showingDesktop) {
                const windows = [];
                for (const window of workspace.stackingOrder) {
                    // KWin keeps a closed window until its animation ends.
                    if (window.deleted || window.hidden || window.minimized ||
                        window.desktopWindow || !onCurrentDesktop(window) ||
                        showingDesktop && !window.dock)
                        continue;
                    const active = window.active && (window.normalWindow || window.dialog ||
                                                     window.utility);
                    const values = ["" + window.internalId, window.pid, window.caption, active];
                    for (const rectangle of [window.frameGeometry, window.clientGeometry,
                                             window.bufferGeometry])
                        values.push(rectangle.x, rectangle.y, rectangle.width, rectangle.height);
                    windows.push(values);
                }
                callDBus("%1$s", "/", "mousemaster.KwinScript", "windowsChanged", windows);
            }
            const sendWindowsSoon = soon(sendWindows);
            function watch(window) {
                for (const signal of [window.frameGeometryChanged, window.minimizedChanged,
                                      window.hiddenChanged, window.hiddenByShowDesktopChanged,
                                      window.stackingOrderChanged, window.captionChanged,
                                      window.desktopsChanged, window.activitiesChanged])
                    signal.connect(sendWindowsSoon);
                sendWindowsSoon();
            }
            workspace.stackingOrder.forEach(watch);
            workspace.windowAdded.connect(watch);
            for (const signal of [workspace.windowRemoved, workspace.windowActivated,
                                  workspace.currentDesktopChanged,
                                  workspace.currentActivityChanged])
                signal.connect(sendWindowsSoon);

            sendMousePosition();
            sendWindows();
            """;

    private final DbusConnection connection;
    private final WaylandWindowSystem windowSystem;
    private final LinuxCompositorWindowReader windowReader;
    private Point logicalMousePosition;

    KwinScript(DbusConnection connection, WaylandWindowSystem windowSystem,
               LinuxCompositorWindowReader windowReader) {
        this.connection = connection;
        this.windowSystem = windowSystem;
        this.windowReader = windowReader;
        connection.setCallListener(this::callReceived);
        unload();
        try {
            Path scriptPath = Files.createTempFile("mousemaster-kwin", ".js");
            Files.writeString(scriptPath, script.formatted(connection.uniqueName()));
            int id = (Integer) connection.call(kwinService, "/Scripting", scriptingInterface,
                    "loadScript", "ss", scriptPath.toString(), name).getFirst();
            connection.call(kwinService, "/Scripting/Script" + id, "org.kde.kwin.Script", "run",
                    "");
            Files.delete(scriptPath);
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    void unload() {
        connection.call(kwinService, "/Scripting", scriptingInterface, "unloadScript", "s", name);
    }

    @SuppressWarnings("unchecked")
    private void callReceived(Message message) {
        List<Object> arguments = message.body();
        if (message.member().equals("mouseMoved"))
            logicalMousePosition = new Point(((Number) arguments.get(0)).doubleValue(),
                    ((Number) arguments.get(1)).doubleValue());
        else if (message.member().equals("windowsChanged"))
            windowReader.read((List<List<?>>) arguments.getFirst());
    }

    @Override
    public Point readMousePosition() {
        connection.dispatchMessages();
        Instant endTime = Instant.now().plus(DbusConnection.replyTimeout);
        while (logicalMousePosition == null)
            connection.waitForMessages(endTime);
        return windowSystem.pixelPoint(logicalMousePosition,
                windowSystem.nearestOutput(logicalMousePosition));
    }

}
