package org.openreunion.model;

import java.util.Objects;
import java.util.Optional;

/** The six ore kinds in canonical traversal order. */
public enum OreKind {
    DETOXIN("detoxin"),
    ENERGON("energon"),
    KREMIR("kremir"),
    LEPITIUM("lepitium"),
    RAENIUM("raenium"),
    TEXON("texon");

    private final String key;

    OreKind(String key) {
        this.key = key;
    }

    /** Returns the canonical JSON property key for this ore kind. */
    public String key() {
        return key;
    }

    /** Resolves a canonical JSON property key to its {@link OreKind}, or empty when unrecognised. */
    public static Optional<OreKind> fromKey(String key) {
        Objects.requireNonNull(key, "key");
        for (OreKind candidate : values()) {
            if (candidate.key.equals(key)) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }
}
