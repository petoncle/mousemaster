package mousemaster.platform.windows;

import com.sun.jna.Native;
import mousemaster.ApplicationOptions;
import mousemaster.Licenses;
import mousemaster.Mousemaster;
import mousemaster.MousemasterApplication;
import mousemaster.Platform;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

public class WindowsMain {

    static {
        System.setProperty("slf4j.internal.verbosity", "WARN");
        // JNA reads it. The native image has no charset of a Windows code page, and all the
        // functions called with text that is not ASCII take UTF-16.
        System.setProperty("native.encoding", "UTF-8");
    }

    private static final Logger logger = LoggerFactory.getLogger(WindowsMain.class);

    public static void main(String[] args) throws InterruptedException, IOException {
        ApplicationOptions options = ApplicationOptions.parse(args);
        MousemasterApplication.setTempDirectory(options.tempDirectory());
        if (options.logLevel() != null)
            MousemasterApplication.setLogLevel(options.logLevel());
        if (options.logToFile())
            MousemasterApplication.enableLogToFile();
        String version;
        String commitId;
        try (InputStream versionInputStream = WindowsMain.class.getClassLoader()
                                                               .getResourceAsStream(
                                                                       "application.properties")) {
            Properties versionProp = new Properties();
            versionProp.load(versionInputStream);
            version = versionProp.getProperty("version");
            commitId = versionProp.getProperty("commitId");
        }
        if (options.showVersion()) {
            System.out.println("mousemaster v" + version + " (" + commitId + ")");
            return;
        }
        if (options.showLicenses()) {
            Licenses.print();
            return;
        }
        if (options.graalvmAgentRun()) {
            logger.info("--graalvm-agent-run flag found, exiting in 20s");
            new Thread(() -> {
                try {
                    Thread.sleep(20000);
                } catch (InterruptedException e) {
                    throw new RuntimeException(e);
                }
                System.exit(0);
            }).start();
        }
        Platform platform = createPlatform(options.multipleInstancesAllowed(),
                options.pauseOnError(), options.ignoreInjectedEvents(),
                options.simulationKeyEvents());
        logger.info("mousemaster v" + version + " (" + commitId + ")");
        if (platform == null)
            return;
        try {
            Native.setCallbackExceptionHandler((c, e) ->
                    MousemasterApplication.shutdownAfterException(e, platform, true,
                            options.pauseOnError()));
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
            return new WindowsPlatform(multipleInstancesAllowed, ignoreInjectedEvents,
                    simulationKeyEvents);
        } catch (Exception e) {
            MousemasterApplication.shutdownAfterException(e, null, false, pauseOnError);
        }
        return null;
    }

}
