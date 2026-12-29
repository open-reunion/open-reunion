package org.openreunion.headless;

import static org.openreunion.headless.HeadlessProjectionSupport.echo;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.openreunion.model.EranMissionTarget;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.ResearchDiscipline;
import org.openreunion.model.SpyReportKind;
import org.openreunion.model.StaffRole;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.DiplomacyView.ContactedFactionView;
import org.openreunion.session.projection.DiplomacyView.VisibleForeignFleetView;
import org.openreunion.session.projection.PersonnelView;
import org.openreunion.session.projection.PersonnelView.ActiveCourseQuoteView;
import org.openreunion.session.projection.SpaceLocalView;
import org.openreunion.session.projection.SpaceLocalView.LocalJobView;
import org.openreunion.session.projection.SpaceLocalView.PendingOfferView;

/** Serialises personnel, Space Local, diplomacy, visible foreign fleets, and active dialogue interactions. */
final class HeadlessPersonnelAndDiplomacySerialiser {
    private HeadlessPersonnelAndDiplomacySerialiser() {}

    static PersonnelDto toPersonnelDto(PersonnelView personnel) {
        var courses = personnel.courses().stream()
                .map(c -> new CourseSlotDto(c.role().name(), c.remainingHours(), c.developerCourse()))
                .toList();
        CourseQuoteDto quote = personnel.activeQuote()
                        instanceof ActiveCourseQuoteView.Quoted(StaffRole role, int devCourse, long price)
                ? new CourseQuoteDto(role.name(), devCourse, price)
                : null;
        var candidates = personnel.candidates().stream()
                .map(c -> new CandidateDto(
                        c.id(),
                        c.role().name(),
                        c.grade(),
                        c.hireCost(),
                        c.experience(),
                        c.experienceCap(),
                        c.hired(),
                        c.away()))
                .toList();
        return new PersonnelDto(
                personnel.appointments(),
                personnel.experience(),
                personnel.developerSkills(),
                courses,
                quote,
                candidates,
                personnel.scientistLoanTimer());
    }

    static SpaceLocalDto toSpaceLocalDto(SpaceLocalView spaceLocal) {
        var availability = new LinkedHashMap<String, Integer>();
        spaceLocal.availability().forEach((actor, value) -> availability.put(actor.name(), value));
        var jobs = spaceLocal.activeJobs().stream()
                .map(HeadlessPersonnelAndDiplomacySerialiser::toLocalJobDto)
                .toList();
        PendingLocalOfferDto offer = spaceLocal.pendingOffer() instanceof PendingOfferView.Active a
                ? new PendingLocalOfferDto(
                        a.actor().name(),
                        a.menuIndex(),
                        a.questions(),
                        a.replied(),
                        a.questionId(),
                        a.replyLine(),
                        a.nextMenuIndex(),
                        a.quotedTargetFactionOrdinal(),
                        a.offerPrice(),
                        a.replyVariant(),
                        a.activeDealIndex())
                : null;
        return new SpaceLocalDto(availability, jobs, offer);
    }

    static ContactedFactionDto toContactedFactionDto(ContactedFactionView faction) {
        return new ContactedFactionDto(
                faction.factionId(),
                echo(faction.displayName()),
                faction.relation(),
                faction.alive(),
                faction.intelligenceReportLevel().name());
    }

    static VisibleForeignFleetDto toVisibleForeignFleetDto(VisibleForeignFleetView v) {
        return new VisibleForeignFleetDto(
                v.factionId(),
                echo(v.factionDisplayName()),
                v.factionOrdinal(),
                v.forceNumber(),
                v.bodyId(),
                v.relation());
    }

