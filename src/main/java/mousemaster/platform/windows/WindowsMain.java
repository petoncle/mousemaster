package mousemaster.platform.windows;

import com.sun.jna.Native;
import mousemaster.ApplicationOptions;
import mousemaster.Licenses;
import mousemaster.Mousemaster;
import mousemaster.MousemasterApplication;
import mousemaster.platform.Platform;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;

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
        String versionText = MousemasterApplication.versionText();
        if (options.showVersion()) {
            System.out.println(versionText);
            return;
        }
        if (options.showLicenses()) {
            Licenses.print();
            return;
        }
        if (MousemasterApplication.librariesUnpacked)
            MousemasterApplication.setTempDirectory(
                    PackedFiles.unpack(Path.of(MousemasterApplication.tempDirectory)).toString());
        if (options.graalvmAgentRun())
            MousemasterApplication.exitAfterGraalvmAgentRun();
        Platform platform = createPlatform(options.multipleInstancesAllowed(),
                options.pauseOnError(), options.ignoreInjectedEvents(),
                options.simulationKeyEvents());
        logger.info(versionText);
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
