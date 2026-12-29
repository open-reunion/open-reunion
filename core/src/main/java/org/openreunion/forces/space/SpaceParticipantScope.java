package org.openreunion.forces.space;

import java.util.ArrayList;
import java.util.List;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.universe.BodyDefinition;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.OrderedEntityRegistry.Entry;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.ForeignForce;
import org.openreunion.forces.Forces.Garrison;
import org.openreunion.forces.Forces.LocalForce;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.model.BattleSide;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetKind;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.politics.Politics;

/**
 * Shared strategic participant resolver ensuring encounter collection and post-battle casualty settlement agree on the
 * exact set of eligible fleets, local forces, active foreign forces, and planet/moon garrisons.
 *
 * <p>This helper governs entity and body selection only; {@link SpaceEncounterCollector} separately applies signed
 * 16-bit narrowing and per-side spawn caps, while {@link SpaceBattleBooker} settles full 32-bit strategic counts.
 */
final class SpaceParticipantScope {
    record ForeignParticipant(Entry<ForeignForce> entry, FactionId factionId, BattleSide side) {}

    record GarrisonParticipant(BodyRef body, FactionId factionId, BattleSide side, Garrison garrison) {}

    private SpaceParticipantScope() {}

    static BodyRef.Planet parentPlanetOf(BodyRef body) {
        return body.parentRef().orElseGet(() -> (BodyRef.Planet) body);
    }

    static List<Entry<PlayerFleet>> playerMobileFleets(Forces forces, BodyRef.Planet battlePlanet) {
        var participants = new ArrayList<Entry<PlayerFleet>>();
        for (Entry<PlayerFleet> entry : forces.playerFleets()) {
            PlayerFleet fleet = entry.value();
            if (fleet.status().isTravelling() || (fleet.kind() != FleetKind.ARMY && fleet.kind() != FleetKind.PIRATE)) {
                continue;
            }
            BodyRef fleetBody = fleet.targetBody().orElse(null);
            if (fleetBody == null || !parentPlanetOf(fleetBody).equals(battlePlanet)) {
                continue;
            }
            participants.add(entry);
        }
        return participants;
    }

    static List<Entry<LocalForce>> playerLocalForces(Forces forces, BodyRef.Planet battlePlanet) {
        var participants = new ArrayList<Entry<LocalForce>>();
        for (Entry<LocalForce> entry : forces.localForces()) {
            BodyRef.Planet localPlanet = parentPlanetOf(entry.value().body());
            if (localPlanet.equals(battlePlanet)) {
                participants.add(entry);
            }
        }
        return participants;
    }

    static List<ForeignParticipant> foreignForces(Politics politics, Forces forces, BodyRef.Planet battlePlanet) {
        var participants = new ArrayList<ForeignParticipant>();
        if (forces.foreignForces().isEmpty()) {
            return participants;
        }
        for (Politics.Faction faction : politics.factions()) {
            FactionRelation relation = faction.relation();
            if (!relation.isActiveForCombat()) {
                continue;
            }
            BattleSide side = relation.isAllied() ? BattleSide.ATTACKER : BattleSide.DEFENDER;
            String ownerScope = faction.id().value();
            for (Entry<ForeignForce> entry : forces.foreignForces()) {
                if (!ownerScope.equals(entry.id().ownerScope())) {
                    continue;
                }
                ForeignForce force = entry.value();
                BodyRef location = force.location().orElse(null);
                if (force.activity() != ForeignForceActivity.STATIONED
                        || location == null
                        || !parentPlanetOf(location).equals(battlePlanet)) {
                    continue;
                }
                participants.add(new ForeignParticipant(entry, faction.id(), side));
            }
        }
        return participants;
    }

    static List<GarrisonParticipant> garrisons(
            DefinitionCatalogue catalogue, Politics politics, Forces forces, BodyRef.Planet battlePlanet) {
        var bodies = new ArrayList<BodyRef>();
        bodies.add(battlePlanet);
        for (BodyDefinition def : catalogue.bodies()) {
            BodyRef.Planet parentPlanet = def.parentRef().orElse(null);
            if (battlePlanet.equals(parentPlanet)) {
                bodies.add(def.location());
            }
        }
        var participants = new ArrayList<GarrisonParticipant>();
        for (BodyRef body : bodies) {
            Politics.Owner owner = politics.ownerOf(body).orElse(null);
            if (!(owner instanceof Politics.Foreign(FactionId factionId))) {
                continue;
            }
            FactionRelation relation = politics.relationOf(factionId);
            if (!relation.isActiveForCombat()) {
                continue;
            }
            Garrison garrison = forces.garrisonAt(body).orElse(null);
            if (garrison == null) {
                continue;
            }
            BattleSide side = relation.isAllied() ? BattleSide.ATTACKER : BattleSide.DEFENDER;
            participants.add(new GarrisonParticipant(body, factionId, side, garrison));
        }
        return participants;
    }
}
