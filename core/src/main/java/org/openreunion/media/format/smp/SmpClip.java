package org.openreunion.media.format.smp;

import java.util.Arrays;
import java.util.Objects;

/**
 * Immutable decoded unsigned 8-bit mono PCM clip from a single-block headerless {@code SMP} resource.
 *
 * <p>Retains the raw frequency divisor {@code t} so exact playback rate {@code 1_000_000 / (256 - t)} Hz can be derived
 * without lossy rounding during container decoding.
 */
public record SmpClip(int frequencyDivisor, byte[] unsignedSamples) {
    public SmpClip {
        if (frequencyDivisor < 0 || frequencyDivisor > 255) {
            throw new IllegalArgumentException("frequencyDivisor must be in 0..255: " + frequencyDivisor);
        }
        Objects.requireNonNull(unsignedSamples, "unsignedSamples");
        if (unsignedSamples.length == 0) {
            throw new IllegalArgumentException("SMP clip must contain at least one sample");
        }
        unsignedSamples = unsignedSamples.clone();
    }

    /** Returns the exact Creative Voice hardware sampling rate {@code 1_000_000 / (256 - frequencyDivisor)} Hz. */
    public double sampleRateHz() {
        return 1_000_000.0 / (256 - frequencyDivisor);
    }

    /** Returns the number of mono PCM sample bytes in this clip. */
    public int sampleCount() {
        return unsignedSamples.length;
    }

    /** Returns the unsigned 8-bit PCM byte {@code 0..255} at sample index {@code index}. */
    public int sampleAtUnsigned(int index) {
        return unsignedSamples[index] & 0xFF;
    }

    @Override
    public byte[] unsignedSamples() {
        return unsignedSamples.clone();
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof SmpClip that)) {
            return false;
        }
        return frequencyDivisor == that.frequencyDivisor && Arrays.equals(unsignedSamples, that.unsignedSamples);
    }

    @Override
    public int hashCode() {
        return (31 * frequencyDivisor) + Arrays.hashCode(unsignedSamples);
    }
}
