package org.openreunion.forces.ground;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Objects;
import org.openreunion.forces.ground.GroundEncounterRoster.AssignedSlot;
import org.openreunion.model.GroundUnitType;

/**
 * Mutable pre-battle unit-assignment state backing the ground assignment screen, holding up to 20 attacker slots,
 * unassigned attacker reserve pools per unit type, and fixed defender slots.
 */
public final class GroundAssignmentDraft {
    private final GroundEncounterRoster roster;
    private final List<AssignedSlot> attackerSlots;
    private final EnumMap<GroundUnitType, Integer> attackerPool;

    /** Creates an interactive assignment draft initialised from {@code roster}. */
    public GroundAssignmentDraft(GroundEncounterRoster roster) {
        this.roster = Objects.requireNonNull(roster, "roster");
        this.attackerSlots = new ArrayList<>(roster.attackerDefaultSlots());
        this.attackerPool = GroundUnitRules.countsFromList(roster.attackerPool());
    }

    /** Returns the backing encounter roster. */
    public GroundEncounterRoster roster() {
        return roster;
    }

    /** Returns an immutable snapshot of current attacker slots. */
    public List<AssignedSlot> attackerSlots() {
        return List.copyOf(attackerSlots);
    }

    /** Returns an immutable snapshot of current attacker reserve pool counts in canonical unit-type order. */
    public List<Integer> attackerPool() {
        return GroundUnitRules.countsToList(attackerPool);
    }

    /** Adds a new slot of {@code type} from the reserve pool up to its type cap; returns false if refused. */
    public boolean assignSlot(GroundUnitType type) {
        Objects.requireNonNull(type, "type");
        if (attackerSlots.size() >= GroundEncounterRoster.MAX_SLOTS) {
            return false;
        }
        int available = attackerPool.get(type);
        if (available <= 0) {
            return false;
        }
        int take = Math.min(available, GroundUnitRules.slotCap(type));
        attackerPool.put(type, available - take);
        attackerSlots.add(new AssignedSlot(type, take));
        return true;
    }

    /** Removes one-based attacker slot {@code oneBasedSlot}, returning its units to the pool and compacting. */
    public boolean removeSlot(int oneBasedSlot) {
        if (oneBasedSlot < 1 || oneBasedSlot > attackerSlots.size()) {
            return false;
        }
        AssignedSlot removed = attackerSlots.remove(oneBasedSlot - 1);
        attackerPool.merge(removed.type(), removed.count(), Integer::sum);
        return true;
    }

    /**
     * Adjusts one-based attacker slot {@code oneBasedSlot} by {@code delta} ({@code +1} from pool up to cap, or
     * {@code -1} back to pool down to {@code 0}).
     */
    public boolean adjustSlot(int oneBasedSlot, int delta) {
        if (oneBasedSlot < 1 || oneBasedSlot > attackerSlots.size()) {
            return false;
        }
        if (delta != 1 && delta != -1) {
            return false;
        }
        AssignedSlot slot = attackerSlots.get(oneBasedSlot - 1);
        GroundUnitType type = slot.type();
        int available = attackerPool.get(type);
        if (delta == 1) {
            if (available <= 0 || slot.count() >= GroundUnitRules.slotCap(type)) {
                return false;
            }
            attackerPool.put(type, available - 1);
            attackerSlots.set(oneBasedSlot - 1, new AssignedSlot(type, slot.count() + 1));
            return true;
        }
        if (slot.count() <= 0) {
            return false;
        }
        attackerPool.put(type, available + 1);
        attackerSlots.set(oneBasedSlot - 1, new AssignedSlot(type, slot.count() - 1));
        return true;
    }
}
