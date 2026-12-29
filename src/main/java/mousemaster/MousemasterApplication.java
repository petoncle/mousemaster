package mousemaster;

import ch.qos.logback.classic.AsyncAppender;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.encoder.PatternLayoutEncoder;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.FileAppender;
import ch.qos.logback.core.OutputStreamAppender;
import mousemaster.platform.Platform;
import org.slf4j.LoggerFactory;
import org.slf4j.bridge.SLF4JBridgeHandler;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.Iterator;
import java.util.Properties;
import java.util.Scanner;
import java.util.logging.LogManager;
import java.util.zip.GZIPInputStream;

public class MousemasterApplication {

    private static final Logger logger;
    private static final int extractRetryCount = 100;
    private static final Duration extractRetryDelay = Duration.ofMillis(50);
    public static String tempDirectory;
    /** The launcher of mousemaster.exe has unpacked the libraries and the OCR models in the temp
     *  directory. */
    public static final boolean librariesUnpacked = Os.windows &&
            System.getProperty("org.graalvm.nativeimage.imagecode") != null;
    private static int modeColumnWidth;

    static {
        System.setProperty("slf4j.internal.verbosity", "WARN");
        logger = (Logger) LoggerFactory.getLogger(MousemasterApplication.class);
        // QtJambi uses JUL. We want it bridged with slf4j.
        LogManager.getLogManager().reset();
        SLF4JBridgeHandler.install();
    }

    public static void setTempDirectory(String tempDirectory) {
        if (tempDirectory != null)
            MousemasterApplication.tempDirectory = tempDirectory;
        else {
            if (Os.windows) {
                boolean userNameIsAscii =
                        System.getProperty("user.name").matches("[\\x00-\\x7F]+");
                if (!userNameIsAscii) {
                    // https://github.com/oracle/graal/issues/8095
                    MousemasterApplication.tempDirectory = "mousemaster-temp";
                }
            }
        }
        if (MousemasterApplication.tempDirectory == null)
            MousemasterApplication.tempDirectory =
                    System.getProperty("java.io.tmpdir") + "mousemaster-" +
                    System.getProperty("user.name").hashCode();
        System.setProperty("jna.tmpdir", MousemasterApplication.tempDirectory + "/jna");
    }

