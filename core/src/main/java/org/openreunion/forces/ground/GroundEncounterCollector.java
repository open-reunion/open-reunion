package org.openreunion.forces.ground;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Objects;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.OrderedEntityRegistry.Entry;
import org.openreunion.forces.FleetUnitSlot;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.LocalForce;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.forces.ground.GroundEncounterRoster.AssignedSlot;
import org.openreunion.forces.ground.GroundParticipantScope.ForeignParticipant;
import org.openreunion.forces.ground.GroundParticipantScope.GarrisonParticipant;
import org.openreunion.model.BattleSide;
import org.openreunion.model.GroundUnitType;
import org.openreunion.politics.Politics;

/**
 * Collects tactical ground combat forces, aggregate weapon and unit strengths, default 20-slot assignments, and
 * attacker reserve pools on the exact target body or moon without mutating strategic state.
 */
public final class GroundEncounterCollector {
    private GroundEncounterCollector() {}

    /** Collects the ground encounter roster on {@code battleBody} without mutating strategic state. */
    public static GroundEncounterRoster collect(
            Politics politics, Forces forces, BodyRef battleBody, boolean playerAttack) {
        Objects.requireNonNull(politics, "politics");
        Objects.requireNonNull(forces, "forces");
        Objects.requireNonNull(battleBody, "battleBody");

        EnumMap<GroundUnitType, Integer> attackerTotals = GroundUnitRules.zeroedCounts();
        EnumMap<GroundUnitType, Integer> attackerAttack = GroundUnitRules.zeroedCounts();
        EnumMap<GroundUnitType, Integer> attackerDefence = GroundUnitRules.zeroedCounts();
        EnumMap<GroundUnitType, Integer> defenderTotals = GroundUnitRules.zeroedCounts();
        EnumMap<GroundUnitType, Integer> defenderAttack = GroundUnitRules.zeroedCounts();
        EnumMap<GroundUnitType, Integer> defenderDefence = GroundUnitRules.zeroedCounts();

        for (Entry<PlayerFleet> entry : GroundParticipantScope.playerMobileArmies(forces, battleBody)) {
            PlayerFleet fleet = entry.value();
            for (GroundUnitType type : GroundUnitType.values()) {
                FleetUnitSlot slot = fleet.composition().slot(1, GroundUnitRules.fleetSlotIndex(type));
                int attack = slot.attachment(1) * GroundUnitRules.weaponWeight(1)
                        + slot.attachment(0) * GroundUnitRules.weaponWeight(0);
                int defence = slot.attachment(2) * GroundUnitRules.weaponWeight(2);
                add(attackerAttack, type, attack);
                add(attackerDefence, type, defence);
                add(attackerTotals, type, slot.count());
            }
        }

        for (Entry<LocalForce> entry : GroundParticipantScope.playerLocalForces(forces, battleBody)) {
            LocalForce local = entry.value();
            for (GroundUnitType type : GroundUnitType.values()) {
                List<Integer> weapons = local.weapons().countsFor(GroundUnitRules.unitClass(type));
                int attack = weapons.get(1) * GroundUnitRules.weaponWeight(1)
                        + weapons.get(0) * GroundUnitRules.weaponWeight(0);
                int defence = weapons.get(2) * GroundUnitRules.weaponWeight(2);
                int count = local.units().counts().getOrDefault(GroundUnitRules.unitClass(type), 0);
                add(attackerAttack, type, attack);
                add(attackerDefence, type, defence);
                add(attackerTotals, type, count);
            }
        }

        for (ForeignParticipant participant : GroundParticipantScope.foreignForces(politics, forces, battleBody)) {
            boolean attackerSide = participant.side() == BattleSide.ATTACKER;
            EnumMap<GroundUnitType, Integer> sideTotals = attackerSide ? attackerTotals : defenderTotals;
            EnumMap<GroundUnitType, Integer> sideAttack = attackerSide ? attackerAttack : defenderAttack;
            EnumMap<GroundUnitType, Integer> sideDefence = attackerSide ? attackerDefence : defenderDefence;
            var counts = participant.entry().value().units().counts();
            for (GroundUnitType type : GroundUnitType.values()) {
                int unitWord = counts.getOrDefault(GroundUnitRules.unitClass(type), 0) & 0xFFFF;
                add(sideTotals, type, unitWord);
                // Foreign force products wrap in 16 bits before zero-extension into 32-bit side accumulators.
                add(sideAttack, type, (unitWord * GroundUnitRules.alienAttack(type)) & 0xFFFF);
                add(sideDefence, type, (unitWord * GroundUnitRules.alienDefence(type)) & 0xFFFF);
            }
        }

        GarrisonParticipant garrison = GroundParticipantScope.bodyGarrison(politics, forces, battleBody)
                .orElse(null);
        if (garrison != null) {
            boolean attackerSide = garrison.side() == BattleSide.ATTACKER;
            EnumMap<GroundUnitType, Integer> sideTotals = attackerSide ? attackerTotals : defenderTotals;
            EnumMap<GroundUnitType, Integer> sideAttack = attackerSide ? attackerAttack : defenderAttack;
            var counts = garrison.garrison().units().counts();
            for (GroundUnitType type : GroundUnitType.values()) {
                int count = counts.getOrDefault(GroundUnitRules.unitClass(type), 0);
                add(sideTotals, type, count);
                add(sideAttack, type, GroundUnitRules.alienAttack(type) * count);
                if (!attackerSide) {
                    // Allied body garrisons omit projectile defence while hostile garrisons contribute it.
                    add(defenderDefence, type, GroundUnitRules.alienDefence(type) * count);
                }
            }
        }

        var attackerScratch = new EnumMap<>(attackerTotals);
        List<AssignedSlot> attackerDefaultSlots = fillSlots(attackerScratch);
        var defenderScratch = new EnumMap<>(defenderTotals);
        List<AssignedSlot> defenderSlots = fillSlots(defenderScratch);

        return new GroundEncounterRoster(
                battleBody,
                playerAttack,
                GroundUnitRules.countsToList(attackerTotals),
                GroundUnitRules.countsToList(attackerAttack),
                GroundUnitRules.countsToList(attackerDefence),
                GroundUnitRules.countsToList(defenderTotals),
                GroundUnitRules.countsToList(defenderAttack),
                GroundUnitRules.countsToList(defenderDefence),
                attackerDefaultSlots,
                GroundUnitRules.countsToList(attackerScratch),
                defenderSlots);
    }

    private static List<AssignedSlot> fillSlots(EnumMap<GroundUnitType, Integer> scratchTotals) {
        var slots = new ArrayList<AssignedSlot>();
        for (GroundUnitType type : GroundUnitType.values()) {
            int remaining = scratchTotals.get(type);
            while (remaining > 0 && slots.size() < GroundEncounterRoster.MAX_SLOTS) {
                int take = Math.min(remaining, GroundUnitRules.slotCap(type));
                remaining -= take;
                slots.add(new AssignedSlot(type, take));
            }
            scratchTotals.put(type, remaining);
        }
        return slots;
    }

    private static void add(EnumMap<GroundUnitType, Integer> counts, GroundUnitType type, int delta) {
        counts.merge(type, delta, Integer::sum);
    }
}
