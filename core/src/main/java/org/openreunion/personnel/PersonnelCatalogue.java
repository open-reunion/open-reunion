package org.openreunion.personnel;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.ResearchDiscipline;
import org.openreunion.model.StaffRole;

/** Static roster definitions, hire costs, experience caps, and developer skill tier limits. */
public final class PersonnelCatalogue {
    public static final int MIN_DEVELOPER_COURSE = 1;
    public static final int MAX_DEVELOPER_COURSE = 4;

    private static final List<CandidateProfile> CANDIDATES = List.of(
            new CandidateProfile("bruce-jordan", StaffRole.PILOT, 1, 4_500, 10, 30, DisciplineLevels.ZERO),
            new CandidateProfile("jack-benson", StaffRole.PILOT, 2, 25_000, 20, 70, DisciplineLevels.ZERO),
            new CandidateProfile("julie-anne-roxford", StaffRole.PILOT, 3, 120_000, 40, 90, DisciplineLevels.ZERO),
            new CandidateProfile("arwen-nielson", StaffRole.BUILDER, 1, 1_000, 10, 30, DisciplineLevels.ZERO),
            new CandidateProfile("elanor-brady", StaffRole.BUILDER, 2, 26_000, 20, 70, DisciplineLevels.ZERO),
            new CandidateProfile("william-forbs", StaffRole.BUILDER, 3, 70_000, 40, 90, DisciplineLevels.ZERO),
            new CandidateProfile("michael-james", StaffRole.FIGHTER, 1, 3_800, 10, 30, DisciplineLevels.ZERO),
            new CandidateProfile("kyle-douglas", StaffRole.FIGHTER, 2, 45_000, 20, 70, DisciplineLevels.ZERO),
            new CandidateProfile("mach", StaffRole.FIGHTER, 3, 300_000, 40, 90, DisciplineLevels.ZERO),
            new CandidateProfile(
                    "sapphire-fox", StaffRole.DEVELOPER, 1, 2_400, 10, 30, new DisciplineLevels(1, 2, 2, 1)),
            new CandidateProfile(
                    "thomas-dempsey", StaffRole.DEVELOPER, 2, 15_000, 20, 70, new DisciplineLevels(3, 3, 4, 2)),
            new CandidateProfile("klaatoo", StaffRole.DEVELOPER, 3, 250_000, 40, 90, new DisciplineLevels(5, 7, 6, 5)));

    private static final Map<String, CandidateProfile> BY_ID = buildIndex();

    private static final DisciplineLevels[][] DEVELOPER_SKILL_CAPS = {
        {new DisciplineLevels(1, 2, 2, 1), new DisciplineLevels(3, 3, 4, 2), new DisciplineLevels(5, 7, 6, 5)},
        {new DisciplineLevels(4, 3, 3, 2), new DisciplineLevels(5, 6, 5, 2), new DisciplineLevels(9, 9, 9, 9)},
        {new DisciplineLevels(4, 4, 4, 4), new DisciplineLevels(6, 7, 7, 5), new DisciplineLevels(9, 9, 9, 9)},
        {new DisciplineLevels(4, 4, 5, 4), new DisciplineLevels(7, 7, 7, 7), new DisciplineLevels(9, 9, 9, 9)},
        {new DisciplineLevels(4, 4, 4, 4), new DisciplineLevels(7, 7, 7, 7), new DisciplineLevels(9, 9, 9, 9)},
        {new DisciplineLevels(4, 4, 4, 4), new DisciplineLevels(7, 7, 7, 7), new DisciplineLevels(9, 9, 9, 9)},
        {new DisciplineLevels(4, 4, 4, 4), new DisciplineLevels(7, 7, 7, 7), new DisciplineLevels(9, 9, 9, 9)}
    };

    private static final DisciplineLevels[] COURSE_GAINS = {
        new DisciplineLevels(2, 1, 0, 0),
        new DisciplineLevels(0, 2, 1, 0),
        new DisciplineLevels(1, 0, 2, 0),
        new DisciplineLevels(0, 0, 0, 2)
    };

