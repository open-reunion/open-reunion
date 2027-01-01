package org.openreunion.headless.playthrough;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.function.Consumer;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.headless.playthrough.PlaythroughScenarioContext.MediaBinding;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.json.StrictJson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Coordinates isolated single-scenario playthrough execution across a configurable bounded thread pool and aggregates
 * all verdicts into one deterministically ordered {@link PlaythroughAssessmentReport}.
 */
public final class PlaythroughSuiteRunner {
    public static final String MAX_CONCURRENCY_PROPERTY = "openreunion.playthrough.maxConcurrency";

    private static final Logger LOG = LoggerFactory.getLogger(PlaythroughSuiteRunner.class);

    private PlaythroughSuiteRunner() {}

    /** Concurrency cap configured for a playthrough batch. */
    public sealed interface ConcurrencyLimit
            permits ConcurrencyLimit.Auto, ConcurrencyLimit.FullThroughput, ConcurrencyLimit.Fixed {
        /**
         * Uses an automatic CPU-budgeted worker cap (three-eighths of logical processors clamped to {@code 2..16}, or
         * {@code 1} on single-CPU hosts), bounded by scenario count.
         */
        record Auto() implements ConcurrencyLimit {}

        /**
         * Uses all reported logical processors clamped to {@code 1..64} for dedicated throughput-oriented runs, bounded
         * by scenario count.
         */
        record FullThroughput() implements ConcurrencyLimit {}

        /** Uses at most {@code maxWorkers} concurrent scenario workers ({@code 1} forces sequential execution). */
        record Fixed(int maxWorkers) implements ConcurrencyLimit {
            public Fixed {
                if (maxWorkers < 1) {
                    throw new IllegalArgumentException("maxWorkers must be >= 1, got " + maxWorkers);
                }
            }
        }
    }

    /** Immutable execution options controlling concurrency, scheduling order, callbacks, and failure diagnostics. */
    public static final class RunOptions {
        private static final Consumer<PlaythroughScenarioResult> NO_OP_CALLBACK = _ -> {};

        private final ConcurrencyLimit concurrencyLimit;
        private final boolean orderByEstimatedCost;
        private final Consumer<PlaythroughScenarioResult> onScenarioComplete;
        private final Optional<Path> failureDiagnosticsDir;

        private RunOptions(
                ConcurrencyLimit concurrencyLimit,
                boolean orderByEstimatedCost,
                Consumer<PlaythroughScenarioResult> onScenarioComplete,
                Optional<Path> failureDiagnosticsDir) {
            this.concurrencyLimit = Objects.requireNonNull(concurrencyLimit, "concurrencyLimit");
            this.orderByEstimatedCost = orderByEstimatedCost;
            this.onScenarioComplete = Objects.requireNonNull(onScenarioComplete, "onScenarioComplete");
            this.failureDiagnosticsDir = Objects.requireNonNull(failureDiagnosticsDir, "failureDiagnosticsDir");
        }

        /** Returns a new builder initialised with repository defaults. */
        public static Builder builder() {
            return new Builder();
        }

        /** Returns default options resolving concurrency from {@value #MAX_CONCURRENCY_PROPERTY}. */
        public static RunOptions defaults() {
            return builder().build();
        }

        /** Returns the configured worker concurrency cap. */
        public ConcurrencyLimit concurrencyLimit() {
            return concurrencyLimit;
        }

        /**
         * Returns whether submission order is sorted descending by {@link PlaythroughScenario#estimatedCostWeight()}.
         */
        public boolean orderByEstimatedCost() {
            return orderByEstimatedCost;
        }

        /** Returns the callback invoked on the coordinator thread as each scenario finishes. */
        public Consumer<PlaythroughScenarioResult> onScenarioComplete() {
            return onScenarioComplete;
        }

        /** Returns the optional directory where per-failure JSON diagnostic bundles are persisted immediately. */
        public Optional<Path> failureDiagnosticsDir() {
            return failureDiagnosticsDir;
        }

