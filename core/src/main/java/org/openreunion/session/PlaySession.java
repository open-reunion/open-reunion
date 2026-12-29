package org.openreunion.session;

import java.security.SecureRandom;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.media.admission.MediaRejection;
import org.openreunion.persistence.SaveSlotSummary;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.random.DrawTapeEntry;
import org.openreunion.random.DrawTapeRandom;
import org.openreunion.random.ReunionLcg32;
import org.openreunion.random.SemanticRandom;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.command.RevisionExpectation;
import org.openreunion.session.projection.CampaignDiagnostics;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.session.workflow.CommandDispatchResult;
import org.openreunion.session.workflow.SessionCommandHandler;
import org.openreunion.session.workflow.SessionLock;
import org.openreunion.session.workflow.SessionWorkflowState;

/**
 * Authoritative single-thread-serialised game execution session.
 *
 * <p>All state changes enter through {@link #gateway()} as typed commands and return immutable
 * {@link SessionProjection} snapshots. Read queries consume zero random draws and never mutate state.
 */
public final class PlaySession {
    private final SessionLock sessionLock = new SessionLock();
    private final DefinitionCatalogue catalogue;
    private final CommandGateway gateway;
    private final SessionWorkflowState workflowState;
    private final SaveStorage saveStorage;
    private static final SecureRandom HOST_ENTROPY = new SecureRandom();

    private final Supplier<SemanticRandom> newGameRandom;
    private final LongSupplier loadEntropy;

    private SessionId sessionId;
    private SessionHealth health = SessionHealth.HEALTHY;
    private String faultDetail = "";
    private long revision;
    private long visualRevision;
    private long visualRevisionSinceRevision;
    private final SessionProjectionAssembler assembler = new SessionProjectionAssembler();
    private SessionProjection cachedProjection;

    private void bumpVisualRevisionLocked() {
        visualRevision++;
        visualRevisionSinceRevision = revision;
    }

    private void mutate(Runnable action) {
        sessionLock.runLocked(() -> {
            cachedProjection = null;
            bumpVisualRevisionLocked();
            action.run();
        });
    }

    private PlaySession(
            DefinitionCatalogue catalogue,
            MediaRecipe mediaRecipe,
            ApplicationPreferences initialPreferences,
            boolean syntheticTestAdmission,
            Supplier<SemanticRandom> newGameRandom,
            SaveStorage saveStorage,
            NewGameSeed seed,
            LongSupplier loadEntropy) {
        this.sessionId = SessionId.generate();
        this.catalogue = Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(seed, "seed");
        seed.requireCatalogue(catalogue);
        this.gateway = new CommandGateway(this);
        this.workflowState = SessionWorkflowState.initialise(
                sessionLock, mediaRecipe, initialPreferences, syntheticTestAdmission, seed);
        this.newGameRandom = Objects.requireNonNull(newGameRandom, "newGameRandom");
        this.loadEntropy = Objects.requireNonNull(loadEntropy, "loadEntropy");
        this.saveStorage = Objects.requireNonNull(saveStorage, "saveStorage");
    }

    /** Creates a production session with the admitted seed for its catalogue. */
    public static PlaySession create(
            DefinitionCatalogue catalogue,
            NewGameSeed seed,
            ApplicationPreferences preferences,
            MediaRecipe recipe,
            SaveStorage storage) {
        long entropy = hostSeed();
        return new PlaySession(
                catalogue,
                recipe,
                preferences,
                false,
                () -> new ReunionLcg32(entropy),
                storage,
                seed,
                PlaySession::hostSeed);
    }

    /**
     * Creates a deterministic test-only session with real media admission against {@code recipe} and explicit campaign
     * and reload seeds, isolating automated playthroughs from host entropy.
     */
    public static PlaySession forMediaTesting(
            DefinitionCatalogue catalogue,
            NewGameSeed seed,
            ApplicationPreferences preferences,
            MediaRecipe recipe,
            long campaignSeed,
            SaveStorage storage,
            LongSupplier loadEntropy) {
        seed.requireCatalogue(catalogue);
        if ((campaignSeed & ~0xFFFF_FFFFL) != 0L) {
            throw new IllegalArgumentException("Campaign seed must fit within unsigned 32-bit range: " + campaignSeed);
        }
        return new PlaySession(
                catalogue,
                recipe,
                preferences,
                false,
                () -> new ReunionLcg32(campaignSeed),
                storage,
                seed,
                loadEntropy);
    }

