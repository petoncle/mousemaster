package mousemaster.platform.linux;

import mousemaster.platform.ActiveAppFinder;
import mousemaster.platform.App;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

final class LinuxActiveAppFinder implements ActiveAppFinder {

    private static final Logger logger = LoggerFactory.getLogger(LinuxActiveAppFinder.class);

    private final LinuxDesktop desktop;
    private LinuxActiveWindow lastWindow;
    private App lastApp;

    LinuxActiveAppFinder(LinuxDesktop desktop) {
        this.desktop = desktop;
    }

    @Override
    public App activeApp() {
        LinuxActiveWindow window = desktop.activeWindow();
        if (Objects.equals(window, lastWindow))
            return lastApp;
        lastWindow = window;
        App app = window == null ? null :
                  window.processId() != null ? app(window.processId()) :
                  window.appId() == null ? null : new App(window.appId());
        if (!Objects.equals(app, lastApp))
            logger.debug("Detected active app change from " + lastApp + " to " + app);
        lastApp = app;
        return app;
    }

    private static App app(int processId) {
        Path processDirectory = Path.of("/proc", String.valueOf(processId));
        try {
            String executableName = executableName(processDirectory);
            // The kernel keeps 15 bytes of the name. The last character can be incomplete.
            String processName = new String(Files.readAllBytes(processDirectory.resolve("comm")),
                    StandardCharsets.UTF_8).strip().replace("\ufffd", "");
            String[] arguments =
                    new String(Files.readAllBytes(processDirectory.resolve("cmdline")),
                            StandardCharsets.UTF_8).split("\0");
            // The executable of a script is its interpreter, and the one of a Windows app is Wine.
            // The process has the name of the script or of the Windows app.
            // The options of the interpreter come before the script.
            if (executableName == null || !executableName.startsWith(processName))
                for (String argument : arguments) {
                    String fileName = argument.substring(
                            Math.max(argument.lastIndexOf('/'), argument.lastIndexOf('\\')) + 1);
                    if (fileName.startsWith(processName))
                        return new App(fileName);
                }
            return new App(executableName == null ? processName : executableName);
        }
        catch (IOException e) {
            return null;
        }
    }

    /** Null for an app that hides its executable, such as a password manager or an app of root. */
    private static String executableName(Path processDirectory) throws IOException {
        try {
            // The kernel adds " (deleted)" when an update replaced the executable.
            return Files.readSymbolicLink(processDirectory.resolve("exe")).getFileName()
                        .toString().replace(" (deleted)", "");
        }
        catch (AccessDeniedException e) {
            return null;
        }
    }

}
