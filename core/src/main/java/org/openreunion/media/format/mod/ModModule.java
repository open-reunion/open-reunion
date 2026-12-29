package org.openreunion.media.format.mod;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Immutable decoded 31-sample, 4-channel ProTracker {@code M.K.} module containing pattern tables, song order list, and
 * complete signed 8-bit PCM instruments.
 */
public final class ModModule {
    public static final int CHANNEL_COUNT = 4;
    public static final int ROWS_PER_PATTERN = 64;
    public static final int ORDER_TABLE_SIZE = 128;
    public static final int SAMPLE_SLOT_COUNT = 31;

    private final byte[] titleBytes;
    private final int songPositions;
    private final int restartByte;
    private final int[] orderTable;
    private final int patternCount;
    private final ModCell[] patternCells;
    private final List<ModSample> samples;

    ModModule(
            byte[] titleBytes,
            int songPositions,
            int restartByte,
            int[] orderTable,
            int patternCount,
            ModCell[] patternCells,
            List<ModSample> samples) {
        this.titleBytes = Objects.requireNonNull(titleBytes, "titleBytes").clone();
        this.songPositions = songPositions;
        this.restartByte = restartByte;
        this.orderTable = Objects.requireNonNull(orderTable, "orderTable").clone();
        this.patternCount = patternCount;
        this.patternCells = Objects.requireNonNull(patternCells, "patternCells").clone();
        this.samples = List.copyOf(Objects.requireNonNull(samples, "samples"));
    }

    public int songPositions() {
        return songPositions;
    }

    public int restartByte() {
        return restartByte;
    }

    public int patternCount() {
        return patternCount;
    }

    public int orderAt(int songPosition) {
        if (songPosition < 0 || songPosition >= ORDER_TABLE_SIZE) {
            throw new IllegalArgumentException("Song position must be in 0..127: " + songPosition);
        }
        return orderTable[songPosition];
    }

    /** Returns one of the 31 sample slots using 1-based ProTracker index ({@code 1..31}). */
    public ModSample sample(int oneBasedIndex) {
        if (oneBasedIndex < 1 || oneBasedIndex > SAMPLE_SLOT_COUNT) {
            throw new IllegalArgumentException("Sample slot must be in 1..31: " + oneBasedIndex);
        }
        return samples.get(oneBasedIndex - 1);
    }

    /** Returns the event cell at {@code (patternIndex, row 0..63, channel 0..3)}. */
    public ModCell cell(int patternIndex, int row, int channel) {
        if (patternIndex < 0 || patternIndex >= patternCount) {
            throw new IllegalArgumentException("patternIndex out of range: " + patternIndex);
        }
        if (row < 0 || row >= ROWS_PER_PATTERN) {
            throw new IllegalArgumentException("row out of range: " + row);
        }
        if (channel < 0 || channel >= CHANNEL_COUNT) {
            throw new IllegalArgumentException("channel out of range: " + channel);
        }
        return patternCells[((patternIndex * ROWS_PER_PATTERN) + row) * CHANNEL_COUNT + channel];
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ModModule that)) {
            return false;
        }
        return songPositions == that.songPositions
                && restartByte == that.restartByte
                && patternCount == that.patternCount
                && Arrays.equals(titleBytes, that.titleBytes)
                && Arrays.equals(orderTable, that.orderTable)
                && Arrays.equals(patternCells, that.patternCells)
                && samples.equals(that.samples);
    }

    @Override
    public int hashCode() {
        int result = Objects.hash(songPositions, restartByte, patternCount, samples);
        result = (31 * result) + Arrays.hashCode(titleBytes);
        result = (31 * result) + Arrays.hashCode(orderTable);
        return (31 * result) + Arrays.hashCode(patternCells);
    }
}
