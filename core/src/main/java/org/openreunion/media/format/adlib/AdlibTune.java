package org.openreunion.media.format.adlib;

import java.util.Objects;

/**
 * Immutable decoded Reunion AdLib (OPL2) tune after reversing byte order and applying {@code +0x2F} per-byte
 * unobfuscation.
 *
 * <p>Binary layout: 51 order entries ({@code 0xFF}-terminated), 128 twelve-byte instrument definitions starting at
 * {@code 0x033}, and 64-row × 9-channel × 2-byte patterns starting at {@code 0x633}.
 */
public final class AdlibTune {
    public static final int ORDER_LIST_OFFSET = 0x000;
    public static final int ORDER_LIST_CAPACITY = 51;
    public static final int END_OF_ORDER_LIST = 0xFF;
    public static final int INSTRUMENT_TABLE_OFFSET = 0x033;
    public static final int INSTRUMENT_COUNT = 128;
    public static final int INSTRUMENT_STRIDE = 12;
    public static final int PATTERN_DATA_OFFSET = 0x633;
    public static final int PATTERN_ROWS = 64;
    public static final int CHANNEL_COUNT = 9;
    public static final int PATTERN_BYTES = PATTERN_ROWS * CHANNEL_COUNT * 2;
    public static final int ADDRESS_SPACE_BYTES = 0x10000;

    private final byte[] data;
    private final int orderCount;

    AdlibTune(byte[] unObfuscatedData, int orderCount) {
        this.data = Objects.requireNonNull(unObfuscatedData, "unObfuscatedData").clone();
        this.orderCount = orderCount;
    }

    /** Returns the un-obfuscated tune size in bytes. */
    public int byteCount() {
        return data.length;
    }

    /** Returns the number of active pattern order entries before the {@code 0xFF} sentinel. */
    public int orderCount() {
        return orderCount;
    }

    /** Returns the unsigned byte {@code 0..255} at {@code offset}, or {@code 0} past the loaded image up to 64 KiB. */
    public int byteAt(int offset) {
        if (offset < 0 || offset >= ADDRESS_SPACE_BYTES) {
            throw new IllegalArgumentException("Tune offset out of 64 KiB range: " + offset);
        }
        if (offset >= data.length) {
            return 0;
        }
        return data[offset] & 0xFF;
    }

    /** Returns the pattern order byte {@code 0..255} at {@code orderIndex} ({@code 0..50}). */
    public int orderAt(int orderIndex) {
        if (orderIndex < 0 || orderIndex >= ORDER_LIST_CAPACITY) {
            throw new IllegalArgumentException("orderIndex must be in 0..50: " + orderIndex);
        }
        return data[ORDER_LIST_OFFSET + orderIndex] & 0xFF;
    }

    /** Returns unsigned byte {@code fieldIndex} ({@code 0..11}) of {@code instrumentIndex} ({@code 0..127}). */
    public int instrumentByte(int instrumentIndex, int fieldIndex) {
        if (instrumentIndex < 0 || instrumentIndex >= INSTRUMENT_COUNT) {
            throw new IllegalArgumentException("instrumentIndex must be in 0..127: " + instrumentIndex);
        }
        if (fieldIndex < 0 || fieldIndex >= INSTRUMENT_STRIDE) {
            throw new IllegalArgumentException("fieldIndex must be in 0..11: " + fieldIndex);
        }
        int offset = INSTRUMENT_TABLE_OFFSET + (instrumentIndex * INSTRUMENT_STRIDE) + fieldIndex;
        return data[offset] & 0xFF;
    }
}
