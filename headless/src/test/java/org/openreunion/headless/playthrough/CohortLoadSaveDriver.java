package org.openreunion.headless.playthrough;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.LongSupplier;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.headless.LiberationLandmark;
import org.openreunion.headless.LiberationPolicy;
import org.openreunion.headless.PolicyRunHook;
import org.openreunion.headless.playthrough.PlaythroughScenarioContext.MediaBinding;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.model.HeroId;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.ContinuationKind;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.SessionHealth;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignDiagnostics;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.ResearchView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.Phase;

/**
 * Deterministic 10% stratified mid-campaign live {@code LoadSave} verification driver executed inside Gate C
 * ({@code headless/src/test}, keeping {@code headless/src/testFixtures/**} free of {@code campaignDiagnostics}).
 *
 * <p>On every 10th paired seed ({@code entryIndex % 10 == 0}):
 *
 * <ul>
 *   <li>Act 2 ({@code storyGrade >= 3}, settled notice-free non-combat boundary): manual slot 2 on {@code CLASSIC} and
 *       {@code QuickSave} rolling slot on {@code ENHANCED}, both asserting exact pre/post-reload projection parity.
 *   <li>Act 4 ({@code storyGrade >= 5}, settled notice-free boundary): manual slot 4 exact parity on {@code CLASSIC},
 *       and midnight-committed rolling {@code AUTOSAVE} on {@code ENHANCED} respecting pre-midnight
 *       {@code ContinuationKind.HOUR_READY} capture semantics.
 * </ul>
 */
final class CohortLoadSaveDriver {
    static final int STRATIFICATION_PERIOD = 10;
    private static final int AUTOSAVE_MAX_STEPS = 25_000;
    private static final int SETTLE_MAX_STEPS = 20_000;
    private static final int PRE_STEP_RING_CAPACITY = 512;

    private CohortLoadSaveDriver() {}

    /** Outcome of executing a cohort run with optional stratified Act-2 / Act-4 live save/reload round-trips. */
    record DriverResult(PlaySession session, LiberationPolicy policy, RunResult finalRun, int roundTripsVerified) {
        DriverResult {
            Objects.requireNonNull(session, "session");
            Objects.requireNonNull(policy, "policy");
            Objects.requireNonNull(finalRun, "finalRun");
        }
    }

    private record PreStepState(long randomState, int elapsedHours, LiberationPolicy policyCopy) {}

    private record ParityDigest(
            NavigationScreen activeScreen,
            ImprovementSelections improvementSelections,
            HeroId hero,
            GameDate date,
            int opportunityCounter,
            boolean owedHourPending,
            int storyGrade,
            int elapsedHours,
            CampaignResources resources,
            int facilityCount,
            int treasuryCarry,
            Object terminalOutcome,
            Object bodies,
            Object facilities,
            Object knownBodies,
            Object localForces,
            Object contactedFactions,
            String activeInventionId,
            int developerAwayTimer,
            boolean developerAvailable,
            boolean developerHiredWithExperience,
            boolean deviceRevealed,
            Object researchProjects,
            Object personnel,
            Object manufacturing,
            Object spaceLocal,
            Object homeItemStock,
            Object starterTasks,
            Object playerFleets) {
        static ParityDigest capture(SessionProjection proj) {
            CampaignView.Active a = (CampaignView.Active) proj.campaign();
            ResearchView research = a.economy().research();
            return new ParityDigest(
                    proj.activeScreen(),
                    proj.improvementSelections(),
                    a.hero(),
                    a.date(),
                    a.opportunityCounter(),
                    a.owedHourPending(),
                    a.storyGrade(),
                    a.elapsedHours(),
                    a.resources(),
                    a.facilityCount(),
                    a.economy().treasuryCarry(),
                    a.economy().terminalOutcome(),
                    a.economy().bodies(),
                    a.economy().facilities(),
                    a.knownBodies(),
                    a.localForces(),
                    a.economy().diplomacy().contactedFactions(),
                    // Exclude non-deterministic commandRoomHologramCue/VecOrdinal presentation cues (matching
                    // MultiActDifferentialPersistenceTest.ActCheckpointDigest).
                    research.activeInventionId(),
                    research.developerAwayTimer(),
                    research.developerAvailable(),
                    research.developerHiredWithExperience(),
                    research.deviceRevealed(),
                    research.projects(),
                    a.economy().personnel(),
                    a.economy().manufacturing(),
                    a.economy().spaceLocal(),
                    a.economy().homeItemStock(),
                    a.economy().starterTasks(),
                    a.economy().fleets().playerFleets());
        }
    }

