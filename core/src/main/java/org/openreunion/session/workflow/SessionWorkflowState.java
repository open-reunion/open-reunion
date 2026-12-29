package org.openreunion.session.workflow;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaAdmissionResult;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.media.admission.MediaRejection;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.preferences.MediaDirectoryPreference;
import org.openreunion.session.projection.CampaignDiagnostics;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.SaveRequestStatus;

/**
 * Engine-internal mutable state for session navigation, media bootstrap and recovery, Improvement setup, active
 * campaign lifecycle, save-request tracking, and interaction suspension.
 *
 * <p>Every instance is confined to an owning {@link SessionLock}. Reading or mutating mutable state without holding
 * that lock throws {@link IllegalStateException}. Fine-grained state mutators remain package-private to
 * {@code org.openreunion.session.workflow}.
 */
public final class SessionWorkflowState {
    /** Minimal resource-free placeholder recipe used solely by synthetic test sessions. */
    public static final MediaRecipe SYNTHETIC_TEST_RECIPE = new MediaRecipe(
            "synthetic-test",
            1,
            "synthetic-test-admission",
            1,
            List.of(new MediaRecipe.RequiredMember(
                    "synthetic.placeholder", "SYNTHETIC/PLACEHOLDER", 1L, "0".repeat(64))));

    private final SessionLock lock;
    private final MediaRecipe mediaRecipe;
    private final boolean syntheticTestAdmission;
    private final NewGameSeed seed;

    private NavigationScreen activeScreen;
    private AdmittedMediaSet admittedMedia;
    private MediaRejection lastRejection;
    private NavigationScreen mediaSelectionCaller;
    private InterruptedMedia interruptedMedia;
    private ImprovementSelections improvementSelections;
    private CampaignState campaign;
    private boolean positionedNoticeTesting;
    private SaveRequestStatus saveRequestStatus = new SaveRequestStatus.None();
    private PendingManualSave pendingManualSave;
    private NavigationScreen suspendedInteractionScreen;
    private boolean clockOnlyProjectionReuse;

    record PendingManualSave(String requestId, int slotIndex, long requestedRevision) {}

    private record InterruptedMedia(NavigationScreen screen, Path directory) {}

    private SessionWorkflowState(
            SessionLock lock,
            MediaRecipe mediaRecipe,
            boolean syntheticTestAdmission,
            NavigationScreen activeScreen,
            AdmittedMediaSet admittedMedia,
            MediaRejection lastRejection,
            ImprovementSelections improvementSelections,
            NewGameSeed seed) {
        this.lock = Objects.requireNonNull(lock, "lock");
        this.mediaRecipe = Objects.requireNonNull(mediaRecipe, "mediaRecipe");
        this.syntheticTestAdmission = syntheticTestAdmission;
        this.seed = Objects.requireNonNull(seed, "seed");
        this.activeScreen = Objects.requireNonNull(activeScreen, "activeScreen");
        this.admittedMedia = admittedMedia;
        this.lastRejection = lastRejection;
        this.improvementSelections = Objects.requireNonNull(improvementSelections, "improvementSelections");
    }

    /** Initialises session workflow state with the admitted New Game seed for this session. */
    public static SessionWorkflowState initialise(
            SessionLock lock,
            MediaRecipe mediaRecipe,
            ApplicationPreferences initialPreferences,
            boolean syntheticTestAdmission,
            NewGameSeed seed) {
        Objects.requireNonNull(lock, "lock");
        Objects.requireNonNull(mediaRecipe, "mediaRecipe");
        Objects.requireNonNull(initialPreferences, "initialPreferences");
        Objects.requireNonNull(seed, "seed");

        NavigationScreen initialScreen;
        AdmittedMediaSet initialMedia = null;
        MediaRejection initialRejection = null;

        if (syntheticTestAdmission) {
            initialScreen = NavigationScreen.ENTRY_MENU;
        } else if (initialPreferences.mediaDirectory() instanceof MediaDirectoryPreference.Remembered(Path directory)) {
            MediaAdmissionResult admission = MediaAdmission.admit(directory, mediaRecipe);
            switch (admission) {
                case MediaAdmissionResult.Admitted(AdmittedMediaSet mediaSet) -> {
                    initialMedia = mediaSet;
                    initialScreen = NavigationScreen.ENTRY_MENU;
                }
                case MediaAdmissionResult.Rejected(MediaRejection rejection) -> {
                    initialRejection = rejection;
                    initialScreen = NavigationScreen.MEDIA_BOOTSTRAP;
                }
            }
        } else {
            initialScreen = NavigationScreen.MEDIA_BOOTSTRAP;
        }

        return new SessionWorkflowState(
                lock,
                mediaRecipe,
                syntheticTestAdmission,
                initialScreen,
                initialMedia,
                initialRejection,
                initialPreferences.defaultImprovements(),
                seed);
    }

