package org.openreunion.media.format.map;

import java.util.Objects;

/** Immutable decoded planetary surface tile grid with unsigned byte tile ordinals in row-major order. */
public final class SurfaceMap {
    private final int width;
    private final int height;
    private final byte[] tiles;

    SurfaceMap(int width, int height, byte[] tiles) {
        this.width = width;
        this.height = height;
        this.tiles = Objects.requireNonNull(tiles, "tiles").clone();
    }

    /** Returns map width in tiles ({@code 1..255}). */
    public int width() {
        return width;
    }

    /** Returns map height in tiles ({@code 1..255}). */
    public int height() {
        return height;
    }

    /** Returns a defensive copy of all row-major tile bytes. */
    public byte[] tiles() {
        return tiles.clone();
    }

    /** Returns the unsigned tile ordinal ({@code 0..255}) at zero-based {@code (column, row)}. */
    public int tileAt(int column, int row) {
        if (column < 0 || column >= width || row < 0 || row >= height) {
            throw new IndexOutOfBoundsException("Tile coordinate out of bounds: (" + column + ", " + row + ")");
        }
        return tiles[(row * width) + column] & 0xFF;
    }
}
