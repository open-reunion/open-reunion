package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.headless.playthrough.PlaythroughSuiteRunner.ConcurrencyLimit;
import org.openreunion.headless.playthrough.PlaythroughSuiteRunner.MediaRoots;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.save.NewGameSeedLoader;

class QualificationClassificationTest {

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "PlaythroughScenarioResult validates coherent (ExecutionOutcome, RunAdjudication) pairs and rejects impossible combinations")
    void validatesCoherentOutcomeAndAdjudicationPairs() {
        PlaythroughScenario s = stubScenario("pair-check");

        // Coherent pairs
        assertThat(PlaythroughScenarioResult.verifiedVictory(s, 10L, 2, "win").outcome())
                .isEqualTo(ExecutionOutcome.VICTORY);
        assertThat(PlaythroughScenarioResult.invariantCleanDefeat(s, 20L, 0, "defeat", "clean")
                        .adjudication())
                .isEqualTo(RunAdjudication.INVARIANT_CLEAN_DEFEAT);
        assertThat(PlaythroughScenarioResult.adjudicated(
                                s,
                                ExecutionOutcome.DEFEAT,
                                RunAdjudication.UNADJUDICATED_ANOMALY,
                                20L,
                                0,
                                "defeat with unexpected reject",
                                "rejected")
                        .adjudication())
                .isEqualTo(RunAdjudication.UNADJUDICATED_ANOMALY);
        assertThat(PlaythroughScenarioResult.adjudicated(
                                s,
                                ExecutionOutcome.DEFEAT,
                                RunAdjudication.ENGINE_DEFECT,
                                20L,
                                0,
                                "defeat with invariant violation",
                                "morale=-99")
                        .adjudication())
                .isEqualTo(RunAdjudication.ENGINE_DEFECT);
        assertThat(PlaythroughScenarioResult.adjudicated(
                                s,
                                ExecutionOutcome.BUDGET_EXHAUSTED,
                                RunAdjudication.UNADJUDICATED_ANOMALY,
                                100L,
                                0,
                                "budget",
                                "timeout")
                        .outcome())
                .isEqualTo(ExecutionOutcome.BUDGET_EXHAUSTED);
        assertThat(PlaythroughScenarioResult.adjudicated(
                                s,
                                ExecutionOutcome.PREMATURE_EXIT,
                                RunAdjudication.UNADJUDICATED_ANOMALY,
                                50L,
                                0,
                                "exited",
                                "early")
                        .outcome())
                .isEqualTo(ExecutionOutcome.PREMATURE_EXIT);
        assertThat(PlaythroughScenarioResult.adjudicated(
                                s, ExecutionOutcome.FAULTED, RunAdjudication.ENGINE_DEFECT, 5L, 0, "faulted", "boom")
                        .adjudication())
                .isEqualTo(RunAdjudication.ENGINE_DEFECT);
        assertThat(PlaythroughScenarioResult.adjudicated(
                                s,
                                ExecutionOutcome.FAULTED,
                                RunAdjudication.INFRASTRUCTURE_BLOCKED,
                                0L,
                                0,
                                "io",
                                "disk")
                        .adjudication())
                .isEqualTo(RunAdjudication.INFRASTRUCTURE_BLOCKED);
        assertThat(PlaythroughScenarioResult.adjudicated(
                                s,
                                ExecutionOutcome.VICTORY,
                                RunAdjudication.UNADJUDICATED_ANOMALY,
                                50L,
                                1,
                                "victory with unexpected rejection",
                                "rejected")
                        .adjudication())
                .isEqualTo(RunAdjudication.UNADJUDICATED_ANOMALY);
        assertThat(PlaythroughScenarioResult.adjudicated(
                                s,
                                ExecutionOutcome.VICTORY,
                                RunAdjudication.ENGINE_DEFECT,
                                50L,
                                1,
                                "victory with invariant violation",
                                "violated")
                        .adjudication())
                .isEqualTo(RunAdjudication.ENGINE_DEFECT);

        // Incoherent pairs must fail fast
        assertThatThrownBy(() -> PlaythroughScenarioResult.adjudicated(
                        s, ExecutionOutcome.DEFEAT, RunAdjudication.VERIFIED_VICTORY, 1L, 0, "bad", "bad"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PlaythroughScenarioResult.adjudicated(
                        s, ExecutionOutcome.VICTORY, RunAdjudication.INVARIANT_CLEAN_DEFEAT, 1L, 0, "bad", "bad"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PlaythroughScenarioResult.adjudicated(
                        s, ExecutionOutcome.SKIPPED, RunAdjudication.ENGINE_DEFECT, 0L, 0, "bad", "bad"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PlaythroughScenarioResult.adjudicated(
                        s, ExecutionOutcome.BUDGET_EXHAUSTED, RunAdjudication.INVARIANT_CLEAN_DEFEAT, 1L, 0, "b", "b"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PlaythroughScenarioResult.adjudicated(
                        s, ExecutionOutcome.PREMATURE_EXIT, RunAdjudication.INFRASTRUCTURE_BLOCKED, 1L, 0, "b", "b"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PlaythroughScenarioResult.adjudicated(
                        s, ExecutionOutcome.FAULTED, RunAdjudication.UNADJUDICATED_ANOMALY, 1L, 0, "b", "b"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName(
            "PlaythroughAssessmentReport.allPassed() returns true ONLY when every non-skipped scenario achieves VERIFIED_VICTORY and never emits triageDisposition")
    void allPassedRequiresVerifiedVictoryAndNeverEmitsTriageDisposition() {
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var seed = NewGameSeedLoader.loadStandard(catalogue);

        PlaythroughScenario victory =
                stubScenario("01-victory", s -> PlaythroughScenarioResult.verifiedVictory(s, 100L, 2, "win"));
        PlaythroughScenario skipped = new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "02-skipped";
            }

            @Override
            public String description() {
                return "skipped";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return PlaythroughMediaMode.FLOPPY;
            }

            @Override
            public long seed() {
                return 2L;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) {
                throw new AssertionError("Should skip");
            }
        };
        PlaythroughScenario cleanDefeat = stubScenario(
                "03-clean-defeat",
                s -> PlaythroughScenarioResult.invariantCleanDefeat(s, 200L, 0, "clean defeat", "ok"));
        PlaythroughScenario anomaly = stubScenario(
                "04-anomaly",
                s -> PlaythroughScenarioResult.adjudicated(
                        s,
                        ExecutionOutcome.BUDGET_EXHAUSTED,
                        RunAdjudication.UNADJUDICATED_ANOMALY,
                        300L,
                        0,
                        "anomaly",
                        "rejected"));

        PlaythroughAssessmentReport passOnly = PlaythroughSuiteRunner.run(
                List.of(victory, skipped),
                catalogue,
                seed,
                tempDir.resolve("qual-class-pass"),
                MediaRoots.syntheticOnly(),
                new ConcurrencyLimit.Fixed(1));
        assertThat(passOnly.allPassed()).isTrue();
        assertThat(passOnly.countByOutcome(ExecutionOutcome.VICTORY)).isEqualTo(1L);
        assertThat(passOnly.countByOutcome(ExecutionOutcome.SKIPPED)).isEqualTo(1L);
        assertThat(passOnly.countByAdjudication(RunAdjudication.VERIFIED_VICTORY))
                .isEqualTo(1L);
        assertThat(passOnly.countByAdjudication(RunAdjudication.INFRASTRUCTURE_BLOCKED))
                .isEqualTo(1L);

        PlaythroughAssessmentReport withCleanDefeat = PlaythroughSuiteRunner.run(
                List.of(victory, cleanDefeat),
                catalogue,
                seed,
                tempDir.resolve("qual-class-defeat"),
                MediaRoots.syntheticOnly(),
                new ConcurrencyLimit.Fixed(1));
        assertThat(withCleanDefeat.allPassed())
                .as("INVARIANT_CLEAN_DEFEAT must NOT allow allPassed() to return true")
                .isFalse();
        assertThat(withCleanDefeat.passedCount()).isEqualTo(1L);
        assertThat(withCleanDefeat.failedCount()).isEqualTo(1L);

        PlaythroughAssessmentReport withAnomaly = PlaythroughSuiteRunner.run(
                List.of(victory, anomaly),
                catalogue,
                seed,
                tempDir.resolve("qual-class-anomaly"),
                MediaRoots.syntheticOnly(),
                new ConcurrencyLimit.Fixed(1));
        assertThat(withAnomaly.allPassed()).isFalse();
        String json = withAnomaly.toJsonReport();
        assertThat(json).doesNotContain("triageDisposition");
        var parsed = StrictJson.parseObject(json, JsonBudget.COMMAND_RESPONSE, NullPolicy.FORBID_ALL);
        var scenarioObj = parsed.requireObjectList("scenarios").get(1);
        assertThat(scenarioObj.requireString("outcome")).isEqualTo("BUDGET_EXHAUSTED");
        assertThat(scenarioObj.requireString("adjudication")).isEqualTo("UNADJUDICATED_ANOMALY");
    }

    @Test
    @DisplayName("Offline TriageRecord round-trips cleanly through strict JSON with explicit evidence and reviewer")
    void offlineTriageRecordRoundTripsThroughStrictJson() {
        var record = new TriageRecord(
                "classic-001-0x8445C732",
                2219165490L,
                TriageDisposition.CONFIRMED_POLICY_DEFICIENCY,
                "Policy attacked Morgrul with 40 Hunters before Wave 3 defence settled",
                "operator",
                "2027-01-01T08:00:00Z");
        TriageRecord roundTripped = TriageRecord.fromJson(record.toJson());
        assertThat(roundTripped).isEqualTo(record);
    }

    private static PlaythroughScenario stubScenario(String id) {
        return stubScenario(id, s -> PlaythroughScenarioResult.verifiedVictory(s, 1L, 0, "ok"));
    }

    private static PlaythroughScenario stubScenario(
            String id, Function<PlaythroughScenario, PlaythroughScenarioResult> fn) {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return id;
            }

            @Override
            public String description() {
                return "stub " + id;
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return PlaythroughMediaMode.SYNTHETIC;
            }

            @Override
            public long seed() {
                return 1L;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) {
                return fn.apply(this);
            }
        };
    }
}
