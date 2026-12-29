package org.openreunion.media.format.mod;

/** Immutable pattern event cell inside a 4-channel ProTracker {@code M.K.} module. */
public record ModCell(int sampleNumber, int period, int effectCommand, int effectParam) {
    public ModCell {
        if (sampleNumber < 0 || sampleNumber > 31) {
            throw new IllegalArgumentException("sampleNumber must be in 0..31: " + sampleNumber);
        }
        if (period < 0 || period > 4095) {
            throw new IllegalArgumentException("period must fit 12-bit unsigned range: " + period);
        }
        if (effectCommand < 0 || effectCommand > 15) {
            throw new IllegalArgumentException("effectCommand must be in 0..15: " + effectCommand);
        }
        if (effectParam < 0 || effectParam > 255) {
            throw new IllegalArgumentException("effectParam must be in 0..255: " + effectParam);
        }
    }
}
