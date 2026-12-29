package org.openreunion.personnel;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.openreunion.collections.UnmodifiableEnumMap;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.ResearchDiscipline;
import org.openreunion.model.StaffRole;
import org.openreunion.random.SemanticRandom;
import org.openreunion.treasury.Treasury;

/**
 * Authoritative command-room staffing, candidate memory, experience progression, university courses, and settled quote
 * state.
 */
public final class PersonnelState {
    /** Remembered experience and developer skills retained for each of the twelve roster candidates. */
    public record CandidateMemory(String candidateId, int experience, DisciplineLevels skills) {
        public CandidateMemory {
            PersonnelCatalogue.candidate(candidateId);
            Objects.requireNonNull(skills, "skills");
            if (experience < 0) {
                throw new IllegalArgumentException("Candidate experience cannot be negative: " + experience);
            }
        }
    }

    private static final int QUOTE_PRICE_RANDOM_BOUND = 10;
    private static final int COURSE_DURATION_RANDOM_BOUND = 20;
    private static final int COURSE_DURATION_BASE = 50;
    private static final int HOURLY_EXP_RANDOM_BOUND = 100;
    private static final int COURSE_EXP_RANDOM_BOUND = 4;
    private static final int COURSE_EXP_BASE = 105;
    public static final int MAX_SCIENTIST_LOAN_HOURS = 32_767;

    private final Map<String, CandidateMemory> candidateMemory;
    private final EnumMap<StaffRole, String> appointments;
    private final EnumMap<StaffRole, Integer> currentExperience;
    private DisciplineLevels currentSkills;
    private final EnumMap<StaffRole, CourseSlot> courses;
    private CourseQuote activeQuote;
    private int scientistLoanTimer;

    /** Restores personnel state from explicitly validated domain records including active scientist loan hours. */
    public PersonnelState(
            List<CandidateMemory> candidateMemory,
            Map<StaffRole, String> appointments,
            Map<StaffRole, Integer> currentExperience,
            DisciplineLevels currentSkills,
            Map<StaffRole, CourseSlot> courses,
            Optional<CourseQuote> activeQuote,
            int scientistLoanTimer) {
        Objects.requireNonNull(candidateMemory, "candidateMemory");
        Objects.requireNonNull(appointments, "appointments");
        Objects.requireNonNull(currentExperience, "currentExperience");
        Objects.requireNonNull(currentSkills, "currentSkills");
        Objects.requireNonNull(courses, "courses");
        Objects.requireNonNull(activeQuote, "activeQuote");
        if (scientistLoanTimer < 0 || scientistLoanTimer > MAX_SCIENTIST_LOAN_HOURS) {
            throw new IllegalArgumentException("scientistLoanTimer out of range 0..32767: " + scientistLoanTimer);
        }

        this.candidateMemory =
                new LinkedHashMap<>(PersonnelCatalogue.allCandidates().size());
        for (CandidateMemory memory : candidateMemory) {
            Objects.requireNonNull(memory, "candidate memory entry");
            if (this.candidateMemory.put(memory.candidateId(), memory) != null) {
                throw new IllegalArgumentException("Duplicate candidate memory entry: " + memory.candidateId());
            }
        }
        if (this.candidateMemory.size() != PersonnelCatalogue.allCandidates().size()) {
            throw new IllegalArgumentException("Candidate memory must cover all twelve roster candidates");
        }

        this.appointments = new EnumMap<>(StaffRole.class);
        appointments.forEach((role, id) -> {
            Objects.requireNonNull(role, "role");
            CandidateProfile profile = PersonnelCatalogue.candidate(id);
            if (profile.role() != role) {
                throw new IllegalArgumentException("Candidate " + id + " does not match role " + role);
            }
            this.appointments.put(role, id);
        });

        this.currentExperience = new EnumMap<>(StaffRole.class);
        for (StaffRole role : StaffRole.values()) {
            Integer exp = currentExperience.getOrDefault(role, 0);
            if (exp == null || exp < 0) {
                throw new IllegalArgumentException("Invalid current experience for role " + role);
            }
            this.currentExperience.put(role, exp);
        }
        this.currentSkills = currentSkills;

        this.courses = new EnumMap<>(StaffRole.class);
        courses.forEach((role, slot) -> {
            Objects.requireNonNull(role, "course role");
            Objects.requireNonNull(slot, "course slot");
            if (slot.role() != role) {
                throw new IllegalArgumentException("Course key mismatch for " + role);
            }
            if (!this.appointments.containsKey(role)) {
                throw new IllegalArgumentException("Unhired role cannot hold course: " + role);
            }
            this.courses.put(role, slot);
        });

        this.activeQuote = activeQuote.orElse(null);
        this.scientistLoanTimer = scientistLoanTimer;
    }

