package org.openreunion.media.presentation;

import java.util.Arrays;
import java.util.Objects;

/**
 * Immutable toolbar icon cropped to the canonical {@code 39x24} visible extent (stripping column {@code 39}) with the
 * {@code (raw + 2) & 0xFF} chrome DAC offset applied ({@code 255 -> 0x01}, {@code 0..31 -> 0x02..0x21}).
 */
public final class IndexedIcon {
    public static final int WIDTH = 39;
    public static final int HEIGHT = 24;
    public static final int PIXEL_COUNT = WIDTH * HEIGHT;

    private final int iconIndex;
    private final byte[] shiftedIndices;

    /** Constructs a {@code 39x24} shifted icon from already cropped and shifted pixel bytes. */
    public IndexedIcon(int iconIndex, byte[] shiftedIndices) {
        if (iconIndex < 0) {
            throw new IllegalArgumentException("iconIndex must be non-negative: " + iconIndex);
        }
        Objects.requireNonNull(shiftedIndices, "shiftedIndices");
        if (shiftedIndices.length != PIXEL_COUNT) {
            throw new IllegalArgumentException(
                    "Shifted icon buffer must contain " + PIXEL_COUNT + " bytes, got " + shiftedIndices.length);
        }
        this.iconIndex = iconIndex;
        this.shiftedIndices = shiftedIndices.clone();
    }

    /** Returns the pre-shifted DAC palette index {@code 0..255} at {@code (x, y)}. */
    public int indexAt(int x, int y) {
        if (x < 0 || x >= WIDTH || y < 0 || y >= HEIGHT) {
            throw new IndexOutOfBoundsException("Coordinate (" + x + ", " + y + ") out of 39x24 icon");
        }
        return shiftedIndices[(y * WIDTH) + x] & 0xFF;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof IndexedIcon that)) {
            return false;
        }
        return iconIndex == that.iconIndex && Arrays.equals(shiftedIndices, that.shiftedIndices);
    }

    @Override
    public int hashCode() {
        return 31 * iconIndex + Arrays.hashCode(shiftedIndices);
    }
}
