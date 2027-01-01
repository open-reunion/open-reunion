package org.openreunion.headless.playthrough;

import java.util.Objects;
import java.util.Optional;

/**
 * Immutable verdict produced by running a single {@link PlaythroughScenario}.
 *
 * <p>Failures capture an explicit {@link PlaythroughClassification} and optional cause without propagating across
 * sibling scenario worker threads.
 */
public final class PlaythroughScenarioResult {
    private final String scenarioId;
    private final String description;
    private final PlaythroughStatus status;
    private final PlaythroughClassification classification;
    private final PlaythroughMediaMode mediaMode;
    private final long seed;
    private final long commandsExecuted;
    private final int checkpointsVerified;
    private final long elapsedMillis;
    private final String workerThread;
    private final String summary;
    private final String failureDetail;
    private final Throwable failureCause;

    private PlaythroughScenarioResult(
            String scenarioId,
            String description,
            PlaythroughStatus status,
            PlaythroughClassification classification,
            PlaythroughMediaMode mediaMode,
            long seed,
            long commandsExecuted,
            int checkpointsVerified,
            long elapsedMillis,
            String workerThread,
            String summary,
            String failureDetail,
            Throwable failureCause) {
        this.scenarioId = requireNonBlank(scenarioId, "scenarioId");
        this.description = Objects.requireNonNull(description, "description");
        this.status = Objects.requireNonNull(status, "status");
        this.classification = Objects.requireNonNull(classification, "classification");
        this.mediaMode = Objects.requireNonNull(mediaMode, "mediaMode");
        this.seed = seed;
        this.commandsExecuted = Math.max(0L, commandsExecuted);
        this.checkpointsVerified = Math.max(0, checkpointsVerified);
        this.elapsedMillis = Math.max(0L, elapsedMillis);
        this.workerThread = requireNonBlank(workerThread, "workerThread");
        this.summary = Objects.requireNonNull(summary, "summary");
        this.failureDetail = Objects.requireNonNull(failureDetail, "failureDetail");
        this.failureCause = failureCause;
    }

    /** Creates a verified passing scenario result whose timing and worker thread are stamped by the suite runner. */
    public static PlaythroughScenarioResult passed(
            PlaythroughScenario scenario, long commandsExecuted, int checkpointsVerified, String summary) {
        return passed(
                scenario,
                commandsExecuted,
                checkpointsVerified,
                0L,
                Thread.currentThread().getName(),
                summary);
    }

    /** Creates a verified passing scenario result. */
    static PlaythroughScenarioResult passed(
            PlaythroughScenario scenario,
            long commandsExecuted,
            int checkpointsVerified,
            long elapsedMillis,
            String workerThread,
            String summary) {
        Objects.requireNonNull(scenario, "scenario");
        return new PlaythroughScenarioResult(
                scenario.scenarioId(),
                scenario.description(),
                PlaythroughStatus.PASSED,
                PlaythroughClassification.VERIFIED,
                scenario.mediaMode(),
                scenario.seed(),
                commandsExecuted,
                checkpointsVerified,
                elapsedMillis,
                workerThread,
                summary,
                "",
                null);
    }

    /** Creates a failing scenario result without an underlying throwable. */
    public static PlaythroughScenarioResult failed(
            PlaythroughScenario scenario,
            PlaythroughClassification classification,
            String summary,
            String failureDetail) {
        return failed(
                scenario, classification, 0L, 0, 0L, Thread.currentThread().getName(), summary, failureDetail);
    }

    /** Creates a failing scenario result with exact executed command and checkpoint counts. */
    public static PlaythroughScenarioResult failed(
            PlaythroughScenario scenario,
            PlaythroughClassification classification,
            long commandsExecuted,
            int checkpointsVerified,
            String summary,
            String failureDetail) {
        return failed(
                scenario,
                classification,
                commandsExecuted,
                checkpointsVerified,
                0L,
                Thread.currentThread().getName(),
                summary,
                failureDetail);
    }

    /** Creates a failing scenario result without an underlying throwable. */
    static PlaythroughScenarioResult failed(
            PlaythroughScenario scenario,
            PlaythroughClassification classification,
            long commandsExecuted,
            int checkpointsVerified,
            long elapsedMillis,
            String workerThread,
            String summary,
            String failureDetail) {
        Objects.requireNonNull(scenario, "scenario");
        return new PlaythroughScenarioResult(
                scenario.scenarioId(),
                scenario.description(),
                PlaythroughStatus.FAILED,
                classification,
                scenario.mediaMode(),
                scenario.seed(),
                commandsExecuted,
                checkpointsVerified,
                elapsedMillis,
                workerThread,
                summary,
                failureDetail,
                null);
    }

