package org.openreunion.media.format.mod;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Objects;

/**
 * Pure strict decoder for 31-sample, 4-channel ProTracker {@code M.K.} music modules ({@code .MOD} /
 * {@code ANIM/*.SPD}).
 *
 * <p>Requires complete header, {@code "M.K."} signature, order indices in {@code 0..63}, valid pattern tables, complete
 * sample declarations, and exact declared-to-EOF sample byte length without silent zero padding.
 */
public final class ModDecoder {
    public static final String DECODER_ID = "protracker-mk";
    public static final int DECODER_REVISION = 1;
    public static final int MAX_ENCODED_BYTES = 8 * 1024 * 1024;
    private static final int HEADER_BYTES = 1084;
    private static final int PATTERN_BYTES = ModModule.ROWS_PER_PATTERN * ModModule.CHANNEL_COUNT * 4;

    private ModDecoder() {}

    /**
     * Decodes a strict 4-channel ProTracker {@code M.K.} module byte buffer into an immutable {@link ModModule}.
     *
     * @throws NullPointerException when {@code source} is null
     * @throws ModFormatException when header, signature, order table, loop bounds, or sample EOF checks fail
     */
    public static ModModule decode(byte[] source) throws ModFormatException {
        return decodeInternal(source, 0);
    }

    /**
     * Decodes a 4-channel ProTracker {@code M.K.} module whose final non-empty sample stops an exact caller-verified
     * number of bytes short of its declared descriptor length at EOF, clamping only that final sample with zero padding
     * bytes.
     *
     * @throws NullPointerException when {@code source} is null
     * @throws IllegalArgumentException when {@code exactFinalSampleDeficitBytes} is not strictly positive
     * @throws ModFormatException when header, signature, order table, loop bounds, or exact deficit EOF checks fail
     */
    public static ModModule decodeWithFinalSampleDeficit(byte[] source, int exactFinalSampleDeficitBytes)
            throws ModFormatException {
        if (exactFinalSampleDeficitBytes <= 0) {
            throw new IllegalArgumentException(
                    "exactFinalSampleDeficitBytes must be positive: " + exactFinalSampleDeficitBytes);
        }
        return decodeInternal(source, exactFinalSampleDeficitBytes);
    }

