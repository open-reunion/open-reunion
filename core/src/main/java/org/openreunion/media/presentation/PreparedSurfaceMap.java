package org.openreunion.media.presentation;

import java.util.Objects;

/** Immutable presentation-layer planetary surface grid prepared from an admitted {@code MAP} resource. */
public final class PreparedSurfaceMap {
    private final int width;
    private final int height;
    private final byte[] tiles;

    PreparedSurfaceMap(int width, int height, byte[] tiles) {
        this.width = width;
        this.height = height;
        this.tiles = Objects.requireNonNull(tiles, "tiles").clone();
    }

    /** Returns surface grid width in tiles. */
    public int width() {
        return width;
    }

    /** Returns surface grid height in tiles. */
    public int height() {
        return height;
    }

    /** Returns the unsigned tile ordinal ({@code 0..255}) at zero-based {@code (column, row)}. */
    public int tileAt(int column, int row) {
        if (column < 0 || column >= width || row < 0 || row >= height) {
            throw new IndexOutOfBoundsException("Tile coordinate out of bounds: (" + column + ", " + row + ")");
        }
        return tiles[(row * width) + column] & 0xFF;
    }

    /** Returns a defensive copy of all row-major tile bytes. */
    public byte[] tiles() {
        return tiles.clone();
    }
}
