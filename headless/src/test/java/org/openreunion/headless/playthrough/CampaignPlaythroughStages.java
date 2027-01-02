package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.headless.HeadlessCommandRunner;
import org.openreunion.headless.playthrough.PlaythroughScenarioContext.MediaBinding;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.ParsedJsonObject;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.model.HeroId;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.KnownBodyView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

/**
 * Composable, invariant-asserting headless campaign stage helpers supporting natural New Game replay and in-run
 * ephemeral Save/Load differential verification.
 */
final class CampaignPlaythroughStages {
    private CampaignPlaythroughStages() {}

    /** Policy controlling how {@link #advanceHoursUntil} handles blocking notices. */
    @FunctionalInterface
    interface NoticePolicy {
        /** Decision taken when a non-empty {@link PendingNoticeView} pauses time progression. */
        enum Decision {
            ACKNOWLEDGE,
            STOP_AT_NOTICE
        }

        Decision decide(PendingNoticeView notice, CampaignView.Active active);

        /** Returns the custom planet name used when acknowledging a {@link PendingNoticeView.DiscoveryPrompt}. */
        default String discoveryName() {
            return "Alpha";
        }
    }

    /** Submits {@code command} against {@code session} and asserts {@link CommandStatus#APPLIED}. */
    static CommandOutcome apply(PlaySession session, GameCommand command) {
        CommandOutcome outcome = submitRaw(session, command);
        assertThat(outcome.status())
                .as("command=%s reason=%s detail=%s", command, outcome.reason(), outcome.detail())
                .isEqualTo(CommandStatus.APPLIED);
        return outcome;
    }

    /** Submits {@code command} against {@code session} without asserting status. */
    static CommandOutcome submitRaw(PlaySession session, GameCommand command) {
        SessionProjection current = session.gateway().readProjection();
        return session.gateway()
                .submit(CommandEnvelope.atRevision(
                        current.sessionId(), current.revision(), CommandSource.HEADLESS, command));
    }

    /** Reads the active campaign projection, failing if the campaign has not started. */
    static CampaignView.Active activeCampaign(PlaySession session) {
        SessionProjection projection = session.gateway().readProjection();
        assertThat(projection.campaign()).isInstanceOf(CampaignView.Active.class);
        return (CampaignView.Active) projection.campaign();
    }

