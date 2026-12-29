package org.openreunion.definitions.manufacturing;

import java.util.Objects;
import java.util.Optional;

/** Identifies where a manufacturing recipe can be produced. */
public enum BuildSite {
    HOME("home"),
    ORBITAL_STATION("orbital-station");

    private final String key;

    BuildSite(String key) {
        this.key = key;
    }

    /** Returns the lowercase kebab-case wire key for this manufacturing site. */
    public String key() {
        return key;
    }

    /** Resolves a canonical wire key to its {@link BuildSite}, or empty when unrecognised. */
    public static Optional<BuildSite> fromKey(String key) {
        Objects.requireNonNull(key, "key");
        for (var value : values()) {
            if (value.key.equals(key)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
