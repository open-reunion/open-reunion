package org.openreunion.session.workflow;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.manufacturing.ManufacturingRecipe;
import org.openreunion.definitions.technology.InventionDefinition;
import org.openreunion.manufacturing.ManufacturingState;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.persistence.RetainedEconomyState.MessageLogEntry;
import org.openreunion.personnel.CandidateProfile;
import org.openreunion.personnel.PersonnelCatalogue;
import org.openreunion.personnel.PersonnelState;
import org.openreunion.session.projection.ManufacturingView;
import org.openreunion.session.projection.ManufacturingView.ActiveManufacturingEditorView;
import org.openreunion.session.projection.ManufacturingView.ManufacturingEntryView;
import org.openreunion.session.projection.MessageLogEntryView;
import org.openreunion.session.projection.PersonnelView;
import org.openreunion.session.projection.PersonnelView.ActiveCourseQuoteView;
import org.openreunion.session.projection.PersonnelView.CandidateView;
import org.openreunion.session.projection.PersonnelView.CourseSlotView;
import org.openreunion.session.projection.ResearchView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.session.projection.SpaceLocalView;
import org.openreunion.session.projection.SpaceLocalView.LocalJobView;
import org.openreunion.session.projection.SpaceLocalView.PendingOfferView;
import org.openreunion.spacelocal.ActiveLocalJob;
import org.openreunion.spacelocal.SpaceLocalState;
import org.openreunion.stores.Stores;
import org.openreunion.technology.ResearchManager;

/** Pure read-only projector for personnel, Space Local, research, manufacturing, item stock, and message log. */
final class CampaignSubsystemsProjector {
    private CampaignSubsystemsProjector() {}

    static Map<String, Integer> projectHomeItemStock(Stores stores) {
        var itemStock = new LinkedHashMap<String, Integer>();
        stores.items().forEach((itemId, count) -> itemStock.put(itemId.value(), count));
        return itemStock;
    }

    static List<MessageLogEntryView> projectMessages(List<MessageLogEntry> messages) {
        return messages.isEmpty()
                ? List.of()
                : messages.stream()
                        .map(m -> new MessageLogEntryView(
                                m.year(),
                                m.month(),
                                m.day(),
                                m.hour(),
                                m.kind(),
                                m.bodyId(),
                                m.subjectId(),
                                m.detail(),
                                m.messageLine()))
                        .toList();
    }

    static ResearchView projectResearch(
            DefinitionCatalogue catalogue,
            PersonnelState personnel,
            ResearchManager researchManager,
            boolean deviceRevealed,
            int commandRoomHologramCue,
            int commandRoomHologramVecOrdinal) {
        Objects.requireNonNull(catalogue, "catalogue");
        if (researchManager == null) {
            return ResearchView.empty();
        }
        String activeId =
                researchManager.activeResearch().map(InventionId::value).orElse("");
        int awayTimer = personnel.scientistLoanTimer();
        boolean devHiredWithExp =
                personnel.appointment(StaffRole.DEVELOPER).isPresent() && personnel.experience(StaffRole.DEVELOPER) > 0;
        boolean devAvail = devHiredWithExp && personnel.isAvailable(StaffRole.DEVELOPER) && awayTimer == 0;
        var projects = new ArrayList<ResearchProjectView>(catalogue.inventions().size());
        for (InventionDefinition def : catalogue.inventions()) {
            int rem = researchManager.remainingWork(def.id());
            int pct = ResearchManager.completedPercent(rem);
            int shortfall = ResearchManager.skillShortfall(def.research().requiredSkills(), personnel.currentSkills());
            ResearchKnowledge knowledge = researchManager.technology().knowledge(def.id());
            projects.add(new ResearchProjectView(def.id().value(), knowledge, rem, pct, shortfall));
        }
        return new ResearchView(
                activeId,
                awayTimer,
                devAvail,
                devHiredWithExp,
                deviceRevealed,
                commandRoomHologramCue,
                commandRoomHologramVecOrdinal,
                projects);
    }

