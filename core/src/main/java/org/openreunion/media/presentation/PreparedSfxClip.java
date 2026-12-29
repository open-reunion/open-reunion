package org.openreunion.media.presentation;

import java.util.Objects;

/**
 * Immutable decoded unsigned 8-bit mono sound effect with hardware rate provenance, isolated from internal format
 * decoder packages.
 */
public final class PreparedSfxClip {
    private final double sampleRateHz;
    private final byte[] unsignedSamples;

    PreparedSfxClip(double sampleRateHz, byte[] unsignedSamples) {
        if (!(sampleRateHz > 0.0) || Double.isNaN(sampleRateHz) || Double.isInfinite(sampleRateHz)) {
            throw new IllegalArgumentException("sampleRateHz must be positive finite: " + sampleRateHz);
        }
        Objects.requireNonNull(unsignedSamples, "unsignedSamples");
        if (unsignedSamples.length == 0) {
            throw new IllegalArgumentException("unsignedSamples cannot be empty");
        }
        this.sampleRateHz = sampleRateHz;
        this.unsignedSamples = unsignedSamples.clone();
    }

    public int sampleCount() {
        return unsignedSamples.length;
    }

    /** Converts this clip to interleaved stereo signed 16-bit PCM frames at {@code targetSampleRateHz}. */
    public short[] resampleToStereo(int targetSampleRateHz) {
        return PcmResampler.resampleUnsignedMonoToStereo(unsignedSamples, sampleRateHz, targetSampleRateHz);
    }
}
