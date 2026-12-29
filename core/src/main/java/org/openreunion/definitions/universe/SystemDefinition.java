package org.openreunion.definitions.universe;

import java.util.List;
import java.util.Objects;
import org.openreunion.definitions.DefinitionKey;

/**
 * Immutable star-system definition preserving canonical traversal order and explicit parent-planet topology.
 *
 * <p>Derives {@link #planetCount()} directly from {@link #planets()} rather than storing a second redundant scalar.
 */
public record SystemDefinition(DefinitionKey.SystemId id, List<BodyRef.Planet> planets) {
    public SystemDefinition {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(planets, "planets");
        if (planets.isEmpty()) {
            throw new IllegalArgumentException("System " + id.value() + " must declare at least one planet");
        }
        planets = List.copyOf(planets);
        for (int i = 0; i < planets.size(); i++) {
            var planet = Objects.requireNonNull(planets.get(i), "planet");
            if (!planet.system().equals(id)) {
                throw new IllegalArgumentException("Planet " + planet + " does not belong to system " + id.value());
            }
            if (planet.planetOrdinal() != i + 1) {
                throw new IllegalArgumentException("System " + id.value() + " planet ordinal must be contiguous "
                        + (i + 1) + " but got " + planet.planetOrdinal());
            }
        }
    }

    /** Returns the number of parent planets in this star system. */
    public int planetCount() {
        return planets.size();
    }
}
