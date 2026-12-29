package org.openreunion.facilities;

import java.util.Map;
import java.util.Objects;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.forces.Forces;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.personnel.PersonnelState;
import org.openreunion.treasury.Treasury;

/** Grouped inputs required to validate, fund, register, and balance a manual facility placement. */
public record FacilityPlacementContext(
        DefinitionCatalogue catalogue,
        BodyRef body,
        FacilityTypeId typeId,
        int column,
        int row,
        SurfaceTerrain terrain,
        boolean ownedByPlayer,
        boolean foundedColony,
        boolean mineable,
        int detoxinRichness,
        Map<InventionId, ResearchKnowledge> inventions,
        PersonnelState personnel,
        Treasury treasury,
        Forces forces,
        int population,
        int solarSatellites,
        boolean extendedBuildings,
        boolean repeatBuildEnabled,
        boolean shiftHeld) {
    public FacilityPlacementContext {
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(typeId, "typeId");
        Objects.requireNonNull(terrain, "terrain");
        Objects.requireNonNull(inventions, "inventions");
        Objects.requireNonNull(personnel, "personnel");
        Objects.requireNonNull(treasury, "treasury");
        Objects.requireNonNull(forces, "forces");
        inventions = Map.copyOf(inventions);
    }
}
