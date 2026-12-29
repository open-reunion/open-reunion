package org.openreunion.session.workflow;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import org.openreunion.colonies.ColonyState;
import org.openreunion.colonies.ReconnaissanceState;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.EntityId;
import org.openreunion.facilities.FacilityManager;
import org.openreunion.forces.Forces;
import org.openreunion.forces.ground.GroundAssignmentDraft;
import org.openreunion.forces.ground.GroundBattleResult;
import org.openreunion.forces.ground.GroundCombatSimulator;
import org.openreunion.forces.space.SpaceBattleResult;
import org.openreunion.forces.space.SpaceCombatSimulator;
import org.openreunion.manufacturing.ManufacturingState;
import org.openreunion.model.DestinationPickerMode;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.MainComputerMode;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.persistence.CampaignSnapshot.BodyKnowledge;
import org.openreunion.persistence.RetainedEconomyState.MessageLogEntry;
import org.openreunion.persistence.SettledInteraction;
import org.openreunion.personnel.PersonnelState;
import org.openreunion.politics.Politics;
import org.openreunion.session.projection.ColonisationEditorView;
import org.openreunion.session.projection.ColonyEconomyView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.TerminalOutcome;
import org.openreunion.spacelocal.SpaceLocalState;
import org.openreunion.stores.Stores;
import org.openreunion.technology.ResearchManager;

/**
 * Pure read-only coordinator converting live workflow owners into redacted {@link ColonyEconomyView} values without
 * mutating state or consuming random draws.
 */
final class ColonyEconomyProjector {
    private ColonyEconomyProjector() {}

