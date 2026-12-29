package org.openreunion.personnel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.ResearchDiscipline;
import org.openreunion.model.StaffRole;
import org.openreunion.random.DrawTapeEntry;
import org.openreunion.random.DrawTapeRandom;
import org.openreunion.treasury.Treasury;

class PersonnelStateTest {
    @Test
    @DisplayName(
            "PersonnelCatalogue defines all twelve candidates with exact hire costs, experience caps, and developer skill tiers")
    void catalogueDefinesAllTwelveCandidatesAndDeveloperCaps() {
        assertThat(PersonnelCatalogue.allCandidates()).hasSize(12);
        CandidateProfile bruce = PersonnelCatalogue.candidate("bruce-jordan");
        assertThat(bruce.role()).isEqualTo(StaffRole.PILOT);
        assertThat(bruce.hireCost()).isEqualTo(4_500);
        assertThat(bruce.startingExperience()).isEqualTo(10);
        assertThat(bruce.experienceCap()).isEqualTo(30);

        CandidateProfile klaatoo = PersonnelCatalogue.candidate("klaatoo");
        assertThat(klaatoo.role()).isEqualTo(StaffRole.DEVELOPER);
        assertThat(klaatoo.hireCost()).isEqualTo(250_000);
        assertThat(klaatoo.experienceCap()).isEqualTo(90);
        assertThat(klaatoo.startingSkills().get(ResearchDiscipline.PHYSICS)).isEqualTo(7);

        // Developer stage caps widen across story grades.
        assertThat(PersonnelCatalogue.developerSkillCap(0, klaatoo.grade(), ResearchDiscipline.PHYSICS))
                .isEqualTo(7);
        assertThat(PersonnelCatalogue.developerSkillCap(1, klaatoo.grade(), ResearchDiscipline.PHYSICS))
                .isEqualTo(9);
        assertThat(PersonnelCatalogue.developerSkillCap(
                        0, PersonnelCatalogue.candidate("sapphire-fox").grade(), ResearchDiscipline.MATHEMATICS))
                .isEqualTo(1);
        assertThat(PersonnelCatalogue.developerSkillCap(
                        2, PersonnelCatalogue.candidate("thomas-dempsey").grade(), ResearchDiscipline.ELECTRONICS))
                .isEqualTo(7);
    }

