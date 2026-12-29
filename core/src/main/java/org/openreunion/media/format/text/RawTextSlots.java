package org.openreunion.media.format.text;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Pure decoder for fixed-width length-prefixed {@code TEXT/*.RAW} string tables preserving substantive opaque suffixes.
 */
public final class RawTextSlots {
    public static final int MAX_SLOTS = 16_384;

    private final byte[][] content;
    private final byte[][] suffixes;

    private RawTextSlots(byte[][] content, byte[][] suffixes) {
        this.content = content;
        this.suffixes = suffixes;
    }

    /**
     * Decodes fixed-stride {@code (1 + capacity)} RAW slots requiring printable ASCII/CP437 content in
     * {@code 0x20..0x7E} and preserving trailing suffix bytes intact.
     */
    public static RawTextSlots decode(byte[] input, int capacity) throws TextFormatException {
        Objects.requireNonNull(input, "input");
        if (capacity < 1 || capacity > 255) {
            throw new IllegalArgumentException("RAW slot capacity must be in 1..255: " + capacity);
        }
        int stride = 1 + capacity;
        if (input.length == 0 || (input.length % stride) != 0) {
            throw new TextFormatException(0, "RAW size " + input.length + " is not a positive multiple of " + stride);
        }
        int slots = input.length / stride;
        if (slots > MAX_SLOTS) {
            throw new TextFormatException(0, "RAW slot count " + slots + " exceeds limit " + MAX_SLOTS);
        }

        byte[][] content = new byte[slots][];
        byte[][] suffixes = new byte[slots][];
        for (int slot = 0; slot < slots; slot++) {
            int offset = slot * stride;
            int len = input[offset] & 0xFF;
            if (len > capacity) {
                throw new TextFormatException(offset, "RAW slot length " + len + " exceeds capacity " + capacity);
            }
            for (int i = 0; i < len; i++) {
                int ch = input[offset + 1 + i] & 0xFF;
                if (ch < 0x20 || ch > 0x7E) {
                    throw new TextFormatException(
                            offset + 1 + i, "RAW slot byte 0x" + Integer.toHexString(ch) + " outside 0x20..0x7E");
                }
            }
            content[slot] = Arrays.copyOfRange(input, offset + 1, offset + 1 + len);
            suffixes[slot] = Arrays.copyOfRange(input, offset + 1 + len, offset + stride);
        }
        return new RawTextSlots(content, suffixes);
    }

    /**
     * Decodes mixed-capacity fixed-stride Pascal string records (such as {@code TEXT/SZ_FACE.RAW}) requiring printable
     * bytes in {@code 0x20..0x7E} inside each field's active length.
     */
    public static List<List<String>> decodeMixedRecordFields(byte[] input, int... fieldCapacities)
            throws TextFormatException {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(fieldCapacities, "fieldCapacities");
        if (fieldCapacities.length == 0) {
            throw new IllegalArgumentException("At least one field capacity is required");
        }
        int recordStride = getRecordStride(input, fieldCapacities);
        int recordCount = input.length / recordStride;
        var records = new ArrayList<List<String>>(recordCount);
        for (int r = 0; r < recordCount; r++) {
            int offset = r * recordStride;
            var fields = new ArrayList<String>(fieldCapacities.length);
            for (int capacity : fieldCapacities) {
                int len = input[offset] & 0xFF;
                if (len > capacity) {
                    throw new TextFormatException(offset, "RAW field length " + len + " exceeds capacity " + capacity);
                }
                for (int i = 0; i < len; i++) {
                    int ch = input[offset + 1 + i] & 0xFF;
                    if (ch < 0x20 || ch > 0x7E) {
                        throw new TextFormatException(
                                offset + 1 + i, "RAW slot byte 0x" + Integer.toHexString(ch) + " outside 0x20..0x7E");
                    }
                }
                fields.add(new String(input, offset + 1, len, StandardCharsets.US_ASCII));
                offset += 1 + capacity;
            }
            records.add(List.copyOf(fields));
        }
        return List.copyOf(records);
    }

    private static int getRecordStride(byte[] input, int[] fieldCapacities) throws TextFormatException {
        int recordStride = 0;
        for (int capacity : fieldCapacities) {
            if (capacity < 1 || capacity > 255) {
                throw new IllegalArgumentException("Field capacity must be in 1..255: " + capacity);
            }
            recordStride += 1 + capacity;
        }
        if (input.length == 0 || (input.length % recordStride) != 0) {
            throw new TextFormatException(
                    0, "RAW size " + input.length + " is not a positive multiple of " + recordStride);
        }
        return recordStride;
    }

    /** Returns the total number of slots in this table. */
    public int slotCount() {
        return content.length;
    }

    /** Returns the decoded US-ASCII content string at {@code slotIndex}. */
    public String contentAscii(int slotIndex) {
        return new String(content[slotIndex], StandardCharsets.US_ASCII);
    }

    /** Returns a defensive copy of the opaque bytes following the active content in {@code slotIndex}. */
    public byte[] suffixBytes(int slotIndex) {
        return suffixes[slotIndex].clone();
    }
}