    static ColonyEconomyView projectEconomy(
            BodyRef selectedBody,
            boolean terminalHomeLoss,
            int treasuryCarry,
            int productionRate,
            DefinitionCatalogue catalogue,
            List<BodyKnowledge> knownBodies,
            Politics politics,
            Map<BodyRef, ColonyState> colonies,
            FacilityManager facilities,
            Forces forces,
            Stores stores,
            Map<BodyRef, Integer> bodyDroids,
            Map<BodyRef, Integer> bodySpyShips,
            Map<BodyRef, Integer> bodySolarSats,
            PersonnelState personnel,
            SpaceLocalState spaceLocal,
            boolean stationExpansionEnabled,
            ResearchManager researchManager,
            ManufacturingState manufacturing,
            ReconnaissanceState reconnaissance,
            boolean satelliteTheftDone,
            int satelliteTheftTimer,
            List<MessageLogEntry> messages,
            FleetListMode activeFleetListMode,
            String selectedMobileFleetId,
            String selectedPlanetForceId,
            boolean newFleetEditorOpen,
            String newFleetEditorName,
            FleetKind newFleetEditorKind,
            boolean destinationPickerOpen,
            String destinationPickerFleetId,
            NavigationScreen destinationPickerReturnScreen,
            boolean groupRenameActive,
            boolean deviceRevealed,
            int commandRoomHologramCue,
            int commandRoomHologramVecOrdinal,
            String selectedStarMapSystemId,
            List<String> knownStarMapSystemIds,
            Map<SystemId, SystemKnowledge> systemKnowledge,
            SettledInteraction interaction,
            int activeAlienScene,
            ColonisationEditorView colonisationEditor,
            MainComputerMode mainComputerMode,
            PendingSpaceEncounter pendingSpaceEncounter,
            long activeSpaceBattleId,
            SpaceCombatSimulator activeSpaceSimulator,
            PendingSpaceEncounter settledSpaceEncounter,
            SpaceBattleResult activeSpaceResult,
            boolean settledGroundHandoff,
            PendingGroundEncounter pendingGroundAssignment,
            long activeGroundAssignmentBattleId,
            GroundAssignmentDraft activeGroundDraft,
            PendingGroundEncounter pendingGroundBattle,
            long activeGroundBattleId,
            GroundCombatSimulator activeGroundSimulator,
            PendingGroundEncounter settledGroundEncounter,
            GroundBattleResult activeGroundResult,
            Set<EntityId> fleetsJumpedThisHour,
            Function<String, String> bodyNameLookup,
            boolean tradeRoutesEnabled,
            DestinationPickerMode destinationPickerMode,
            boolean antaresDestroyed,
            TerminalOutcome terminalOutcome) {
        ColonyAndFacilityProjector.ProjectedBodies projectedBodies = ColonyAndFacilityProjector.projectBodies(
                productionRate,
                catalogue,
                knownBodies,
                politics,
                colonies,
                facilities,
                forces,
                stores,
                bodyDroids,
                bodySpyShips,
                bodySolarSats,
                stationExpansionEnabled,
                reconnaissance);
        TerminalOutcome effectiveOutcome = Objects.requireNonNull(terminalOutcome, "terminalOutcome");
        boolean effectiveTerminalHomeLoss = terminalHomeLoss || effectiveOutcome instanceof TerminalOutcome.Defeat;
        return new ColonyEconomyView(
                selectedBody.taggedKey(),
                effectiveTerminalHomeLoss,
                treasuryCarry,
                projectedBodies.bodies(),
                ColonyAndFacilityProjector.projectFacilities(facilities),
                CampaignSubsystemsProjector.projectPersonnel(personnel),
                CampaignSubsystemsProjector.projectSpaceLocal(spaceLocal),
                CampaignSubsystemsProjector.projectHomeItemStock(stores),
                CampaignSubsystemsProjector.projectResearch(
                        catalogue,
                        personnel,
                        researchManager,
                        deviceRevealed,
                        commandRoomHologramCue,
                        commandRoomHologramVecOrdinal),
                CampaignSubsystemsProjector.projectManufacturing(productionRate, catalogue, stores, manufacturing),
                ColonyAndFacilityProjector.projectReconSummary(
                        projectedBodies.orderedBodies(), reconnaissance, satelliteTheftDone, satelliteTheftTimer),
                CampaignSubsystemsProjector.projectMessages(messages),
                FleetAndDiplomacyProjector.projectFleetRoster(
                        forces,
                        politics,
                        colonies,
                        personnel,
                        projectedBodies.bodyKeysByRef(),
                        activeFleetListMode,
                        selectedMobileFleetId,
                        selectedPlanetForceId,
                        newFleetEditorOpen,
                        newFleetEditorName,
                        newFleetEditorKind,
                        destinationPickerOpen,
                        destinationPickerFleetId,
                        destinationPickerReturnScreen,
                        groupRenameActive,
                        fleetsJumpedThisHour,
                        tradeRoutesEnabled,
                        destinationPickerMode),
                FleetAndDiplomacyProjector.projectStarMap(
                        selectedStarMapSystemId, knownStarMapSystemIds, systemKnowledge, antaresDestroyed),
                FleetAndDiplomacyProjector.projectDiplomacy(
                        catalogue,
                        politics,
                        forces,
                        projectedBodies.zoomedVisibleBasePlanets(),
                        interaction,
                        activeAlienScene),
                stationExpansionEnabled,
                ColonyAndFacilityProjector.projectStarterTasks(facilities),
                colonisationEditor,
                MainComputerProjector.projectMainComputer(
                        mainComputerMode,
                        catalogue,
                        systemKnowledge,
                        knownBodies,
                        politics,
                        colonies,
                        reconnaissance,
                        bodyDroids,
                        bodyNameLookup,
                        antaresDestroyed),
                CombatProjector.projectSpaceCombat(
                        pendingSpaceEncounter,
                        activeSpaceBattleId,
                        activeSpaceSimulator,
                        settledSpaceEncounter,
                        activeSpaceResult,
                        settledGroundHandoff),
                CombatProjector.projectGroundCombat(
                        catalogue,
                        pendingGroundAssignment,
                        activeGroundAssignmentBattleId,
                        activeGroundDraft,
                        pendingGroundBattle,
                        activeGroundBattleId,
                        activeGroundSimulator,
                        settledGroundEncounter,
                        activeGroundResult),
                effectiveOutcome);
    }
}
