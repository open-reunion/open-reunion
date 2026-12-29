package org.openreunion.model;

/** Sixteen-sector clockwise compass headings for in-flight ground artillery projectiles. */
public enum ProjectileHeading {
    SOUTH,
    SOUTH_SOUTHWEST,
    SOUTHWEST,
    WEST_SOUTHWEST,
    WEST,
    WEST_NORTHWEST,
    NORTHWEST,
    NORTH_NORTHWEST,
    NORTH,
    NORTH_NORTHEAST,
    NORTHEAST,
    EAST_NORTHEAST,
    EAST,
    EAST_SOUTHEAST,
    SOUTHEAST,
    SOUTH_SOUTHEAST;

    private static final ProjectileHeading[] VALUES = values();

    /**
     * Returns the heading obtained by rotating clockwise by {@code steps} sixteenth-turn sectors (negative steps rotate
     * counter-clockwise).
     */
    public ProjectileHeading rotatedClockwise(int steps) {
        return VALUES[Math.floorMod(ordinal() + steps, VALUES.length)];
    }
}
