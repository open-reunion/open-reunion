package org.openreunion.session.projection;

import java.util.Objects;

/**
 * Authoritative terminal outcome state for the active campaign, cleanly separated from pending battle results and
 * media-admission status.
 */
public sealed interface TerminalOutcome permits TerminalOutcome.None, TerminalOutcome.Victory, TerminalOutcome.Defeat {

    /** Campaign has not reached a terminal victory or defeat outcome. */
    record None() implements TerminalOutcome {}

    /** Campaign ended in terminal victory with a canonical cause identifier. */
    record Victory(String cause) implements TerminalOutcome {
        public Victory {
            Objects.requireNonNull(cause, "cause");
            if (cause.isBlank()) {
                throw new IllegalArgumentException("cause must be non-blank");
            }
        }
    }

    /** Campaign ended in terminal defeat with a canonical cause identifier. */
    record Defeat(String cause) implements TerminalOutcome {
        public Defeat {
            Objects.requireNonNull(cause, "cause");
            if (cause.isBlank()) {
                throw new IllegalArgumentException("cause must be non-blank");
            }
        }
    }

    /** Returns {@code true} when the campaign has settled into terminal victory or terminal defeat. */
    default boolean isTerminal() {
        return !(this instanceof None);
    }
}
