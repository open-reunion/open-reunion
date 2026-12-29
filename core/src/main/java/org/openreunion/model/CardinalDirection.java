package org.openreunion.model;

/** Cardinal facing and movement directions on the tactical ground grid. */
public enum CardinalDirection {
    WEST(-1, 0),
    NORTH(0, -1),
    EAST(1, 0),
    SOUTH(0, 1);

    private final int dx;
    private final int dy;

    CardinalDirection(int dx, int dy) {
        this.dx = dx;
        this.dy = dy;
    }

    /** Returns the unit X step delta ({@code -1}, {@code 0}, or {@code +1}). */
    public int dx() {
        return dx;
    }

    /** Returns the unit Y step delta ({@code -1}, {@code 0}, or {@code +1}). */
    public int dy() {
        return dy;
    }
}
