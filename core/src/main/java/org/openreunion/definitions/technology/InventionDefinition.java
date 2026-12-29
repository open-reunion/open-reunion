package org.openreunion.definitions.technology;

import java.util.Objects;
import org.openreunion.definitions.DefinitionKey;

/**
 * Immutable technology invention definition owning research prerequisites in canonical research traversal order.
 *
 * <p>Reverse associations to recipes and unlocked facilities are owned by Manufacturing and Facilities and indexed by
 * {@code DefinitionCatalogue}.
 */
public record InventionDefinition(DefinitionKey.InventionId id, ResearchRequirement research) {
    public InventionDefinition {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(research, "research");
    }
}
