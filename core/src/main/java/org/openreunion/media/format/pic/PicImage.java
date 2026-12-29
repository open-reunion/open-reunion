package org.openreunion.media.format.pic;

import java.util.Arrays;
import java.util.Objects;

/**
 * Immutable decoded {@code SpidyGfx} indexed image preserving nominal dimensions, even row stride, stored padding
 * bytes, and all 768 raw palette bytes without channel scaling or transparency assumptions.
 */
public final class PicImage {
    public static final int PALETTE_BYTES = 768;

    private final int width;
    private final int height;
    private final int stride;
    private final byte[] storedIndices;
    private final byte[] paletteBytes;

    /** Constructs an immutable {@link PicImage} copying the supplied index and palette arrays defensively. */
    public PicImage(int width, int height, int stride, byte[] storedIndices, byte[] paletteBytes) {
        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("Image dimensions must be positive: " + width + "x" + height);
        }
        int expectedStride = width + (width & 1);
        if (stride != expectedStride) {
            throw new IllegalArgumentException("Expected even stride " + expectedStride + ", got " + stride);
        }
        Objects.requireNonNull(storedIndices, "storedIndices");
        Objects.requireNonNull(paletteBytes, "paletteBytes");
        if (storedIndices.length != stride * height) {
            throw new IllegalArgumentException("storedIndices length mismatch");
        }
        if (paletteBytes.length != PALETTE_BYTES) {
            throw new IllegalArgumentException("paletteBytes length must be 768");
        }
        this.width = width;
        this.height = height;
        this.stride = stride;
        this.storedIndices = storedIndices.clone();
        this.paletteBytes = paletteBytes.clone();
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public int stride() {
        return stride;
    }

    /** Returns the unsigned palette index {@code 0..255} at visible coordinates {@code (x, y)}. */
    public int indexAt(int x, int y) {
        if (x < 0 || x >= width || y < 0 || y >= height) {
            throw new IndexOutOfBoundsException(
                    "Visible coordinate (" + x + ", " + y + ") out of bounds " + width + "x" + height);
        }
        return storedIndices[(y * stride) + x] & 0xFF;
    }

    /** Returns a defensive copy of all stored index bytes, including row padding when {@link #width()} is odd. */
    public byte[] storedIndices() {
        return storedIndices.clone();
    }

    /** Returns a defensive copy of the 768 raw RGB trailer bytes without scaling. */
    public byte[] paletteBytes() {
        return paletteBytes.clone();
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof PicImage that)) {
            return false;
        }
        return width == that.width
                && height == that.height
                && stride == that.stride
                && Arrays.equals(storedIndices, that.storedIndices)
                && Arrays.equals(paletteBytes, that.paletteBytes);
    }

    @Override
    public int hashCode() {
        int result = Objects.hash(width, height, stride);
        result = 31 * result + Arrays.hashCode(storedIndices);
        result = 31 * result + Arrays.hashCode(paletteBytes);
        return result;
    }

    @Override
    public String toString() {
        return "PicImage[" + width + "x" + height + ", stride=" + stride + "]";
    }
}