    /** The build gzips the large resources; an IDE build of the classes directory leaves them raw. */
    public static InputStream resourceStream(String resourcePath) {
        if (librariesUnpacked && Files.exists(extractPath(resourcePath))) {
            try {
                return Files.newInputStream(extractPath(resourcePath));
            }
            catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        ClassLoader classLoader = MousemasterApplication.class.getClassLoader();
        InputStream inputStream = classLoader.getResourceAsStream(resourcePath);
        if (inputStream != null)
            return inputStream;
        try {
            return new GZIPInputStream(classLoader.getResourceAsStream(resourcePath + ".gz"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The path of a resource in the temp directory. */
    public static Path extractPath(String resourcePath) {
        return Paths.get(new File(tempDirectory).getAbsolutePath() + "/" + resourcePath);
    }

    public static void extractResource(String resourcePath, Path extractPath)
            throws IOException {
        for (int attempt = 0; ; attempt++) {
            try (InputStream inputStream = resourceStream(resourcePath);
                 OutputStream outputStream = Files.newOutputStream(extractPath,
                         StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                         StandardOpenOption.WRITE)) {
                inputStream.transferTo(outputStream);
                return;
            }
            catch (FileSystemException e) {
                if (attempt == extractRetryCount)
                    throw e;
            }
            try {
                Thread.sleep(extractRetryDelay);
            }
            catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    public static String versionText() throws IOException {
        Properties properties = new Properties();
        try (InputStream inputStream = MousemasterApplication.class.getClassLoader()
                                               .getResourceAsStream("application.properties")) {
            properties.load(inputStream);
        }
        return "mousemaster v" + properties.getProperty("version") + " (" +
               properties.getProperty("commitId") + ")";
    }

    public static void exitAfterGraalvmAgentRun() {
        logger.info("--graalvm-agent-run flag found, exiting in 20s");
        new Thread(() -> {
            try {
                Thread.sleep(Duration.ofSeconds(20));
            }
            catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            System.exit(0);
        }).start();
    }

    public static void shutdownAfterException(Throwable e, Platform platform,
                                              boolean jnaCallback,
                                              boolean pauseOnError) {
        logger.error(jnaCallback ? "Error in JNA callback" : "", e);
        try {
            if (platform != null)
                platform.shutdown();
            // Without a terminal, nobody presses Enter: the read blocks or throws, and both skip
            // the shutdown below. Since Java 22, System.console() is set for a redirected stream.
            if (pauseOnError && System.console() != null && System.console().isTerminal()) {
                logger.info("An error has occurred. The details of the error should be " +
                            "right above this message. Press Enter in this window to close " +
                            "mousemaster.");
                new Scanner(System.in).nextLine();
            }
        }
        finally {
            if (platform == null) {
                stopLogging();
                System.exit(1); // Qt was never initialized: exiting cannot hang.
            }
            platform.killProcess(1);
        }
    }

    public static void stopLogging() {
        ((LoggerContext) LoggerFactory.getILoggerFactory()).stop();
    }

    public static void enableLogToFile() {
        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        Logger rootLogger = context.getLogger(Logger.ROOT_LOGGER_NAME);
        if (rootLogger.getAppender("ASYNC_FILE") != null)
            return;
        PatternLayoutEncoder encoder = new PatternLayoutEncoder();
        encoder.setContext(context);
        startWithCurrentPattern(encoder);
        FileAppender<ILoggingEvent> fileAppender = new FileAppender<>();
        fileAppender.setName("FILE");
        fileAppender.setFile("mousemaster.log");
        fileAppender.setAppend(true);
        LogConfigurator.addAsyncAppender(rootLogger, "ASYNC_FILE", fileAppender, encoder);
    }

    public static void disableLogToFile() {
        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        Logger rootLogger = context.getLogger(Logger.ROOT_LOGGER_NAME);
        Appender<ILoggingEvent> asyncAppender = rootLogger.getAppender("ASYNC_FILE");
        if (asyncAppender != null) {
            rootLogger.detachAppender(asyncAppender);
            asyncAppender.stop();
        }
    }

    public static void setLogLevel(String level) {
        Logger logger = (Logger) LoggerFactory.getLogger("mousemaster");
        logger.setLevel(Level.valueOf(level));
    }

    /**
     * The mode column is only as wide as the longest mode name of the loaded
     * configuration.
     */
    public static void setModeColumnWidth(int width) {
        modeColumnWidth = width;
        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        Logger rootLogger = context.getLogger(Logger.ROOT_LOGGER_NAME);
        for (Iterator<Appender<ILoggingEvent>> asyncAppenders =
             rootLogger.iteratorForAppenders(); asyncAppenders.hasNext(); ) {
            for (Iterator<Appender<ILoggingEvent>> appenders =
                 ((AsyncAppender) asyncAppenders.next()).iteratorForAppenders();
                 appenders.hasNext(); ) {
                Appender<ILoggingEvent> appender = appenders.next();
                if (appender instanceof OutputStreamAppender<ILoggingEvent> outputStreamAppender &&
                    outputStreamAppender.getEncoder() instanceof PatternLayoutEncoder encoder)
                    startWithCurrentPattern(encoder);
            }
        }
    }

    private static void startWithCurrentPattern(PatternLayoutEncoder encoder) {
        encoder.stop();
        encoder.setPattern("%d{HH:mm:ss.SSS} %-5level %-" + modeColumnWidth +
                           "X{mode} %-16logger{0} %msg%n");
        encoder.start();
    }

}
