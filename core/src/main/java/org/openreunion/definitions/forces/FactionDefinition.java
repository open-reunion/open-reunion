package org.openreunion.definitions.forces;

import java.util.Objects;
import org.openreunion.definitions.DefinitionKey;

/**
 * Immutable foreign faction identity in canonical diplomacy visit order.
 *
 * <p>Mutable campaign facts (current home, credits, speed, weapon capabilities, relation, and alive status) belong to
 * campaign Politics seed/state rather than immutable faction identity definitions.
 */
public record FactionDefinition(DefinitionKey.FactionId id) {
    public FactionDefinition {
        Objects.requireNonNull(id, "id");
    }
}
