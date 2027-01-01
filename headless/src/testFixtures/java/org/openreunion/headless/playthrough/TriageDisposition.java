package org.openreunion.headless.playthrough;

/**
 * Offline human-review disposition recorded in {@code triage.json} after investigating defeat clusters or anomalies.
 *
 * <p>Automated runners never emit this type or auto-assign causal blame.
 */
public enum TriageDisposition {
    /** Human review confirmed a rules-consistent defeat with no policy or engine defect. */
    CONFIRMED_LEGITIMATE_DEFEAT,
    /** Human review confirmed a flaw or sub-optimal behaviour in the automated driver policy. */
    CONFIRMED_POLICY_DEFICIENCY,
    /** Human review confirmed a violation of approved gameplay, invariant, or persistence rules. */
    CONFIRMED_ENGINE_DEFECT,
    /** Investigation remains open without a settled causal verdict. */
    OPEN
}
