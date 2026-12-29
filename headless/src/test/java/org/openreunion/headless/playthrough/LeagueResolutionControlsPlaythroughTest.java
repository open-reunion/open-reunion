package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.openreunion.headless.AntaresAndLeagueLandmark;
import org.openreunion.headless.AntaresAndLeaguePolicy;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.headless.LeagueResolutionLandmark;
import org.openreunion.headless.LeagueResolutionPolicy;
import org.openreunion.headless.playthrough.PlaythroughScenarioContext.MediaBinding;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.HeroId;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.DiplomacyView.ContactedFactionView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.testing.bundled.InMemorySaveStorage;
import org.openreunion.time.OpportunityGate.Phase;

/**
 * Shared-checkpoint determinism, direct-war, alternate conquest order, and hostile survivor controls for full League
 * resolution, split from {@link LeagueResolutionPlaythroughTest} so these lightweight synthetic tests initialise shared
 * checkpoints once and run concurrently without lock contention.
 */
@Execution(ExecutionMode.CONCURRENT)
class LeagueResolutionControlsPlaythroughTest {
    private static final Object CHECKPOINT_LOCK = new Object();
    private static volatile SharedCheckpoints sharedCheckpoints;

    @TempDir
    Path tempDir;

    @BeforeAll
    static void initialiseSharedCheckpoints() {
        ensureSharedCheckpoints();
    }

