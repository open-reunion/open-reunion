package org.openreunion.spacelocal;

import java.util.Objects;
import org.openreunion.model.EranMissionTarget;
import org.openreunion.model.LocalActor;
import org.openreunion.model.SpyReportKind;

/**
 * Typed active Space Local timer and contract payload for one absent or working bar contact.
 *
 * <p>Only {@link EranMission}, {@link BountyHunt}, {@link PirateDeal}, and {@link SpyAssignment} may hold jobs; timed
 * jobs require positive {@code timerHours} in {@code 1..32767}, while {@link SpyAssignment} also permits {@code 0} as a
 * pre-acceptance quote carrier or completed-timer report waiting for modal acknowledgement.
 */
public sealed interface ActiveLocalJob
        permits ActiveLocalJob.EranMission,
                ActiveLocalJob.BountyHunt,
                ActiveLocalJob.PirateDeal,
                ActiveLocalJob.SpyAssignment {

    int MIN_PIRATE_DEAL_INDEX = 1;
    int MAX_PIRATE_DEAL_INDEX = 10;

    /** Returns the bar contact owning this job. */
    LocalActor actor();

    /** Returns the remaining hourly countdown until completion. */
    int timerHours();

    /** Returns a copy of this job with {@code nextTimerHours}. */
    ActiveLocalJob withTimerHours(int nextTimerHours);

    /** Returns whether {@code ordinal} is an admissible Spy espionage target faction ordinal. */
    static boolean isValidSpyTargetOrdinal(int ordinal) {
        return (ordinal >= 3 && ordinal <= 10) || ordinal == 12;
    }

    /** Active Eran League diplomatic mission targeting either Lisonians or Undorlings. */
    record EranMission(int timerHours, EranMissionTarget target) implements ActiveLocalJob {
        public EranMission {
            if (timerHours < 1 || timerHours > Short.MAX_VALUE) {
                throw new IllegalArgumentException("Eran mission timerHours out of range 1..32767: " + timerHours);
            }
            Objects.requireNonNull(target, "target");
        }

        @Override
        public LocalActor actor() {
            return LocalActor.ERAN;
        }

        @Override
        public ActiveLocalJob withTimerHours(int nextTimerHours) {
            return new EranMission(nextTimerHours, target);
        }
    }

    /** Active Bounty Hunter mission. */
    record BountyHunt(int timerHours) implements ActiveLocalJob {
        public BountyHunt {
            if (timerHours < 1 || timerHours > Short.MAX_VALUE) {
                throw new IllegalArgumentException("Bounty Hunt timerHours out of range 1..32767: " + timerHours);
            }
        }

        @Override
        public LocalActor actor() {
            return LocalActor.BOUNTY_HUNTER;
        }

        @Override
        public ActiveLocalJob withTimerHours(int nextTimerHours) {
            return new BountyHunt(nextTimerHours);
        }
    }

    /** Active Pirate black-market deal in {@code 1..10}, optionally halved when accepted under a discount offer. */
    record PirateDeal(int timerHours, int dealIndex, boolean halfShare) implements ActiveLocalJob {
        public PirateDeal {
            if (timerHours < 1 || timerHours > Short.MAX_VALUE) {
                throw new IllegalArgumentException("Pirate deal timerHours out of range 1..32767: " + timerHours);
            }
            if (dealIndex < MIN_PIRATE_DEAL_INDEX || dealIndex > MAX_PIRATE_DEAL_INDEX) {
                throw new IllegalArgumentException("Pirate dealIndex out of range 1..10: " + dealIndex);
            }
        }

        @Override
        public LocalActor actor() {
            return LocalActor.PIRATE;
        }

        @Override
        public ActiveLocalJob withTimerHours(int nextTimerHours) {
            return new PirateDeal(nextTimerHours, dealIndex, halfShare);
        }
    }

    /** Active or quoted Spy espionage assignment targeting a valid faction ordinal and report category. */
    record SpyAssignment(int timerHours, int targetFactionOrdinal, SpyReportKind reportKind) implements ActiveLocalJob {
        public SpyAssignment {
            if (timerHours < 0 || timerHours > Short.MAX_VALUE) {
                throw new IllegalArgumentException("Spy assignment timerHours out of range 0..32767: " + timerHours);
            }
            if (!isValidSpyTargetOrdinal(targetFactionOrdinal)) {
                throw new IllegalArgumentException("Invalid Spy targetFactionOrdinal: " + targetFactionOrdinal);
            }
            Objects.requireNonNull(reportKind, "reportKind");
        }

        @Override
        public LocalActor actor() {
            return LocalActor.SPY;
        }

        @Override
        public ActiveLocalJob withTimerHours(int nextTimerHours) {
            return new SpyAssignment(nextTimerHours, targetFactionOrdinal, reportKind);
        }
    }
}
