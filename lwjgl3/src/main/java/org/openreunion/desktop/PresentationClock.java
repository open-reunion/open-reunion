package org.openreunion.desktop;

/**
 * Fixed-timestep {@code 60 Hz} ({@code 1/60 s}) presentation clock decoupling desktop animation cadence, UI timers, and
 * continuous hold repeats from display refresh rate and render-loop frame drops.
 *
 * <p>Accumulates clamped frame deltas up to {@link #MAX_FRAME_DELTA_SECONDS} ({@code 0.1 s}, yielding {@code 6} ticks
 * per clamped delta from zero remainder, or up to {@code 7} when a near-threshold remainder was already queued) and
 * rejects non-finite or non-positive deltas. Supports an explicit deterministic fixed-step mode ({@code 1} tick per
 * frame) for multi-frame smoke runs; {@link #reset()} clears accumulated fractional remainder on session switches
 * without altering the configured step mode.
 */
final class PresentationClock {
    static final int TARGET_HZ = 60;
    static final double FIXED_STEP_SECONDS = 1.0 / TARGET_HZ;
    static final double MAX_FRAME_DELTA_SECONDS = 0.1;

    // Small tolerance avoids losing the final 60 Hz tick at 144 Hz due to IEEE-754 rounding of 1.0 / 144.0.
    private static final double STEP_TOLERANCE_SECONDS = 1e-12;

    private double accumulatorSeconds;
    private boolean fixedStepMode;

    /** Enables deterministic single-tick-per-frame mode for multi-frame smoke execution. */
    void useFixedStepMode() {
        fixedStepMode = true;
        accumulatorSeconds = 0.0;
    }

    /** Returns whether deterministic single-tick-per-frame mode is active. */
    boolean isFixedStepMode() {
        return fixedStepMode;
    }

    /** Clears accumulated fractional time remainder while preserving fixed-step mode configuration. */
    void reset() {
        accumulatorSeconds = 0.0;
    }

    /** Returns the unconsumed fractional remainder currently held in {@code [0, FIXED_STEP_SECONDS)}. */
    double accumulatorSeconds() {
        return accumulatorSeconds;
    }

    /** Consumes one frame worth of presentation ticks, honouring fixed-step mode when enabled. */
    int consumeFrameTicks(double deltaSeconds) {
        if (fixedStepMode) {
            return 1;
        }
        return consumeTicks(deltaSeconds);
    }

    /**
     * Accumulates {@code deltaSeconds} (clamped to {@link #MAX_FRAME_DELTA_SECONDS}) and returns due {@code 60 Hz}
     * ticks.
     */
    int consumeTicks(double deltaSeconds) {
        if (!Double.isFinite(deltaSeconds) || deltaSeconds <= 0.0) {
            return 0;
        }
        double clamped = Math.min(deltaSeconds, MAX_FRAME_DELTA_SECONDS);
        accumulatorSeconds += clamped;
        int ticks = 0;
        while (accumulatorSeconds + STEP_TOLERANCE_SECONDS >= FIXED_STEP_SECONDS) {
            accumulatorSeconds = Math.max(0.0, accumulatorSeconds - FIXED_STEP_SECONDS);
            ticks++;
        }
        return ticks;
    }
}
