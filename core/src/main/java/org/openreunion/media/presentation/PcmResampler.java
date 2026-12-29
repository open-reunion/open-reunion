package org.openreunion.media.presentation;

import java.util.Objects;

/**
 * Resamples unsigned 8-bit mono sound effect waveforms at Creative Voice sample rate {@code 1_000_000 / (256 - t)} Hz
 * into interleaved stereo signed 16-bit PCM frames at the desktop output rate.
 */
public final class PcmResampler {
    private PcmResampler() {}

    /** Converts raw unsigned 8-bit mono PCM samples into interleaved stereo signed 16-bit PCM frames. */
    public static short[] resampleUnsignedMonoToStereo(
            byte[] unsignedSamples, double sourceSampleRateHz, int targetSampleRateHz) {
        Objects.requireNonNull(unsignedSamples, "unsignedSamples");
        if (unsignedSamples.length == 0) {
            throw new IllegalArgumentException("unsignedSamples cannot be empty");
        }
        if (!(sourceSampleRateHz > 0.0) || Double.isNaN(sourceSampleRateHz) || Double.isInfinite(sourceSampleRateHz)) {
            throw new IllegalArgumentException("sourceSampleRateHz must be positive finite: " + sourceSampleRateHz);
        }
        if (targetSampleRateHz < 8_000 || targetSampleRateHz > 192_000) {
            throw new IllegalArgumentException("targetSampleRateHz out of supported range: " + targetSampleRateHz);
        }
        int srcCount = unsignedSamples.length;
        int dstFrames = computeTargetFrameCount(srcCount, sourceSampleRateHz, targetSampleRateHz);
        short[] stereo = new short[dstFrames * 2];
        double step = sourceSampleRateHz / targetSampleRateHz;
        for (int f = 0; f < dstFrames; f++) {
            double srcPos = f * step;
            int idx0 = Math.min(srcCount - 1, (int) Math.floor(srcPos));
            int idx1 = Math.min(srcCount - 1, idx0 + 1);
            double frac = srcPos - idx0;
            double s0 = ((unsignedSamples[idx0] & 0xFF) - 128) / 128.0;
            double s1 = ((unsignedSamples[idx1] & 0xFF) - 128) / 128.0;
            double val = s0 + (frac * (s1 - s0));
            short pcm = (short) Math.clamp(Math.round(val * 24_000.0), Short.MIN_VALUE, Short.MAX_VALUE);
            int out = f * 2;
            stereo[out] = pcm;
            stereo[out + 1] = pcm;
        }
        return stereo;
    }

    private static int computeTargetFrameCount(int srcCount, double srcRateHz, int targetSampleRateHz) {
        double dstFramesExact = ((double) srcCount * targetSampleRateHz) / srcRateHz;
        long dstFramesLong = Math.max(1L, Math.round(dstFramesExact));
        if (dstFramesLong > Integer.MAX_VALUE / 2) {
            throw new IllegalArgumentException("Resampled PCM exceeds maximum buffer size: " + dstFramesLong);
        }
        return (int) dstFramesLong;
    }
}
