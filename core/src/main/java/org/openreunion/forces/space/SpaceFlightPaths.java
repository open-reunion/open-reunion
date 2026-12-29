package org.openreunion.forces.space;

import java.util.Objects;
import org.openreunion.random.SemanticRandom;

/**
 * Stateless tactical flight profiles, heading vectors, and radar-zone profile selection for space combat.
 *
 * <p>Attacker and defender horizontal travel share one base heading table multiplied by each side's horizontal facing
 * ({@code +1} rightward for attackers, {@code -1} leftward for defenders).
 */
final class SpaceFlightPaths {
    static final int ARENA_MIRROR_X = 160;
    private static final int RADAR_WEST_BOUND = 50;
    private static final int RADAR_EAST_BOUND = 111;
    private static final int RADAR_NORTH_BOUND = 40;
    private static final int RADAR_SOUTH_BOUND = 111;
    private static final int INITIAL_SPAWN_ZONE_INDEX = 3;
    private static final int PROFILE_CHOICES_PER_ZONE = 8;

    private static final int[][] SWEEPING_PATTERNS = {
        {1, 1, 2, 2, 2, 3, 3},
        {3, 3, 2, 2, 2, 1, 1},
        {1, 1, 2, 3, 3, 2, 1, 8, 8, 8, 1, 2, 2, 3, 3, 3, 4, 5},
        {3, 3, 2, 1, 1, 2, 3, 4, 4, 4, 3, 2, 2, 1, 1, 1, 8, 7},
        {1, 9, 2, 9, 1, 9, 8},
        {3, 9, 2, 9, 3, 9, 4}
    };
    private static final int[][] DIRECT_PATTERNS = {
        {3}, {3, 9, 9, 9}, {3, 3, 3, 3}, {3, 9, 3, 9, 3, 9}, {3, 3, 2, 3, 3}, {3, 3, 4, 3, 3}
    };
    private static final int[][] HEADING_BY_PROFILE = {
        {3, 2, 1, 8, 7, 6, 5, 4, 9},
        {1, 2, 3, 4, 5, 6, 7, 8, 9},
        {1, 2, 3, 4, 5, 6, 7, 8, 9},
        {5, 4, 3, 2, 1, 8, 7, 6, 9},
        {7, 6, 5, 4, 3, 2, 1, 8, 9},
        {7, 6, 5, 4, 3, 2, 1, 8, 9},
        {1, 8, 7, 6, 5, 4, 3, 2, 9},
        {1, 8, 7, 6, 5, 4, 3, 2, 9}
    };
    private static final int[][] ZONE_PROFILES = {
        {3, 4, 5, 3, 4, 5, 3, 4},
        {3, 4, 5, 6, 7, 4, 5, 6},
        {5, 6, 7, 5, 6, 7, 5, 6},
        {1, 2, 3, 4, 5, 2, 3, 4},
        {1, 2, 3, 4, 5, 6, 7, 8},
        {5, 6, 7, 8, 1, 6, 7, 8},
        {1, 2, 3, 1, 2, 3, 1, 2},
        {7, 8, 1, 2, 3, 7, 8, 1},
        {7, 8, 1, 7, 8, 1, 7, 8}
    };
    private static final int[] BASE_DX = {0, 1, 1, 1, 0, -1, -1, -1, 0};
    private static final int[] BASE_DY = {-1, -1, 0, 1, 1, 1, 0, -1, 0};

    private SpaceFlightPaths() {}

    static int pickInitialProfile(SemanticRandom random) {
        Objects.requireNonNull(random, "random");
        return ZONE_PROFILES[INITIAL_SPAWN_ZONE_INDEX][random.nextWord(PROFILE_CHOICES_PER_ZONE)];
    }

    static int pickZoneProfile(int x, int y, int horizontalFacing, SemanticRandom random) {
        Objects.requireNonNull(random, "random");
        int zoneIndex = radarColumn(x, horizontalFacing) + (radarRow(y) * 3);
        return ZONE_PROFILES[zoneIndex][random.nextWord(PROFILE_CHOICES_PER_ZONE)];
    }

    static int radarColumn(int x, int horizontalFacing) {
        int col;
        if (x < RADAR_WEST_BOUND) {
            col = 0;
        } else if (x < RADAR_EAST_BOUND) {
            col = 1;
        } else {
            col = 2;
        }
        return horizontalFacing < 0 ? 2 - col : col;
    }

    static int radarRow(int y) {
        if (y < RADAR_NORTH_BOUND) {
            return 0;
        }
        if (y < RADAR_SOUTH_BOUND) {
            return 1;
        }
        return 2;
    }

    static int stepCode(int flightProfile, int routeLength, int stepIndex) {
        int[][] patternSet = (flightProfile % 2) == 0 ? SWEEPING_PATTERNS : DIRECT_PATTERNS;
        int[] steps = patternSet[routeLength - 2];
        if (stepIndex < 1 || stepIndex > steps.length) {
            return 0;
        }
        return steps[stepIndex - 1];
    }

    static int headingForCode(int flightProfile, int stepCode) {
        if (stepCode == 0) {
            return flightProfile == 1 ? 1 : 9;
        }
        return HEADING_BY_PROFILE[flightProfile - 1][stepCode - 1];
    }

    static int deltaX(int heading, int horizontalFacing) {
        return BASE_DX[heading - 1] * horizontalFacing;
    }

    static int deltaY(int heading) {
        return BASE_DY[heading - 1];
    }
}