    /** Executes New Game setup through hero confirmation (3 commands) and verifies Command Room landing invariants. */
    static CampaignView.Active startNewCampaign(PlaySession session, HeroId hero) {
        apply(session, new GameCommand.OpenNewGameSetup());
        apply(session, new GameCommand.AdvanceFromNewGameSetup());
        CommandOutcome started = apply(session, new GameCommand.SelectHero(hero));
        assertThat(started.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(started.projection().campaignCreated()).isTrue();
        CampaignView.Active active = activeCampaign(session);
        assertThat(active.hero()).isEqualTo(hero);
        assertThat(active.resources().credits()).isEqualTo(120_000L);
        return active;
    }

    /**
     * Opens Commanders, hires {@code candidateId}, asserts the appointment, returns, and reports submitted commands.
     */
    static int hireCandidate(PlaySession session, String candidateId) {
        apply(session, new GameCommand.OpenPersonnel());
        apply(session, new GameCommand.HireCandidate(candidateId));
        CampaignView.Active active = activeCampaign(session);
        assertThat(active.economy().personnel().appointments().values()).contains(candidateId);
        apply(session, new GameCommand.ReturnToCommandRoom());
        return 3;
    }

    /** Selects {@code inventionId} in Research-Design, verifies selection, returns, and reports submitted commands. */
    static int startResearch(PlaySession session, String inventionId) {
        int count = 0;
        apply(session, new GameCommand.OpenResearch());
        count++;
        ResearchProjectView before = findResearch(activeCampaign(session), inventionId);
        if (!inventionId.equals(activeCampaign(session).economy().research().activeInventionId())) {
            apply(session, new GameCommand.ToggleResearch(inventionId));
            count++;
        }
        ResearchProjectView after = findResearch(activeCampaign(session), inventionId);
        assertThat(after.inventionId()).isEqualTo(before.inventionId());
        assertThat(activeCampaign(session).economy().research().activeInventionId())
                .isEqualTo(inventionId);
        apply(session, new GameCommand.ReturnToCommandRoom());
        return count + 1;
    }

    /**
     * Advances hours one at a time until {@code stopPredicate} holds, returning the total command steps executed.
     *
     * <p>Each notice encountered is delegated to {@code noticePolicy} and optionally recorded in {@code seenNotices}.
     */
    static int advanceHoursUntil(
            PlaySession session,
            int maxHours,
            Predicate<CampaignView.Active> stopPredicate,
            NoticePolicy noticePolicy,
            List<PendingNoticeView> seenNotices) {
        int steps = 0;
        int hours = 0;
        int maxIterations = maxHours * 2 + 2_000;
        CampaignView.Active active = activeCampaign(session);
        for (int iter = 0; iter < maxIterations && hours < maxHours; iter++) {
            if (stopPredicate.test(active)) {
                return steps;
            }
            if (!(active.pendingNotice() instanceof PendingNoticeView.None)) {
                seenNotices.add(active.pendingNotice());
                if (noticePolicy.decide(active.pendingNotice(), active) == NoticePolicy.Decision.STOP_AT_NOTICE) {
                    return steps;
                }
                active = acknowledgeNotice(session, active.pendingNotice(), noticePolicy);
                steps++;
                continue;
            }
            hours++;
            int beforeElapsed = active.elapsedHours();
            active = (CampaignView.Active) apply(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED))
                    .projection()
                    .campaign();
            steps++;
            for (int opp = 0; opp < 120; opp++) {
                if (active.elapsedHours() > beforeElapsed
                        || !(active.pendingNotice() instanceof PendingNoticeView.None)
                        || stopPredicate.test(active)) {
                    break;
                }
                active = (CampaignView.Active) apply(session, new GameCommand.AdvanceOpportunity(Phase.WAITING))
                        .projection()
                        .campaign();
                steps++;
            }
        }
        CampaignView.Active finalActive = activeCampaign(session);
        assertThat(stopPredicate.test(finalActive))
                .as(
                        "Target condition unmet after %d hours (date=%s, notice=%s, credits=%d)",
                        maxHours,
                        finalActive.date(),
                        finalActive.pendingNotice(),
                        finalActive.resources().credits())
                .isTrue();
        return steps;
    }

    /**
     * Acknowledges any active {@link PendingNoticeView}, including two-stage {@link PendingNoticeView.DiscoveryPrompt}.
     */
    static CampaignView.Active acknowledgeNotice(
            PlaySession session, PendingNoticeView notice, NoticePolicy noticePolicy) {
        CommandOutcome outcome = switch (notice) {
            case PendingNoticeView.None() ->
                throw new IllegalStateException("Cannot acknowledge PendingNoticeView.None");
            case PendingNoticeView.DiscoveryPrompt prompt ->
                apply(
                        session,
                        new GameCommand.AcknowledgeDiscoveryNaming(prompt.noticeId(), noticePolicy.discoveryName()));
            case PendingNoticeView.IdeaReady n -> apply(session, new GameCommand.AcknowledgeNotice(n.noticeId()));
            case PendingNoticeView.CourseCompleted n -> apply(session, new GameCommand.AcknowledgeNotice(n.noticeId()));
            case PendingNoticeView.CivilNotice n -> apply(session, new GameCommand.AcknowledgeNotice(n.noticeId()));
            case PendingNoticeView.LocalJobReturned n ->
                apply(session, new GameCommand.AcknowledgeNotice(n.noticeId()));
            case PendingNoticeView.ResearchCompleted n ->
                apply(session, new GameCommand.AcknowledgeNotice(n.noticeId()));
            case PendingNoticeView.ResearchAdvisory n ->
                apply(session, new GameCommand.AcknowledgeNotice(n.noticeId()));
            case PendingNoticeView.MoonExploration n -> apply(session, new GameCommand.AcknowledgeNotice(n.noticeId()));
            case PendingNoticeView.ReconNotice n -> apply(session, new GameCommand.AcknowledgeNotice(n.noticeId()));
            case PendingNoticeView.SatelliteTheft n -> apply(session, new GameCommand.AcknowledgeNotice(n.noticeId()));
            case PendingNoticeView.FirstContact n -> apply(session, new GameCommand.AcknowledgeNotice(n.noticeId()));
            case PendingNoticeView.StoryMessageLine n ->
                apply(session, new GameCommand.AcknowledgeNotice(n.noticeId()));
            case PendingNoticeView.ColonyFounded n -> apply(session, new GameCommand.AcknowledgeNotice(n.noticeId()));
            case PendingNoticeView.CampaignAlert n -> apply(session, new GameCommand.AcknowledgeNotice(n.noticeId()));
        };
        return (CampaignView.Active) outcome.projection().campaign();
    }

