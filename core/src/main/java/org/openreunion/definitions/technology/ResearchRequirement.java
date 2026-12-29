package org.openreunion.definitions.technology;

import java.util.Objects;
import org.openreunion.model.DisciplineLevels;

/** Immutable research time and developer discipline prerequisites for an invention. */
public record ResearchRequirement(int baseTime, DisciplineLevels requiredSkills) {
    public ResearchRequirement {
        if (baseTime < 0) {
            throw new IllegalArgumentException("Research baseTime must be non-negative: " + baseTime);
        }
        Objects.requireNonNull(requiredSkills, "requiredSkills");
    }
}
