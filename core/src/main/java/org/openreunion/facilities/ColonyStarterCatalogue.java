package org.openreunion.facilities;

import java.util.List;
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.StandardCampaignKeys.Facilities;

/** Canonical paid-colonisation pricing, capacity limit, and six starter-building catalogue entries. */
public final class ColonyStarterCatalogue {
    public static final long BASE_COLONY_COST = 100_000L;
    public static final int SLOT_COUNT = 6;
    public static final int MAX_PENDING_SETUPS = 10;

    /** Fixed starter-slot layout on the Colonisation screen. */
    public record Entry(
            int slotIndex,
            FacilityTypeId facilityTypeId,
            int screenX,
            int screenY,
            int hotspotColumns,
            int hotspotRows) {}

    private static final List<Entry> ENTRIES = List.of(
            new Entry(1, Facilities.NUCLEAR_GENERATOR, 6, 130, 4, 4),
            new Entry(2, Facilities.WINDTRAP, 74, 130, 2, 2),
            new Entry(3, Facilities.BUILDER_PLANT, 110, 130, 4, 4),
            new Entry(4, Facilities.MINE, 178, 130, 3, 3),
            new Entry(5, Facilities.RADAR, 230, 130, 3, 3),
            new Entry(6, Facilities.HOUSING, 282, 130, 2, 2));

    private ColonyStarterCatalogue() {}

    /** Returns the ordered six starter building entries ({@code 1..6}). */
    public static List<Entry> entries() {
        return ENTRIES;
    }

    /** Returns the entry for 1-based slot index {@code 1..6}. */
    public static Entry slot(int slotIndex) {
        if (slotIndex < 1 || slotIndex > SLOT_COUNT) {
            throw new IllegalArgumentException("Starter slot index out of range 1..6: " + slotIndex);
        }
        return ENTRIES.get(slotIndex - 1);
    }

    /** Returns the canonical {@link FacilityTypeId} for 1-based slot index {@code 1..6}. */
    public static FacilityTypeId facilityTypeId(int slotIndex) {
        return slot(slotIndex).facilityTypeId();
    }
}
