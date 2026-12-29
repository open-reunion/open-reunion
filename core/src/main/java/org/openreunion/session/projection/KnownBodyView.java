package org.openreunion.session.projection;

import java.util.Objects;

/** Public player-visible summary of a known celestial body. */
public record KnownBodyView(
        String bodyId,
        String systemId,
        String displayName,
        boolean surveyed,
        int infoLevel,
        boolean miningReady,
        boolean visited) {
    public KnownBodyView {
        Objects.requireNonNull(bodyId, "bodyId");
        Objects.requireNonNull(systemId, "systemId");
        Objects.requireNonNull(displayName, "displayName");
        if (bodyId.isBlank() || systemId.isBlank()) {
            throw new IllegalArgumentException("bodyId and systemId must be non-blank");
        }
        if (infoLevel < 0 || infoLevel > 100) {
            throw new IllegalArgumentException("infoLevel out of range: " + infoLevel);
        }
    }
}