    /**
     * Orders {@code delta} units of {@code recipeId} via Info-Buy quantity editor, returns, and reports command count.
     */
    static int orderManufacturing(PlaySession session, String recipeId, int delta) {
        apply(session, new GameCommand.OpenInfoBuy());
        apply(session, new GameCommand.OpenManufacturingEditor(recipeId));
        apply(session, new GameCommand.AdjustManufacturingQuantity(delta));
        apply(session, new GameCommand.ConfirmManufacturingOrder());
        apply(session, new GameCommand.ReturnToCommandRoom());
        return 5;
    }

    /** Deploys one stock satellite onto {@code bodyId} from Star Map, returns, and reports submitted commands. */
    static int deploySatellite(PlaySession session, String bodyId) {
        apply(session, new GameCommand.OpenStarMap());
        apply(session, new GameCommand.DeployStockSatellite(bodyId));
        apply(session, new GameCommand.ReturnToCommandRoom());
        return 3;
    }

    /**
     * Continuation comparison callback receiving uninterrupted {@code reference} and matched-entropy {@code restored}.
     */
    @FunctionalInterface
    interface DifferentialContinuation {
        void verify(PlaySession reference, PlaySession restored) throws Exception;
    }

    /** Fluent builder for in-run ephemeral Save/Load differential verification without null arguments. */
    static final class SaveCheckpoint {
        private final PlaySession source;
        private final SaveStorage sourceStorage;
        private final PlaythroughScenarioContext context;
        private final String label;
        private int slotIndex = 1;
        private ImprovementSelections improvements = ImprovementSelections.allOff();
        private MediaRecipe mediaRecipe = MediaManifestLoader.loadDefault();
        private Consumer<CampaignView.Active> boundaryCheck = _ -> {};
        private Optional<DifferentialContinuation> matchedContinuation = Optional.empty();
        private Optional<Consumer<PlaySession>> freshEntropyCheck = Optional.empty();
        private boolean inInteraction;

        private SaveCheckpoint(
                PlaySession source, SaveStorage sourceStorage, PlaythroughScenarioContext context, String label) {
            this.source = Objects.requireNonNull(source, "source");
            this.sourceStorage = Objects.requireNonNull(sourceStorage, "sourceStorage");
            this.context = Objects.requireNonNull(context, "context");
            this.label = Objects.requireNonNull(label, "label");
        }

        static SaveCheckpoint on(
                PlaySession source, SaveStorage sourceStorage, PlaythroughScenarioContext context, String label) {
            return new SaveCheckpoint(source, sourceStorage, context, label);
        }

        SaveCheckpoint slot(int slotIndex) {
            this.slotIndex = slotIndex;
            return this;
        }

        SaveCheckpoint improvements(ImprovementSelections improvements) {
            this.improvements = Objects.requireNonNull(improvements, "improvements");
            return this;
        }

        SaveCheckpoint mediaRecipe(MediaRecipe mediaRecipe) {
            this.mediaRecipe = Objects.requireNonNull(mediaRecipe, "mediaRecipe");
            return this;
        }

        /**
         * Captures the suspended interaction through the in-interaction Disk instead of returning to the Command Room.
         */
        SaveCheckpoint inInteraction() {
            this.inInteraction = true;
            return this;
        }

        SaveCheckpoint boundary(Consumer<CampaignView.Active> boundaryCheck) {
            this.boundaryCheck = Objects.requireNonNull(boundaryCheck, "boundaryCheck");
            return this;
        }

        SaveCheckpoint matchedContinuation(DifferentialContinuation matchedContinuation) {
            this.matchedContinuation = Optional.of(Objects.requireNonNull(matchedContinuation, "matchedContinuation"));
            return this;
        }

