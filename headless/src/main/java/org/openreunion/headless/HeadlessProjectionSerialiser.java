package org.openreunion.headless;

import static org.openreunion.headless.HeadlessProjectionSupport.wireReasonName;
import static org.openreunion.headless.HeadlessProjectionSupport.wireScreenName;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.openreunion.headless.HeadlessColonyEconomySerialiser.BodyEconomyDto;
import org.openreunion.headless.HeadlessColonyEconomySerialiser.ColonisationEditorDto;
import org.openreunion.headless.HeadlessColonyEconomySerialiser.FacilitySummaryDto;
import org.openreunion.headless.HeadlessColonyEconomySerialiser.MainComputerDto;
import org.openreunion.headless.HeadlessColonyEconomySerialiser.ManufacturingDto;
import org.openreunion.headless.HeadlessColonyEconomySerialiser.MessageLogEntryDto;
import org.openreunion.headless.HeadlessColonyEconomySerialiser.ReconSummaryDto;
import org.openreunion.headless.HeadlessColonyEconomySerialiser.ResearchDto;
import org.openreunion.headless.HeadlessCombatSerialiser.PendingGroundAssignmentDto;
import org.openreunion.headless.HeadlessCombatSerialiser.PendingGroundEncounterDto;
import org.openreunion.headless.HeadlessCombatSerialiser.PendingSpaceEncounterDto;
import org.openreunion.headless.HeadlessFleetSerialiser.FleetRosterDto;
import org.openreunion.headless.HeadlessFleetSerialiser.LocalForceDto;
import org.openreunion.headless.HeadlessPendingNoticeSerialiser.PendingNoticeDto;
import org.openreunion.headless.HeadlessPersonnelAndDiplomacySerialiser.ContactedFactionDto;
import org.openreunion.headless.HeadlessPersonnelAndDiplomacySerialiser.InteractionViewDto;
import org.openreunion.headless.HeadlessPersonnelAndDiplomacySerialiser.PersonnelDto;
import org.openreunion.headless.HeadlessPersonnelAndDiplomacySerialiser.SpaceLocalDto;
import org.openreunion.headless.HeadlessPersonnelAndDiplomacySerialiser.VisibleForeignFleetDto;
import org.openreunion.headless.HeadlessProjectionSupport.GameDateDto;
import org.openreunion.media.admission.MediaRejection;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.preferences.Improvement;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ColonyEconomyView;
import org.openreunion.session.projection.GroundCombatView.GroundCombatResultView;
import org.openreunion.session.projection.KnownBodyView;
import org.openreunion.session.projection.MediaStateProjection;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.session.projection.SpaceCombatView.SpaceCombatResultView;
import org.openreunion.session.projection.StarterTaskView;
import org.openreunion.session.projection.TerminalOutcome;
import org.openreunion.time.GameDate;

/**
 * Serialises {@link CommandOutcome} and session projections into compact headless JSON Lines responses.
 *
 * <p>Preserves legacy wire field names (such as {@code colonizationEditor} and {@code unavailableSection: null}),
 * screen/reason wire tokens, and serialises the full facility list without truncation.
 */
final class HeadlessProjectionSerialiser {
    private static final Improvement[] IMPROVEMENTS = Improvement.values();

    private HeadlessProjectionSerialiser() {}

    enum AdvanceStop {
        HOUR_LIMIT,
        OPPORTUNITY_LIMIT,
        BLOCKING_NOTICE,
        COMMAND_STOPPED
    }

    record AdvanceSummary(int elapsedHours, int evaluatedOpportunities, AdvanceStop stopReason) {}

    static String serialiseOutcome(CommandOutcome outcome) {
        return serialiseOutcome(outcome, null, null);
    }