    /** Creates a failing scenario result preserving the original {@code failureCause}. */
    static PlaythroughScenarioResult failed(
            PlaythroughScenario scenario,
            PlaythroughClassification classification,
            long commandsExecuted,
            int checkpointsVerified,
            long elapsedMillis,
            String workerThread,
            String summary,
            String failureDetail,
            Throwable failureCause) {
        Objects.requireNonNull(scenario, "scenario");
        Objects.requireNonNull(failureCause, "failureCause");
        return new PlaythroughScenarioResult(
                scenario.scenarioId(),
                scenario.description(),
                PlaythroughStatus.FAILED,
                classification,
                scenario.mediaMode(),
                scenario.seed(),
                commandsExecuted,
                checkpointsVerified,
                elapsedMillis,
                workerThread,
                summary,
                failureDetail,
                failureCause);
    }

    /** Creates a skipped scenario result when external admission prerequisites are absent. */
    static PlaythroughScenarioResult skipped(
            PlaythroughScenario scenario,
            PlaythroughClassification classification,
            long elapsedMillis,
            String workerThread,
            String reason) {
        Objects.requireNonNull(scenario, "scenario");
        return new PlaythroughScenarioResult(
                scenario.scenarioId(),
                scenario.description(),
                PlaythroughStatus.SKIPPED,
                classification,
                scenario.mediaMode(),
                scenario.seed(),
                0,
                0,
                elapsedMillis,
                workerThread,
                reason,
                reason,
                null);
    }

    /** Returns a copy with runner-measured timing and executing worker thread populated. */
    PlaythroughScenarioResult withTimingAndThread(long measuredElapsedMillis, String executingThread) {
        return new PlaythroughScenarioResult(
                scenarioId,
                description,
                status,
                classification,
                mediaMode,
                seed,
                commandsExecuted,
                checkpointsVerified,
                measuredElapsedMillis,
                executingThread,
                summary,
                failureDetail,
                failureCause);
    }

    /** Returns the canonical scenario identifier used for report ordering. */
    public String scenarioId() {
        return scenarioId;
    }

    /** Returns the human-readable scenario summary description. */
    public String description() {
        return description;
    }

    /** Returns the final terminal execution outcome of this scenario. */
    public PlaythroughStatus status() {
        return status;
    }

    /** Returns the verification classification explaining the outcome. */
    public PlaythroughClassification classification() {
        return classification;
    }

    /** Returns the media mode requested by this scenario. */
    public PlaythroughMediaMode mediaMode() {
        return mediaMode;
    }

    /** Returns the primary deterministic seed recorded for this scenario. */
    public long seed() {
        return seed;
    }

    /** Returns the exact number of gameplay or command steps executed by this scenario. */
    public long commandsExecuted() {
        return commandsExecuted;
    }

    /** Returns the number of gameplay or command steps executed by this scenario. */
    public int stepsExecuted() {
        return Math.toIntExact(commandsExecuted);
    }

    /** Returns the number of ephemeral checkpoints verified by this scenario. */
    public int checkpointsVerified() {
        return checkpointsVerified;
    }

    /** Returns measured wall-clock execution duration in milliseconds for this scenario. */
    public long elapsedMillis() {
        return elapsedMillis;
    }

    /** Returns the worker thread name that executed (or coordinated) this scenario. */
    public String workerThread() {
        return workerThread;
    }

    /** Returns the concise verdict summary recorded for this scenario. */
    public String summary() {
        return summary;
    }

    /** Returns failure detail text when {@link #status()} is non-passing, or empty string otherwise. */
    public String failureDetail() {
        return failureDetail;
    }

    /** Returns the originating throwable when a failure or error occurred. */
    public Optional<Throwable> failureCause() {
        return Optional.ofNullable(failureCause);
    }

    private static String requireNonBlank(String value, String label) {
        Objects.requireNonNull(value, label);
        if (value.isBlank()) {
            throw new IllegalArgumentException(label + " must not be blank");
        }
        return value;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof PlaythroughScenarioResult that
                && seed == that.seed
                && commandsExecuted == that.commandsExecuted
                && checkpointsVerified == that.checkpointsVerified
                && elapsedMillis == that.elapsedMillis
                && scenarioId.equals(that.scenarioId)
                && description.equals(that.description)
                && status == that.status
                && classification == that.classification
                && mediaMode == that.mediaMode
                && workerThread.equals(that.workerThread)
                && summary.equals(that.summary)
                && failureDetail.equals(that.failureDetail);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                scenarioId,
                description,
                status,
                classification,
                mediaMode,
                seed,
                commandsExecuted,
                checkpointsVerified,
                elapsedMillis,
                workerThread,
                summary,
                failureDetail);
    }

    @Override
    public String toString() {
        return "PlaythroughScenarioResult["
                + "scenarioId=" + scenarioId
                + ", status=" + status
                + ", classification=" + classification
                + ", mediaMode=" + mediaMode
                + ", seed=" + seed
                + ", commandsExecuted=" + commandsExecuted
                + ", checkpointsVerified=" + checkpointsVerified
                + ", elapsedMillis=" + elapsedMillis
                + ", workerThread=" + workerThread
                + ']';
    }
}
