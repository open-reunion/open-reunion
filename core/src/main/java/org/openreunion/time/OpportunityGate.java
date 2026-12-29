package org.openreunion.time;

import java.util.Objects;

/**
 * Owns the campaign opportunity counter. The hourly caller retains any admitted work and clears the counter only after
 * that work settles.
 */
public final class OpportunityGate {
    private static final int HOUR_THRESHOLD = 100;
    private static final int HELD_CLOCK_TARGET = 95;
    private static final int UNSIGNED_WORD_MASK = 0xffff;

    private int counter;

    /** Creates the counter at a validated, possibly due value. */
    public OpportunityGate(int counter) {
        if (counter < 0 || counter > UNSIGNED_WORD_MASK) {
            throw new IllegalArgumentException("Opportunity counter is outside the unsigned word range");
        }
        this.counter = counter;
    }

    /** Qualified phases of the strategic input loop. */
    public enum Phase {
        WAITING,
        HELD
    }

    /** Clock behaviour of the active material view. */
    public enum Context {
        RUNNING,
        DISK,
        PRODUCTION_EDITOR,
        SPACE_BATTLE
    }

    /** Left-button state sampled by the clock control even when a right button is held. */
    public enum ClockGesture {
        LEFT_RELEASED,
        LEFT_HELD
    }

    /** Evaluates one opportunity, after the caller verifies that no previous hour is outstanding. */
    public boolean admit(Phase phase, Context context) {
        Objects.requireNonNull(phase, "phase");
        Objects.requireNonNull(context, "context");
        if (context == Context.RUNNING) {
            counter = (counter + 1) & UNSIGNED_WORD_MASK;
        }
        return isDue(counter, phase, context);
    }

    /** Tests whether this counter and input context could owe an admitted hour. */
    public static boolean isDue(int counter, Phase phase, Context context) {
        return counter > HOUR_THRESHOLD && !(phase == Phase.HELD && context == Context.SPACE_BATTLE);
    }

    /** Applies the clock control after its hotspot and screen transition guards have passed. */
    public void boost(ClockGesture gesture) {
        Objects.requireNonNull(gesture, "gesture");
        int target = gesture == ClockGesture.LEFT_HELD ? HELD_CLOCK_TARGET : HOUR_THRESHOLD;
        counter = Math.max(counter, target);
    }

    public int counter() {
        return counter;
    }

    /** Clears the counter after the admitted hour, including its blocking callers, settles. */
    public void settleHour() {
        counter = 0;
    }
}
