package mousemaster;

import ch.qos.logback.classic.AsyncAppender;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.encoder.PatternLayoutEncoder;
import ch.qos.logback.classic.spi.Configurator;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.ConsoleAppender;
import ch.qos.logback.core.OutputStreamAppender;
import ch.qos.logback.core.spi.ContextAwareBase;

/** Found by logback in META-INF/services. A logback.xml would put an XML parser in the native
 *  image. */
public class LogConfigurator extends ContextAwareBase implements Configurator {

    @Override
    public ExecutionStatus configure(LoggerContext context) {
        PatternLayoutEncoder encoder = new PatternLayoutEncoder();
        encoder.setContext(context);
        // Until the configuration is loaded, no mode is set. The width of the mode column is then
        // set by MousemasterApplication.setModeColumnWidth.
        encoder.setPattern("%d{HH:mm:ss.SSS} %-5level %X{mode} %-16logger{0} %msg%n");
        encoder.start();
        ConsoleAppender<ILoggingEvent> consoleAppender = new ConsoleAppender<>();
        consoleAppender.setName("CONSOLE");
        Logger rootLogger = context.getLogger(Logger.ROOT_LOGGER_NAME);
        rootLogger.setLevel(Level.INFO);
        addAsyncAppender(rootLogger, "ASYNC_CONSOLE", consoleAppender, encoder);
        context.getLogger("mousemaster").setLevel(Level.DEBUG);
        // See io/qtjambi/qtjambi/6.8.2/qtjambi-6.8.2-sources.jar!/io/qt/internal/ResourceUtility.java
        // It tries to use jrt which is not implemented in graalvm native, throws and logs an
        // exception, but that does not seem to prevent it from working.
        context.getLogger("io.qt.internal.fileengine").setLevel(Level.OFF);
        return ExecutionStatus.DO_NOT_INVOKE_NEXT_IF_ANY;
    }

    static void addAsyncAppender(Logger rootLogger, String name,
                                 OutputStreamAppender<ILoggingEvent> appender,
                                 PatternLayoutEncoder encoder) {
        LoggerContext context = rootLogger.getLoggerContext();
        appender.setContext(context);
        appender.setEncoder(encoder);
        appender.start();
        AsyncAppender asyncAppender = new AsyncAppender();
        asyncAppender.setName(name);
        asyncAppender.setContext(context);
        asyncAppender.setQueueSize(4096);
        asyncAppender.setDiscardingThreshold(0);
        asyncAppender.addAppender(appender);
        asyncAppender.start();
        rootLogger.addAppender(asyncAppender);
    }

}
