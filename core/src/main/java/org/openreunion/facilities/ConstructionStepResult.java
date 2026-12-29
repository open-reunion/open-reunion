package org.openreunion.facilities;

import java.util.List;
import java.util.Objects;
import org.openreunion.entity.EntityId;
import org.openreunion.forces.Forces;

/** Outcome of one ordered hourly construction pass across all active facilities. */
public record ConstructionStepResult(Forces updatedForces, List<EntityId> completedFacilities) {
    public ConstructionStepResult {
        Objects.requireNonNull(updatedForces, "updatedForces");
        completedFacilities = List.copyOf(completedFacilities);
    }
}