    @Test
    @DisplayName(
            "LeagueResolutionPolicy emits identical command sequences from settled ERAN_DEAL_SETTLED checkpoint under distinct privileged RNG seeds and reports unmet landmarks on a 40-step budget")
    void leagueResolutionPolicyDeterminismAndStepBudgetExhaustion() {
        var seed = NewGameSeedLoader.loadStandard(LeagueResolutionPlaythroughTest.CATALOGUE);
        var contextA = new PlaythroughScenarioContext(
                LeagueResolutionPlaythroughTest.CATALOGUE,
                seed,
                tempDir.resolve("det-a"),
                tempDir.resolve("saves-a"),
                new MediaBinding.Synthetic());
        var contextB = new PlaythroughScenarioContext(
                LeagueResolutionPlaythroughTest.CATALOGUE,
                seed,
                tempDir.resolve("det-b"),
                tempDir.resolve("saves-b"),
                new MediaBinding.Synthetic());
        var contextTight = new PlaythroughScenarioContext(
                LeagueResolutionPlaythroughTest.CATALOGUE,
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
        loadSlot(sessionA, 2);
        loadSlot(sessionB, 2);

        var policyA = new LeagueResolutionPolicy();
        var policyB = new LeagueResolutionPolicy();
        RunResult runA = policyA.advanceUntil(
                sessionA,
                LeagueResolutionLandmark.LEAGUE_ASSAULT_READY,
                LeagueResolutionControlsPlaythroughTest::isInitialLeagueSetupDispatched,
                25_000);
        RunResult runB = policyB.advanceUntil(
                sessionB,
                LeagueResolutionLandmark.LEAGUE_ASSAULT_READY,
                LeagueResolutionControlsPlaythroughTest::isInitialLeagueSetupDispatched,
                25_000);
        assertThat(runA.stopped()).as(runA.detail()).isTrue();
        assertThat(runB.stopped()).as(runB.detail()).isTrue();
        assertThat(runA.commands()).isNotEmpty();
        assertThat(runA.commands()).isEqualTo(runB.commands());

        PlaySession tightSession = contextTight.createSyntheticLoadSession(303L, storageTight, () -> 303L);
        loadSlot(tightSession, 2);
        RunResult exhausted =
                new LeagueResolutionPolicy().advanceTo(tightSession, LeagueResolutionLandmark.LEAGUE_RESOLVED, 40);
        assertThat(exhausted.stopped()).isFalse();
        assertThat(exhausted.detail()).contains("Step budget exhausted");
    }

    @Test
    @DisplayName(
            "Direct-war alternative skipping Eran alliance conquers all four League principals (Druedians, Hirachi, Lisonians, Undorlings) and settles Stage 6 with Rigel revealed and Cruiser unlocked")
    void directWarFourPrincipalAlternativeSettlesStage6() {
        var context = new PlaythroughScenarioContext(
                LeagueResolutionPlaythroughTest.CATALOGUE,
                NewGameSeedLoader.loadStandard(LeagueResolutionPlaythroughTest.CATALOGUE),
                tempDir.resolve("direct-war"),
                tempDir.resolve("direct-war-saves"),
                new MediaBinding.Synthetic());
        var storage = copySharedSaves(ensureSharedCheckpoints());
        PlaySession session = context.createSyntheticLoadSession(
                LeagueResolutionPlaythroughTest.CAMPAIGN_SEED,
                storage,
                () -> LeagueResolutionPlaythroughTest.CAMPAIGN_SEED);
        loadSlot(session, 1);

        var policy = LeagueResolutionPolicy.directWar();
        RunResult resolved = policy.advanceTo(session, LeagueResolutionLandmark.LEAGUE_RESOLVED, 300_000);
        assertThat(resolved.stopped()).as(resolved.detail()).isTrue();

        CampaignView.Active active = CampaignPlaythroughStages.activeCampaign(session);
        assertThat(active.storyGrade()).isEqualTo(6);
        assertThat(active.economy().starMap().systemKnowledge()).containsEntry("rigel", SystemKnowledge.DISCOVERED);
        ResearchProjectView cruiser = LeagueResolutionPlaythroughTest.researchProject(active, "cruiser");
        assertThat(cruiser.knowledge()).isEqualTo(ResearchKnowledge.DONE);
        assertThat(cruiser.remainingWork()).isZero();
        assertThat(LeagueResolutionPlaythroughTest.itemStock(active, "cruiser")).isZero();
        for (String member : List.of("lisonian", "undorling", "hirachi", "druedian")) {
            LeagueResolutionPlaythroughTest.assertFactionEliminatedInView(active, member);
        }
        assertThat(active.economy().messages())
                .anyMatch(m -> "FACTION_ELIMINATED".equals(m.kind()) && "lyrae.p3".equals(m.bodyId()));
        for (String bodyId : LeagueResolutionPolicy.DIRECT_WAR_CONQUEST_ORDER) {
            assertThat(LeagueResolutionPlaythroughTest.bodyView(active, bodyId).ownedByPlayer())
                    .isTrue();
        }
    }

    @Test
    @DisplayName(
            "Alternate conquest order (lyrae.p5 -> orionis.p3 -> lyrae.p7) settles Stage 6 cleanly without hardcoded order assumptions")
    void alternateConquestOrderSettlesLeagueResolution() {
        var context = new PlaythroughScenarioContext(
                LeagueResolutionPlaythroughTest.CATALOGUE,
                NewGameSeedLoader.loadStandard(LeagueResolutionPlaythroughTest.CATALOGUE),
                tempDir.resolve("alt-order"),
                tempDir.resolve("alt-order-saves"),
                new MediaBinding.Synthetic());
        var storage = copySharedSaves(ensureSharedCheckpoints());
        PlaySession session = context.createSyntheticLoadSession(
                LeagueResolutionPlaythroughTest.CAMPAIGN_SEED,
                storage,
                () -> LeagueResolutionPlaythroughTest.CAMPAIGN_SEED);
        loadSlot(session, 2);

        var altPolicy = new LeagueResolutionPolicy(List.of("lyrae.p5", "orionis.p3", "lyrae.p7"), true);
        RunResult resolved = altPolicy.advanceTo(session, LeagueResolutionLandmark.LEAGUE_RESOLVED, 250_000);
        assertThat(resolved.stopped()).as(resolved.detail()).isTrue();

        CampaignView.Active active = CampaignPlaythroughStages.activeCampaign(session);
        assertThat(active.storyGrade()).isEqualTo(6);
        assertThat(active.economy().starMap().systemKnowledge()).containsEntry("rigel", SystemKnowledge.DISCOVERED);
        assertThat(LeagueResolutionPlaythroughTest.researchProject(active, "cruiser")
                        .knowledge())
                .isEqualTo(ResearchKnowledge.DONE);
        ContactedFactionView undorlings = LeagueResolutionPlaythroughTest.findContact(active, "undorling");
        assertThat(undorlings.alive()).isTrue();
        assertThat(undorlings.relation()).isEqualTo(FactionRelation.ALLIED);
        for (String dead : List.of("hirachi", "druedian", "lisonian")) {
            LeagueResolutionPlaythroughTest.assertFactionEliminatedInView(active, dead);
        }
        for (String bodyId : List.of("lyrae.p5", "orionis.p3", "lyrae.p7")) {
            assertThat(LeagueResolutionPlaythroughTest.bodyView(active, bodyId).ownedByPlayer())
                    .isTrue();
        }
    }

    @Test
    @DisplayName(
            "Counterexample: conquering Lisonians (lyrae.p7) while Druedians and Hirachi remain alive and hostile eliminates Lisonians only without line 32, Scene 5, Stage 6, Rigel, or Cruiser")
    void livingHostileSurvivorBlocksLeagueResolutionCounterexample() {
        var context = new PlaythroughScenarioContext(
                LeagueResolutionPlaythroughTest.CATALOGUE,
                NewGameSeedLoader.loadStandard(LeagueResolutionPlaythroughTest.CATALOGUE),
                tempDir.resolve("survivor-ctrl"),
                tempDir.resolve("survivor-ctrl-saves"),
                new MediaBinding.Synthetic());
        var storage = copySharedSaves(ensureSharedCheckpoints());
        PlaySession session = context.createSyntheticLoadSession(
                LeagueResolutionPlaythroughTest.CAMPAIGN_SEED,
                storage,
                () -> LeagueResolutionPlaythroughTest.CAMPAIGN_SEED);
        loadSlot(session, 2);

        var policy = new LeagueResolutionPolicy(List.of("lyrae.p7", "orionis.p3", "lyrae.p5"), true);
        RunResult firstConquered = policy.advanceTo(session, LeagueResolutionLandmark.FIRST_LEAGUE_CONQUERED, 150_000);
        assertThat(firstConquered.stopped()).as(firstConquered.detail()).isTrue();

        CampaignView.Active active = CampaignPlaythroughStages.activeCampaign(session);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(active.storyGrade()).isEqualTo(5);
        assertThat(active.economy().starMap().systemKnowledge()).containsEntry("rigel", SystemKnowledge.HIDDEN);
        assertThat(LeagueResolutionPlaythroughTest.researchProject(active, "cruiser")
                        .knowledge())
                .isEqualTo(ResearchKnowledge.UNKNOWN);
        LeagueResolutionPlaythroughTest.assertFactionEliminatedInView(active, "lisonian");
        assertThat(active.economy().messages())
                .anyMatch(m -> "FACTION_ELIMINATED".equals(m.kind()) && "lisonian".equals(m.subjectId()));
        assertThat(LeagueResolutionPlaythroughTest.bodyView(active, "lyrae.p7").ownedByPlayer())
                .isTrue();
        assertThat(LeagueResolutionPlaythroughTest.findContact(active, "druedian")
                        .alive())
                .isTrue();
        assertThat(LeagueResolutionPlaythroughTest.findContact(active, "hirachi")
                        .alive())
                .isTrue();
        assertThat(active.economy().messages())
                .noneMatch(m -> "MESSAGE_LINE".equals(m.kind()) && m.messageLine() == 32);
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
                var improvements = ImprovementSelections.allOff()
                        .with(Improvement.AUTOSAVE, true)
                        .with(Improvement.TRADE_ROUTES, true);
                PlaySession session = PlaySession.forSyntheticTesting(
                        LeagueResolutionPlaythroughTest.CATALOGUE,
                        NewGameSeedLoader.loadStandard(LeagueResolutionPlaythroughTest.CATALOGUE),
                        improvements,
                        LeagueResolutionPlaythroughTest.CAMPAIGN_SEED,
                        storage);
                CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);

                var policy = new AntaresAndLeaguePolicy();
                RunResult tipPaid =
                        policy.advanceTo(session, AntaresAndLeagueLandmark.LEAGUE_CONTACTED_AND_TIP_PAID, 350_000);
                assertThat(tipPaid.stopped()).as(tipPaid.detail()).isTrue();
                saveSlot(session, 1, "league-tip-paid");

                RunResult dealSettled = policy.advanceTo(session, AntaresAndLeagueLandmark.ERAN_DEAL_SETTLED, 100_000);
                assertThat(dealSettled.stopped()).as(dealSettled.detail()).isTrue();
                saveSlot(session, 2, "eran-deal-settled");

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

    private static InMemorySaveStorage copySharedSaves(InMemorySaveStorage source) {
        var target = new InMemorySaveStorage();
        for (int slotIndex = 1; slotIndex <= 2; slotIndex++) {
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

    private static boolean isInitialLeagueSetupDispatched(SessionProjection projection) {
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            return false;
        }
        boolean aircraftStarted = active.economy().research().projects().stream()
                .anyMatch(p -> "aircraft".equals(p.inventionId()) && p.knowledge() != ResearchKnowledge.FOR_ANALYSIS);
        boolean pathfinderAtHome = active.economy().fleets().playerFleets().stream()
                .anyMatch(f -> "4".equals(f.id()) && "amnesty.p5".equals(f.targetBodyId()));
        boolean shuttleHaulingHome = active.economy().fleets().playerFleets().stream()
                .anyMatch(f -> "1".equals(f.id())
                        && "amnesty.p5".equals(f.targetBodyId())
                        && f.cargoOres().raenium() > 0);
        return aircraftStarted && pathfinderAtHome && shuttleHaulingHome;
    }

    private sealed interface SharedCheckpoints permits SharedCheckpoints.Ready, SharedCheckpoints.Failed {
        record Ready(InMemorySaveStorage saves) implements SharedCheckpoints {}

        record Failed(Throwable cause) implements SharedCheckpoints {}
    }
}
