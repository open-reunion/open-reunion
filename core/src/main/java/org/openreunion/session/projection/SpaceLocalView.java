package org.openreunion.session.projection;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.openreunion.collections.UnmodifiableEnumMap;
import org.openreunion.collections.UnmodifiableEnumSet;
import org.openreunion.model.EranMissionTarget;
import org.openreunion.model.LocalActor;
import org.openreunion.model.SpaceLocalFlag;
import org.openreunion.model.SpyReportKind;

/** Visible Space Local availability, active jobs, active dialogue state, and story flags. */
public record SpaceLocalView(
        Map<LocalActor, Integer> availability,
        List<LocalJobView> activeJobs,
        PendingOfferView pendingOffer,
        Set<SpaceLocalFlag> localFlags) {

    public SpaceLocalView {
        Objects.requireNonNull(activeJobs, "activeJobs");
        Objects.requireNonNull(pendingOffer, "pendingOffer");
        availability = UnmodifiableEnumMap.copyOf(LocalActor.class, availability);
        activeJobs = List.copyOf(activeJobs);
        localFlags = UnmodifiableEnumSet.copyOf(SpaceLocalFlag.class, localFlags);
    }

    /** Returns an empty Space Local projection with no availability, jobs, active offer, or flags. */
    public static SpaceLocalView empty() {
        return new SpaceLocalView(
                UnmodifiableEnumMap.empty(LocalActor.class),
                List.of(),
                new PendingOfferView.None(),
                UnmodifiableEnumSet.empty(SpaceLocalFlag.class));
    }

    /** Returns whether {@code flag} is set, or {@code false} when unset or omitted. */
    public boolean hasFlag(SpaceLocalFlag flag) {
        Objects.requireNonNull(flag, "flag");
        return localFlags.contains(flag);
    }

    /** Open Space Local interaction offer state. */
    public sealed interface PendingOfferView permits PendingOfferView.None, PendingOfferView.Active {
        record None() implements PendingOfferView {}

        record Active(
                LocalActor actor,
                int menuIndex,
                List<Integer> questions,
                boolean replied,
                int questionId,
                int replyLine,
                int nextMenuIndex,
                int quotedTargetFactionOrdinal,
                long offerPrice,
                int replyVariant,
                int activeDealIndex)
                implements PendingOfferView {
            public Active {
                Objects.requireNonNull(actor, "actor");
                Objects.requireNonNull(questions, "questions");
                questions = List.copyOf(questions);
            }
        }
    }

    /** Scheduled Space Local actor countdown or quote entry. */
    public sealed interface LocalJobView
            permits LocalJobView.EranMission,
                    LocalJobView.BountyHunt,
                    LocalJobView.PirateDeal,
                    LocalJobView.SpyAssignment {

        LocalActor actor();

        int timerHours();

        record EranMission(int timerHours, EranMissionTarget target) implements LocalJobView {
            public EranMission {
                Objects.requireNonNull(target, "target");
            }

            @Override
            public LocalActor actor() {
                return LocalActor.ERAN;
            }
        }

        record BountyHunt(int timerHours) implements LocalJobView {
            @Override
            public LocalActor actor() {
                return LocalActor.BOUNTY_HUNTER;
            }
        }

        record PirateDeal(int timerHours, int dealIndex, boolean halfShare) implements LocalJobView {
            @Override
            public LocalActor actor() {
                return LocalActor.PIRATE;
            }
        }

        record SpyAssignment(int timerHours, int targetFactionOrdinal, SpyReportKind reportKind)
                implements LocalJobView {
            public SpyAssignment {
                Objects.requireNonNull(reportKind, "reportKind");
            }

            @Override
            public LocalActor actor() {
                return LocalActor.SPY;
            }
        }
    }
}