    /** Returns {@code true} when paired manifest {@code entryIndex} belongs to the 10% live {@code LoadSave} slice. */
    static boolean isStratifiedSeed(int entryIndex) {
        return entryIndex >= 0 && entryIndex % STRATIFICATION_PERIOD == 0;
    }

    /**
     * Advances {@code initialSession} toward {@link LiberationLandmark#VICTORY_ENDING} executing live save -> destroy
     * -> {@code LoadSave} -> continue round-trips at Act 2 and Act 4.
     */
    static DriverResult runWithLoadSaves(
            PlaySession initialSession,
            LiberationPolicy policy,
            PlaythroughScenarioContext context,
            MediaRecipe realMediaRecipe,
            ImprovementSelections improvements,
            boolean enhanced,
            long campaignSeed,
            SaveStorage saveStorage,
            PolicyRunHook hook,
            SessionInvariantObserver observer,
            int maxStepBudget) {
        PlaySession session = initialSession;
        LiberationPolicy activePolicy = policy;
        int roundTrips = 0;

        // Act 2 checkpoint: first settled notice-free boundary at storyGrade >= 3.
        RunResult toAct2 = activePolicy.advanceUntil(
                session,
                LiberationLandmark.VICTORY_ENDING,
                proj -> isSettledGradeBoundary(proj, 3),
                maxStepBudget,
                hook);
        if (!toAct2.stopped() || !isSettledGradeBoundary(toAct2.projection(), 3)) {
            return new DriverResult(session, activePolicy, toAct2, roundTrips);
        }
        if (enhanced) {
            PlaySession reloaded = performQuickSaveReload(
                    session, context, realMediaRecipe, improvements, campaignSeed, saveStorage, observer);
            if (reloaded == null) {
                return new DriverResult(session, activePolicy, toAct2, roundTrips);
            }
            session = reloaded;
        } else {
            PlaySession reloaded = performManualSlotReload(
                    session,
                    2,
                    "cohort-act2",
                    context,
                    realMediaRecipe,
                    improvements,
                    campaignSeed,
                    saveStorage,
                    observer);
            if (reloaded == null) {
                return new DriverResult(session, activePolicy, toAct2, roundTrips);
            }
            session = reloaded;
        }
        roundTrips++;

        // Act 4 checkpoint: first settled notice-free boundary at storyGrade >= 5.
        RunResult toAct4 = activePolicy.advanceUntil(
                session,
                LiberationLandmark.VICTORY_ENDING,
                proj -> isSettledGradeBoundary(proj, 5),
                remainingBudget(hook, maxStepBudget),
                hook);
        if (!toAct4.stopped() || !isSettledGradeBoundary(toAct4.projection(), 5)) {
            return new DriverResult(session, activePolicy, toAct4, roundTrips);
        }
        if (enhanced) {
            Act4AutosaveOutcome autosave = performAct4AutosaveReload(
                    session,
                    activePolicy,
                    context,
                    realMediaRecipe,
                    improvements,
                    campaignSeed,
                    saveStorage,
                    hook,
                    observer,
                    remainingBudget(hook, maxStepBudget));
            session = autosave.session();
            activePolicy = autosave.policy();
            roundTrips += autosave.roundTripsAdded();
            if (autosave.earlyStop() != null) {
                return new DriverResult(session, activePolicy, autosave.earlyStop(), roundTrips);
            }
        } else {
            PlaySession reloaded = performManualSlotReload(
                    session,
                    4,
                    "cohort-act4",
                    context,
                    realMediaRecipe,
                    improvements,
                    campaignSeed,
                    saveStorage,
                    observer);
            if (reloaded == null) {
                return new DriverResult(session, activePolicy, toAct4, roundTrips);
            }
            session = reloaded;
            roundTrips++;
        }

        // Continue cleanly to terminal VICTORY_ENDING (or defeat/budget).
        RunResult finalRun = activePolicy.advanceUntil(
                session, LiberationLandmark.VICTORY_ENDING, _ -> false, remainingBudget(hook, maxStepBudget), hook);
        return new DriverResult(session, activePolicy, finalRun, roundTrips);
    }

