package org.openreunion.headless.playthrough;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.openreunion.io.json.StrictJson;

/**
 * Single aggregated assessment report produced by {@link PlaythroughSuiteRunner}.
 *
 * <p>Results are always ordered deterministically by canonical {@link PlaythroughScenarioResult#scenarioId()},
 * independent of concurrent worker completion order.
 */
public final class PlaythroughAssessmentReport {
    private final String concurrencySetting;
    private final int effectiveWorkerCount;
    private final long wallClockMillis;
    private final long summedScenarioMillis;
    private final List<PlaythroughScenarioResult> results;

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

    /** Returns the number of scenarios recorded with {@code classification}. */
    public long countByClassification(PlaythroughClassification classification) {
        Objects.requireNonNull(classification, "classification");
        return results.stream()
                .filter(r -> r.classification() == classification)
                .count();
    }

    /** Returns the number of scenarios that finished with {@link PlaythroughStatus#PASSED}. */
    public long passedCount() {
        return results.stream()
                .filter(r -> r.status() == PlaythroughStatus.PASSED)
                .count();
    }

    /** Returns the number of scenarios that finished with {@link PlaythroughStatus#FAILED}. */
    public long failedCount() {
        return results.stream()
                .filter(r -> r.status() == PlaythroughStatus.FAILED)
                .count();
    }

    /** Returns the number of scenarios that finished with {@link PlaythroughStatus#SKIPPED}. */
    public long skippedCount() {
        return results.stream()
                .filter(r -> r.status() == PlaythroughStatus.SKIPPED)
                .count();
    }

    /** Returns {@code true} when zero scenarios failed (all scenarios passed or skipped admission). */
    public boolean allPassed() {
        return failedCount() == 0;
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
                "| Scenario | Status | Classification | Edition | Steps | Checkpoints | Worker | Elapsed (ms) | Summary |\n");
        sb.append("| --- | --- | --- | --- | --- | --- | --- | --- | --- |\n");
        for (PlaythroughScenarioResult r : results) {
            String note =
                    r.status() == PlaythroughStatus.FAILED && !r.failureDetail().isEmpty()
                            ? r.failureDetail()
                            : r.summary();
            sb.append("| ")
                    .append(r.scenarioId())
                    .append(" | ")
                    .append(r.status())
                    .append(" | ")
                    .append(r.classification())
                    .append(" | ")
                    .append(r.mediaMode())
                    .append(" | ")
                    .append(r.stepsExecuted())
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
                        r.status().name(),
                        r.classification().name(),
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
            String status,
            String classification,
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
