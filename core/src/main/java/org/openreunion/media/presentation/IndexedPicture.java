package org.openreunion.media.presentation;

import java.util.Arrays;
import java.util.Objects;

/**
 * Immutable presentation-layer indexed bitmap preserving raw 0..255 pixel indices and 768-byte raw palette trailer for
 * compositing onto the canonical 320x200 VGA framebuffer.
 */
public final class IndexedPicture {
    public static final int PALETTE_BYTES = 768;

    private final int width;
    private final int height;
    private final byte[] visibleIndices;
    private final byte[] rawPaletteBytes;
    private final String sourceSha256;

    /** Constructs an immutable indexed picture copying index and palette arrays defensively. */
    public IndexedPicture(int width, int height, byte[] visibleIndices, byte[] rawPaletteBytes, String sourceSha256) {
        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("Picture dimensions must be positive: " + width + "x" + height);
        }
        Objects.requireNonNull(visibleIndices, "visibleIndices");
        Objects.requireNonNull(rawPaletteBytes, "rawPaletteBytes");
        if (visibleIndices.length != Math.multiplyExact(width, height)) {
            throw new IllegalArgumentException("visibleIndices length mismatch");
        }
        if (rawPaletteBytes.length != PALETTE_BYTES) {
            throw new IllegalArgumentException("rawPaletteBytes length must be 768");
        }
        this.sourceSha256 = Objects.requireNonNull(sourceSha256, "sourceSha256");
        this.width = width;
        this.height = height;
        this.visibleIndices = visibleIndices.clone();
        this.rawPaletteBytes = rawPaletteBytes.clone();
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public String sourceSha256() {
        return sourceSha256;
    }

    /** Returns the unsigned palette index {@code 0..255} at {@code (x, y)}. */
    public int indexAt(int x, int y) {
        if (x < 0 || x >= width || y < 0 || y >= height) {
            throw new IndexOutOfBoundsException("Coordinate (" + x + ", " + y + ") out of " + width + "x" + height);
        }
        return visibleIndices[(y * width) + x] & 0xFF;
    }

    /** Returns a defensive copy of the row-major visible pixel indices. */
    public byte[] visibleIndices() {
        return visibleIndices.clone();
    }

    /** Copies the first entries directly into a DAC partition without exposing the picture's palette. */
    void copySixBitPaletteTo(byte[] destination, int firstSlot, int count) {
        Objects.checkFromIndexSize(0, count, rawPaletteBytes.length / 3);
        Objects.checkFromIndexSize(firstSlot, count, destination.length / 3);
        int offset = firstSlot * 3;
        for (int i = 0; i < count * 3; i++) {
            destination[offset + i] = (byte) (Byte.toUnsignedInt(rawPaletteBytes[i]) >>> 2);
        }
    }

    /** Returns a defensive copy of the raw 768-byte RGB palette trailer without scaling. */
    public byte[] rawPaletteBytes() {
        return rawPaletteBytes.clone();
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof IndexedPicture that)) {
            return false;
        }
        return width == that.width
                && height == that.height
                && sourceSha256.equals(that.sourceSha256)
                && Arrays.equals(visibleIndices, that.visibleIndices)
                && Arrays.equals(rawPaletteBytes, that.rawPaletteBytes);
    }

    @Override
    public int hashCode() {
        int result = Objects.hash(width, height, sourceSha256);
        result = 31 * result + Arrays.hashCode(visibleIndices);
        result = 31 * result + Arrays.hashCode(rawPaletteBytes);
        return result;
    }
}