    /**
     * Compares two settled projections across contract-stable campaign state, recording an
     * {@code LOAD_SAVE_PARITY_MISMATCH} invariant violation if they diverge.
     */
    static boolean compareProjectionParity(
            String label,
            SessionProjection expected,
            SessionProjection actual,
            SessionInvariantObserver observer,
            int hour) {
        if (!(expected.campaign() instanceof CampaignView.Active)
                || !(actual.campaign() instanceof CampaignView.Active)) {
            observer.recordExternalViolation(
                    "LOAD_SAVE_PARITY_MISMATCH", hour, label + ": missing active campaign on reload");
            return false;
        }
        ParityDigest exp = ParityDigest.capture(expected);
        ParityDigest act = ParityDigest.capture(actual);
        if (!exp.equals(act)) {
            observer.recordExternalViolation(
                    "LOAD_SAVE_PARITY_MISMATCH", hour, label + ": parity mismatch expected=" + exp + " actual=" + act);
            return false;
        }
        return true;
    }

    private static PlaySession performManualSlotReload(
            PlaySession live,
            int slotNumber,
            String requestId,
            PlaythroughScenarioContext context,
            MediaRecipe realMediaRecipe,
            ImprovementSelections improvements,
            long campaignSeed,
            SaveStorage saveStorage,
            SessionInvariantObserver observer) {
        SessionProjection preProj = live.gateway().readProjection();
        int hour = preProj.campaign() instanceof CampaignView.Active a ? a.elapsedHours() : -1;
        CommandOutcome req =
                CampaignPlaythroughStages.submitRaw(live, new GameCommand.RequestSave(slotNumber, requestId));
        int guard = 0;
        while (req.projection().saveRequestStatus() instanceof SaveRequestStatus.Deferred && guard < 128) {
            req = CampaignPlaythroughStages.submitRaw(live, new GameCommand.AdvanceOpportunity(Phase.WAITING));
            guard++;
        }
        if (!(req.projection().saveRequestStatus() instanceof SaveRequestStatus.Written)) {
            observer.recordExternalViolation(
                    "LOAD_SAVE_WRITE_FAILED",
                    hour,
                    requestId + ": expected Written, got " + req.projection().saveRequestStatus());
            return null;
        }
        SessionProjection savedProj = req.projection();
        long savedRngState = live.campaignDiagnostics().orElseThrow().randomState();
        var slot = new SaveSlot.ManualSlot(slotNumber);

        PlaySession reloaded = createReloadSession(
                context, improvements, realMediaRecipe, campaignSeed, saveStorage, () -> savedRngState);
        if (!loadSlot(reloaded, slot, requestId, observer, hour)) {
            return null;
        }
        SessionProjection reloadedProj = reloaded.gateway().readProjection();
        observer.onReload(reloadedProj);
        if (!compareProjectionParity(requestId, savedProj, reloadedProj, observer, hour)) {
            return null;
        }
        return reloaded;
    }

    private static PlaySession performQuickSaveReload(
            PlaySession live,
            PlaythroughScenarioContext context,
            MediaRecipe realMediaRecipe,
            ImprovementSelections improvements,
            long campaignSeed,
            SaveStorage saveStorage,
            SessionInvariantObserver observer) {
        SessionProjection preProj = live.gateway().readProjection();
        int hour = preProj.campaign() instanceof CampaignView.Active a ? a.elapsedHours() : -1;
        CommandOutcome saved = CampaignPlaythroughStages.submitRaw(live, new GameCommand.QuickSave());
        if (saved.status() != CommandStatus.APPLIED) {
            observer.recordExternalViolation(
                    "LOAD_SAVE_QUICKSAVE_FAILED", hour, "QuickSave failed: " + saved.status() + " " + saved.detail());
            return null;
        }
        var rollingSlot = new SaveSlot.RollingSlot();
        SaveStorage.LoadResult read = saveStorage.read(rollingSlot, context.catalogue());
        if (!(read instanceof SaveStorage.LoadResult.Loaded loaded) || loaded.kind() != SaveKind.QUICK_SAVE) {
            observer.recordExternalViolation(
                    "LOAD_SAVE_QUICKSAVE_DECODE_FAILED", hour, "RollingSlot QuickSave decode failed: " + read);
            return null;
        }
        long savedRngState = live.campaignDiagnostics().orElseThrow().randomState();
        PlaySession reloaded = createReloadSession(
                context, improvements, realMediaRecipe, campaignSeed, saveStorage, () -> savedRngState);
        if (!loadSlot(reloaded, rollingSlot, "act2-quicksave", observer, hour)) {
            return null;
        }
        SessionProjection reloadedProj = reloaded.gateway().readProjection();
        observer.onReload(reloadedProj);
        if (!compareProjectionParity("act2-quicksave", saved.projection(), reloadedProj, observer, hour)) {
            return null;
        }
        return reloaded;
    }

