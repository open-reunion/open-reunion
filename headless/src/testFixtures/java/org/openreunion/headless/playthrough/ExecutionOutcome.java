package org.openreunion.headless.playthrough;

/**
 * Objective terminal execution state of a playthrough scenario run, separated from machine adjudication and offline
 * human triage.
 */
public enum ExecutionOutcome {
    /** Reached terminal victory and clean exit. */
    VICTORY,
    /** Reached terminal defeat ending. */
    DEFEAT,
    /** Exhausted the configured command step budget before reaching a terminal state. */
    BUDGET_EXHAUSTED,
    /** Exited unexpectedly before reaching a terminal campaign state. */
    PREMATURE_EXIT,
    /** Encountered an unhandled exception, session fault, or infrastructure execution error. */
    FAULTED,
    /** Skipped before execution because required external media admission roots were absent. */
    SKIPPED
}
