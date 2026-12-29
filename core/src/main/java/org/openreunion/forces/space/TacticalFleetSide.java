package org.openreunion.forces.space;

import java.util.List;
import java.util.Map;
import org.openreunion.forces.space.SpaceCombatOutcome.SurvivorKey;
import org.openreunion.forces.space.SpaceCombatShip.ManoeuvreState;
import org.openreunion.forces.space.SpaceEncounterRoster.SourceRef;
import org.openreunion.model.BattleSide;
import org.openreunion.model.UnitClass;

/**
 * Mutable tactical partition for one side of a space battle.
 *
 * <p>Live ships occupy indices {@code 0 .. liveCount - 1}; destroyed ships are swapped to the tail at {@code liveCount
 * .. ships.length - 1} so target selection remains uniform over active vessels.
 */
final class TacticalFleetSide {
    private static final int EXPLOSION_FRAMES = 4;

    static final class TacticalShip {
        final int shipId;
        final BattleSide side;
        final SourceRef source;
        final SpaceShipClass shipClass;
        final int damage;
        int hitPoints;
        int x;
        int y;
        int routeLength;
        int flightProfile;
        int stepIndex;
        int moveCooldown;
        int explosionFrame;

        TacticalShip(
                int shipId,
                BattleSide side,
                SourceRef source,
                SpaceShipClass shipClass,
                int damage,
                int hitPoints,
                int x,
                int y,
                int routeLength,
                int flightProfile) {
            this.shipId = shipId;
            this.side = side;
            this.source = source;
            this.shipClass = shipClass;
            this.damage = damage;
            this.hitPoints = hitPoints;
            this.x = x;
            this.y = y;
            this.routeLength = routeLength;
            this.flightProfile = flightProfile;
            this.stepIndex = 0;
            this.moveCooldown = 1;
            this.explosionFrame = 0;
        }

        SpaceCombatShip snapshot() {
            return new SpaceCombatShip(
                    shipId,
                    side,
                    source,
                    shipClass.unitClass(),
                    shipClass.spaceUnitType(),
                    damage,
                    hitPoints,
                    x,
                    y,
                    new ManoeuvreState(flightProfile, routeLength, stepIndex, moveCooldown),
                    explosionFrame);
        }
    }

    private final int horizontalFacing;
    private final TacticalShip[] ships;
    private int liveCount;

    TacticalFleetSide(BattleSide side, TacticalShip[] ships) {
        this.horizontalFacing = side == BattleSide.ATTACKER ? 1 : -1;
        this.ships = ships;
        this.liveCount = ships.length;
    }

    int horizontalFacing() {
        return horizontalFacing;
    }

    int startCount() {
        return ships.length;
    }

    int liveCount() {
        return liveCount;
    }

    boolean hasLiveShips() {
        return liveCount > 0;
    }

    TacticalShip shipAt(int index) {
        return ships[index];
    }

    /** Marks the live ship at {@code liveIndex} destroyed and swaps it into the tail partition. */
    void destroyAt(int liveIndex) {
        TacticalShip destroyed = ships[liveIndex];
        destroyed.hitPoints = 0;
        destroyed.explosionFrame = 0;
        int lastLiveIndex = liveCount - 1;
        ships[liveIndex] = ships[lastLiveIndex];
        ships[lastLiveIndex] = destroyed;
        liveCount = lastLiveIndex;
    }

    /** Advances explosion frames for destroyed ships and reports whether any explosion is still active. */
    boolean advanceExplosions() {
        boolean anyExploding = false;
        for (int i = liveCount; i < ships.length; i++) {
            TacticalShip ship = ships[i];
            if (ship.explosionFrame < EXPLOSION_FRAMES) {
                ship.explosionFrame++;
                anyExploding = true;
            } else if (ship.explosionFrame == EXPLOSION_FRAMES) {
                ship.explosionFrame = EXPLOSION_FRAMES + 1;
            }
        }
        return anyExploding;
    }

    void accumulateSurvivors(Map<SurvivorKey, Integer> survivors) {
        for (int i = 0; i < liveCount; i++) {
            TacticalShip ship = ships[i];
            if (ship.hitPoints > 0) {
                UnitClass unitClass = ship.shipClass.unitClass();
                survivors.merge(new SurvivorKey(ship.source, unitClass), 1, Integer::sum);
            }
        }
    }

    void appendSnapshots(List<SpaceCombatShip> out) {
        for (TacticalShip ship : ships) {
            out.add(ship.snapshot());
        }
    }
}
