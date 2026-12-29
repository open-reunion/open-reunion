package org.openreunion.media.presentation;

import java.util.Arrays;
import java.util.Objects;

/**
 * Stateful real-time stereo DSP enhancer for rendered music stems, keeping sound effects completely bypassed and dry.
 *
 * <p>Applies a 2nd-order Butterworth analogue warmth low-pass filter, sample-rate-scaled stereo room ambience (plus
 * subtle opposing-polarity early stereo decorrelation for mono FM tracks), and a C1 soft-knee peak limiter with a ~10
 * ms click-free crossfade ramp for live A/B toggling. Zero per-frame heap allocations; callers must synchronise
 * externally.
 */
public final class MusicDspProcessor {
    /** Source-specific tonal and stereo-space calibration profile. */
    public enum Profile {
        MOD(11_500.0, 0.94, 0.14, 0.0),
        FM(13_000.0, 0.92, 0.18, 0.10);

        private final double cutoffHz;
        private final double dryGain;
        private final double reverbWetGain;
        private final double stereoSpreadGain;

        Profile(double cutoffHz, double dryGain, double reverbWetGain, double stereoSpreadGain) {
            this.cutoffHz = cutoffHz;
            this.dryGain = dryGain;
            this.reverbWetGain = reverbWetGain;
            this.stereoSpreadGain = stereoSpreadGain;
        }
    }

    private static final int REFERENCE_SAMPLE_RATE_HZ = 44_100;
    private static final int[] COMB_LENGTHS_AT_44K = {1116, 1188, 1277, 1356};
    private static final int[] ALLPASS_LENGTHS_AT_44K = {556, 441};
    private static final int STEREO_SPREAD_AT_44K = 23;
    private static final float COMB_INPUT_GAIN = 0.06f;
    private static final float COMB_FEEDBACK = 0.72f;
    private static final float COMB_DAMP_1 = 0.35f;
    private static final float COMB_DAMP_2 = 1.0f - COMB_DAMP_1;
    private static final float ALLPASS_FEEDBACK = 0.50f;
    private static final float DENORMAL_FLOOR = 1e-20f;
    private static final double LIMITER_THRESHOLD = 0.88;
    private static final double LIMITER_HEADROOM = 1.0 - LIMITER_THRESHOLD;
    private static final double NORM_SCALE = 1.0 / 32768.0;

    private final int sampleRateHz;
    private final double rampStep;

    private final CombBank leftCombs;
    private final CombBank rightCombs;
    private final AllpassBank leftAllpass;
    private final AllpassBank rightAllpass;
    private final float[] earlySpreadDelay;
    private int earlySpreadIndex;

    private Profile profile = Profile.MOD;
    private boolean enabled;
    private double wetMixRamp;

    private double lpfB0;
    private double lpfB1;
    private double lpfB2;
    private double lpfA1;
    private double lpfA2;
    private double lpfLeftZ1;
    private double lpfLeftZ2;
    private double lpfRightZ1;
    private double lpfRightZ2;

    /** Creates a music DSP processor calibrated for {@code sampleRateHz} with processing initially bypassed. */
    public MusicDspProcessor(int sampleRateHz) {
        if (sampleRateHz < 8_000 || sampleRateHz > 192_000) {
            throw new IllegalArgumentException("sampleRateHz out of supported range: " + sampleRateHz);
        }
        this.sampleRateHz = sampleRateHz;
        this.rampStep = 1.0 / Math.max(1, sampleRateHz / 100);
        int stereoSpread = Math.max(
                1, (int) Math.round((STEREO_SPREAD_AT_44K * (double) sampleRateHz) / REFERENCE_SAMPLE_RATE_HZ));
        this.leftCombs = new CombBank(sampleRateHz, 0);
        this.rightCombs = new CombBank(sampleRateHz, stereoSpread);
        this.leftAllpass = new AllpassBank(sampleRateHz, 0);
        this.rightAllpass = new AllpassBank(sampleRateHz, stereoSpread);
        int earlySamples = Math.max(1, (int) Math.round(0.0006 * sampleRateHz));
        this.earlySpreadDelay = new float[earlySamples];
        updateFilterCoefficients();
    }

    public int sampleRateHz() {
        return sampleRateHz;
    }

    public Profile profile() {
        return profile;
    }

    /** Switches tonal/reverb calibration between {@link Profile#MOD} and {@link Profile#FM}. */
    public void setProfile(Profile profile) {
        Objects.requireNonNull(profile, "profile");
        if (this.profile != profile) {
            this.profile = profile;
            Arrays.fill(earlySpreadDelay, 0.0f);
            earlySpreadIndex = 0;
            updateFilterCoefficients();
        }
    }