    static ManufacturingView projectManufacturing(
            int productionRate, DefinitionCatalogue catalogue, Stores stores, ManufacturingState manufacturing) {
        Objects.requireNonNull(catalogue, "catalogue");
        if (manufacturing == null) {
            return new ManufacturingView(productionRate, List.of(), new ActiveManufacturingEditorView.None());
        }
        var entries = new ArrayList<ManufacturingEntryView>(catalogue.recipes().size());
        for (ManufacturingRecipe r : catalogue.recipes()) {
            entries.add(new ManufacturingEntryView(
                    r.id().value(),
                    r.item().value(),
                    r.invention().value(),
                    manufacturing.queue(r.id()),
                    manufacturing.pieceWork(r.id()),
                    stores.itemCount(r.item()),
                    r.price(),
                    r.workPerPiece(),
                    r.requiresSpaceStation()));
        }
        ActiveManufacturingEditorView editor = manufacturing
                .activeEditor()
                .<ActiveManufacturingEditorView>map(s -> new ActiveManufacturingEditorView.Open(
                        s.recipeId().value(),
                        s.minQuantity(),
                        s.maxQuantity(),
                        s.stagedQuantity(),
                        s.originalQuantity(),
                        s.pricePerUnit(),
                        (long) (s.originalQuantity() - s.stagedQuantity()) * s.pricePerUnit(),
                        s.creditsExceededOnLastAdjust(),
                        s.shortOresOnLastAdjust()))
                .orElseGet(ActiveManufacturingEditorView.None::new);
        return new ManufacturingView(manufacturing.productionRate(), entries, editor);
    }

    static PersonnelView projectPersonnel(PersonnelState personnel) {
        var courses = personnel.courses().values().stream()
                .map(s -> new CourseSlotView(s.role(), s.remainingHours(), s.developerCourse()))
                .toList();

        ActiveCourseQuoteView activeQuote = personnel
                .activeQuote()
                .<ActiveCourseQuoteView>map(
                        q -> new ActiveCourseQuoteView.Quoted(q.role(), q.developerCourse(), q.price()))
                .orElseGet(ActiveCourseQuoteView.None::new);

        Map<String, PersonnelState.CandidateMemory> memoryById = new LinkedHashMap<>();
        for (var mem : personnel.candidateMemory()) {
            memoryById.put(mem.candidateId(), mem);
        }

        var candidates = new ArrayList<CandidateView>();
        for (CandidateProfile profile : PersonnelCatalogue.allCandidates()) {
            boolean hired = personnel
                    .appointment(profile.role())
                    .map(profile.id()::equals)
                    .orElse(false);
            boolean away = hired && personnel.isAway(profile.role());
            var mem = memoryById.get(profile.id());
            int curExp = hired
                    ? personnel.experience(profile.role())
                    : (mem != null ? mem.experience() : profile.startingExperience());
            candidates.add(new CandidateView(
                    profile.id(),
                    profile.role(),
                    profile.grade(),
                    profile.hireCost(),
                    curExp,
                    profile.experienceCap(),
                    hired,
                    away));
        }

        return new PersonnelView(
                personnel.appointments(),
                personnel.currentExperienceMap(),
                personnel.developerSkillMap(),
                courses,
                activeQuote,
                candidates,
                personnel.scientistLoanTimer());
    }

    static SpaceLocalView projectSpaceLocal(SpaceLocalState spaceLocal) {
        var jobs = new ArrayList<LocalJobView>();
        for (ActiveLocalJob job : spaceLocal.activeJobs()) {
            jobs.add(
                    switch (job) {
                        case ActiveLocalJob.EranMission e -> new LocalJobView.EranMission(e.timerHours(), e.target());
                        case ActiveLocalJob.BountyHunt b -> new LocalJobView.BountyHunt(b.timerHours());
                        case ActiveLocalJob.PirateDeal p ->
                            new LocalJobView.PirateDeal(p.timerHours(), p.dealIndex(), p.halfShare());
                        case ActiveLocalJob.SpyAssignment s ->
                            new LocalJobView.SpyAssignment(s.timerHours(), s.targetFactionOrdinal(), s.reportKind());
                    });
        }
        PendingOfferView pendingOffer = spaceLocal
                .pendingOffer()
                .<PendingOfferView>map(o -> new PendingOfferView.Active(
                        o.actor(),
                        o.menuIndex(),
                        o.questions(),
                        o.replied(),
                        o.selectedQuestion(),
                        o.replyLine(),
                        o.nextMenuIndex(),
                        o.quotedTargetFactionOrdinal(),
                        o.offerPrice(),
                        o.replyVariant(),
                        o.activeDealIndex()))
                .orElseGet(PendingOfferView.None::new);
        return new SpaceLocalView(spaceLocal.availabilityMap(), jobs, pendingOffer, spaceLocal.localFlags());
    }
}
