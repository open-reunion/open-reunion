package org.openreunion.forces.space;

import java.util.Objects;
import org.openreunion.forces.space.SpaceEncounterRoster.SourceRef;
import org.openreunion.model.BattleSide;
import org.openreunion.model.SpaceUnitType;
import org.openreunion.model.UnitClass;

/**
 * Immutable snapshot of one ship participating in tactical space combat, carrying a battle-local identifier, strategic
 * {@link SourceRef} attribution, radar coordinates, manoeuvre cursor state, and damage status.
 */
public record SpaceCombatShip(
        int shipId,
        BattleSide side,
        SourceRef source,
        UnitClass unitClass,
        SpaceUnitType unitType,
        int damage,
        int hitPoints,
        int x,
        int y,
        ManoeuvreState manoeuvre,
        int explosionFrame) {

    /** Immutable manoeuvre cursor tracking a ship's active flight profile, step position, and movement cooldown. */
    public record ManoeuvreState(int flightProfile, int routeLength, int stepIndex, int moveCooldown) {
        public ManoeuvreState {
            if (flightProfile < 1 || flightProfile > 8) {
                throw new IllegalArgumentException("flightProfile out of range 1..8: " + flightProfile);
            }
            if (routeLength < 2 || routeLength > 7) {
                throw new IllegalArgumentException("routeLength out of range 2..7: " + routeLength);
            }
            if (stepIndex < 0 || stepIndex > 20) {
                throw new IllegalArgumentException("stepIndex out of range 0..20: " + stepIndex);
            }
            if (moveCooldown < 0) {
                throw new IllegalArgumentException("moveCooldown cannot be negative: " + moveCooldown);
            }
        }
    }

    public SpaceCombatShip {
        if (shipId < 1) {
            throw new IllegalArgumentException("shipId must be positive: " + shipId);
        }
        Objects.requireNonNull(side, "side");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(unitClass, "unitClass");
        Objects.requireNonNull(unitType, "unitType");
        Objects.requireNonNull(manoeuvre, "manoeuvre");
        if (damage < 0) {
            throw new IllegalArgumentException("damage cannot be negative: " + damage);
        }
        if (hitPoints < 0) {
            throw new IllegalArgumentException("hitPoints cannot be negative: " + hitPoints);
        }
        if (explosionFrame < 0 || explosionFrame > 5) {
            throw new IllegalArgumentException("explosionFrame out of range 0..5: " + explosionFrame);
        }
    }

    /** Returns {@code true} while this ship remains combat-capable in space combat. */
    public boolean alive() {
        return hitPoints > 0;
    }
}