    public boolean isEnabled() {
        return enabled;
    }

    /** Enables or disables music DSP with a ~10 ms linear crossfade ramp so live toggling never clicks. */
    public void setEnabled(boolean enabled) {
        if (enabled && !this.enabled && wetMixRamp <= 0.0) {
            clearFilterAndDelayState();
        }
        this.enabled = enabled;
    }

    /** Returns {@code true} only when disabled and the fade-out ramp has fully reached dry pass-through. */
    public boolean isBypassed() {
        return !enabled && wetMixRamp <= 0.0;
    }

    /** Clears all filter and reverb delay buffers and snaps the crossfade ramp to the active enabled state. */
    public void resetDelayLines() {
        clearFilterAndDelayState();
        wetMixRamp = enabled ? 1.0 : 0.0;
    }

    private void clearFilterAndDelayState() {
        lpfLeftZ1 = 0.0;
        lpfLeftZ2 = 0.0;
        lpfRightZ1 = 0.0;
        lpfRightZ2 = 0.0;
        leftCombs.clear();
        rightCombs.clear();
        leftAllpass.clear();
        rightAllpass.clear();
        Arrays.fill(earlySpreadDelay, 0.0f);
        earlySpreadIndex = 0;
    }

    /**
     * Processes {@code frameCount} interleaved stereo signed 16-bit PCM frames in-place, leaving audio bit-identical
     * when {@link #isBypassed()} is {@code true}.
     */
    public void processStereo(short[] interleavedStereo, int frameCount) {
        Objects.requireNonNull(interleavedStereo, "interleavedStereo");
        if (frameCount < 0 || frameCount > interleavedStereo.length / 2) {
            throw new IllegalArgumentException(
                    "interleavedStereo length insufficient for " + frameCount + " stereo frames");
        }
        if (isBypassed() || frameCount == 0) {
            return;
        }

        double dryGain = profile.dryGain;
        double wetGain = profile.reverbWetGain;
        double spreadGain = profile.stereoSpreadGain;
        int earlyLen = earlySpreadDelay.length;

        for (int f = 0; f < frameCount; f++) {
            int idx = f * 2;
            double dryL = interleavedStereo[idx] * NORM_SCALE;
            double dryR = interleavedStereo[idx + 1] * NORM_SCALE;

            if (enabled && wetMixRamp < 1.0) {
                wetMixRamp = Math.min(1.0, wetMixRamp + rampStep);
            } else if (!enabled && wetMixRamp > 0.0) {
                wetMixRamp = Math.max(0.0, wetMixRamp - rampStep);
            }

            // 2nd-order Butterworth analogue warmth low-pass filter (Direct Form II Transposed)
            double warmL = (lpfB0 * dryL) + lpfLeftZ1;
            lpfLeftZ1 = (lpfB1 * dryL) - (lpfA1 * warmL) + lpfLeftZ2;
            lpfLeftZ2 = (lpfB2 * dryL) - (lpfA2 * warmL);

            double warmR = (lpfB0 * dryR) + lpfRightZ1;
            lpfRightZ1 = (lpfB1 * dryR) - (lpfA1 * warmR) + lpfRightZ2;
            lpfRightZ2 = (lpfB2 * dryR) - (lpfA2 * warmR);

            // Stereo Schroeder/Freeverb room ambience
            float reverbInL = (float) warmL * COMB_INPUT_GAIN;
            float reverbInR = (float) warmR * COMB_INPUT_GAIN;
            double tailL = leftAllpass.process(leftCombs.process(reverbInL));
            double tailR = rightAllpass.process(rightCombs.process(reverbInR));

            double wetL = (warmL * dryGain) + (tailL * wetGain);
            double wetR = (warmR * dryGain) + (tailR * wetGain);

            // Opposing-polarity early micro-reflection widens dry mono FM while cancelling on L+R mono sum
            if (spreadGain > 0.0) {
                float delayedMid = earlySpreadDelay[earlySpreadIndex];
                earlySpreadDelay[earlySpreadIndex] = (float) (0.5 * (warmL + warmR));
                earlySpreadIndex++;
                if (earlySpreadIndex >= earlyLen) {
                    earlySpreadIndex = 0;
                }
                wetL += delayedMid * spreadGain;
                wetR -= delayedMid * spreadGain;
            }

            double limitedL = softLimit(wetL);
            double limitedR = softLimit(wetR);
            double outL = dryL + (wetMixRamp * (limitedL - dryL));
            double outR = dryR + (wetMixRamp * (limitedR - dryR));

            interleavedStereo[idx] = clampS16(outL * 32_768.0);
            interleavedStereo[idx + 1] = clampS16(outR * 32_768.0);
        }
    }