    static InteractionViewDto toInteractionViewDto(ActiveInteractionView interaction) {
        return switch (interaction) {
            case ActiveInteractionView.None() ->
                new InteractionViewDto("none", null, null, null, null, null, null, null);
            case ActiveInteractionView.AlienTalk(
                    int talkId,
                    int menuNumber,
                    List<Integer> questions,
                    boolean locked,
                    int replyLine,
                    int nextMenuNumber) ->
                new InteractionViewDto(
                        "alien-talk", talkId, menuNumber, questions, locked, replyLine, nextMenuNumber, null);
            case ActiveInteractionView.Advisor(StaffRole role, int menuNumber, boolean locked, int replyLine) ->
                new InteractionViewDto("advisor", null, menuNumber, null, locked, replyLine, null, role);
            case ActiveInteractionView.SpaceLocal(boolean locked) ->
                new InteractionViewDto("space-local", null, null, null, locked, null, null, null);
        };
    }

    private static LocalJobDto toLocalJobDto(LocalJobView job) {
        return switch (job) {
            case LocalJobView.EranMission e ->
                new EranMissionJobDto("eran-mission", e.actor().name(), e.timerHours(), e.target());
            case LocalJobView.BountyHunt b ->
                new BountyHuntJobDto("bounty-hunt", b.actor().name(), b.timerHours());
            case LocalJobView.PirateDeal p ->
                new PirateDealJobDto("pirate-deal", p.actor().name(), p.timerHours(), p.dealIndex(), p.halfShare());
            case LocalJobView.SpyAssignment s ->
                new SpyAssignmentJobDto(
                        "spy-assignment", s.actor().name(), s.timerHours(), s.targetFactionOrdinal(), s.reportKind());
        };
    }

    record VisibleForeignFleetDto(
            String factionId,
            String factionDisplayName,
            int factionOrdinal,
            int forceNumber,
            String bodyId,
            FactionRelation relation) {}

    record InteractionViewDto(
            String kind,
            Integer talkId,
            Integer menuNumber,
            List<Integer> questions,
            Boolean locked,
            Integer replyLine,
            Integer nextMenuNumber,
            StaffRole role) {}

    record CourseSlotDto(String role, int remainingHours, int developerCourse) {}

    record CandidateDto(
            String id,
            String role,
            int grade,
            int hireCost,
            int experience,
            int experienceCap,
            boolean hired,
            boolean away) {}

    sealed interface LocalJobDto permits EranMissionJobDto, BountyHuntJobDto, PirateDealJobDto, SpyAssignmentJobDto {
        String kind();

        String actor();

        int timerHours();
    }

    record EranMissionJobDto(String kind, String actor, int timerHours, EranMissionTarget target)
            implements LocalJobDto {}

    record BountyHuntJobDto(String kind, String actor, int timerHours) implements LocalJobDto {}

    record PirateDealJobDto(String kind, String actor, int timerHours, int dealIndex, boolean halfShare)
            implements LocalJobDto {}

    record SpyAssignmentJobDto(
            String kind, String actor, int timerHours, int targetFactionOrdinal, SpyReportKind reportKind)
            implements LocalJobDto {}

    record ContactedFactionDto(
            String factionId,
            String displayName,
            FactionRelation relation,
            boolean alive,
            String intelligenceReportLevel) {}

    record PersonnelDto(
            Map<StaffRole, String> appointments,
            Map<StaffRole, Integer> experience,
            Map<ResearchDiscipline, Integer> developerSkills,
            List<CourseSlotDto> courses,
            CourseQuoteDto activeQuote,
            List<CandidateDto> candidates,
            int scientistLoanTimer) {}

    record CourseQuoteDto(String role, int developerCourse, long price) {}

    record SpaceLocalDto(
            Map<String, Integer> availability, List<LocalJobDto> activeJobs, PendingLocalOfferDto pendingOffer) {}

    record PendingLocalOfferDto(
            String actor,
            int menuIndex,
            List<Integer> questions,
            boolean replied,
            int selectedQuestion,
            int replyLine,
            int nextMenuIndex,
            int quotedTargetFactionOrdinal,
            long offerPrice,
            int replyVariant,
            int activeDealIndex) {}
}