        /** Mutable builder for {@link RunOptions}. */
        public static final class Builder {
            private ConcurrencyLimit concurrencyLimit;
            private boolean orderByEstimatedCost;
            private Consumer<PlaythroughScenarioResult> onScenarioComplete = NO_OP_CALLBACK;
            private Optional<Path> failureDiagnosticsDir = Optional.empty();

            private Builder() {}

            /** Sets the worker concurrency cap. */
            public Builder concurrencyLimit(ConcurrencyLimit concurrencyLimit) {
                this.concurrencyLimit = Objects.requireNonNull(concurrencyLimit, "concurrencyLimit");
                return this;
            }

            /** Enables or disables Longest-Processing-Time submission ordering. */
            public Builder orderByEstimatedCost(boolean orderByEstimatedCost) {
                this.orderByEstimatedCost = orderByEstimatedCost;
                return this;
            }

            /** Sets the completion callback invoked on the coordinator thread for each finished scenario. */
            public Builder onScenarioComplete(Consumer<PlaythroughScenarioResult> onScenarioComplete) {
                this.onScenarioComplete = Objects.requireNonNull(onScenarioComplete, "onScenarioComplete");
                return this;
            }

            /** Sets the directory where per-failure JSON diagnostic bundles are written immediately. */
            public Builder failureDiagnosticsDir(Path failureDiagnosticsDir) {
                this.failureDiagnosticsDir =
                        Optional.of(Objects.requireNonNull(failureDiagnosticsDir, "failureDiagnosticsDir"));
                return this;
            }

            /** Sets the optional directory where per-failure JSON diagnostic bundles are written immediately. */
            public Builder failureDiagnosticsDir(Optional<Path> failureDiagnosticsDir) {
                this.failureDiagnosticsDir = Objects.requireNonNull(failureDiagnosticsDir, "failureDiagnosticsDir");
                return this;
            }

            /** Builds an immutable {@link RunOptions} instance. */
            public RunOptions build() {
                ConcurrencyLimit resolvedLimit =
                        concurrencyLimit != null ? concurrencyLimit : resolveMaxConcurrencyFromSystemProperty();
                return new RunOptions(resolvedLimit, orderByEstimatedCost, onScenarioComplete, failureDiagnosticsDir);
            }
        }
    }

    /** Optional read-only original or procedural-synthetic media roots available to scenarios in a suite run. */
    public static final class MediaRoots {
        /** Media root presence state without null fields. */
        public sealed interface MediaRoot permits MediaRoot.Unavailable, MediaRoot.Directory {
            /** Media root is absent in this environment. */
            record Unavailable() implements MediaRoot {}

            /** Verified directory path containing an original edition tree. */
            record Directory(Path path) implements MediaRoot {
                public Directory {
                    Objects.requireNonNull(path, "path");
                }
            }
        }

        private final MediaRoot floppy;
        private final MediaRoot englishCd;
        private final ProceduralSyntheticMediaFixture.MaterialisedFixture proceduralFixture;

        public MediaRoots(MediaRoot floppy, MediaRoot englishCd) {
            this(floppy, englishCd, null);
        }

        private MediaRoots(
                MediaRoot floppy,
                MediaRoot englishCd,
                ProceduralSyntheticMediaFixture.MaterialisedFixture proceduralFixture) {
            this.floppy = Objects.requireNonNull(floppy, "floppy");
            this.englishCd = Objects.requireNonNull(englishCd, "englishCd");
            this.proceduralFixture = proceduralFixture;
        }

        /** Returns the configured Floppy media root. */
        public MediaRoot floppy() {
            return floppy;
        }

        /** Returns the configured Official English CD media root. */
        public MediaRoot englishCd() {
            return englishCd;
        }

        /** Returns the pre-materialised procedural-synthetic fixture if configured. */
        public Optional<ProceduralSyntheticMediaFixture.MaterialisedFixture> proceduralFixture() {
            return Optional.ofNullable(proceduralFixture);
        }

