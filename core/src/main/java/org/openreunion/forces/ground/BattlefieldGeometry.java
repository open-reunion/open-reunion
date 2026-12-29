package org.openreunion.forces.ground;

import org.openreunion.model.CardinalDirection;
import org.openreunion.model.GroundUnitType;
import org.openreunion.model.ProjectileHeading;

/**
 * Pure board-space sub-tile geometry, distance bands, weapon range rules, and projectile heading calculations.
 *
 * <p>All coordinates are expressed in board-space sub-tiles ({@code 16} sub-tiles per tile) without display offsets.
 */
final class BattlefieldGeometry {
    static final int SUBTILE_SCALE = 16;

    private static final int MANHATTAN_OFFSET = 5;
    private static final int CHEBYSHEV_OFFSET = 3;
    private static final int ARTILLERY_MIN_SQUARED_TILES = 4;
    private static final int ARTILLERY_MAX_SQUARED_TILES = 16;
    private static final int PROJECTILE_STEPS_SHIFT = 3;

    private BattlefieldGeometry() {}

    static int boardX(TacticalUnit unit) {
        return (unit.x() * SUBTILE_SCALE) + (unit.step() * unit.direction().dx());
    }

    static int boardY(TacticalUnit unit) {
        return (unit.y() * SUBTILE_SCALE) + (unit.step() * unit.direction().dy());
    }

    static int manhattanTileDistance(TacticalUnit a, TacticalUnit b) {
        int dx = Math.abs((short) (boardX(a) - boardX(b)));
        int dy = Math.abs((short) (boardY(a) - boardY(b)));
        int wrapped = (dx + dy - MANHATTAN_OFFSET) & 0xFFFF;
        return (short) ((wrapped >>> 4) + 1);
    }

    static int chebyshevTileDistance(TacticalUnit a, TacticalUnit b) {
        int dx = Math.abs((short) (boardX(a) - boardX(b)));
        int dy = Math.abs((short) (boardY(a) - boardY(b)));
        int maxAxis = Math.max(dx, dy);
        return ((maxAxis - CHEBYSHEV_OFFSET) >>> 4) + 1;
    }

    static int squaredTileDistance(TacticalUnit a, TacticalUnit b) {
        int dx = (short) boardX(a) - (short) boardX(b);
        int dy = (short) boardY(a) - (short) boardY(b);
        int sum = (dy * dy) + (dx * dx);
        return ((sum - 1) >>> 8) + 1;
    }

    static boolean isAdjacent(TacticalUnit a, TacticalUnit b) {
        return (short) chebyshevTileDistance(a, b) < 2;
    }

    static boolean isInArtilleryBand(TacticalUnit a, TacticalUnit b) {
        short distSq = (short) squaredTileDistance(a, b);
        return distSq >= ARTILLERY_MIN_SQUARED_TILES && distSq <= ARTILLERY_MAX_SQUARED_TILES;
    }

    static boolean inWeaponRange(GroundUnitType weaponType, TacticalUnit shooter, TacticalUnit target) {
        int manhattan = manhattanTileDistance(shooter, target);
        short chebyshev = (short) chebyshevTileDistance(shooter, target);
        return switch (weaponType) {
            case TROOPER -> chebyshev < 2;
            case BATTLE_TANK -> manhattan < 3;
            case AIRCRAFT -> chebyshev < 3;
            case MISSILE_LAUNCHER -> isAdjacent(shooter, target) || isInArtilleryBand(shooter, target);
        };
    }

    static int projectileTotalSteps(TacticalUnit shooter, TacticalUnit target) {
        int steps = (short) ((chebyshevTileDistance(shooter, target) & 0xFFFF) << PROJECTILE_STEPS_SHIFT);
        return Math.max(1, steps);
    }

    static boolean isAtGridEdge(CardinalDirection direction, int x, int y) {
        return switch (direction) {
            case WEST -> x == 0;
            case NORTH -> y == 0;
            case EAST -> x == GroundCombatSimulator.GRID_WIDTH - 1;
            case SOUTH -> y == GroundCombatSimulator.GRID_HEIGHT - 1;
        };
    }

    static CardinalDirection directionTowards(int selfX, int selfY, int targetX, int targetY) {
        int dx = selfX - targetX;
        int dy = selfY - targetY;
        if (Math.abs(dx) < Math.abs(dy)) {
            return dy < 1 ? CardinalDirection.SOUTH : CardinalDirection.NORTH;
        }
        return dx < 1 ? CardinalDirection.EAST : CardinalDirection.WEST;
    }

    static ProjectileHeading projectileHeading16(int selfX, int selfY, int targetX, int targetY) {
        CardinalDirection primary = directionTowards(selfX, selfY, targetX, targetY);
        int tdx = targetX - selfX;
        int tdy = targetY - selfY;
        int ax = Math.abs(tdx);
        int ay = Math.abs(tdy);
        return switch (primary) {
            case WEST ->
                ax == 0
                        ? ProjectileHeading.SOUTHWEST
                        : ProjectileHeading.WEST.rotatedClockwise(2 - (((tdy * 4) + (ax * 5)) / (ax * 2)));
            case NORTH ->
                ay == 0
                        ? ProjectileHeading.NORTHWEST
                        : ProjectileHeading.NORTH.rotatedClockwise((((tdx * 4) + (ay * 5)) / (ay * 2)) - 2);
            case EAST ->
                ax == 0
                        ? ProjectileHeading.NORTHEAST
                        : ProjectileHeading.EAST.rotatedClockwise((((tdy * 4) + (ax * 5)) / (ax * 2)) - 2);
            case SOUTH ->
                ay == 0
                        ? ProjectileHeading.SOUTHEAST
                        : ProjectileHeading.SOUTH.rotatedClockwise(2 - (((tdx * 4) + (ay * 5)) / (ay * 2)));
        };
    }
}
