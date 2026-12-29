package org.openreunion.personnel;

import java.util.Objects;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.StaffRole;

/** Authored immutable attributes for one hireable command-room candidate. */
public record CandidateProfile(
        String id,
        StaffRole role,
        int grade,
        int hireCost,
        int startingExperience,
        int experienceCap,
        DisciplineLevels startingSkills) {
    public CandidateProfile {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(startingSkills, "startingSkills");
        if (id.isBlank() || grade < 1 || grade > 3 || hireCost < 0 || startingExperience < 0 || experienceCap < 0) {
            throw new IllegalArgumentException("Invalid candidate profile definition for " + id);
        }
    }
}