    static String serialiseOutcome(
            CommandOutcome outcome, AdvanceSummary advance, List<SaveSlotSummaryDto> saveSlotSummaries) {
        SessionProjection projection = outcome.projection();
        MediaStateDto mediaState = switch (projection.mediaState()) {
            case MediaStateProjection.NotSelected(String expectedRecipeId, int expectedRecipeRevision) ->
                new NotSelectedMediaDto("NOT_SELECTED", expectedRecipeId, expectedRecipeRevision);
            case MediaStateProjection.Rejected(MediaRejection rejection) ->
                new RejectedMediaDto(
                        "REJECTED",
                        rejection.reason().name(),
                        rejection.role(),
                        rejection.relativePath(),
                        rejection.expectedRecipeId(),
                        rejection.expectedRecipeRevision(),
                        rejection.detail());
            case MediaStateProjection.Admitted(
                    String recipeId,
                    int recipeRevision,
                    String editionLabel,
                    Map<String, String> memberDigests,
                    int walkedEntryCount,
                    boolean synthetic) ->
                new AdmittedMediaDto(
                        "ADMITTED", recipeId, recipeRevision, editionLabel, memberDigests, walkedEntryCount, synthetic);
        };

        var improvements = new LinkedHashMap<String, Boolean>();
        for (var improvement : IMPROVEMENTS) {
            improvements.put(
                    improvement.stableId(), projection.improvementSelections().isEnabled(improvement));
        }

        CampaignDto campaignDto = null;
        if (projection.campaign() instanceof CampaignView.Active active) {
            campaignDto = toCampaignDto(active);
        }

        SaveRequestStatusDto saveStatusDto = toSaveRequestStatusDto(projection.saveRequestStatus());

        var dto = new OutcomeDto(
                outcome.status().name(),
                wireReasonName(outcome.reason()),
                outcome.detail(),
                outcome.sessionId().asString(),
                outcome.revision(),
                projection.health().name(),
                wireScreenName(projection.activeScreen()),
                projection.campaignCreated(),
                outcome.changedIdentities(),
                projection.legalNextCommands(),
                mediaState,
                improvements,
                null,
                campaignDto,
                saveStatusDto,
                advance,
                saveSlotSummaries);
        return HeadlessWireSchema.PROJECTION_BINDER.writeCompactJson(dto);
    }

    private static SaveRequestStatusDto toSaveRequestStatusDto(SaveRequestStatus status) {
        return switch (status) {
            case SaveRequestStatus.None() -> null;
            case SaveRequestStatus.Deferred(String reqId, int slot, long reqRev, String reason) ->
                new SaveRequestStatusDto("DEFERRED", reqId, slot, reqRev, null, null, null, reason);
            case SaveRequestStatus.Written(
                    String reqId,
                    int slot,
                    long capRev,
                    GameDate capDate,
                    String sha256,
                    String warning) ->
                new SaveRequestStatusDto(
                        "WRITTEN",
                        reqId,
                        slot,
                        capRev,
                        new GameDateDto(capDate.year(), capDate.month(), capDate.day(), capDate.hour()),
                        sha256,
                        warning,
                        null);
            case SaveRequestStatus.Cancelled(String reqId, int slot) ->
                new SaveRequestStatusDto("CANCELLED", reqId, slot, null, null, null, null, null);
            case SaveRequestStatus.AlreadyWritten(
                    String reqId,
                    int slot,
                    long capRev,
                    GameDate capDate,
                    String sha256) ->
                new SaveRequestStatusDto(
                        "ALREADY_WRITTEN",
                        reqId,
                        slot,
                        capRev,
                        new GameDateDto(capDate.year(), capDate.month(), capDate.day(), capDate.hour()),
                        sha256,
                        null,
                        null);
            case SaveRequestStatus.Failed(String reqId, int slot, long attRev, String reason) ->
                new SaveRequestStatusDto("FAILED", reqId, slot, attRev, null, null, null, reason);
            case SaveRequestStatus.SessionFaulted(String reqId, int slot, String reason) ->
                new SaveRequestStatusDto("SESSION_FAULTED", reqId, slot, null, null, null, null, reason);
        };
    }

