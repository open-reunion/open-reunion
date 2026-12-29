package org.openreunion.desktop;

import java.util.Objects;

/**
 * Pure {@code 60 Hz} tick-driven state machine evaluating frame indices from a frame count and
 * {@link SheetAnimationDef.TrackPacing}.
 *
 * <p>Guarantees {@link #frameIndex()} returns {@code 0} while elapsed ticks remain strictly below
 * {@code initialDelayTicks}, preserving deterministic frame-0 entry baselines across pixel-oracle checks.
 */
final class AnimationTrack {
    private final int frameCount;
    private final SheetAnimationDef.TrackPacing pacing;
    private long elapsedTicks;

    AnimationTrack(int frameCount, SheetAnimationDef.TrackPacing pacing) {
        if (frameCount < 1) {
            throw new IllegalArgumentException("frameCount must be positive: " + frameCount);
        }
        this.frameCount = frameCount;
        this.pacing = Objects.requireNonNull(pacing, "pacing");
    }

    /** Creates an {@link AnimationTrack} from a declarative {@link SheetAnimationDef}. */
    static AnimationTrack of(SheetAnimationDef def) {
        Objects.requireNonNull(def, "def");
        return new AnimationTrack(def.grid().frames(), def.pacing());
    }

    /** Advances this track by one {@code 60 Hz} presentation tick. */
    void advanceOneTick() {
        elapsedTicks++;
    }

    /** Resets elapsed ticks back to zero ({@code frameIndex() == 0}). */
    void reset() {
        elapsedTicks = 0L;
    }

    long elapsedTicks() {
        return elapsedTicks;
    }

    /** Evaluates the active zero-based frame index at the current tick count. */
    int frameIndex() {
        if (elapsedTicks < pacing.initialDelayTicks()) {
            return 0;
        }
        if (frameCount == 1) {
            return 0;
        }
        long activeElapsed = elapsedTicks - pacing.initialDelayTicks();
        int tpf = pacing.ticksPerFrame();
        return switch (pacing.cycleMode()) {
            case ONE_SHOT -> (int) Math.min(frameCount - 1L, activeElapsed / tpf);
            case LOOP -> {
                long activeTicks = (long) frameCount * tpf;
                long period = activeTicks + pacing.idlePauseTicks();
                long phase = activeElapsed % period;
                if (phase >= activeTicks) {
                    yield 0;
                }
                yield (int) (phase / tpf);
            }
            case PING_PONG -> {
                int cycleSteps = (2 * frameCount) - 2;
                long activeTicks = (long) cycleSteps * tpf;
                long period = activeTicks + pacing.idlePauseTicks();
                long phase = activeElapsed % period;
                if (phase >= activeTicks) {
                    yield 0;
                }
                int step = (int) (phase / tpf);
                yield step < frameCount ? step : cycleSteps - step;
            }
            case PING_PONG_HOLD_PEAK -> {
                int cycleSteps = 2 * frameCount;
                long activeTicks = (long) cycleSteps * tpf;
                long period = activeTicks + pacing.idlePauseTicks();
                long phase = activeElapsed % period;
                if (phase >= activeTicks) {
                    yield 0;
                }
                int step = (int) (phase / tpf);
                yield step < frameCount ? step : (cycleSteps - 1) - step;
            }
        };
    }

    /** Returns {@code true} only after a {@code ONE_SHOT} sequence has finished its final frame's tick duration. */
    boolean isCompleted() {
        if (pacing.cycleMode() != SheetAnimationDef.CycleMode.ONE_SHOT) {
            return false;
        }
        return elapsedTicks >= pacing.initialDelayTicks() + ((long) frameCount * pacing.ticksPerFrame());
    }

    /**
     * Returns {@code true} when currently inside an active playback segment (past initial delay and outside idle pause
     * or completion).
     */
    boolean isActive() {
        if (elapsedTicks < pacing.initialDelayTicks()) {
            return false;
        }
        if (pacing.cycleMode() == SheetAnimationDef.CycleMode.ONE_SHOT) {
            return !isCompleted();
        }
        long activeSteps = activeStepsForCyclingMode();
        long activeTicks = activeSteps * pacing.ticksPerFrame();
        long period = activeTicks + pacing.idlePauseTicks();
        long activeElapsed = elapsedTicks - pacing.initialDelayTicks();
        return (activeElapsed % period) < activeTicks;
    }

    private long activeStepsForCyclingMode() {
        if (frameCount == 1) {
            return 1L;
        }
        return switch (pacing.cycleMode()) {
            case LOOP -> frameCount;
            case PING_PONG -> (2L * frameCount) - 2L;
            case PING_PONG_HOLD_PEAK -> 2L * frameCount;
            case ONE_SHOT -> frameCount;
        };
    }
}