        /** Returns a copy with the given materialised procedural-synthetic fixture attached. */
        public MediaRoots withProceduralFixture(ProceduralSyntheticMediaFixture.MaterialisedFixture fixture) {
            Objects.requireNonNull(fixture, "fixture");
            return new MediaRoots(floppy, englishCd, fixture);
        }

        /** Creates media roots for pure synthetic scenarios with no original media directories. */
        public static MediaRoots syntheticOnly() {
            return new MediaRoots(new MediaRoot.Unavailable(), new MediaRoot.Unavailable());
        }

        /** Creates media roots with only Floppy checked for availability. */
        public static MediaRoots floppyOnly(Path floppyDir) {
            Objects.requireNonNull(floppyDir, "floppyDir");
            MediaRoot floppyRoot =
                    Files.isDirectory(floppyDir) ? new MediaRoot.Directory(floppyDir) : new MediaRoot.Unavailable();
            return new MediaRoots(floppyRoot, new MediaRoot.Unavailable());
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof MediaRoots that
                    && floppy.equals(that.floppy)
                    && englishCd.equals(that.englishCd)
                    && Objects.equals(proceduralFixture, that.proceduralFixture);
        }

        @Override
        public int hashCode() {
            return Objects.hash(floppy, englishCd, proceduralFixture);
        }

        @Override
        public String toString() {
            return "MediaRoots[floppy=" + floppy + ", englishCd=" + englishCd + ", procedural="
                    + (proceduralFixture != null) + "]";
        }
    }

    /**
     * Parses {@value #MAX_CONCURRENCY_PROPERTY} when set, or returns {@link ConcurrencyLimit.Auto} when unset.
     *
     * @throws IllegalArgumentException if the property is blank, unrecognised, non-numeric, or less than {@code 1}
     */
    public static ConcurrencyLimit resolveMaxConcurrencyFromSystemProperty() {
        return resolveMaxConcurrencyFromSystemProperty(new ConcurrencyLimit.Auto());
    }

    /**
     * Parses {@value #MAX_CONCURRENCY_PROPERTY} when set, accepting {@code auto}, {@code full} (case-insensitive), or a
     * positive integer, or returns {@code defaultWhenUnset} when unset.
     *
     * @throws IllegalArgumentException if the property is blank, unrecognised, non-numeric, or less than {@code 1}
     */
    public static ConcurrencyLimit resolveMaxConcurrencyFromSystemProperty(ConcurrencyLimit defaultWhenUnset) {
        Objects.requireNonNull(defaultWhenUnset, "defaultWhenUnset");
        String raw = System.getProperty(MAX_CONCURRENCY_PROPERTY);
        if (raw == null) {
            return defaultWhenUnset;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(MAX_CONCURRENCY_PROPERTY
                    + " must be 'auto', 'full', or a positive integer when provided, got blank");
        }
        if ("auto".equalsIgnoreCase(trimmed)) {
            return new ConcurrencyLimit.Auto();
        }
        if ("full".equalsIgnoreCase(trimmed)) {
            return new ConcurrencyLimit.FullThroughput();
        }
        int parsed;
        try {
            parsed = Integer.parseInt(trimmed);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(
                    MAX_CONCURRENCY_PROPERTY + " must be 'auto', 'full', or a positive integer, got '" + raw + "'", ex);
        }
        return new ConcurrencyLimit.Fixed(parsed);
    }

    /** Computes the default worker budget for {@link ConcurrencyLimit.Auto} from reported logical CPUs. */
    static int resolveAutoWorkerCap(int availableProcessors) {
        if (availableProcessors <= 1) {
            return 1;
        }
        int scaled = Math.clamp(((availableProcessors * 3L) + 4L) / 8L, 2, 16);
        return Math.min(availableProcessors, scaled);
    }

