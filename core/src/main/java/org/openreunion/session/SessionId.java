package org.openreunion.session;

import java.util.Objects;
import java.util.UUID;

/** Runtime execution-session identity isolating stale handles and queued callbacks across restarts. */
public record SessionId(UUID value) {
    public SessionId {
        Objects.requireNonNull(value, "value");
    }

    /** Generates a fresh runtime session identifier. */
    public static SessionId generate() {
        return new SessionId(UUID.randomUUID());
    }

    /** Parses a UUID string into a {@link SessionId}. */
    public static SessionId parse(String raw) {
        Objects.requireNonNull(raw, "raw");
        return new SessionId(UUID.fromString(raw));
    }

    /** Returns the canonical UUID text representation. */
    public String asString() {
        return value.toString();
    }
}
