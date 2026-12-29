package org.openreunion.session.workflow;

import java.security.ProviderException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.LongSupplier;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.ContinuationKind;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.Improvement;
import org.openreunion.random.ReunionLcg32;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.workflow.SessionWorkflowState.PendingManualSave;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.Context;
import org.openreunion.time.OpportunityGate.Phase;

/** Handles manual saves, quick-saves, deferred-save settlement, save cancellation, and save loading. */
final class PersistenceCommandHandler {
    private PersistenceCommandHandler() {}

    enum DeferredSaveOutcome {
        NONE,
        SAVE_UPDATED,
        SAVE_UPDATED_AND_RETURNED
    }

    static CommandDispatchResult handleRequestSave(
            SessionWorkflowState state,
            DefinitionCatalogue catalogue,
            long currentRevision,
            SaveStorage saveStorage,
            int slotIndex,
            String requestId) {
        if (slotIndex < SaveSlot.ManualSlot.MIN_SLOT || slotIndex > SaveSlot.ManualSlot.MAX_SLOT) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.INVALID_TARGET, "Manual save slot must be in 1..12, got " + slotIndex);
        }
        CampaignState campaign = state.campaign().orElse(null);
        if (campaign == null
                || !SessionCommandSupport.isCampaignScreen(state.activeScreen())
                || !state.hasAdmittedMedia()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "RequestSave requires an active campaign on Command Room or Disk");
        }

        PendingManualSave pending = state.pendingManualSave().orElse(null);
        if (pending != null) {
            if (pending.requestId().equals(requestId)) {
                return new CommandDispatchResult.Observed("Save request " + requestId + " is deferred");
            }
            return new CommandDispatchResult.Rejected(
                    RejectionReason.SAVE_PENDING,
                    "Another manual save request is already pending: " + pending.requestId());
        }

        SaveRequestStatus currentStatus = state.saveRequestStatus();
        if (matchesRequestId(currentStatus, requestId)) {
            return new CommandDispatchResult.Observed("Save request " + requestId + " status retained");
        }

        if (campaign.isTerminal()) {
            return SessionCommandSupport.terminalRejection(campaign);
        }
        NavigationScreen screen = state.activeScreen();
        boolean directLockedSpaceLocal = screen != NavigationScreen.CAMPAIGN_DISK && campaign.hasLockedLocalReply();
        boolean directLockedAlien = screen != NavigationScreen.CAMPAIGN_DISK && campaign.hasLockedAlienReply();
        if (campaign.hasPendingNotice()
                || campaign.hasPendingScreenTransition()
                || campaign.owedHourPending()
                || directLockedSpaceLocal
                || directLockedAlien
                || campaign.hasOpenManufacturingEditor()
                || campaign.hasOpenColonisationEditor()
                || campaign.hasGroupRenameActive()
                || campaign.hasPendingSpaceEncounter()
                || campaign.hasPendingGroundEncounter()
                || screen == NavigationScreen.COLONISATION
                || screen == NavigationScreen.ALIEN_SCENE
                || screen == NavigationScreen.DESTINATION_PICKER
                || screen == NavigationScreen.NEW_FLEET_GROUP
                || screen == NavigationScreen.DEFEAT_ENDING
                || screen == NavigationScreen.VICTORY_ENDING
                || SessionCommandSupport.isCombatScreen(screen)) {
            String reason;
            if (campaign.hasPendingNotice()) {
                reason = "Blocking notice awaits acknowledgement";
            } else if (campaign.hasPendingScreenTransition()) {
                reason = "Pending screen transition awaits completion";
            } else if (campaign.owedHourPending()) {
                reason = "Admitted owed hour must execute before capture";
            } else if (directLockedSpaceLocal) {
                reason = "Space Local reply awaits acknowledgement";
            } else if (directLockedAlien) {
                reason = "Alien Talk reply awaits acknowledgement";
            } else if (campaign.hasOpenManufacturingEditor()) {
                reason = "Manufacturing quantity editor awaits confirm or cancel";
            } else if (campaign.hasOpenColonisationEditor() || screen == NavigationScreen.COLONISATION) {
                reason = "Colonisation editor awaits confirm or cancel";
            } else if (campaign.hasGroupRenameActive()) {
                reason = "Finish renaming the fleet group before saving";
            } else if (campaign.hasPendingSpaceEncounter()
                    || campaign.hasPendingGroundEncounter()
                    || SessionCommandSupport.isCombatScreen(screen)) {
                reason = campaign.hasPendingGroundEncounter()
                        ? "Pending tactical ground encounter"
                        : "Pending tactical space encounter";
            } else {
                reason = "Close active overlay or scene before saving";
            }
            state.setPendingManualSave(new PendingManualSave(requestId, slotIndex, currentRevision));
            state.setSaveRequestStatus(new SaveRequestStatus.Deferred(requestId, slotIndex, currentRevision, reason));
            return new CommandDispatchResult.Applied("Save request deferred at unsupported boundary", List.of("save"));
        }

        Objects.requireNonNull(catalogue, "catalogue");
        NavigationScreen suspended =
                state.activeScreen() == NavigationScreen.CAMPAIGN_DISK ? state.suspendedInteractionScreen() : null;
        NavigationScreen snapshotScreen = suspended != null ? suspended : state.activeScreen();
        Context snapshotContext = (state.activeScreen() == NavigationScreen.CAMPAIGN_DISK && suspended == null)
                ? Context.DISK
                : campaign.savedClockContext(snapshotScreen);
        CampaignSnapshot snapshot = campaign.toSnapshot(
                currentRevision,
                catalogue,
                snapshotScreen,
                ContinuationKind.AWAITING_INPUT,
                campaign.lastInputPhase(),
                snapshotContext);
        SaveStorage.WriteResult result =
                saveStorage.write(new SaveSlot.ManualSlot(slotIndex), SaveKind.MANUAL, snapshot);
        return switch (result) {
            case SaveStorage.WriteResult.Written(String sha256, String warning) -> {
                boolean returnedToRoom = completeManualSave(
                        state,
                        new SaveRequestStatus.Written(
                                requestId, slotIndex, currentRevision, campaign.date(), sha256, warning));
                yield new CommandDispatchResult.Applied(
                        "Saved campaign to slot " + slotIndex,
                        returnedToRoom ? List.of("save", "navigation") : List.of("save"));
            }
            case SaveStorage.WriteResult.Failed(String detail) -> {
                state.setSaveRequestStatus(new SaveRequestStatus.Failed(requestId, slotIndex, currentRevision, detail));
                yield new CommandDispatchResult.Rejected(RejectionReason.SAVE_FAILED, detail);
            }
            case SaveStorage.WriteResult.Unverified(String detail) -> {
                state.setSaveRequestStatus(new SaveRequestStatus.Failed(requestId, slotIndex, currentRevision, detail));
                yield new CommandDispatchResult.Rejected(RejectionReason.SAVE_FAILED, detail);
            }
        };
    }

    static CommandDispatchResult handleCancelSave(SessionWorkflowState state, String requestId) {
        if (!state.hasCampaign()
                || !SessionCommandSupport.isCampaignScreen(state.activeScreen())
                || !state.hasAdmittedMedia()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "CancelSave requires an active campaign on Command Room or Disk");
        }
        PendingManualSave pending = state.pendingManualSave().orElse(null);
        if (pending != null && pending.requestId().equals(requestId)) {
            state.clearPendingManualSave();
            state.setSaveRequestStatus(new SaveRequestStatus.Cancelled(requestId, pending.slotIndex()));
            return new CommandDispatchResult.Applied("Cancelled pending save " + requestId, List.of("save"));
        }
        SaveRequestStatus status = state.saveRequestStatus();
        if (status
                        instanceof
                        SaveRequestStatus.Written(
                                String reqId,
                                int slot,
                                long rev,
                                GameDate date,
                                String sha256,
                                String _)
                && reqId.equals(requestId)) {
            state.setSaveRequestStatus(new SaveRequestStatus.AlreadyWritten(reqId, slot, rev, date, sha256));
            return new CommandDispatchResult.Applied("Save already written for " + requestId, List.of("save"));
        }
        if (status instanceof SaveRequestStatus.AlreadyWritten already
                && already.requestId().equals(requestId)) {
            return new CommandDispatchResult.Observed("Save already written for " + requestId);
        }
        return new CommandDispatchResult.Rejected(
                RejectionReason.INVALID_TARGET, "Unknown or expired save request: " + requestId);
    }

    static CommandDispatchResult handleLoadSave(
            SessionWorkflowState state,
            DefinitionCatalogue catalogue,
            LongSupplier freshLoadSeed,
            long currentRevision,
            boolean sessionFaulted,
            SaveStorage saveStorage,
            SaveSlot slot) {
        NavigationScreen screen = state.activeScreen();
        if (!sessionFaulted && screen != NavigationScreen.ENTRY_DISK && screen != NavigationScreen.CAMPAIGN_DISK) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE,
                    "LoadSave requires ENTRY_DISK or CAMPAIGN_DISK screen, active is " + screen);
        }
        if (!state.hasAdmittedMedia()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.MEDIA_NOT_ADMITTED, "Valid original media must be admitted before loading");
        }
        Objects.requireNonNull(catalogue, "catalogue");
        SaveStorage.LoadResult loadResult = saveStorage.read(slot, catalogue);
        return switch (loadResult) {
            case SaveStorage.LoadResult.Failed(String detail) ->
                new CommandDispatchResult.Rejected(RejectionReason.LOAD_FAILED, detail);
            case SaveStorage.LoadResult.Loaded(SaveKind kind, CampaignSnapshot snapshot, String _) -> {
                long seed;
                try {
                    seed = freshLoadSeed.getAsLong();
                } catch (ProviderException _) {
                    yield new CommandDispatchResult.Rejected(
                            RejectionReason.LOAD_FAILED, "Unable to initialise a fresh campaign random stream");
                }
                CampaignState restored =
                        CampaignState.restore(state.lock(), snapshot, catalogue, new ReunionLcg32(seed));
                NavigationScreen capturedScreen = NavigationScreen.valueOf(snapshot.activeScreen());
                if (state.isPositionedNoticeTesting()) {
                    restored.enableWorkingDeveloperForTesting();
                }
                // Preserve settled in-menu screens (e.g. Personnel quote or Space Local offer); close Disk on load.
                NavigationScreen restoredScreen = capturedScreen == NavigationScreen.CAMPAIGN_DISK
                        ? NavigationScreen.COMMAND_ROOM
                        : capturedScreen;
                restored.initialiseRollingCandidate(currentRevision + 1, catalogue, restoredScreen);
                state.replaceCampaign(restored, restoredScreen);
                yield new CommandDispatchResult.Applied(
                        "Loaded " + kind.wireName() + " save into new session", List.of("campaign", "navigation"));
            }
        };
    }

    static CommandDispatchResult handleQuickSave(
            SessionWorkflowState state, DefinitionCatalogue catalogue, long currentRevision, SaveStorage saveStorage) {
        CampaignState campaign = state.campaign().orElse(null);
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
                    "QuickSave requires an active saveable campaign screen, active is " + screen);
        }
        if (campaign.isTerminal()) {
            return SessionCommandSupport.terminalRejection(campaign);
        }
        if (!campaign.frozenImprovements().isEnabled(Improvement.AUTOSAVE)) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "QuickSave requires the Autosave Improvement to be enabled");
        }
        if (campaign.hasPendingNotice()
                || campaign.owedHourPending()
                || campaign.hasActiveAdvisorDialogue()
                || campaign.hasUnrepliedLocalDialogue()
                || campaign.hasLockedLocalReply()
                || campaign.hasLockedAlienReply()
                || campaign.hasOpenManufacturingEditor()
                || campaign.hasOpenColonisationEditor()
                || campaign.hasGroupRenameActive()) {
            return new CommandDispatchResult.Rejected(
                    RejectionReason.WRONG_PHASE, "QuickSave is only permitted at a live settled waiting boundary");
        }
        Objects.requireNonNull(catalogue, "catalogue");
        CampaignSnapshot snapshot = campaign.toSnapshot(
                currentRevision, catalogue, screen, ContinuationKind.AWAITING_INPUT, Phase.WAITING, Context.RUNNING);
        SaveStorage.WriteResult result = saveStorage.write(new SaveSlot.RollingSlot(), SaveKind.QUICK_SAVE, snapshot);
        return switch (result) {
            case SaveStorage.WriteResult.Written(String _, String _) -> {
                campaign.resetRollingMidnightCount();
                yield new CommandDispatchResult.Applied("Quick-saved campaign to rolling slot", List.of("save"));
            }
            case SaveStorage.WriteResult.Failed(String detail) ->
                new CommandDispatchResult.Rejected(RejectionReason.SAVE_FAILED, detail);
            case SaveStorage.WriteResult.Unverified(String detail) ->
                new CommandDispatchResult.Rejected(RejectionReason.SAVE_FAILED, detail);
        };
    }

    static DeferredSaveOutcome servicePendingSaveIfReady(
            SessionWorkflowState state, DefinitionCatalogue catalogue, long settledRevision, SaveStorage saveStorage) {
        PendingManualSave pending = state.pendingManualSave().orElse(null);
        CampaignState campaign = state.campaign().orElse(null);
        NavigationScreen screen = state.activeScreen();
        if (pending == null
                || campaign == null
                || !SessionCommandSupport.isCampaignScreen(screen)
                || !state.hasAdmittedMedia()
                || campaign.hasPendingNotice()
                || campaign.hasPendingScreenTransition()
                || campaign.owedHourPending()
                || (screen != NavigationScreen.CAMPAIGN_DISK && campaign.hasLockedLocalReply())
                || (screen != NavigationScreen.CAMPAIGN_DISK && campaign.hasLockedAlienReply())
                || campaign.hasOpenManufacturingEditor()
                || campaign.hasOpenColonisationEditor()
                || campaign.hasGroupRenameActive()
                || campaign.hasPendingSpaceEncounter()
                || campaign.hasPendingGroundEncounter()
                || campaign.isTerminal()
                || screen == NavigationScreen.COLONISATION
                || screen == NavigationScreen.ALIEN_SCENE
                || screen == NavigationScreen.DESTINATION_PICKER
                || screen == NavigationScreen.NEW_FLEET_GROUP
                || screen == NavigationScreen.DEFEAT_ENDING
                || screen == NavigationScreen.VICTORY_ENDING
                || SessionCommandSupport.isCombatScreen(screen)) {
            return DeferredSaveOutcome.NONE;
        }
        Objects.requireNonNull(catalogue, "catalogue");
        NavigationScreen suspended =
                screen == NavigationScreen.CAMPAIGN_DISK ? state.suspendedInteractionScreen() : null;
        NavigationScreen snapshotScreen = suspended != null ? suspended : screen;
        Context snapshotContext = (screen == NavigationScreen.CAMPAIGN_DISK && suspended == null)
                ? Context.DISK
                : campaign.savedClockContext(snapshotScreen);
        CampaignSnapshot snapshot = campaign.toSnapshot(
                settledRevision,
                catalogue,
                snapshotScreen,
                ContinuationKind.AWAITING_INPUT,
                campaign.lastInputPhase(),
                snapshotContext);
        SaveStorage.WriteResult result =
                saveStorage.write(new SaveSlot.ManualSlot(pending.slotIndex()), SaveKind.MANUAL, snapshot);
        state.clearPendingManualSave();
        return switch (result) {
            case SaveStorage.WriteResult.Written(String sha256, String warning) -> {
                boolean returnedToRoom = completeManualSave(
                        state,
                        new SaveRequestStatus.Written(
                                pending.requestId(),
                                pending.slotIndex(),
                                settledRevision,
                                campaign.date(),
                                sha256,
                                warning));
                yield returnedToRoom ? DeferredSaveOutcome.SAVE_UPDATED_AND_RETURNED : DeferredSaveOutcome.SAVE_UPDATED;
            }
            case SaveStorage.WriteResult.Failed(String detail) -> {
                state.setSaveRequestStatus(new SaveRequestStatus.Failed(
                        pending.requestId(), pending.slotIndex(), settledRevision, detail));
                yield DeferredSaveOutcome.SAVE_UPDATED;
            }
            case SaveStorage.WriteResult.Unverified(String detail) -> {
                state.setSaveRequestStatus(new SaveRequestStatus.Failed(
                        pending.requestId(), pending.slotIndex(), settledRevision, detail));
                yield DeferredSaveOutcome.SAVE_UPDATED;
            }
        };
    }

    static CommandDispatchResult flushAppliedOverlayResult(
            SessionWorkflowState state,
            DefinitionCatalogue catalogue,
            long currentRevision,
            SaveStorage saveStorage,
            CommandDispatchResult result,
            NavigationScreen nextScreenOrNull) {
        if (!(result instanceof CommandDispatchResult.Applied applied)) {
            return result;
        }
        boolean navigated = nextScreenOrNull != null;
        if (navigated) {
            state.activeScreen(nextScreenOrNull);
        }
        DeferredSaveOutcome deferred = servicePendingSaveIfReady(state, catalogue, currentRevision + 1, saveStorage);
        return new CommandDispatchResult.Applied(applied.detail(), combineChangedIdentities(deferred, navigated));
    }

    static List<String> campaignChangedIdentities(DeferredSaveOutcome deferred) {
        return switch (deferred) {
            case NONE -> List.of("campaign");
            case SAVE_UPDATED -> List.of("campaign", "save");
            case SAVE_UPDATED_AND_RETURNED -> List.of("campaign", "save", "navigation");
        };
    }

    static List<String> combineChangedIdentities(DeferredSaveOutcome deferred, boolean navigated) {
        List<String> base = campaignChangedIdentities(deferred);
        if (!navigated || base.contains("navigation")) {
            return base;
        }
        var out = new ArrayList<String>(base.size() + 1);
        out.addAll(base);
        out.add("navigation");
        return List.copyOf(out);
    }

    static boolean completeManualSave(SessionWorkflowState state, SaveRequestStatus.Written written) {
        state.setSaveRequestStatus(written);
        if (state.activeScreen() == NavigationScreen.CAMPAIGN_DISK) {
            NavigationScreen suspended = state.consumeSuspendedInteractionScreen();
            state.activeScreen(suspended != null ? suspended : NavigationScreen.COMMAND_ROOM);
            return true;
        }
        return false;
    }

    private static boolean matchesRequestId(SaveRequestStatus status, String requestId) {
        return switch (status) {
            case SaveRequestStatus.None() -> false;
            case SaveRequestStatus.Deferred(String id, int _, long _, String _) -> id.equals(requestId);
            case SaveRequestStatus.Written(String id, int _, long _, GameDate _, String _, String _) ->
                id.equals(requestId);
            case SaveRequestStatus.Cancelled(String id, int _) -> id.equals(requestId);
            case SaveRequestStatus.AlreadyWritten(String id, int _, long _, GameDate _, String _) ->
                id.equals(requestId);
            case SaveRequestStatus.Failed(String id, int _, long _, String _) -> id.equals(requestId);
            case SaveRequestStatus.SessionFaulted(String id, int _, String _) -> id.equals(requestId);
        };
    }
}
