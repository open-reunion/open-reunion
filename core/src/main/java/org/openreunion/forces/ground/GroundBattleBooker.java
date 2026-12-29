package org.openreunion.forces.ground;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.OrderedEntityRegistry.Entry;
import org.openreunion.forces.FleetComposition;
import org.openreunion.forces.FleetUnitSlot;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.ForeignForce;
import org.openreunion.forces.Forces.LocalForce;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.forces.Forces.UnitWeapons;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.forces.ground.GroundParticipantScope.ForeignParticipant;
import org.openreunion.forces.ground.GroundParticipantScope.GarrisonParticipant;
import org.openreunion.model.BattleSide;
import org.openreunion.model.GroundUnitType;
import org.openreunion.model.UnitClass;
import org.openreunion.politics.Politics;

/**
 * Settles a {@link GroundCombatOutcome} into strategic {@link Forces} state by proportionally scaling participating
 * armies, local forces, active foreign forces, and body garrisons.
 *
 * <p>Preserves weapon word index {@code 3} untouched on player armies and local forces, and masks foreign force counts
 * to unsigned 16-bit values before and after proportional scaling.
 */
public final class GroundBattleBooker {
    private static final GroundUnitType[] UNIT_TYPES = GroundUnitType.values();

    private GroundBattleBooker() {}

