package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.headless.playthrough.PairedSeedManifest.CohortRole;
import org.openreunion.headless.playthrough.PlaythroughSuiteRunner.ConcurrencyLimit;
import org.openreunion.headless.playthrough.PlaythroughSuiteRunner.MediaRoots;
import org.openreunion.headless.playthrough.PlaythroughSuiteRunner.RunOptions;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.save.NewGameSeedLoader;

class PlaythroughSuiteRunnerTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final NewGameSeed SEED = NewGameSeedLoader.loadStandard(CATALOGUE);

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("PlaythroughSuiteRunner validates openreunion.playthrough.maxConcurrency property strictly")
    void validatesConcurrencySystemProperty() {
        String previous = System.getProperty(PlaythroughSuiteRunner.MAX_CONCURRENCY_PROPERTY);
        try {
            System.clearProperty(PlaythroughSuiteRunner.MAX_CONCURRENCY_PROPERTY);
            assertThat(PlaythroughSuiteRunner.resolveMaxConcurrencyFromSystemProperty())
                    .isEqualTo(new ConcurrencyLimit.Auto());

            System.setProperty(PlaythroughSuiteRunner.MAX_CONCURRENCY_PROPERTY, "3");
            assertThat(PlaythroughSuiteRunner.resolveMaxConcurrencyFromSystemProperty())
                    .isEqualTo(new ConcurrencyLimit.Fixed(3));

            for (String invalid : List.of("", "  ", "0", "-1", "many")) {
                System.setProperty(PlaythroughSuiteRunner.MAX_CONCURRENCY_PROPERTY, invalid);
                assertThatThrownBy(PlaythroughSuiteRunner::resolveMaxConcurrencyFromSystemProperty)
                        .isInstanceOf(IllegalArgumentException.class);
            }
            assertThatThrownBy(() -> new ConcurrencyLimit.Fixed(0)).isInstanceOf(IllegalArgumentException.class);
        } finally {
            if (previous == null) {
                System.clearProperty(PlaythroughSuiteRunner.MAX_CONCURRENCY_PROPERTY);
            } else {
                System.setProperty(PlaythroughSuiteRunner.MAX_CONCURRENCY_PROPERTY, previous);
            }
        }
    }

    @Test
    @DisplayName("PlaythroughSuiteRunner rejects duplicate scenarioIds and executes Fixed(1) sequentially")
    void rejectsDuplicateIdsAndRunsSequentiallyAtFixedOne() {
        PlaythroughScenario first = simpleSynthetic("alpha-scenario", 1L);
        PlaythroughScenario duplicate = simpleSynthetic("alpha-scenario", 2L);

        assertThatThrownBy(() -> PlaythroughSuiteRunner.run(
                        List.of(first, duplicate),
                        CATALOGUE,
                        SEED,
                        tempDir.resolve("dup"),
                        MediaRoots.syntheticOnly(),
                        new ConcurrencyLimit.Fixed(2)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Duplicate scenarioId");

        PlaythroughScenario second = simpleSynthetic("beta-scenario", 2L);
        PlaythroughAssessmentReport report = PlaythroughSuiteRunner.run(
                List.of(second, first),
                CATALOGUE,
                SEED,
                tempDir.resolve("seq"),
                MediaRoots.syntheticOnly(),
                new ConcurrencyLimit.Fixed(1));

        assertThat(report.allPassed()).isTrue();
        assertThat(report.concurrencySetting()).isEqualTo("fixed(1)");
        assertThat(report.effectiveWorkerCount()).isEqualTo(1);
        assertThat(report.passedCount()).isEqualTo(2);
        assertThat(report.results())
                .extracting(PlaythroughScenarioResult::scenarioId)
                .containsExactly("alpha-scenario", "beta-scenario");
    }

    @Test
    @DisplayName(
            "PlaythroughSuiteRunner executes concurrently up to Fixed(N), sorts report canonically, and isolates failures and missing media")
    void executesConcurrentlyWithCanonicalReportOrderAndFaultIsolation() {
        var arrived = new CountDownLatch(2);
        var activeWorkers = new AtomicInteger();
        var maxObservedParallel = new AtomicInteger();

        PlaythroughScenario slowZ = new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "z-barrier-first";
            }

            @Override
            public String description() {
                return "Concurrent barrier worker 1";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return PlaythroughMediaMode.SYNTHETIC;
            }

            @Override
            public long seed() {
                return 10L;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws Exception {
                int current = activeWorkers.incrementAndGet();
                maxObservedParallel.accumulateAndGet(current, Math::max);
                try {
                    arrived.countDown();
                    assertThat(arrived.await(5, TimeUnit.SECONDS)).isTrue();
                    Files.writeString(context.saveDir().resolve("marker.txt"), "z");
                    return PlaythroughScenarioResult.verifiedVictory(this, 3, 1, "Concurrent worker 1 passed");
                } finally {
                    activeWorkers.decrementAndGet();
                }
            }
        };

        PlaythroughScenario fastA = new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "a-barrier-second";
            }

            @Override
            public String description() {
                return "Concurrent barrier worker 2";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return PlaythroughMediaMode.SYNTHETIC;
            }

            @Override
            public long seed() {
                return 20L;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws Exception {
                int current = activeWorkers.incrementAndGet();
                maxObservedParallel.accumulateAndGet(current, Math::max);
                try {
                    arrived.countDown();
                    assertThat(arrived.await(5, TimeUnit.SECONDS)).isTrue();
                    Files.writeString(context.saveDir().resolve("marker.txt"), "a");
                    return PlaythroughScenarioResult.verifiedVictory(this, 5, 2, "Concurrent worker 2 passed");
                } finally {
                    activeWorkers.decrementAndGet();
                }
            }
        };

        PlaythroughScenario failingM = new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "m-isolated-failure";
            }

            @Override
            public String description() {
                return "Deliberately failing isolated worker";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return PlaythroughMediaMode.SYNTHETIC;
            }

            @Override
            public long seed() {
                return 30L;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) {
                throw new AssertionError("Simulated isolated defect");
            }
        };

        PlaythroughScenario skippedMedia = new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "c-missing-cd";
            }

            @Override
            public String description() {
                return "Skipped when English CD root is absent";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return PlaythroughMediaMode.ENGLISH_CD;
            }

            @Override
            public long seed() {
                return 40L;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) {
                throw new IllegalStateException("Should skip before execution");
            }
        };

        PlaythroughAssessmentReport report = PlaythroughSuiteRunner.run(
                List.of(slowZ, failingM, skippedMedia, fastA),
                CATALOGUE,
                SEED,
                tempDir.resolve("concurrent"),
                MediaRoots.syntheticOnly(),
                new ConcurrencyLimit.Fixed(3));

        assertThat(maxObservedParallel.get()).isGreaterThanOrEqualTo(2);
        assertThat(report.effectiveWorkerCount()).isEqualTo(3);
        assertThat(report.allPassed()).isFalse();
        assertThat(report.passedCount()).isEqualTo(2);
        assertThat(report.failedCount()).isEqualTo(1);
        assertThat(report.skippedCount()).isEqualTo(1);
        assertThat(report.summedScenarioMillis()).isGreaterThanOrEqualTo(0L);
        assertThat(report.results())
                .extracting(PlaythroughScenarioResult::scenarioId)
                .containsExactly("a-barrier-second", "c-missing-cd", "m-isolated-failure", "z-barrier-first");

        PlaythroughScenarioResult failedResult = report.results().get(2);
        assertThat(failedResult.outcome()).isEqualTo(ExecutionOutcome.FAULTED);
        assertThat(failedResult.adjudication()).isEqualTo(RunAdjudication.ENGINE_DEFECT);
        assertThat(failedResult.failureDetail()).contains("Simulated isolated defect");
        assertThat(failedResult.failureCause()).isPresent();

        PlaythroughScenarioResult skippedResult = report.results().get(1);
        assertThat(skippedResult.outcome()).isEqualTo(ExecutionOutcome.SKIPPED);
        assertThat(skippedResult.adjudication()).isEqualTo(RunAdjudication.INFRASTRUCTURE_BLOCKED);

        String markdown = report.toMarkdownSummary();
        assertThat(markdown).contains("a-barrier-second", "m-isolated-failure", "z-barrier-first", "scenarioMs=");

        var json = StrictJson.parseObject(report.toJsonReport(), JsonBudget.COMMAND_RESPONSE, NullPolicy.FORBID_ALL);
        assertThat(json.requireInt("effectiveWorkerCount")).isEqualTo(3);
        assertThat(json.requireLong("passedCount")).isEqualTo(2L);
        assertThat(json.requireLong("failedCount")).isEqualTo(1L);
        assertThat(json.requireLong("skippedCount")).isEqualTo(1L);
        assertThat(json.requireLong("summedScenarioMillis")).isEqualTo(report.summedScenarioMillis());
        assertThat(json.requireObjectList("scenarios")).hasSize(4);
    }

    @Test
    @DisplayName(
            "PlaythroughSuiteRunner rejects sanitised ID collisions, separates work/saves dirs, skips missing dual editions, and clears worker interrupts")
    void rejectsSanitisedCollisionsIsolatesWorkDirsAndClearsPooledInterrupts() {
        assertThatThrownBy(() -> PlaythroughSuiteRunner.run(
                        List.of(simpleSynthetic("team/alpha", 1L), simpleSynthetic("team:alpha", 2L)),
                        CATALOGUE,
                        SEED,
                        tempDir.resolve("sanitised-collision"),
                        MediaRoots.syntheticOnly(),
                        new ConcurrencyLimit.Fixed(2)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Sanitised directory collision");

        PlaythroughScenario interruptFirst = new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "01-interrupting-worker";
            }

            @Override
            public String description() {
                return "Throws InterruptedException to verify pooled worker interrupt flag cleanup";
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
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws Exception {
                assertThat(context.createIsolatedDir("saves")).isNotEqualTo(context.saveDir());
                throw new InterruptedException("Simulated scenario interrupt");
            }
        };

        PlaythroughScenario secondOnSamePool = new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "02-clean-worker";
            }

            @Override
            public String description() {
                return "Runs on the reused single pool thread and observes clean interrupt state";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return PlaythroughMediaMode.SYNTHETIC;
            }

            @Override
            public long seed() {
                return 2L;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) {
                assertThat(Thread.currentThread().isInterrupted()).isFalse();
                return PlaythroughScenarioResult.verifiedVictory(this, 1, 0, "Clean pooled worker verified");
            }
        };

        PlaythroughScenario dualMissingCd = new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "03-dual-missing-cd";
            }

            @Override
            public String description() {
                return "Skips cleanly when one of the two required editions is missing";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return PlaythroughMediaMode.DUAL_EDITION;
            }

            @Override
            public long seed() {
                return 3L;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) {
                throw new IllegalStateException("Dual-edition scenario should skip when CD dir is unavailable");
            }
        };

        PlaythroughAssessmentReport report = PlaythroughSuiteRunner.run(
                List.of(interruptFirst, secondOnSamePool, dualMissingCd),
                CATALOGUE,
                SEED,
                tempDir.resolve("interrupt-and-dual"),
                MediaRoots.floppyOnly(tempDir.resolve("missing-floppy")),
                new ConcurrencyLimit.Fixed(1));

        assertThat(report.passedCount()).isEqualTo(1L);
        assertThat(report.failedCount()).isEqualTo(1L);
        assertThat(report.skippedCount()).isEqualTo(1L);
        assertThat(report.results().get(0).outcome()).isEqualTo(ExecutionOutcome.FAULTED);
        assertThat(report.results().get(1).outcome()).isEqualTo(ExecutionOutcome.VICTORY);
        assertThat(report.results().get(2).outcome()).isEqualTo(ExecutionOutcome.SKIPPED);
    }

    @Test
    @DisplayName(
            "PlaythroughSuiteRunner.Auto scales default workers to physical-core budget bounded by 2..16 and scenario count")
    void autoScalesDefaultWorkersWithinCpuBudget() {
        int[][] expectedByLogicalCpus = {
            {0, 1},
            {1, 1},
            {2, 2},
            {4, 2},
            {8, 3},
            {12, 5},
            {16, 6},
            {24, 9},
            {32, 12},
            {48, 16},
            {64, 16}
        };
        for (int[] entry : expectedByLogicalCpus) {
            assertThat(PlaythroughSuiteRunner.resolveAutoWorkerCap(entry[0])).isEqualTo(entry[1]);
        }

        List<PlaythroughScenario> batch = new ArrayList<>(20);
        for (int i = 0; i < 20; i++) {
            batch.add(simpleSynthetic("auto-scenario-" + i, i + 1L));
        }
        PlaythroughAssessmentReport report = PlaythroughSuiteRunner.run(
                batch, CATALOGUE, SEED, tempDir.resolve("auto-budget"), MediaRoots.syntheticOnly());

        int expectedWorkers = Math.min(
                20,
                PlaythroughSuiteRunner.resolveAutoWorkerCap(Runtime.getRuntime().availableProcessors()));
        assertThat(report.allPassed()).isTrue();
        assertThat(report.concurrencySetting()).isEqualTo("auto");
        assertThat(report.effectiveWorkerCount()).isEqualTo(expectedWorkers);
    }

    @Test
    @DisplayName(
            "ConcurrencyLimit.FullThroughput scales across 1..64 CPUs and property parser handles auto, full, and defaults")
    void fullThroughputScalingAndNamedConcurrencyProperties() {
        int[][] expectedByLogicalCpus = {
            {0, 1},
            {1, 1},
            {4, 4},
            {12, 12},
            {32, 32},
            {64, 64},
            {128, 64}
        };
        for (int[] entry : expectedByLogicalCpus) {
            assertThat(PlaythroughSuiteRunner.resolveFullThroughputWorkerCap(entry[0]))
                    .isEqualTo(entry[1]);
        }

        String previous = System.getProperty(PlaythroughSuiteRunner.MAX_CONCURRENCY_PROPERTY);
        try {
            System.clearProperty(PlaythroughSuiteRunner.MAX_CONCURRENCY_PROPERTY);
            assertThat(PlaythroughSuiteRunner.resolveMaxConcurrencyFromSystemProperty(
                            new ConcurrencyLimit.FullThroughput()))
                    .isEqualTo(new ConcurrencyLimit.FullThroughput());
            assertThat(PlaythroughSuiteRunner.resolveMaxConcurrencyFromSystemProperty(new ConcurrencyLimit.Fixed(7)))
                    .isEqualTo(new ConcurrencyLimit.Fixed(7));

            for (String autoToken : List.of("auto", "AUTO", "  Auto  ")) {
                System.setProperty(PlaythroughSuiteRunner.MAX_CONCURRENCY_PROPERTY, autoToken);
                assertThat(PlaythroughSuiteRunner.resolveMaxConcurrencyFromSystemProperty(
                                new ConcurrencyLimit.FullThroughput()))
                        .isEqualTo(new ConcurrencyLimit.Auto());
            }
            for (String fullToken : List.of("full", "FULL", "  Full  ")) {
                System.setProperty(PlaythroughSuiteRunner.MAX_CONCURRENCY_PROPERTY, fullToken);
                assertThat(PlaythroughSuiteRunner.resolveMaxConcurrencyFromSystemProperty(new ConcurrencyLimit.Auto()))
                        .isEqualTo(new ConcurrencyLimit.FullThroughput());
            }

            PlaythroughAssessmentReport report = PlaythroughSuiteRunner.run(
                    List.of(simpleSynthetic("full-a", 1L), simpleSynthetic("full-b", 2L)),
                    CATALOGUE,
                    SEED,
                    tempDir.resolve("full-throughput"),
                    MediaRoots.syntheticOnly(),
                    new ConcurrencyLimit.FullThroughput());
            assertThat(report.concurrencySetting()).isEqualTo("full");
            assertThat(report.effectiveWorkerCount())
                    .isEqualTo(Math.min(
                            2,
                            PlaythroughSuiteRunner.resolveFullThroughputWorkerCap(
                                    Runtime.getRuntime().availableProcessors())));

            System.setProperty(PlaythroughSuiteRunner.MAX_CONCURRENCY_PROPERTY, "invalid-value");
            PlaythroughAssessmentReport explicitLimitReport = PlaythroughSuiteRunner.run(
                    List.of(simpleSynthetic("explicit-a", 1L), simpleSynthetic("explicit-b", 2L)),
                    CATALOGUE,
                    SEED,
                    tempDir.resolve("explicit-limit"),
                    MediaRoots.syntheticOnly(),
                    new ConcurrencyLimit.Fixed(2));
            assertThat(explicitLimitReport.allPassed()).isTrue();
            assertThat(explicitLimitReport.concurrencySetting()).isEqualTo("fixed(2)");

            RunOptions explicitBuilderOptions = RunOptions.builder()
                    .concurrencyLimit(new ConcurrencyLimit.Fixed(2))
                    .build();
            PlaythroughAssessmentReport explicitBuilderReport = PlaythroughSuiteRunner.run(
                    List.of(simpleSynthetic("builder-a", 1L), simpleSynthetic("builder-b", 2L)),
                    CATALOGUE,
                    SEED,
                    tempDir.resolve("explicit-builder"),
                    MediaRoots.syntheticOnly(),
                    explicitBuilderOptions);
            assertThat(explicitBuilderReport.allPassed()).isTrue();
            assertThat(explicitBuilderReport.concurrencySetting()).isEqualTo("fixed(2)");
        } finally {
            if (previous == null) {
                System.clearProperty(PlaythroughSuiteRunner.MAX_CONCURRENCY_PROPERTY);
            } else {
                System.setProperty(PlaythroughSuiteRunner.MAX_CONCURRENCY_PROPERTY, previous);
            }
        }
    }

    @Test
    @DisplayName(
            "ExecutorCompletionService delivers fast completion callback before slow barrier finishes while report remains canonically sorted")
    void completionCallbackDeliversFastScenarioBeforeSlowScenario() throws Exception {
        var slowStarted = new CountDownLatch(1);
        var releaseSlow = new CountDownLatch(1);
        List<String> completionOrder = new ArrayList<>();

        PlaythroughScenario slowA = new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "a-slow-barrier";
            }

            @Override
            public String description() {
                return "Waits until the fast scenario completion callback releases it";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return PlaythroughMediaMode.SYNTHETIC;
            }

            @Override
            public long seed() {
                return 100L;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws Exception {
                slowStarted.countDown();
                assertThat(releaseSlow.await(5, TimeUnit.SECONDS)).isTrue();
                return PlaythroughScenarioResult.verifiedVictory(this, 2, 1, "Slow barrier finished");
            }
        };

        PlaythroughScenario fastZ = new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "z-fast-completer";
            }

            @Override
            public String description() {
                return "Completes immediately once the slow worker has started";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return PlaythroughMediaMode.SYNTHETIC;
            }

            @Override
            public long seed() {
                return 200L;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws Exception {
                assertThat(slowStarted.await(5, TimeUnit.SECONDS)).isTrue();
                return PlaythroughScenarioResult.verifiedVictory(this, 1, 1, "Fast worker finished");
            }
        };

        PlaythroughAssessmentReport report = PlaythroughSuiteRunner.run(
                List.of(slowA, fastZ),
                CATALOGUE,
                SEED,
                tempDir.resolve("completion-order"),
                MediaRoots.syntheticOnly(),
                RunOptions.builder()
                        .concurrencyLimit(new ConcurrencyLimit.Fixed(2))
                        .onScenarioComplete(result -> {
                            completionOrder.add(result.scenarioId());
                            if ("z-fast-completer".equals(result.scenarioId())) {
                                releaseSlow.countDown();
                            }
                        })
                        .build());

        assertThat(report.allPassed()).isTrue();
        assertThat(completionOrder).containsExactly("z-fast-completer", "a-slow-barrier");
        assertThat(report.results())
                .extracting(PlaythroughScenarioResult::scenarioId)
                .containsExactly("a-slow-barrier", "z-fast-completer");
    }

    @Test
    @DisplayName(
            "orderByEstimatedCost launches heavier scenarios first and tie-breaks equal weights by scenarioId under Fixed(1)")
    void orderByEstimatedCostSchedulesHeaviestFirstWithScenarioIdTieBreak() {
        List<String> launchOrder = new CopyOnWriteArrayList<>();

        PlaythroughScenario light = weightedSynthetic("b-light", 1L, 1, launchOrder);
        PlaythroughScenario mediumZ = weightedSynthetic("z-medium", 2L, 5, launchOrder);
        PlaythroughScenario mediumA = weightedSynthetic("a-medium", 3L, 5, launchOrder);
        PlaythroughScenario heavy = weightedSynthetic("c-heavy", 4L, 10, launchOrder);

        PlaythroughAssessmentReport report = PlaythroughSuiteRunner.run(
                List.of(light, mediumZ, mediumA, heavy),
                CATALOGUE,
                SEED,
                tempDir.resolve("lpt-order"),
                MediaRoots.syntheticOnly(),
                RunOptions.builder()
                        .concurrencyLimit(new ConcurrencyLimit.Fixed(1))
                        .orderByEstimatedCost(true)
                        .build());

        assertThat(report.allPassed()).isTrue();
        assertThat(launchOrder).containsExactly("c-heavy", "a-medium", "z-medium", "b-light");
        assertThat(report.results())
                .extracting(PlaythroughScenarioResult::scenarioId)
                .containsExactly("a-medium", "b-light", "c-heavy", "z-medium");
    }

    @Test
    @DisplayName(
            "failureDiagnosticsDir persists compact failure JSON immediately and writeReportFiles writes JSON and Markdown with summary metrics")
    void persistsFailureDiagnosticsAndWritesReportFiles() throws Exception {
        Path diagnosticsDir = tempDir.resolve("diagnostics");
        Path reportDir = tempDir.resolve("reports").resolve("nested");

        PlaythroughScenario passing = simpleSynthetic("01-passing", 11L);
        PlaythroughScenario failing = new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "team/02-failing";
            }

            @Override
            public String description() {
                return "Fails to verify immediate diagnostic bundle persistence";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return PlaythroughMediaMode.SYNTHETIC;
            }

            @Override
            public long seed() {
                return 22L;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) {
                throw new IllegalStateException("Simulated defect for diagnostic bundle");
            }
        };

        PlaythroughAssessmentReport report = PlaythroughSuiteRunner.run(
                List.of(passing, failing),
                CATALOGUE,
                SEED,
                tempDir.resolve("diag-run"),
                MediaRoots.syntheticOnly(),
                RunOptions.builder()
                        .concurrencyLimit(new ConcurrencyLimit.Fixed(1))
                        .failureDiagnosticsDir(diagnosticsDir)
                        .build());

        assertThat(report.wallClockMillis()).isGreaterThanOrEqualTo(0L);
        assertThat(report.parallelSpeedupRatio()).isGreaterThanOrEqualTo(0.0);
        assertThat(report.countByAdjudication(RunAdjudication.VERIFIED_VICTORY)).isEqualTo(1L);
        assertThat(report.countByAdjudication(RunAdjudication.ENGINE_DEFECT)).isEqualTo(1L);
        assertThat(report.countByAdjudication(RunAdjudication.INVARIANT_CLEAN_DEFEAT))
                .isZero();
        assertThatThrownBy(() -> report.countByAdjudication(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> report.countByOutcome(null)).isInstanceOf(NullPointerException.class);

        Path failureFile = diagnosticsDir.resolve("failure-team_02-failing.json");
        assertThat(failureFile).isRegularFile();
        assertThat(diagnosticsDir.resolve("failure-01-passing.json")).doesNotExist();

        var diagnosticBudget = new JsonBudget(1024 * 1024, 12, 65_536, 65_536, 2048);
        var failureJson =
                StrictJson.parseObject(Files.readString(failureFile), diagnosticBudget, NullPolicy.FORBID_ALL);
        assertThat(failureJson.requireString("scenarioId")).isEqualTo("team/02-failing");
        assertThat(failureJson.requireString("description"))
                .isEqualTo("Fails to verify immediate diagnostic bundle persistence");
        assertThat(failureJson.requireString("outcome")).isEqualTo("FAULTED");
        assertThat(failureJson.requireString("adjudication")).isEqualTo("ENGINE_DEFECT");
        assertThat(failureJson.requireString("mediaMode")).isEqualTo("SYNTHETIC");
        assertThat(failureJson.requireLong("seed")).isEqualTo(22L);
        assertThat(failureJson.requireString("failureDetail")).contains("Simulated defect for diagnostic bundle");
        var causeJson = failureJson.requireObject("failureCause");
        assertThat(causeJson.requireString("type")).isEqualTo(IllegalStateException.class.getName());
        assertThat(causeJson.requireString("message")).isEqualTo("Simulated defect for diagnostic bundle");
        assertThat(causeJson.requireString("stackTrace")).contains("Simulated defect for diagnostic bundle");

        report.writeReportFiles(reportDir, "cohort-summary");
        Path jsonReportPath = reportDir.resolve("cohort-summary.json");
        Path mdReportPath = reportDir.resolve("cohort-summary.md");
        assertThat(jsonReportPath).isRegularFile();
        assertThat(mdReportPath).isRegularFile();
        var parsedReport = StrictJson.parseObject(
                Files.readString(jsonReportPath), JsonBudget.COMMAND_RESPONSE, NullPolicy.FORBID_ALL);
        assertThat(parsedReport.requireLong("failedCount")).isEqualTo(1L);
        assertThat(Files.readString(mdReportPath)).isEqualTo(report.toMarkdownSummary());

        assertThatThrownBy(() -> report.writeReportFiles(reportDir, "sub/report"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> report.writeReportFiles(reportDir, "sub\\report"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> report.writeReportFiles(reportDir, "drive:report"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> report.writeReportFiles(reportDir, ".")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> report.writeReportFiles(reportDir, "..")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> report.writeReportFiles(reportDir, " report"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> report.writeReportFiles(reportDir, "bad\0name"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> report.writeReportFiles(reportDir, "   "))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName(
            "failureDiagnosticsDir omits absent failureCause cleanly and contains unwritable diagnostic path failures without aborting the suite")
    void failureDiagnosticsHandlesMissingCauseAndUnwritableDirectory() throws Exception {
        Path diagnosticsDir = tempDir.resolve("no-cause-diagnostics");
        PlaythroughScenario returnedFailure = new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "no-cause-fail";
            }

            @Override
            public String description() {
                return "Returns a failed verdict without an underlying throwable";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return PlaythroughMediaMode.SYNTHETIC;
            }

            @Override
            public long seed() {
                return 33L;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) {
                return PlaythroughScenarioResult.invariantCleanDefeat(
                        this, 0L, 0, "Invariant-clean defeat", "Expected parity");
            }
        };

        PlaythroughAssessmentReport noCauseReport = PlaythroughSuiteRunner.run(
                List.of(returnedFailure),
                CATALOGUE,
                SEED,
                tempDir.resolve("no-cause-run"),
                MediaRoots.syntheticOnly(),
                RunOptions.builder()
                        .concurrencyLimit(new ConcurrencyLimit.Fixed(1))
                        .failureDiagnosticsDir(diagnosticsDir)
                        .build());
        assertThat(noCauseReport.failedCount()).isEqualTo(1L);
        var noCauseJson = StrictJson.parseObject(
                Files.readString(diagnosticsDir.resolve("failure-no-cause-fail.json")),
                JsonBudget.COMMAND_RESPONSE,
                NullPolicy.FORBID_ALL);
        assertThat(noCauseJson.requireString("adjudication")).isEqualTo("INVARIANT_CLEAN_DEFEAT");
        assertThat(noCauseJson.has("failureCause")).isFalse();

        Path blockingFile = tempDir.resolve("not-a-directory");
        Files.writeString(blockingFile, "blocking");
        PlaythroughAssessmentReport containedReport = PlaythroughSuiteRunner.run(
                List.of(simpleSynthetic("ok-after-diag-error", 44L), returnedFailure),
                CATALOGUE,
                SEED,
                tempDir.resolve("unwritable-diag-run"),
                MediaRoots.syntheticOnly(),
                RunOptions.builder()
                        .concurrencyLimit(new ConcurrencyLimit.Fixed(1))
                        .failureDiagnosticsDir(blockingFile)
                        .build());
        assertThat(containedReport.passedCount()).isEqualTo(1L);
        assertThat(containedReport.failedCount()).isEqualTo(1L);
        assertThat(containedReport.results())
                .extracting(PlaythroughScenarioResult::scenarioId)
                .containsExactly("no-cause-fail", "ok-after-diag-error");
    }

    @Test
    @DisplayName("RunOptions coordinator cancels remaining queued workers promptly when completion callback throws")
    void coordinatorShutsDownPoolOnCallbackFailure() {
        var blockerStarted = new CountDownLatch(1);
        var blockerInterrupted = new CountDownLatch(1);
        var queuedStarted = new CountDownLatch(1);
        var releaseBlocker = new CountDownLatch(1);

        PlaythroughScenario first = simpleSynthetic("01-throws-in-callback", 1L);
        PlaythroughScenario blocker = new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "02-in-flight-blocker";
            }

            @Override
            public String description() {
                return "Occupies the single worker thread until interrupted by pool.shutdownNow()";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return PlaythroughMediaMode.SYNTHETIC;
            }

            @Override
            public long seed() {
                return 2L;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) {
                blockerStarted.countDown();
                try {
                    releaseBlocker.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException _) {
                    blockerInterrupted.countDown();
                    return PlaythroughScenarioResult.adjudicated(
                            this,
                            ExecutionOutcome.FAULTED,
                            RunAdjudication.INFRASTRUCTURE_BLOCKED,
                            0L,
                            0,
                            "Interrupted",
                            "Cancelled");
                }
                return PlaythroughScenarioResult.verifiedVictory(this, 1, 0, "released");
            }
        };
        PlaythroughScenario queued = new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "03-queued-should-not-start";
            }

            @Override
            public String description() {
                return "Should be removed from queue before starting when callback throws";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return PlaythroughMediaMode.SYNTHETIC;
            }

            @Override
            public long seed() {
                return 3L;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) {
                queuedStarted.countDown();
                return PlaythroughScenarioResult.verifiedVictory(this, 1, 0, "should not run");
            }
        };

        assertThatThrownBy(() -> PlaythroughSuiteRunner.run(
                        List.of(first, blocker, queued),
                        CATALOGUE,
                        SEED,
                        tempDir.resolve("callback-boom"),
                        MediaRoots.syntheticOnly(),
                        RunOptions.builder()
                                .concurrencyLimit(new ConcurrencyLimit.Fixed(1))
                                .orderByEstimatedCost(false)
                                .onScenarioComplete(result -> {
                                    if ("01-throws-in-callback".equals(result.scenarioId())) {
                                        try {
                                            assertThat(blockerStarted.await(5, TimeUnit.SECONDS))
                                                    .isTrue();
                                        } catch (InterruptedException ex) {
                                            Thread.currentThread().interrupt();
                                            throw new AssertionError("Interrupted waiting for blocker start", ex);
                                        }
                                        throw new IllegalStateException("Coordinator callback abort");
                                    }
                                })
                                .build()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Coordinator callback abort");
        assertThat(blockerInterrupted.getCount()).isZero();
        assertThat(queuedStarted.getCount()).isEqualTo(1L);
    }

    @Test
    @DisplayName(
            "PairedSeedManifest v2 generates deterministic, unique, excluded-disjoint unsigned 32-bit seeds split into DEVELOPMENT and HELDOUT roles")
    void pairedSeedManifestDeterminismUniquenessBoundsAndJson() throws Exception {
        Set<Long> excluded = Set.of(808L);
        String policySha = "a".repeat(64);
        PairedSeedManifest first = PairedSeedManifest.generate(
                12,
                PairedSeedManifest.DEFAULT_DEVELOPMENT_PREFIX_SIZE,
                PairedSeedManifest.DEFAULT_GENERATOR_SEED,
                excluded,
                "classic-vs-enhanced",
                policySha);
        PairedSeedManifest second = PairedSeedManifest.generate(
                12,
                PairedSeedManifest.DEFAULT_DEVELOPMENT_PREFIX_SIZE,
                PairedSeedManifest.DEFAULT_GENERATOR_SEED,
                excluded,
                "classic-vs-enhanced",
                policySha);

        assertThat(first.manifestVersion())
                .isEqualTo(PairedSeedManifest.MANIFEST_VERSION)
                .isEqualTo(2);
        assertThat(first.generatorSeedHex()).isEqualTo("0x4F50454E5245554E");
        assertThat(first.policyId()).isEqualTo("classic-vs-enhanced");
        assertThat(first.policySourceSha256()).isEqualTo(policySha);
        assertThat(first.samplingProtocol()).isEqualTo(PairedSeedManifest.SAMPLING_PROTOCOL);
        assertThat(first.developmentPrefixSize()).isEqualTo(5);
        assertThat(first.entries()).isEqualTo(second.entries()).hasSize(12);

        Set<Long> uniqueSeeds = new HashSet<>();
        for (int i = 0; i < first.entries().size(); i++) {
            PairedSeedManifest.Entry entry = first.entries().get(i);
            assertThat(entry.index()).isEqualTo(i);
            assertThat(entry.seed()).isBetween(0L, 0xFFFF_FFFFL);
            assertThat(entry.seed()).isNotEqualTo(808L);
            assertThat(entry.seedHex()).isEqualTo(String.format(Locale.ROOT, "0x%08X", entry.seed()));
            assertThat(uniqueSeeds.add(entry.seed())).isTrue();
            assertThat(entry.role()).isEqualTo(i < 5 ? CohortRole.DEVELOPMENT : CohortRole.HELDOUT);
        }

        PairedSeedManifest allHeldout = PairedSeedManifest.generate(4, 0, 99L, Set.of(), "all-heldout", policySha);
        assertThat(allHeldout.entries())
                .extracting(PairedSeedManifest.Entry::role)
                .containsOnly(CohortRole.HELDOUT);

        PairedSeedManifest allDevelopment = PairedSeedManifest.generate(4, 4, 99L, Set.of(), "all-dev", policySha);
        assertThat(allDevelopment.entries())
                .extracting(PairedSeedManifest.Entry::role)
                .containsOnly(CohortRole.DEVELOPMENT);

        Path manifestPath = tempDir.resolve("manifest").resolve("paired-seeds.json");
        first.writeTo(manifestPath);
        String jsonText = Files.readString(manifestPath);
        assertThat(jsonText).isEqualTo(first.toJson());
        var parsed = StrictJson.parseObject(jsonText, JsonBudget.COMMAND_RESPONSE, NullPolicy.FORBID_ALL);
        assertThat(parsed.requireInt("manifestVersion")).isEqualTo(2);
        assertThat(parsed.requireString("generatorSeedHex")).isEqualTo("0x4F50454E5245554E");
        assertThat(parsed.requireString("policyId")).isEqualTo("classic-vs-enhanced");
        assertThat(parsed.requireString("policySourceSha256")).isEqualTo(policySha);
        assertThat(parsed.requireString("samplingProtocol")).isEqualTo(PairedSeedManifest.SAMPLING_PROTOCOL);
        assertThat(parsed.requireInt("developmentPrefixSize")).isEqualTo(5);
        assertThat(parsed.requireObjectList("entries")).hasSize(12);

        assertThatThrownBy(() -> PairedSeedManifest.generate(0, 0, 1L, Set.of(), "policy", policySha))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PairedSeedManifest.generate(3, 4, 1L, Set.of(), "policy", policySha))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PairedSeedManifest.generate(3, 1, 1L, Set.of(), "  ", policySha))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PairedSeedManifest.generate(3, 1, 1L, Set.of(-5L), "policy", policySha))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PairedSeedManifest.generate(3, 1, 1L, Set.of(0x1_0000_0000L), "policy", policySha))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static PlaythroughScenario weightedSynthetic(String id, long seed, int weight, List<String> launchOrder) {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return id;
            }

            @Override
            public String description() {
                return "Weighted synthetic scenario " + id;
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return PlaythroughMediaMode.SYNTHETIC;
            }

            @Override
            public long seed() {
                return seed;
            }

            @Override
            public int estimatedCostWeight() {
                return weight;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) {
                launchOrder.add(id);
                return PlaythroughScenarioResult.verifiedVictory(this, 1, 0, "OK");
            }
        };
    }

    private static PlaythroughScenario simpleSynthetic(String id, long seed) {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return id;
            }

            @Override
            public String description() {
                return "Simple synthetic scenario " + id;
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return PlaythroughMediaMode.SYNTHETIC;
            }

            @Override
            public long seed() {
                return seed;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) {
                return PlaythroughScenarioResult.verifiedVictory(this, 1, 0, "OK");
            }
        };
    }
}
