package org.openreunion.personnel;

import java.util.Objects;
import org.openreunion.model.StaffRole;

/** Active university enrolment slot for one staff member. */
public record CourseSlot(StaffRole role, int remainingHours, int developerCourse) {
    public CourseSlot {
        Objects.requireNonNull(role, "role");
        if (remainingHours < 1) {
            throw new IllegalArgumentException("Remaining course hours must be positive: " + remainingHours);
        }
        if (role == StaffRole.DEVELOPER) {
            if (developerCourse < PersonnelCatalogue.MIN_DEVELOPER_COURSE
                    || developerCourse > PersonnelCatalogue.MAX_DEVELOPER_COURSE) {
                throw new IllegalArgumentException("Developer course must be 1..4: " + developerCourse);
            }
        } else if (developerCourse != 0) {
            throw new IllegalArgumentException("Non-developer course code must be 0: " + developerCourse);
        }
    }
}