    /** Computes the dedicated throughput worker cap for {@link ConcurrencyLimit.FullThroughput}. */
    static int resolveFullThroughputWorkerCap(int availableProcessors) {
        return Math.clamp(availableProcessors, 1, 64);
    }

    /** Runs {@code scenarios} honouring {@value #MAX_CONCURRENCY_PROPERTY}. */
    public static PlaythroughAssessmentReport run(
            List<PlaythroughScenario> scenarios,
            DefinitionCatalogue catalogue,
            NewGameSeed seed,
            Path runRoot,
            MediaRoots mediaRoots) {
        return run(scenarios, catalogue, seed, runRoot, mediaRoots, RunOptions.defaults());
    }

    /**
     * Runs {@code scenarios} concurrently up to {@code limit}, isolating per-scenario directories and catching failures
     * per worker into one deterministically sorted {@link PlaythroughAssessmentReport}.
     */
    public static PlaythroughAssessmentReport run(
            List<PlaythroughScenario> scenarios,
            DefinitionCatalogue catalogue,
            NewGameSeed seed,
            Path runRoot,
            MediaRoots mediaRoots,
            ConcurrencyLimit limit) {
        Objects.requireNonNull(limit, "limit");
        return run(
                scenarios,
                catalogue,
                seed,
                runRoot,
                mediaRoots,
                RunOptions.builder().concurrencyLimit(limit).build());
    }

