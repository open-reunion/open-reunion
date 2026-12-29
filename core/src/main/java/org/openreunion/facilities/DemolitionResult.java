package org.openreunion.facilities;

import java.util.Objects;
import org.openreunion.forces.Forces;

/** Result of executing facility demolition, including unassigned-droid updates and rebalanced forces. */
public record DemolitionResult(
        DemolitionOutcome outcome, int updatedBodyDroids, boolean returnedDroidToLocalForce, Forces updatedForces) {
    public DemolitionResult {
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(updatedForces, "updatedForces");
    }
}
