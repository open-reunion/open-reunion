package org.openreunion.headless.playthrough;

import java.util.Objects;
import java.util.Optional;

/**
 * Immutable verdict produced by running a single {@link PlaythroughScenario}.
 *
 * <p>Records the objective {@link ExecutionOutcome} alongside a strictly machine-provable {@link RunAdjudication}
 * without propagating exceptions across sibling worker threads or auto-assigning offline human triage blame.
 */
public final class PlaythroughScenarioResult {
    private final String scenarioId;
    private final String description;
    private final ExecutionOutcome outcome;
    private final RunAdjudication adjudication;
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
            ExecutionOutcome outcome,
            RunAdjudication adjudication,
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
        this.outcome = Objects.requireNonNull(outcome, "outcome");
        this.adjudication = Objects.requireNonNull(adjudication, "adjudication");
        validatePair(outcome, adjudication);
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

    /** Validates that {@code outcome} and {@code adjudication} form a coherent non-circular verdict pair. */
    static void validatePair(ExecutionOutcome outcome, RunAdjudication adjudication) {
        boolean coherent = switch (outcome) {
            case VICTORY ->
                adjudication == RunAdjudication.VERIFIED_VICTORY
                        || adjudication == RunAdjudication.UNADJUDICATED_ANOMALY
                        || adjudication == RunAdjudication.ENGINE_DEFECT;
            case DEFEAT ->
                adjudication == RunAdjudication.INVARIANT_CLEAN_DEFEAT
                        || adjudication == RunAdjudication.ENGINE_DEFECT
                        || adjudication == RunAdjudication.UNADJUDICATED_ANOMALY;
            case BUDGET_EXHAUSTED, PREMATURE_EXIT ->
                adjudication == RunAdjudication.UNADJUDICATED_ANOMALY || adjudication == RunAdjudication.ENGINE_DEFECT;
            case FAULTED ->
                adjudication == RunAdjudication.ENGINE_DEFECT || adjudication == RunAdjudication.INFRASTRUCTURE_BLOCKED;
            case SKIPPED -> adjudication == RunAdjudication.INFRASTRUCTURE_BLOCKED;
        };
        if (!coherent) {
            throw new IllegalArgumentException(
                    "Incoherent (ExecutionOutcome, RunAdjudication) pair: (" + outcome + ", " + adjudication + ")");
        }
    }

    /** Creates a verified passing victory result whose timing and worker thread are stamped by the suite runner. */
    public static PlaythroughScenarioResult verifiedVictory(
            PlaythroughScenario scenario, long commandsExecuted, int checkpointsVerified, String summary) {
        return verifiedVictory(
                scenario,
                commandsExecuted,
                checkpointsVerified,
                0L,
                Thread.currentThread().getName(),
                summary);
    }

    /** Creates a verified passing victory result with explicit runner timing metadata. */
    static PlaythroughScenarioResult verifiedVictory(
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
                ExecutionOutcome.VICTORY,
                RunAdjudication.VERIFIED_VICTORY,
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

    /** Creates an invariant-clean defeat result (unattributed until offline human triage). */
    public static PlaythroughScenarioResult invariantCleanDefeat(
            PlaythroughScenario scenario,
            long commandsExecuted,
            int checkpointsVerified,
            String summary,
            String failureDetail) {
        return adjudicated(
                scenario,
                ExecutionOutcome.DEFEAT,
                RunAdjudication.INVARIANT_CLEAN_DEFEAT,
                commandsExecuted,
                checkpointsVerified,
                summary,
                failureDetail);
    }

    /** Creates a scenario result with an explicit coherent {@code (outcome, adjudication)} pair. */
    public static PlaythroughScenarioResult adjudicated(
            PlaythroughScenario scenario,
            ExecutionOutcome outcome,
            RunAdjudication adjudication,
            long commandsExecuted,
            int checkpointsVerified,
            String summary,
            String failureDetail) {
        return adjudicated(
                scenario,
                outcome,
                adjudication,
                commandsExecuted,
                checkpointsVerified,
                0L,
                Thread.currentThread().getName(),
                summary,
                failureDetail);
    }

    /** Creates a scenario result with explicit timing and worker thread metadata. */
    static PlaythroughScenarioResult adjudicated(
            PlaythroughScenario scenario,
            ExecutionOutcome outcome,
            RunAdjudication adjudication,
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
                outcome,
                adjudication,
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

    /** Creates a scenario result preserving the original {@code failureCause}. */
    static PlaythroughScenarioResult adjudicated(
            PlaythroughScenario scenario,
            ExecutionOutcome outcome,
            RunAdjudication adjudication,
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
                outcome,
                adjudication,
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
            PlaythroughScenario scenario, long elapsedMillis, String workerThread, String reason) {
        Objects.requireNonNull(scenario, "scenario");
        return new PlaythroughScenarioResult(
                scenario.scenarioId(),
                scenario.description(),
                ExecutionOutcome.SKIPPED,
                RunAdjudication.INFRASTRUCTURE_BLOCKED,
                scenario.mediaMode(),
                scenario.seed(),
                0L,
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
                outcome,
                adjudication,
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

    /** Returns the objective terminal execution outcome of this scenario. */
    public ExecutionOutcome outcome() {
        return outcome;
    }

    /** Returns the strictly machine-provable adjudication for this scenario. */
    public RunAdjudication adjudication() {
        return adjudication;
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

    /** Returns failure detail text when non-victory, or empty string otherwise. */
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
                && outcome == that.outcome
                && adjudication == that.adjudication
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
                outcome,
                adjudication,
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
                + ", outcome=" + outcome
                + ", adjudication=" + adjudication
                + ", mediaMode=" + mediaMode
                + ", seed=" + seed
                + ", commandsExecuted=" + commandsExecuted
                + ", checkpointsVerified=" + checkpointsVerified
                + ", elapsedMillis=" + elapsedMillis
                + ", workerThread=" + workerThread
                + ']';
    }
}
