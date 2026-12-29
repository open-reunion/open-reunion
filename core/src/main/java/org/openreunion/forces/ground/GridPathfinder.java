package org.openreunion.forces.ground;

import org.openreunion.model.CardinalDirection;

/**
 * Stateless breadth-first pathfinder with deterministic tie-breaking on the {@code 16x9} tactical grid.
 *
 * <p>Uses LIFO popping within each BFS layer, probes neighbours in {@code {WEST, EAST, NORTH, SOUTH}} order, tracks the
 * strictly closest Manhattan approach when the target cell is blocked or unreachable, and traces back using axis-major
 * priority ({@code SOUTH, NORTH, EAST, WEST} when {@code |dx| >= |dy|}; {@code EAST, WEST, SOUTH, NORTH} otherwise).
 */
final class GridPathfinder {
    private static final int CELL_CAPACITY = GroundCombatSimulator.GRID_WIDTH * GroundCombatSimulator.GRID_HEIGHT;
    private static final int UNVISITED = 0;
    private static final int BLOCKED = -1;
    private static final int GOAL_MARKER = -2;
    private static final int INITIAL_BEST_DISTANCE = 1000;

    private static final CardinalDirection[] EXPANSION_ORDER = {
        CardinalDirection.WEST, CardinalDirection.EAST, CardinalDirection.NORTH, CardinalDirection.SOUTH
    };
    private static final CardinalDirection[] X_MAJOR_TRACEBACK_ORDER = {
        CardinalDirection.SOUTH, CardinalDirection.NORTH, CardinalDirection.EAST, CardinalDirection.WEST
    };
    private static final CardinalDirection[] Y_MAJOR_TRACEBACK_ORDER = {
        CardinalDirection.EAST, CardinalDirection.WEST, CardinalDirection.SOUTH, CardinalDirection.NORTH
    };

    private GridPathfinder() {}

    /**
     * Returns the first cardinal step from {@code (startX, startY)} towards {@code (goalX, goalY)}, or {@code null} if
     * no reachable cell improves Manhattan distance to the goal.
     */
    static CardinalDirection nextStep(TacticalGrid grid, int startX, int startY, int goalX, int goalY) {
        int[][] distance = new int[GroundCombatSimulator.GRID_WIDTH][GroundCombatSimulator.GRID_HEIGHT];
        for (int x = 0; x < GroundCombatSimulator.GRID_WIDTH; x++) {
            for (int y = 0; y < GroundCombatSimulator.GRID_HEIGHT; y++) {
                distance[x][y] = grid.isEmpty(x, y) ? UNVISITED : BLOCKED;
            }
        }

        int[] currentFrontier = new int[CELL_CAPACITY];
        int[] nextFrontier = new int[CELL_CAPACITY];
        int nextCount = 1;
        int layer = 1;
        distance[startX][startY] = 1;
        nextFrontier[0] = encode(startX, startY);

        if (TacticalGrid.inBounds(goalX, goalY) && distance[goalX][goalY] == UNVISITED) {
            distance[goalX][goalY] = GOAL_MARKER;
        }

        int targetX = 0;
        int targetY = 0;
        int bestX = -1;
        int bestY = -1;
        int bestDistance = INITIAL_BEST_DISTANCE;
        boolean reachedGoal = false;

        while (nextCount > 0 && !reachedGoal) {
            int[] swap = currentFrontier;
            currentFrontier = nextFrontier;
            nextFrontier = swap;
            int remaining = nextCount;
            nextCount = 0;
            layer++;

            while (remaining > 0 && !reachedGoal) {
                int packed = currentFrontier[--remaining];
                int cx = decodeX(packed);
                int cy = decodeY(packed);
                for (CardinalDirection dir : EXPANSION_ORDER) {
                    int nx = cx + dir.dx();
                    int ny = cy + dir.dy();
                    if (!TacticalGrid.inBounds(nx, ny)) {
                        continue;
                    }
                    int cell = distance[nx][ny];
                    if (cell == GOAL_MARKER) {
                        reachedGoal = true;
                        targetX = nx;
                        targetY = ny;
                        bestDistance = 0;
                        break;
                    }
                    if (cell == UNVISITED) {
                        nextFrontier[nextCount++] = encode(nx, ny);
                        distance[nx][ny] = layer;
                        int manhattan = Math.abs(goalY - ny) + Math.abs(goalX - nx);
                        if (manhattan < bestDistance) {
                            bestDistance = manhattan;
                            bestX = nx;
                            bestY = ny;
                        }
                    }
                }
            }
        }

        boolean found = reachedGoal;
        if (!found && bestX != -1 && bestY != -1) {
            targetX = bestX;
            targetY = bestY;
            found = true;
        }
        int currentDistance = Math.abs(goalY - startY) + Math.abs(goalX - startX);
        if (!found || currentDistance <= bestDistance) {
            return null;
        }

        int cx = targetX;
        int cy = targetY;
        int label = reachedGoal ? layer : distance[targetX][targetY];
        CardinalDirection[] tracebackOrder = Math.abs(startX - targetX) >= Math.abs(startY - targetY)
                ? X_MAJOR_TRACEBACK_ORDER
                : Y_MAJOR_TRACEBACK_ORDER;

        while (label > 2) {
            for (CardinalDirection dir : tracebackOrder) {
                int px = cx + dir.dx();
                int py = cy + dir.dy();
                if (isLowerVisitedLayer(distance, px, py, label)) {
                    cx = px;
                    cy = py;
                    break;
                }
            }
            label = distance[cx][cy];
        }

        return stepDirection(startX, startY, cx, cy);
    }

    private static boolean isLowerVisitedLayer(int[][] distance, int x, int y, int label) {
        return TacticalGrid.inBounds(x, y) && distance[x][y] > UNVISITED && distance[x][y] < label;
    }

    private static CardinalDirection stepDirection(int startX, int startY, int nextX, int nextY) {
        CardinalDirection result = null;
        if (startX + 1 == nextX) {
            result = CardinalDirection.EAST;
        }
        if (startY + 1 == nextY) {
            result = CardinalDirection.SOUTH;
        }
        if (startX - 1 == nextX) {
            result = CardinalDirection.WEST;
        }
        if (startY - 1 == nextY) {
            result = CardinalDirection.NORTH;
        }
        return result;
    }

    private static int encode(int x, int y) {
        return (x * GroundCombatSimulator.GRID_HEIGHT) + y;
    }

    private static int decodeX(int packed) {
        return packed / GroundCombatSimulator.GRID_HEIGHT;
    }

    private static int decodeY(int packed) {
        return packed % GroundCombatSimulator.GRID_HEIGHT;
    }
}
