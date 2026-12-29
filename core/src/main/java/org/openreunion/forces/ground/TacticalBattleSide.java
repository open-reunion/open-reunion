package org.openreunion.forces.ground;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.openreunion.forces.ground.GroundCombatSimulator.UnitSnapshot;
import org.openreunion.model.CardinalDirection;
import org.openreunion.model.GroundUnitType;

/** Encapsulates one side's strategic totals, unassigned reserve pool, and active {@code 1..20} combat unit slots. */
final class TacticalBattleSide {
    private static final int MAX_ENEMY_DISTANCE_SENTINEL = 1000;
    private static final int COLUMN_SIZE = 9;
    private static final int MAX_ROW_SPAN = 8;

    private final boolean attackerSide;
    private final Map<GroundUnitType, Integer> totals;
    private final Map<GroundUnitType, Integer> attackStrength;
    private final Map<GroundUnitType, Integer> defenceStrength;
    private final Map<GroundUnitType, Integer> reservePool;
    private final TacticalUnit[] combatUnits;

    TacticalBattleSide(
            boolean attackerSide,
            List<Integer> totals,
            List<Integer> attackStrength,
            List<Integer> defenceStrength,
            List<Integer> reservePool,
            List<GroundEncounterRoster.AssignedSlot> assignedSlots) {
        this.attackerSide = attackerSide;
        this.totals = GroundUnitRules.immutableCountsFromList(totals);
        this.attackStrength = GroundUnitRules.immutableCountsFromList(attackStrength);
        this.defenceStrength = GroundUnitRules.immutableCountsFromList(defenceStrength);
        this.reservePool = GroundUnitRules.immutableCountsFromList(reservePool);
        this.combatUnits = new TacticalUnit[assignedSlots.size()];
        for (int i = 0; i < assignedSlots.size(); i++) {
            GroundEncounterRoster.AssignedSlot slot = assignedSlots.get(i);
            combatUnits[i] = new TacticalUnit(slot.type(), slot.count(), CardinalDirection.EAST);
        }
    }

    boolean isAttackerSide() {
        return attackerSide;
    }

    int slotCount() {
        return combatUnits.length;
    }

    TacticalUnit combatUnit(int oneBasedSlot) {
        return combatUnits[oneBasedSlot - 1];
    }

    TacticalUnit findCombatUnit(int oneBasedSlot) {
        if (oneBasedSlot < 1 || oneBasedSlot > combatUnits.length) {
            return null;
        }
        return combatUnits[oneBasedSlot - 1];
    }

    boolean isLiveUnit(int oneBasedSlot) {
        TacticalUnit unit = findCombatUnit(oneBasedSlot);
        return unit != null && unit.isAlive();
    }

    int totalFor(GroundUnitType type) {
        return totals.get(type);
    }

    int attackFor(GroundUnitType type) {
        return attackStrength.get(type);
    }

    int defenceFor(GroundUnitType type) {
        return defenceStrength.get(type);
    }

    List<Integer> totalsList() {
        return GroundUnitRules.countsToList(totals);
    }

    List<Integer> reservePoolList() {
        return GroundUnitRules.countsToList(reservePool);
    }

    List<Integer> survivorTotalsList() {
        var survivors = new EnumMap<GroundUnitType, Integer>(GroundUnitType.class);
        survivors.putAll(reservePool);
        for (TacticalUnit unit : combatUnits) {
            survivors.merge(unit.type(), unit.count(), Integer::sum);
        }
        return GroundUnitRules.countsToList(survivors);
    }

    void deployFormation() {
        int count = combatUnits.length;
        for (int slot = 1; slot <= count; slot++) {
            TacticalUnit unit = combatUnits[slot - 1];
            int column = (slot - 1) / COLUMN_SIZE;
            int rowSpan = Math.min(count - (slot / COLUMN_SIZE), MAX_ROW_SPAN);
            int halfSpan = rowSpan / 2;
            int x = attackerSide ? column + 2 : 13 - column;
            int y = ((slot - 1) % COLUMN_SIZE) + 4 - halfSpan;
            unit.setPosition(x, y);
            unit.setDirection(CardinalDirection.EAST);
            unit.setStep(0);
            unit.setMoving(false);
            unit.setMoveDelay(attackerSide ? 1 : 0);
            unit.setCooldown(0);
            unit.assignOrder(UnitOrder.Hold.INSTANCE);
        }
    }

    void assignInitialTargets(TacticalBattleSide opposing) {
        for (TacticalUnit unit : combatUnits) {
            int nearest = findNearestLiveSlot(unit, opposing);
            if (nearest > 0) {
                unit.assignOrder(new UnitOrder.AttackSlot(nearest));
            } else {
                unit.assignOrder(UnitOrder.Hold.INSTANCE);
            }
        }
    }

    int findNearestLiveSlot(TacticalUnit origin, TacticalBattleSide opposing) {
        short best = MAX_ENEMY_DISTANCE_SENTINEL;
        int bestSlot = 0;
        for (int slot = 1; slot <= opposing.combatUnits.length; slot++) {
            TacticalUnit candidate = opposing.combatUnits[slot - 1];
            if (!candidate.isAlive()) {
                continue;
            }
            short distSq = (short) BattlefieldGeometry.squaredTileDistance(origin, candidate);
            if (distSq < best) {
                best = distSq;
                bestSlot = slot;
            }
        }
        return bestSlot;
    }

    boolean hasAnyLiveUnits() {
        for (TacticalUnit unit : combatUnits) {
            if (unit.isAlive()) {
                return true;
            }
        }
        return false;
    }

    boolean hasDrainingDeathEffects() {
        for (TacticalUnit unit : combatUnits) {
            if (unit.isDrainingDeathEffect()) {
                return true;
            }
        }
        return false;
    }

    void appendSnapshots(List<UnitSnapshot> out) {
        for (int slot = 1; slot <= combatUnits.length; slot++) {
            out.add(combatUnits[slot - 1].toSnapshot(attackerSide, slot));
        }
    }
}
