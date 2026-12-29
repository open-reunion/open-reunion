package org.openreunion.forces.ground;

import java.util.List;
import java.util.Objects;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.model.GroundUnitType;

/**
 * Source-collected tactical ground forces, aggregate side attack/defence sums, default 20-slot assignments, and
 * attacker overflow reserve pool assembled on the exact target body or moon.
 */
public record GroundEncounterRoster(
        BodyRef battleBody,
        boolean playerAttack,
        List<Integer> attackerTotals,
        List<Integer> attackerAttack,
        List<Integer> attackerDefence,
        List<Integer> defenderTotals,
        List<Integer> defenderAttack,
        List<Integer> defenderDefence,
        List<AssignedSlot> attackerDefaultSlots,
        List<Integer> attackerPool,
        List<AssignedSlot> defenderSlots) {

    public static final int MAX_SLOTS = 20;

    public GroundEncounterRoster {
        Objects.requireNonNull(battleBody, "battleBody");
        attackerTotals = copyFour(attackerTotals, "attackerTotals");
        attackerAttack = copyFour(attackerAttack, "attackerAttack");
        attackerDefence = copyFour(attackerDefence, "attackerDefence");
        defenderTotals = copyFour(defenderTotals, "defenderTotals");
        defenderAttack = copyFour(defenderAttack, "defenderAttack");
        defenderDefence = copyFour(defenderDefence, "defenderDefence");
        attackerPool = copyFour(attackerPool, "attackerPool");
        Objects.requireNonNull(attackerDefaultSlots, "attackerDefaultSlots");
        Objects.requireNonNull(defenderSlots, "defenderSlots");
        if (attackerDefaultSlots.size() > MAX_SLOTS || defenderSlots.size() > MAX_SLOTS) {
            throw new IllegalArgumentException("Assigned slot count cannot exceed " + MAX_SLOTS);
        }
        attackerDefaultSlots = List.copyOf(attackerDefaultSlots);
        defenderSlots = List.copyOf(defenderSlots);
    }

    /** Single tactical unit slot assigned on the ground battlefield. */
    public record AssignedSlot(GroundUnitType type, int count) {
        public AssignedSlot {
            Objects.requireNonNull(type, "type");
            if (count < 0) {
                throw new IllegalArgumentException("Assigned slot count cannot be negative: " + count);
            }
        }

        /** Returns the baseline display strength shown in pre-battle assignment cards. */
        public int displayStrength() {
            return GroundUnitRules.displayStrength(type, count);
        }
    }

    private static List<Integer> copyFour(List<Integer> raw, String label) {
        Objects.requireNonNull(raw, label);
        if (raw.size() != GroundUnitType.values().length) {
            throw new IllegalArgumentException(label + " must contain exactly 4 elements");
        }
        return List.copyOf(raw);
    }
}