    /**
     * Creates a test-only session with real media admission against {@code recipe} and deterministic campaign
     * initialisation from {@code campaignSeed}, while keeping host entropy on ordinary player reload.
     *
     * <p>Use the 7-argument overload when reload entropy must also remain deterministic.
     */
    public static PlaySession forMediaTesting(
            DefinitionCatalogue catalogue,
            NewGameSeed seed,
            ApplicationPreferences preferences,
            MediaRecipe recipe,
            long campaignSeed,
            SaveStorage storage) {
        return forMediaTesting(catalogue, seed, preferences, recipe, campaignSeed, storage, PlaySession::hostSeed);
    }

    /**
     * Creates a deterministic session with an admitted seed and synthetic media for tests.
     *
     * <p>Both New Game and subsequent {@code LoadSave} calls draw from deterministic streams derived from
     * {@code campaignSeed}.
     */
    public static PlaySession forSyntheticTesting(
            DefinitionCatalogue catalogue,
            NewGameSeed seed,
            ImprovementSelections improvements,
            long campaignSeed,
            SaveStorage storage) {
        seed.requireCatalogue(catalogue);
        LongSupplier loadEntropy = syntheticLoadEntropy(campaignSeed);
        var preferences = ApplicationPreferences.defaults().withDefaultImprovements(improvements);
        return new PlaySession(
                catalogue,
                SessionWorkflowState.SYNTHETIC_TEST_RECIPE,
                preferences,
                true,
                () -> new ReunionLcg32(campaignSeed),
                storage,
                seed,
                loadEntropy);
    }

    /** Creates a test-only session that uses a checked tape at New Game and supplied LCG entropy on load. */
    public static PlaySession forRandomTesting(
            DefinitionCatalogue catalogue,
            NewGameSeed seed,
            List<DrawTapeEntry> tape,
            SaveStorage storage,
            LongSupplier loadEntropy) {
        seed.requireCatalogue(catalogue);
        List<DrawTapeEntry> entries = List.copyOf(tape);
        return new PlaySession(
                catalogue,
                SessionWorkflowState.SYNTHETIC_TEST_RECIPE,
                ApplicationPreferences.defaults(),
                true,
                () -> new DrawTapeRandom(entries),
                storage,
                seed,
                loadEntropy);
    }

    /** Creates a resource-free native restore differential with controlled New Game and load entropy. */
    public static PlaySession forRandomTesting(
            DefinitionCatalogue catalogue,
            NewGameSeed seed,
            long campaignSeed,
            SaveStorage storage,
            LongSupplier loadEntropy) {
        seed.requireCatalogue(catalogue);
        return new PlaySession(
                catalogue,
                SessionWorkflowState.SYNTHETIC_TEST_RECIPE,
                ApplicationPreferences.defaults(),
                true,
                () -> new ReunionLcg32(campaignSeed),
                storage,
                seed,
                loadEntropy);
    }

    private static long hostSeed() {
        return Integer.toUnsignedLong(HOST_ENTROPY.nextInt());
    }

    private static LongSupplier syntheticLoadEntropy(long campaignSeed) {
        if ((campaignSeed & ~0xFFFF_FFFFL) != 0L) {
            throw new IllegalArgumentException("Campaign seed must fit within unsigned 32-bit range: " + campaignSeed);
        }
        ReunionLcg32 generator = new ReunionLcg32((campaignSeed ^ 0x9E37_79B9L) & 0xFFFF_FFFFL);
        return generator::nextUnsigned32;
    }

    /**
     * Creates a positioned test-only session where the developer is working and schedules a production idea notice on
     * the first admitted hour.
     */
    public static PlaySession forPositionedNoticeTesting(
            DefinitionCatalogue catalogue,
            NewGameSeed seed,
            ImprovementSelections initialImprovements,
            long campaignSeed,
            SaveStorage saveStorage) {
        PlaySession session = forSyntheticTesting(catalogue, seed, initialImprovements, campaignSeed, saveStorage);
        session.mutate(session.workflowState::enablePositionedNoticeTesting);
        return session;
    }

