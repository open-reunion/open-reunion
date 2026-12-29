package org.openreunion.random;

/** Single deterministic entry in a test draw tape. */
public sealed interface DrawTapeEntry permits DrawTapeEntry.Unsigned32, DrawTapeEntry.Word {
    /** Scripted full-width unsigned 32-bit draw in {@code 0..4294967295}. */
    record Unsigned32(long value) implements DrawTapeEntry {
        public Unsigned32 {
            if (value < 0L || value > 0xFFFF_FFFFL) {
                throw new IllegalArgumentException("Unsigned32 tape value out of range: " + value);
            }
        }
    }

    /** Scripted word-scaled draw expecting a specific bound in {@code 0..65535}. */
    record Word(int expectedBound, int value) implements DrawTapeEntry {
        public Word {
            if (expectedBound < 0 || expectedBound > ReunionLcg32.MAX_WORD_BOUND) {
                throw new IllegalArgumentException("Word bound out of range 0..65535: " + expectedBound);
            }
            if (expectedBound <= 1) {
                if (value != 0) {
                    throw new IllegalArgumentException("Word value must be 0 for bound " + expectedBound);
                }
            } else if (value < 0 || value >= expectedBound) {
                throw new IllegalArgumentException("Word value " + value + " out of range 0.." + (expectedBound - 1));
            }
        }
    }
}
