package org.openreunion.media.format.pic;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Pure strict decoder for {@code spidy-anim} ({@code SpidyAnim}) multi-frame animation streams supporting
 * previous-frame and fixed first-frame delta composition.
 */
public final class SpidyAnimDecoder {
    public static final String DECODER_ID = "spidy-anim";
    public static final int DECODER_REVISION = 1;
    public static final int MAX_STREAM_BYTES = 16 * 1024 * 1024;
    public static final int MAX_FRAME_PIXELS = 320 * 200;
    public static final int MAX_FRAMES = 4096;
    public static final long MAX_TOTAL_PIXELS = 64L * 1024 * 1024;

    private static final int FRAME_HEADER_BYTES = 15;
    private static final byte[] MAGIC = "SpidyAnim".getBytes(StandardCharsets.US_ASCII);

    private SpidyAnimDecoder() {}

    /** Immutable decoded {@code SpidyAnim} video frame storing row-major unsigned palette indices without a palette. */
    public record Frame(int width, int height, byte[] indices) {
        public Frame {
            if (width < 1 || height < 1) {
                throw new IllegalArgumentException("Frame dimensions must be positive: " + width + "x" + height);
            }
            Objects.requireNonNull(indices, "indices");
            int expectedPixels = Math.multiplyExact(width, height);
            if (indices.length != expectedPixels) {
                throw new IllegalArgumentException("Frame pixel count mismatch: " + indices.length);
            }
            indices = indices.clone();
        }

        /** Returns unsigned palette index {@code 0..255} at {@code (x, y)}. */
        public int indexAt(int x, int y) {
            if (x < 0 || x >= width || y < 0 || y >= height) {
                throw new IndexOutOfBoundsException("Coordinate (" + x + ", " + y + ") out of " + width + "x" + height);
            }
            return indices[(y * width) + x] & 0xFF;
        }

