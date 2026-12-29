package org.openreunion.definitions.facilities;

/** Rectangular facility footprint measured in surface terrain columns and rows. */
public record Footprint(int columns, int rows) {
    public Footprint {
        if (columns < 1 || rows < 1) {
            throw new IllegalArgumentException("Footprint dimensions must be positive: " + columns + "x" + rows);
        }
    }
}
