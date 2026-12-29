package org.openreunion.session.projection;

import org.openreunion.persistence.CampaignSnapshot.UniverseKnowledge;
import org.openreunion.persistence.StrategicState;

/** Privileged observations for verification. Keep these facts separate from the player's view. */
public record CampaignDiagnostics(
        UniverseKnowledge universe,
        StrategicState strategic,
        int sampledDeadline,
        long randomState,
        long gameplayDraws) {}
