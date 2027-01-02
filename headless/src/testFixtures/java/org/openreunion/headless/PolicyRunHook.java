package org.openreunion.headless;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.SessionProjection;

/**
 * Tracks executed commands and dispatches step-level public observations across delegated playthrough policies.
 *
 * <p>Bounded hooks keep only a fixed-capacity trailing ring buffer in memory while counting the exact total command
 * count as a {@code long}, preventing heap exhaustion during long multi-worker qualification cohorts.
 */
public final class PolicyRunHook {
    public static final int DEFAULT_TRAILING_CAPACITY = 64;

    private static final PolicyStepObserver NO_OP_OBSERVER = (_, _, _, _) -> {};

    /** Observes each submitted command strictly through public projections and command outcomes. */
    @FunctionalInterface
    public interface PolicyStepObserver {
        /** Invoked immediately after a command executes against the session gateway. */
        void onCommandExecuted(
                GameCommand command, SessionProjection before, CommandOutcome outcome, boolean whitelistedSpatialRetry);

        /** Returns a composite observer invoking {@code this} followed by {@code next}. */
        default PolicyStepObserver andThen(PolicyStepObserver next) {
            Objects.requireNonNull(next, "next");
            return (command, before, outcome, whitelistedSpatialRetry) -> {
                onCommandExecuted(command, before, outcome, whitelistedSpatialRetry);
                next.onCommandExecuted(command, before, outcome, whitelistedSpatialRetry);
            };
        }
    }

    private final boolean bounded;
    private final int trailingCapacity;
    private final PolicyStepObserver observer;
    private final ArrayList<GameCommand> allCommands;
    private final ArrayDeque<GameCommand> trailingRing;
    private long totalCommands;

    private PolicyRunHook(boolean bounded, int trailingCapacity, PolicyStepObserver observer) {
        this.bounded = bounded;
        this.trailingCapacity = trailingCapacity;
        this.observer = Objects.requireNonNull(observer, "observer");
        this.allCommands = bounded ? null : new ArrayList<>();
        this.trailingRing = bounded ? new ArrayDeque<>(trailingCapacity) : null;
    }

    /** Creates an unbounded hook retaining every executed command (suitable for short regression tests). */
    public static PolicyRunHook unbounded() {
        return new PolicyRunHook(false, 0, NO_OP_OBSERVER);
    }

    /** Creates a bounded hook retaining the last {@value #DEFAULT_TRAILING_CAPACITY} commands. */
    public static PolicyRunHook bounded(PolicyStepObserver observer) {
        return bounded(DEFAULT_TRAILING_CAPACITY, observer);
    }

    /** Creates a bounded hook retaining the last {@code trailingCapacity} commands in FIFO order. */
    public static PolicyRunHook bounded(int trailingCapacity, PolicyStepObserver observer) {
        if (trailingCapacity < 1) {
            throw new IllegalArgumentException("trailingCapacity must be >= 1, got " + trailingCapacity);
        }
        Objects.requireNonNull(observer, "observer");
        return new PolicyRunHook(true, trailingCapacity, observer);
    }

    /** Returns the exact number of commands recorded so far across the root policy and its delegates. */
    public long commandsExecuted() {
        return totalCommands;
    }

    /** Returns an immutable snapshot of retained commands in execution order. */
    public List<GameCommand> trailingCommands() {
        return bounded ? List.copyOf(trailingRing) : List.copyOf(allCommands);
    }

    /** Records one executed command and forwards public projections to the configured observer. */
    public void record(
            GameCommand command, SessionProjection before, CommandOutcome outcome, boolean whitelistedSpatialRetry) {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(before, "before");
        Objects.requireNonNull(outcome, "outcome");
        if (bounded) {
            if (trailingRing.size() == trailingCapacity) {
                trailingRing.removeFirst();
            }
            trailingRing.addLast(command);
        } else {
            allCommands.add(command);
        }
        totalCommands++;
        observer.onCommandExecuted(command, before, outcome, whitelistedSpatialRetry);
    }

    /** Returns the remaining step budget relative to {@code baseCount}, clamped to at least {@code 0}. */
    long remainingSteps(long baseCount, long maxSteps) {
        long elapsed = totalCommands - baseCount;
        return Math.max(0L, maxSteps - elapsed);
    }

    /** Returns the remaining step budget as a positive {@code int} for delegating into a child policy. */
    int remainingDelegateSteps(long baseCount, long maxSteps) {
        long remaining = remainingSteps(baseCount, maxSteps);
        if (remaining <= 0L) {
            return 1;
        }
        return (int) Math.min(Integer.MAX_VALUE, remaining);
    }

    /** Builds a {@link CampaignPlaythroughPolicy.RunResult} for the segment starting at {@code startCount}. */
    public CampaignPlaythroughPolicy.RunResult finish(
            boolean stopped, long startCount, String detail, SessionProjection projection) {
        long executedInSegment = Math.max(0L, totalCommands - startCount);
        if (bounded) {
            int retainedCount = (int) Math.min(executedInSegment, trailingRing.size());
            List<GameCommand> retained;
            if (retainedCount == 0) {
                retained = List.of();
            } else {
                List<GameCommand> snapshot = List.copyOf(trailingRing);
                retained = List.copyOf(snapshot.subList(snapshot.size() - retainedCount, snapshot.size()));
            }
            return new CampaignPlaythroughPolicy.RunResult(stopped, retained, executedInSegment, detail, projection);
        }
        int from = Math.toIntExact(Math.min(Math.max(0L, startCount), allCommands.size()));
        List<GameCommand> segment = List.copyOf(allCommands.subList(from, allCommands.size()));
        return new CampaignPlaythroughPolicy.RunResult(stopped, segment, segment.size(), detail, projection);
    }
}
