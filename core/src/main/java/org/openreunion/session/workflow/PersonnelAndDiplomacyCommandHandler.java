package org.openreunion.session.workflow;

import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.diplomacy.AlienTalkTable.Continuation;
import org.openreunion.diplomacy.AlienTalkTable.OpenMenu;
import org.openreunion.diplomacy.AlienTalkTable.ReturnToCommandRoom;
import org.openreunion.model.LocalActor;
import org.openreunion.model.StaffRole;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.workflow.PersistenceCommandHandler.DeferredSaveOutcome;

/** Handles advisor dialogue, personnel hiring/courses, Space Local encounters, Alien Talk, and Alien Scenes. */
final class PersonnelAndDiplomacyCommandHandler {
    private PersonnelAndDiplomacyCommandHandler() {}

    static CommandDispatchResult handleOpenAdvisorDialogue(SessionWorkflowState state, StaffRole role) {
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
                    "OpenAdvisorDialogue requires an active non-Disk, non-overlay campaign screen, active is "
                            + screen);
        }
        if (campaign.hasPendingNotice()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Acknowledge the blocking notice before opening Advisor dialogue");
        }
        if (campaign.hasLockedLocalReply()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Acknowledge the Space Local reply before opening Advisor dialogue");
        }
        if (campaign.hasOpenManufacturingEditor()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "Confirm or cancel the manufacturing quantity editor before opening Advisor dialogue");
        }
        if (campaign.hasGroupRenameActive()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Finish renaming the fleet group before opening Advisor dialogue");
        }
        if (screen == NavigationScreen.SPACE_LOCAL) {
            campaign.closeLocalDialogueIfUnreplied();
        }
        CommandDispatchResult result = campaign.openAdvisorDialogue(role);
        if (result instanceof CommandDispatchResult.Applied) {
            state.clearSuspendedInteractionScreen();
            state.activeScreen(NavigationScreen.PERSONNEL);
        }
        return result;
    }

    static CommandDispatchResult handleSelectAdvisorMenu(SessionWorkflowState state, int menuNumber) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.PERSONNEL) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "SelectAdvisorMenu requires PERSONNEL screen, active is " + state.activeScreen());
        }
        return campaign.selectAdvisorMenu(menuNumber);
    }

    static CommandDispatchResult handleShowAdvisorReply(SessionWorkflowState state, int menuNumber, int replyLine) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.PERSONNEL) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "ShowAdvisorReply requires PERSONNEL screen, active is " + state.activeScreen());
        }
        return campaign.showAdvisorReply(menuNumber, replyLine);
    }

    static CommandDispatchResult handleAcknowledgeAdvisorReply(SessionWorkflowState state) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.PERSONNEL) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "AcknowledgeAdvisorReply requires PERSONNEL screen, active is " + state.activeScreen());
        }
        return campaign.acknowledgeAdvisorReply();
    }

    static CommandDispatchResult handleHireCandidate(SessionWorkflowState state, String candidateId) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        return campaign.hireCandidate(candidateId);
    }

    static CommandDispatchResult handleRequestCourseQuote(
            SessionWorkflowState state, StaffRole role, int developerCourse) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        return campaign.requestCourseQuote(role, developerCourse);
    }

    static CommandDispatchResult handleConfirmCourseQuote(SessionWorkflowState state) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        return campaign.confirmCourseQuote();
    }

    static CommandDispatchResult handleCancelCourseQuote(SessionWorkflowState state) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        return campaign.cancelCourseQuote();
    }

    static CommandDispatchResult handleOpenLocalActor(SessionWorkflowState state, LocalActor actor) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.SPACE_LOCAL) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "OpenLocalActor requires SPACE_LOCAL screen, active is " + state.activeScreen());
        }
        return campaign.openLocalActor(actor);
    }

    static CommandDispatchResult handleChooseLocalQuestion(SessionWorkflowState state, int questionId) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.SPACE_LOCAL) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "ChooseLocalQuestion requires SPACE_LOCAL screen, active is " + state.activeScreen());
        }
        return campaign.chooseLocalQuestion(questionId);
    }

    static CommandDispatchResult handleAcknowledgeLocalReply(
            SessionWorkflowState state, DefinitionCatalogue catalogue, long currentRevision, SaveStorage saveStorage) {
        CampaignState campaign = state.campaign().orElse(null);
        if (campaign == null || state.activeScreen() != NavigationScreen.SPACE_LOCAL) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "AcknowledgeLocalReply requires SPACE_LOCAL screen, active is " + state.activeScreen());
        }
        if (campaign.isTerminal()) {
            return SessionCommandSupport.terminalRejection(campaign);
        }
        CommandDispatchResult result = campaign.acknowledgeLocalReply();
        if (result instanceof CommandDispatchResult.Applied) {
            DeferredSaveOutcome deferred = PersistenceCommandHandler.servicePendingSaveIfReady(
                    state, catalogue, currentRevision + 1, saveStorage);
            return new CommandDispatchResult.Applied(
                    "Acknowledged Space Local reply", PersistenceCommandHandler.campaignChangedIdentities(deferred));
        }
        return result;
    }

    static CommandDispatchResult handleCloseLocalDialogue(SessionWorkflowState state) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.SPACE_LOCAL) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "CloseLocalDialogue requires SPACE_LOCAL screen, active is " + state.activeScreen());
        }
        return campaign.closeLocalDialogue();
    }

    static CommandDispatchResult handleAnswerAlienTalk(SessionWorkflowState state, int questionId) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.ALIEN_TALK) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "AnswerAlienTalk requires ALIEN_TALK screen, active is " + state.activeScreen());
        }
        return campaign.answerAlienTalk(questionId);
    }

    static CommandDispatchResult handleAcknowledgeAlienTalkReply(
            SessionWorkflowState state, DefinitionCatalogue catalogue, long currentRevision, SaveStorage saveStorage) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.ALIEN_TALK) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "AcknowledgeAlienTalkReply requires ALIEN_TALK screen, active is " + state.activeScreen());
        }
        Continuation continuation = campaign.acknowledgeAlienTalkReply().orElse(null);
        if (continuation == null) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "No locked Alien Talk reply is awaiting acknowledgement");
        }
        boolean finished = switch (continuation) {
            case OpenMenu _ -> false;
            case ReturnToCommandRoom _ -> true;
        };
        boolean navigated = finished;
        if (finished) {
            state.clearSuspendedInteractionScreen();
            state.activeScreen(NavigationScreen.COMMAND_ROOM);
            SessionCommandSupport.applySettledScreenTransition(state, campaign, saveStorage);
        }
        DeferredSaveOutcome deferred =
                PersistenceCommandHandler.servicePendingSaveIfReady(state, catalogue, currentRevision + 1, saveStorage);
        return new CommandDispatchResult.Applied(
                finished ? "Completed Alien Talk diplomacy" : "Acknowledged Alien Talk reply",
                PersistenceCommandHandler.combineChangedIdentities(deferred, navigated));
    }

    static CommandDispatchResult handleDismissAlienScene(
            SessionWorkflowState state, DefinitionCatalogue catalogue, long currentRevision, SaveStorage saveStorage) {
        CampaignState campaign = SessionCommandSupport.requireReadyEconomyCampaign(state);
        if (campaign == null) {
            return SessionCommandSupport.rejectNotReadyForEconomy(state);
        }
        if (state.activeScreen() != NavigationScreen.ALIEN_SCENE) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "DismissAlienScene requires ALIEN_SCENE screen, active is " + state.activeScreen());
        }
        campaign.dismissAlienScene();
        state.clearSuspendedInteractionScreen();
        NavigationScreen nextScreen = campaign.hasActiveGroundAssignment()
                ? NavigationScreen.GROUND_ASSIGNMENT
                : NavigationScreen.COMMAND_ROOM;
        state.activeScreen(nextScreen);
        if (!campaign.hasActiveGroundAssignment()) {
            SessionCommandSupport.applySettledScreenTransition(state, campaign, saveStorage);
        }
        DeferredSaveOutcome deferred =
                PersistenceCommandHandler.servicePendingSaveIfReady(state, catalogue, currentRevision + 1, saveStorage);
        return new CommandDispatchResult.Applied(
                "Dismissed Alien Scene", PersistenceCommandHandler.combineChangedIdentities(deferred, true));
    }
}
