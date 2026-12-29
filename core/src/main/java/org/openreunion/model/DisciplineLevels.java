package org.openreunion.model;

import java.util.Objects;

/** Immutable four-discipline skill vector keyed by {@link ResearchDiscipline}. */
public record DisciplineLevels(int mathematics, int physics, int electronics, int artificialIntelligence) {
    public static final DisciplineLevels ZERO = new DisciplineLevels(0, 0, 0, 0);

    public DisciplineLevels {
        if (mathematics < 0 || physics < 0 || electronics < 0 || artificialIntelligence < 0) {
            throw new IllegalArgumentException("Discipline levels cannot be negative");
        }
    }

    /** Returns the level for the requested research discipline. */
    public int get(ResearchDiscipline discipline) {
        Objects.requireNonNull(discipline, "discipline");
        return switch (discipline) {
            case MATHEMATICS -> mathematics;
            case PHYSICS -> physics;
            case ELECTRONICS -> electronics;
            case ARTIFICIAL_INTELLIGENCE -> artificialIntelligence;
        };
    }
}
