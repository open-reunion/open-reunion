package org.openreunion.session.workflow;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * Serialises access to mutable session workflow state and enforces fail-fast lock confinement.
 *
 * <p>A session host owns one {@code SessionLock} instance and runs all reads and mutations of shared workflow state
 * inside {@link #runLocked(Runnable)} or {@link #supplyLocked(Supplier)}. Protected workflow components invoke
 * {@link #requireHeld()} so unsynchronised calls fail immediately with {@link IllegalStateException}.
 */
public final class SessionLock {
    private final Object monitor = new Object();

    /** Runs {@code action} while holding this lock's monitor on the current thread. */
    public void runLocked(Runnable action) {
        Objects.requireNonNull(action, "action");
        synchronized (monitor) {
            action.run();
        }
    }

    /** Executes {@code action} while holding this lock's monitor and returns its result. */
    public <T> T supplyLocked(Supplier<T> action) {
        Objects.requireNonNull(action, "action");
        synchronized (monitor) {
            return action.get();
        }
    }

    /** Returns whether the current thread already holds this lock's monitor. */
    public boolean isHeldByCurrentThread() {
        return Thread.holdsLock(monitor);
    }

    /** Throws {@link IllegalStateException} unless the current thread holds this lock's monitor. */
    public void requireHeld() {
        if (!Thread.holdsLock(monitor)) {
            throw new IllegalStateException("Caller must hold the owning SessionLock");
        }
    }
}