    /** Creates standard New Game personnel state with zero active appointments and initial candidate memory. */
    public static PersonnelState initial() {
        var memories = new ArrayList<CandidateMemory>(
                PersonnelCatalogue.allCandidates().size());
        for (CandidateProfile profile : PersonnelCatalogue.allCandidates()) {
            memories.add(new CandidateMemory(profile.id(), profile.startingExperience(), profile.startingSkills()));
        }
        var exp = new EnumMap<StaffRole, Integer>(StaffRole.class);
        for (StaffRole role : StaffRole.values()) {
            exp.put(role, 0);
        }
        return new PersonnelState(memories, Map.of(), exp, DisciplineLevels.ZERO, Map.of(), Optional.empty(), 0);
    }

    /** Returns an independent copy of this personnel state. */
    public PersonnelState copy() {
        return new PersonnelState(
                List.copyOf(candidateMemory.values()),
                appointments,
                currentExperience,
                currentSkills,
                courses,
                Optional.ofNullable(activeQuote),
                scientistLoanTimer);
    }

    /** Returns the remaining hours while the senior developer is away on Jaanosian loan ({@code 0..32767}). */
    public int scientistLoanTimer() {
        return scientistLoanTimer;
    }

    /** Starts or updates the developer loan countdown ({@code 1..32767}). */
    public void startScientistLoan(int hours) {
        if (hours < 1 || hours > MAX_SCIENTIST_LOAN_HOURS) {
            throw new IllegalArgumentException("scientistLoanTimer hours out of range 1..32767: " + hours);
        }
        this.scientistLoanTimer = hours;
    }

    /** Decrements the active developer loan countdown by one hour, returning {@code true} on expiry to zero. */
    public boolean tickScientistLoanTimer() {
        if (scientistLoanTimer <= 0) {
            return false;
        }
        scientistLoanTimer--;
        return scientistLoanTimer == 0;
    }

    /** Clears any remaining developer loan countdown without advancing time (Talk 2 decline parity). */
    public void clearScientistLoan() {
        this.scientistLoanTimer = 0;
    }

    /** Returns the ordered candidate memory list across all twelve candidates. */
    public List<CandidateMemory> candidateMemory() {
        return List.copyOf(candidateMemory.values());
    }

    /** Returns the currently appointed candidate slug for {@code role}, when hired. */
    public Optional<String> appointment(StaffRole role) {
        Objects.requireNonNull(role, "role");
        return Optional.ofNullable(appointments.get(role));
    }

    /** Returns all current appointments keyed by role. */
    public Map<StaffRole, String> appointments() {
        return UnmodifiableEnumMap.copyOf(StaffRole.class, appointments);
    }

    /** Returns current experience for {@code role}. */
    public int experience(StaffRole role) {
        Objects.requireNonNull(role, "role");
        return currentExperience.get(role);
    }

    /** Returns a copy of all active role experience values. */
    public Map<StaffRole, Integer> currentExperienceMap() {
        return UnmodifiableEnumMap.copyOf(StaffRole.class, currentExperience);
    }

