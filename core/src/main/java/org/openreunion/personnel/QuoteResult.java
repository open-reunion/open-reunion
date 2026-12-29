package org.openreunion.personnel;

import java.util.Objects;
import org.openreunion.model.StaffRole;

/** Result of requesting a university course tuition quote from an advisor. */
public sealed interface QuoteResult permits QuoteResult.Quoted, QuoteResult.Refusal {

    /** Tuition quote computed and retained as the single active quote until enrolled, replaced, or cancelled. */
    record Quoted(StaffRole role, int developerCourse, long price) implements QuoteResult {
        public Quoted {
            Objects.requireNonNull(role, "role");
            if (price < 0L) {
                throw new IllegalArgumentException("Quote price cannot be negative: " + price);
            }
        }
    }

    /** Refusal reason when a course cannot be quoted without spending funds or RNG. */
    enum Refusal implements QuoteResult {
        STAFF_NOT_HIRED,
        STAFF_AWAY,
        AT_EXPERIENCE_CAP,
        NO_HIGHER_SKILL_NEEDED,
        UNIVERSITY_BUSY,
        NO_UNIVERSITY
    }
}
