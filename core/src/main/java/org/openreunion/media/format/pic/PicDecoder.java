package org.openreunion.media.format.pic;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Objects;

/**
 * Pure strict decoder for {@code pic-indexed} revision 1 ({@code SpidyGfx}) PIC resources.
 *
 * <p>Validates magic, non-zero dimensions, wide-integer safety budgets prior to allocation, row-bounded RLE runs,
 * {@code 0x0C} palette marker, and exact 768-byte EOF trailer. Never guesses transparency or scales palette bytes.
 */
public final class PicDecoder {
    public static final String DECODER_ID = "pic-indexed";
    public static final int DECODER_REVISION = 1;
    public static final int MAX_STORED_INDEX_BYTES = 16 * 1024 * 1024;
    private static final int HEADER_BYTES = 12;
    private static final int TRAILER_BYTES = 1 + PicImage.PALETTE_BYTES;
    public static final int MAX_ENCODED_BYTES = HEADER_BYTES + (2 * MAX_STORED_INDEX_BYTES) + TRAILER_BYTES;

    private static final byte[] MAGIC = "SpidyGfx".getBytes(StandardCharsets.US_ASCII);
    private static final int PALETTE_MARKER = 0x0C;

    private PicDecoder() {}

    /**
     * Decodes a {@code SpidyGfx} byte buffer into an immutable {@link PicImage}.
     *
     * @throws NullPointerException when {@code input} is null
     * @throws PicFormatException when header, RLE framing, palette marker, or trailer violates strict rules
     */
    public static PicImage decode(byte[] input) throws PicFormatException {
        Objects.requireNonNull(input, "input");
        if (input.length > MAX_ENCODED_BYTES) {
            throw new PicFormatException(0, "Encoded PIC exceeds maximum safety limit of " + MAX_ENCODED_BYTES);
        }
        if (input.length < HEADER_BYTES + TRAILER_BYTES) {
            throw new PicFormatException(0, "Truncated PIC input: " + input.length + " bytes");
        }
        for (int i = 0; i < MAGIC.length; i++) {
            if (input[i] != MAGIC[i]) {
                throw new PicFormatException(i, "Invalid SpidyGfx header magic");
            }
        }

        int width = readUnsignedLe16(input, 8);
        int height = readUnsignedLe16(input, 10);
        if (width == 0 || height == 0) {
            throw new PicFormatException(8, "PIC dimensions must be non-zero: " + width + "x" + height);
        }

        long strideLong = (long) width + (width & 1);
        long storedSizeLong = strideLong * (long) height;
        if (storedSizeLong > MAX_STORED_INDEX_BYTES) {
            throw new PicFormatException(
                    8,
                    "Expanded image (" + storedSizeLong + " bytes) exceeds maximum budget of "
                            + MAX_STORED_INDEX_BYTES);
        }

        int stride = (int) strideLong;
        int storedSize = (int) storedSizeLong;
        byte[] storedIndices = new byte[storedSize];
        int rleEnd = input.length - TRAILER_BYTES;
        int pos = HEADER_BYTES;

        for (int row = 0; row < height; row++) {
            int rowBase = row * stride;
            int col = 0;
            while (col < stride) {
                if (pos >= rleEnd) {
                    throw new PicFormatException(pos, "Unexpected end of RLE pixel stream at row " + row);
                }
                int token = input[pos] & 0xFF;
                if (token < 0xC0) {
                    storedIndices[rowBase + col] = (byte) token;
                    col++;
                    pos++;
                } else if (token == 0xC0) {
                    throw new PicFormatException(pos, "Forbidden zero-length RLE token 0xC0");
                } else {
                    int count = token & 0x3F;
                    if (pos + 1 >= rleEnd) {
                        throw new PicFormatException(pos, "Truncated RLE run missing index byte");
                    }
                    if (col + count > stride) {
                        throw new PicFormatException(
                                pos, "RLE run of " + count + " bytes crosses row stride " + stride + " at col " + col);
                    }
                    byte index = input[pos + 1];
                    Arrays.fill(storedIndices, rowBase + col, rowBase + col + count, index);
                    col += count;
                    pos += 2;
                }
            }
        }

        if (pos != rleEnd) {
            throw new PicFormatException(pos, "Extra bytes between RLE pixel stream and palette marker");
        }
        if ((input[rleEnd] & 0xFF) != PALETTE_MARKER) {
            throw new PicFormatException(
                    rleEnd, "Expected 0x0C palette marker, got 0x" + Integer.toHexString(input[rleEnd] & 0xFF));
        }

        byte[] paletteBytes = Arrays.copyOfRange(input, rleEnd + 1, input.length);
        return new PicImage(width, height, stride, storedIndices, paletteBytes);
    }

    private static int readUnsignedLe16(byte[] bytes, int offset) {
        return (bytes[offset] & 0xFF) | ((bytes[offset + 1] & 0xFF) << 8);
    }
}