    /** Returns active developer research skills. */
    public DisciplineLevels currentSkills() {
        return currentSkills;
    }

    /** Returns active developer research skills keyed by {@link ResearchDiscipline} in canonical declaration order. */
    public Map<ResearchDiscipline, Integer> developerSkillMap() {
        return UnmodifiableEnumMap.<ResearchDiscipline, Integer>builder(ResearchDiscipline.class)
                .put(ResearchDiscipline.MATHEMATICS, currentSkills.mathematics())
                .put(ResearchDiscipline.PHYSICS, currentSkills.physics())
                .put(ResearchDiscipline.ELECTRONICS, currentSkills.electronics())
                .put(ResearchDiscipline.ARTIFICIAL_INTELLIGENCE, currentSkills.artificialIntelligence())
                .build();
    }

    /** Returns all active university courses keyed by role in canonical {@link StaffRole} order. */
    public Map<StaffRole, CourseSlot> courses() {
        return UnmodifiableEnumMap.copyOf(StaffRole.class, courses);
    }

    /** Returns the active university course slot for {@code role}, when enrolled. */
    public Optional<CourseSlot> course(StaffRole role) {
        Objects.requireNonNull(role, "role");
        return Optional.ofNullable(courses.get(role));
    }

    /** Returns the retained active tuition quote when one is waiting for a decision. */
    public Optional<CourseQuote> activeQuote() {
        return Optional.ofNullable(activeQuote);
    }

    /** Clears any retained active tuition quote without altering courses or treasury. */
    public void clearActiveQuote() {
        activeQuote = null;
    }

    /** Returns {@code true} when {@code role} is currently away attending a university course. */
    public boolean isAway(StaffRole role) {
        return courses.containsKey(Objects.requireNonNull(role, "role"));
    }

    /** Returns {@code true} when {@code role} is hired and not away at the university. */
    public boolean isAvailable(StaffRole role) {
        return appointments.containsKey(role) && !isAway(role);
    }

    /**
     * Hires {@code candidateId}, checking strictly higher rank before affordability, debiting {@code treasury},
     * preserving the outgoing incumbent's experience and developer skills in candidate memory, and cancelling any
     * replaced active course.
     */
    public HireResult hire(String candidateId, Treasury treasury) {
        Objects.requireNonNull(treasury, "treasury");
        CandidateProfile incoming = PersonnelCatalogue.candidate(candidateId);
        StaffRole role = incoming.role();
        String incumbentId = appointments.get(role);
        if (incumbentId != null) {
            if (incoming.id().equals(incumbentId)) {
                return HireResult.ALREADY_APPOINTED;
            }
            if (incoming.grade() <= PersonnelCatalogue.candidate(incumbentId).grade()) {
                return HireResult.NOT_SKILLED;
            }
        }
        if (!treasury.spend(incoming.hireCost())) {
            return HireResult.INSUFFICIENT_FUNDS;
        }
        if (incumbentId != null) {
            CandidateMemory prior = candidateMemory.get(incumbentId);
            DisciplineLevels savedSkills = role == StaffRole.DEVELOPER ? currentSkills : prior.skills();
            candidateMemory.put(
                    incumbentId, new CandidateMemory(incumbentId, currentExperience.get(role), savedSkills));
        }
        cancelCourse(role);
        if (activeQuote != null && activeQuote.role() == role) {
            activeQuote = null;
        }
        CandidateMemory incomingMemory = candidateMemory.get(incoming.id());
        appointments.put(role, incoming.id());
        currentExperience.put(role, incomingMemory.experience());
        if (role == StaffRole.DEVELOPER) {
            currentSkills = incomingMemory.skills();
        }
        return HireResult.HIRED;
    }

