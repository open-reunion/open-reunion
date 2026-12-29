package org.openreunion.media.format.icon;

import java.util.Objects;

/**
 * Immutable {@code 40x24} eight-bit indexed sprite record decoded from {@code ICON.ALL}.
 *
 * <p>Stores palette indices only; palette interpretation belongs to presentation preparation.
 */
public final class IconSprite {
    public static final int WIDTH = 40;
    public static final int HEIGHT = 24;
    public static final int PIXEL_COUNT = WIDTH * HEIGHT;

    private final byte[] indices;

    IconSprite(byte[] indices) {
        Objects.requireNonNull(indices, "indices");
        if (indices.length != PIXEL_COUNT) {
            throw new IllegalArgumentException("Expected " + PIXEL_COUNT + " indices, got " + indices.length);
        }
        this.indices = indices.clone();
    }

    /** Returns the unsigned palette index ({@code 0..255}) at zero-based {@code (column, row)}. */
    public int indexAt(int column, int row) {
        if (column < 0 || column >= WIDTH || row < 0 || row >= HEIGHT) {
            throw new IndexOutOfBoundsException("Icon coordinate out of bounds: (" + column + ", " + row + ")");
        }
        return indices[(row * WIDTH) + column] & 0xFF;
    }
}