    private void updateFilterCoefficients() {
        double cutoff = Math.min(profile.cutoffHz, 0.45 * sampleRateHz);
        double omega = (2.0 * Math.PI * cutoff) / sampleRateHz;
        double sinW = Math.sin(omega);
        double cosW = Math.cos(omega);
        double alpha = sinW / Math.sqrt(2.0);
        double a0 = 1.0 + alpha;
        lpfB0 = ((1.0 - cosW) * 0.5) / a0;
        lpfB1 = (1.0 - cosW) / a0;
        lpfB2 = lpfB0;
        lpfA1 = (-2.0 * cosW) / a0;
        lpfA2 = (1.0 - alpha) / a0;
    }

    static double softLimit(double sample) {
        double abs = Math.abs(sample);
        if (abs <= LIMITER_THRESHOLD) {
            return sample;
        }
        double compressed =
                LIMITER_THRESHOLD + (LIMITER_HEADROOM * Math.tanh((abs - LIMITER_THRESHOLD) / LIMITER_HEADROOM));
        return sample >= 0.0 ? compressed : -compressed;
    }

    private static short clampS16(double sample) {
        return (short) Math.clamp(Math.round(sample), Short.MIN_VALUE, Short.MAX_VALUE);
    }

    private static final class CombBank {
        private final float[][] buffers;
        private final int[] indices;
        private final float[] filterStore;

        CombBank(int sampleRateHz, int stereoOffsetSamples) {
            int count = COMB_LENGTHS_AT_44K.length;
            this.buffers = new float[count][];
            this.indices = new int[count];
            this.filterStore = new float[count];
            for (int i = 0; i < count; i++) {
                int len = Math.max(
                        1,
                        (int) Math.round((COMB_LENGTHS_AT_44K[i] * (double) sampleRateHz) / REFERENCE_SAMPLE_RATE_HZ)
                                + stereoOffsetSamples);
                buffers[i] = new float[len];
            }
        }

        void clear() {
            for (int i = 0; i < buffers.length; i++) {
                Arrays.fill(buffers[i], 0.0f);
                indices[i] = 0;
                filterStore[i] = 0.0f;
            }
        }

        float process(float input) {
            float sum = 0.0f;
            for (int i = 0; i < buffers.length; i++) {
                float[] buf = buffers[i];
                int idx = indices[i];
                float output = buf[idx];
                sum += output;
                float store = (output * COMB_DAMP_2) + (filterStore[i] * COMB_DAMP_1);
                if (Math.abs(store) < DENORMAL_FLOOR) {
                    store = 0.0f;
                }
                filterStore[i] = store;
                buf[idx] = input + (store * COMB_FEEDBACK);
                idx++;
                if (idx >= buf.length) {
                    idx = 0;
                }
                indices[i] = idx;
            }
            return sum;
        }
    }

    private static final class AllpassBank {
        private final float[][] buffers;
        private final int[] indices;

        AllpassBank(int sampleRateHz, int stereoOffsetSamples) {
            int count = ALLPASS_LENGTHS_AT_44K.length;
            this.buffers = new float[count][];
            this.indices = new int[count];
            for (int i = 0; i < count; i++) {
                int len = Math.max(
                        1,
                        (int) Math.round((ALLPASS_LENGTHS_AT_44K[i] * (double) sampleRateHz) / REFERENCE_SAMPLE_RATE_HZ)
                                + stereoOffsetSamples);
                buffers[i] = new float[len];
            }
        }

        void clear() {
            for (int i = 0; i < buffers.length; i++) {
                Arrays.fill(buffers[i], 0.0f);
                indices[i] = 0;
            }
        }

        float process(float input) {
            float signal = input;
            for (int i = 0; i < buffers.length; i++) {
                float[] buf = buffers[i];
                int idx = indices[i];
                float bufOut = buf[idx];
                float next = signal + (bufOut * ALLPASS_FEEDBACK);
                if (Math.abs(next) < DENORMAL_FLOOR) {
                    next = 0.0f;
                }
                buf[idx] = next;
                signal = bufOut - (next * ALLPASS_FEEDBACK);
                idx++;
                if (idx >= buf.length) {
                    idx = 0;
                }
                indices[i] = idx;
            }
            return signal;
        }
    }
}
