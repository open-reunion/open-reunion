package org.openreunion.headless.playthrough;

/** Single self-contained headless playthrough scenario runnable independently in its own worker thread. */
public interface PlaythroughScenario {

    /** Unique canonical identifier used to sort assessment results deterministically. */
    String scenarioId();

    /** Concise domain description of what this scenario verifies. */
    String description();

    /** Original or synthetic media requirement for this scenario. */
    PlaythroughMediaMode mediaMode();

    /** Primary deterministic RNG seed used for this scenario. */
    long seed();

    /** Relative cost weight used for Longest-Processing-Time scheduling (higher values start earlier). */
    default int estimatedCostWeight() {
        return 1;
    }

    /** Executes the scenario inside an isolated context and returns its structured result. */
    PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws Exception;
}
