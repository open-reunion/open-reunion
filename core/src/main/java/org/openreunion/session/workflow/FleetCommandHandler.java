package org.openreunion.session.workflow;

import java.util.List;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.OreKind;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.NavigationScreen;

/** Handles fleet control, cargo transfers, group composition, movement, trade routes, and planet forces commands. */
final class FleetCommandHandler {
    private FleetCommandHandler() {}

    static CommandDispatchResult handleOpenFleetControl(SessionWorkflowState state) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        NavigationScreen screen = state.activeScreen();
        if (screen == NavigationScreen.ALIEN_TALK
                || screen == NavigationScreen.ALIEN_SCENE
                || screen == NavigationScreen.DESTINATION_PICKER
                || screen == NavigationScreen.NEW_FLEET_GROUP
                || SessionCommandSupport.isCombatScreen(screen)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "Close active picker, dialogue, or scene before opening Fleet Control");
        }
        if (campaign.hasLockedLocalReply()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Acknowledge the Space Local reply before opening Fleet Control");
        }
        if (campaign.hasGroupRenameActive()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Finish renaming the fleet group before opening Fleet Control");
        }
        if (screen == NavigationScreen.SPACE_LOCAL) {
            campaign.closeLocalDialogueIfUnreplied();
        }
        campaign.onOpenFleetControl();
        state.clearSuspendedInteractionScreen();
        state.activeScreen(NavigationScreen.FLEET_CONTROL);
        return new CommandDispatchResult.Applied("Opened Fleet Control", List.of("navigation"));
    }

    static CommandDispatchResult handleOpenCargoManifest(SessionWorkflowState state) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (campaign.hasGroupRenameActive()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Finish renaming the fleet group before opening Cargo Manifest");
        }
        NavigationScreen screen = state.activeScreen();
        if (screen != NavigationScreen.SHIP_INFO
                && screen != NavigationScreen.FLEET_CONTROL
                && screen != NavigationScreen.CARGO_MANIFEST
                && screen != NavigationScreen.GROUP_COMPOSITION) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "OpenCargoManifest requires a fleet screen, active is " + screen);
        }
        CommandDispatchResult result = campaign.openCargoManifest();
        if (result instanceof CommandDispatchResult.Applied) {
            state.activeScreen(NavigationScreen.CARGO_MANIFEST);
        }
        return result;
    }

    static CommandDispatchResult handleOpenGroupComposition(SessionWorkflowState state, boolean planetForceMode) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (campaign.hasGroupRenameActive()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Finish renaming the fleet group before switching composition view");
        }
        NavigationScreen screen = state.activeScreen();
        boolean validSource = screen == NavigationScreen.SHIP_INFO
                || screen == NavigationScreen.FLEET_CONTROL
                || screen == NavigationScreen.CARGO_MANIFEST
                || screen == NavigationScreen.GROUP_COMPOSITION
                || screen == NavigationScreen.TRADE_ROUTE_INSPECTOR
                || (planetForceMode && screen == NavigationScreen.COLONY_SURFACE);
        if (!validSource) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "OpenGroupComposition requires a fleet screen or Colony Surface, active is " + screen);
        }
        CommandDispatchResult result = campaign.openGroupComposition(planetForceMode);
        if (result instanceof CommandDispatchResult.Applied) {
            state.activeScreen(NavigationScreen.GROUP_COMPOSITION);
        }
        return result;
    }

    static CommandDispatchResult handleOpenNewFleetEditor(SessionWorkflowState state) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (campaign.hasGroupRenameActive()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Finish renaming the fleet group before creating a fleet group");
        }
        if (state.activeScreen() != NavigationScreen.SHIP_INFO) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "OpenNewFleetEditor requires SHIP_INFO screen, active is " + state.activeScreen());
        }
        CommandDispatchResult result = campaign.openNewFleetEditor();
        if (result instanceof CommandDispatchResult.Applied) {
            state.activeScreen(NavigationScreen.NEW_FLEET_GROUP);
        }
        return result;
    }

    static CommandDispatchResult handleCancelNewFleetEditor(
            SessionWorkflowState state, DefinitionCatalogue catalogue, long currentRevision, SaveStorage saveStorage) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.NEW_FLEET_GROUP) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "CancelNewFleetEditor requires NEW_FLEET_GROUP screen, active is " + state.activeScreen());
        }
        return PersistenceCommandHandler.flushAppliedOverlayResult(
                state,
                catalogue,
                currentRevision,
                saveStorage,
                campaign.cancelNewFleetEditor(),
                NavigationScreen.SHIP_INFO);
    }

    static CommandDispatchResult handleSetNewFleetEditorName(SessionWorkflowState state, String name) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.NEW_FLEET_GROUP) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "SetNewFleetEditorName requires NEW_FLEET_GROUP screen, active is " + state.activeScreen());
        }
        return campaign.setNewFleetEditorName(name);
    }

    static CommandDispatchResult handleCycleNewFleetEditorKind(SessionWorkflowState state) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.NEW_FLEET_GROUP) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "CycleNewFleetEditorKind requires NEW_FLEET_GROUP screen, active is " + state.activeScreen());
        }
        return campaign.cycleNewFleetEditorKind();
    }

    static CommandDispatchResult handleCommitNewFleetGroup(
            SessionWorkflowState state, DefinitionCatalogue catalogue, long currentRevision, SaveStorage saveStorage) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.NEW_FLEET_GROUP) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "CommitNewFleetGroup requires NEW_FLEET_GROUP screen, active is " + state.activeScreen());
        }
        return PersistenceCommandHandler.flushAppliedOverlayResult(
                state,
                catalogue,
                currentRevision,
                saveStorage,
                campaign.commitNewFleetGroup(),
                NavigationScreen.GROUP_COMPOSITION);
    }

    static CommandDispatchResult handleOpenDestinationPicker(SessionWorkflowState state) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        NavigationScreen screen = state.activeScreen();
        if (screen != NavigationScreen.FLEET_CONTROL && screen != NavigationScreen.STAR_MAP) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "OpenDestinationPicker requires FLEET_CONTROL or STAR_MAP screen, active is " + screen);
        }
        CommandDispatchResult result = campaign.openDestinationPicker(screen);
        if (result instanceof CommandDispatchResult.Applied) {
            state.activeScreen(NavigationScreen.DESTINATION_PICKER);
        }
        return result;
    }

    static CommandDispatchResult handleCancelDestinationPicker(
            SessionWorkflowState state, DefinitionCatalogue catalogue, long currentRevision, SaveStorage saveStorage) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.DESTINATION_PICKER) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "CancelDestinationPicker requires DESTINATION_PICKER screen, active is " + state.activeScreen());
        }
        NavigationScreen returnScreen = campaign.destinationPickerReturnScreen();
        return PersistenceCommandHandler.flushAppliedOverlayResult(
                state, catalogue, currentRevision, saveStorage, campaign.cancelDestinationPicker(), returnScreen);
    }

    static CommandDispatchResult handleSelectFleetListMode(SessionWorkflowState state, FleetListMode listMode) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        NavigationScreen screen = state.activeScreen();
        if (screen != NavigationScreen.SHIP_INFO
                && screen != NavigationScreen.FLEET_CONTROL
                && screen != NavigationScreen.GROUP_COMPOSITION
                && screen != NavigationScreen.STAR_MAP) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "SelectFleetListMode requires SHIP_INFO, FLEET_CONTROL, GROUP_COMPOSITION, or STAR_MAP, active is "
                            + screen);
        }
        return campaign.selectFleetListMode(listMode);
    }

    static CommandDispatchResult handleSelectFleetGroup(SessionWorkflowState state, String fleetId) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        NavigationScreen screen = state.activeScreen();
        if (screen != NavigationScreen.SHIP_INFO
                && screen != NavigationScreen.FLEET_CONTROL
                && screen != NavigationScreen.GROUP_COMPOSITION
                && screen != NavigationScreen.TRADE_ROUTE_INSPECTOR
                && screen != NavigationScreen.STAR_MAP) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "SelectFleetGroup requires SHIP_INFO, FLEET_CONTROL, GROUP_COMPOSITION, TRADE_ROUTE_INSPECTOR, or STAR_MAP, active is "
                            + screen);
        }
        return campaign.selectFleetGroup(fleetId, screen);
    }

    static CommandDispatchResult handleBeginGroupRename(SessionWorkflowState state) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.GROUP_COMPOSITION) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "BeginGroupRename requires GROUP_COMPOSITION screen, active is " + state.activeScreen());
        }
        return campaign.beginGroupRename();
    }

    static CommandDispatchResult handleRenameFleetGroup(
            SessionWorkflowState state,
            DefinitionCatalogue catalogue,
            long currentRevision,
            SaveStorage saveStorage,
            String fleetId,
            String newName) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.GROUP_COMPOSITION) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "RenameFleetGroup requires GROUP_COMPOSITION screen, active is " + state.activeScreen());
        }
        return PersistenceCommandHandler.flushAppliedOverlayResult(
                state, catalogue, currentRevision, saveStorage, campaign.renameFleetGroup(fleetId, newName), null);
    }

    static CommandDispatchResult handleEndGroupRename(
            SessionWorkflowState state, DefinitionCatalogue catalogue, long currentRevision, SaveStorage saveStorage) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.GROUP_COMPOSITION) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "EndGroupRename requires GROUP_COMPOSITION screen, active is " + state.activeScreen());
        }
        return PersistenceCommandHandler.flushAppliedOverlayResult(
                state, catalogue, currentRevision, saveStorage, campaign.endGroupRename(), null);
    }

    static CommandDispatchResult handleAdjustGroupUnit(
            SessionWorkflowState state, String fleetId, FleetEquipmentCategory category, int shipSlot, int delta) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.GROUP_COMPOSITION) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "AdjustGroupUnit requires GROUP_COMPOSITION screen, active is " + state.activeScreen());
        }
        return campaign.adjustGroupUnit(fleetId, category, shipSlot, delta);
    }

    static CommandDispatchResult handleAdjustGroupAttachment(
            SessionWorkflowState state,
            String fleetId,
            FleetEquipmentCategory category,
            int shipSlot,
            int weaponSlot,
            int delta) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.GROUP_COMPOSITION) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "AdjustGroupAttachment requires GROUP_COMPOSITION screen, active is " + state.activeScreen());
        }
        return campaign.adjustGroupAttachment(fleetId, category, shipSlot, weaponSlot, delta);
    }

    static CommandDispatchResult handleDisbandFleetGroup(SessionWorkflowState state, String fleetId) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        NavigationScreen screen = state.activeScreen();
        if (screen != NavigationScreen.FLEET_CONTROL && screen != NavigationScreen.GROUP_COMPOSITION) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "DisbandFleetGroup requires FLEET_CONTROL or GROUP_COMPOSITION screen, active is " + screen);
        }
        CommandDispatchResult result = campaign.disbandFleetGroup(fleetId);
        if (result instanceof CommandDispatchResult.Applied applied) {
            state.activeScreen(NavigationScreen.SHIP_INFO);
            return new CommandDispatchResult.Applied(applied.detail(), List.of("campaign", "navigation"));
        }
        return result;
    }

    static CommandDispatchResult handleToggleFleetLaunchOrDock(SessionWorkflowState state, String fleetId) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.FLEET_CONTROL) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "ToggleFleetLaunchOrDock requires FLEET_CONTROL screen, active is " + state.activeScreen());
        }
        return campaign.toggleFleetLaunchOrDock(fleetId);
    }

    static CommandDispatchResult handleOrderFleetMove(
            SessionWorkflowState state,
            DefinitionCatalogue catalogue,
            long currentRevision,
            SaveStorage saveStorage,
            String fleetId,
            String targetBodyId) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.DESTINATION_PICKER) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "OrderFleetMove requires DESTINATION_PICKER screen, active is " + state.activeScreen());
        }
        NavigationScreen returnScreen = campaign.destinationPickerReturnScreen();
        return PersistenceCommandHandler.flushAppliedOverlayResult(
                state,
                catalogue,
                currentRevision,
                saveStorage,
                campaign.orderFleetMove(fleetId, targetBodyId),
                returnScreen);
    }

    static CommandDispatchResult handleOrderFleetInterstellarMove(
            SessionWorkflowState state,
            DefinitionCatalogue catalogue,
            long currentRevision,
            SaveStorage saveStorage,
            String fleetId,
            String systemId) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.DESTINATION_PICKER) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "OrderFleetInterstellarMove requires DESTINATION_PICKER screen, active is " + state.activeScreen());
        }
        NavigationScreen returnScreen = campaign.destinationPickerReturnScreen();
        return PersistenceCommandHandler.flushAppliedOverlayResult(
                state,
                catalogue,
                currentRevision,
                saveStorage,
                campaign.orderFleetInterstellarMove(fleetId, systemId),
                returnScreen);
    }

    static CommandDispatchResult handleTransferCargoOre(
            SessionWorkflowState state, String fleetId, OreKind oreKind, boolean toPlanet, boolean heldLeft) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.CARGO_MANIFEST) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "TransferCargoOre requires CARGO_MANIFEST screen, active is " + state.activeScreen());
        }
        return campaign.transferCargoOre(fleetId, oreKind, toPlanet, heldLeft);
    }

    static CommandDispatchResult handleTransferCargoItem(
            SessionWorkflowState state, String fleetId, int itemSlotIndex, boolean toPlanet) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.CARGO_MANIFEST) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "TransferCargoItem requires CARGO_MANIFEST screen, active is " + state.activeScreen());
        }
        return campaign.transferCargoItem(fleetId, itemSlotIndex, toPlanet);
    }

    static CommandDispatchResult handleOpenTradeRouteBuilder(SessionWorkflowState state) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (campaign.hasGroupRenameActive()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Finish renaming the fleet group before opening Trade Route builder");
        }
        if (state.activeScreen() != NavigationScreen.GROUP_COMPOSITION) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "OpenTradeRouteBuilder requires GROUP_COMPOSITION screen, active is " + state.activeScreen());
        }
        CommandDispatchResult result = campaign.openTradeRouteBuilder();
        if (result instanceof CommandDispatchResult.Applied) {
            state.activeScreen(NavigationScreen.DESTINATION_PICKER);
        }
        return result;
    }

    static CommandDispatchResult handleCreateTradeRoute(
            SessionWorkflowState state,
            DefinitionCatalogue catalogue,
            long currentRevision,
            SaveStorage saveStorage,
            String fleetId,
            List<String> stopBodyIds) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (campaign.hasGroupRenameActive()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Finish renaming the fleet group before creating a trade route");
        }
        NavigationScreen screen = state.activeScreen();
        if (screen != NavigationScreen.DESTINATION_PICKER && screen != NavigationScreen.GROUP_COMPOSITION) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "CreateTradeRoute requires DESTINATION_PICKER or GROUP_COMPOSITION screen, active is " + screen);
        }
        NavigationScreen nextScreen =
                screen == NavigationScreen.DESTINATION_PICKER ? NavigationScreen.GROUP_COMPOSITION : null;
        return PersistenceCommandHandler.flushAppliedOverlayResult(
                state,
                catalogue,
                currentRevision,
                saveStorage,
                campaign.createTradeRoute(fleetId, stopBodyIds),
                nextScreen);
    }

    static CommandDispatchResult handleDeleteTradeRoute(SessionWorkflowState state, String fleetId) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (campaign.hasGroupRenameActive()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Finish renaming the fleet group before deleting a trade route");
        }
        if (state.activeScreen() != NavigationScreen.GROUP_COMPOSITION) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "DeleteTradeRoute requires GROUP_COMPOSITION screen, active is " + state.activeScreen());
        }
        return campaign.deleteTradeRoute(fleetId);
    }

    static CommandDispatchResult handleOpenTradeRouteInspector(SessionWorkflowState state) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        NavigationScreen screen = state.activeScreen();
        if (screen == NavigationScreen.ALIEN_TALK
                || screen == NavigationScreen.ALIEN_SCENE
                || screen == NavigationScreen.DESTINATION_PICKER
                || screen == NavigationScreen.NEW_FLEET_GROUP
                || SessionCommandSupport.isCombatScreen(screen)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "Close active picker, dialogue, or scene before opening Trade Route Inspector");
        }
        if (campaign.hasLockedLocalReply()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "Acknowledge the Space Local reply before opening Trade Route Inspector");
        }
        if (campaign.hasGroupRenameActive()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "Finish renaming the fleet group before opening Trade Route Inspector");
        }
        if (screen == NavigationScreen.SPACE_LOCAL) {
            campaign.closeLocalDialogueIfUnreplied();
        }
        CommandDispatchResult result = campaign.openTradeRouteInspector();
        if (result instanceof CommandDispatchResult.Applied) {
            state.clearSuspendedInteractionScreen();
            state.activeScreen(NavigationScreen.TRADE_ROUTE_INSPECTOR);
        }
        return result;
    }

    static CommandDispatchResult handleOpenPlanetForces(SessionWorkflowState state) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (campaign.hasGroupRenameActive()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Finish renaming the fleet group before opening Planet Forces");
        }
        if (state.activeScreen() != NavigationScreen.COLONY_SURFACE) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "OpenPlanetForces requires COLONY_SURFACE screen, active is " + state.activeScreen());
        }
        CommandDispatchResult result = campaign.openPlanetForces();
        if (result instanceof CommandDispatchResult.Applied) {
            state.activeScreen(NavigationScreen.GROUP_COMPOSITION);
        }
        return result;
    }
}