    NewGameSeed seed() {
        return seed;
    }

    public MediaRecipe mediaRecipe() {
        return mediaRecipe;
    }

    public boolean syntheticTestAdmission() {
        return syntheticTestAdmission;
    }

    public NavigationScreen activeScreen() {
        lock.requireHeld();
        return activeScreen;
    }

    /** Returns the currently admitted read-only media set when available. */
    public Optional<AdmittedMediaSet> admittedMedia() {
        lock.requireHeld();
        return Optional.ofNullable(admittedMedia);
    }

    /** Returns the latest actionable media admission or verification rejection when present. */
    public Optional<MediaRejection> lastRejection() {
        lock.requireHeld();
        return Optional.ofNullable(lastRejection);
    }

    public ImprovementSelections improvementSelections() {
        lock.requireHeld();
        return improvementSelections;
    }

    /** Returns the active campaign state when a campaign has been created, or empty otherwise. */
    Optional<CampaignState> campaign() {
        lock.requireHeld();
        return Optional.ofNullable(campaign);
    }

    /** Returns whether a campaign has been created in this session. */
    public boolean hasCampaign() {
        lock.requireHeld();
        return campaign != null;
    }

    /** Assembles the redacted public campaign view for projection assembly. */
    public CampaignView publicCampaignView() {
        lock.requireHeld();
        if (campaign == null) {
            return new CampaignView.None();
        }
        return campaign.toPublicView(suspendedInteractionScreen);
    }

    /** Consumes and clears the clock-only projection reuse hint set by the latest command dispatch. */
    public boolean consumeClockOnlyProjectionReuse() {
        lock.requireHeld();
        boolean reuse = clockOnlyProjectionReuse;
        clockOnlyProjectionReuse = false;
        return reuse;
    }

    /** Returns the active campaign's opportunity counter while holding the session lock. */
    public int campaignOpportunityCounter() {
        lock.requireHeld();
        return campaign == null ? 0 : campaign.opportunityCounter();
    }

    /** Returns the elapsed hours recorded by the latest command while holding the session lock. */
    public int campaignLastCommandElapsedHours() {
        lock.requireHeld();
        return campaign == null ? 0 : campaign.lastCommandElapsedHours();
    }

    void clearClockOnlyProjectionReuse() {
        lock.requireHeld();
        clockOnlyProjectionReuse = false;
    }

    void markClockOnlyProjectionReuse() {
        lock.requireHeld();
        clockOnlyProjectionReuse = true;
    }

    /** Returns the privileged campaign diagnostics while holding the session lock. */
    public Optional<CampaignDiagnostics> diagnostics() {
        lock.requireHeld();
        return Optional.ofNullable(campaign).map(CampaignState::diagnostics);
    }

    /** Returns whether the active campaign is currently blocked on an unacknowledged notice. */
    public boolean hasPendingNotice() {
        lock.requireHeld();
        return campaign != null && campaign.hasPendingNotice();
    }

    /** Returns whether the active campaign has an admitted but unstarted owed hour. */
    public boolean owedHourPending() {
        lock.requireHeld();
        return campaign != null && campaign.owedHourPending();
    }

    /** Returns the current or latest session-bound manual save request status. */
    public SaveRequestStatus saveRequestStatus() {
        lock.requireHeld();
        return saveRequestStatus;
    }

    /** Returns whether an active Space Local reply is locked awaiting player acknowledgement. */
    public boolean hasLockedLocalReply() {
        lock.requireHeld();
        return campaign != null && campaign.hasLockedLocalReply();
    }

    /** Returns whether an active Alien Talk reply is locked awaiting player acknowledgement. */
    public boolean hasLockedAlienReply() {
        lock.requireHeld();
        return campaign != null && campaign.hasLockedAlienReply();
    }

    /** Arms a test-only post-answer fault injection in Alien Talk on synthetic sessions. */
    public void armTestFaultAfterAlienTalkAnswer() {
        lock.requireHeld();
        if (!syntheticTestAdmission || campaign == null) {
            throw new IllegalStateException("Alien Talk fault injection requires a synthetic test campaign");
        }
        campaign.armTestFaultAfterAlienTalkAnswer();
    }

    /** Returns whether the active campaign has settled into either terminal victory or terminal defeat. */
    public boolean isTerminal() {
        lock.requireHeld();
        return campaign != null && campaign.isTerminal();
    }

    /** Arms test-only post-booking ground casualty fault injection on synthetic sessions. */
    public void injectFaultAfterGroundCasualtyBookingForTesting() {
        lock.requireHeld();
        if (!syntheticTestAdmission || campaign == null) {
            throw new IllegalStateException("Ground casualty fault injection requires a synthetic test campaign");
        }
        campaign.injectFaultAfterGroundCasualtyBookingForTesting();
    }

