package org.openreunion.session.projection;

import java.util.Objects;

/** Player-visible placed or queued facility summary. */
public record FacilityView(
        String facilityId,
        String typeId,
        String bodyId,
        int column,
        int row,
        int remainingWork,
        int output,
        boolean powered,
        int workers,
        int energy,
        int working) {
    public FacilityView {
        Objects.requireNonNull(facilityId, "facilityId");
        Objects.requireNonNull(typeId, "typeId");
        Objects.requireNonNull(bodyId, "bodyId");
    }
}