    private static CampaignDto toCampaignDto(CampaignView.Active active) {
        GameDate date = active.date();
        CampaignResources res = active.resources();
        var ores =
                new HomeOresDto(res.detoxin(), res.energon(), res.kremir(), res.lepitium(), res.raenium(), res.texon());
        PendingNoticeDto pendingNotice = HeadlessPendingNoticeSerialiser.toPendingNoticeDto(active.pendingNotice());
        var knownBodies = active.knownBodies().stream()
                .map(b -> new KnownBodyDto(
                        b.bodyId(), b.systemId(), b.displayName(), b.surveyed(), b.infoLevel(), b.miningReady()))
                .toList();
        Set<String> knownBodyIds =
                active.knownBodies().stream().map(KnownBodyView::bodyId).collect(Collectors.toSet());
        return new CampaignDto(
                active.campaignId(),
                active.hero().stableId(),
                new GameDateDto(date.year(), date.month(), date.day(), date.hour()),
                active.opportunityCounter(),
                res.credits(),
                ores,
                res.productionRate(),
                active.facilityCount(),
                active.storyGrade(),
                active.elapsedHours(),
                active.lastCommandElapsedHours(),
                active.owedHourPending(),
                knownBodies,
                active.localForces().stream()
                        .map(HeadlessFleetSerialiser::toLocalForceDto)
                        .toList(),
                pendingNotice,
                toEconomyDto(active.economy(), knownBodyIds));
    }

    private static ColonyEconomyDto toEconomyDto(ColonyEconomyView eco, Set<String> knownBodyIds) {
        var bodyDtos = eco.bodies().stream()
                .filter(b -> b.ownedByPlayer() || knownBodyIds.contains(b.bodyId()))
                .map(HeadlessColonyEconomySerialiser::toBodyEconomyDto)
                .toList();
        int totalFacilityCount = eco.facilities().size();
        boolean facilitiesTruncated = false;
        String terminalOutcome;
        String terminalCause;
        switch (eco.terminalOutcome()) {
            case TerminalOutcome.None() -> {
                terminalOutcome = "none";
                terminalCause = null;
            }
            case TerminalOutcome.Victory(String cause) -> {
                terminalOutcome = "victory";
                terminalCause = cause;
            }
            case TerminalOutcome.Defeat(String cause) -> {
                terminalOutcome = "defeat";
                terminalCause = cause;
            }
        }
        var starMap = eco.starMap();
        var diplomacy = eco.diplomacy();
        var spaceCombat = eco.spaceCombat();
        var groundCombat = eco.groundCombat();
        return new ColonyEconomyDto(
                eco.selectedBodyId(),
                eco.terminalHomeLoss(),
                terminalOutcome,
                terminalCause,
                eco.treasuryCarry(),
                bodyDtos,
                HeadlessColonyEconomySerialiser.toFacilityDtos(eco.facilities()),
                totalFacilityCount,
                facilitiesTruncated,
                HeadlessPersonnelAndDiplomacySerialiser.toPersonnelDto(eco.personnel()),
                HeadlessPersonnelAndDiplomacySerialiser.toSpaceLocalDto(eco.spaceLocal()),
                eco.homeItemStock(),
                HeadlessColonyEconomySerialiser.toResearchDto(eco.research()),
                HeadlessColonyEconomySerialiser.toManufacturingDto(eco.manufacturing()),
                HeadlessColonyEconomySerialiser.toReconSummaryDto(eco.recon()),
                HeadlessColonyEconomySerialiser.toMessageDtos(eco.messages()),
                HeadlessFleetSerialiser.toFleetRosterDto(eco.fleets()),
                diplomacy.contactedFactions().stream()
                        .map(HeadlessPersonnelAndDiplomacySerialiser::toContactedFactionDto)
                        .toList(),
                diplomacy.visibleForeignFleets().stream()
                        .map(HeadlessPersonnelAndDiplomacySerialiser::toVisibleForeignFleetDto)
                        .toList(),
                starMap.selectedSystemId(),
                starMap.knownSystemIds(),
                HeadlessPersonnelAndDiplomacySerialiser.toInteractionViewDto(diplomacy.interaction()),
                diplomacy.activeAlienScene(),
                eco.stationExpansionEnabled(),
                eco.starterTasks(),
                HeadlessColonyEconomySerialiser.toColonisationEditorDto(eco.colonisationEditor()),
                starMap.systemKnowledge(),
                HeadlessColonyEconomySerialiser.toMainComputerDto(eco.mainComputer()),
                HeadlessCombatSerialiser.toPendingSpaceEncounterDto(spaceCombat.pendingEncounter()),
                spaceCombat.result(),
                HeadlessCombatSerialiser.toPendingGroundAssignmentDto(groundCombat.pendingAssignment()),
                HeadlessCombatSerialiser.toPendingGroundEncounterDto(groundCombat.pendingEncounter()),
                groundCombat.result(),
                starMap.antaresDestroyed());
    }