    /** Arms test-only post-booking space casualty fault injection on synthetic sessions. */
    public void injectFaultAfterSpaceCasualtyBookingForTesting() {
        lock.requireHeld();
        if (!syntheticTestAdmission || campaign == null) {
            throw new IllegalStateException("Space casualty fault injection requires a synthetic test campaign");
        }
        campaign.injectFaultAfterSpaceCasualtyBookingForTesting();
    }

    /** Arms a test-only post-debit fault injection on synthetic sessions. */
    public void armTestFaultAfterPaidDebit() {
        lock.requireHeld();
        if (!syntheticTestAdmission || campaign == null) {
            throw new IllegalStateException("Paid fault injection requires a synthetic test campaign");
        }
        campaign.armTestFaultAfterPaidDebit();
    }

    /** Arms a test-only mid-home-loss settlement fault injection on synthetic sessions. */
    public void armTestFaultMidHomeLoss() {
        lock.requireHeld();
        if (!syntheticTestAdmission || campaign == null) {
            throw new IllegalStateException("Home-loss fault injection requires a synthetic test campaign");
        }
        campaign.armTestFaultMidHomeLoss();
    }

    /** Configures unsafe founding deferral context for tests without opening the Colonisation screen. */
    public void setUnsafeFoundingContextForTesting(boolean unsafe) {
        lock.requireHeld();
        if (!syntheticTestAdmission || campaign == null) {
            throw new IllegalStateException("Unsafe founding hook requires a synthetic test campaign");
        }
        campaign.setUnsafeFoundingContextForTesting(unsafe);
    }

    /** Adjusts home energon stock in-memory using signed 32-bit arithmetic on synthetic test sessions. */
    public void adjustHomeEnergonForTesting(int delta) {
        lock.requireHeld();
        if (!syntheticTestAdmission || campaign == null) {
            throw new IllegalStateException("Ore adjustment hook requires a synthetic test campaign");
        }
        campaign.adjustHomeEnergonForTesting(delta);
    }

    /** Enables working-developer idea progression for positioned production-notice tests. */
    public void enablePositionedNoticeTesting() {
        lock.requireHeld();
        this.positionedNoticeTesting = true;
    }

    boolean isPositionedNoticeTesting() {
        lock.requireHeld();
        return positionedNoticeTesting;
    }

    /** Fails any uncommitted deferred manual save when the campaign ends in a terminal outcome. */
    public boolean failPendingSaveOnTerminal(String detail) {
        lock.requireHeld();
        if (pendingManualSave != null) {
            saveRequestStatus = new SaveRequestStatus.Failed(
                    pendingManualSave.requestId(),
                    pendingManualSave.slotIndex(),
                    pendingManualSave.requestedRevision(),
                    detail);
            pendingManualSave = null;
            return true;
        }
        return false;
    }

    /** Fails any uncommitted deferred manual save when the session latches {@code SESSION_FAULTED}. */
    public void failPendingSaveOnFault(String faultDetail) {
        lock.requireHeld();
        if (pendingManualSave != null) {
            saveRequestStatus = new SaveRequestStatus.SessionFaulted(
                    pendingManualSave.requestId(), pendingManualSave.slotIndex(), faultDetail);
            pendingManualSave = null;
        }
    }

    void cancelPendingSaveOnExit() {
        lock.requireHeld();
        if (pendingManualSave != null) {
            saveRequestStatus =
                    new SaveRequestStatus.Cancelled(pendingManualSave.requestId(), pendingManualSave.slotIndex());
            pendingManualSave = null;
        }
    }

    Optional<PendingManualSave> pendingManualSave() {
        lock.requireHeld();
        return Optional.ofNullable(pendingManualSave);
    }

    void setPendingManualSave(PendingManualSave pending) {
        lock.requireHeld();
        this.pendingManualSave = Objects.requireNonNull(pending, "pending");
    }

    void clearPendingManualSave() {
        lock.requireHeld();
        this.pendingManualSave = null;
    }

    void setSaveRequestStatus(SaveRequestStatus status) {
        lock.requireHeld();
        this.saveRequestStatus = Objects.requireNonNull(status, "status");
    }

    void replaceCampaign(CampaignState restoredCampaign, NavigationScreen restoredScreen) {
        lock.requireHeld();
        this.campaign = Objects.requireNonNull(restoredCampaign, "restoredCampaign");
        this.improvementSelections = restoredCampaign.frozenImprovements();
        this.activeScreen = Objects.requireNonNull(restoredScreen, "restoredScreen");
        this.campaign.syncScreen(restoredScreen);
        this.mediaSelectionCaller = null;
        this.pendingManualSave = null;
        this.suspendedInteractionScreen = null;
        this.saveRequestStatus = new SaveRequestStatus.None();
    }

