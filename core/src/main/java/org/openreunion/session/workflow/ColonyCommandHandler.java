package org.openreunion.session.workflow;

import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.media.admission.MediaVerificationException;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.workflow.PersistenceCommandHandler.DeferredSaveOutcome;

/** Handles colony management, facilities, research, manufacturing, deployments, and colonisation commands. */
final class ColonyCommandHandler {
    private ColonyCommandHandler() {}

    static CommandDispatchResult handleSelectBody(SessionWorkflowState state, String bodyId) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        CommandDispatchResult result = campaign.selectBody(bodyId);
        if (result instanceof CommandDispatchResult.Applied
                && state.activeScreen() == NavigationScreen.COLONY_SURFACE) {
            try {
                campaign.placeUnplacedOnSelectedSurface(
                        state.admittedMedia().orElse(null), state.syntheticTestAdmission());
            } catch (MediaVerificationException ex) {
                state.recordMediaFailure(ex.rejection());
                return new CommandDispatchResult.Rejected(
                        RejectionReason.MEDIA_REJECTED, ex.rejection().detail());
            }
        }
        return result;
    }

    static CommandDispatchResult handlePlaceFacility(
            SessionWorkflowState state, String facilityTypeId, String bodyId, int column, int row, boolean shiftHeld) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        try {
            return campaign.placeFacility(
                    facilityTypeId,
                    bodyId,
                    column,
                    row,
                    shiftHeld,
                    state.admittedMedia().orElse(null),
                    state.syntheticTestAdmission());
        } catch (MediaVerificationException ex) {
            state.recordMediaFailure(ex.rejection());
            return new CommandDispatchResult.Rejected(
                    RejectionReason.MEDIA_REJECTED, ex.rejection().detail());
        }
    }

    static CommandDispatchResult handleDemolishFacility(SessionWorkflowState state, String facilityId, String bodyId) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        return campaign.demolishFacility(facilityId, bodyId);
    }

    static CommandDispatchResult handleDeployMinerDroid(SessionWorkflowState state, String bodyId) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (campaign.hasLockedLocalReply()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Acknowledge the Space Local reply before deploying miner droids");
        }
        return campaign.deployMinerDroid(bodyId);
    }

    static CommandDispatchResult handleSetColonyTax(SessionWorkflowState state, String bodyId, int taxRate) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        return campaign.setColonyTax(bodyId, taxRate);
    }

    static CommandDispatchResult handleToggleResearch(SessionWorkflowState state, String inventionId) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.RESEARCH) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "ToggleResearch requires RESEARCH screen, active is " + state.activeScreen());
        }
        return campaign.toggleResearch(inventionId);
    }

    static CommandDispatchResult handleOpenManufacturingEditor(SessionWorkflowState state, String recipeId) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.INFO_BUY) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "OpenManufacturingEditor requires INFO_BUY screen, active is " + state.activeScreen());
        }
        return campaign.openManufacturingEditor(recipeId);
    }

    static CommandDispatchResult handleAdjustManufacturingQuantity(SessionWorkflowState state, int delta) {
        CampaignState campaign = SessionCommandSupport.requireActiveNonDiskCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.INFO_BUY) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "AdjustManufacturingQuantity requires INFO_BUY screen, active is " + state.activeScreen());
        }
        return campaign.adjustManufacturingQuantity(delta);
    }

    static CommandDispatchResult handleConfirmManufacturingOrder(
            SessionWorkflowState state, DefinitionCatalogue catalogue, long currentRevision, SaveStorage saveStorage) {
        CampaignState campaign = SessionCommandSupport.requireActiveNonDiskCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.INFO_BUY) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "ConfirmManufacturingOrder requires INFO_BUY screen, active is " + state.activeScreen());
        }
        CommandDispatchResult result = campaign.confirmManufacturingOrder();
        if (result instanceof CommandDispatchResult.Applied applied) {
            DeferredSaveOutcome deferred = PersistenceCommandHandler.servicePendingSaveIfReady(
                    state, catalogue, currentRevision + 1, saveStorage);
            return new CommandDispatchResult.Applied(
                    applied.detail(), PersistenceCommandHandler.campaignChangedIdentities(deferred));
        }
        return result;
    }

    static CommandDispatchResult handleCancelManufacturingOrder(
            SessionWorkflowState state, DefinitionCatalogue catalogue, long currentRevision, SaveStorage saveStorage) {
        CampaignState campaign = SessionCommandSupport.requireActiveNonDiskCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.INFO_BUY) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "CancelManufacturingOrder requires INFO_BUY screen, active is " + state.activeScreen());
        }
        CommandDispatchResult result = campaign.cancelManufacturingOrder();
        if (result instanceof CommandDispatchResult.Applied applied) {
            DeferredSaveOutcome deferred = PersistenceCommandHandler.servicePendingSaveIfReady(
                    state, catalogue, currentRevision + 1, saveStorage);
            return new CommandDispatchResult.Applied(
                    applied.detail(), PersistenceCommandHandler.campaignChangedIdentities(deferred));
        }
        return result;
    }

    static CommandDispatchResult handleDeployStockSatellite(SessionWorkflowState state, String bodyId) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (campaign.hasGroupRenameActive()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Finish renaming the fleet group before deploying satellite");
        }
        NavigationScreen screen = state.activeScreen();
        if (screen != NavigationScreen.STAR_MAP
                && screen != NavigationScreen.COLONY_INFO
                && screen != NavigationScreen.COLONY_SURFACE
                && screen != NavigationScreen.FLEET_CONTROL) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "DeployStockSatellite requires STAR_MAP, COLONY_INFO, COLONY_SURFACE, or FLEET_CONTROL screen, active is "
                            + screen);
        }
        return campaign.deployStockSatellite(bodyId);
    }

    static CommandDispatchResult handleDeployCarriedAttachment(
            SessionWorkflowState state, int attachmentSlot, String bodyId) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (campaign.hasGroupRenameActive()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Finish renaming the fleet group before deploying payload");
        }
        NavigationScreen screen = state.activeScreen();
        if (screen != NavigationScreen.STAR_MAP
                && screen != NavigationScreen.COLONY_INFO
                && screen != NavigationScreen.COLONY_SURFACE
                && screen != NavigationScreen.FLEET_CONTROL) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "Carried deployment requires STAR_MAP, COLONY_INFO, COLONY_SURFACE, or FLEET_CONTROL screen, active is "
                            + screen);
        }
        boolean preferSelectedFleet = screen == NavigationScreen.FLEET_CONTROL;
        return switch (attachmentSlot) {
            case 0 -> campaign.deployCarriedSatellite(bodyId, preferSelectedFleet);
            case 1 -> campaign.deploySpySatellite(bodyId, preferSelectedFleet);
            case 2 -> campaign.deploySpyShip(bodyId, preferSelectedFleet);
            case 3 -> campaign.deploySolarSatellite(bodyId, preferSelectedFleet);
            default -> throw new IllegalArgumentException("Invalid carried attachment slot: " + attachmentSlot);
        };
    }

    static CommandDispatchResult handleDeployMinerStation(SessionWorkflowState state, String bodyId) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (campaign.hasGroupRenameActive()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Finish renaming the fleet group before deploying miner station");
        }
        NavigationScreen screen = state.activeScreen();
        if (screen != NavigationScreen.COLONY_INFO
                && screen != NavigationScreen.COLONY_SURFACE
                && screen != NavigationScreen.FLEET_CONTROL) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "DeployMinerStation requires COLONY_INFO, COLONY_SURFACE, or FLEET_CONTROL screen, active is "
                            + screen);
        }
        return campaign.deployMinerStation(
                bodyId,
                screen == NavigationScreen.COLONY_SURFACE
                        && campaign.selectedBody().taggedKey().equals(bodyId),
                screen == NavigationScreen.FLEET_CONTROL,
                state.admittedMedia().orElse(null),
                state.syntheticTestAdmission());
    }

    static CommandDispatchResult handleOpenColonisation(SessionWorkflowState state, String bodyId) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (campaign.hasLockedLocalReply() || campaign.hasUnrepliedLocalDialogue()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Close the active Space Local dialogue before opening Colonisation");
        }
        if (campaign.hasGroupRenameActive()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Finish renaming the fleet group before opening Colonisation");
        }
        NavigationScreen screen = state.activeScreen();
        if (screen == NavigationScreen.COLONISATION
                || screen == NavigationScreen.CAMPAIGN_DISK
                || screen == NavigationScreen.ALIEN_TALK
                || screen == NavigationScreen.ALIEN_SCENE
                || screen == NavigationScreen.DESTINATION_PICKER
                || screen == NavigationScreen.NEW_FLEET_GROUP
                || SessionCommandSupport.isCombatScreen(screen)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "OpenColonisation is not valid from screen " + screen);
        }
        CommandDispatchResult result = campaign.openColonisation(bodyId);
        if (result instanceof CommandDispatchResult.Applied) {
            state.clearSuspendedInteractionScreen();
            state.activeScreen(NavigationScreen.COLONISATION);
        }
        return result;
    }

    static CommandDispatchResult handleToggleColonisationStarter(SessionWorkflowState state, int slotIndex) {
        CampaignState campaign = SessionCommandSupport.requireActiveNonDiskCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.COLONISATION) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "ToggleColonisationStarter requires COLONISATION screen, active is " + state.activeScreen());
        }
        return campaign.toggleColonisationStarter(slotIndex);
    }

    static CommandDispatchResult handleConfirmColonisation(
            SessionWorkflowState state, DefinitionCatalogue catalogue, long currentRevision, SaveStorage saveStorage) {
        CampaignState campaign = SessionCommandSupport.requireActiveNonDiskCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.COLONISATION) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "ConfirmColonisation requires COLONISATION screen, active is " + state.activeScreen());
        }
        return finishColonisationScreen(
                state, campaign, campaign.confirmColonisation(), catalogue, currentRevision, saveStorage);
    }

    static CommandDispatchResult handleCancelColonisation(
            SessionWorkflowState state, DefinitionCatalogue catalogue, long currentRevision, SaveStorage saveStorage) {
        CampaignState campaign = SessionCommandSupport.requireActiveNonDiskCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.COLONISATION) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "CancelColonisation requires COLONISATION screen, active is " + state.activeScreen());
        }
        return finishColonisationScreen(
                state, campaign, campaign.cancelColonisation(), catalogue, currentRevision, saveStorage);
    }

    private static CommandDispatchResult finishColonisationScreen(
            SessionWorkflowState state,
            CampaignState campaign,
            CommandDispatchResult result,
            DefinitionCatalogue catalogue,
            long currentRevision,
            SaveStorage saveStorage) {
        if (!(result instanceof CommandDispatchResult.Applied applied)) {
            return result;
        }
        state.clearSuspendedInteractionScreen();
        state.activeScreen(NavigationScreen.COLONY_SURFACE);
        try {
            campaign.placeUnplacedOnSelectedSurface(state.admittedMedia().orElse(null), state.syntheticTestAdmission());
        } catch (MediaVerificationException ex) {
            state.recordMediaFailure(ex.rejection());
            return new CommandDispatchResult.Rejected(
                    RejectionReason.MEDIA_REJECTED, ex.rejection().detail());
        }
        DeferredSaveOutcome deferred =
                PersistenceCommandHandler.servicePendingSaveIfReady(state, catalogue, currentRevision + 1, saveStorage);
        return new CommandDispatchResult.Applied(
                applied.detail(), PersistenceCommandHandler.combineChangedIdentities(deferred, true));
    }
}
