package org.openreunion.definitions.manufacturing;

import java.util.Objects;
import org.openreunion.definitions.DefinitionKey;
import org.openreunion.model.OreAmounts;

/**
 * Immutable manufacturing recipe for a producible item linked to its owning invention.
 *
 * <p>Knowledge-only inventions have no manufacturing recipe; every valid recipe designates its production site via
 * {@link BuildSite}.
 */
public record ManufacturingRecipe(
        DefinitionKey.RecipeId id,
        DefinitionKey.ItemId item,
        DefinitionKey.InventionId invention,
        int price,
        int workPerPiece,
        OreAmounts ores,
        BuildSite buildSite) {

    public ManufacturingRecipe {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(item, "item");
        Objects.requireNonNull(invention, "invention");
        Objects.requireNonNull(ores, "ores");
        Objects.requireNonNull(buildSite, "buildSite");
        if (price < 0 || workPerPiece < 0) {
            throw new IllegalArgumentException(
                    "Recipe price and workPerPiece must be non-negative: price=" + price + ", work=" + workPerPiece);
        }
    }

    /** Returns {@code true} when this recipe can be manufactured directly at home facilities. */
    public boolean isHomeManufacturable() {
        return buildSite == BuildSite.HOME;
    }

    /** Returns {@code true} when this recipe requires an orbital space station for production. */
    public boolean requiresSpaceStation() {
        return buildSite == BuildSite.ORBITAL_STATION;
    }
}
