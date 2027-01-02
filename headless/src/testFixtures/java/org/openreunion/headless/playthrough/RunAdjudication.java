package org.openreunion.headless.playthrough;

/**
 * Strictly machine-provable adjudication emitted by the qualification runner without assigning causal blame between
 * legitimate difficulty and policy deficiency on invariant-clean defeats.
 */
public enum RunAdjudication {
    /** Terminal victory while healthy with zero invariant violations and clean exit. */
    VERIFIED_VICTORY,
    /** Terminal defeat while healthy with all settled defeat invariants passing (unattributed until offline triage). */
    INVARIANT_CLEAN_DEFEAT,
    /** Unhandled exception, unhealthy session, invariant violation, reload parity mismatch, or determinism failure. */
    ENGINE_DEFECT,
    /** Fail-closed bucket for budget exhaustion, premature exit, or unexpected {@code CommandStatus.REJECTED}. */
    UNADJUDICATED_ANOMALY,
    /** Media admission, directory I/O, interruption, or harness infrastructure failure. */
    INFRASTRUCTURE_BLOCKED
}
