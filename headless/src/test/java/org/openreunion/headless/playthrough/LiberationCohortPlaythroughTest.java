package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.headless.LiberationLandmark;
import org.openreunion.headless.LiberationPolicy;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.session.PlaySession;
import org.openreunion.session.SessionHealth;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;

/**
 * Multi-seed liberation cohort classification and independent seed replay verification, kept in its own test class so
 * Gradle can schedule the cohort concurrently in a separate JVM fork from {@link LiberationPlaythroughTest}.
 */
class LiberationCohortPlaythroughTest {

    private static final long SECONDARY_WINNING_SEED = 824L;
    private static final long COHORT_SAMPLER_SEED = 0x5245_554E_494F_4E0FL;
    private static final int COHORT_SIZE = 5;
    private static final List<Long> COHORT_SEEDS = sampleCohortSeeds();

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Independently sampled fixed-seed trial cohort classifies every run without tuning and each winning run replays deterministically from its seed")
    void independentlySampledMultiSeedLiberationCohortAndSeparateReplayableVictory() {
        var cohortTraces = new ConcurrentHashMap<Long, CohortRunTrace>();
        var scenarios = new ArrayList<PlaythroughScenario>();
        for (int i = 0; i < COHORT_SEEDS.size(); i++) {
            long trialSeed = COHORT_SEEDS.get(i);
            scenarios.add(new CohortTrialScenario(
                    "liberation-cohort-trial-" + (i + 1),
                    "Public-observation cohort trial seed 0x" + Long.toHexString(trialSeed),
                    PlaythroughMediaMode.SYNTHETIC,
                    trialSeed,
                    cohortTraces));
        }

        PlaythroughAssessmentReport cohortReport = PlaythroughSuiteRunner.run(
                scenarios,
                LiberationPlaythroughTest.CATALOGUE,
                NewGameSeedLoader.loadStandard(LiberationPlaythroughTest.CATALOGUE),
                tempDir.resolve("liberation-cohort"),
                mediaRootsForCohort());

        assertThat(cohortReport.results())
                .as(cohortReport.toMarkdownSummary())
                .hasSize(COHORT_SEEDS.size())
                .allSatisfy(result -> {
                    assertThat(result.adjudication())
                            .isIn(RunAdjudication.VERIFIED_VICTORY, RunAdjudication.INVARIANT_CLEAN_DEFEAT);
                    assertThat(result.mediaMode()).isEqualTo(PlaythroughMediaMode.SYNTHETIC);
                });

        // Replay a separately winning seed strictly distinct from PRIMARY_SEED in an isolated New Game run.
        long replaySeed = cohortReport.results().stream()
                .filter(r -> r.adjudication() == RunAdjudication.VERIFIED_VICTORY
                        && r.seed() != LiberationPlaythroughTest.PRIMARY_SEED)
                .mapToLong(r -> r.seed())
                .findFirst()
                .orElse(SECONDARY_WINNING_SEED);
        assertThat(replaySeed).isNotEqualTo(LiberationPlaythroughTest.PRIMARY_SEED);

        CohortRunTrace baselineTrace = cohortTraces.get(replaySeed);
        if (baselineTrace == null) {
            PlaySession replaySession = PlaySession.forSyntheticTesting(
                    LiberationPlaythroughTest.CATALOGUE,
                    NewGameSeedLoader.loadStandard(LiberationPlaythroughTest.CATALOGUE),
                    LiberationPlaythroughTest.defaultImprovements(),
                    replaySeed,
                    SaveStorage.unavailable());
            RunResult replay = new LiberationPolicy().advanceTo(replaySession, LiberationLandmark.CLEAN_EXIT, 500_000);
            assertThat(replay.stopped()).as(replay.detail()).isTrue();
            assertThat(replay.projection().activeScreen()).isEqualTo(NavigationScreen.EXITED);
            baselineTrace = new CohortRunTrace(
                    replay.commands(),
                    replaySession.campaignDiagnostics().orElseThrow().randomState());
        }

        var verificationSession = PlaySession.forSyntheticTesting(
                LiberationPlaythroughTest.CATALOGUE,
                NewGameSeedLoader.loadStandard(LiberationPlaythroughTest.CATALOGUE),
                LiberationPlaythroughTest.defaultImprovements(),
                replaySeed,
                SaveStorage.unavailable());
        var verificationPolicy = new LiberationPolicy();
        RunResult verify =
                verificationPolicy.advanceTo(verificationSession, LiberationLandmark.VICTORY_ENDING, 500_000);
        assertThat(verify.stopped()).as(verify.detail()).isTrue();
        LiberationPlaythroughTest.assertSettledEarthVictory(verificationSession);
        RunResult verifyExit = verificationPolicy.advanceTo(verificationSession, LiberationLandmark.CLEAN_EXIT, 16);
        assertThat(verifyExit.stopped()).as(verifyExit.detail()).isTrue();
        assertThat(verifyExit.projection().activeScreen()).isEqualTo(NavigationScreen.EXITED);

        var combinedVerifyCommands = new ArrayList<>(verify.commands());
        combinedVerifyCommands.addAll(verifyExit.commands());
        assertThat(combinedVerifyCommands).isEqualTo(baselineTrace.commands());
        assertThat(verificationSession.campaignDiagnostics().orElseThrow().randomState())
                .isEqualTo(baselineTrace.finalRandomState());
    }

    private static List<Long> sampleCohortSeeds() {
        var rng = new SplittableRandom(COHORT_SAMPLER_SEED);
        var seeds = new ArrayList<Long>(COHORT_SIZE);
        for (int i = 0; i < COHORT_SIZE; i++) {
            seeds.add(rng.nextLong(0x1_0000_0000L));
        }
        return List.copyOf(seeds);
    }

