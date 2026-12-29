package org.openreunion.session.workflow;

import java.util.List;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.model.GroundUnitType;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.workflow.PersistenceCommandHandler.DeferredSaveOutcome;

/** Handles tactical space combat, ground assignment, ground combat, and battle settlement commands. */
final class CombatCommandHandler {
    private CombatCommandHandler() {}

    static CommandDispatchResult handleInitiateSpaceAttack(
            SessionWorkflowState state,
            SaveStorage saveStorage,
            String targetBodyId,
            String factionId,
            int forceNumber) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.STAR_MAP) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "InitiateSpaceAttack requires STAR_MAP screen, active is " + state.activeScreen());
        }
        CommandDispatchResult result = campaign.initiateSpaceAttack(targetBodyId, factionId, forceNumber);
        if (result instanceof CommandDispatchResult.Applied) {
            state.clearSuspendedInteractionScreen();
            state.activeScreen(
                    campaign.hasActiveSpaceResult()
                            ? NavigationScreen.SPACE_COMBAT_RESULT
                            : NavigationScreen.SPACE_COMBAT);
            campaign.writeRollingCandidateOnScreenEntry(saveStorage);
        }
        return result;
    }

    static CommandDispatchResult handleInitiateGroundAssault(
            SessionWorkflowState state, SaveStorage saveStorage, String fleetId, String targetBodyId) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.STAR_MAP) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "InitiateGroundAssault requires STAR_MAP screen, active is " + state.activeScreen());
        }
        CommandDispatchResult result = campaign.initiateGroundAssault(fleetId, targetBodyId);
        if (result instanceof CommandDispatchResult.Applied) {
            state.clearSuspendedInteractionScreen();
            state.activeScreen(
                    campaign.hasActiveSpaceResult()
                            ? NavigationScreen.SPACE_COMBAT_RESULT
                            : NavigationScreen.SPACE_COMBAT);
            campaign.writeRollingCandidateOnScreenEntry(saveStorage);
        }
        return result;
    }

    static CommandDispatchResult handleStepSpaceCombat(SessionWorkflowState state, int ticks) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.SPACE_COMBAT) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "StepSpaceCombat requires SPACE_COMBAT screen, active is " + state.activeScreen());
        }
        CommandDispatchResult result = campaign.stepSpaceCombat(ticks);
        if (result instanceof CommandDispatchResult.Applied && campaign.hasActiveSpaceResult()) {
            state.clearSuspendedInteractionScreen();
            state.activeScreen(NavigationScreen.SPACE_COMBAT_RESULT);
        }
        return result;
    }

    static CommandDispatchResult handleRetreatFromSpaceCombat(SessionWorkflowState state) {
        CampaignState campaign = SessionCommandSupport.requireActiveNonDiskCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.SPACE_COMBAT) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "RetreatFromSpaceCombat requires SPACE_COMBAT screen, active is " + state.activeScreen());
        }
        CommandDispatchResult result = campaign.retreatFromSpaceCombat();
        if (result instanceof CommandDispatchResult.Applied && campaign.hasActiveSpaceResult()) {
            state.clearSuspendedInteractionScreen();
            state.activeScreen(NavigationScreen.SPACE_COMBAT_RESULT);
        }
        return result;
    }

    static CommandDispatchResult handleEndSpaceBattle(
            SessionWorkflowState state,
            DefinitionCatalogue catalogue,
            long currentRevision,
            SaveStorage saveStorage,
            long battleId,
            long resultId) {
        CampaignState campaign = SessionCommandSupport.requireActiveNonDiskCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.SPACE_COMBAT_RESULT) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "EndSpaceBattle requires SPACE_COMBAT_RESULT screen, active is " + state.activeScreen());
        }
        boolean offensiveDefeat = campaign.isActiveSpaceResultOffensiveDefeat();
        CommandDispatchResult result = campaign.endSpaceBattle(battleId, resultId);
        if (!(result instanceof CommandDispatchResult.Applied applied)) {
            return result;
        }
        state.clearSuspendedInteractionScreen();
        if (campaign.hasActiveGroundAssignment()) {
            state.activeScreen(NavigationScreen.GROUND_ASSIGNMENT);
            return new CommandDispatchResult.Applied(applied.detail(), List.of("campaign", "navigation"));
        }
        state.activeScreen(offensiveDefeat ? NavigationScreen.STAR_MAP : NavigationScreen.COMMAND_ROOM);
        SessionCommandSupport.applySettledScreenTransition(state, campaign, saveStorage);
        DeferredSaveOutcome deferred =
                PersistenceCommandHandler.servicePendingSaveIfReady(state, catalogue, currentRevision + 1, saveStorage);
        return new CommandDispatchResult.Applied(
                applied.detail(), PersistenceCommandHandler.combineChangedIdentities(deferred, true));
    }

    static CommandDispatchResult handleAssignGroundUnitSlot(SessionWorkflowState state, GroundUnitType unitType) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.GROUND_ASSIGNMENT) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "AssignGroundUnitSlot requires GROUND_ASSIGNMENT screen, active is " + state.activeScreen());
        }
        return campaign.assignGroundUnitSlot(unitType);
    }

    static CommandDispatchResult handleRemoveGroundUnitSlot(SessionWorkflowState state, int slotIndex) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.GROUND_ASSIGNMENT) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "RemoveGroundUnitSlot requires GROUND_ASSIGNMENT screen, active is " + state.activeScreen());
        }
        return campaign.removeGroundUnitSlot(slotIndex);
    }

    static CommandDispatchResult handleAdjustGroundUnitSlot(SessionWorkflowState state, int slotIndex, int delta) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.GROUND_ASSIGNMENT) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "AdjustGroundUnitSlot requires GROUND_ASSIGNMENT screen, active is " + state.activeScreen());
        }
        return campaign.adjustGroundUnitSlot(slotIndex, delta);
    }

    static CommandDispatchResult handleCancelGroundAttack(
            SessionWorkflowState state, DefinitionCatalogue catalogue, long currentRevision, SaveStorage saveStorage) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.GROUND_ASSIGNMENT) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "CancelGroundAttack requires GROUND_ASSIGNMENT screen, active is " + state.activeScreen());
        }
        CommandDispatchResult result = campaign.cancelGroundAttack();
        if (!(result instanceof CommandDispatchResult.Applied applied)) {
            return result;
        }
        state.clearSuspendedInteractionScreen();
        state.activeScreen(NavigationScreen.STAR_MAP);
        SessionCommandSupport.applySettledScreenTransition(state, campaign, saveStorage);
        DeferredSaveOutcome deferred =
                PersistenceCommandHandler.servicePendingSaveIfReady(state, catalogue, currentRevision + 1, saveStorage);
        return new CommandDispatchResult.Applied(
                applied.detail(), PersistenceCommandHandler.combineChangedIdentities(deferred, true));
    }

    static CommandDispatchResult handleStartGroundBattle(SessionWorkflowState state) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.GROUND_ASSIGNMENT) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "StartGroundBattle requires GROUND_ASSIGNMENT screen, active is " + state.activeScreen());
        }
        CommandDispatchResult result = campaign.startGroundBattle();
        if (result instanceof CommandDispatchResult.Applied) {
            state.clearSuspendedInteractionScreen();
            state.activeScreen(
                    campaign.hasActiveGroundResult()
                            ? NavigationScreen.GROUND_COMBAT_RESULT
                            : NavigationScreen.GROUND_COMBAT);
        }
        return result;
    }

    static CommandDispatchResult handleStepGroundCombat(SessionWorkflowState state, int ticks) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.GROUND_COMBAT) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "StepGroundCombat requires GROUND_COMBAT screen, active is " + state.activeScreen());
        }
        CommandDispatchResult result = campaign.stepGroundCombat(ticks);
        if (result instanceof CommandDispatchResult.Applied && campaign.hasActiveGroundResult()) {
            state.clearSuspendedInteractionScreen();
            state.activeScreen(NavigationScreen.GROUND_COMBAT_RESULT);
        }
        return result;
    }

    static CommandDispatchResult handleSelectGroundUnit(SessionWorkflowState state, boolean ownSide, int slotIndex) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.GROUND_COMBAT) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "SelectGroundUnit requires GROUND_COMBAT screen, active is " + state.activeScreen());
        }
        return campaign.selectGroundUnit(ownSide, slotIndex);
    }

    static CommandDispatchResult handleIssueGroundMoveOrder(
            SessionWorkflowState state, int slotIndex, int targetX, int targetY) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.GROUND_COMBAT) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "IssueGroundMoveOrder requires GROUND_COMBAT screen, active is " + state.activeScreen());
        }
        return campaign.issueGroundMoveOrder(slotIndex, targetX, targetY);
    }

    static CommandDispatchResult handleIssueGroundAttackOrder(
            SessionWorkflowState state, int slotIndex, int targetSlotIndex) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.GROUND_COMBAT) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "IssueGroundAttackOrder requires GROUND_COMBAT screen, active is " + state.activeScreen());
        }
        return campaign.issueGroundAttackOrder(slotIndex, targetSlotIndex);
    }

    static CommandDispatchResult handleToggleGroundCombatPause(SessionWorkflowState state, boolean paused) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.GROUND_COMBAT) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "ToggleGroundCombatPause requires GROUND_COMBAT screen, active is " + state.activeScreen());
        }
        return campaign.toggleGroundCombatPause(paused);
    }

    static CommandDispatchResult handleRetreatFromGroundCombat(SessionWorkflowState state) {
        CampaignState campaign = SessionCommandSupport.requireActiveNonDiskCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.GROUND_COMBAT) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "RetreatFromGroundCombat requires GROUND_COMBAT screen, active is " + state.activeScreen());
        }
        CommandDispatchResult result = campaign.retreatFromGroundCombat();
        if (result instanceof CommandDispatchResult.Applied && campaign.hasActiveGroundResult()) {
            state.clearSuspendedInteractionScreen();
            state.activeScreen(NavigationScreen.GROUND_COMBAT_RESULT);
        }
        return result;
    }

    static CommandDispatchResult handleEndGroundBattle(
            SessionWorkflowState state,
            DefinitionCatalogue catalogue,
            long currentRevision,
            SaveStorage saveStorage,
            long battleId,
            long resultId) {
        CampaignState campaign = SessionCommandSupport.requireActiveNonDiskCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.GROUND_COMBAT_RESULT) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "EndGroundBattle requires GROUND_COMBAT_RESULT screen, active is " + state.activeScreen());
        }
        CommandDispatchResult result = campaign.endGroundBattle(battleId, resultId);
        if (!(result instanceof CommandDispatchResult.Applied applied)) {
            return result;
        }
        if (campaign.isTerminal()) {
            return new CommandDispatchResult.Applied(
                    applied.detail(), SessionCommandSupport.terminalOutcomeChangedIdentities(state, campaign));
        }
        state.clearSuspendedInteractionScreen();
        state.activeScreen(NavigationScreen.STAR_MAP);
        SessionCommandSupport.applySettledScreenTransition(state, campaign, saveStorage);
        DeferredSaveOutcome deferred =
                PersistenceCommandHandler.servicePendingSaveIfReady(state, catalogue, currentRevision + 1, saveStorage);
        return new CommandDispatchResult.Applied(
                applied.detail(), PersistenceCommandHandler.combineChangedIdentities(deferred, true));
    }
}
