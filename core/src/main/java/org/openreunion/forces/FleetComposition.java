package org.openreunion.forces;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Fixed 2-by-4 grid of {@link FleetUnitSlot} entries backing mobile player fleet equipment. */
public record FleetComposition(List<FleetUnitSlot> slots) {
    public static final int ROW_COUNT = 2;
    public static final int SLOTS_PER_ROW = 4;
    public static final int TOTAL_SLOTS = ROW_COUNT * SLOTS_PER_ROW;

    private static final FleetComposition EMPTY = new FleetComposition(List.of(
            FleetUnitSlot.ZERO,
            FleetUnitSlot.ZERO,
            FleetUnitSlot.ZERO,
            FleetUnitSlot.ZERO,
            FleetUnitSlot.ZERO,
            FleetUnitSlot.ZERO,
            FleetUnitSlot.ZERO,
            FleetUnitSlot.ZERO));

    public FleetComposition {
        Objects.requireNonNull(slots, "slots");
        slots = List.copyOf(slots);
        if (slots.size() != TOTAL_SLOTS) {
            throw new IllegalArgumentException("Fleet composition requires 8 slots, got " + slots.size());
        }
    }

    /** Returns an empty fleet composition with zero ships and zero attachments in every slot. */
    public static FleetComposition empty() {
        return EMPTY;
    }

    /** Returns the slot at physical {@code row} ({@code 0..1}) and {@code slotIndex} ({@code 0..3}). */
    public FleetUnitSlot slot(int row, int slotIndex) {
        return slots.get(flatIndex(row, slotIndex));
    }

    /** Returns a copy with physical ({@code row}, {@code slotIndex}) replaced by {@code updated}. */
    public FleetComposition withSlot(int row, int slotIndex, FleetUnitSlot updated) {
        Objects.requireNonNull(updated, "updated");
        int index = flatIndex(row, slotIndex);
        var copy = new ArrayList<FleetUnitSlot>(slots);
        copy.set(index, updated);
        return new FleetComposition(copy);
    }

    /** Returns whether all four unit counts in physical {@code row} ({@code 0..1}) are zero. */
    public boolean rowCountsEmpty(int row) {
        checkRow(row);
        for (int s = 0; s < SLOTS_PER_ROW; s++) {
            if (slot(row, s).count() != 0) {
                return false;
            }
        }
        return true;
    }

    private static int flatIndex(int row, int slotIndex) {
        checkRow(row);
        if (slotIndex < 0 || slotIndex >= SLOTS_PER_ROW) {
            throw new IllegalArgumentException("Slot index out of range 0..3: " + slotIndex);
        }
        return row * SLOTS_PER_ROW + slotIndex;
    }

    private static void checkRow(int row) {
        if (row < 0 || row >= ROW_COUNT) {
            throw new IllegalArgumentException("Row index out of range 0..1: " + row);
        }
    }
}