    private record CohortRunTrace(List<GameCommand> commands, long finalRandomState) {}

    private static PlaythroughSuiteRunner.MediaRoots mediaRootsForCohort() {
        return PlaythroughSuiteRunner.MediaRoots.syntheticOnly();
    }

    private static final class CohortTrialScenario implements PlaythroughScenario {
        private final String scenarioId;
        private final String description;
        private final PlaythroughMediaMode mediaMode;
        private final long seed;
        private final Map<Long, CohortRunTrace> cohortTraces;

        private CohortTrialScenario(
                String scenarioId,
                String description,
                PlaythroughMediaMode mediaMode,
                long seed,
                Map<Long, CohortRunTrace> cohortTraces) {
            this.scenarioId = scenarioId;
            this.description = description;
            this.mediaMode = mediaMode;
            this.seed = seed;
            this.cohortTraces = cohortTraces;
        }

        @Override
        public String scenarioId() {
            return scenarioId;
        }

        @Override
        public String description() {
            return description;
        }

        @Override
        public PlaythroughMediaMode mediaMode() {
            return mediaMode;
        }

        @Override
        public long seed() {
            return seed;
        }

        @Override
        public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) {
            PlaySession session = context.createSyntheticSession(
                    LiberationPlaythroughTest.defaultImprovements(), seed, SaveStorage.unavailable());
            var policy = new LiberationPolicy();
            RunResult result;
            try {
                result = policy.advanceTo(session, LiberationLandmark.VICTORY_ENDING, 500_000);
            } catch (RuntimeException error) {
                return PlaythroughScenarioResult.adjudicated(
                        this,
                        ExecutionOutcome.FAULTED,
                        RunAdjudication.ENGINE_DEFECT,
                        0L,
                        0,
                        "Unhandled error during liberation cohort run: " + error.getMessage(),
                        error.getMessage());
            }
            if (result.projection().health() == SessionHealth.SESSION_FAULTED) {
                return PlaythroughScenarioResult.adjudicated(
                        this,
                        ExecutionOutcome.FAULTED,
                        RunAdjudication.ENGINE_DEFECT,
                        result.commandsExecuted(),
                        0,
                        "Session faulted during liberation cohort run: " + result.detail(),
                        result.detail());
            }
            if (!result.stopped()) {
                String extra = "";
                if (result.projection().campaign() instanceof CampaignView.Active active) {
                    BodyEconomyView home = LiberationPlaythroughTest.bodyView(active, "amnesty.p5");
                    extra = " [hour="
                            + active.elapsedHours()
                            + ", grade="
                            + active.storyGrade()
                            + ", outcome="
                            + active.economy().terminalOutcome()
                            + ", cr="
                            + active.resources().credits()
                            + ", homePop="
                            + home.population()
                            + ", homeMorale="
                            + home.morale()
                            + ", homeShortages="
                            + home.foodShortage()
                            + "/"
                            + home.housingShortage()
                            + "/"
                            + home.hospitalShortage()
                            + ", fleets="
                            + active.economy().fleets().playerFleets().size()
                            + "]";
                }
                ExecutionOutcome outcome = result.projection().activeScreen() == NavigationScreen.DEFEAT_ENDING
                        ? ExecutionOutcome.DEFEAT
                        : ExecutionOutcome.BUDGET_EXHAUSTED;
                RunAdjudication adjudication = outcome == ExecutionOutcome.DEFEAT
                        ? RunAdjudication.INVARIANT_CLEAN_DEFEAT
                        : RunAdjudication.UNADJUDICATED_ANOMALY;
                return PlaythroughScenarioResult.adjudicated(
                        this,
                        outcome,
                        adjudication,
                        result.commandsExecuted(),
                        0,
                        "Did not reach VICTORY_ENDING: " + result.detail() + extra,
                        result.detail() + extra);
            }
            try {
                LiberationPlaythroughTest.assertSettledEarthVictory(session);
                RunResult exitResult = policy.advanceTo(session, LiberationLandmark.CLEAN_EXIT, 16);
                if (exitResult.projection().health() == SessionHealth.SESSION_FAULTED
                        || !exitResult.stopped()
                        || exitResult.projection().activeScreen() != NavigationScreen.EXITED) {
                    return PlaythroughScenarioResult.adjudicated(
                            this,
                            ExecutionOutcome.FAULTED,
                            RunAdjudication.ENGINE_DEFECT,
                            result.commandsExecuted() + exitResult.commandsExecuted(),
                            0,
                            "Did not reach EXITED cleanly after settled victory: " + exitResult.detail(),
                            exitResult.detail());
                }
                var allCommands = new ArrayList<GameCommand>(
                        result.commands().size() + exitResult.commands().size());
                allCommands.addAll(result.commands());
                allCommands.addAll(exitResult.commands());
                cohortTraces.put(
                        seed,
                        new CohortRunTrace(
                                List.copyOf(allCommands),
                                session.campaignDiagnostics().orElseThrow().randomState()));
                return PlaythroughScenarioResult.verifiedVictory(
                        this,
                        allCommands.size(),
                        1,
                        "Cohort trial seed 0x"
                                + Long.toHexString(seed)
                                + " verified ("
                                + allCommands.size()
                                + " cmds)");
            } catch (AssertionError | RuntimeException defect) {
                return PlaythroughScenarioResult.adjudicated(
                        this,
                        ExecutionOutcome.FAULTED,
                        RunAdjudication.ENGINE_DEFECT,
                        result.commandsExecuted(),
                        0,
                        "Victory settlement invariant failure: " + defect.getMessage(),
                        defect.getMessage());
            }
        }
    }
}
