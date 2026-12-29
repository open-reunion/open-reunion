package org.openreunion.random;

import java.util.List;
import java.util.Objects;

/**
 * Test-only {@link SemanticRandom} implementation replaying pre-validated draw entries and rejecting bound mismatches
 * or tape exhaustion.
 */
public final class DrawTapeRandom implements SemanticRandom {
    public static final String ALGORITHM_ID = "test-draw-tape";
    public static final int ALGORITHM_REVISION = 1;

    private final List<DrawTapeEntry> entries;
    private int cursor;
    private long lastState;

    /** Creates a tape-backed random stream over {@code entries}. */
    public DrawTapeRandom(List<DrawTapeEntry> entries) {
        Objects.requireNonNull(entries, "entries");
        this.entries = List.copyOf(entries);
    }

    public String algorithmId() {
        return ALGORITHM_ID;
    }

    public int algorithmRevision() {
        return ALGORITHM_REVISION;
    }

    public String adapterId() {
        return ReunionLcg32.ADAPTER_ID;
    }

    public int adapterRevision() {
        return ReunionLcg32.ADAPTER_REVISION;
    }

    @Override
    public long stateUnsigned() {
        return lastState;
    }

    @Override
    public long drawCount() {
        return cursor;
    }

    /** Returns the number of unconsumed entries remaining in this tape. */
    public int remaining() {
        return entries.size() - cursor;
    }

    @Override
    public long nextUnsigned32() {
        if (cursor >= entries.size()) {
            throw new IllegalStateException("Draw tape exhausted at draw " + cursor);
        }
        DrawTapeEntry entry = entries.get(cursor);
        if (!(entry instanceof DrawTapeEntry.Unsigned32(long value))) {
            throw new IllegalArgumentException("Expected Unsigned32 tape entry at index " + cursor + ", got " + entry);
        }
        cursor++;
        lastState = value;
        return value;
    }

    @Override
    public int nextWord(int bound) {
        if (bound < 0 || bound > ReunionLcg32.MAX_WORD_BOUND) {
            throw new IllegalArgumentException("Word bound out of range 0..65535: " + bound);
        }
        if (cursor >= entries.size()) {
            throw new IllegalStateException("Draw tape exhausted at draw " + cursor);
        }
        DrawTapeEntry entry = entries.get(cursor);
        if (!(entry instanceof DrawTapeEntry.Word(int expectedBound, int value))) {
            throw new IllegalArgumentException("Expected Word tape entry at index " + cursor + ", got " + entry);
        }
        if (expectedBound != bound) {
            throw new IllegalArgumentException(
                    "Tape bound mismatch at index " + cursor + ": expected " + expectedBound + " but got " + bound);
        }
        cursor++;
        return value;
    }
}