    /**
     * Runs {@code scenarios} according to {@code options}, collecting completions via
     * {@link ExecutorCompletionService}, persisting optional per-failure diagnostics immediately, and returning one
     * canonically sorted {@link PlaythroughAssessmentReport}.
     */
    public static PlaythroughAssessmentReport run(
            List<PlaythroughScenario> scenarios,
            DefinitionCatalogue catalogue,
            NewGameSeed seed,
            Path runRoot,
            MediaRoots mediaRoots,
            RunOptions options) {
        Objects.requireNonNull(scenarios, "scenarios");
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(seed, "seed");
        Objects.requireNonNull(runRoot, "runRoot");
        Objects.requireNonNull(mediaRoots, "mediaRoots");
        Objects.requireNonNull(options, "options");

        validateUniqueIds(scenarios);
        ConcurrencyLimit limit = options.concurrencyLimit();
        String concurrencyLabel = switch (limit) {
            case ConcurrencyLimit.Auto() -> "auto";
            case ConcurrencyLimit.FullThroughput() -> "full";
            case ConcurrencyLimit.Fixed(int maxWorkers) -> "fixed(" + maxWorkers + ")";
        };
        if (scenarios.isEmpty()) {
            return new PlaythroughAssessmentReport(concurrencyLabel, 0, 0L, 0L, List.of());
        }

        List<PlaythroughScenario> orderedScenarios = options.orderByEstimatedCost()
                ? scenarios.stream()
                        .sorted(Comparator.comparingInt(PlaythroughScenario::estimatedCostWeight)
                                .reversed()
                                .thenComparing(PlaythroughScenario::scenarioId))
                        .toList()
                : List.copyOf(scenarios);

        int requestedBound = switch (limit) {
            case ConcurrencyLimit.Auto() ->
                resolveAutoWorkerCap(Runtime.getRuntime().availableProcessors());
            case ConcurrencyLimit.FullThroughput() ->
                resolveFullThroughputWorkerCap(Runtime.getRuntime().availableProcessors());
            case ConcurrencyLimit.Fixed(int maxWorkers) -> maxWorkers;
        };
        int effectiveWorkers = Math.max(1, Math.min(orderedScenarios.size(), requestedBound));

        try {
            Files.createDirectories(runRoot);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed creating playthrough run root " + runRoot, ex);
        }

        // Materialise procedural-synthetic media once on the coordinator thread before worker submission so
        // concurrent workers never race writing the shared fallback directory.
        MediaRoots effectiveMediaRoots = mediaRoots;
        if (mediaRoots.proceduralFixture().isEmpty()
                && orderedScenarios.stream()
                        .anyMatch(s -> s.mediaMode() == PlaythroughMediaMode.PROCEDURAL_SYNTHETIC)) {
            var fixture = ProceduralSyntheticMediaFixture.materialise(
                    runRoot.resolve("_procedural-synthetic-media"), catalogue);
            effectiveMediaRoots = mediaRoots.withProceduralFixture(fixture);
        }
        final MediaRoots workerMediaRoots = effectiveMediaRoots;

        long suiteStartNanos = System.nanoTime();
        List<PlaythroughScenarioResult> collected = new ArrayList<>(orderedScenarios.size());
        ThreadFactory factory =
                Thread.ofPlatform().name("playthrough-worker-", 1).factory();
        try (ExecutorService pool = Executors.newFixedThreadPool(effectiveWorkers, factory)) {
            var completionService = new ExecutorCompletionService<PlaythroughScenarioResult>(pool);
            Map<Future<PlaythroughScenarioResult>, PlaythroughScenario> scenarioByFuture =
                    new IdentityHashMap<>(orderedScenarios.size());
            try {
                for (PlaythroughScenario scenario : orderedScenarios) {
                    Future<PlaythroughScenarioResult> future = completionService.submit(
                            () -> runIsolatedScenario(scenario, catalogue, seed, runRoot, workerMediaRoots));
                    scenarioByFuture.put(future, scenario);
                }
                for (int i = 0; i < orderedScenarios.size(); i++) {
                    Future<PlaythroughScenarioResult> completed;
                    try {
                        completed = completionService.take();
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("Interrupted waiting for playthrough scenario completion", ex);
                    }
                    PlaythroughScenario scenario = scenarioByFuture.remove(completed);
                    PlaythroughScenarioResult result;
                    try {
                        result = completed.get();
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(
                                "Interrupted waiting for playthrough scenario " + scenario.scenarioId(), ex);
                    } catch (ExecutionException ex) {
                        Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                        if (cause instanceof VirtualMachineError vmError) {
                            throw vmError;
                        }
                        result = PlaythroughScenarioResult.adjudicated(
                                scenario,
                                ExecutionOutcome.FAULTED,
                                RunAdjudication.ENGINE_DEFECT,
                                0L,
                                0,
                                0L,
                                "playthrough-coordinator",
                                "Unexpected worker execution error",
                                formatFailureDetail(cause),
                                cause);
                    }
                    if (result.outcome() != ExecutionOutcome.VICTORY
                            && result.outcome() != ExecutionOutcome.SKIPPED
                            && options.failureDiagnosticsDir().isPresent()) {
                        writeFailureDiagnostic(options.failureDiagnosticsDir().get(), result);
                    }
                    options.onScenarioComplete().accept(result);
                    collected.add(result);
                }
            } catch (Throwable ex) {
                pool.shutdownNow();
                throw ex;
            }
        }
        long wallMillis = (System.nanoTime() - suiteStartNanos) / 1_000_000L;
        long summedScenarioMillis = collected.stream()
                .mapToLong(PlaythroughScenarioResult::elapsedMillis)
                .sum();
        return new PlaythroughAssessmentReport(
                concurrencyLabel, effectiveWorkers, wallMillis, summedScenarioMillis, collected);
    }

