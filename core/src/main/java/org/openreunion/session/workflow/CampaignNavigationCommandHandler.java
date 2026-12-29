package org.openreunion.session.workflow;

import java.util.List;
import org.openreunion.media.admission.MediaVerificationException;
import org.openreunion.model.MainComputerMode;
import org.openreunion.persistence.SettledInteraction;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.NavigationScreen;

/**
 * Handles top-level campaign screen navigation, campaign Disk entry/return, star-map system switching, and computer
 * mode.
 */
final class CampaignNavigationCommandHandler {
    private CampaignNavigationCommandHandler() {}

    static CommandDispatchResult handleOpenCampaignDisk(SessionWorkflowState state) {
        CampaignState campaign = state.campaign().orElse(null);
        NavigationScreen screen = state.activeScreen();
        if (campaign == null
                || !SessionCommandSupport.isCampaignScreen(screen)
                || screen == NavigationScreen.CAMPAIGN_DISK
                || screen == NavigationScreen.COLONISATION
                || screen == NavigationScreen.ALIEN_SCENE
                || screen == NavigationScreen.DESTINATION_PICKER
                || screen == NavigationScreen.NEW_FLEET_GROUP
                || SessionCommandSupport.isCombatScreen(screen)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "OpenCampaignDisk requires an active non-Disk, non-overlay campaign screen, active is " + screen);
        }
        if (campaign.hasPendingNotice()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Acknowledge the blocking notice before opening Disk");
        }
        if (campaign.hasPendingScreenTransition()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Complete pending screen transitions before opening Disk");
        }
        if (campaign.owedHourPending()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Continue the admitted hour before opening Disk");
        }
        if (campaign.hasOpenManufacturingEditor()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "Confirm or cancel the manufacturing quantity editor before opening Disk");
        }
        if (campaign.hasOpenColonisationEditor()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Confirm or cancel colonisation before opening Disk");
        }
        if (campaign.hasGroupRenameActive()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Finish renaming the fleet group before opening Disk");
        }
        if ((screen == NavigationScreen.PERSONNEL
                        && campaign.effectiveInteraction(screen) instanceof SettledInteraction.Advisor)
                || screen == NavigationScreen.ALIEN_TALK
                || screen == NavigationScreen.DEFEAT_ENDING
                || screen == NavigationScreen.VICTORY_ENDING
                || (screen == NavigationScreen.SPACE_LOCAL
                        && (campaign.hasUnrepliedLocalDialogue() || campaign.hasLockedLocalReply()))) {
            state.setSuspendedInteractionScreen(screen);
        } else {
            state.clearSuspendedInteractionScreen();
        }
        state.activeScreen(NavigationScreen.CAMPAIGN_DISK);
        return new CommandDispatchResult.Applied("Opened campaign Disk", List.of("navigation"));
    }

    static CommandDispatchResult handleOpenColonyScreen(SessionWorkflowState state, NavigationScreen targetScreen) {
        CampaignState campaign = state.campaign().orElse(null);
        if (campaign != null && campaign.isTerminal()) {
            return SessionCommandSupport.terminalRejection(campaign);
        }
        NavigationScreen screen = state.activeScreen();
        if (campaign == null
                || !SessionCommandSupport.isCampaignScreen(screen)
                || screen == NavigationScreen.CAMPAIGN_DISK
                || screen == NavigationScreen.COLONISATION
                || screen == NavigationScreen.ALIEN_TALK
                || screen == NavigationScreen.ALIEN_SCENE
                || screen == NavigationScreen.DESTINATION_PICKER
                || screen == NavigationScreen.NEW_FLEET_GROUP
                || screen == NavigationScreen.DEFEAT_ENDING
                || screen == NavigationScreen.VICTORY_ENDING
                || SessionCommandSupport.isCombatScreen(screen)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "Active non-Disk, non-overlay campaign screen required, active is " + screen);
        }
        if (campaign.hasPendingNotice()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Acknowledge the blocking notice before changing screens");
        }
        if (campaign.hasLockedLocalReply()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Acknowledge the Space Local reply before changing screens");
        }
        if (campaign.hasOpenManufacturingEditor()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "Confirm or cancel the manufacturing quantity editor before changing screens");
        }
        if (campaign.hasOpenColonisationEditor()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Confirm or cancel colonisation before changing screens");
        }
        if (campaign.hasGroupRenameActive()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Finish renaming the fleet group before changing screens");
        }
        if (targetScreen == NavigationScreen.COLONY_SURFACE) {
            try {
                campaign.placeUnplacedOnSelectedSurface(
                        state.admittedMedia().orElse(null), state.syntheticTestAdmission());
            } catch (MediaVerificationException ex) {
                state.recordMediaFailure(ex.rejection());
                return new CommandDispatchResult.Rejected(
                        RejectionReason.MEDIA_REJECTED, ex.rejection().detail());
            }
        }
        if (screen == NavigationScreen.SPACE_LOCAL && targetScreen != NavigationScreen.SPACE_LOCAL) {
            campaign.closeLocalDialogueIfUnreplied();
        }
        if (targetScreen == NavigationScreen.PERSONNEL) {
            campaign.onOpenPersonnelCommanders();
        }
        if (targetScreen == NavigationScreen.SHIP_INFO) {
            campaign.onOpenFleetControl();
        }
        if (targetScreen == NavigationScreen.MAIN_COMPUTER) {
            campaign.onOpenMainComputer();
        }
        state.clearSuspendedInteractionScreen();
        state.activeScreen(targetScreen);
        return new CommandDispatchResult.Applied("Opened " + targetScreen.name(), List.of("navigation"));
    }

    static CommandDispatchResult handleReturnToCommandRoom(SessionWorkflowState state) {
        CampaignState campaign = state.campaign().orElse(null);
        NavigationScreen screen = state.activeScreen();
        if (campaign != null
                && campaign.isTerminal()
                && (screen == NavigationScreen.DEFEAT_ENDING || screen == NavigationScreen.VICTORY_ENDING)) {
            return SessionCommandSupport.terminalRejection(campaign);
        }
        if (campaign == null
                || !SessionCommandSupport.isCampaignScreen(screen)
                || screen == NavigationScreen.COMMAND_ROOM
                || screen == NavigationScreen.COLONISATION
                || screen == NavigationScreen.ALIEN_TALK
                || screen == NavigationScreen.ALIEN_SCENE
                || screen == NavigationScreen.DESTINATION_PICKER
                || screen == NavigationScreen.NEW_FLEET_GROUP
                || screen == NavigationScreen.DEFEAT_ENDING
                || screen == NavigationScreen.VICTORY_ENDING
                || SessionCommandSupport.isCombatScreen(screen)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "ReturnToCommandRoom requires an active returnable subscreen, active is " + screen);
        }
        if (campaign.hasPendingNotice()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Acknowledge the blocking notice before returning to Command Room");
        }
        if (screen == NavigationScreen.CAMPAIGN_DISK) {
            NavigationScreen suspended = state.consumeSuspendedInteractionScreen();
            if (suspended != null) {
                state.activeScreen(suspended);
                return new CommandDispatchResult.Applied("Returned to " + suspended.name(), List.of("navigation"));
            }
            if (campaign.isTerminal()) {
                NavigationScreen fallback =
                        campaign.isTerminalVictory() ? NavigationScreen.VICTORY_ENDING : NavigationScreen.DEFEAT_ENDING;
                state.activeScreen(fallback);
                return new CommandDispatchResult.Applied("Returned to " + fallback.name(), List.of("navigation"));
            }
        }
        if (campaign.hasLockedLocalReply()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Acknowledge the Space Local reply before leaving Space Local");
        }
        if (campaign.hasOpenManufacturingEditor()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "Confirm or cancel the manufacturing quantity editor before returning to Command Room");
        }
        if (campaign.hasOpenColonisationEditor()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Confirm or cancel colonisation before returning to Command Room");
        }
        if (screen == NavigationScreen.SPACE_LOCAL) {
            campaign.closeLocalDialogueIfUnreplied();
        }
        state.clearSuspendedInteractionScreen();
        state.activeScreen(NavigationScreen.COMMAND_ROOM);
        return new CommandDispatchResult.Applied("Returned to Command Room", List.of("navigation"));
    }

    static CommandDispatchResult handleSwitchStarMapSystem(SessionWorkflowState state, String systemId) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.STAR_MAP) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "SwitchStarMapSystem requires STAR_MAP screen, active is " + state.activeScreen());
        }
        return campaign.switchStarMapSystem(systemId);
    }

    static CommandDispatchResult handleSelectMainComputerMode(SessionWorkflowState state, MainComputerMode mode) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.MAIN_COMPUTER) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "SelectMainComputerMode requires MAIN_COMPUTER screen, active is " + state.activeScreen());
        }
        return campaign.selectMainComputerMode(mode);
    }
}
