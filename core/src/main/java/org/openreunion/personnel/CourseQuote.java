package org.openreunion.personnel;

import java.util.Objects;
import org.openreunion.model.StaffRole;

/** Single settled advisor university quote waiting for player acceptance, replacement, or cancellation. */
public record CourseQuote(StaffRole role, int developerCourse, long price) {
    public CourseQuote {
        Objects.requireNonNull(role, "role");
        if (price < 0L) {
            throw new IllegalArgumentException("Quoted course price cannot be negative: " + price);
        }
        if (role == StaffRole.DEVELOPER) {
            if (developerCourse < PersonnelCatalogue.MIN_DEVELOPER_COURSE
                    || developerCourse > PersonnelCatalogue.MAX_DEVELOPER_COURSE) {
                throw new IllegalArgumentException("Developer quote course must be 1..4: " + developerCourse);
            }
        } else if (developerCourse != 0) {
            throw new IllegalArgumentException("Non-developer quote course must be 0: " + developerCourse);
        }
    }
}
