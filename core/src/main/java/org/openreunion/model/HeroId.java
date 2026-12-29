package org.openreunion.model;

import java.util.Objects;
import java.util.Optional;

/**
 * Selectable protagonist identity chosen at campaign creation.
 *
 * <p>Localised display-label lookup resides outside {@code org.openreunion.model} in presentation layers.
 */
public enum HeroId {
    HERO_ONE("hero-1"),
    HERO_TWO("hero-2");

    private final String stableId;

    HeroId(String stableId) {
        this.stableId = stableId;
    }

    /** Stable serialised identifier used in commands and projections. */
    public String stableId() {
        return stableId;
    }

    /** Returns the stable non-localised fallback identifier for callers without a text catalogue. */
    public String displayName() {
        return stableId;
    }

    /** Resolves a {@link HeroId} from its {@link #stableId()}, or empty if unknown. */
    public static Optional<HeroId> fromId(String id) {
        Objects.requireNonNull(id, "id");
        for (HeroId candidate : values()) {
            if (candidate.stableId.equals(id)) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }
}
