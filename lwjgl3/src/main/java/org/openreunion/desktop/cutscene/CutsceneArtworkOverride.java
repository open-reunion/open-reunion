package org.openreunion.desktop.cutscene;

import java.util.Arrays;
import java.util.Objects;

/**
 * Immutable row-major RGBA8888 bitmap supplied externally to override or patch a cutscene slide or still.
 *
 * <p>Pixels are laid out top-to-bottom, left-to-right as 4 bytes per pixel ({@code R, G, B, A}). Backends composite
 * pixels with {@code alpha >= 128} over the underlying decoded frame and preserve the original media pixel wherever
 * {@code alpha < 128}, enabling transparent partial patches that keep localised captions intact.
 */
public record CutsceneArtworkOverride(int width, int height, byte[] rgba8888) {
    /** Validates positive dimensions and exact RGBA8888 length, storing a defensive copy of {@code rgba8888}. */
    public CutsceneArtworkOverride {
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException(
                    "Cutscene override dimensions must be positive: " + width + "x" + height);
        }
        Objects.requireNonNull(rgba8888, "rgba8888");
        int expectedLength = Math.multiplyExact(Math.multiplyExact(width, height), 4);
        if (rgba8888.length != expectedLength) {
            throw new IllegalArgumentException("Expected " + expectedLength + " RGBA8888 bytes for " + width + "x"
                    + height + ", got " + rgba8888.length);
        }
        rgba8888 = rgba8888.clone();
    }

    /** Returns a defensive copy of the row-major RGBA8888 pixel bytes. */
    @Override
    public byte[] rgba8888() {
        return rgba8888.clone();
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof CutsceneArtworkOverride that)) {
            return false;
        }
        return width == that.width && height == that.height && Arrays.equals(rgba8888, that.rgba8888);
    }

    @Override
    public int hashCode() {
        int result = Objects.hash(width, height);
        return (31 * result) + Arrays.hashCode(rgba8888);
    }

    @Override
    public String toString() {
        return "CutsceneArtworkOverride[width=" + width + ", height=" + height + ", byteCount=" + rgba8888.length + "]";
    }
}
