package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.headless.AntaresAndLeagueLandmark;
import org.openreunion.headless.AntaresAndLeaguePolicy;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.headless.MorgrulConquestLandmark;
import org.openreunion.headless.MorgrulConquestPolicy;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.NoticePolicy.Decision;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.SaveCheckpoint;
import org.openreunion.headless.playthrough.PlaythroughScenarioContext.MediaBinding;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.HeroId;
import org.openreunion.model.LocalActor;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SpaceLocalFlag;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.ActiveInteractionView.AlienTalk;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.DiplomacyView.ContactedFactionView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.testing.bundled.InMemorySaveStorage;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

/**
 * Tier 0 headless continuous playthroughs continuing the Hero One campaign from settled Morgrul conquest through
 * voluntary Antares colonisation and Observatory warning, Talk {@code 9} Eran rescue, Antares supernova and
 * invalidation, Orionis/Lyrae League contact and strikes, Space Local Bartender tip, Eran Menu {@code 2} deal, and
 * native Save/Load differentials across synthetic and dual-edition runs, alongside determinism and budget controls.
 */
class AntaresAndLeaguePlaythroughTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final MediaRecipe RECIPE = MediaManifestLoader.loadDefault();
    private static final long CAMPAIGN_SEED = 808L;
    private static final Object CHECKPOINT_LOCK = new Object();
    private static volatile SharedCheckpoints sharedCheckpoints;

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Continuing Hero One campaign explores Antares, builds powered Observatory, rescues Erans via Talk 9, survives Antares annihilation, settles League Bartender tip and Eran Undorling deal with Reload Differentials across synthetic and dual-edition runs")
    void naturalAntaresAndLeaguePlaythroughWithReloadDifferentials() {
        var scenarios = new ArrayList<PlaythroughScenario>();
        scenarios.add(naturalScenario(PlaythroughMediaMode.SYNTHETIC));
        if (MediaEditionSupport.isAvailable(PlaythroughMediaMode.FLOPPY)) {
            scenarios.add(naturalScenario(PlaythroughMediaMode.FLOPPY));
        }
        if (MediaEditionSupport.isAvailable(PlaythroughMediaMode.ENGLISH_CD)) {
            scenarios.add(naturalScenario(PlaythroughMediaMode.ENGLISH_CD));
        }
        var report = PlaythroughSuiteRunner.run(
                scenarios,
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                tempDir.resolve("antares-and-league"),
                MediaEditionSupport.mediaRoots());

        assertThat(report.allPassed()).as(report.toMarkdownSummary()).isTrue();
        assertThat(report.results()).hasSize(scenarios.size());
    }

    @Test
    @DisplayName(
            "AntaresAndLeaguePolicy emits identical command sequences from settled MORGRUL_CONQUERED checkpoint under distinct privileged RNG seeds and reports unmet landmarks on a 40-step budget")
    void postMorgrulPolicyDeterminismAndStepBudgetExhaustion() {
        var seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        var contextA = new PlaythroughScenarioContext(
                CATALOGUE, seed, tempDir.resolve("det-a"), tempDir.resolve("saves-a"), new MediaBinding.Synthetic());
        var contextB = new PlaythroughScenarioContext(
                CATALOGUE, seed, tempDir.resolve("det-b"), tempDir.resolve("saves-b"), new MediaBinding.Synthetic());
        var contextTight = new PlaythroughScenarioContext(
                CATALOGUE,
                seed,
                tempDir.resolve("det-tight"),
                tempDir.resolve("saves-tight"),
                new MediaBinding.Synthetic());

        InMemorySaveStorage checkpoints = ensureSharedCheckpoints();
        var storageA = copySharedSaves(checkpoints);
        var storageB = copySharedSaves(checkpoints);
        var storageTight = copySharedSaves(checkpoints);

        PlaySession sessionA = contextA.createSyntheticLoadSession(101L, storageA, () -> 101L);
        PlaySession sessionB = contextB.createSyntheticLoadSession(909L, storageB, () -> 909L);
        loadSlot(sessionA, 1);
        loadSlot(sessionB, 1);

        var policyA = new AntaresAndLeaguePolicy();
        var policyB = new AntaresAndLeaguePolicy();
        RunResult runA = policyA.advanceUntil(
                sessionA,
                AntaresAndLeagueLandmark.ANTARES_EXPLORED_AND_WARNED,
                proj -> proj.campaign() instanceof CampaignView.Active a
                        && a.economy().starMap().systemKnowledge().getOrDefault("antares", SystemKnowledge.HIDDEN)
                                == SystemKnowledge.EXPLORED,
                15_000);
        RunResult runB = policyB.advanceUntil(
                sessionB,
                AntaresAndLeagueLandmark.ANTARES_EXPLORED_AND_WARNED,
                proj -> proj.campaign() instanceof CampaignView.Active a
                        && a.economy().starMap().systemKnowledge().getOrDefault("antares", SystemKnowledge.HIDDEN)
                                == SystemKnowledge.EXPLORED,
                15_000);

        assertThat(runA.stopped()).as(runA.detail()).isTrue();
        assertThat(runB.stopped()).as(runB.detail()).isTrue();
        assertThat(runA.commands()).isNotEmpty();
        assertThat(runA.commands()).isEqualTo(runB.commands());

        PlaySession tightSession = contextTight.createSyntheticLoadSession(303L, storageTight, () -> 303L);
        loadSlot(tightSession, 1);
        RunResult exhausted =
                new AntaresAndLeaguePolicy().advanceTo(tightSession, AntaresAndLeagueLandmark.ANTARES_DESTROYED, 40);
        assertThat(exhausted.stopped()).isFalse();
        assertThat(exhausted.detail()).contains("Step budget exhausted");
    }

    @Test
    @DisplayName(
            "Bounded control: declined Talk 9 choice (q4) preserves Eran unavailability and emits no rescue line across Antares destruction")
    void talk9DeclineBoundedControl() {
        var context = new PlaythroughScenarioContext(
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                tempDir.resolve("ctrl-decline"),
                tempDir.resolve("ctrl-saves"),
                new MediaBinding.Synthetic());
        var storage = copySharedSaves(ensureSharedCheckpoints());
        PlaySession session = context.createSyntheticLoadSession(CAMPAIGN_SEED, storage, () -> CAMPAIGN_SEED);
        loadSlot(session, 3);

        // Dispatch carrier to antares.p2 and decline Talk 9 rescue via q4 instead of q3.
        String carrierId = CampaignPlaythroughStages.activeCampaign(session).economy().fleets().playerFleets().stream()
                .filter(f -> f.kind() == FleetKind.CARRIER)
                .findFirst()
                .orElseThrow()
                .id();
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenFleetControl());
        CampaignPlaythroughStages.apply(session, new GameCommand.SelectFleetListMode(FleetListMode.MOBILE));
        CampaignPlaythroughStages.apply(session, new GameCommand.SelectFleetGroup(carrierId));
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenDestinationPicker());
        CampaignPlaythroughStages.apply(session, new GameCommand.OrderFleetMove(carrierId, "antares.p2"));
        CampaignPlaythroughStages.apply(session, new GameCommand.ReturnToCommandRoom());

        boolean saw45 = false;
        boolean declined = false;
        for (int h = 0; h < 1200; h++) {
            CampaignView.Active cur = CampaignPlaythroughStages.activeCampaign(session);
            if (cur.economy().starMap().antaresDestroyed()
                    && session.projection().activeScreen() == NavigationScreen.COMMAND_ROOM
                    && cur.pendingNotice() instanceof PendingNoticeView.None) {
                break;
            }
            if (!(cur.pendingNotice() instanceof PendingNoticeView.None)) {
                PendingNoticeView notice = cur.pendingNotice();
                if (notice instanceof PendingNoticeView.StoryMessageLine sm && sm.lineNumber() == 45) {
                    saw45 = true;
                }
                CampaignPlaythroughStages.acknowledgeNotice(session, notice, (_, _) -> Decision.ACKNOWLEDGE);
                continue;
            }
            if (session.projection().activeScreen() == NavigationScreen.ALIEN_SCENE) {
                CampaignPlaythroughStages.apply(session, new GameCommand.DismissAlienScene());
                continue;
            }
            if (session.projection().activeScreen() == NavigationScreen.ALIEN_TALK
                    && cur.economy().diplomacy().interaction() instanceof AlienTalk talk) {
                if (talk.locked()) {
                    CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeAlienTalkReply());
                } else {
                    int q = talk9DeclineQuestion(talk.menuNumber());
                    if (q == 4) {
                        declined = true;
                    }
                    CampaignPlaythroughStages.apply(session, new GameCommand.AnswerAlienTalk(q));
                }
                continue;
            }
            CampaignPlaythroughStages.apply(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            for (int tick = 0; tick < 80; tick++) {
                CampaignView.Active inner = CampaignPlaythroughStages.activeCampaign(session);
                if (!(inner.pendingNotice() instanceof PendingNoticeView.None)
                        || session.projection().activeScreen() == NavigationScreen.ALIEN_SCENE
                        || session.projection().activeScreen() == NavigationScreen.ALIEN_TALK) {
                    break;
                }
                CampaignPlaythroughStages.apply(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
                if (!CampaignPlaythroughStages.activeCampaign(session).owedHourPending()
                        && CampaignPlaythroughStages.activeCampaign(session).opportunityCounter() == 0) {
                    break;
                }
            }
        }

        CampaignView.Active post = CampaignPlaythroughStages.activeCampaign(session);
        assertThat(saw45).isTrue();
        assertThat(declined).isTrue();
        assertThat(post.economy().starMap().antaresDestroyed()).isTrue();
        assertThat(post.economy().spaceLocal().availability().get(LocalActor.ERAN))
                .isEqualTo(1);
        assertThat(post.economy().messages()).noneMatch(m -> "MESSAGE_LINE".equals(m.kind()) && m.messageLine() == 46);
    }

    private static int talk9DeclineQuestion(int menuNumber) {
        if (menuNumber == 1) {
            return 1;
        }
        if (menuNumber == 2) {
            return 2;
        }
        return 4;
    }

    private static boolean isTalk9Menu3Choice(SessionProjection projection) {
        return projection.activeScreen() == NavigationScreen.ALIEN_TALK
                && projection.campaign() instanceof CampaignView.Active active
                && active.economy().diplomacy().interaction() instanceof AlienTalk talk
                && talk.talkId() == 9
                && talk.menuNumber() == 3
                && !talk.locked()
                && talk.questions().equals(List.of(3, 4));
    }

    private static void advanceDeclinedTalk9ToDestruction(PlaySession session) {
        for (int step = 0; step < 1_200; step++) {
            CampaignView.Active cur = CampaignPlaythroughStages.activeCampaign(session);
            if (cur.economy().starMap().antaresDestroyed()
                    && session.projection().activeScreen() == NavigationScreen.COMMAND_ROOM
                    && cur.pendingNotice() instanceof PendingNoticeView.None) {
                return;
            }
            if (!(cur.pendingNotice() instanceof PendingNoticeView.None)) {
                CampaignPlaythroughStages.acknowledgeNotice(
                        session, cur.pendingNotice(), (_, _) -> Decision.ACKNOWLEDGE);
                continue;
            }
            if (session.projection().activeScreen() == NavigationScreen.ALIEN_SCENE) {
                CampaignPlaythroughStages.apply(session, new GameCommand.DismissAlienScene());
                continue;
            }
            if (session.projection().activeScreen() != NavigationScreen.COMMAND_ROOM) {
                CampaignPlaythroughStages.apply(session, new GameCommand.ReturnToCommandRoom());
                continue;
            }
            CampaignPlaythroughStages.apply(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            for (int opp = 0; opp < 100; opp++) {
                CampaignView.Active inner = CampaignPlaythroughStages.activeCampaign(session);
                if (inner.economy().starMap().antaresDestroyed()
                        || !(inner.pendingNotice() instanceof PendingNoticeView.None)
                        || session.projection().activeScreen() != NavigationScreen.COMMAND_ROOM) {
                    break;
                }
                CampaignPlaythroughStages.apply(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
                CampaignView.Active afterOpp = CampaignPlaythroughStages.activeCampaign(session);
                if (!afterOpp.owedHourPending() && afterOpp.opportunityCounter() == 0) {
                    break;
                }
            }
        }
    }

    @Test
    @DisplayName(
            "Bounded control: Antares warning countdown remains paused across 80 hours without a powered Antares Observatory and triggers no supernova")
    void antaresWarningPausedWithoutPoweredAntaresObservatoryBoundedControl() {
        var context = new PlaythroughScenarioContext(
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                tempDir.resolve("ctrl-no-obs"),
                tempDir.resolve("ctrl-no-obs-saves"),
                new MediaBinding.Synthetic());
        var storage = copySharedSaves(ensureSharedCheckpoints());
        PlaySession session = context.createSyntheticLoadSession(CAMPAIGN_SEED, storage, () -> CAMPAIGN_SEED);
        loadSlot(session, 2);
        CampaignView.Active afterExplore = CampaignPlaythroughStages.activeCampaign(session);
        assertThat(afterExplore.economy().starMap().systemKnowledge().getOrDefault("antares", SystemKnowledge.HIDDEN))
                .isEqualTo(SystemKnowledge.EXPLORED);
        assertThat(afterExplore.pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(afterExplore.economy().facilities())
                .noneMatch(f -> f.bodyId().startsWith("antares.") && "observatory".equals(f.typeId()));

        int startHours = afterExplore.elapsedHours();
        for (int h = 0; h < 120; h++) {
            CampaignView.Active cur = CampaignPlaythroughStages.activeCampaign(session);
            if (!(cur.pendingNotice() instanceof PendingNoticeView.None)) {
                CampaignPlaythroughStages.acknowledgeNotice(
                        session, cur.pendingNotice(), (_, _) -> Decision.ACKNOWLEDGE);
                continue;
            }
            if (session.projection().activeScreen() == NavigationScreen.ALIEN_SCENE) {
                CampaignPlaythroughStages.apply(session, new GameCommand.DismissAlienScene());
                continue;
            }
            if (cur.elapsedHours() >= startHours + 80
                    && session.projection().activeScreen() == NavigationScreen.COMMAND_ROOM) {
                break;
            }
            if (session.projection().activeScreen() != NavigationScreen.COMMAND_ROOM) {
                CampaignPlaythroughStages.apply(session, new GameCommand.ReturnToCommandRoom());
                continue;
            }
            CampaignPlaythroughStages.apply(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            for (int tick = 0; tick < 80; tick++) {
                CampaignView.Active inner = CampaignPlaythroughStages.activeCampaign(session);
                if (!(inner.pendingNotice() instanceof PendingNoticeView.None)
                        || session.projection().activeScreen() == NavigationScreen.ALIEN_SCENE) {
                    break;
                }
                CampaignPlaythroughStages.apply(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
                if (!CampaignPlaythroughStages.activeCampaign(session).owedHourPending()
                        && CampaignPlaythroughStages.activeCampaign(session).opportunityCounter() == 0) {
                    break;
                }
            }
        }

        CampaignView.Active post = CampaignPlaythroughStages.activeCampaign(session);
        assertThat(post.elapsedHours()).isGreaterThanOrEqualTo(startHours + 80);
        assertThat(post.economy().starMap().antaresDestroyed()).isFalse();
        assertThat(post.economy().messages())
                .noneMatch(m -> "MESSAGE_LINE".equals(m.kind()) && (m.messageLine() == 25 || m.messageLine() == 27));
        assertThat(post.economy().bodies()).anyMatch(b -> b.bodyId().startsWith("antares."));
    }

    private static InMemorySaveStorage ensureSharedCheckpoints() {
        SharedCheckpoints existing = sharedCheckpoints;
        if (existing != null) {
            return unwrapSharedCheckpoints(existing);
        }
        synchronized (CHECKPOINT_LOCK) {
            if (sharedCheckpoints != null) {
                return unwrapSharedCheckpoints(sharedCheckpoints);
            }
            try {
                var storage = new InMemorySaveStorage();
                var improvements = ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true);
                PlaySession session = PlaySession.forSyntheticTesting(
                        CATALOGUE, NewGameSeedLoader.loadStandard(CATALOGUE), improvements, CAMPAIGN_SEED, storage);
                CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);

                RunResult conquered = new MorgrulConquestPolicy()
                        .advanceTo(session, MorgrulConquestLandmark.MORGRUL_CONQUERED, 260_000);
                assertThat(conquered.stopped()).as(conquered.detail()).isTrue();
                saveSlot(session, 1, "morgrul-conquered");

                var policy = new AntaresAndLeaguePolicy();
                RunResult explored = policy.advanceUntil(
                        session,
                        AntaresAndLeagueLandmark.ANTARES_EXPLORED_AND_WARNED,
                        proj -> proj.campaign() instanceof CampaignView.Active a
                                && a.economy()
                                                .starMap()
                                                .systemKnowledge()
                                                .getOrDefault("antares", SystemKnowledge.HIDDEN)
                                        == SystemKnowledge.EXPLORED
                                && a.pendingNotice() instanceof PendingNoticeView.None,
                        60_000);
                assertThat(explored.stopped()).as(explored.detail()).isTrue();
                if (session.projection().activeScreen() != NavigationScreen.COMMAND_ROOM) {
                    CampaignPlaythroughStages.apply(session, new GameCommand.ReturnToCommandRoom());
                }
                assertThat(CampaignPlaythroughStages.activeCampaign(session)
                                .economy()
                                .facilities())
                        .noneMatch(f -> f.bodyId().startsWith("antares.") && "observatory".equals(f.typeId()));
                saveSlot(session, 2, "antares-explored-no-obs");

                RunResult warned =
                        policy.advanceTo(session, AntaresAndLeagueLandmark.ANTARES_EXPLORED_AND_WARNED, 100_000);
                assertThat(warned.stopped()).as(warned.detail()).isTrue();
                saveSlot(session, 3, "antares-explored-and-warned");

                sharedCheckpoints = new SharedCheckpoints.Ready(storage);
                return storage;
            } catch (RuntimeException | Error failure) {
                sharedCheckpoints = new SharedCheckpoints.Failed(failure);
                throw failure;
            }
        }
    }

    private static InMemorySaveStorage unwrapSharedCheckpoints(SharedCheckpoints state) {
        return switch (state) {
            case SharedCheckpoints.Ready(InMemorySaveStorage saves) -> saves;
            case SharedCheckpoints.Failed(Throwable cause) ->
                throw new AssertionError("Shared checkpoint setup failed earlier", cause);
        };
    }

    private sealed interface SharedCheckpoints permits SharedCheckpoints.Ready, SharedCheckpoints.Failed {
        record Ready(InMemorySaveStorage saves) implements SharedCheckpoints {}

        record Failed(Throwable cause) implements SharedCheckpoints {}
    }

    private static InMemorySaveStorage copySharedSaves(InMemorySaveStorage source) {
        var target = new InMemorySaveStorage();
        for (int slotIndex = 1; slotIndex <= 3; slotIndex++) {
            var slot = new SaveSlot.ManualSlot(slotIndex);
            source.rawBytes(slot).ifPresent(bytes -> target.putRawBytes(slot, bytes));
        }
        return target;
    }

    private static void saveSlot(PlaySession session, int slot, String requestId) {
        CommandOutcome req = CampaignPlaythroughStages.apply(session, new GameCommand.RequestSave(slot, requestId));
        while (req.projection().saveRequestStatus() instanceof SaveRequestStatus.Deferred) {
            req = CampaignPlaythroughStages.apply(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        }
        assertThat(req.projection().saveRequestStatus())
                .as("Shared checkpoint save slot %d (%s) must commit", slot, requestId)
                .isInstanceOf(SaveRequestStatus.Written.class);
    }

    private static void loadSlot(PlaySession session, int slot) {
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenEntryDisk());
        CampaignPlaythroughStages.apply(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(slot)));
    }

    private static PlaythroughScenario naturalScenario(PlaythroughMediaMode mode) {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "antares-and-league-" + mode.name().toLowerCase(Locale.ROOT);
            }

            @Override
            public String description() {
                return "Natural Antares exploration, Observatory warning, Talk 9 Eran rescue, Antares supernova, "
                        + "League contact/strikes, Bartender tip, and Eran Menu 2 settlement ("
                        + mode
                        + ")";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return mode;
            }

            @Override
            public long seed() {
                return CAMPAIGN_SEED;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws Exception {
                Objects.requireNonNull(context, "context");
                int commands = runNaturalJourney(context);
                return PlaythroughScenarioResult.verifiedVictory(
                        this,
                        commands,
                        3,
                        mode
                                + " campaign ("
                                + commands
                                + " cmds) completed Antares annihilation and League settlement");
            }

            private static int runNaturalJourney(PlaythroughScenarioContext context) throws Exception {
                ImprovementSelections improvements = ImprovementSelections.allOff()
                        .with(Improvement.AUTOSAVE, true)
                        .with(Improvement.TRADE_ROUTES, true);
                var saveStorage = new InMemorySaveStorage();
                PlaySession session = createSession(context, improvements, CAMPAIGN_SEED, saveStorage, CAMPAIGN_SEED);
                CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);

                var policy = new AntaresAndLeaguePolicy();
                int commands = 0;

                RunResult explored = policy.advanceUntil(
                        session,
                        AntaresAndLeagueLandmark.ANTARES_EXPLORED_AND_WARNED,
                        proj -> proj.campaign() instanceof CampaignView.Active a
                                && a.economy()
                                                .starMap()
                                                .systemKnowledge()
                                                .getOrDefault("antares", SystemKnowledge.HIDDEN)
                                        == SystemKnowledge.EXPLORED
                                && a.pendingNotice() instanceof PendingNoticeView.None,
                        300_000);
                assertThat(explored.stopped()).as(explored.detail()).isTrue();
                commands += explored.commands().size();

                int[] preWarningCommands = new int[1];
                SaveCheckpoint.on(session, saveStorage, context, "pre-warning-antares-explored")
                        .slot(3)
                        .improvements(improvements)
                        .mediaRecipe(RECIPE)
                        .boundary(active -> {
                            assertThat(active.economy()
                                            .starMap()
                                            .systemKnowledge()
                                            .getOrDefault("antares", SystemKnowledge.HIDDEN))
                                    .isEqualTo(SystemKnowledge.EXPLORED);
                            assertThat(active.economy().starMap().antaresDestroyed())
                                    .isFalse();
                            assertThat(active.economy().facilities())
                                    .noneMatch(
                                            f -> f.bodyId().startsWith("antares.") && "observatory".equals(f.typeId()));
                        })
                        .matchedContinuation((live, matched) -> {
                            AntaresAndLeaguePolicy matchedPolicy = policy.copy();
                            RunResult liveWarn = policy.advanceTo(
                                    live, AntaresAndLeagueLandmark.ANTARES_EXPLORED_AND_WARNED, 300_000);
                            RunResult matchedWarn = matchedPolicy.advanceTo(
                                    matched, AntaresAndLeagueLandmark.ANTARES_EXPLORED_AND_WARNED, 300_000);
                            assertThat(liveWarn.stopped()).as(liveWarn.detail()).isTrue();
                            assertThat(matchedWarn.stopped())
                                    .as(matchedWarn.detail())
                                    .isTrue();
                            assertThat(CampaignPlaythroughStages.activeCampaign(matched)
                                            .elapsedHours())
                                    .isEqualTo(CampaignPlaythroughStages.activeCampaign(live)
                                            .elapsedHours());
                            assertThat(CampaignPlaythroughStages.activeCampaign(matched)
                                            .economy()
                                            .facilities())
                                    .isEqualTo(CampaignPlaythroughStages.activeCampaign(live)
                                            .economy()
                                            .facilities());
                            preWarningCommands[0] += liveWarn.commands().size();
                        })
                        .verify();
                commands += preWarningCommands[0];

                RunResult warned =
                        policy.advanceTo(session, AntaresAndLeagueLandmark.ANTARES_EXPLORED_AND_WARNED, 300_000);
                assertThat(warned.stopped()).as(warned.detail()).isTrue();
                commands += warned.commands().size();

                int[] talkReachCommands = new int[1];
                SaveCheckpoint.on(session, saveStorage, context, "post-warning-antares-observatory")
                        .slot(4)
                        .improvements(improvements)
                        .mediaRecipe(RECIPE)
                        .boundary(active -> {
                            assertThat(active.economy().starMap().antaresDestroyed())
                                    .isFalse();
                            assertThat(active.economy().facilities())
                                    .anyMatch(
                                            f -> f.bodyId().startsWith("antares.") && "observatory".equals(f.typeId()));
                            assertThat(active.economy().diplomacy().contactedFactions())
                                    .noneMatch(c -> "eran".equals(c.factionId()));
                            assertThat(active.economy()
                                            .spaceLocal()
                                            .availability()
                                            .get(LocalActor.ERAN))
                                    .isEqualTo(1);
                        })
                        .matchedContinuation((live, matched) -> {
                            AntaresAndLeaguePolicy matchedPolicy = policy.copy();
                            RunResult liveTalk = policy.advanceUntil(
                                    live,
                                    AntaresAndLeagueLandmark.ERAN_RESCUED,
                                    AntaresAndLeaguePlaythroughTest::isTalk9Menu3Choice,
                                    30_000);
                            RunResult matchedTalk = matchedPolicy.advanceUntil(
                                    matched,
                                    AntaresAndLeagueLandmark.ERAN_RESCUED,
                                    AntaresAndLeaguePlaythroughTest::isTalk9Menu3Choice,
                                    30_000);
                            assertThat(liveTalk.stopped()).as(liveTalk.detail()).isTrue();
                            assertThat(matchedTalk.stopped())
                                    .as(matchedTalk.detail())
                                    .isTrue();
                            assertThat(isTalk9Menu3Choice(live.gateway().readProjection()))
                                    .as("Expected live branch paused at Talk 9 Menu 3 choice ([3, 4])")
                                    .isTrue();
                            assertThat(isTalk9Menu3Choice(matched.gateway().readProjection()))
                                    .as("Expected matched reload paused at Talk 9 Menu 3 choice ([3, 4])")
                                    .isTrue();
                            assertThat(CampaignPlaythroughStages.activeCampaign(matched)
                                            .elapsedHours())
                                    .isEqualTo(CampaignPlaythroughStages.activeCampaign(live)
                                            .elapsedHours());
                            assertThat(CampaignPlaythroughStages.activeCampaign(matched)
                                            .economy()
                                            .diplomacy()
                                            .interaction())
                                    .isEqualTo(CampaignPlaythroughStages.activeCampaign(live)
                                            .economy()
                                            .diplomacy()
                                            .interaction());
                            talkReachCommands[0] += liveTalk.commands().size();
                        })
                        .verify();
                commands += talkReachCommands[0];

                SaveCheckpoint.on(session, saveStorage, context, "talk9-menu3")
                        .slot(5)
                        .inInteraction()
                        .improvements(improvements)
                        .mediaRecipe(RECIPE)
                        .boundary(active -> {
                            assertThat(active.economy().diplomacy().interaction())
                                    .isEqualTo(new AlienTalk(9, 3, List.of(3, 4), false, 0, 0));
                            assertThat(active.economy().starMap().antaresDestroyed())
                                    .isFalse();
                            assertThat(active.economy().diplomacy().contactedFactions())
                                    .noneMatch(c -> "eran".equals(c.factionId()));
                            assertThat(active.economy()
                                            .spaceLocal()
                                            .availability()
                                            .get(LocalActor.ERAN))
                                    .isEqualTo(1);
                        })
                        .matchedContinuation((live, matched) -> {
                            CampaignPlaythroughStages.apply(live, new GameCommand.AnswerAlienTalk(3));
                            CampaignPlaythroughStages.apply(matched, new GameCommand.AnswerAlienTalk(3));
                            AlienTalk liveReply = (AlienTalk) CampaignPlaythroughStages.activeCampaign(live)
                                    .economy()
                                    .diplomacy()
                                    .interaction();
                            AlienTalk matchedReply = (AlienTalk) CampaignPlaythroughStages.activeCampaign(matched)
                                    .economy()
                                    .diplomacy()
                                    .interaction();
                            assertThat(matchedReply).isEqualTo(liveReply);
                            assertThat(liveReply.talkId()).isEqualTo(9);
                            assertThat(liveReply.menuNumber()).isEqualTo(3);
                            assertThat(liveReply.locked())
                                    .as("Expected Talk 9 q3 reply locked before acknowledgement")
                                    .isTrue();
                            assertThat(liveReply.replyLine()).isEqualTo(4);
                            CampaignPlaythroughStages.apply(live, new GameCommand.AcknowledgeAlienTalkReply());
                            CampaignPlaythroughStages.apply(matched, new GameCommand.AcknowledgeAlienTalkReply());
                            assertThat(live.gateway().readProjection().activeScreen())
                                    .isEqualTo(NavigationScreen.COMMAND_ROOM);
                            assertThat(matched.gateway().readProjection().activeScreen())
                                    .isEqualTo(NavigationScreen.COMMAND_ROOM);
                            for (PlaySession branch : List.of(live, matched)) {
                                CampaignView.Active activeBranch = CampaignPlaythroughStages.activeCampaign(branch);
                                assertThat(findContact(activeBranch, "eran").relation())
                                        .isEqualTo(FactionRelation.ALLIED);
                                assertThat(activeBranch
                                                .economy()
                                                .spaceLocal()
                                                .availability()
                                                .get(LocalActor.ERAN))
                                        .isEqualTo(2);
                                assertThat(activeBranch.pendingNotice())
                                        .isInstanceOfSatisfying(
                                                PendingNoticeView.StoryMessageLine.class,
                                                line -> assertThat(line.lineNumber())
                                                        .isEqualTo(46));
                                CampaignPlaythroughStages.acknowledgeNotice(
                                        branch, activeBranch.pendingNotice(), (_, _) -> Decision.ACKNOWLEDGE);
                                assertThat(CampaignPlaythroughStages.activeCampaign(branch)
                                                .pendingNotice())
                                        .isInstanceOf(PendingNoticeView.None.class);
                            }
                        })
                        .freshEntropy(divergent -> {
                            CampaignPlaythroughStages.apply(divergent, new GameCommand.AnswerAlienTalk(4));
                            AlienTalk declinedReply = (AlienTalk) CampaignPlaythroughStages.activeCampaign(divergent)
                                    .economy()
                                    .diplomacy()
                                    .interaction();
                            assertThat(declinedReply.talkId()).isEqualTo(9);
                            assertThat(declinedReply.locked())
                                    .as("Expected Talk 9 q4 reply locked before acknowledgement")
                                    .isTrue();
                            assertThat(declinedReply.replyLine()).isEqualTo(5);
                            CampaignPlaythroughStages.apply(divergent, new GameCommand.AcknowledgeAlienTalkReply());
                            CampaignView.Active afterDecline = CampaignPlaythroughStages.activeCampaign(divergent);
                            assertThat(afterDecline.pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
                            assertThat(afterDecline.economy().diplomacy().contactedFactions())
                                    .noneMatch(c -> "eran".equals(c.factionId()));
                            advanceDeclinedTalk9ToDestruction(divergent);
                            CampaignView.Active destroyed = CampaignPlaythroughStages.activeCampaign(divergent);
                            assertThat(destroyed.economy().starMap().antaresDestroyed())
                                    .as("Expected System 4 destroyed after advancing declined Talk 9 branch")
                                    .isTrue();
                            assertThat(destroyed
                                            .economy()
                                            .spaceLocal()
                                            .availability()
                                            .get(LocalActor.ERAN))
                                    .isEqualTo(1);
                            assertThat(destroyed.economy().messages())
                                    .noneMatch(m -> "MESSAGE_LINE".equals(m.kind()) && m.messageLine() == 46);
                        })
                        .verify();
                commands += 3;

                RunResult rescued = policy.advanceTo(session, AntaresAndLeagueLandmark.ERAN_RESCUED, 30_000);
                assertThat(rescued.stopped()).as(rescued.detail()).isTrue();
                commands += rescued.commands().size();

                SaveCheckpoint.on(session, saveStorage, context, "post-eran-rescue")
                        .slot(1)
                        .improvements(improvements)
                        .mediaRecipe(RECIPE)
                        .boundary(active -> {
                            assertThat(findContact(active, "eran").relation()).isEqualTo(FactionRelation.ALLIED);
                            assertThat(active.economy()
                                            .spaceLocal()
                                            .availability()
                                            .get(LocalActor.ERAN))
                                    .isEqualTo(2);
                        })
                        .matchedContinuation((live, matched) -> {
                            int targetHours = CampaignPlaythroughStages.activeCampaign(live)
                                            .elapsedHours()
                                    + 10;
                            advanceBoth(live, matched, targetHours);
                            assertThat(CampaignPlaythroughStages.activeCampaign(matched)
                                            .economy()
                                            .starMap()
                                            .antaresDestroyed())
                                    .isEqualTo(CampaignPlaythroughStages.activeCampaign(live)
                                            .economy()
                                            .starMap()
                                            .antaresDestroyed());
                        })
                        .freshEntropy(divergent -> {
                            int targetHours = CampaignPlaythroughStages.activeCampaign(divergent)
                                            .elapsedHours()
                                    + 4;
                            CampaignPlaythroughStages.advanceHoursUntil(
                                    divergent,
                                    32,
                                    a -> a.elapsedHours() >= targetHours
                                            && a.pendingNotice() instanceof PendingNoticeView.None,
                                    (_, _) -> Decision.ACKNOWLEDGE,
                                    new ArrayList<>());
                            assertThat(findContact(CampaignPlaythroughStages.activeCampaign(divergent), "eran")
                                            .relation())
                                    .isEqualTo(FactionRelation.ALLIED);
                        })
                        .verify();

                RunResult destroyed = policy.advanceTo(session, AntaresAndLeagueLandmark.ANTARES_DESTROYED, 40_000);
                assertThat(destroyed.stopped()).as(destroyed.detail()).isTrue();
                commands += destroyed.commands().size();

                SaveCheckpoint.on(session, saveStorage, context, "post-antares-supernova")
                        .slot(2)
                        .improvements(improvements)
                        .mediaRecipe(RECIPE)
                        .boundary(active -> {
                            assertThat(active.economy().starMap().antaresDestroyed())
                                    .isTrue();
                            ContactedFactionView eran = findContact(active, "eran");
                            assertThat(eran.alive()).isTrue();
                            assertThat(eran.relation()).isEqualTo(FactionRelation.ALLIED);
                            assertThat(active.economy().mainComputer().rows())
                                    .noneMatch(r -> r.bodyId().startsWith("antares."));
                        })
                        .matchedContinuation((live, matched) -> {
                            int targetHours = CampaignPlaythroughStages.activeCampaign(live)
                                            .elapsedHours()
                                    + 5;
                            advanceBoth(live, matched, targetHours);
                            assertThat(CampaignPlaythroughStages.activeCampaign(matched)
                                            .economy()
                                            .bodies())
                                    .isEqualTo(CampaignPlaythroughStages.activeCampaign(live)
                                            .economy()
                                            .bodies());
                        })
                        .freshEntropy(divergent -> {
                            assertThat(divergent
                                            .gateway()
                                            .submit(CommandEnvelope.of(
                                                    divergent.sessionId(),
                                                    CommandSource.HEADLESS,
                                                    new GameCommand.OpenStarMap()))
                                            .status())
                                    .isEqualTo(CommandStatus.APPLIED);
                            assertThat(divergent
                                            .gateway()
                                            .submit(CommandEnvelope.of(
                                                    divergent.sessionId(),
                                                    CommandSource.HEADLESS,
                                                    new GameCommand.SwitchStarMapSystem("antares")))
                                            .status())
                                    .isEqualTo(CommandStatus.APPLIED);
                            assertThat(divergent
                                            .gateway()
                                            .submit(CommandEnvelope.of(
                                                    divergent.sessionId(),
                                                    CommandSource.HEADLESS,
                                                    new GameCommand.SelectBody("antares.p2")))
                                            .status())
                                    .isEqualTo(CommandStatus.REJECTED);
                            assertThat(divergent
                                            .gateway()
                                            .submit(CommandEnvelope.of(
                                                    divergent.sessionId(),
                                                    CommandSource.HEADLESS,
                                                    new GameCommand.ReturnToCommandRoom()))
                                            .status())
                                    .isEqualTo(CommandStatus.APPLIED);
                        })
                        .verify();

                RunResult settled = policy.advanceTo(session, AntaresAndLeagueLandmark.ERAN_DEAL_SETTLED, 80_000);
                assertThat(settled.stopped()).as(settled.detail()).isTrue();
                commands += settled.commands().size();

                SaveCheckpoint.on(session, saveStorage, context, "post-eran-deal")
                        .slot(1)
                        .improvements(improvements)
                        .mediaRecipe(RECIPE)
                        .boundary(active -> {
                            assertThat(active.economy().spaceLocal().hasFlag(SpaceLocalFlag.BARTENDER_LEAGUE_TIP_PAID))
                                    .isTrue();
                            assertThat(active.economy()
                                            .spaceLocal()
                                            .hasFlag(SpaceLocalFlag.ERAN_LEAGUE_MISSION_ACCEPTED))
                                    .isTrue();
                            assertThat(active.economy()
                                            .spaceLocal()
                                            .availability()
                                            .get(LocalActor.UNDORLING))
                                    .isEqualTo(2);
                            assertThat(findContact(active, "undorling").relation())
                                    .isEqualTo(FactionRelation.ALLIED);
                            assertThat(active.economy().research().projects())
                                    .anyMatch(p -> "ion-cannon".equals(p.inventionId())
                                            && p.knowledge() == ResearchKnowledge.DONE);
                            assertThat(active.economy().research().projects())
                                    .anyMatch(p -> "aircraft".equals(p.inventionId())
                                            && p.knowledge() == ResearchKnowledge.FOR_ANALYSIS);
                        })
                        .matchedContinuation((live, matched) -> {
                            int targetHours = CampaignPlaythroughStages.activeCampaign(live)
                                            .elapsedHours()
                                    + 4;
                            advanceBoth(live, matched, targetHours);
                            assertThat(CampaignPlaythroughStages.activeCampaign(matched)
                                            .economy()
                                            .bodies())
                                    .isEqualTo(CampaignPlaythroughStages.activeCampaign(live)
                                            .economy()
                                            .bodies());
                        })
                        .freshEntropy(_ -> {})
                        .verify();

                RunResult exited = policy.advanceTo(session, AntaresAndLeagueLandmark.CLEAN_EXIT, 32);
                commands += exited.commands().size();
                assertThat(exited.stopped()).as(exited.detail()).isTrue();
                assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.EXITED);
                return commands;
            }
        };
    }

    private static void advanceBoth(PlaySession live, PlaySession matched, int targetHours) {
        CampaignPlaythroughStages.advanceHoursUntil(
                live,
                64,
                a -> a.elapsedHours() >= targetHours && a.pendingNotice() instanceof PendingNoticeView.None,
                (_, _) -> Decision.ACKNOWLEDGE,
                new ArrayList<>());
        CampaignPlaythroughStages.advanceHoursUntil(
                matched,
                64,
                a -> a.elapsedHours() >= targetHours && a.pendingNotice() instanceof PendingNoticeView.None,
                (_, _) -> Decision.ACKNOWLEDGE,
                new ArrayList<>());
    }

    private static ContactedFactionView findContact(CampaignView.Active active, String factionId) {
        return active.economy().diplomacy().contactedFactions().stream()
                .filter(f -> factionId.equals(f.factionId()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Faction not contacted: " + factionId));
    }

    private static PlaySession createSession(
            PlaythroughScenarioContext context,
            ImprovementSelections improvements,
            long campaignSeed,
            SaveStorage saveStorage,
            long loadEntropy) {
        if (context.mediaBinding() instanceof MediaBinding.AdmittedDirectory(Path root, PlaythroughMediaMode _)) {
            return context.createMediaSessionForRoot(
                    root, improvements, RECIPE, campaignSeed, saveStorage, () -> loadEntropy);
        }
        return context.createSyntheticSession(improvements, campaignSeed, saveStorage);
    }
}
