package org.openreunion.definitions.facilities;

import java.util.Objects;
import java.util.Optional;

/** Semantic facility categories replacing untyped integer category codes. */
public enum FacilityCategory {
    PARK("park"),
    POWER("power"),
    MINING("mining"),
    CIVIC("civic"),
    RADAR("radar"),
    DEFENCE("defence"),
    INDUSTRY("industry"),
    HOUSING("housing"),
    COMMAND("command"),
    STATION("station");

    private final String key;

    FacilityCategory(String key) {
        this.key = key;
    }

    /** Returns the lowercase kebab-case wire key for this category. */
    public String key() {
        return key;
    }

    /** Resolves a canonical wire key to its {@link FacilityCategory}, or empty when unrecognised. */
    public static Optional<FacilityCategory> fromKey(String key) {
        Objects.requireNonNull(key, "key");
        for (var value : values()) {
            if (value.key.equals(key)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
