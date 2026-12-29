package org.openreunion.facilities;

import java.util.Objects;
import java.util.Optional;
import org.openreunion.entity.EntityId;
import org.openreunion.forces.Forces;

/** Result of executing manual facility placement, including any housing bonus and updated force capacity. */
public record PlacementResult(
        PlacementOutcome outcome,
        Optional<EntityId> facilityId,
        int populationDelta,
        Forces updatedForces,
        boolean continueBuildMode) {
    public PlacementResult {
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(facilityId, "facilityId");
        Objects.requireNonNull(updatedForces, "updatedForces");
    }

    static PlacementResult refused(PlacementOutcome outcome, Forces forces) {
        return new PlacementResult(outcome, Optional.empty(), 0, forces, false);
    }
}