    private PersonnelCatalogue() {}

    /** Returns all twelve candidates in canonical roster order. */
    public static List<CandidateProfile> allCandidates() {
        return CANDIDATES;
    }

    /** Resolves a candidate profile by canonical slug, rejecting unknown IDs. */
    public static CandidateProfile candidate(String id) {
        Objects.requireNonNull(id, "id");
        CandidateProfile profile = BY_ID.get(id);
        if (profile == null) {
            throw new IllegalArgumentException("Unknown staff candidate: " + id);
        }
        return profile;
    }

    /** Returns all three candidates belonging to {@code role} in grade order. */
    public static List<CandidateProfile> candidatesForRole(StaffRole role) {
        Objects.requireNonNull(role, "role");
        return CANDIDATES.stream().filter(c -> c.role() == role).toList();
    }

    /**
     * Returns the developer skill ceiling for {@code storyGrade} ({@code 0..6}), candidate {@code grade}, and
     * discipline.
     */
    public static int developerSkillCap(int storyGrade, int candidateGrade, ResearchDiscipline discipline) {
        Objects.requireNonNull(discipline, "discipline");
        if (storyGrade < 0 || candidateGrade < 1 || candidateGrade > 3) {
            throw new IllegalArgumentException(
                    "Invalid storyGrade=" + storyGrade + " or candidateGrade=" + candidateGrade);
        }
        int clampedStage = Math.min(storyGrade, DEVELOPER_SKILL_CAPS.length - 1);
        return DEVELOPER_SKILL_CAPS[clampedStage][candidateGrade - 1].get(discipline);
    }

    /** Returns the skill bonuses conferred on developer course completion ({@code courseNumber} {@code 1..4}). */
    public static DisciplineLevels developerCourseBonuses(int courseNumber) {
        if (courseNumber < MIN_DEVELOPER_COURSE || courseNumber > MAX_DEVELOPER_COURSE) {
            throw new IllegalArgumentException("Invalid developer course number: " + courseNumber);
        }
        return COURSE_GAINS[courseNumber - 1];
    }

    /** Returns {@code true} when developer course {@code courseNumber} can still raise at least one target skill. */
    public static boolean canDeveloperBenefitFromCourse(
            int courseNumber, int storyGrade, int candidateGrade, DisciplineLevels currentSkills) {
        Objects.requireNonNull(currentSkills, "currentSkills");
        return switch (courseNumber) {
            case 1 ->
                currentSkills.mathematics()
                                < developerSkillCap(storyGrade, candidateGrade, ResearchDiscipline.MATHEMATICS)
                        || currentSkills.physics()
                                < developerSkillCap(storyGrade, candidateGrade, ResearchDiscipline.PHYSICS);
            case 2 ->
                currentSkills.physics() < developerSkillCap(storyGrade, candidateGrade, ResearchDiscipline.PHYSICS)
                        || currentSkills.electronics()
                                < developerSkillCap(storyGrade, candidateGrade, ResearchDiscipline.ELECTRONICS);
            case 3 ->
                currentSkills.mathematics()
                                < developerSkillCap(storyGrade, candidateGrade, ResearchDiscipline.MATHEMATICS)
                        || currentSkills.electronics()
                                < developerSkillCap(storyGrade, candidateGrade, ResearchDiscipline.ELECTRONICS);
            case 4 ->
                currentSkills.artificialIntelligence()
                        < developerSkillCap(storyGrade, candidateGrade, ResearchDiscipline.ARTIFICIAL_INTELLIGENCE);
            default -> throw new IllegalArgumentException("Invalid developer course number: " + courseNumber);
        };
    }

    private static Map<String, CandidateProfile> buildIndex() {
        var map = new LinkedHashMap<String, CandidateProfile>(CANDIDATES.size());
        for (CandidateProfile profile : CANDIDATES) {
            map.put(profile.id(), profile);
        }
        return Map.copyOf(map);
    }
}