    NavigationScreen suspendedInteractionScreen() {
        lock.requireHeld();
        return suspendedInteractionScreen;
    }

    void setSuspendedInteractionScreen(NavigationScreen screen) {
        lock.requireHeld();
        this.suspendedInteractionScreen = Objects.requireNonNull(screen, "screen");
    }

    NavigationScreen consumeSuspendedInteractionScreen() {
        lock.requireHeld();
        NavigationScreen suspended = this.suspendedInteractionScreen;
        this.suspendedInteractionScreen = null;
        return suspended;
    }

    void clearSuspendedInteractionScreen() {
        lock.requireHeld();
        this.suspendedInteractionScreen = null;
    }

    /** Returns whether original media (or synthetic test admission) is currently available. */
    public boolean hasAdmittedMedia() {
        lock.requireHeld();
        return syntheticTestAdmission || admittedMedia != null;
    }

    /** Returns the directory of an interrupted media binding, if it can be retried. */
    public Optional<Path> mediaRetryDirectory() {
        lock.requireHeld();
        return Optional.ofNullable(interruptedMedia).map(InterruptedMedia::directory);
    }

    /**
     * Records a media consumer failure detected outside command admission, returning navigation to media bootstrap
     * while keeping setup selections intact. Throws {@link IllegalStateException} unless the owning {@link SessionLock}
     * is held.
     */
    public void recordMediaFailure(MediaRejection rejection) {
        lock.requireHeld();
        this.lastRejection = Objects.requireNonNull(rejection, "rejection");
        if (interruptedMedia == null && admittedMedia != null) {
            var caller = activeScreen;
            if (activeScreen == NavigationScreen.MEDIA_BOOTSTRAP) {
                caller = Objects.requireNonNullElse(mediaSelectionCaller, NavigationScreen.ENTRY_MENU);
            }
            this.interruptedMedia = new InterruptedMedia(caller, admittedMedia.rootDirectory());
        } else if (mediaSelectionCaller == null && activeScreen != NavigationScreen.MEDIA_BOOTSTRAP) {
            this.mediaSelectionCaller = activeScreen;
        }
        this.admittedMedia = null;
        this.activeScreen = NavigationScreen.MEDIA_BOOTSTRAP;
    }

    void requireLockHeld() {
        lock.requireHeld();
    }

    void activeScreen(NavigationScreen screen) {
        lock.requireHeld();
        this.activeScreen = Objects.requireNonNull(screen, "screen");
        if (campaign != null) {
            campaign.syncScreen(screen);
        }
        if (screen != NavigationScreen.MEDIA_BOOTSTRAP) {
            mediaSelectionCaller = null;
        }
    }

    void openMediaSelection() {
        lock.requireHeld();
        mediaSelectionCaller = activeScreen;
        clearLastRejection();
        activeScreen(NavigationScreen.MEDIA_BOOTSTRAP);
    }

    NavigationScreen cancelMediaReturnScreen() {
        lock.requireHeld();
        return Objects.requireNonNullElse(mediaSelectionCaller, NavigationScreen.ENTRY_MENU);
    }

    void installCampaign(CampaignState newCampaign) {
        lock.requireHeld();
        if (this.campaign != null) {
            throw new IllegalStateException("Campaign is already installed");
        }
        this.campaign = Objects.requireNonNull(newCampaign, "newCampaign");
    }

    SessionLock lock() {
        return lock;
    }

    void admitMedia(AdmittedMediaSet mediaSet) {
        lock.requireHeld();
        this.admittedMedia = Objects.requireNonNull(mediaSet, "mediaSet");
        this.lastRejection = null;
        NavigationScreen returnScreen = NavigationScreen.ENTRY_MENU;
        if (interruptedMedia != null) {
            returnScreen = interruptedMedia.screen();
        } else if (mediaSelectionCaller == NavigationScreen.CAMPAIGN_DISK
                || mediaSelectionCaller == NavigationScreen.VICTORY_ENDING
                || mediaSelectionCaller == NavigationScreen.DEFEAT_ENDING) {
            returnScreen = mediaSelectionCaller;
        }
        activeScreen(returnScreen);
        this.interruptedMedia = null;
    }

    void rejectMedia(MediaRejection rejection) {
        lock.requireHeld();
        this.lastRejection = Objects.requireNonNull(rejection, "rejection");
    }

    void clearLastRejection() {
        lock.requireHeld();
        this.lastRejection = null;
    }

    void improvementSelections(ImprovementSelections selections) {
        lock.requireHeld();
        this.improvementSelections = Objects.requireNonNull(selections, "selections");
    }
}
