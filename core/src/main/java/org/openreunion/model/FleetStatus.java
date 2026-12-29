package org.openreunion.model;

import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/** Operational status of a player mobile fleet group across docking, orbit, and transit legs. */
public enum FleetStatus {
    DOCKED(1, "docked"),
    ORBITING(2, "orbiting"),
    IN_TRANSIT(4, "in-transit"),
    HYPERSPACE_JUMP(5, "hyperspace-jump"),
    APPROACHING_JUMP(6, "approaching-jump");

    private final int statusCode;
    private final String key;

    FleetStatus(int statusCode, String key) {
        this.statusCode = statusCode;
        this.key = key;
    }

    /** Returns the canonical numeric status code ({@code 1, 2, 4, 5, 6}). */
    public int statusCode() {
        return statusCode;
    }

    /** Returns the canonical lowercase persistence key for this status. */
    public String key() {
        return key;
    }

    /** Returns whether this fleet is currently travelling between destinations ({@code statusCode > 2}). */
    public boolean isTravelling() {
        return statusCode > 2;
    }

    /** Parses a canonical persisted status key. */
    public static Optional<FleetStatus> fromKey(String raw) {
        Objects.requireNonNull(raw, "raw");
        String normalised = raw.toLowerCase(Locale.ROOT);
        for (FleetStatus value : values()) {
            if (value.key.equals(normalised)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }

    /** Looks up a status by its canonical numeric code ({@code 1, 2, 4, 5, 6}). */
    public static Optional<FleetStatus> fromStatusCode(int code) {
        for (FleetStatus value : values()) {
            if (value.statusCode == code) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
