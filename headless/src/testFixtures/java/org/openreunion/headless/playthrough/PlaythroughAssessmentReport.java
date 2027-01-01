package org.openreunion.headless.playthrough;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.openreunion.collections.UnmodifiableEnumMap;
import org.openreunion.io.json.StrictJson;

/**
 * Single aggregated assessment report produced by {@link PlaythroughSuiteRunner}.
 *
 * <p>Results are always ordered deterministically by canonical {@link PlaythroughScenarioResult#scenarioId()},
 * independent of concurrent worker completion order. {@link #allPassed()} returns {@code true} strictly when every
 * non-skipped scenario achieves {@link RunAdjudication#VERIFIED_VICTORY}.
 */
public final class PlaythroughAssessmentReport {
    private final String concurrencySetting;
    private final int effectiveWorkerCount;
    private final long wallClockMillis;
    private final long summedScenarioMillis;
    private final List<PlaythroughScenarioResult> results;
    private final Map<ExecutionOutcome, Long> outcomeCounts;
    private final Map<RunAdjudication, Long> adjudicationCounts;

    PlaythroughAssessmentReport(
            String concurrencySetting,
            int effectiveWorkerCount,
            long wallClockMillis,
            long summedScenarioMillis,
            List<PlaythroughScenarioResult> results) {
        this.concurrencySetting = Objects.requireNonNull(concurrencySetting, "concurrencySetting");
        this.effectiveWorkerCount = effectiveWorkerCount;
        this.wallClockMillis = Math.max(0L, wallClockMillis);
        this.summedScenarioMillis = Math.max(0L, summedScenarioMillis);
        this.results = Objects.requireNonNull(results, "results").stream()
                .sorted(Comparator.comparing(PlaythroughScenarioResult::scenarioId))
                .toList();
        var outcomes = new EnumMap<ExecutionOutcome, Long>(ExecutionOutcome.class);
        var adjudications = new EnumMap<RunAdjudication, Long>(RunAdjudication.class);
        for (ExecutionOutcome o : ExecutionOutcome.values()) {
            outcomes.put(o, 0L);
        }
        for (RunAdjudication a : RunAdjudication.values()) {
            adjudications.put(a, 0L);
        }
        for (PlaythroughScenarioResult r : this.results) {
            outcomes.merge(r.outcome(), 1L, Long::sum);
            adjudications.merge(r.adjudication(), 1L, Long::sum);
        }
        this.outcomeCounts = UnmodifiableEnumMap.copyOf(ExecutionOutcome.class, outcomes);
        this.adjudicationCounts = UnmodifiableEnumMap.copyOf(RunAdjudication.class, adjudications);
    }

    /** Returns the requested concurrency configuration label (for example {@code auto} or {@code fixed(4)}). */
    public String concurrencySetting() {
        return concurrencySetting;
    }

    /** Returns the bounded worker thread count used to execute this batch. */
    public int effectiveWorkerCount() {
        return effectiveWorkerCount;
    }

    /** Returns the elapsed wall-clock duration of the batch in milliseconds. */
    public long wallClockMillis() {
        return wallClockMillis;
    }

    /** Returns the sum of individual scenario elapsed durations in milliseconds across all workers. */
    public long summedScenarioMillis() {
        return summedScenarioMillis;
    }

    /** Returns the ratio of summed scenario time to wall-clock duration (or {@code 1.0} when wall time is zero). */
    public double parallelSpeedupRatio() {
        return wallClockMillis > 0L ? (double) summedScenarioMillis / wallClockMillis : 1.0;
    }

    /** Returns all scenario verdicts sorted canonically by {@link PlaythroughScenarioResult#scenarioId()}. */
    public List<PlaythroughScenarioResult> results() {
        return results;
    }

    /** Returns the immutable count map indexed by {@link ExecutionOutcome}. */
    public Map<ExecutionOutcome, Long> outcomeCounts() {
        return outcomeCounts;
    }

    /** Returns the immutable count map indexed by {@link RunAdjudication}. */
    public Map<RunAdjudication, Long> adjudicationCounts() {
        return adjudicationCounts;
    }

    /** Returns the number of scenarios recorded with {@code outcome}. */
    public long countByOutcome(ExecutionOutcome outcome) {
        Objects.requireNonNull(outcome, "outcome");
        return outcomeCounts.getOrDefault(outcome, 0L);
    }

    /** Returns the number of scenarios recorded with {@code adjudication}. */
    public long countByAdjudication(RunAdjudication adjudication) {
        Objects.requireNonNull(adjudication, "adjudication");
        return adjudicationCounts.getOrDefault(adjudication, 0L);
    }

    /** Returns the number of scenarios that achieved {@link RunAdjudication#VERIFIED_VICTORY}. */
    public long passedCount() {
        return countByAdjudication(RunAdjudication.VERIFIED_VICTORY);
    }

    /** Returns the number of non-skipped scenarios that did not achieve {@link RunAdjudication#VERIFIED_VICTORY}. */
    public long failedCount() {
        return results.stream()
                .filter(r ->
                        r.outcome() != ExecutionOutcome.SKIPPED && r.adjudication() != RunAdjudication.VERIFIED_VICTORY)
                .count();
    }