    private static ModModule decodeInternal(byte[] source, int exactFinalSampleDeficitBytes) throws ModFormatException {
        Objects.requireNonNull(source, "source");
        if (source.length > MAX_ENCODED_BYTES) {
            throw new ModFormatException(0, "MOD stream exceeds safety budget of " + MAX_ENCODED_BYTES + " bytes");
        }
        if (source.length < HEADER_BYTES) {
            throw new ModFormatException(source.length, "Truncated MOD header: " + source.length + " bytes");
        }
        if (source[1080] != 'M' || source[1081] != '.' || source[1082] != 'K' || source[1083] != '.') {
            throw new ModFormatException(1080, "Unsupported MOD signature; expected M.K.");
        }
        int songPositions = source[950] & 0xFF;
        if (songPositions < 1 || songPositions > ModModule.ORDER_TABLE_SIZE) {
            throw new ModFormatException(950, "Song positions must be in 1..128: " + songPositions);
        }
        int restartByte = source[951] & 0xFF;

        int[] orderTable = new int[ModModule.ORDER_TABLE_SIZE];
        int highestOrder = 0;
        for (int i = 0; i < ModModule.ORDER_TABLE_SIZE; i++) {
            int order = source[952 + i] & 0xFF;
            if (order > 63) {
                throw new ModFormatException(952 + i, "Pattern order outside 0..63 M.K. profile: " + order);
            }
            orderTable[i] = order;
            highestOrder = Math.max(highestOrder, order);
        }
        int patternCount = highestOrder + 1;
        int patternEnd = HEADER_BYTES + (PATTERN_BYTES * patternCount);
        if (patternEnd > source.length) {
            throw new ModFormatException(source.length, "Truncated pattern data before offset " + patternEnd);
        }

        int totalCells = patternCount * ModModule.ROWS_PER_PATTERN * ModModule.CHANNEL_COUNT;
        var cells = new ModCell[totalCells];
        int cellIdx = 0;
        for (int pos = HEADER_BYTES; pos < patternEnd; pos += 4) {
            int b0 = source[pos] & 0xFF;
            int b1 = source[pos + 1] & 0xFF;
            int b2 = source[pos + 2] & 0xFF;
            int b3 = source[pos + 3] & 0xFF;
            int sample = (b0 & 0xF0) | ((b2 & 0xF0) >>> 4);
            if (sample > ModModule.SAMPLE_SLOT_COUNT) {
                throw new ModFormatException(pos, "Pattern cell sample outside 0..31: " + sample);
            }
            int period = ((b0 & 0x0F) << 8) | b1;
            int effectCmd = b2 & 0x0F;
            cells[cellIdx++] = new ModCell(sample, period, effectCmd, b3);
        }

        var descriptorMeta = new int[ModModule.SAMPLE_SLOT_COUNT][5];
        long sampleOffset = patternEnd;
        int lastNonEmptySample = -1;
        for (int i = 0; i < ModModule.SAMPLE_SLOT_COUNT; i++) {
            int at = 20 + (30 * i);
            int lengthBytes = readU16Be(source, at + 22) * 2;
            int finetune = source[at + 24] & 0xFF;
            int volume = source[at + 25] & 0xFF;
            int loopStartBytes = readU16Be(source, at + 26) * 2;
            int loopLengthBytes = readU16Be(source, at + 28) * 2;
            if (finetune > 15) {
                throw new ModFormatException(at + 24, "Sample finetune outside 0..15: " + finetune);
            }
            if (volume > 64) {
                throw new ModFormatException(at + 25, "Sample volume outside 0..64: " + volume);
            }
            if (loopLengthBytes > 2 && ((long) loopStartBytes + loopLengthBytes) > lengthBytes) {
                throw new ModFormatException(at + 26, "Sample loop exceeds declared length");
            }
            if (lengthBytes > 0) {
                lastNonEmptySample = i;
            }
            descriptorMeta[i][0] = lengthBytes;
            descriptorMeta[i][1] = finetune;
            descriptorMeta[i][2] = volume;
            descriptorMeta[i][3] = loopStartBytes;
            descriptorMeta[i][4] = loopLengthBytes;
            sampleOffset += lengthBytes;
        }
        if (exactFinalSampleDeficitBytes == 0) {
            if (sampleOffset != source.length) {
                throw new ModFormatException(
                        (int) Math.min(sampleOffset, source.length),
                        "MOD declared sample extent " + sampleOffset + " differs from EOF " + source.length);
            }
        } else {
            if (lastNonEmptySample < 0) {
                throw new ModFormatException(
                        source.length, "MOD declared no non-empty sample to absorb final sample deficit");
            }
            if (sampleOffset - exactFinalSampleDeficitBytes != source.length) {
                throw new ModFormatException(
                        (int) Math.min(sampleOffset, source.length),
                        "MOD declared sample extent " + sampleOffset + " minus deficit " + exactFinalSampleDeficitBytes
                                + " differs from EOF " + source.length);
            }
            int clampedLength = descriptorMeta[lastNonEmptySample][0] - exactFinalSampleDeficitBytes;
            if (clampedLength <= 0) {
                throw new ModFormatException(
                        20 + (30 * lastNonEmptySample) + 22,
                        "Final sample length " + descriptorMeta[lastNonEmptySample][0] + " cannot absorb deficit "
                                + exactFinalSampleDeficitBytes);
            }
            int loopStartBytes = descriptorMeta[lastNonEmptySample][3];
            int loopLengthBytes = descriptorMeta[lastNonEmptySample][4];
            if (loopLengthBytes > 2 && ((long) loopStartBytes + loopLengthBytes) > clampedLength) {
                throw new ModFormatException(
                        20 + (30 * lastNonEmptySample) + 26, "Sample loop exceeds clamped final sample length");
            }
            descriptorMeta[lastNonEmptySample][0] = clampedLength;
        }

        var samples = new ArrayList<ModSample>(ModModule.SAMPLE_SLOT_COUNT);
        int cursor = patternEnd;
        for (int i = 0; i < ModModule.SAMPLE_SLOT_COUNT; i++) {
            int len = descriptorMeta[i][0];
            byte[] pcm = len == 0 ? new byte[0] : Arrays.copyOfRange(source, cursor, cursor + len);
            samples.add(new ModSample(
                    cursor,
                    len,
                    descriptorMeta[i][1],
                    descriptorMeta[i][2],
                    descriptorMeta[i][3],
                    descriptorMeta[i][4],
                    pcm));
            cursor += len;
        }
        byte[] titleBytes = Arrays.copyOfRange(source, 0, 20);
        return new ModModule(titleBytes, songPositions, restartByte, orderTable, patternCount, cells, samples);
    }

    private static int readU16Be(byte[] source, int offset) {
        return ((source[offset] & 0xFF) << 8) | (source[offset + 1] & 0xFF);
    }
}