    /** Creates a labelled positioned notice test with an explicit media recipe and normal admission recovery. */
    public static PlaySession forPositionedNoticeTesting(
            DefinitionCatalogue catalogue,
            NewGameSeed seed,
            ApplicationPreferences preferences,
            MediaRecipe recipe,
            SaveStorage saveStorage) {
        PlaySession session = create(catalogue, seed, preferences, recipe, saveStorage);
        session.mutate(session.workflowState::enablePositionedNoticeTesting);
        return session;
    }

    /** Creates a reproducible media-backed notice fixture with fixed campaign and reload entropy. */
    public static PlaySession forPositionedNoticeTesting(
            DefinitionCatalogue catalogue,
            NewGameSeed seed,
            ApplicationPreferences preferences,
            MediaRecipe recipe,
            long campaignSeed,
            SaveStorage saveStorage) {
        PlaySession session =
                forMediaTesting(catalogue, seed, preferences, recipe, campaignSeed, saveStorage, () -> campaignSeed);
        session.mutate(session.workflowState::enablePositionedNoticeTesting);
        return session;
    }

    public SessionId sessionId() {
        return sessionLock.supplyLocked(() -> sessionId);
    }

    public DefinitionCatalogue catalogue() {
        return catalogue;
    }

    /** Returns the single command gateway bound to this session. */
    public CommandGateway gateway() {
        return gateway;
    }

    /**
     * Returns the monotonic non-negative visual revision corresponding to {@code projection}.
     *
     * <p>Clock-only opportunity counter updates leave the visual revision unchanged so any projection sharing the
     * current {@code sessionId} and {@code health} within {@code [visualRevisionSinceRevision, revision]} resolves to
     * the same non-negative visual revision. Stale projections from an earlier visual state, a different session, or a
     * different health state return {@code -(projection.revision() + 1L)}, which is strictly negative and cannot alias
     * any live visual revision.
     */
    public long visualRevisionFor(SessionProjection projection) {
        Objects.requireNonNull(projection, "projection");
        return sessionLock.supplyLocked(() -> projection.sessionId().equals(sessionId)
                        && projection.health() == health
                        && projection.revision() >= visualRevisionSinceRevision
                        && projection.revision() <= revision
                ? visualRevision
                : -(projection.revision() + 1L));
    }

    /** Assembles an immutable point-in-time read projection without side effects or RNG draws. */
    public SessionProjection projection() {
        return sessionLock.supplyLocked(this::buildProjectionLocked);
    }

    SessionProjection assembleFreshProjectionForTesting() {
        return sessionLock.supplyLocked(
                () -> new SessionProjectionAssembler().assemble(sessionId, revision, health, workflowState));
    }

    /** Returns true-world and RNG observations for privileged verification tools. */
    public Optional<CampaignDiagnostics> campaignDiagnostics() {
        return sessionLock.supplyLocked(workflowState::diagnostics);
    }

    /** Returns the currently admitted read-only media set when available. */
    public Optional<AdmittedMediaSet> admittedMediaSet() {
        return sessionLock.supplyLocked(workflowState::admittedMedia);
    }

    /** Atomic result of an inspect or save-listing read query evaluated under {@link #sessionLock}. */
    public record ReadQueryResult(CommandOutcome outcome, List<SaveSlotSummary> saveSlotSummaries) {
        public ReadQueryResult {
            Objects.requireNonNull(outcome, "outcome");
            Objects.requireNonNull(saveSlotSummaries, "saveSlotSummaries");
            saveSlotSummaries = List.copyOf(saveSlotSummaries);
        }
    }

