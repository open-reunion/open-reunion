package org.openreunion.definitions.universe;

import java.util.Objects;
import java.util.Optional;

/**
 * Indicates whether a planetary surface profile carries a qualified classification or remains explicitly unclassified.
 */
public enum SurfaceClassification {
    CLASSIFIED("classified"),
    UNCLASSIFIED("unclassified");

    private final String key;

    SurfaceClassification(String key) {
        this.key = key;
    }

    /** Returns the lowercase kebab-case wire key for this classification. */
    public String key() {
        return key;
    }

    /** Resolves a canonical wire key to its {@link SurfaceClassification}, or empty when unrecognised. */
    public static Optional<SurfaceClassification> fromKey(String key) {
        Objects.requireNonNull(key, "key");
        for (var value : values()) {
            if (value.key.equals(key)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
