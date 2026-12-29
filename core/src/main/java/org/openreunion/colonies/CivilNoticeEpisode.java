package org.openreunion.colonies;

import java.util.Objects;
import java.util.Optional;
import org.openreunion.model.CivilCondition;

/**
 * Retained episode state for one active {@link CivilCondition} within a body's current colony lifetime.
 *
 * <p>Episodes suppress repeat warnings until the reported mechanical tier escalates strictly or two consecutive
 * completed eligible evaluations find the condition absent.
 */
public record CivilNoticeEpisode(CivilCondition condition, int highestReportedTier, int clearStreak) {
    public CivilNoticeEpisode {
        Objects.requireNonNull(condition, "condition");
        if (highestReportedTier < 1 || highestReportedTier > condition.maxTier()) {
            throw new IllegalArgumentException("Invalid tier " + highestReportedTier + " for " + condition);
        }
        if (clearStreak < 0 || clearStreak > 1) {
            throw new IllegalArgumentException("Active episode clearStreak must be 0 or 1: " + clearStreak);
        }
    }

    /** Records an occurrence at {@code tier}, resetting any partial clear streak and returning the updated episode. */
    public CivilNoticeEpisode onPresent(int tier) {
        if (tier < 1 || tier > condition.maxTier()) {
            throw new IllegalArgumentException("Invalid tier " + tier + " for " + condition);
        }
        int nextTier = Math.max(highestReportedTier, tier);
        return new CivilNoticeEpisode(condition, nextTier, 0);
    }

    /**
     * Records a completed eligible evaluation where the condition was absent. Returns empty when the second consecutive
     * clear completes recovery and rearms future onset notices.
     */
    public Optional<CivilNoticeEpisode> onClear() {
        if (clearStreak == 0) {
            return Optional.of(new CivilNoticeEpisode(condition, highestReportedTier, 1));
        }
        return Optional.empty();
    }
}