    /**
     * Evaluates a read-only inspect/save-listing query atomically under {@link #sessionLock} using command-gateway
     * session and fault precedence ({@code WRONG_SESSION} before {@code SESSION_FAULTED} before
     * {@code STALE_REVISION}).
     */
    public ReadQueryResult readQuery(
            SessionId targetSession, RevisionExpectation expectation, boolean includeSaveSlots, String okDetail) {
        Objects.requireNonNull(targetSession, "targetSession");
        Objects.requireNonNull(expectation, "expectation");
        Objects.requireNonNull(okDetail, "okDetail");
        return sessionLock.supplyLocked(() -> {
            if (!targetSession.equals(sessionId)) {
                return new ReadQueryResult(
                        rejectedLocked(
                                RejectionReason.WRONG_SESSION,
                                "Query targets session " + targetSession.asString() + " instead of active session "
                                        + sessionId.asString()),
                        List.of());
            }
            if (health == SessionHealth.SESSION_FAULTED) {
                return new ReadQueryResult(
                        new CommandOutcome(
                                CommandStatus.SESSION_FAULTED,
                                RejectionReason.SESSION_FAULTED,
                                faultDetail,
                                sessionId,
                                revision,
                                List.of(),
                                buildProjectionLocked(),
                                LocalisedText.NONE),
                        List.of());
            }
            if (expectation instanceof RevisionExpectation.Exact(long expected) && expected != revision) {
                return new ReadQueryResult(
                        rejectedLocked(
                                RejectionReason.STALE_REVISION,
                                "Expected revision " + expected + " does not match current revision " + revision),
                        List.of());
            }
            List<SaveSlotSummary> summaries = List.of();
            if (includeSaveSlots) {
                try {
                    summaries = saveStorage.listSummaries(catalogue);
                } catch (RuntimeException failure) {
                    String detail =
                            failure.getMessage() == null || failure.getMessage().isBlank()
                                    ? failure.getClass().getSimpleName()
                                    : failure.getMessage();
                    return new ReadQueryResult(rejectedLocked(RejectionReason.LOAD_FAILED, detail), List.of());
                }
            }
            return new ReadQueryResult(
                    new CommandOutcome(
                            CommandStatus.APPLIED,
                            RejectionReason.NONE,
                            okDetail,
                            sessionId,
                            revision,
                            List.of(),
                            buildProjectionLocked(),
                            LocalisedText.NONE),
                    summaries);
        });
    }

    /**
     * Lists detached metadata summaries for persistent manual and rolling save slots without mutating session state.
     */
    public List<SaveSlotSummary> saveSlotSummaries() {
        return sessionLock.supplyLocked(() -> saveStorage.listSummaries(catalogue));
    }

    /**
     * Reports a media failure detected while decoding admitted resources, returning the session to media-recovery UI
     * while keeping campaign health and setup selections intact.
     */
    public void reportMediaFailure(MediaRejection rejection) {
        Objects.requireNonNull(rejection, "rejection");
        sessionLock.runLocked(() -> recordMediaFailureLocked(rejection));
    }

    /** Reports a consumer failure only if its exact media binding is still active. */
    public void reportMediaFailure(AdmittedMediaSet binding, MediaRejection rejection) {
        Objects.requireNonNull(binding, "binding");
        Objects.requireNonNull(rejection, "rejection");
        sessionLock.runLocked(() -> {
            if (workflowState.admittedMedia().orElse(null) == binding) {
                recordMediaFailureLocked(rejection);
            }
        });
    }

    private void recordMediaFailureLocked(MediaRejection rejection) {
        if (health == SessionHealth.SESSION_FAULTED || workflowState.activeScreen() == NavigationScreen.EXITED) {
            return;
        }
        cachedProjection = null;
        workflowState.recordMediaFailure(rejection);
        revision++;
        bumpVisualRevisionLocked();
    }

    /**
     * Enables test-only fault injection immediately after a paid debit and before owner commit on synthetic sessions.
     */
    public void armTestFaultAfterPaidDebitForTesting() {
        mutate(workflowState::armTestFaultAfterPaidDebit);
    }

    /** Enables test-only fault injection during home colony collapse settlement on synthetic sessions. */
    public void armTestFaultMidHomeLossForTesting() {
        mutate(workflowState::armTestFaultMidHomeLoss);
    }

    /** Enables test-only fault injection immediately after committing an Alien Talk answer on synthetic sessions. */
    public void armTestFaultAfterAlienTalkAnswerForTesting() {
        mutate(workflowState::armTestFaultAfterAlienTalkAnswer);
    }

    /** Arms test-only post-booking space casualty fault injection on synthetic sessions. */
    public void injectFaultAfterSpaceCasualtyBookingForTesting() {
        mutate(workflowState::injectFaultAfterSpaceCasualtyBookingForTesting);
    }

    /** Arms test-only post-booking ground casualty fault injection on synthetic sessions. */
    public void injectFaultAfterGroundCasualtyBookingForTesting() {
        mutate(workflowState::injectFaultAfterGroundCasualtyBookingForTesting);
    }

