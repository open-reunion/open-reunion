package org.openreunion.diagnostics;

import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
import org.slf4j.helpers.NOPLoggerFactory;

/**
 * Reports operational failures through SLF4J without depending on a logging backend.
 *
 * <p>With SLF4J's no-op factory, it falls back to stderr so runners keep diagnostics separate from JSON Lines on
 * stdout. With a backend installed, that backend controls routing and filtering. This class does not ensure file
 * logging works, change campaign health or decide whether an operation can recover.
 */
public final class OperationalFailure {
    private OperationalFailure() {}

    /**
     * Logs a message and the original failure, including causes and suppressed exceptions. All arguments are required.
     * Callers must avoid sensitive state or media dumps: messages and exceptions are not redacted. Failures in the
     * logging backend propagate to the caller.
     */
    public static void report(Logger logger, Level level, String message, Throwable failure) {
        Objects.requireNonNull(logger);
        Objects.requireNonNull(level);
        Objects.requireNonNull(message);
        Objects.requireNonNull(failure);
        if (LoggerFactory.getILoggerFactory() instanceof NOPLoggerFactory) {
            System.err.println(level + " " + message);
            failure.printStackTrace(System.err);
        } else {
            logger.atLevel(level).setCause(failure).log(message);
        }
    }
}
