package org.openreunion.session.projection;

import java.util.List;
import java.util.Objects;
import org.openreunion.model.HeroId;
import org.openreunion.time.GameDate;

/**
 * Redacted player-visible campaign state exposed by {@link SessionProjection}.
 *
 * <p>Excludes privileged internal facts such as RNG seeds/cursors, hidden bodies, and internal story deadlines.
 */
public sealed interface CampaignView permits CampaignView.None, CampaignView.Active {

    /** No campaign has been created in this session. */
    record None() implements CampaignView {}

    /** Active campaign state at the current coherent execution boundary. */
    record Active(
            String campaignId,
            HeroId hero,
            GameDate date,
            int opportunityCounter,
            CampaignResources resources,
            int facilityCount,
            int storyGrade,
            int elapsedHours,
            int lastCommandElapsedHours,
            boolean owedHourPending,
            List<KnownBodyView> knownBodies,
            List<LocalForceView> localForces,
            PendingNoticeView pendingNotice,
            ColonyEconomyView economy)
            implements CampaignView {

        public Active {
            Objects.requireNonNull(campaignId, "campaignId");
            Objects.requireNonNull(hero, "hero");
            Objects.requireNonNull(date, "date");
            Objects.requireNonNull(resources, "resources");
            Objects.requireNonNull(knownBodies, "knownBodies");
            Objects.requireNonNull(localForces, "localForces");
            Objects.requireNonNull(pendingNotice, "pendingNotice");
            Objects.requireNonNull(economy, "economy");
            if (campaignId.isBlank()) {
                throw new IllegalArgumentException("campaignId must be non-blank");
            }
            if (opportunityCounter < 0 || facilityCount < 0 || elapsedHours < 0 || lastCommandElapsedHours < 0) {
                throw new IllegalArgumentException("Campaign counters cannot be negative");
            }
            knownBodies = List.copyOf(knownBodies);
            localForces = List.copyOf(localForces);
        }
    }
}
