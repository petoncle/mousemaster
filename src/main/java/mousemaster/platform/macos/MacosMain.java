package mousemaster.platform.macos;

import mousemaster.ApplicationOptions;
import mousemaster.Licenses;
import mousemaster.Mousemaster;
import mousemaster.MousemasterApplication;
import mousemaster.platform.Platform;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public class MacosMain {

    static {
        System.setProperty("slf4j.internal.verbosity", "WARN");
    }

    private static final Logger logger = LoggerFactory.getLogger(MacosMain.class);

    /** Nothing can pass a native image -Djava.library.path, so point it at the bundle. */
    private static void useBundledFrameworks() {
        String executable = ProcessHandle.current().info().command().orElse(null);
        if (executable == null)
            return;
        Path frameworks =
                Path.of(executable).resolveSibling("../Frameworks").normalize();
        if (!Files.isDirectory(frameworks))
            return;
        System.setProperty("java.library.path", frameworks.toString());
        System.setProperty("jna.library.path", frameworks.toString());
    }

    public static void main(String[] args) throws InterruptedException, IOException {
        useBundledFrameworks();
        ApplicationOptions options = ApplicationOptions.parse(args);
        MousemasterApplication.setTempDirectory(options.tempDirectory());
        if (options.logLevel() != null)
            MousemasterApplication.setLogLevel(options.logLevel());
        if (options.logToFile())
            MousemasterApplication.enableLogToFile();
        String versionText = MousemasterApplication.versionText();
        if (options.showVersion()) {
            System.out.println(versionText);
            return;
        }
        if (options.showLicenses()) {
            Licenses.print();
            return;
        }
        if (options.graalvmAgentRun())
            MousemasterApplication.exitAfterGraalvmAgentRun();
        Platform platform = createPlatform(options.multipleInstancesAllowed(),
                options.pauseOnError(), options.ignoreInjectedEvents(),
                options.simulationKeyEvents());
        logger.info(versionText);
        if (platform == null)
            return;
        try {
            Thread.setDefaultUncaughtExceptionHandler((thread, e) ->
                    MousemasterApplication.shutdownAfterException(e, platform, false,
                            options.pauseOnError()));
            new Mousemaster(options.configurationPath(), platform,
                    options.preWarmHints(), options.keyRegurgitationEnabled()).run();
        } catch (Throwable e) {
            MousemasterApplication.shutdownAfterException(e, platform, false,
                    options.pauseOnError());
        }
    }

    private static Platform createPlatform(boolean multipleInstancesAllowed,
                                           boolean pauseOnError,
                                           boolean ignoreInjectedEvents,
                                           String simulationKeyEvents) {
        try {
            return new MacosPlatform(multipleInstancesAllowed, ignoreInjectedEvents, null,
                    simulationKeyEvents);
        } catch (Exception e) {
            MousemasterApplication.shutdownAfterException(e, null, false, pauseOnError);
        }
        return null;
    }

}
