package org.openreunion.forces.ground;

import java.util.Arrays;

/**
 * Typed {@code 16x9} tactical occupancy grid managing mobile combat unit tiles, transitional movement tiles, and
 * immutable static base obstacles.
 */
final class TacticalGrid {
    static final int DEFENDER_CELL_OFFSET = 100;

    sealed interface CellOccupant permits CellOccupant.CombatUnit, CellOccupant.BaseObstacle {

        int encodedCellValue();

        record CombatUnit(boolean attackerSide, int slotIndex) implements CellOccupant {
            @Override
            public int encodedCellValue() {
                return attackerSide ? slotIndex : DEFENDER_CELL_OFFSET + slotIndex;
            }
        }

        record BaseObstacle(boolean attackerSide) implements CellOccupant {
            @Override
            public int encodedCellValue() {
                return attackerSide
                        ? GroundCombatSimulator.BASE_SLOT
                        : DEFENDER_CELL_OFFSET + GroundCombatSimulator.BASE_SLOT;
            }
        }
    }

    private final CellOccupant[][] cells =
            new CellOccupant[GroundCombatSimulator.GRID_WIDTH][GroundCombatSimulator.GRID_HEIGHT];

    static boolean inBounds(int x, int y) {
        return x >= 0 && x < GroundCombatSimulator.GRID_WIDTH && y >= 0 && y < GroundCombatSimulator.GRID_HEIGHT;
    }

    void clear() {
        for (int x = 0; x < GroundCombatSimulator.GRID_WIDTH; x++) {
            Arrays.fill(cells[x], null);
        }
    }

    void placeBaseObstacles(boolean playerAttack) {
        for (int x = 0; x < GroundCombatSimulator.GRID_WIDTH; x++) {
            for (int y = 0; y < GroundCombatSimulator.GRID_HEIGHT; y++) {
                if (GroundUnitRules.baseOccupiesTile(playerAttack, true, x, y)) {
                    cells[x][y] = new CellOccupant.BaseObstacle(true);
                } else if (GroundUnitRules.baseOccupiesTile(playerAttack, false, x, y)) {
                    cells[x][y] = new CellOccupant.BaseObstacle(false);
                }
            }
        }
    }

    boolean isEmpty(int x, int y) {
        return occupantAt(x, y) == null;
    }

    CellOccupant occupantAt(int x, int y) {
        requireInBounds(x, y);
        return cells[x][y];
    }

    int cellCode(int x, int y) {
        CellOccupant occupant = occupantAt(x, y);
        return occupant == null ? 0 : occupant.encodedCellValue();
    }

    void clearCell(int x, int y) {
        requireInBounds(x, y);
        if (cells[x][y] instanceof CellOccupant.CombatUnit) {
            cells[x][y] = null;
        }
    }

    void occupy(int x, int y, boolean attackerSide, int slotIndex) {
        requireInBounds(x, y);
        if (cells[x][y] instanceof CellOccupant.BaseObstacle) {
            throw new IllegalStateException("Cannot overwrite static base obstacle at (" + x + ", " + y + ")");
        }
        cells[x][y] = new CellOccupant.CombatUnit(attackerSide, slotIndex);
    }

    boolean isFreeOrOwnedBy(int x, int y, boolean attackerSide, int slotIndex) {
        CellOccupant occupant = occupantAt(x, y);
        return occupant == null
                || (occupant instanceof CellOccupant.CombatUnit(boolean cellAttackerSide, int cellSlot)
                        && cellAttackerSide == attackerSide
                        && cellSlot == slotIndex);
    }

    void clearDeadCells(TacticalBattleSide attackers, TacticalBattleSide defenders) {
        for (int x = 0; x < GroundCombatSimulator.GRID_WIDTH; x++) {
            for (int y = 0; y < GroundCombatSimulator.GRID_HEIGHT; y++) {
                if (!(cells[x][y] instanceof CellOccupant.CombatUnit(boolean attackerSide, int slotIndex))) {
                    continue;
                }
                TacticalBattleSide side = attackerSide ? attackers : defenders;
                TacticalUnit unit = side.findCombatUnit(slotIndex);
                if (unit == null || !unit.isAlive()) {
                    cells[x][y] = null;
                }
            }
        }
    }

    private static void requireInBounds(int x, int y) {
        if (!inBounds(x, y)) {
            throw new IllegalArgumentException("Out of grid bounds: (" + x + ", " + y + ")");
        }
    }
}
