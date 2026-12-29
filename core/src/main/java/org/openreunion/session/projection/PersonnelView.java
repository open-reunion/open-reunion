package org.openreunion.session.projection;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.openreunion.collections.UnmodifiableEnumMap;
import org.openreunion.model.ResearchDiscipline;
import org.openreunion.model.StaffRole;

/** Active personnel appointments, experience, skills, courses, active quote, candidate roster, and loan hours. */
public record PersonnelView(
        Map<StaffRole, String> appointments,
        Map<StaffRole, Integer> experience,
        Map<ResearchDiscipline, Integer> developerSkills,
        List<CourseSlotView> courses,
        ActiveCourseQuoteView activeQuote,
        List<CandidateView> candidates,
        int scientistLoanTimer) {

    public PersonnelView {
        Objects.requireNonNull(courses, "courses");
        Objects.requireNonNull(activeQuote, "activeQuote");
        Objects.requireNonNull(candidates, "candidates");
        if (scientistLoanTimer < 0) {
            throw new IllegalArgumentException("scientistLoanTimer cannot be negative: " + scientistLoanTimer);
        }
        appointments = UnmodifiableEnumMap.copyOf(StaffRole.class, appointments);
        experience = UnmodifiableEnumMap.copyOf(StaffRole.class, experience);
        developerSkills = UnmodifiableEnumMap.copyOf(ResearchDiscipline.class, developerSkills);
        courses = List.copyOf(courses);
        candidates = List.copyOf(candidates);
    }

    /** Returns an empty personnel projection with no appointments, courses, quotes, or candidates. */
    public static PersonnelView empty() {
        return new PersonnelView(
                UnmodifiableEnumMap.empty(StaffRole.class),
                UnmodifiableEnumMap.empty(StaffRole.class),
                UnmodifiableEnumMap.empty(ResearchDiscipline.class),
                List.of(),
                new ActiveCourseQuoteView.None(),
                List.of(),
                0);
    }

    /** Single ongoing university training course entry. */
    public record CourseSlotView(StaffRole role, int remainingHours, int developerCourse) {
        public CourseSlotView {
            Objects.requireNonNull(role, "role");
        }
    }

    /** Active university tuition quote state awaiting confirm or cancel. */
    public sealed interface ActiveCourseQuoteView permits ActiveCourseQuoteView.None, ActiveCourseQuoteView.Quoted {
        record None() implements ActiveCourseQuoteView {}

        record Quoted(StaffRole role, int developerCourse, long price) implements ActiveCourseQuoteView {
            public Quoted {
                Objects.requireNonNull(role, "role");
            }
        }
    }

    /** Candidate summary entry in the visible hiring roster. */
    public record CandidateView(
            String id,
            StaffRole role,
            int grade,
            int hireCost,
            int experience,
            int experienceCap,
            boolean hired,
            boolean away) {
        public CandidateView {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(role, "role");
        }
    }
}