    /**
     * Checks university eligibility for {@code role} and computes a new tuition quote retained as the single active
     * quote until confirmed, replaced, or cancelled.
     */
    public QuoteResult requestCourseQuote(
            StaffRole role,
            int developerCourse,
            int storyGrade,
            int finishedPoweredUniversities,
            boolean universityCoursesEnabled,
            SemanticRandom random) {
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(random, "random");
        QuoteResult refusal = checkEligibility(
                role, developerCourse, storyGrade, finishedPoweredUniversities, universityCoursesEnabled);
        if (refusal != null) {
            return refusal;
        }
        int courseCode = role == StaffRole.DEVELOPER ? developerCourse : 0;
        long price = (random.nextWord(QUOTE_PRICE_RANDOM_BOUND) + (long) currentExperience.get(role)) * 1_000L;
        activeQuote = new CourseQuote(role, courseCode, price);
        return new QuoteResult.Quoted(role, courseCode, price);
    }

    /** Restores or sets an exact settled tuition quote without rolling RNG (for example when loading native state). */
    public void restoreActiveQuote(CourseQuote quote) {
        Objects.requireNonNull(quote, "quote");
        this.activeQuote = quote;
    }

    /**
     * Confirms enrolment against the active tuition quote, checking only that the quoted staff member remains hired and
     * not away and that {@code treasury} can cover the retained price before drawing course duration.
     */
    public CourseStartResult startQuotedCourse(Treasury treasury, SemanticRandom random) {
        Objects.requireNonNull(treasury, "treasury");
        Objects.requireNonNull(random, "random");
        if (activeQuote == null) {
            return CourseStartResult.NO_ACTIVE_QUOTE;
        }
        StaffRole role = activeQuote.role();
        if (!appointments.containsKey(role) || isAway(role)) {
            return CourseStartResult.UNAVAILABLE;
        }
        if (!treasury.spend(activeQuote.price())) {
            return CourseStartResult.INSUFFICIENT_FUNDS;
        }
        int hours = random.nextWord(COURSE_DURATION_RANDOM_BOUND) + COURSE_DURATION_BASE;
        var slot = new CourseSlot(role, hours, activeQuote.developerCourse());
        courses.put(slot.role(), slot);
        activeQuote = null;
        return CourseStartResult.STARTED;
    }

    /**
     * Executes one hourly personnel step: passive experience draws for hired roles followed by active course countdown
     * and completion in canonical {@link StaffRole} order.
     */
    public List<StaffRole> advanceHour(SemanticRandom random, int storyGrade) {
        Objects.requireNonNull(random, "random");
        advancePassiveExperience(random);

        var returned = new ArrayList<StaffRole>(StaffRole.values().length);
        for (StaffRole role : StaffRole.values()) {
            if (advanceCourseHour(role, random, storyGrade)) {
                returned.add(role);
            }
        }
        return List.copyOf(returned);
    }

    /** Draws one hourly bound-100 passive experience roll for each hired role in canonical order. */
    public void advancePassiveExperience(SemanticRandom random) {
        Objects.requireNonNull(random, "random");
        for (StaffRole role : StaffRole.values()) {
            String hiredId = appointments.get(role);
            if (hiredId == null) {
                continue;
            }
            if (random.nextWord(HOURLY_EXP_RANDOM_BOUND) == 0) {
                int cap = PersonnelCatalogue.candidate(hiredId).experienceCap();
                int exp = currentExperience.get(role);
                if (cap > exp) {
                    int nextExp = exp + 1;
                    currentExperience.put(role, nextExp);
                    syncCandidateMemory(role, hiredId, nextExp);
                }
            }
        }
    }

    /**
     * Advances the active course slot for {@code role} by one hour and applies completion results when remaining hours
     * reach zero.
     */
    public boolean advanceCourseHour(StaffRole role, SemanticRandom random, int storyGrade) {
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(random, "random");
        CourseSlot slot = courses.get(role);
        if (slot == null) {
            return false;
        }
        int remaining = slot.remainingHours() - 1;
        if (remaining <= 0) {
            courses.remove(role);
            applyCourseResults(role, slot.developerCourse(), storyGrade, random);
            return true;
        }
        courses.put(role, new CourseSlot(role, remaining, slot.developerCourse()));
        return false;
    }

