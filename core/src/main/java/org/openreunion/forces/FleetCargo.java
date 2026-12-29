package org.openreunion.forces;

import java.util.List;
import java.util.Objects;
import org.openreunion.model.OreAmounts;
import org.openreunion.stores.OreStock;

/** Immutable ship cargo hold holding six signed 32-bit ore quantities and thirteen item-slot counts. */
public record FleetCargo(OreStock ores, List<Integer> items) {
    public static final int ITEM_SLOT_COUNT = 13;

    private static final FleetCargo EMPTY =
            new FleetCargo(OreStock.ZERO, List.of(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0));

    public FleetCargo {
        Objects.requireNonNull(ores, "ores");
        Objects.requireNonNull(items, "items");
        items = List.copyOf(items);
        if (items.size() != ITEM_SLOT_COUNT) {
            throw new IllegalArgumentException("Cargo items require 13 slots, got " + items.size());
        }
        for (int i = 0; i < ITEM_SLOT_COUNT; i++) {
            int value = items.get(i);
            if (value < 0 || value > FleetUnitSlot.MAX_WORD_VALUE) {
                throw new IllegalArgumentException("Cargo item count out of range at slot " + i + ": " + value);
            }
        }
    }

    /** Convenience constructor converting non-negative {@link OreAmounts} into a signed {@link OreStock}. */
    public FleetCargo(OreAmounts ores, List<Integer> items) {
        this(OreStock.fromAmounts(ores), items);
    }

    /** Returns an empty cargo hold with zero ores and zero items. */
    public static FleetCargo empty() {
        return EMPTY;
    }

    /** Returns whether both all six ore slots and all thirteen item slots are zero. */
    public boolean isEmpty() {
        if (!ores.equals(OreStock.ZERO)) {
            return false;
        }
        for (int count : items) {
            if (count != 0) {
                return false;
            }
        }
        return true;
    }
}
