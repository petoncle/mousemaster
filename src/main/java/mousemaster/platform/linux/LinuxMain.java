package mousemaster.platform.linux;

import mousemaster.ApplicationOptions;
import mousemaster.Licenses;
import mousemaster.Mousemaster;
import mousemaster.MousemasterApplication;
import mousemaster.platform.Platform;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;

public class LinuxMain {

    static {
        System.setProperty("slf4j.internal.verbosity", "WARN");
    }

    private static final Logger logger = LoggerFactory.getLogger(LinuxMain.class);

    public static void main(String[] args) throws InterruptedException, IOException {
        // Nothing can pass a native image -Djava.library.path, so point it at its libraries.
        if (System.getProperty("org.graalvm.nativeimage.imagecode") != null) {
            String executable = ProcessHandle.current().info().command().orElseThrow();
            System.setProperty("java.library.path",
                    Path.of(executable).resolveSibling("lib").toString());
        }
        ApplicationOptions options = ApplicationOptions.parse(args);
        String cacheDirectory = System.getenv("XDG_CACHE_HOME");
        if (cacheDirectory == null || cacheDirectory.isEmpty())
            cacheDirectory = System.getProperty("user.home") + "/.cache";
        // Another user could replace the libraries that JNA unpacks into /tmp.
        MousemasterApplication.setTempDirectory(
                options.tempDirectory() != null ? options.tempDirectory() :
                        cacheDirectory + "/mousemaster");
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
                options.pauseOnError(), options.simulationKeyEvents());
        logger.info(versionText);
        if (platform == null)
            return;
        try {
            Thread.setDefaultUncaughtExceptionHandler((thread, e) ->
                    MousemasterApplication.shutdownAfterException(e, platform, false,
                            options.pauseOnError()));
            new Mousemaster(options.configurationPath(), platform,
                    options.preWarmHints(), options.keyRegurgitationEnabled()).run();
        }
        catch (Throwable e) {
            MousemasterApplication.shutdownAfterException(e, platform, false,
                    options.pauseOnError());
        }
    }

    private static Platform createPlatform(boolean multipleInstancesAllowed,
                                           boolean pauseOnError,
                                           String simulationKeyEvents) {
        try {
            return new LinuxPlatform(multipleInstancesAllowed, simulationKeyEvents);
        }
        catch (Exception e) {
            MousemasterApplication.shutdownAfterException(e, null, false, pauseOnError);
        }
        return null;
    }

}
