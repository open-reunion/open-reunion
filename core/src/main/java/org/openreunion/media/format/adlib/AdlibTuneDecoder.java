package org.openreunion.media.format.adlib;

import java.util.Objects;

/**
 * Decodes Reunion {@code GRWAR/<NAME>.PIC} AdLib FM tunes into immutable {@link AdlibTune} instances.
 *
 * <p>Reverses the raw file byte-for-byte and adds {@code 0x2F} modulo 256 to recover the order list, 128 FM
 * instruments, and pattern data. Validates size bounds ({@code 1,587..31,700} bytes), a terminating {@code 0xFF} order
 * sentinel, and in-bounds starting offsets for every referenced pattern.
 */
public final class AdlibTuneDecoder {
    public static final String DECODER_ID = "adlib-tune";
    public static final int DECODER_REVISION = 1;
    public static final int MIN_TUNE_BYTES = AdlibTune.PATTERN_DATA_OFFSET;
    public static final int MAX_TUNE_BYTES = 0x7BD4;

    private AdlibTuneDecoder() {}

    /** Decodes and validates raw obfuscated {@code GRWAR/*.PIC} bytes into an {@link AdlibTune}. */
    public static AdlibTune decode(byte[] rawBytes) throws AdlibFormatException {
        Objects.requireNonNull(rawBytes, "rawBytes");
        int length = rawBytes.length;
        if (length < MIN_TUNE_BYTES) {
            throw new AdlibFormatException(
                    0, "Tune shorter than minimum header/instrument size (" + length + " < " + MIN_TUNE_BYTES + ")");
        }
        if (length > MAX_TUNE_BYTES) {
            throw new AdlibFormatException(
                    length, "Tune exceeds maximum AdLib buffer size (" + length + " > " + MAX_TUNE_BYTES + ")");
        }

        byte[] decoded = new byte[length];
        for (int i = 0; i < length; i++) {
            decoded[i] = (byte) ((rawBytes[length - 1 - i] + 0x2F) & 0xFF);
        }

        int orderCount = -1;
        for (int i = 0; i < AdlibTune.ORDER_LIST_CAPACITY; i++) {
            int patternIndex = decoded[AdlibTune.ORDER_LIST_OFFSET + i] & 0xFF;
            if (patternIndex == AdlibTune.END_OF_ORDER_LIST) {
                orderCount = i;
                break;
            }
            int patternStart = AdlibTune.PATTERN_DATA_OFFSET + (patternIndex * AdlibTune.PATTERN_BYTES);
            if (patternStart >= length) {
                throw new AdlibFormatException(
                        i,
                        "Order "
                                + i
                                + " references pattern "
                                + patternIndex
                                + " starting at "
                                + patternStart
                                + " beyond tune length "
                                + length);
            }
        }
        if (orderCount < 0) {
            throw new AdlibFormatException(AdlibTune.ORDER_LIST_OFFSET, "Order list missing 0xFF terminator");
        }
        if (orderCount == 0) {
            throw new AdlibFormatException(AdlibTune.ORDER_LIST_OFFSET, "Order list contains no playable patterns");
        }
        return new AdlibTune(decoded, orderCount);
    }
}