        SaveCheckpoint freshEntropy(Consumer<PlaySession> freshEntropyCheck) {
            this.freshEntropyCheck = Optional.of(Objects.requireNonNull(freshEntropyCheck, "freshEntropyCheck"));
            return this;
        }

        void verify() {
            if (!inInteraction) {
                while (source.gateway().readProjection().activeScreen() != NavigationScreen.COMMAND_ROOM) {
                    apply(source, new GameCommand.ReturnToCommandRoom());
                }
            }
            NavigationScreen checkpointScreen =
                    source.gateway().readProjection().activeScreen();
            CampaignView.Active atCheckpoint = activeCampaign(source);
            boundaryCheck.accept(atCheckpoint);

            if (inInteraction) {
                apply(source, new GameCommand.OpenCampaignDisk());
            }
            CommandOutcome saveOut = apply(source, new GameCommand.RequestSave(slotIndex, "ckpt-" + label));
            assertThat(saveOut.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Written.class);
            if (inInteraction) {
                assertThat(source.gateway().readProjection().activeScreen()).isEqualTo(checkpointScreen);
                assertThat(activeCampaign(source))
                        .usingRecursiveComparison()
                        .ignoringFields(
                                "lastCommandElapsedHours",
                                "economy.research.commandRoomHologramCue",
                                "economy.research.commandRoomHologramVecOrdinal")
                        .isEqualTo(atCheckpoint);
            }

            var manualSlot = new SaveSlot.ManualSlot(slotIndex);
            assertThat(sourceStorage.read(manualSlot, context.catalogue()))
                    .isInstanceOfSatisfying(SaveStorage.LoadResult.Loaded.class, loaded -> {
                        assertThat(loaded.kind()).isEqualTo(SaveKind.MANUAL);
                        assertThat(loaded.snapshot().heroId())
                                .isEqualTo(atCheckpoint.hero().stableId());
                        assertThat(loaded.sha256()).isNotBlank();
                    });

            long matchedSeed = source.campaignDiagnostics().orElseThrow().randomState();
            long divergentSeed = matchedSeed == 1L ? 2L : 1L;

            PlaySession matchedSession =
                    createSessionForLoad(context, improvements, mediaRecipe, sourceStorage, matchedSeed);
            apply(matchedSession, new GameCommand.OpenEntryDisk());
            apply(matchedSession, new GameCommand.LoadSave(manualSlot));
            assertThat(matchedSession.gateway().readProjection().activeScreen()).isEqualTo(checkpointScreen);
            assertThat(matchedSession.campaignDiagnostics().orElseThrow().randomState())
                    .as("matched reload preserves its initial RNG state")
                    .isEqualTo(matchedSeed);
            CampaignView.Active restoredMatched = activeCampaign(matchedSession);
            assertThat(restoredMatched)
                    .usingRecursiveComparison()
                    .ignoringFields(
                            "lastCommandElapsedHours",
                            "economy.research.commandRoomHologramCue",
                            "economy.research.commandRoomHologramVecOrdinal")
                    .isEqualTo(atCheckpoint);
            boundaryCheck.accept(restoredMatched);

            matchedContinuation.ifPresent(check -> {
                try {
                    check.verify(source, matchedSession);
                } catch (RuntimeException | Error ex) {
                    throw ex;
                } catch (Exception ex) {
                    throw new IllegalStateException("Matched continuation check failed for " + label, ex);
                }
            });

            freshEntropyCheck.ifPresent(check -> {
                PlaySession divergentSession =
                        createSessionForLoad(context, improvements, mediaRecipe, sourceStorage, divergentSeed);
                apply(divergentSession, new GameCommand.OpenEntryDisk());
                apply(divergentSession, new GameCommand.LoadSave(manualSlot));
                assertThat(divergentSession.gateway().readProjection().activeScreen())
                        .isEqualTo(checkpointScreen);
                assertThat(divergentSession.campaignDiagnostics().orElseThrow().randomState())
                        .as("fresh reload preserves its initial RNG state")
                        .isEqualTo(divergentSeed);
                check.accept(divergentSession);
            });
        }
    }

