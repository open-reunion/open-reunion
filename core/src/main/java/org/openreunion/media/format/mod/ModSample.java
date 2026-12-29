package org.openreunion.media.format.mod;

import java.util.Arrays;
import java.util.Objects;

/**
 * Immutable 8-bit signed PCM instrument sample inside a ProTracker {@code M.K.} module.
 *
 * <p>Loop regions with {@code loopLengthBytes > 2} must lie within {@code [0, lengthBytes]}. Lengths {@code <= 2}
 * denote non-looping metadata.
 */
public record ModSample(
        int dataOffset,
        int lengthBytes,
        int finetune,
        int volume,
        int loopStartBytes,
        int loopLengthBytes,
        byte[] pcmBytes) {
    public ModSample {
        if (dataOffset < 0 || lengthBytes < 0) {
            throw new IllegalArgumentException("Sample offset and length must be non-negative");
        }
        if (finetune < 0 || finetune > 15) {
            throw new IllegalArgumentException("finetune must be in 0..15: " + finetune);
        }
        if (volume < 0 || volume > 64) {
            throw new IllegalArgumentException("volume must be in 0..64: " + volume);
        }
        if (loopStartBytes < 0 || loopLengthBytes < 0) {
            throw new IllegalArgumentException("loop bounds must be non-negative");
        }
        if (loopLengthBytes > 2 && ((long) loopStartBytes + loopLengthBytes) > lengthBytes) {
            throw new IllegalArgumentException("Sample loop exceeds declared sample length");
        }
        Objects.requireNonNull(pcmBytes, "pcmBytes");
        if (pcmBytes.length != lengthBytes) {
            throw new IllegalArgumentException("Sample byte array length differs from declared lengthBytes");
        }
        pcmBytes = pcmBytes.clone();
    }

    /** Returns {@code true} when this sample repeats continuously across {@code loopStartBytes .. loopEndBytes}. */
    public boolean hasLoop() {
        return loopLengthBytes > 2;
    }

    /** Returns the signed 8-bit PCM sample value {@code -128..127} at byte offset {@code index}. */
    public int sampleAt(int index) {
        return pcmBytes[index];
    }

    @Override
    public byte[] pcmBytes() {
        return pcmBytes.clone();
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ModSample that)) {
            return false;
        }
        return dataOffset == that.dataOffset
                && lengthBytes == that.lengthBytes
                && finetune == that.finetune
                && volume == that.volume
                && loopStartBytes == that.loopStartBytes
                && loopLengthBytes == that.loopLengthBytes
                && Arrays.equals(pcmBytes, that.pcmBytes);
    }

    @Override
    public int hashCode() {
        int result = Objects.hash(dataOffset, lengthBytes, finetune, volume, loopStartBytes, loopLengthBytes);
        return (31 * result) + Arrays.hashCode(pcmBytes);
    }
}