    record Act4AutosaveOutcome(
            PlaySession session, LiberationPolicy policy, int roundTripsAdded, RunResult earlyStop) {}

    static Act4AutosaveOutcome performAct4AutosaveReload(
            PlaySession live,
            LiberationPolicy libPolicy,
            PlaythroughScenarioContext context,
            MediaRecipe realMediaRecipe,
            ImprovementSelections improvements,
            long campaignSeed,
            SaveStorage saveStorage,
            PolicyRunHook hook,
            SessionInvariantObserver observer,
            int maxSteps) {
        long act4StartRevision = live.gateway().readProjection().revision();
        var rollingSlot = new SaveSlot.RollingSlot();
        long previousAutosaveRevision = act4StartRevision - 1L;
        SaveStorage.LoadResult initialRead = saveStorage.read(rollingSlot, context.catalogue());
        if (initialRead instanceof SaveStorage.LoadResult.Loaded existingLoaded
                && existingLoaded.kind() == SaveKind.AUTOSAVE) {
            previousAutosaveRevision =
                    Math.max(previousAutosaveRevision, existingLoaded.snapshot().capturedRevision());
        }
        Map<Long, PreStepState> preStepByRevision = new LinkedHashMap<>(PRE_STEP_RING_CAPACITY + 1, 0.75f, false) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Long, PreStepState> eldest) {
                return size() > PRE_STEP_RING_CAPACITY;
            }
        };

        CampaignSnapshot committedAutosave = null;
        int steps = Math.min(AUTOSAVE_MAX_STEPS, maxSteps);
        for (int i = 0; i < steps; i++) {
            SessionProjection beforeProj = live.gateway().readProjection();
            int beforeHour = beforeProj.campaign() instanceof CampaignView.Active ba ? ba.elapsedHours() : -1;
            CampaignDiagnostics beforeDiag = live.campaignDiagnostics().orElseThrow();
            preStepByRevision.put(
                    beforeProj.revision(), new PreStepState(beforeDiag.randomState(), beforeHour, libPolicy.copy()));
            long beforeCmds = hook.commandsExecuted();
            RunResult single = libPolicy.advanceUntil(live, LiberationLandmark.VICTORY_ENDING, _ -> false, 1, hook);
            if (hook.commandsExecuted() == beforeCmds
                    || single.stopped()
                    || single.projection().activeScreen() == NavigationScreen.DEFEAT_ENDING
                    || single.projection().health() == SessionHealth.SESSION_FAULTED) {
                return new Act4AutosaveOutcome(live, libPolicy, 0, single);
            }
            if (!(single.projection().campaign() instanceof CampaignView.Active active)) {
                continue;
            }
            NavigationScreen afterScreen = single.projection().activeScreen();
            boolean enteredAutosaveScreen =
                    afterScreen != beforeProj.activeScreen() && isAutosaveTriggerScreen(afterScreen);
            if (active.date().hour() != 0 && !enteredAutosaveScreen) {
                continue;
            }
            SaveStorage.LoadResult read = saveStorage.read(rollingSlot, context.catalogue());
            if (read instanceof SaveStorage.LoadResult.Loaded loaded
                    && loaded.kind() == SaveKind.AUTOSAVE
                    && loaded.snapshot().capturedRevision() >= act4StartRevision
                    && loaded.snapshot().capturedRevision() > previousAutosaveRevision) {
                committedAutosave = loaded.snapshot();
                break;
            }
        }
        if (committedAutosave == null) {
            int curHour =
                    live.gateway().readProjection().campaign() instanceof CampaignView.Active a ? a.elapsedHours() : -1;
            observer.recordExternalViolation(
                    "LOAD_SAVE_AUTOSAVE_NOT_COMMITTED",
                    curHour,
                    "No rolling AUTOSAVE committed within " + steps + " steps after act4StartRevision="
                            + act4StartRevision);
            return new Act4AutosaveOutcome(live, libPolicy, 0, null);
        }

        CampaignView.Active postCommitActive = CampaignPlaythroughStages.activeCampaign(live);
        int postCommitHour = postCommitActive.elapsedHours();
        if (committedAutosave.continuation() != ContinuationKind.HOUR_READY) {
            observer.recordExternalViolation(
                    "LOAD_SAVE_AUTOSAVE_CONTINUATION",
                    postCommitHour,
                    "Expected rolling autosave continuation=HOUR_READY, got " + committedAutosave.continuation());
            return new Act4AutosaveOutcome(live, libPolicy, 0, null);
        }
        PreStepState preAutosave = preStepByRevision.get(committedAutosave.capturedRevision());
        if (preAutosave == null) {
            observer.recordExternalViolation(
                    "LOAD_SAVE_AUTOSAVE_PRESTEP_MISSING",
                    postCommitHour,
                    "Missing pre-step RNG/policy state for capturedRevision=" + committedAutosave.capturedRevision());
            return new Act4AutosaveOutcome(live, libPolicy, 0, null);
        }
        if (committedAutosave.elapsedHours() != preAutosave.elapsedHours()) {
            observer.recordExternalViolation(
                    "LOAD_SAVE_AUTOSAVE_HOUR_READY",
                    postCommitHour,
                    "Expected rolling autosave elapsedHours="
                            + preAutosave.elapsedHours()
                            + " (captured pre-step HOUR_READY), got "
                            + committedAutosave.elapsedHours());
            return new Act4AutosaveOutcome(live, libPolicy, 0, null);
        }

        // Settle live branch to first notice-free boundary at or after the committed hour.
        int targetSettleHour = Math.max(postCommitHour, preAutosave.elapsedHours() + 1);
        RunResult settlePre = libPolicy.advanceUntil(
                live,
                LiberationLandmark.VICTORY_ENDING,
                proj -> isNoticeFreeAtLeastHour(proj, targetSettleHour),
                SETTLE_MAX_STEPS,
                hook);
        if (!settlePre.stopped() || !isNoticeFreeAtLeastHour(settlePre.projection(), targetSettleHour)) {
            return new Act4AutosaveOutcome(live, libPolicy, 0, settlePre);
        }
        SessionProjection preReloadAct4 = settlePre.projection();
        int settledHour = ((CampaignView.Active) preReloadAct4.campaign()).elapsedHours();

        // Reload rolling autosave with its exact pre-step HOUR_READY RNG state.
        PlaySession reloaded = createReloadSession(
                context, improvements, realMediaRecipe, campaignSeed, saveStorage, preAutosave::randomState);
        if (!loadSlot(reloaded, rollingSlot, "act4-autosave", observer, settledHour)) {
            return new Act4AutosaveOutcome(live, libPolicy, 0, null);
        }
        int reloadedHour = CampaignPlaythroughStages.activeCampaign(reloaded).elapsedHours();
        if (reloadedHour != committedAutosave.elapsedHours()) {
            observer.recordExternalViolation(
                    "LOAD_SAVE_AUTOSAVE_RELOAD_HOUR",
                    reloadedHour,
                    "Expected reloaded HOUR_READY hour=" + committedAutosave.elapsedHours() + ", got " + reloadedHour);
            return new Act4AutosaveOutcome(live, libPolicy, 0, null);
        }
        observer.onReload(reloaded.gateway().readProjection());

        // Advance reloaded session with the copied pre-step policy and a live invariant observer to settledHour.
        LiberationPolicy postPolicy = preAutosave.policyCopy();
        var postObserver = new SessionInvariantObserver();
        postObserver.onReload(reloaded.gateway().readProjection());
        RunResult settlePost = postPolicy.advanceUntil(
                reloaded,
                LiberationLandmark.VICTORY_ENDING,
                proj -> isNoticeFreeAtLeastHour(proj, settledHour),
                SETTLE_MAX_STEPS,
                PolicyRunHook.bounded(postObserver));
        for (SessionInvariantObserver.InvariantViolation v : postObserver.violations()) {
            observer.recordExternalViolation(v.invariantId(), v.elapsedHours(), "act4-autosave post: " + v.detail());
        }
        if (!settlePost.stopped()) {
            observer.recordExternalViolation(
                    "LOAD_SAVE_AUTOSAVE_SETTLE_FAILED",
                    settledHour,
                    "Reloaded autosave failed settling to hour " + settledHour + ": " + settlePost.detail());
            return new Act4AutosaveOutcome(live, libPolicy, 0, null);
        }
        if (!compareProjectionParity("act4-autosave", preReloadAct4, settlePost.projection(), observer, settledHour)) {
            return new Act4AutosaveOutcome(live, libPolicy, 0, null);
        }
        // Re-seed observer's temporal trackers at settledHour before main campaign execution resumes.
        observer.onReload(settlePost.projection());
        return new Act4AutosaveOutcome(reloaded, postPolicy, 1, null);
    }

    private static boolean isAutosaveTriggerScreen(NavigationScreen screen) {
        return screen == NavigationScreen.SPACE_COMBAT
                || screen == NavigationScreen.SPACE_COMBAT_RESULT
                || screen == NavigationScreen.ALIEN_TALK;
    }

    private static PlaySession createReloadSession(
            PlaythroughScenarioContext context,
            ImprovementSelections improvements,
            MediaRecipe realMediaRecipe,
            long campaignSeed,
            SaveStorage saveStorage,
            LongSupplier loadEntropy) {
        if (context.mediaBinding() instanceof MediaBinding.Synthetic) {
            // createBoundSession drops loadEntropy in Synthetic mode; use createSyntheticLoadSession so reloads
            // preserve the exact pre-save RNG state.
            return context.createSyntheticLoadSession(campaignSeed, saveStorage, loadEntropy);
        }
        return context.createBoundSession(improvements, realMediaRecipe, campaignSeed, saveStorage, loadEntropy);
    }

    private static boolean loadSlot(
            PlaySession reloaded, SaveSlot slot, String label, SessionInvariantObserver observer, int hour) {
        CommandOutcome openDisk = CampaignPlaythroughStages.submitRaw(reloaded, new GameCommand.OpenEntryDisk());
        if (openDisk.status() != CommandStatus.APPLIED) {
            observer.recordExternalViolation(
                    "LOAD_SAVE_OPEN_DISK_FAILED",
                    hour,
                    label + ": OpenEntryDisk returned " + openDisk.status() + " " + openDisk.detail());
            return false;
        }
        CommandOutcome load = CampaignPlaythroughStages.submitRaw(reloaded, new GameCommand.LoadSave(slot));
        if (load.status() != CommandStatus.APPLIED || load.projection().health() != SessionHealth.HEALTHY) {
            observer.recordExternalViolation(
                    "LOAD_SAVE_LOAD_FAILED",
                    hour,
                    label + ": LoadSave returned " + load.status() + "/"
                            + load.projection().health() + " " + load.detail());
            return false;
        }
        return true;
    }

    private static boolean isSettledGradeBoundary(SessionProjection proj, int minGrade) {
        return proj.activeScreen() == NavigationScreen.COMMAND_ROOM
                && proj.campaign() instanceof CampaignView.Active active
                && active.storyGrade() >= minGrade
                && active.pendingNotice() instanceof PendingNoticeView.None
                && active.economy().diplomacy().interaction() instanceof ActiveInteractionView.None;
    }

    private static boolean isNoticeFreeAtLeastHour(SessionProjection proj, int minHour) {
        return proj.activeScreen() == NavigationScreen.COMMAND_ROOM
                && proj.campaign() instanceof CampaignView.Active active
                && active.elapsedHours() >= minHour
                && active.pendingNotice() instanceof PendingNoticeView.None
                && active.economy().diplomacy().interaction() instanceof ActiveInteractionView.None;
    }

    private static int remainingBudget(PolicyRunHook hook, int maxBudget) {
        long remaining = maxBudget - hook.commandsExecuted();
        return (int) Math.max(1L, Math.min(Integer.MAX_VALUE, remaining));
    }
}
