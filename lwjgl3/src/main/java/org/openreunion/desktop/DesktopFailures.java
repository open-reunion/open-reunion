package org.openreunion.desktop;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import org.openreunion.diagnostics.OperationalFailure;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;

/**
 * Reports the first fatal failure and attempts cleanup and exit once per instance. Callbacks run on the calling thread;
 * this class does not move them to the graphics thread or wait for another caller's cleanup. It provides no recovery or
 * shutdown guarantee after JVM, native or process failure.
 */
final class DesktopFailures {
    private final AtomicReference<Throwable> firstFailure = new AtomicReference<>();
    private final BiConsumer<String, Throwable> reporter;

    DesktopFailures() {
        this((boundary, failure) -> OperationalFailure.report(
                LoggerFactory.getLogger(DesktopFailures.class),
                Level.ERROR,
                "Fatal desktop failure at " + boundary,
                failure));
    }

    DesktopFailures(BiConsumer<String, Throwable> reporter) {
        this.reporter = reporter;
    }

    /** Returns the first recorded failure, or null while the desktop is healthy. */
    Throwable failure() {
        return firstFailure.get();
    }

    /**
     * Records the first failure, then attempts cleanup, exit and reporting in that order.
     *
     * <p>The first failure is visible before callbacks. Later or recursive calls do nothing. Runtime exceptions and
     * errors from cleanup or exit are suppressed on the original failure. If reporting also fails, that failure is
     * attached and the full stack trace goes to stderr.
     *
     * <p>This method does not rethrow the original failure; the caller decides whether to propagate it.
     */
    void fail(String boundary, Throwable failure, Runnable cleanup, Runnable exit) {
        if (!firstFailure.compareAndSet(null, failure)) {
            return;
        }
        attempt(cleanup, failure);
        attempt(exit, failure);
        report(boundary, failure);
    }

    /** Reports a fatal exception, falling back to stderr if the configured reporter fails. */
    void report(String boundary, Throwable failure) {
        try {
            reporter.accept(boundary, failure);
        } catch (RuntimeException | Error reporting) {
            suppress(failure, reporting);
            System.err.println("Open Reunion fatal diagnostic fallback at " + boundary);
            failure.printStackTrace(System.err);
        }
    }

    private static void attempt(Runnable action, Throwable primary) {
        try {
            action.run();
        } catch (RuntimeException | Error secondary) {
            suppress(primary, secondary);
        }
    }

    private static void suppress(Throwable primary, Throwable secondary) {
        if (primary != secondary) {
            primary.addSuppressed(secondary);
        }
    }
}
