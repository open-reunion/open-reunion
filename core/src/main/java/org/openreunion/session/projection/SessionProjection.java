package org.openreunion.session.projection;

import java.util.List;
import java.util.Objects;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.SessionHealth;
import org.openreunion.session.SessionId;

/** Immutable point-in-time read model assembled for presentation and headless consumers. */
public record SessionProjection(
        SessionId sessionId,
        long revision,
        SessionHealth health,
        NavigationScreen activeScreen,
        boolean campaignCreated,
        MediaStateProjection mediaState,
        ImprovementSelections improvementSelections,
        CampaignView campaign,
        SaveRequestStatus saveRequestStatus,
        List<String> legalNextCommands) {

    public SessionProjection {
        Objects.requireNonNull(sessionId, "sessionId");
        if (revision < 0L) {
            throw new IllegalArgumentException("revision cannot be negative: " + revision);
        }
        Objects.requireNonNull(health, "health");
        Objects.requireNonNull(activeScreen, "activeScreen");
        Objects.requireNonNull(mediaState, "mediaState");
        Objects.requireNonNull(improvementSelections, "improvementSelections");
        Objects.requireNonNull(campaign, "campaign");
        Objects.requireNonNull(saveRequestStatus, "saveRequestStatus");
        Objects.requireNonNull(legalNextCommands, "legalNextCommands");
        legalNextCommands = List.copyOf(legalNextCommands);
    }
}
