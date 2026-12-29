package org.openreunion.media.format.map;

import java.util.Arrays;
import java.util.Objects;

/**
 * Pure decoder for Reunion planetary surface {@code .MAP} resources.
 *
 * <p>Format: unsigned {@code width} byte, unsigned {@code height} byte, and exact {@code width * height} row-major tile
 * bytes with no header padding or trailing bytes.
 */
public final class MapDecoder {
    private static final int HEADER_BYTES = 2;

    private MapDecoder() {}

    /**
     * Strictly decodes a surface tile map buffer.
     *
     * @throws NullPointerException when {@code input} is null
     * @throws MapFormatException when header dimensions are zero or byte extent mismatches {@code 2 + width * height}
     */
    public static SurfaceMap decode(byte[] input) throws MapFormatException {
        Objects.requireNonNull(input, "input");
        if (input.length < HEADER_BYTES) {
            throw new MapFormatException(0, "Truncated MAP header: " + input.length + " bytes");
        }
        int width = input[0] & 0xFF;
        int height = input[1] & 0xFF;
        if (width == 0 || height == 0) {
            throw new MapFormatException(0, "MAP dimensions must be non-zero: " + width + "x" + height);
        }
        int expectedLength = HEADER_BYTES + (width * height);
        if (input.length != expectedLength) {
            throw new MapFormatException(
                    HEADER_BYTES,
                    "MAP length " + input.length + " does not match expected " + expectedLength + " for " + width + "x"
                            + height);
        }
        byte[] tiles = Arrays.copyOfRange(input, HEADER_BYTES, expectedLength);
        return new SurfaceMap(width, height, tiles);
    }
}