    private static void writeFailureDiagnostic(Path diagnosticsDir, PlaythroughScenarioResult result) {
        String fileName = "failure-" + PlaythroughScenarioContext.sanitiseSegment(result.scenarioId()) + ".json";
        Path target = diagnosticsDir.resolve(fileName);
        FailureCauseDto causeDto = result.failureCause()
                .map(cause -> new FailureCauseDto(
                        cause.getClass().getName(),
                        cause.getMessage() != null ? cause.getMessage() : "",
                        renderStackTrace(cause)))
                .orElse(null);
        var dto = new FailureDiagnosticDto(
                result.scenarioId(),
                result.description(),
                result.outcome().name(),
                result.adjudication().name(),
                result.mediaMode().name(),
                result.seed(),
                result.commandsExecuted(),
                result.stepsExecuted(),
                result.checkpointsVerified(),
                result.elapsedMillis(),
                result.workerThread(),
                result.summary(),
                result.failureDetail(),
                causeDto);
        try {
            Files.createDirectories(diagnosticsDir);
            Files.writeString(target, StrictJson.writeCompactJson(dto), StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException ex) {
            LOG.error(
                    "Failed writing failure diagnostic bundle for scenario {} to {}", result.scenarioId(), target, ex);
        }
    }

    private static String formatFailureDetail(Throwable cause) {
        String message = cause.getMessage();
        return message != null && !message.isBlank()
                ? cause.getClass().getSimpleName() + ": " + message
                : cause.getClass().getSimpleName();
    }

    private static String renderStackTrace(Throwable cause) {
        var buffer = new StringWriter();
        try (var printer = new PrintWriter(buffer)) {
            cause.printStackTrace(printer);
        }
        return buffer.toString();
    }

    private record FailureDiagnosticDto(
            String scenarioId,
            String description,
            String outcome,
            String adjudication,
            String mediaMode,
            long seed,
            long commandsExecuted,
            int stepsExecuted,
            int checkpointsVerified,
            long elapsedMillis,
            String workerThread,
            String summary,
            String failureDetail,
            FailureCauseDto failureCause) {}

    private record FailureCauseDto(String type, String message, String stackTrace) {}

    private static PlaythroughScenarioResult runIsolatedScenario(
            PlaythroughScenario scenario,
            DefinitionCatalogue catalogue,
            NewGameSeed seed,
            Path runRoot,
            MediaRoots mediaRoots) {
        String threadName = Thread.currentThread().getName();
        long startNanos = System.nanoTime();
        Optional<String> missingReason = missingMediaReason(scenario.mediaMode(), mediaRoots);
        if (missingReason.isPresent()) {
            return PlaythroughScenarioResult.skipped(scenario, 0L, threadName, missingReason.get());
        }
        MediaBinding binding = createMediaBinding(scenario.mediaMode(), mediaRoots, catalogue, runRoot);

        Path scenarioDir = runRoot.resolve(PlaythroughScenarioContext.sanitiseSegment(scenario.scenarioId()));
        Path workDir = scenarioDir.resolve("work");
        Path saveDir = scenarioDir.resolve("saves");
        try {
            Files.createDirectories(workDir);
            Files.createDirectories(saveDir);
        } catch (IOException ex) {
            long elapsed = (System.nanoTime() - startNanos) / 1_000_000L;
            return PlaythroughScenarioResult.adjudicated(
                    scenario,
                    ExecutionOutcome.FAULTED,
                    RunAdjudication.INFRASTRUCTURE_BLOCKED,
                    0L,
                    0,
                    elapsed,
                    threadName,
                    "Failed creating scenario directory",
                    ex.getMessage(),
                    ex);
        }

        var context = new PlaythroughScenarioContext(catalogue, seed, workDir, saveDir, binding);
        try {
            PlaythroughScenarioResult result = Objects.requireNonNull(
                    scenario.execute(context), "Scenario returned null result: " + scenario.scenarioId());
            long elapsed = (System.nanoTime() - startNanos) / 1_000_000L;
            return result.withTimingAndThread(elapsed, threadName);
        } catch (InterruptedException ex) {
            long elapsed = (System.nanoTime() - startNanos) / 1_000_000L;
            return PlaythroughScenarioResult.adjudicated(
                    scenario,
                    ExecutionOutcome.FAULTED,
                    RunAdjudication.INFRASTRUCTURE_BLOCKED,
                    0L,
                    0,
                    elapsed,
                    threadName,
                    "Scenario interrupted",
                    formatFailureDetail(ex),
                    ex);
        } catch (AssertionError | Exception ex) {
            long elapsed = (System.nanoTime() - startNanos) / 1_000_000L;
            String detail =
                    ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
            return PlaythroughScenarioResult.adjudicated(
                    scenario,
                    ExecutionOutcome.FAULTED,
                    RunAdjudication.ENGINE_DEFECT,
                    0L,
                    0,
                    elapsed,
                    threadName,
                    "Scenario threw " + ex.getClass().getSimpleName(),
                    detail,
                    ex);
        } finally {
            // Clear pooled worker interrupt flag so subsequent scenarios never inherit stale interruption state.
            Thread.interrupted();
        }
    }

    private static Optional<String> missingMediaReason(PlaythroughMediaMode mode, MediaRoots mediaRoots) {
        return switch (mode) {
            case SYNTHETIC, PROCEDURAL_SYNTHETIC -> Optional.empty();
            case FLOPPY ->
                mediaRoots.floppy() instanceof MediaRoots.MediaRoot.Directory
                        ? Optional.empty()
                        : Optional.of("Original Floppy media directory is unavailable");
            case ENGLISH_CD ->
                mediaRoots.englishCd() instanceof MediaRoots.MediaRoot.Directory
                        ? Optional.empty()
                        : Optional.of("Official English CD media directory is unavailable");
            case DUAL_EDITION ->
                (mediaRoots.floppy() instanceof MediaRoots.MediaRoot.Directory
                                && mediaRoots.englishCd() instanceof MediaRoots.MediaRoot.Directory)
                        ? Optional.empty()
                        : Optional.of(
                                "Dual-edition verification requires both Floppy and Official English CD directories");
        };
    }

    private static MediaBinding createMediaBinding(
            PlaythroughMediaMode mode, MediaRoots mediaRoots, DefinitionCatalogue catalogue, Path runRoot) {
        return switch (mode) {
            case SYNTHETIC -> new MediaBinding.Synthetic();
            case PROCEDURAL_SYNTHETIC -> {
                var fixture = mediaRoots
                        .proceduralFixture()
                        .orElseThrow(() -> new IllegalStateException(
                                "Procedural-synthetic fixture was not materialised before worker execution"));
                yield new MediaBinding.ProceduralSynthetic(
                        fixture.rootDir(), fixture.recipe(), fixture.admittedMediaDigest());
            }
            case FLOPPY ->
                new MediaBinding.AdmittedDirectory(
                        ((MediaRoots.MediaRoot.Directory) mediaRoots.floppy()).path(), PlaythroughMediaMode.FLOPPY);
            case ENGLISH_CD ->
                new MediaBinding.AdmittedDirectory(
                        ((MediaRoots.MediaRoot.Directory) mediaRoots.englishCd()).path(),
                        PlaythroughMediaMode.ENGLISH_CD);
            case DUAL_EDITION ->
                new MediaBinding.DualDirectories(
                        ((MediaRoots.MediaRoot.Directory) mediaRoots.floppy()).path(),
                        ((MediaRoots.MediaRoot.Directory) mediaRoots.englishCd()).path());
        };
    }

    private static void validateUniqueIds(List<PlaythroughScenario> scenarios) {
        Set<String> seenIds = new HashSet<>();
        Set<String> seenSegments = new HashSet<>();
        for (PlaythroughScenario scenario : scenarios) {
            Objects.requireNonNull(scenario, "scenario");
            String id = Objects.requireNonNull(scenario.scenarioId(), "scenarioId");
            if (id.isBlank()) {
                throw new IllegalArgumentException("scenarioId must not be blank");
            }
            if (!seenIds.add(id)) {
                throw new IllegalArgumentException("Duplicate scenarioId: " + id);
            }
            String segment = PlaythroughScenarioContext.sanitiseSegment(id);
            if (!seenSegments.add(segment)) {
                throw new IllegalArgumentException(
                        "Sanitised directory collision for scenarioId '" + id + "' (segment '" + segment + "')");
            }
        }
    }
}
