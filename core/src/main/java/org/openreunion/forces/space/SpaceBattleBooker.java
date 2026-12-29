package org.openreunion.forces.space;

import java.util.EnumMap;
import java.util.List;
import java.util.Objects;
import org.openreunion.definitions.DefinitionCatalogue;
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
import org.openreunion.forces.space.SpaceEncounterRoster.SourceRef;
import org.openreunion.forces.space.SpaceParticipantScope.ForeignParticipant;
import org.openreunion.forces.space.SpaceParticipantScope.GarrisonParticipant;
import org.openreunion.model.BattleSide;
import org.openreunion.model.UnitClass;
import org.openreunion.politics.Politics;

/**
 * Settles a {@link SpaceCombatOutcome} into strategic {@link Forces} state, applying one-fifth casualty recovery,
 * proportional player weapon scaling, and independent per-body garrison attribution.
 */
public final class SpaceBattleBooker {
    private static final SpaceShipClass[] SPACE_CLASSES = SpaceShipClass.values();

    private SpaceBattleBooker() {}

    /**
     * Books {@code outcome} against {@code forces} and returns the immutable {@link SpaceBattleResult}.
     *
     * <p>Foreign force and garrison counts retain full 32-bit precision during settlement (no signed 16-bit narrowing),
     * while player weapon attachments scale proportionally to surviving ship counts and clear when a slot starts empty.
     */
    public static SpaceBattleResult book(
            DefinitionCatalogue catalogue,
            Politics politics,
            Forces forces,
            SpaceCombatOutcome outcome,
            long battleId,
            long resultId) {
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(politics, "politics");
        Objects.requireNonNull(forces, "forces");
        Objects.requireNonNull(outcome, "outcome");
        if (battleId < 1L || resultId < 1L) {
            throw new IllegalArgumentException("battleId and resultId must be positive");
        }

        BodyRef.Planet battlePlanet = outcome.battlePlanet();
        int[] playerLosses = new int[SPACE_CLASSES.length];
        int[] hostileLosses = new int[SPACE_CLASSES.length];
        Forces nextForces = forces;

        var playerFleets = SpaceParticipantScope.playerMobileFleets(forces, battlePlanet);
        for (Entry<PlayerFleet> fleetEntry : playerFleets) {
            PlayerFleet fleet = fleetEntry.value();
            var source = new SourceRef.PlayerMobileFleet(fleetEntry.id());
            FleetComposition updatedComp = fleet.composition();
            for (SpaceShipClass shipClass : SPACE_CLASSES) {
                int slotIndex = shipClass.slotIndex();
                FleetUnitSlot slot = updatedComp.slot(0, slotIndex);
                int orig = slot.count();
                int alive = outcome.survivingCount(source, shipClass.unitClass());
                int now = recoverSurvivors(orig, alive);
                FleetUnitSlot nextSlot;
                if (orig < 1) {
                    nextSlot = FleetUnitSlot.ZERO;
                } else {
                    nextSlot = new FleetUnitSlot(
                            now,
                            scaleWeapon(slot.attachment0(), now, orig),
                            scaleWeapon(slot.attachment1(), now, orig),
                            scaleWeapon(slot.attachment2(), now, orig),
                            scaleWeapon(slot.attachment3(), now, orig));
                }
                playerLosses[slotIndex] += orig - now;
                updatedComp = updatedComp.withSlot(0, slotIndex, nextSlot);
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

        var localForces = SpaceParticipantScope.playerLocalForces(forces, battlePlanet);
        for (Entry<LocalForce> localEntry : localForces) {
            LocalForce local = localEntry.value();
            var source = new SourceRef.PlayerLocalForce(localEntry.id(), local.body());
            var nextCounts = new EnumMap<UnitClass, Integer>(local.units().counts());
            var nextWeapons = new EnumMap<UnitClass, List<Integer>>(UnitClass.class);
            for (UnitClass unitClass : UnitClass.values()) {
                nextWeapons.put(unitClass, local.weapons().countsFor(unitClass));
            }
            for (SpaceShipClass shipClass : SPACE_CLASSES) {
                UnitClass unitClass = shipClass.unitClass();
                int orig = local.units().counts().getOrDefault(unitClass, 0);
                int alive = outcome.survivingCount(source, unitClass);
                int now = recoverSurvivors(orig, alive);
                List<Integer> currentWeapons = local.weapons().countsFor(unitClass);
                if (orig < 1) {
                    nextWeapons.put(unitClass, List.of(0, 0, 0, 0));
                } else {
                    nextWeapons.put(
                            unitClass,
                            List.of(
                                    scaleWeapon(currentWeapons.get(0), now, orig),
                                    scaleWeapon(currentWeapons.get(1), now, orig),
                                    scaleWeapon(currentWeapons.get(2), now, orig),
                                    scaleWeapon(currentWeapons.get(3), now, orig)));
                }
                playerLosses[shipClass.slotIndex()] += orig - now;
                nextCounts.put(unitClass, now);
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

        var foreignForces = SpaceParticipantScope.foreignForces(politics, forces, battlePlanet);
        for (ForeignParticipant participant : foreignForces) {
            ForeignForce force = participant.entry().value();
            var source = new SourceRef.ForeignForceRef(participant.entry().id(), participant.factionId());
            int[] sideLosses = participant.side() == BattleSide.ATTACKER ? playerLosses : hostileLosses;
            UnitCounts updatedUnits = settleForeignUnitCounts(force.units(), source, outcome, sideLosses);
            nextForces = nextForces.updateForeignForce(
                    participant.entry().id(),
                    cur -> new ForeignForce(
                            cur.location(),
                            cur.mission(),
                            cur.activity(),
                            cur.nextMission(),
                            cur.travel(),
                            cur.timer(),
                            updatedUnits));
        }

        var garrisons = SpaceParticipantScope.garrisons(catalogue, politics, forces, battlePlanet);
        for (GarrisonParticipant participant : garrisons) {
            var source = new SourceRef.BodyGarrison(participant.body(), participant.factionId());
            int[] sideLosses = participant.side() == BattleSide.ATTACKER ? playerLosses : hostileLosses;
            UnitCounts garrisonUnits = participant.garrison().units();
            UnitCounts updatedUnits = settleForeignUnitCounts(garrisonUnits, source, outcome, sideLosses);
            nextForces = nextForces.replaceGarrison(participant.body(), updatedUnits);
        }

        return new SpaceBattleResult(
                battleId,
                resultId,
                battlePlanet,
                outcome.playerWon(),
                outcome.retreated(),
                List.of(playerLosses[0], playerLosses[1], playerLosses[2], playerLosses[3]),
                List.of(hostileLosses[0], hostileLosses[1], hostileLosses[2], hostileLosses[3]),
                nextForces);
    }

    private static UnitCounts settleForeignUnitCounts(
            UnitCounts currentUnits, SourceRef source, SpaceCombatOutcome outcome, int[] sideLosses) {
        var nextCounts = new EnumMap<UnitClass, Integer>(currentUnits.counts());
        for (SpaceShipClass shipClass : SPACE_CLASSES) {
            UnitClass unitClass = shipClass.unitClass();
            int orig = currentUnits.counts().getOrDefault(unitClass, 0);
            if (orig <= 0) {
                continue;
            }
            int alive = outcome.survivingCount(source, unitClass);
            int now = recoverSurvivors(orig, alive);
            sideLosses[shipClass.slotIndex()] += orig - now;
            nextCounts.put(unitClass, now);
        }
        return new UnitCounts(nextCounts);
    }

    private static int recoverSurvivors(int orig, int alive) {
        if (orig <= 0) {
            return 0;
        }
        return Math.min(orig, alive + Math.max(0, orig - alive) / 5);
    }

    private static int scaleWeapon(int weaponCount, int now, int orig) {
        return Math.toIntExact(((long) weaponCount * now) / orig);
    }
}