    private QuoteResult checkEligibility(
            StaffRole role,
            int developerCourse,
            int storyGrade,
            int finishedPoweredUniversities,
            boolean universityCoursesEnabled) {
        String hiredId = appointments.get(role);
        if (hiredId == null) {
            return QuoteResult.Refusal.STAFF_NOT_HIRED;
        }
        if (isAway(role)) {
            return QuoteResult.Refusal.STAFF_AWAY;
        }
        CandidateProfile profile = PersonnelCatalogue.candidate(hiredId);
        if (role != StaffRole.DEVELOPER && profile.experienceCap() <= currentExperience.get(role)) {
            return QuoteResult.Refusal.AT_EXPERIENCE_CAP;
        }
        if (universityCoursesEnabled && finishedPoweredUniversities <= 0) {
            return QuoteResult.Refusal.NO_UNIVERSITY;
        }
        int capacity = universityCoursesEnabled ? finishedPoweredUniversities : 1;
        if (activeCourseCount() >= capacity) {
            return QuoteResult.Refusal.UNIVERSITY_BUSY;
        }
        if (role == StaffRole.DEVELOPER
                && !PersonnelCatalogue.canDeveloperBenefitFromCourse(
                        developerCourse, storyGrade, profile.grade(), currentSkills)) {
            return QuoteResult.Refusal.NO_HIGHER_SKILL_NEEDED;
        }
        return null;
    }

    private int activeCourseCount() {
        return courses.size();
    }

    private void cancelCourse(StaffRole role) {
        courses.remove(role);
    }

    private void applyCourseResults(StaffRole role, int developerCourse, int storyGrade, SemanticRandom random) {
        String hiredId = appointments.get(role);
        if (hiredId == null) {
            return;
        }
        CandidateProfile profile = PersonnelCatalogue.candidate(hiredId);
        int gain = random.nextWord(COURSE_EXP_RANDOM_BOUND) + COURSE_EXP_BASE;
        int nextExp = Math.min(currentExperience.get(role) + gain, profile.experienceCap());
        currentExperience.put(role, nextExp);
        if (role == StaffRole.DEVELOPER) {
            DisciplineLevels bonus = PersonnelCatalogue.developerCourseBonuses(developerCourse);
            int grade = profile.grade();
            currentSkills = new DisciplineLevels(
                    Math.min(
                            currentSkills.mathematics() + bonus.mathematics(),
                            PersonnelCatalogue.developerSkillCap(storyGrade, grade, ResearchDiscipline.MATHEMATICS)),
                    Math.min(
                            currentSkills.physics() + bonus.physics(),
                            PersonnelCatalogue.developerSkillCap(storyGrade, grade, ResearchDiscipline.PHYSICS)),
                    Math.min(
                            currentSkills.electronics() + bonus.electronics(),
                            PersonnelCatalogue.developerSkillCap(storyGrade, grade, ResearchDiscipline.ELECTRONICS)),
                    Math.min(
                            currentSkills.artificialIntelligence() + bonus.artificialIntelligence(),
                            PersonnelCatalogue.developerSkillCap(
                                    storyGrade, grade, ResearchDiscipline.ARTIFICIAL_INTELLIGENCE)));
        }
        syncCandidateMemory(role, hiredId, nextExp);
    }

    private void syncCandidateMemory(StaffRole role, String candidateId, int exp) {
        CandidateMemory prior = candidateMemory.get(candidateId);
        DisciplineLevels skills = role == StaffRole.DEVELOPER ? currentSkills : prior.skills();
        candidateMemory.put(candidateId, new CandidateMemory(candidateId, exp, skills));
    }
}
