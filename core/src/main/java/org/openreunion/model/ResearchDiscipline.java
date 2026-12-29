package org.openreunion.model;

import java.util.Objects;
import java.util.Optional;

/** The four scientific research disciplines required for inventions and tracked for developers. */
public enum ResearchDiscipline {
    MATHEMATICS("mathematics"),
    PHYSICS("physics"),
    ELECTRONICS("electronics"),
    ARTIFICIAL_INTELLIGENCE("artificialIntelligence");

    private final String key;

    ResearchDiscipline(String key) {
        this.key = key;
    }

    /** Returns the canonical JSON property key for this discipline. */
    public String key() {
        return key;
    }

    /** Resolves a canonical JSON property key to its {@link ResearchDiscipline}, or empty when unrecognised. */
    public static Optional<ResearchDiscipline> fromKey(String key) {
        Objects.requireNonNull(key, "key");
        for (ResearchDiscipline candidate : values()) {
            if (candidate.key.equals(key)) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }
}