    /** Configures test-only unsafe founding deferral context without requiring the Colonisation screen. */
    public void setUnsafeFoundingContextForTesting(boolean unsafe) {
        mutate(() -> workflowState.setUnsafeFoundingContextForTesting(unsafe));
    }

    void adjustHomeEnergonForTesting(int delta) {
        mutate(() -> workflowState.adjustHomeEnergonForTesting(delta));
    }

    /** Latches {@link SessionHealth#SESSION_FAULTED}, refusing all further commands and mutations on this session. */
    public void latchSessionFault(String detail) {
        Objects.requireNonNull(detail, "detail");
        sessionLock.runLocked(() -> {
            if (health == SessionHealth.SESSION_FAULTED) {
                return;
            }
            cachedProjection = null;
            bumpVisualRevisionLocked();
            health = SessionHealth.SESSION_FAULTED;
            faultDetail = detail.isBlank() ? "Session faulted" : detail;
            workflowState.failPendingSaveOnFault(faultDetail);
        });
    }

    CommandOutcome execute(CommandEnvelope envelope) {
        Objects.requireNonNull(envelope, "envelope");
        return sessionLock.supplyLocked(() -> executeLocked(envelope));
    }

    private CommandOutcome executeLocked(CommandEnvelope envelope) {
        if (!envelope.sessionId().equals(sessionId)) {
            return rejectedLocked(
                    RejectionReason.WRONG_SESSION,
                    "Command targets session " + envelope.sessionId().asString() + " instead of active session "
                            + sessionId.asString());
        }
        boolean loadCommand = envelope.command() instanceof GameCommand.LoadSave;
        if (health == SessionHealth.SESSION_FAULTED && !loadCommand) {
            return new CommandOutcome(
                    CommandStatus.SESSION_FAULTED,
                    RejectionReason.SESSION_FAULTED,
                    faultDetail,
                    sessionId,
                    revision,
                    List.of(),
                    buildProjectionLocked(),
                    LocalisedText.NONE);
        }
        if (workflowState.activeScreen() == NavigationScreen.EXITED && health != SessionHealth.SESSION_FAULTED) {
            return rejectedLocked(RejectionReason.SESSION_EXITED, "Session has already exited");
        }
        if (envelope.revisionExpectation() instanceof RevisionExpectation.Exact(long expected)
                && expected != revision) {
            return rejectedLocked(
                    RejectionReason.STALE_REVISION,
                    "Expected revision " + expected + " does not match current revision " + revision);
        }

        SessionProjection prior = cachedProjection;
        cachedProjection = null;
        NavigationScreen priorScreen = workflowState.activeScreen();
        Optional<MediaRejection> priorRejection = workflowState.lastRejection();
        SaveRequestStatus priorSaveStatus = workflowState.saveRequestStatus();
        GameCommand command = envelope.command();
        CommandDispatchResult dispatched;
        try {
            dispatched = SessionCommandHandler.handle(
                    workflowState,
                    catalogue,
                    newGameRandom,
                    loadEntropy,
                    revision,
                    health == SessionHealth.SESSION_FAULTED,
                    saveStorage,
                    command);
            if (loadCommand
                    || command instanceof GameCommand.OpenEntryDisk
                    || command instanceof GameCommand.OpenCampaignDisk
                    || command instanceof GameCommand.RequestSave
                    || command instanceof GameCommand.QuickSave
                    || command instanceof GameCommand.CancelSave) {
                saveStorage.invalidateSummaries();
            }
        } catch (RuntimeException failure) {
            workflowState.consumeClockOnlyProjectionReuse();
            cachedProjection = null;
            bumpVisualRevisionLocked();
            health = SessionHealth.SESSION_FAULTED;
            faultDetail = failure.getMessage() == null || failure.getMessage().isBlank()
                    ? failure.getClass().getSimpleName()
                    : failure.getMessage();
            workflowState.failPendingSaveOnFault(faultDetail);
            return new CommandOutcome(
                    CommandStatus.SESSION_FAULTED,
                    RejectionReason.SESSION_FAULTED,
                    faultDetail,
                    sessionId,
                    revision,
                    List.of(),
                    buildProjectionLocked(),
                    LocalisedText.NONE);
        }
        boolean clockOnlyReuse = workflowState.consumeClockOnlyProjectionReuse();
        cachedProjection = null;
        return switch (dispatched) {
            case CommandDispatchResult.Applied(String detail, List<String> changedIdentities) -> {
                if (loadCommand) {
                    health = SessionHealth.HEALTHY;
                    faultDetail = "";
                    sessionId = SessionId.generate();
                }
                revision++;
                SessionProjection projection = tryReuseClockOnlyProjectionLocked(prior, loadCommand, clockOnlyReuse);
                if (projection == null) {
                    bumpVisualRevisionLocked();
                    projection = buildProjectionLocked();
                }
                yield new CommandOutcome(
                        CommandStatus.APPLIED,
                        RejectionReason.NONE,
                        detail,
                        sessionId,
                        revision,
                        changedIdentities,
                        projection,
                        LocalisedText.NONE);
            }
            case CommandDispatchResult.Observed(String detail) ->
                new CommandOutcome(
                        CommandStatus.APPLIED,
                        RejectionReason.NONE,
                        detail,
                        sessionId,
                        revision,
                        List.of(),
                        buildProjectionLocked(),
                        LocalisedText.NONE);
            case CommandDispatchResult.Rejected(
                    RejectionReason reason,
                    String detail,
                    LocalisedText localisedDetail) -> {
                if (workflowState.activeScreen() != priorScreen
                        || !workflowState.lastRejection().equals(priorRejection)
                        || !workflowState.saveRequestStatus().equals(priorSaveStatus)) {
                    bumpVisualRevisionLocked();
                }
                yield rejectedLocked(reason, detail, localisedDetail);
            }
            case CommandDispatchResult.Terminal(String detail, List<String> changedIdentities) -> {
                revision++;
                bumpVisualRevisionLocked();
                yield new CommandOutcome(
                        CommandStatus.TERMINAL,
                        RejectionReason.NONE,
                        detail,
                        sessionId,
                        revision,
                        changedIdentities,
                        buildProjectionLocked(),
                        LocalisedText.NONE);
            }
        };
    }

