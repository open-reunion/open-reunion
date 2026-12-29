package org.openreunion.media.format.icon;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Pure decoder for concatenated {@code ICON.ALL} RLE sprite streams ({@code 40x24} indexed icons with {@code 0x0C}
 * record suffixes).
 */
public final class IconAllDecoder {
    private static final int LENGTH_PREFIX_BYTES = 2;
    private static final int SUFFIX_BYTE = 0x0C;
    private static final int MAX_STREAM_BYTES = 16 * 1024 * 1024;
    private static final int MAX_RECORDS = 16_384;

    private IconAllDecoder() {}

    /**
     * Decodes every record in an {@code ICON.ALL} byte stream until exact EOF.
     *
     * @throws NullPointerException when {@code input} is null
     * @throws IconAllFormatException when empty, truncated, using forbidden {@code 0xC0}, crossing row bounds, or
     *     missing the {@code 0x0C} suffix
     */
    public static List<IconSprite> decodeAll(byte[] input) throws IconAllFormatException {
        Objects.requireNonNull(input, "input");
        if (input.length == 0) {
            throw new IconAllFormatException(0, "ICON.ALL stream cannot be empty");
        }
        if (input.length > MAX_STREAM_BYTES) {
            throw new IconAllFormatException(0, "ICON.ALL stream exceeds maximum safety size");
        }

        var sprites = new ArrayList<IconSprite>();
        int pos = 0;
        while (pos < input.length) {
            if (sprites.size() >= MAX_RECORDS) {
                throw new IconAllFormatException(pos, "ICON.ALL record count exceeds maximum safety limit");
            }
            if (pos + LENGTH_PREFIX_BYTES > input.length) {
                throw new IconAllFormatException(pos, "Truncated ICON.ALL record length word");
            }
            int payloadLength = (input[pos] & 0xFF) | ((input[pos + 1] & 0xFF) << 8);
            pos += LENGTH_PREFIX_BYTES;
            if (payloadLength < 1 || pos + payloadLength > input.length) {
                throw new IconAllFormatException(pos - LENGTH_PREFIX_BYTES, "Invalid ICON.ALL record payload length");
            }
            int recordEnd = pos + payloadLength;
            int rleEnd = recordEnd - 1;
            if ((input[rleEnd] & 0xFF) != SUFFIX_BYTE) {
                throw new IconAllFormatException(rleEnd, "Missing required 0x0C ICON.ALL record suffix");
            }
            byte[] pixels = decodeOneSprite(input, pos, rleEnd);
            sprites.add(new IconSprite(pixels));
            pos = recordEnd;
        }
        return List.copyOf(sprites);
    }

    private static byte[] decodeOneSprite(byte[] input, int start, int rleEnd) throws IconAllFormatException {
        byte[] indices = new byte[IconSprite.PIXEL_COUNT];
        int pos = start;
        for (int row = 0; row < IconSprite.HEIGHT; row++) {
            int rowBase = row * IconSprite.WIDTH;
            int col = 0;
            while (col < IconSprite.WIDTH) {
                if (pos >= rleEnd) {
                    throw new IconAllFormatException(pos, "Truncated RLE stream in ICON.ALL row " + row);
                }
                int token = input[pos] & 0xFF;
                if (token < 0xC0) {
                    indices[rowBase + col] = (byte) token;
                    col++;
                    pos++;
                } else if (token == 0xC0) {
                    throw new IconAllFormatException(pos, "Forbidden zero-length RLE token 0xC0");
                } else {
                    int count = token & 0x3F;
                    if (pos + 1 >= rleEnd) {
                        throw new IconAllFormatException(pos, "Truncated RLE run operand in ICON.ALL");
                    }
                    if (col + count > IconSprite.WIDTH) {
                        throw new IconAllFormatException(
                                pos, "RLE run of " + count + " crosses 40-pixel row width at col " + col);
                    }
                    byte value = input[pos + 1];
                    Arrays.fill(indices, rowBase + col, rowBase + col + count, value);
                    col += count;
                    pos += 2;
                }
            }
        }
        if (pos != rleEnd) {
            throw new IconAllFormatException(pos, "Trailing RLE bytes before 0x0C suffix in ICON.ALL record");
        }
        return indices;
    }
}
