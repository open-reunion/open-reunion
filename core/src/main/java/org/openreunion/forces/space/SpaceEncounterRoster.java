package org.openreunion.forces.space;

import java.util.List;
import java.util.Objects;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.EntityId;
import org.openreunion.model.BattleSide;
import org.openreunion.model.UnitClass;

/** Source-attributed tactical ship roster assembled for a space encounter around a target planet. */
public record SpaceEncounterRoster(
        BodyRef.Planet battlePlanet, int attackerShipCount, int defenderShipCount, List<CollectedShipGroup> groups) {

    public static final int MAX_SHIPS_PER_SIDE = 500;

    public SpaceEncounterRoster {
        Objects.requireNonNull(battlePlanet, "battlePlanet");
        if (attackerShipCount < 0 || defenderShipCount < 0) {
            throw new IllegalArgumentException("Ship counts cannot be negative");
        }
        groups = List.copyOf(groups);
    }

    /** Strategic origin of a collected ship group used for post-battle casualty attribution. */
    public sealed interface SourceRef
            permits SourceRef.PlayerMobileFleet,
                    SourceRef.PlayerLocalForce,
                    SourceRef.ForeignForceRef,
                    SourceRef.BodyGarrison {

        /** Mobile player fleet group. */
        record PlayerMobileFleet(EntityId fleetId) implements SourceRef {
            public PlayerMobileFleet {
                Objects.requireNonNull(fleetId, "fleetId");
            }
        }

        /** Stationed player local force. */
        record PlayerLocalForce(EntityId localForceId, BodyRef body) implements SourceRef {
            public PlayerLocalForce {
                Objects.requireNonNull(localForceId, "localForceId");
                Objects.requireNonNull(body, "body");
            }
        }

        /** Active foreign force group belonging to {@code factionId}. */
        record ForeignForceRef(EntityId foreignForceId, FactionId factionId) implements SourceRef {
            public ForeignForceRef {
                Objects.requireNonNull(foreignForceId, "foreignForceId");
                Objects.requireNonNull(factionId, "factionId");
            }
        }

        /** Foreign planet or moon garrison owned by {@code factionId}. */
        record BodyGarrison(BodyRef body, FactionId factionId) implements SourceRef {
            public BodyGarrison {
                Objects.requireNonNull(body, "body");
                Objects.requireNonNull(factionId, "factionId");
            }
        }
    }

    /** Homogeneous ship batch attributed to one strategic source and space unit class. */
    public record CollectedShipGroup(
            BattleSide side,
            SourceRef source,
            UnitClass unitClass,
            int count,
            int damagePerShip,
            int hitPointsPerShip,
            boolean mirroredStart) {
        public CollectedShipGroup {
            Objects.requireNonNull(side, "side");
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(unitClass, "unitClass");
            if (count <= 0) {
                throw new IllegalArgumentException("Collected ship group count must be positive: " + count);
            }
            if (damagePerShip < 0 || hitPointsPerShip <= 0) {
                throw new IllegalArgumentException("Invalid combat stats for ship group");
            }
        }
    }
}