    /** Executes one or more JSONL commands via {@link HeadlessCommandRunner#run} and returns parsed responses. */
    static List<ParsedJsonObject> runJsonl(PlaySession session, String jsonLines) throws IOException {
        var out = new StringWriter();
        int exit = HeadlessCommandRunner.run(
                new BufferedReader(new StringReader(jsonLines)), new PrintWriter(out), session);
        assertThat(exit).isZero();
        var parsed = new ArrayList<ParsedJsonObject>();
        for (String line : out.toString().split("\\R")) {
            if (!line.isBlank()) {
                parsed.add(StrictJson.parseObject(line, JsonBudget.COMMAND_RESPONSE, NullPolicy.FORBID_ALL));
            }
        }
        return parsed;
    }

    /** Finds a research project view by {@code inventionId}. */
    static ResearchProjectView findResearch(CampaignView.Active active, String inventionId) {
        return active.economy().research().projects().stream()
                .filter(p -> Objects.equals(inventionId, p.inventionId()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing research project: " + inventionId));
    }

    /** Finds a known body view by {@code bodyId}. */
    static KnownBodyView findKnownBody(CampaignView.Active active, String bodyId) {
        return active.knownBodies().stream()
                .filter(b -> Objects.equals(bodyId, b.bodyId()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing known body: " + bodyId));
    }

    /** Starting six-ore inventory counts for custom stocked-colony campaign fixtures. */
    record StartingHomeOres(int detoxin, int energon, int kremir, int lepitium, int raenium, int texon) {}

    /**
     * Loads the standard {@link NewGameSeed} with configured starting home ore amounts and optional credit override.
     */
    static NewGameSeed loadSeedWithStockedHome(DefinitionCatalogue catalogue, long credits, StartingHomeOres homeOres)
            throws IOException {
        Objects.requireNonNull(homeOres, "homeOres");
        String raw;
        try (InputStream in = NewGameSeedLoader.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            assertThat(in).isNotNull();
            raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        String zeroOres = """
                "homeOres": {
                        "detoxin": 0,
                        "energon": 0,
                        "kremir": 0,
                        "lepitium": 0,
                        "raenium": 0,
                        "texon": 0""";
        String customOres = """
                "homeOres": {
                        "detoxin": %d,
                        "energon": %d,
                        "kremir": %d,
                        "lepitium": %d,
                        "raenium": %d,
                        "texon": %d""".formatted(
                        homeOres.detoxin(),
                        homeOres.energon(),
                        homeOres.kremir(),
                        homeOres.lepitium(),
                        homeOres.raenium(),
                        homeOres.texon());
        assertThat(raw).contains(zeroOres).contains("\"credits\": 120000");
        String patched =
                raw.replace("\"credits\": 120000", "\"credits\": " + credits).replace(zeroOres, customOres);
        return NewGameSeedLoader.decode(patched.getBytes(StandardCharsets.UTF_8), catalogue);
    }

    /** Recomputes and updates the {@code sha256} integrity envelope field after an ephemeral save mutation. */
    static String recomputeSaveEnvelopeSha256(String saveJson) {
        ParsedJsonObject envelope =
                StrictJson.parseObject(saveJson, JsonBudget.NATIVE_SAVE, NullPolicy.ALLOW_FIELD_NULLS);
        String oldSha = envelope.requireString("sha256");
        String recomputed = envelope.canonicalSha256Excluding("sha256");
        return saveJson.replace("\"sha256\":\"" + oldSha + "\"", "\"sha256\":\"" + recomputed + "\"");
    }

    private static PlaySession createSessionForLoad(
            PlaythroughScenarioContext context,
            ImprovementSelections improvements,
            MediaRecipe mediaRecipe,
            SaveStorage storage,
            long loadEntropySeed) {
        return switch (context.mediaBinding()) {
            case MediaBinding.Synthetic() -> context.createSyntheticLoadSession(999L, storage, () -> loadEntropySeed);
            case MediaBinding.AdmittedDirectory(Path _, PlaythroughMediaMode _) ->
                context.createMediaSession(improvements, mediaRecipe, 999L, storage, () -> loadEntropySeed);
            case MediaBinding.ProceduralSynthetic(Path _, MediaRecipe boundRecipe, String _) ->
                context.createMediaSession(improvements, boundRecipe, 999L, storage, () -> loadEntropySeed);
            case MediaBinding.DualDirectories(Path floppyRoot, Path _) ->
                context.createMediaSessionForRoot(
                        floppyRoot, improvements, mediaRecipe, 999L, storage, () -> loadEntropySeed);
        };
    }
}