        @Override
        public byte[] indices() {
            return indices.clone();
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof Frame that)) {
                return false;
            }
            return width == that.width && height == that.height && Arrays.equals(indices, that.indices);
        }

        @Override
        public int hashCode() {
            int result = Objects.hash(width, height);
            return 31 * result + Arrays.hashCode(indices);
        }
    }

    /**
     * Decodes every frame record in a {@code SpidyAnim} stream using previous-frame delta composition until exact EOF.
     */
    public static List<Frame> decodePreviousFrame(byte[] input) throws PicFormatException {
        return decode(input, false, 0, -1, true);
    }

    /**
     * Decodes a contiguous half-open frame range {@code [startFrameInclusive, endFrameExclusive)} from a previous-frame
     * delta {@code SpidyAnim} stream while validating all frame headers, delta payloads, and exact EOF.
     *
     * <p>When {@code accumulateBeforeStart} is {@code false} and {@code startFrameInclusive > 0}, deltas before
     * {@code startFrameInclusive} are validated and then cleared back to palette index {@code 0} immediately before
     * applying frame {@code startFrameInclusive}.
     *
     * @throws IllegalArgumentException when {@code startFrameInclusive < 0} or {@code endFrameExclusive <
     *     startFrameInclusive}
     */
    public static List<Frame> decodePreviousFrameSubrange(
            byte[] input, int startFrameInclusive, int endFrameExclusive, boolean accumulateBeforeStart)
            throws PicFormatException {
        if (startFrameInclusive < 0 || endFrameExclusive < startFrameInclusive) {
            throw new IllegalArgumentException(
                    "Invalid SpidyAnim frame subrange [" + startFrameInclusive + ", " + endFrameExclusive + ")");
        }
        return decode(input, false, startFrameInclusive, endFrameExclusive, accumulateBeforeStart);
    }

    /**
     * Decodes every frame record in a {@code SpidyAnim} stream using fixed first-frame delta composition until exact
     * EOF.
     *
     * <p>Frame 0 establishes the baseline canvas; every subsequent record applies its delta against that decoded first
     * frame rather than the preceding frame.
     */
    public static List<Frame> decodeFirstFrame(byte[] input) throws PicFormatException {
        return decode(input, true, 0, -1, true);
    }

    private static List<Frame> decode(
            byte[] input,
            boolean firstFrameComposition,
            int startFrameInclusive,
            int endFrameExclusive,
            boolean accumulateBeforeStart)
            throws PicFormatException {
        Objects.requireNonNull(input, "input");
        if (input.length == 0) {
            throw new PicFormatException(0, "SpidyAnim stream cannot be empty");
        }
        if (input.length > MAX_STREAM_BYTES) {
            throw new PicFormatException(0, "SpidyAnim stream exceeds safety size: " + input.length);
        }

        var frames = new ArrayList<Frame>();
        int expectedWidth = -1;
        int expectedHeight = -1;
        long totalPixels = 0L;
        byte[] state = null;
        byte[] firstFrame = null;
        int pos = 0;
        int frameIndex = 0;

        while (pos < input.length) {
            if (frameIndex >= MAX_FRAMES) {
                throw new PicFormatException(pos, "SpidyAnim frame count exceeds safety limit " + MAX_FRAMES);
            }
            if (pos + FRAME_HEADER_BYTES > input.length) {
                throw new PicFormatException(pos, "Truncated SpidyAnim frame header");
            }
            int payloadLength = readUnsignedLe16(input, pos);
            for (int i = 0; i < MAGIC.length; i++) {
                if (input[pos + 2 + i] != MAGIC[i]) {
                    throw new PicFormatException(pos + 2 + i, "Invalid SpidyAnim header magic");
                }
            }
            int width = readUnsignedLe16(input, pos + 11);
            int height = readUnsignedLe16(input, pos + 13);
            if (width == 0 || height == 0 || (width & 1) != 0) {
                throw new PicFormatException(
                        pos + 11, "SpidyAnim requires positive even dimensions, got " + width + "x" + height);
            }
            long pixelCountLong = (long) width * height;
            if (pixelCountLong > MAX_FRAME_PIXELS) {
                throw new PicFormatException(pos + 11, "SpidyAnim dimensions exceed safety cap");
            }
            totalPixels += pixelCountLong;
            if (totalPixels > MAX_TOTAL_PIXELS) {
                throw new PicFormatException(pos + 11, "SpidyAnim cumulative pixel budget exceeds safety cap");
            }
            if (expectedWidth < 0) {
                expectedWidth = width;
                expectedHeight = height;
                state = new byte[(int) pixelCountLong];
            } else if (width != expectedWidth || height != expectedHeight) {
                throw new PicFormatException(
                        pos + 11,
                        "Inconsistent SpidyAnim frame dimensions " + width + "x" + height + " vs " + expectedWidth + "x"
                                + expectedHeight);
            } else if (firstFrameComposition) {
                System.arraycopy(firstFrame, 0, state, 0, state.length);
            }

            if (frameIndex == startFrameInclusive && !accumulateBeforeStart && startFrameInclusive > 0) {
                Arrays.fill(state, (byte) 0);
            }

            int payloadStart = pos + FRAME_HEADER_BYTES;
            int payloadEnd = payloadStart + payloadLength;
            if (payloadEnd > input.length) {
                throw new PicFormatException(pos, "Truncated SpidyAnim frame payload");
            }
            applyDelta(input, payloadStart, payloadEnd, state, frameIndex == 0);
            if (frameIndex >= startFrameInclusive && (endFrameExclusive < 0 || frameIndex < endFrameExclusive)) {
                frames.add(new Frame(expectedWidth, expectedHeight, state));
            }
            if (firstFrameComposition && firstFrame == null) {
                firstFrame = state.clone();
            }
            pos = payloadEnd;
            frameIndex++;
        }
        if (endFrameExclusive >= 0 && frameIndex < endFrameExclusive) {
            throw new PicFormatException(
                    pos,
                    "SpidyAnim stream ended at frame " + frameIndex + " before required frame " + endFrameExclusive);
        }
        return List.copyOf(frames);
    }

    private static void applyDelta(byte[] input, int start, int end, byte[] state, boolean forbidSkips)
            throws PicFormatException {
        int pos = start;
        int cursor = 0;
        while (pos < end) {
            int token = input[pos] & 0xFF;
            if (token < 0x80) {
                if (cursor >= state.length) {
                    throw new PicFormatException(pos, "SpidyAnim literal exceeds frame extent");
                }
                state[cursor++] = (byte) token;
                pos++;
            } else if (token == 0x80) {
                if (forbidSkips) {
                    throw new PicFormatException(pos, "First frame of SpidyAnim stream cannot contain skips");
                }
                if (pos + 2 >= end) {
                    throw new PicFormatException(pos, "Truncated extended skip token in SpidyAnim");
                }
                int count = readUnsignedLe16(input, pos + 1);
                if (count == 0 || cursor + count > state.length) {
                    throw new PicFormatException(pos, "Invalid extended skip count " + count + " in SpidyAnim");
                }
                cursor += count;
                pos += 3;
            } else if (token < 0xC0) {
                if (forbidSkips) {
                    throw new PicFormatException(pos, "First frame of SpidyAnim stream cannot contain skips");
                }
                int count = token & 0x3F;
                if (count == 0 || cursor + count > state.length) {
                    throw new PicFormatException(pos, "Invalid short skip count " + count + " in SpidyAnim");
                }
                cursor += count;
                pos++;
            } else if (token == 0xC0) {
                if (pos + 3 >= end) {
                    throw new PicFormatException(pos, "Truncated extended fill token in SpidyAnim");
                }
                int count = readUnsignedLe16(input, pos + 1);
                if (count == 0 || cursor + count > state.length) {
                    throw new PicFormatException(pos, "Invalid extended fill count " + count + " in SpidyAnim");
                }
                byte value = input[pos + 3];
                Arrays.fill(state, cursor, cursor + count, value);
                cursor += count;
                pos += 4;
            } else {
                if (pos + 1 >= end) {
                    throw new PicFormatException(pos, "Truncated short fill token in SpidyAnim");
                }
                int count = token & 0x3F;
                if (count == 0 || cursor + count > state.length) {
                    throw new PicFormatException(pos, "Invalid short fill count " + count + " in SpidyAnim");
                }
                byte value = input[pos + 1];
                Arrays.fill(state, cursor, cursor + count, value);
                cursor += count;
                pos += 2;
            }
        }
        if (cursor != state.length) {
            throw new PicFormatException(end, "SpidyAnim frame ended at cursor " + cursor + " of " + state.length);
        }
    }

    private static int readUnsignedLe16(byte[] input, int offset) {
        return (input[offset] & 0xFF) | ((input[offset + 1] & 0xFF) << 8);
    }
}
