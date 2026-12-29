package org.openreunion.session.workflow;

import java.util.List;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.entity.EntityId;
import org.openreunion.media.admission.MediaVerificationException;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.workflow.PersistenceCommandHandler.DeferredSaveOutcome;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Context;
import org.openreunion.time.OpportunityGate.Phase;

/** Handles campaign clock boosting, opportunity advancement, notice acknowledgement, and discovery naming. */
final class CampaignClockCommandHandler {
    private CampaignClockCommandHandler() {}

    static CommandDispatchResult handleBoostClock(SessionWorkflowState state, ClockGesture gesture) {
        CampaignState campaign = state.campaign().orElse(null);
        NavigationScreen screen = state.activeScreen();
        if (campaign == null
                || !SessionCommandSupport.isCampaignScreen(screen)
                || isClockPausedOnDiskContext(screen, campaign)
                || campaign.hasOpenManufacturingEditor()) {
            if (campaign != null && campaign.isTerminal()) {
                return SessionCommandSupport.terminalRejection(campaign);
            }
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "BoostClock requires an active campaign on a live screen without an open dialogue, editor, or overlay, active is "
                            + screen);
        }
        if (campaign.isTerminal()) {
            return SessionCommandSupport.terminalRejection(campaign);
        }
        if (!campaign.boostClock(gesture)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Cannot boost clock while a blocking notice awaits acknowledgement");
        }
        state.markClockOnlyProjectionReuse();
        return new CommandDispatchResult.Applied("Clock boosted (" + gesture.name() + ")", List.of("campaign"));
    }

    static CommandDispatchResult handleAdvanceOpportunity(
            SessionWorkflowState state,
            DefinitionCatalogue catalogue,
            long currentRevision,
            SaveStorage saveStorage,
            Phase phase) {
        CampaignState campaign = state.campaign().orElse(null);
        NavigationScreen screen = state.activeScreen();
        if (campaign == null || !SessionCommandSupport.isCampaignScreen(screen)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "AdvanceOpportunity requires an active campaign screen, active is " + screen);
        }
        if (campaign.isTerminal()) {
            return SessionCommandSupport.terminalRejection(campaign);
        }
        if (campaign.hasPendingNotice()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "Cannot advance time while a blocking notice awaits acknowledgement");
        }
        Context context = resolveClockContext(screen, campaign);
        boolean hadOwedHour = campaign.owedHourPending();
        int elapsed;
        try {
            elapsed = campaign.advanceOpportunity(
                    phase,
                    context,
                    catalogue,
                    currentRevision,
                    screen,
                    saveStorage,
                    state.admittedMedia().orElse(null),
                    state.syntheticTestAdmission());
        } catch (MediaVerificationException ex) {
            state.recordMediaFailure(ex.rejection());
            return new CommandDispatchResult.Rejected(
                    RejectionReason.MEDIA_REJECTED, ex.rejection().detail());
        }
        if (campaign.isTerminal()) {
            return new CommandDispatchResult.Applied(
                    elapsed > 0 ? "Advanced campaign by 1 hour" : "Opportunity evaluated (0 hours elapsed)",
                    SessionCommandSupport.terminalOutcomeChangedIdentities(state, campaign));
        }
        boolean navigated = SessionCommandSupport.applySettledScreenTransition(state, campaign, saveStorage);
        DeferredSaveOutcome deferred =
                PersistenceCommandHandler.servicePendingSaveIfReady(state, catalogue, currentRevision + 1, saveStorage);
        if (elapsed == 0
                && !navigated
                && deferred == DeferredSaveOutcome.NONE
                && campaign.owedHourPending() == hadOwedHour) {
            state.markClockOnlyProjectionReuse();
        }
        return new CommandDispatchResult.Applied(
                elapsed > 0 ? "Advanced campaign by 1 hour" : "Opportunity evaluated (0 hours elapsed)",
                PersistenceCommandHandler.combineChangedIdentities(deferred, navigated));
    }

    private static Context resolveClockContext(NavigationScreen screen, CampaignState campaign) {
        if (screen == NavigationScreen.SPACE_COMBAT) {
            return Context.SPACE_BATTLE;
        }
        if (campaign.hasOpenManufacturingEditor()) {
            return Context.PRODUCTION_EDITOR;
        }
        if (isClockPausedOnDiskContext(screen, campaign)) {
            return Context.DISK;
        }
        return Context.RUNNING;
    }

    static boolean isClockPausedOnDiskContext(NavigationScreen screen, CampaignState campaign) {
        return screen == NavigationScreen.ENTRY_DISK
                || screen == NavigationScreen.CAMPAIGN_DISK
                || screen == NavigationScreen.COLONISATION
                || screen == NavigationScreen.DESTINATION_PICKER
                || screen == NavigationScreen.NEW_FLEET_GROUP
                || screen == NavigationScreen.ALIEN_TALK
                || screen == NavigationScreen.ALIEN_SCENE
                || screen == NavigationScreen.DEFEAT_ENDING
                || screen == NavigationScreen.VICTORY_ENDING
                || SessionCommandSupport.isCombatScreen(screen)
                || (screen == NavigationScreen.PERSONNEL && campaign.hasActiveAdvisorDialogue())
                || (screen == NavigationScreen.SPACE_LOCAL
                        && (campaign.hasLockedLocalReply() || campaign.hasUnrepliedLocalDialogue()))
                || campaign.hasActiveAlienTalk();
    }

    static CommandDispatchResult handleAcknowledgeNotice(
            SessionWorkflowState state,
            DefinitionCatalogue catalogue,
            long currentRevision,
            SaveStorage saveStorage,
            String noticeId) {
        CampaignState campaign = state.campaign().orElse(null);
        if (campaign == null
                || !SessionCommandSupport.isCampaignScreen(state.activeScreen())
                || !campaign.hasPendingNotice()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "No blocking notice is awaiting acknowledgement");
        }
        EntityId parsedId = CampaignState.parseNoticeId(noticeId).orElse(null);
        if (parsedId != null
                && campaign.isPendingAntaresDestroyNotice(parsedId)
                && CampaignState.isEvacuatedBeforeAntaresDestroy(state.activeScreen())) {
            state.clearSuspendedInteractionScreen();
            state.activeScreen(NavigationScreen.COMMAND_ROOM);
            campaign.syncScreen(NavigationScreen.COMMAND_ROOM);
        }
        boolean acked;
        try {
            acked = parsedId != null
                    && campaign.acknowledgeNotice(
                            parsedId, saveStorage, state.admittedMedia().orElse(null), state.syntheticTestAdmission());
        } catch (MediaVerificationException ex) {
            state.recordMediaFailure(ex.rejection());
            return new CommandDispatchResult.Rejected(
                    RejectionReason.MEDIA_REJECTED, ex.rejection().detail());
        }
        if (!acked) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Notice identity does not match the active blocking notice");
        }
        if (campaign.isTerminal()) {
            return new CommandDispatchResult.Applied(
                    "Acknowledged notice " + noticeId,
                    SessionCommandSupport.terminalOutcomeChangedIdentities(state, campaign));
        }
        boolean navigated = SessionCommandSupport.applySettledScreenTransition(state, campaign, saveStorage);
        DeferredSaveOutcome deferred =
                PersistenceCommandHandler.servicePendingSaveIfReady(state, catalogue, currentRevision + 1, saveStorage);
        return new CommandDispatchResult.Applied(
                "Acknowledged notice " + noticeId,
                PersistenceCommandHandler.combineChangedIdentities(deferred, navigated));
    }

    static CommandDispatchResult handleAcknowledgeDiscoveryNaming(
            SessionWorkflowState state,
            DefinitionCatalogue catalogue,
            long currentRevision,
            SaveStorage saveStorage,
            String noticeId,
            String chosenName) {
        CampaignState campaign = state.campaign().orElse(null);
        if (campaign == null
                || !SessionCommandSupport.isCampaignScreen(state.activeScreen())
                || !campaign.hasPendingNotice()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "No discovery prompt is awaiting acknowledgement");
        }
        EntityId parsedId = CampaignState.parseNoticeId(noticeId).orElse(null);
        boolean acked;
        try {
            acked = parsedId != null
                    && campaign.acknowledgeDiscoveryNaming(
                            parsedId,
                            chosenName,
                            saveStorage,
                            state.admittedMedia().orElse(null),
                            state.syntheticTestAdmission());
        } catch (MediaVerificationException ex) {
            state.recordMediaFailure(ex.rejection());
            return new CommandDispatchResult.Rejected(
                    RejectionReason.MEDIA_REJECTED, ex.rejection().detail());
        }
        if (!acked) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Discovery notice identity does not match active prompt");
        }
        if (campaign.isTerminal()) {
            return new CommandDispatchResult.Applied(
                    "Acknowledged discovery naming " + noticeId,
                    SessionCommandSupport.terminalOutcomeChangedIdentities(state, campaign));
        }
        boolean navigated = SessionCommandSupport.applySettledScreenTransition(state, campaign, saveStorage);
        DeferredSaveOutcome deferred =
                PersistenceCommandHandler.servicePendingSaveIfReady(state, catalogue, currentRevision + 1, saveStorage);
        return new CommandDispatchResult.Applied(
                "Acknowledged discovery naming " + noticeId,
                PersistenceCommandHandler.combineChangedIdentities(deferred, navigated));
    }
}
