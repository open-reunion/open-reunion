package org.openreunion.forces.space;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.OrderedEntityRegistry.Entry;
import org.openreunion.forces.FleetUnitSlot;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.LocalForce;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.forces.space.SpaceEncounterRoster.CollectedShipGroup;
import org.openreunion.forces.space.SpaceEncounterRoster.SourceRef;
import org.openreunion.forces.space.SpaceParticipantScope.ForeignParticipant;
import org.openreunion.forces.space.SpaceParticipantScope.GarrisonParticipant;
import org.openreunion.model.BattleSide;
import org.openreunion.model.UnitClass;
import org.openreunion.politics.Politics;

/**
 * Collects space-combat forces around a target planet with exact source attribution, weapon scaling, and per-side
 * capacity checks across player fleets, player local forces, active foreign forces, and body/moon garrisons.
 *
 * <p>Player mobile-fleet and local-force slots are skipped once {@link SpaceEncounterRoster#MAX_SHIPS_PER_SIDE} is
 * reached, but otherwise admitted whole (which can overshoot the cap). Foreign forces and garrisons narrow each class
 * count to signed 16-bit before positivity checks and clamp admitted ships to the remaining capacity on their side.
 */
public final class SpaceEncounterCollector {
    private static final int[] WEAPON_POWER = {2, 7, 40, 200};
    private static final SpaceShipClass[] SPACE_CLASSES = SpaceShipClass.values();

    private SpaceEncounterCollector() {}

    /** Collects the tactical space-encounter roster for {@code targetBody} without mutating strategic state. */
    public static SpaceEncounterRoster collect(
            DefinitionCatalogue catalogue,
            Politics politics,
            Forces forces,
            BodyRef targetBody,
            int fighterExperience) {
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(politics, "politics");
        Objects.requireNonNull(forces, "forces");
        Objects.requireNonNull(targetBody, "targetBody");

        BodyRef.Planet battlePlanet = SpaceParticipantScope.parentPlanetOf(targetBody);
        var groups = new ArrayList<CollectedShipGroup>();
        int attackerShips = 0;
        int defenderShips = 0;

        var playerFleets = SpaceParticipantScope.playerMobileFleets(forces, battlePlanet);
        for (Entry<PlayerFleet> entry : playerFleets) {
            PlayerFleet fleet = entry.value();
            for (SpaceShipClass shipClass : SPACE_CLASSES) {
                FleetUnitSlot slot = fleet.composition().slot(0, shipClass.slotIndex());
                if (slot.count() <= 0 || attackerShips >= SpaceEncounterRoster.MAX_SHIPS_PER_SIDE) {
                    continue;
                }
                List<Integer> weapons =
                        List.of(slot.attachment0(), slot.attachment1(), slot.attachment2(), slot.attachment3());
                int perShipDmg = computePlayerPerShipDamage(slot.count(), weapons, fighterExperience);
                attackerShips += slot.count();
                groups.add(new CollectedShipGroup(
                        BattleSide.ATTACKER,
                        new SourceRef.PlayerMobileFleet(entry.id()),
                        shipClass.unitClass(),
                        slot.count(),
                        perShipDmg,
                        shipClass.baseHitPoints(),
                        false));
            }
        }

        var localForces = SpaceParticipantScope.playerLocalForces(forces, battlePlanet);
        for (Entry<LocalForce> entry : localForces) {
            LocalForce local = entry.value();
            for (SpaceShipClass shipClass : SPACE_CLASSES) {
                UnitClass unitClass = shipClass.unitClass();
                int count = local.units().counts().getOrDefault(unitClass, 0);
                if (count <= 0 || attackerShips >= SpaceEncounterRoster.MAX_SHIPS_PER_SIDE) {
                    continue;
                }
                int perShipDmg =
                        computePlayerPerShipDamage(count, local.weapons().countsFor(unitClass), fighterExperience);
                attackerShips += count;
                groups.add(new CollectedShipGroup(
                        BattleSide.ATTACKER,
                        new SourceRef.PlayerLocalForce(entry.id(), local.body()),
                        unitClass,
                        count,
                        perShipDmg,
                        shipClass.baseHitPoints(),
                        false));
            }
        }

        var foreignForces = SpaceParticipantScope.foreignForces(politics, forces, battlePlanet);
        for (ForeignParticipant participant : foreignForces) {
            var source = new SourceRef.ForeignForceRef(participant.entry().id(), participant.factionId());
            Map<UnitClass, Integer> foreignCounts =
                    participant.entry().value().units().counts();
            int[] counts =
                    admitForeignUnits(groups, participant.side(), source, foreignCounts, attackerShips, defenderShips);
            attackerShips = counts[0];
            defenderShips = counts[1];
        }

        var garrisons = SpaceParticipantScope.garrisons(catalogue, politics, forces, battlePlanet);
        for (GarrisonParticipant participant : garrisons) {
            var source = new SourceRef.BodyGarrison(participant.body(), participant.factionId());
            Map<UnitClass, Integer> garrisonCounts =
                    participant.garrison().units().counts();
            int[] counts =
                    admitForeignUnits(groups, participant.side(), source, garrisonCounts, attackerShips, defenderShips);
            attackerShips = counts[0];
            defenderShips = counts[1];
        }

        return new SpaceEncounterRoster(battlePlanet, attackerShips, defenderShips, groups);
    }

    /**
     * Computes player per-ship weapon damage using unchecked 32-bit integer arithmetic with 16-bit unsigned masking on
     * {@code fighterExperience + 200} (when non-zero) and on the resulting per-ship quotient.
     */
    public static int computePlayerPerShipDamage(int shipCount, List<Integer> weapons, int fighterExperience) {
        Objects.requireNonNull(weapons, "weapons");
        if (weapons.size() < 4) {
            throw new IllegalArgumentException("Expected at least 4 weapon counts, got " + weapons.size());
        }
        int weaponSum = weapons.get(3) * WEAPON_POWER[3]
                + weapons.get(2) * WEAPON_POWER[2]
                + weapons.get(1) * WEAPON_POWER[1]
                + weapons.get(0) * WEAPON_POWER[0];
        int scaledDamage =
                fighterExperience == 0 ? (weaponSum * 2) / 3 : (((fighterExperience + 200) & 0xFFFF) * weaponSum) / 220;
        if (shipCount < 1) {
            return 0;
        }
        return (scaledDamage / shipCount) & 0xFFFF;
    }

    private static int[] admitForeignUnits(
            List<CollectedShipGroup> groups,
            BattleSide side,
            SourceRef source,
            Map<UnitClass, Integer> unitCounts,
            int attackerShips,
            int defenderShips) {
        for (SpaceShipClass shipClass : SPACE_CLASSES) {
            UnitClass unitClass = shipClass.unitClass();
            int signedCount = (short) unitCounts.getOrDefault(unitClass, 0).intValue();
            if (signedCount <= 0) {
                continue;
            }
            int currentSideCount = side == BattleSide.ATTACKER ? attackerShips : defenderShips;
            int remainingCapacity = Math.max(0, SpaceEncounterRoster.MAX_SHIPS_PER_SIDE - currentSideCount);
            int admitted = Math.min(signedCount, remainingCapacity);
            if (admitted <= 0) {
                continue;
            }
            if (side == BattleSide.ATTACKER) {
                attackerShips += admitted;
            } else {
                defenderShips += admitted;
            }
            groups.add(new CollectedShipGroup(
                    side, source, unitClass, admitted, shipClass.alienDamage(), shipClass.baseHitPoints(), true));
        }
        return new int[] {attackerShips, defenderShips};
    }
}