    @Test
    @DisplayName(
            "Paid hiring enforces strictly higher rank before affordability, cancels replaced staff courses, and preserves candidate memory across dismissal")
    void hireChecksFundsAndPreservesCandidateMemoryAcrossDismissal() {
        var personnel = PersonnelState.initial();
        var treasury = new Treasury(30_000L, 0);

        // Insufficient funds rejected cleanly with zero mutation.
        HireResult unaffordable = personnel.hire("klaatoo", treasury);
        assertThat(unaffordable).isEqualTo(HireResult.INSUFFICIENT_FUNDS);
        assertThat(treasury.credits()).isEqualTo(30_000L);
        assertThat(personnel.appointment(StaffRole.DEVELOPER)).isEmpty();

        // Hire grade-1 builder.
        assertThat(personnel.hire("arwen-nielson", treasury)).isEqualTo(HireResult.HIRED);
        assertThat(treasury.credits()).isEqualTo(29_000L);
        assertThat(personnel.experience(StaffRole.BUILDER)).isEqualTo(10);

        // Duplicate hire of same candidate rejected cleanly.
        assertThat(personnel.hire("arwen-nielson", treasury)).isEqualTo(HireResult.ALREADY_APPOINTED);
        assertThat(treasury.credits()).isEqualTo(29_000L);

        // Grow experience on builder via controlled hourly RNG (100-bound draw 0).
        personnel.advanceHour(new DrawTapeRandom(List.of(new DrawTapeEntry.Word(100, 0))), 0);
        assertThat(personnel.experience(StaffRole.BUILDER)).isEqualTo(11);

        // Enrol builder in a course (cost quote + duration draw), then replace builder -> cancels active course.
        var quoteRng = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(10, 3), new DrawTapeEntry.Word(20, 5)));
        QuoteResult quote = personnel.requestCourseQuote(StaffRole.BUILDER, 0, 0, 1, false, quoteRng);
        assertThat(quote).isEqualTo(new QuoteResult.Quoted(StaffRole.BUILDER, 0, 14_000L));
        assertThat(personnel.startQuotedCourse(treasury, quoteRng)).isEqualTo(CourseStartResult.STARTED);
        assertThat(treasury.credits()).isEqualTo(15_000L);
        assertThat(personnel.isAway(StaffRole.BUILDER)).isTrue();
        assertThat(personnel.isAvailable(StaffRole.BUILDER)).isFalse();

        // Replacing builder fails cleanly when funds are short.
        assertThat(personnel.hire("elanor-brady", treasury)).isEqualTo(HireResult.INSUFFICIENT_FUNDS);
        assertThat(personnel.isAway(StaffRole.BUILDER)).isTrue();

        // Refund enough to replace builder; dismissal saves Arwen's exp (11) and cancels Arwen's course.
        treasury.credit(20_000L);
        assertThat(personnel.hire("elanor-brady", treasury)).isEqualTo(HireResult.HIRED);
        assertThat(personnel.isAway(StaffRole.BUILDER)).isFalse();
        assertThat(personnel.appointment(StaffRole.BUILDER)).contains("elanor-brady");
        assertThat(personnel.experience(StaffRole.BUILDER)).isEqualTo(20);
        assertThat(personnel.candidateMemory().stream()
                        .filter(m -> "arwen-nielson".equals(m.candidateId()))
                        .findFirst()
                        .orElseThrow()
                        .experience())
                .isEqualTo(11);

        // Inferior-rank candidate is refused before affordability, preserving credits, incumbent, course, quote, and
        // memory even if credits are below Arwen's cost.
        var brokeTreasury = new Treasury(500L, 0);
        assertThat(personnel.hire("arwen-nielson", brokeTreasury)).isEqualTo(HireResult.NOT_SKILLED);
        assertThat(brokeTreasury.credits()).isEqualTo(500L);
        assertThat(personnel.appointment(StaffRole.BUILDER)).contains("elanor-brady");
        assertThat(personnel.experience(StaffRole.BUILDER)).isEqualTo(20);

        // Train rank-2 Elanor above rank-3 William's starting XP (40), then verify rank-3 upgrade uses rank not XP.
        treasury.credit(100_000L);
        var trainElanorRng = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(10, 0), new DrawTapeEntry.Word(20, 0)));
        assertThat(personnel.requestCourseQuote(StaffRole.BUILDER, 0, 0, 1, false, trainElanorRng))
                .isInstanceOf(QuoteResult.Quoted.class);
        assertThat(personnel.startQuotedCourse(treasury, trainElanorRng)).isEqualTo(CourseStartResult.STARTED);
        for (int i = 0; i < 50; i++) {
            var hourRng = new DrawTapeRandom(
                    i == 49
                            ? List.of(new DrawTapeEntry.Word(100, 50), new DrawTapeEntry.Word(4, 0))
                            : List.of(new DrawTapeEntry.Word(100, 50)));
            personnel.advanceHour(hourRng, 0);
        }
        assertThat(personnel.experience(StaffRole.BUILDER)).isEqualTo(70);

        treasury.credit(100_000L);
        long creditsBeforeUpgrade = treasury.credits();
        assertThat(personnel.hire("william-forbs", treasury)).isEqualTo(HireResult.HIRED);
        assertThat(treasury.credits()).isEqualTo(creditsBeforeUpgrade - 70_000L);
        assertThat(personnel.appointment(StaffRole.BUILDER)).contains("william-forbs");
        assertThat(personnel.experience(StaffRole.BUILDER)).isEqualTo(40);
        assertThat(personnel.candidateMemory().stream()
                        .filter(m -> "elanor-brady".equals(m.candidateId()))
                        .findFirst()
                        .orElseThrow()
                        .experience())
                .isEqualTo(70);
    }

    @Test
    @DisplayName("Concurrent university courses complete independently by remaining hours without double-decrementing")
    void universityCoursesCompleteIndependentlyWithoutDoubleDecrement() {
        var personnel = PersonnelState.initial();
        var treasury = new Treasury(500_000L, 0);
        assertThat(personnel.hire("arwen-nielson", treasury)).isEqualTo(HireResult.HIRED);
        assertThat(personnel.hire("bruce-jordan", treasury)).isEqualTo(HireResult.HIRED);
        assertThat(personnel.hire("sapphire-fox", treasury)).isEqualTo(HireResult.HIRED);

        // Single concurrent slot when UNIVERSITY_COURSES is disabled even if 3 universities are built.
        var rng1 = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(10, 0), new DrawTapeEntry.Word(20, 0)));
        assertThat(personnel.requestCourseQuote(StaffRole.PILOT, 0, 1, 3, false, rng1))
                .isInstanceOf(QuoteResult.Quoted.class);
        assertThat(personnel.startQuotedCourse(treasury, rng1)).isEqualTo(CourseStartResult.STARTED);
        assertThat(personnel.requestCourseQuote(StaffRole.BUILDER, 0, 1, 3, false, new DrawTapeRandom(List.of())))
                .isEqualTo(QuoteResult.Refusal.UNIVERSITY_BUSY);

        // With UNIVERSITY_COURSES enabled and 0 universities, enrolment is refused.
        assertThat(personnel.requestCourseQuote(StaffRole.BUILDER, 0, 1, 0, true, new DrawTapeRandom(List.of())))
                .isEqualTo(QuoteResult.Refusal.NO_UNIVERSITY);

        // With 3 finished powered universities and UNIVERSITY_COURSES enabled, builder and developer can also enrol.
        var rng2 = new DrawTapeRandom(List.of(
                new DrawTapeEntry.Word(10, 0),
                new DrawTapeEntry.Word(20, 1),
                new DrawTapeEntry.Word(10, 0),
                new DrawTapeEntry.Word(20, 2)));
        assertThat(personnel.requestCourseQuote(StaffRole.BUILDER, 0, 1, 3, true, rng2))
                .isInstanceOf(QuoteResult.Quoted.class);
        assertThat(personnel.startQuotedCourse(treasury, rng2)).isEqualTo(CourseStartResult.STARTED);

        assertThat(personnel.requestCourseQuote(StaffRole.DEVELOPER, 4, 1, 3, true, rng2))
                .isInstanceOf(QuoteResult.Quoted.class);
        assertThat(personnel.startQuotedCourse(treasury, rng2)).isEqualTo(CourseStartResult.STARTED);

        assertThat(personnel.activeQuote()).isEmpty();
        assertThat(personnel.isAway(StaffRole.PILOT)).isTrue();
        assertThat(personnel.isAway(StaffRole.BUILDER)).isTrue();
        assertThat(personnel.isAway(StaffRole.DEVELOPER)).isTrue();

        // Advance 49 hours with non-zero experience RNG draws -> remaining hours at (1, 2, 3), still away.
        for (int i = 0; i < 49; i++) {
            var hourRng = new DrawTapeRandom(List.of(
                    new DrawTapeEntry.Word(100, 50), new DrawTapeEntry.Word(100, 50), new DrawTapeEntry.Word(100, 50)));
            personnel.advanceHour(hourRng, 1);
        }
        assertThat(personnel.courses()).hasSize(3);
        assertThat(personnel.course(StaffRole.PILOT).orElseThrow().remainingHours())
                .isEqualTo(1);
        assertThat(personnel.course(StaffRole.BUILDER).orElseThrow().remainingHours())
                .isEqualTo(2);
        assertThat(personnel.course(StaffRole.DEVELOPER).orElseThrow().remainingHours())
                .isEqualTo(3);

        // Hour 50: pilot finishes (+105+2 capped to 30) and builder/developer tick down to (1, 2).
        var hour50Rng = new DrawTapeRandom(List.of(
                new DrawTapeEntry.Word(100, 50),
                new DrawTapeEntry.Word(100, 50),
                new DrawTapeEntry.Word(100, 50),
                new DrawTapeEntry.Word(4, 2)));
        List<StaffRole> returned50 = personnel.advanceHour(hour50Rng, 1);
        assertThat(returned50).containsExactly(StaffRole.PILOT);
        assertThat(personnel.experience(StaffRole.PILOT)).isEqualTo(30);
        assertThat(personnel.course(StaffRole.PILOT)).isEmpty();
        assertThat(personnel.course(StaffRole.BUILDER)).get().satisfies(slot -> {
            assertThat(slot.role()).isEqualTo(StaffRole.BUILDER);
            assertThat(slot.remainingHours()).isEqualTo(1);
        });
        assertThat(personnel.isAway(StaffRole.BUILDER)).isTrue();
        assertThat(personnel.courses()).hasSize(2);
        assertThat(personnel.course(StaffRole.DEVELOPER).orElseThrow().remainingHours())
                .isEqualTo(2);

        // Hour 51: builder finishes cleanly; developer ticks down to 1.
        var hour51Rng = new DrawTapeRandom(List.of(
                new DrawTapeEntry.Word(100, 50),
                new DrawTapeEntry.Word(100, 50),
                new DrawTapeEntry.Word(100, 50),
                new DrawTapeEntry.Word(4, 1)));
        List<StaffRole> returned51 = personnel.advanceHour(hour51Rng, 1);
        assertThat(returned51).containsExactly(StaffRole.BUILDER);
        assertThat(personnel.experience(StaffRole.BUILDER)).isEqualTo(30);
        assertThat(personnel.course(StaffRole.BUILDER)).isEmpty();
        assertThat(personnel.course(StaffRole.DEVELOPER)).get().satisfies(slot -> {
            assertThat(slot.role()).isEqualTo(StaffRole.DEVELOPER);
            assertThat(slot.remainingHours()).isEqualTo(1);
            assertThat(slot.developerCourse()).isEqualTo(4);
        });

        // Hour 52: developer AI course returns -> AI skill +2 (1+2=3 capped at stage 1 sapphire-fox cap 2).
        var hour52Rng = new DrawTapeRandom(List.of(
                new DrawTapeEntry.Word(100, 50),
                new DrawTapeEntry.Word(100, 50),
                new DrawTapeEntry.Word(100, 50),
                new DrawTapeEntry.Word(4, 0)));
        List<StaffRole> returned52 = personnel.advanceHour(hour52Rng, 1);
        assertThat(returned52).containsExactly(StaffRole.DEVELOPER);
        assertThat(personnel.currentSkills().get(ResearchDiscipline.ARTIFICIAL_INTELLIGENCE))
                .isEqualTo(2);
        assertThat(personnel.courses()).isEmpty();

        assertThatThrownBy(() -> PersonnelCatalogue.candidate("unknown")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName(
            "Active course quote confirms against retained quote and funds only, and capped non-developers report cap refusal before missing or busy universities")
    void singleActiveQuotePersistsUntilReplacedOrConsumed() {
        var personnel = PersonnelState.initial();
        var treasury = new Treasury(100_000L, 0);
        assertThat(personnel.hire("sapphire-fox", treasury)).isEqualTo(HireResult.HIRED);

        // With UNIVERSITY_COURSES enabled and 0 universities, developer reports NO_UNIVERSITY before skill-need check.
        assertThat(personnel.requestCourseQuote(StaffRole.DEVELOPER, 4, 0, 0, true, new DrawTapeRandom(List.of())))
                .isEqualTo(QuoteResult.Refusal.NO_UNIVERSITY);

        // On story stage 0 with university available, Sapphire Fox starts at [1,2,2,1] -> NO_HIGHER_SKILL_NEEDED.
        assertThat(personnel.requestCourseQuote(StaffRole.DEVELOPER, 4, 0, 1, false, new DrawTapeRandom(List.of())))
                .isEqualTo(QuoteResult.Refusal.NO_HIGHER_SKILL_NEEDED);

        // At story stage 1, Sapphire Fox can take AI course 4 -> quoted once and retained.
        var rng = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(10, 4)));
        QuoteResult quote = personnel.requestCourseQuote(StaffRole.DEVELOPER, 4, 1, 1, false, rng);
        assertThat(quote).isEqualTo(new QuoteResult.Quoted(StaffRole.DEVELOPER, 4, 14_000L));
        assertThat(personnel.activeQuote()).contains(new CourseQuote(StaffRole.DEVELOPER, 4, 14_000L));

        // Failed start due to empty treasury keeps active quote untouched.
        var emptyTreasury = new Treasury(1_000L, 0);
        assertThat(personnel.startQuotedCourse(emptyTreasury, new DrawTapeRandom(List.of())))
                .isEqualTo(CourseStartResult.INSUFFICIENT_FUNDS);
        assertThat(personnel.activeQuote()).contains(new CourseQuote(StaffRole.DEVELOPER, 4, 14_000L));

        // Once quoted, confirmation checks only retained quote + funds (and hired/not-away), drawing duration once.
        var durationRng = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(20, 7)));
        assertThat(personnel.startQuotedCourse(treasury, durationRng)).isEqualTo(CourseStartResult.STARTED);
        assertThat(treasury.credits()).isEqualTo(83_600L);
        assertThat(durationRng.drawCount()).isEqualTo(1L);
        assertThat(personnel.isAway(StaffRole.DEVELOPER)).isTrue();
        assertThat(personnel.course(StaffRole.DEVELOPER).orElseThrow().remainingHours())
                .isEqualTo(57);

        // Capped non-developer overrides NO_UNIVERSITY and UNIVERSITY_BUSY with AT_EXPERIENCE_CAP.
        assertThat(personnel.hire("bruce-jordan", treasury)).isEqualTo(HireResult.HIRED);
        var capRng = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(10, 0), new DrawTapeEntry.Word(20, 0)));
        assertThat(personnel.requestCourseQuote(StaffRole.PILOT, 0, 1, 2, true, capRng))
                .isInstanceOf(QuoteResult.Quoted.class);
        assertThat(personnel.startQuotedCourse(treasury, capRng)).isEqualTo(CourseStartResult.STARTED);
        for (int i = 0; i < 50; i++) {
            var hourRng = new DrawTapeRandom(
                    i == 49
                            ? List.of(
                                    new DrawTapeEntry.Word(100, 50),
                                    new DrawTapeEntry.Word(100, 50),
                                    new DrawTapeEntry.Word(4, 0))
                            : List.of(new DrawTapeEntry.Word(100, 50), new DrawTapeEntry.Word(100, 50)));
            personnel.advanceHour(hourRng, 1);
        }
        assertThat(personnel.experience(StaffRole.PILOT)).isEqualTo(30);
        // Developer is still away (capacity 1 when universityCoursesEnabled=false) AND 0 universities when enabled:
        assertThat(personnel.requestCourseQuote(StaffRole.PILOT, 0, 1, 0, true, new DrawTapeRandom(List.of())))
                .isEqualTo(QuoteResult.Refusal.AT_EXPERIENCE_CAP);
        assertThat(personnel.requestCourseQuote(StaffRole.PILOT, 0, 1, 1, false, new DrawTapeRandom(List.of())))
                .isEqualTo(QuoteResult.Refusal.AT_EXPERIENCE_CAP);
    }

    @Test
    @DisplayName(
            "startQuotedCourse reports NO_ACTIVE_QUOTE when idle and UNAVAILABLE when quoted role is unhired or away")
    void startQuotedCourseReportsNoActiveQuoteAndUnavailableStates() {
        var personnel = PersonnelState.initial();
        var treasury = new Treasury(50_000L, 0);

        // No active quote -> NO_ACTIVE_QUOTE with zero RNG draw or treasury spend.
        var noQuoteRng = new DrawTapeRandom(List.of());
        assertThat(personnel.startQuotedCourse(treasury, noQuoteRng)).isEqualTo(CourseStartResult.NO_ACTIVE_QUOTE);
        assertThat(treasury.credits()).isEqualTo(50_000L);
        assertThat(noQuoteRng.drawCount()).isZero();

        // Restored quote whose role is not currently appointed -> UNAVAILABLE, quote preserved, zero spend/draws.
        var restoredPilotQuote = new CourseQuote(StaffRole.PILOT, 0, 10_000L);
        personnel.restoreActiveQuote(restoredPilotQuote);
        var unhiredRng = new DrawTapeRandom(List.of());
        assertThat(personnel.startQuotedCourse(treasury, unhiredRng)).isEqualTo(CourseStartResult.UNAVAILABLE);
        assertThat(treasury.credits()).isEqualTo(50_000L);
        assertThat(unhiredRng.drawCount()).isZero();
        assertThat(personnel.activeQuote()).contains(restoredPilotQuote);

        // Hire pilot, send pilot away on a real course, then restore a pilot quote -> UNAVAILABLE (already away).
        assertThat(personnel.hire("bruce-jordan", treasury)).isEqualTo(HireResult.HIRED);
        long creditsAfterHire = treasury.credits();
        assertThat(personnel.activeQuote()).isEmpty();
        var quoteAndStartRng =
                new DrawTapeRandom(List.of(new DrawTapeEntry.Word(10, 2), new DrawTapeEntry.Word(20, 4)));
        assertThat(personnel.requestCourseQuote(StaffRole.PILOT, 0, 0, 1, false, quoteAndStartRng))
                .isEqualTo(new QuoteResult.Quoted(StaffRole.PILOT, 0, 12_000L));
        assertThat(personnel.startQuotedCourse(treasury, quoteAndStartRng)).isEqualTo(CourseStartResult.STARTED);
        assertThat(personnel.isAway(StaffRole.PILOT)).isTrue();
        long creditsWhileAway = treasury.credits();
        assertThat(creditsWhileAway).isEqualTo(creditsAfterHire - 12_000L);

        personnel.restoreActiveQuote(restoredPilotQuote);
        var awayRng = new DrawTapeRandom(List.of());
        assertThat(personnel.startQuotedCourse(treasury, awayRng)).isEqualTo(CourseStartResult.UNAVAILABLE);
        assertThat(treasury.credits()).isEqualTo(creditsWhileAway);
        assertThat(awayRng.drawCount()).isZero();
    }

    @Test
    @DisplayName(
            "Same-hour course completions iterate and draw RNG in canonical PILOT-BUILDER-FIGHTER-DEVELOPER order regardless of enrolment order")
    void sameHourCompletionsFollowCanonicalRoleOrder() {
        var personnel = PersonnelState.initial();
        var treasury = new Treasury(500_000L, 0);
        assertThat(personnel.hire("sapphire-fox", treasury)).isEqualTo(HireResult.HIRED);
        assertThat(personnel.hire("michael-james", treasury)).isEqualTo(HireResult.HIRED);
        assertThat(personnel.hire("arwen-nielson", treasury)).isEqualTo(HireResult.HIRED);
        assertThat(personnel.hire("bruce-jordan", treasury)).isEqualTo(HireResult.HIRED);

        // Enrol in reverse ordinal order so insertion order differs from canonical StaffRole order.
        var enrolRng = new DrawTapeRandom(List.of(
                new DrawTapeEntry.Word(10, 0),
                new DrawTapeEntry.Word(20, 0),
                new DrawTapeEntry.Word(10, 0),
                new DrawTapeEntry.Word(20, 0),
                new DrawTapeEntry.Word(10, 0),
                new DrawTapeEntry.Word(20, 0),
                new DrawTapeEntry.Word(10, 0),
                new DrawTapeEntry.Word(20, 0)));
        assertThat(personnel.requestCourseQuote(StaffRole.DEVELOPER, 4, 1, 4, true, enrolRng))
                .isInstanceOf(QuoteResult.Quoted.class);
        assertThat(personnel.startQuotedCourse(treasury, enrolRng)).isEqualTo(CourseStartResult.STARTED);
        assertThat(personnel.requestCourseQuote(StaffRole.FIGHTER, 0, 1, 4, true, enrolRng))
                .isInstanceOf(QuoteResult.Quoted.class);
        assertThat(personnel.startQuotedCourse(treasury, enrolRng)).isEqualTo(CourseStartResult.STARTED);
        assertThat(personnel.requestCourseQuote(StaffRole.BUILDER, 0, 1, 4, true, enrolRng))
                .isInstanceOf(QuoteResult.Quoted.class);
        assertThat(personnel.startQuotedCourse(treasury, enrolRng)).isEqualTo(CourseStartResult.STARTED);
        assertThat(personnel.requestCourseQuote(StaffRole.PILOT, 0, 1, 4, true, enrolRng))
                .isInstanceOf(QuoteResult.Quoted.class);
        assertThat(personnel.startQuotedCourse(treasury, enrolRng)).isEqualTo(CourseStartResult.STARTED);

        assertThat(List.copyOf(personnel.courses().keySet()))
                .containsExactly(StaffRole.PILOT, StaffRole.BUILDER, StaffRole.FIGHTER, StaffRole.DEVELOPER);

        for (int i = 0; i < 49; i++) {
            var hourRng = new DrawTapeRandom(List.of(
                    new DrawTapeEntry.Word(100, 50),
                    new DrawTapeEntry.Word(100, 50),
                    new DrawTapeEntry.Word(100, 50),
                    new DrawTapeEntry.Word(100, 50)));
            assertThat(personnel.advanceHour(hourRng, 1)).isEmpty();
        }

        // Hour 50 draws 4 passive-experience rolls followed by 4 completion rolls in canonical role order.
        var hour50Rng = new DrawTapeRandom(List.of(
                new DrawTapeEntry.Word(100, 50),
                new DrawTapeEntry.Word(100, 50),
                new DrawTapeEntry.Word(100, 50),
                new DrawTapeEntry.Word(100, 50),
                new DrawTapeEntry.Word(4, 0),
                new DrawTapeEntry.Word(4, 1),
                new DrawTapeEntry.Word(4, 2),
                new DrawTapeEntry.Word(4, 3)));
        List<StaffRole> returned = personnel.advanceHour(hour50Rng, 1);
        assertThat(returned)
                .containsExactly(StaffRole.PILOT, StaffRole.BUILDER, StaffRole.FIGHTER, StaffRole.DEVELOPER);
        assertThat(hour50Rng.drawCount()).isEqualTo(8L);
        assertThat(personnel.courses()).isEmpty();
    }

    @Test
    @DisplayName(
            "Replacing one role cancels only that role's active course and preserves other courses and scientist loan timer")
    void hiringReplacementCancelsOnlyReplacedRoleCourse() {
        var personnel = PersonnelState.initial();
        var treasury = new Treasury(500_000L, 0);
        assertThat(personnel.hire("bruce-jordan", treasury)).isEqualTo(HireResult.HIRED);
        assertThat(personnel.hire("arwen-nielson", treasury)).isEqualTo(HireResult.HIRED);
        assertThat(personnel.hire("sapphire-fox", treasury)).isEqualTo(HireResult.HIRED);

        personnel.startScientistLoan(12);
        var enrolRng = new DrawTapeRandom(List.of(
                new DrawTapeEntry.Word(10, 0),
                new DrawTapeEntry.Word(20, 3),
                new DrawTapeEntry.Word(10, 0),
                new DrawTapeEntry.Word(20, 5)));
        assertThat(personnel.requestCourseQuote(StaffRole.PILOT, 0, 1, 2, true, enrolRng))
                .isInstanceOf(QuoteResult.Quoted.class);
        assertThat(personnel.startQuotedCourse(treasury, enrolRng)).isEqualTo(CourseStartResult.STARTED);
        assertThat(personnel.requestCourseQuote(StaffRole.BUILDER, 0, 1, 2, true, enrolRng))
                .isInstanceOf(QuoteResult.Quoted.class);
        assertThat(personnel.startQuotedCourse(treasury, enrolRng)).isEqualTo(CourseStartResult.STARTED);

        assertThat(personnel.hire("elanor-brady", treasury)).isEqualTo(HireResult.HIRED);

        assertThat(personnel.course(StaffRole.BUILDER)).isEmpty();
        assertThat(personnel.isAway(StaffRole.BUILDER)).isFalse();
        assertThat(personnel.course(StaffRole.PILOT)).get().satisfies(slot -> {
            assertThat(slot.role()).isEqualTo(StaffRole.PILOT);
            assertThat(slot.remainingHours()).isEqualTo(53);
        });
        assertThat(personnel.isAway(StaffRole.PILOT)).isTrue();
        assertThat(personnel.scientistLoanTimer()).isEqualTo(12);
    }

    @Test
    @DisplayName(
            "isAway and isAvailable reflect active courses only and keep a loaned developer available while not enrolled")
    void availabilityRemainsDistinctFromScientistLoanTimer() {
        var personnel = PersonnelState.initial();
        var treasury = new Treasury(100_000L, 0);

        assertThat(personnel.isAway(StaffRole.DEVELOPER)).isFalse();
        assertThat(personnel.isAvailable(StaffRole.DEVELOPER)).isFalse();

        assertThat(personnel.hire("sapphire-fox", treasury)).isEqualTo(HireResult.HIRED);
        assertThat(personnel.isAway(StaffRole.DEVELOPER)).isFalse();
        assertThat(personnel.isAvailable(StaffRole.DEVELOPER)).isTrue();

        personnel.startScientistLoan(24);
        assertThat(personnel.scientistLoanTimer()).isEqualTo(24);
        assertThat(personnel.isAway(StaffRole.DEVELOPER)).isFalse();
        assertThat(personnel.isAvailable(StaffRole.DEVELOPER)).isTrue();

        var rng = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(10, 0), new DrawTapeEntry.Word(20, 0)));
        assertThat(personnel.requestCourseQuote(StaffRole.DEVELOPER, 4, 1, 1, true, rng))
                .isInstanceOf(QuoteResult.Quoted.class);
        assertThat(personnel.startQuotedCourse(treasury, rng)).isEqualTo(CourseStartResult.STARTED);
        assertThat(personnel.isAway(StaffRole.DEVELOPER)).isTrue();
        assertThat(personnel.isAvailable(StaffRole.DEVELOPER)).isFalse();
        assertThat(personnel.scientistLoanTimer()).isEqualTo(24);
    }

    @Test
    @DisplayName("courses returns unmodifiable snapshots safe when empty and copy isolates course mutations")
    void coursesSnapshotIsUnmodifiableAndCopyIsIsolated() {
        var personnel = PersonnelState.initial();
        Map<StaffRole, CourseSlot> emptySnapshot = personnel.courses();
        assertThat(emptySnapshot).isEmpty();
        assertThatThrownBy(() -> emptySnapshot.put(StaffRole.PILOT, new CourseSlot(StaffRole.PILOT, 10, 0)))
                .isInstanceOf(UnsupportedOperationException.class);

        var treasury = new Treasury(100_000L, 0);
        assertThat(personnel.hire("bruce-jordan", treasury)).isEqualTo(HireResult.HIRED);
        var rng = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(10, 0), new DrawTapeEntry.Word(20, 2)));
        assertThat(personnel.requestCourseQuote(StaffRole.PILOT, 0, 1, 1, true, rng))
                .isInstanceOf(QuoteResult.Quoted.class);
        assertThat(personnel.startQuotedCourse(treasury, rng)).isEqualTo(CourseStartResult.STARTED);

        Map<StaffRole, CourseSlot> activeSnapshot = personnel.courses();
        assertThat(activeSnapshot).containsOnlyKeys(StaffRole.PILOT);
        assertThatThrownBy(activeSnapshot::clear).isInstanceOf(UnsupportedOperationException.class);

        PersonnelState clone = personnel.copy();
        assertThat(clone.advanceCourseHour(StaffRole.FIGHTER, new DrawTapeRandom(List.of()), 1))
                .isFalse();
        assertThat(clone.advanceCourseHour(StaffRole.PILOT, new DrawTapeRandom(List.of()), 1))
                .isFalse();

        assertThat(activeSnapshot.get(StaffRole.PILOT).remainingHours()).isEqualTo(52);
        assertThat(personnel.course(StaffRole.PILOT).orElseThrow().remainingHours())
                .isEqualTo(52);
        assertThat(clone.course(StaffRole.PILOT).orElseThrow().remainingHours()).isEqualTo(51);
    }

    @Test
    @DisplayName(
            "PersonnelState validates course entries against unhired roles, key mismatches, and nulls and defaults loan timer in 6-arg constructor")
    void constructorValidatesCoursesAndDefaultsLoanTimer() {
        var initial = PersonnelState.initial();
        var memories = initial.candidateMemory();
        var exp = initial.currentExperienceMap();
        var appointments = Map.of(StaffRole.PILOT, "bruce-jordan");

        // 6-arg convenience constructor delegates with scientistLoanTimer = 0.
        var restored = new PersonnelState(
                memories,
                appointments,
                exp,
                DisciplineLevels.ZERO,
                Map.of(StaffRole.PILOT, new CourseSlot(StaffRole.PILOT, 10, 0)),
                Optional.empty(),
                0);
        assertThat(restored.scientistLoanTimer()).isZero();
        assertThat(restored.course(StaffRole.PILOT).orElseThrow().remainingHours())
                .isEqualTo(10);

        // Restoring an out-of-order LinkedHashMap keeps canonical StaffRole order.
        var bothAppointed = Map.of(StaffRole.DEVELOPER, "sapphire-fox", StaffRole.PILOT, "bruce-jordan");
        var reversedCourses = new LinkedHashMap<StaffRole, CourseSlot>();
        reversedCourses.put(StaffRole.DEVELOPER, new CourseSlot(StaffRole.DEVELOPER, 5, 4));
        reversedCourses.put(StaffRole.PILOT, new CourseSlot(StaffRole.PILOT, 8, 0));
        var ordered = new PersonnelState(
                memories, bothAppointed, exp, DisciplineLevels.ZERO, reversedCourses, Optional.empty(), 7);
        assertThat(ordered.scientistLoanTimer()).isEqualTo(7);
        assertThat(List.copyOf(ordered.courses().keySet())).containsExactly(StaffRole.PILOT, StaffRole.DEVELOPER);

        // Unhired role cannot hold a course.
        assertThatThrownBy(() -> new PersonnelState(
                        memories,
                        appointments,
                        exp,
                        DisciplineLevels.ZERO,
                        Map.of(StaffRole.BUILDER, new CourseSlot(StaffRole.BUILDER, 10, 0)),
                        Optional.empty(),
                        0))
                .isInstanceOf(IllegalArgumentException.class);

        // Key mismatch between map key and CourseSlot.role().
        assertThatThrownBy(() -> new PersonnelState(
                        memories,
                        bothAppointed,
                        exp,
                        DisciplineLevels.ZERO,
                        Map.of(StaffRole.PILOT, new CourseSlot(StaffRole.DEVELOPER, 10, 4)),
                        Optional.empty(),
                        0))
                .isInstanceOf(IllegalArgumentException.class);

        // Null key in courses map.
        var nullKeyCourses = new HashMap<StaffRole, CourseSlot>();
        nullKeyCourses.put(null, new CourseSlot(StaffRole.PILOT, 10, 0));
        assertThatThrownBy(() -> new PersonnelState(
                        memories, appointments, exp, DisciplineLevels.ZERO, nullKeyCourses, Optional.empty(), 0))
                .isInstanceOf(NullPointerException.class);

        // Null slot value in courses map.
        var nullSlotCourses = new HashMap<StaffRole, CourseSlot>();
        nullSlotCourses.put(StaffRole.PILOT, null);
        assertThatThrownBy(() -> new PersonnelState(
                        memories, appointments, exp, DisciplineLevels.ZERO, nullSlotCourses, Optional.empty(), 0))
                .isInstanceOf(NullPointerException.class);

        // Null courses map itself.
        assertThatThrownBy(() -> new PersonnelState(
                        memories, appointments, exp, DisciplineLevels.ZERO, null, Optional.empty(), 0))
                .isInstanceOf(NullPointerException.class);
    }
}