    /** Returns the number of scenarios skipped because external media roots were unavailable. */
    public long skippedCount() {
        return countByOutcome(ExecutionOutcome.SKIPPED);
    }

    /**
     * Returns {@code true} strictly when every non-skipped scenario achieved {@link RunAdjudication#VERIFIED_VICTORY}
     * (never allowing {@link RunAdjudication#INVARIANT_CLEAN_DEFEAT} or {@link RunAdjudication#UNADJUDICATED_ANOMALY}
     * to pass).
     */
    public boolean allPassed() {
        return failedCount() == 0L;
    }

    /**
     * Writes UTF-8 {@code <baseName>.json} and {@code <baseName>.md} report artefacts under {@code outputDir}, creating
     * {@code outputDir} if absent.
     *
     * @throws IllegalArgumentException if {@code baseName} is blank, padded with whitespace, or contains path
     *     separators
     */
    public void writeReportFiles(Path outputDir, String baseName) {
        Objects.requireNonNull(outputDir, "outputDir");
        Objects.requireNonNull(baseName, "baseName");
        String trimmed = baseName.strip();
        if (trimmed.isEmpty()
                || ".".equals(trimmed)
                || "..".equals(trimmed)
                || trimmed.indexOf('/') >= 0
                || trimmed.indexOf('\\') >= 0
                || trimmed.indexOf(':') >= 0
                || trimmed.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Invalid report baseName: '" + baseName + "'");
        }
        if (!trimmed.equals(baseName)) {
            throw new IllegalArgumentException(
                    "Report baseName must not have leading or trailing whitespace: '" + baseName + "'");
        }
        try {
            Files.createDirectories(outputDir);
            Files.writeString(outputDir.resolve(baseName + ".json"), toJsonReport(), StandardCharsets.UTF_8);
            Files.writeString(outputDir.resolve(baseName + ".md"), toMarkdownSummary(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed writing playthrough assessment reports to " + outputDir, ex);
        }
    }

    /** Renders a deterministic Markdown table summarising every scenario and aggregate timings. */
    public String toMarkdownSummary() {
        var sb = new StringBuilder();
        sb.append("Playthrough Assessment Report (")
                .append("requested=")
                .append(concurrencySetting)
                .append(", workers=")
                .append(effectiveWorkerCount)
                .append(", passed=")
                .append(passedCount())
                .append(", failed=")
                .append(failedCount())
                .append(", skipped=")
                .append(skippedCount())
                .append(", wallMs=")
                .append(wallClockMillis)
                .append(", scenarioMs=")
                .append(summedScenarioMillis)
                .append(")\n");
        sb.append(
                "| Scenario | Outcome | Adjudication | Edition | Commands | Checkpoints | Worker | Elapsed (ms) | Summary |\n");
        sb.append("| --- | --- | --- | --- | --- | --- | --- | --- | --- |\n");
        for (PlaythroughScenarioResult r : results) {
            String note = r.outcome() != ExecutionOutcome.VICTORY
                            && r.outcome() != ExecutionOutcome.SKIPPED
                            && !r.failureDetail().isEmpty()
                    ? r.failureDetail()
                    : r.summary();
            sb.append("| ")
                    .append(r.scenarioId())
                    .append(" | ")
                    .append(r.outcome())
                    .append(" | ")
                    .append(r.adjudication())
                    .append(" | ")
                    .append(r.mediaMode())
                    .append(" | ")
                    .append(r.commandsExecuted())
                    .append(" | ")
                    .append(r.checkpointsVerified())
                    .append(" | ")
                    .append(r.workerThread())
                    .append(" | ")
                    .append(r.elapsedMillis())
                    .append(" | ")
                    .append(note.replace("|", "\\|").replace('\n', ' '))
                    .append(" |\n");
        }
        return sb.toString();
    }

    /** Encodes the canonical assessment report as compact JSON via {@link StrictJson}. */
    public String toJsonReport() {
        var dtos = results.stream()
                .map(r -> new ScenarioResultDto(
                        r.scenarioId(),
                        r.description(),
                        r.outcome().name(),
                        r.adjudication().name(),
                        r.mediaMode().name(),
                        r.seed(),
                        r.commandsExecuted(),
                        r.stepsExecuted(),
                        r.checkpointsVerified(),
                        r.elapsedMillis(),
                        r.workerThread(),
                        r.summary(),
                        r.failureDetail().isEmpty() ? null : r.failureDetail()))
                .toList();
        var reportDto = new ReportDto(
                concurrencySetting,
                effectiveWorkerCount,
                passedCount(),
                failedCount(),
                skippedCount(),
                wallClockMillis,
                summedScenarioMillis,
                dtos);
        return StrictJson.writeCompactJson(reportDto);
    }

    private record ReportDto(
            String concurrencySetting,
            int effectiveWorkerCount,
            long passedCount,
            long failedCount,
            long skippedCount,
            long wallClockMillis,
            long summedScenarioMillis,
            List<ScenarioResultDto> scenarios) {}

    private record ScenarioResultDto(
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
            String failureDetail) {}
}