    record OutcomeDto(
            String status,
            String reason,
            String detail,
            String sessionId,
            long revision,
            String health,
            String activeScreen,
            boolean campaignCreated,
            List<String> changedIdentities,
            List<String> legalNextCommands,
            MediaStateDto mediaState,
            Map<String, Boolean> improvements,
            Object unavailableSection,
            CampaignDto campaign,
            SaveRequestStatusDto saveRequestStatus,
            AdvanceSummary advance,
            List<SaveSlotSummaryDto> saveSlotSummaries) {}

    record SaveSlotSummaryDto(
            String slotKind,
            int slotIndex,
            String status,
            String saveKind,
            String hero,
            GameDateDto savedDate,
            Long credits,
            Long capturedRevision,
            String activeScreen,
            String detail) {}

    record SaveRequestStatusDto(
            String status,
            String requestId,
            int slotIndex,
            Long revision,
            GameDateDto capturedDate,
            String sha256,
            String durabilityWarning,
            String reason) {}

    record CampaignDto(
            String campaignId,
            String hero,
            GameDateDto date,
            int opportunityCounter,
            long credits,
            HomeOresDto homeOres,
            int productionRate,
            int facilityCount,
            int storyGrade,
            int elapsedHours,
            int lastCommandElapsedHours,
            boolean owedHourPending,
            List<KnownBodyDto> knownBodies,
            List<LocalForceDto> localForces,
            PendingNoticeDto pendingNotice,
            ColonyEconomyDto economy) {}

    record ColonyEconomyDto(
            String selectedBodyId,
            boolean terminalHomeLoss,
            String terminalOutcome,
            String terminalCause,
            int treasuryCarry,
            List<BodyEconomyDto> bodies,
            List<FacilitySummaryDto> facilities,
            int totalFacilityCount,
            boolean facilitiesTruncated,
            PersonnelDto personnel,
            SpaceLocalDto spaceLocal,
            Map<String, Integer> homeItemStock,
            ResearchDto research,
            ManufacturingDto manufacturing,
            ReconSummaryDto recon,
            List<MessageLogEntryDto> messages,
            FleetRosterDto fleets,
            List<ContactedFactionDto> contactedFactions,
            List<VisibleForeignFleetDto> visibleForeignFleets,
            String selectedStarMapSystemId,
            List<String> knownStarMapSystemIds,
            InteractionViewDto interaction,
            int activeAlienScene,
            boolean stationExpansionEnabled,
            List<StarterTaskView> starterTasks,
            ColonisationEditorDto colonizationEditor,
            Map<String, SystemKnowledge> systemKnowledge,
            MainComputerDto mainComputer,
            PendingSpaceEncounterDto pendingSpaceEncounter,
            SpaceCombatResultView spaceCombatResult,
            PendingGroundAssignmentDto pendingGroundAssignment,
            PendingGroundEncounterDto pendingGroundEncounter,
            GroundCombatResultView groundCombatResult,
            boolean antaresDestroyed) {}

    record KnownBodyDto(
            String bodyId, String systemId, String displayName, boolean surveyed, int infoLevel, boolean miningReady) {}

    record HomeOresDto(long detoxin, long energon, long kremir, long lepitium, long raenium, long texon) {}

    sealed interface MediaStateDto permits NotSelectedMediaDto, RejectedMediaDto, AdmittedMediaDto {}

    record NotSelectedMediaDto(String status, String expectedRecipeId, int expectedRecipeRevision)
            implements MediaStateDto {}

    record RejectedMediaDto(
            String status,
            String reason,
            String role,
            String relativePath,
            String expectedRecipeId,
            int expectedRecipeRevision,
            String detail)
            implements MediaStateDto {}

    record AdmittedMediaDto(
            String status,
            String recipeId,
            int recipeRevision,
            String editionLabel,
            Map<String, String> memberDigests,
            int walkedEntryCount,
            boolean syntheticTestAdmission)
            implements MediaStateDto {}
}