    private CommandOutcome rejectedLocked(RejectionReason reason, String detail) {
        return rejectedLocked(reason, detail, LocalisedText.NONE);
    }

    private CommandOutcome rejectedLocked(RejectionReason reason, String detail, LocalisedText localisedDetail) {
        return new CommandOutcome(
                CommandStatus.REJECTED,
                reason,
                detail,
                sessionId,
                revision,
                List.of(),
                buildProjectionLocked(),
                localisedDetail);
    }

    private SessionProjection tryReuseClockOnlyProjectionLocked(
            SessionProjection prior, boolean loadCommand, boolean clockOnlyReuse) {
        if (!clockOnlyReuse
                || loadCommand
                || prior == null
                || prior.health() != health
                || !prior.sessionId().equals(sessionId)
                || prior.activeScreen() != workflowState.activeScreen()
                || !prior.saveRequestStatus().equals(workflowState.saveRequestStatus())
                || !(prior.campaign() instanceof CampaignView.Active prevActive)
                || prevActive.owedHourPending() != workflowState.owedHourPending()) {
            return null;
        }
        var updatedActive = new CampaignView.Active(
                prevActive.campaignId(),
                prevActive.hero(),
                prevActive.date(),
                workflowState.campaignOpportunityCounter(),
                prevActive.resources(),
                prevActive.facilityCount(),
                prevActive.storyGrade(),
                prevActive.elapsedHours(),
                workflowState.campaignLastCommandElapsedHours(),
                prevActive.owedHourPending(),
                prevActive.knownBodies(),
                prevActive.localForces(),
                prevActive.pendingNotice(),
                prevActive.economy());
        cachedProjection = new SessionProjection(
                sessionId,
                revision,
                health,
                prior.activeScreen(),
                prior.campaignCreated(),
                prior.mediaState(),
                prior.improvementSelections(),
                updatedActive,
                prior.saveRequestStatus(),
                prior.legalNextCommands());
        return cachedProjection;
    }

    private SessionProjection buildProjectionLocked() {
        sessionLock.requireHeld();
        if (cachedProjection == null) {
            cachedProjection = assembler.assemble(sessionId, revision, health, workflowState);
        }
        return cachedProjection;
    }
}
