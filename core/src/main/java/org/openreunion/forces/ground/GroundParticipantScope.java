package org.openreunion.forces.ground;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.openreunion.definitions.DefinitionKey.FactionId;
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
 * Shared strategic participant resolver ensuring ground encounter collection and casualty settlement match the exact
 * same set of armies, local forces, active foreign forces, and body garrisons on the battle body.
 */
final class GroundParticipantScope {
    record ForeignParticipant(Entry<ForeignForce> entry, BattleSide side) {}

    record GarrisonParticipant(BattleSide side, Garrison garrison) {}

    private GroundParticipantScope() {}

    static List<Entry<PlayerFleet>> playerMobileArmies(Forces forces, BodyRef battleBody) {
        var participants = new ArrayList<Entry<PlayerFleet>>();
        for (Entry<PlayerFleet> entry : forces.playerFleets()) {
            PlayerFleet fleet = entry.value();
            if (fleet.kind() == FleetKind.ARMY
                    && !fleet.status().isTravelling()
                    && fleet.targetBody().equals(Optional.of(battleBody))) {
                participants.add(entry);
            }
        }
        return participants;
    }

    static List<Entry<LocalForce>> playerLocalForces(Forces forces, BodyRef battleBody) {
        var participants = new ArrayList<Entry<LocalForce>>();
        for (Entry<LocalForce> entry : forces.localForces()) {
            if (entry.value().body().equals(battleBody)) {
                participants.add(entry);
            }
        }
        return participants;
    }

    static List<ForeignParticipant> foreignForces(Politics politics, Forces forces, BodyRef battleBody) {
        var participants = new ArrayList<ForeignParticipant>();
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
                if (force.activity() == ForeignForceActivity.STATIONED
                        && force.location().equals(Optional.of(battleBody))) {
                    participants.add(new ForeignParticipant(entry, side));
                }
            }
        }
        return participants;
    }

    static Optional<GarrisonParticipant> bodyGarrison(Politics politics, Forces forces, BodyRef battleBody) {
        Politics.Owner owner = politics.ownerOf(battleBody).orElse(null);
        if (!(owner instanceof Politics.Foreign(FactionId ownerId))) {
            return Optional.empty();
        }
        FactionRelation relation = politics.relationOf(ownerId);
        if (!relation.isActiveForCombat()) {
            return Optional.empty();
        }
        Garrison garrison = forces.garrisonAt(battleBody).orElse(null);
        if (garrison == null) {
            return Optional.empty();
        }
        BattleSide side = relation.isAllied() ? BattleSide.ATTACKER : BattleSide.DEFENDER;
        return Optional.of(new GarrisonParticipant(side, garrison));
    }
}
