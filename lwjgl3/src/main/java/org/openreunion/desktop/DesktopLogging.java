package org.openreunion.desktop;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.encoder.PatternLayoutEncoder;
import ch.qos.logback.classic.joran.JoranConfigurator;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.ConsoleAppender;
import ch.qos.logback.core.status.NopStatusListener;
import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import org.openreunion.diagnostics.BuildVersion;
import org.openreunion.io.platform.UserDirectories;
import org.slf4j.LoggerFactory;

/**
 * Configures desktop Logback logging and closes it at shutdown. Core logging uses only the SLF4J API.
 *
 * <p>The bundled settings rotate application log files by date and size, retain archives and send WARN/ERROR messages
 * to stderr. If setup fails, logging falls back to stderr with full exceptions.
 */
final class DesktopLogging {
    private static final Object LIFECYCLE_LOCK = new Object();

    private DesktopLogging() {}

    /** Initialises the logging backend, restarting a previously stopped Logback context, and logs a startup line. */
    static void initialise() {
        synchronized (LIFECYCLE_LOCK) {
            if (LoggerFactory.getILoggerFactory() instanceof LoggerContext context && !context.isStarted()) {
                context.reset();
                context.start();
                configure(context);
            }
            LoggerFactory.getLogger(DesktopLogging.class)
                    .info("Desktop diagnostics initialised (version {})", BuildVersion.current());
        }
    }

    /** Resets, starts, and reconfigures Logback for the current {@code openreunion.logDir} system property. */
    static void reconfigureForCurrentDirectory() {
        synchronized (LIFECYCLE_LOCK) {
            if (LoggerFactory.getILoggerFactory() instanceof LoggerContext context) {
                context.reset();
                context.start();
                configure(context);
            }
        }
    }

    /**
     * Creates the log directory and loads the bundled settings, requiring a started FILE appender.
     *
     * <p>Initialisation exceptions reset logging to an INFO-level stderr appender. The original failure includes
     * available appender causes. Logback's internal status output is suppressed to avoid stdout output and path
     * disclosure; exception text is not redacted. Successful setup does not guarantee that later writes or rotation
     * will succeed.
     */
    static void configure(LoggerContext context) {
        context.getStatusManager().add(new NopStatusListener());
        try {
            Path directory = logDirectory();
            Files.createDirectories(directory);
            context.putProperty("LOG_DIRECTORY", directory.toString());
            var configurator = new JoranConfigurator();
            configurator.setContext(context);
            URL configuration = DesktopLogging.class.getResource("/desktop-logback.xml");
            if (configuration == null) {
                throw new IOException("Bundled logging configuration missing");
            }
            configurator.doConfigure(configuration);
            Logger root = context.getLogger(Logger.ROOT_LOGGER_NAME);
            Appender<ILoggingEvent> file = root.getAppender("FILE");
            if (file == null || !file.isStarted()) {
                throw appenderFailure(context);
            }
        } catch (Exception failure) {
            // Logback status output can include personal paths and default to stdout. Use our own fallback.
            context.reset();
            context.getStatusManager().add(new NopStatusListener());
            var encoder = new PatternLayoutEncoder();
            encoder.setContext(context);
            encoder.setPattern("%date{ISO8601} %-5level %logger{40} - %msg%n%ex{full}");
            encoder.start();
            var console = new ConsoleAppender<ILoggingEvent>();
            console.setName("FALLBACK_STDERR");
            console.setContext(context);
            console.setTarget("System.err");
            console.setEncoder(encoder);
            console.start();
            Logger root = context.getLogger(Logger.ROOT_LOGGER_NAME);
            root.setLevel(Level.INFO);
            root.addAppender(console);
            root.error("Persistent logging unavailable; diagnostics continue on stderr", failure);
        }
    }

    private static IOException appenderFailure(LoggerContext context) {
        var failure = new IOException("Persistent log appender could not start");
        for (var status : context.getStatusManager().getCopyOfStatusList()) {
            if (status.getThrowable() != null) {
                failure.addSuppressed(status.getThrowable());
            }
        }
        return failure;
    }

    /** Resolves the OS-appropriate application log directory via {@link UserDirectories#logDirectory()}. */
    static Path logDirectory() {
        return UserDirectories.logDirectory();
    }

    /** Stops a Logback provider context to close appenders and flush their pending output. */
    static void shutdown() {
        synchronized (LIFECYCLE_LOCK) {
            if (LoggerFactory.getILoggerFactory() instanceof LoggerContext context) {
                context.stop();
            }
        }
    }
}