    /** Books {@code outcome} against {@code forces} and returns the immutable {@link GroundBattleResult}. */
    public static GroundBattleResult book(
            Politics politics, Forces forces, GroundCombatOutcome outcome, long battleId, long resultId) {
        Objects.requireNonNull(politics, "politics");
        Objects.requireNonNull(forces, "forces");
        Objects.requireNonNull(outcome, "outcome");
        if (battleId < 1L || resultId < 1L) {
            throw new IllegalArgumentException("battleId and resultId must be positive");
        }

        BodyRef battleBody = outcome.battleBody();
        Map<GroundUnitType, Integer> attackerTotals = GroundUnitRules.immutableCountsFromList(outcome.attackerTotals());
        Map<GroundUnitType, Integer> defenderTotals = GroundUnitRules.immutableCountsFromList(outcome.defenderTotals());
        Map<GroundUnitType, Integer> attackerSurvivors =
                GroundUnitRules.immutableCountsFromList(outcome.attackerSurvivors());
        Map<GroundUnitType, Integer> defenderSurvivors =
                GroundUnitRules.immutableCountsFromList(outcome.defenderSurvivors());

        var attackerLosses = new ArrayList<Integer>(UNIT_TYPES.length);
        var defenderLosses = new ArrayList<Integer>(UNIT_TYPES.length);
        for (GroundUnitType type : UNIT_TYPES) {
            attackerLosses.add(attackerTotals.get(type) - attackerSurvivors.get(type));
            defenderLosses.add(defenderTotals.get(type) - defenderSurvivors.get(type));
        }

        Forces nextForces = forces;

        for (Entry<PlayerFleet> fleetEntry : GroundParticipantScope.playerMobileArmies(forces, battleBody)) {
            PlayerFleet fleet = fleetEntry.value();
            FleetComposition updatedComp = fleet.composition();
            for (GroundUnitType type : UNIT_TYPES) {
                int slotIdx = GroundUnitRules.fleetSlotIndex(type);
                FleetUnitSlot slot = updatedComp.slot(1, slotIdx);
                int surv = attackerSurvivors.get(type);
                int total = attackerTotals.get(type);
                FleetUnitSlot scaled = new FleetUnitSlot(
                        scale(slot.count(), surv, total),
                        scale(slot.attachment0(), surv, total),
                        scale(slot.attachment1(), surv, total),
                        scale(slot.attachment2(), surv, total),
                        // Ground casualty scaling leaves weapon word 3 untouched.
                        slot.attachment3());
                updatedComp = updatedComp.withSlot(1, slotIdx, scaled);
            }
            FleetComposition finalComp = updatedComp;
            nextForces = nextForces.updatePlayerFleet(
                    fleetEntry.id(),
                    f -> new PlayerFleet(
                            f.name(),
                            f.kind(),
                            f.status(),
                            f.target(),
                            f.leg1Work(),
                            f.jumpWork(),
                            f.leg2Work(),
                            finalComp,
                            f.cargo()));
        }

        for (Entry<LocalForce> localEntry : GroundParticipantScope.playerLocalForces(forces, battleBody)) {
            LocalForce local = localEntry.value();
            var nextCounts = new EnumMap<UnitClass, Integer>(local.units().counts());
            var nextWeapons = new EnumMap<UnitClass, List<Integer>>(UnitClass.class);
            for (UnitClass unitClass : UnitClass.values()) {
                nextWeapons.put(unitClass, local.weapons().countsFor(unitClass));
            }
            for (GroundUnitType type : UNIT_TYPES) {
                UnitClass unitClass = GroundUnitRules.unitClass(type);
                int surv = attackerSurvivors.get(type);
                int total = attackerTotals.get(type);
                int origCount = local.units().counts().getOrDefault(unitClass, 0);
                nextCounts.put(unitClass, scale(origCount, surv, total));
                List<Integer> currentWeapons = local.weapons().countsFor(unitClass);
                nextWeapons.put(
                        unitClass,
                        List.of(
                                scale(currentWeapons.get(0), surv, total),
                                scale(currentWeapons.get(1), surv, total),
                                scale(currentWeapons.get(2), surv, total),
                                currentWeapons.get(3)));
            }
            nextForces = nextForces.updateLocalForce(
                    local.body(),
                    lf -> new LocalForce(
                            lf.body(),
                            lf.name(),
                            new UnitCounts(nextCounts),
                            new UnitWeapons(nextWeapons),
                            lf.capacityThousands(),
                            lf.items()));
        }

        for (ForeignParticipant participant : GroundParticipantScope.foreignForces(politics, forces, battleBody)) {
            Map<GroundUnitType, Integer> sideSurvivors =
                    participant.side() == BattleSide.ATTACKER ? attackerSurvivors : defenderSurvivors;
            Map<GroundUnitType, Integer> sideTotals =
                    participant.side() == BattleSide.ATTACKER ? attackerTotals : defenderTotals;
            ForeignForce force = participant.entry().value();
            var nextCounts = new EnumMap<UnitClass, Integer>(force.units().counts());
            for (GroundUnitType type : UNIT_TYPES) {
                UnitClass unitClass = GroundUnitRules.unitClass(type);
                int word = force.units().counts().getOrDefault(unitClass, 0) & 0xFFFF;
                int scaled = scale(word, sideSurvivors.get(type), sideTotals.get(type)) & 0xFFFF;
                nextCounts.put(unitClass, scaled);
            }
            nextForces = nextForces.updateForeignForce(
                    participant.entry().id(),
                    cur -> new ForeignForce(
                            cur.location(),
                            cur.mission(),
                            cur.activity(),
                            cur.nextMission(),
                            cur.travel(),
                            cur.timer(),
                            new UnitCounts(nextCounts)));
        }

        GarrisonParticipant garrison = GroundParticipantScope.bodyGarrison(politics, forces, battleBody)
                .orElse(null);
        if (garrison != null) {
            Map<GroundUnitType, Integer> sideSurvivors =
                    garrison.side() == BattleSide.ATTACKER ? attackerSurvivors : defenderSurvivors;
            Map<GroundUnitType, Integer> sideTotals =
                    garrison.side() == BattleSide.ATTACKER ? attackerTotals : defenderTotals;
            var nextCounts =
                    new EnumMap<UnitClass, Integer>(garrison.garrison().units().counts());
            for (GroundUnitType type : UNIT_TYPES) {
                UnitClass unitClass = GroundUnitRules.unitClass(type);
                int orig = garrison.garrison().units().counts().getOrDefault(unitClass, 0);
                nextCounts.put(unitClass, scale(orig, sideSurvivors.get(type), sideTotals.get(type)));
            }
            nextForces = nextForces.replaceGarrison(battleBody, new UnitCounts(nextCounts));
        }

        return new GroundBattleResult(
                battleId,
                resultId,
                battleBody,
                outcome.playerAttack(),
                outcome.playerWon(),
                outcome.retreated(),
                attackerLosses,
                defenderLosses,
                outcome.attackerSurvivors(),
                outcome.defenderSurvivors(),
                nextForces);
    }

    private static int scale(int value, int survivors, int total) {
        if (total <= 0) {
            return 0;
        }
        return (value * survivors) / total;
    }
}
