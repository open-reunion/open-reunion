package org.openreunion.media.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class MusicDspProcessorTest {

    static Stream<Integer> supportedSampleRates() {
        return Stream.of(22_050, 44_100, 48_000, 96_000);
    }

    @Test
    @DisplayName(
            "MusicDspProcessor bypasses PCM bit-identically when disabled and enforces constructor/input contracts")
    void bypassesBitIdenticallyWhenDisabledAndValidatesContracts() {
        var dsp = new MusicDspProcessor(44_100);
        assertThat(dsp.sampleRateHz()).isEqualTo(44_100);
        assertThat(dsp.profile()).isEqualTo(MusicDspProcessor.Profile.MOD);
        assertThat(dsp.isEnabled()).isFalse();
        assertThat(dsp.isBypassed()).isTrue();

        short[] original = new short[256 * 2];
        for (int i = 0; i < original.length; i++) {
            original[i] = (short) ((i * 7919) % 30_000 - 15_000);
        }
        short[] copy = original.clone();
        dsp.processStereo(copy, 256);
        assertThat(copy).isEqualTo(original);

        assertThatThrownBy(() -> new MusicDspProcessor(4_000)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MusicDspProcessor(384_000)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> dsp.setProfile(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> dsp.processStereo(null, 0)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> dsp.processStereo(copy, -1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> dsp.processStereo(copy, 257)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest(name = "{0} Hz")
    @MethodSource("supportedSampleRates")
    @DisplayName(
            "MusicDspProcessor attenuates harsh highs, decays bounded reverb tail, widens FM stereo, and clears spread on profile switch across sample rates")
    void filtersHighsAddsDampedReverbWidensFmAndClearsSpreadAcrossSampleRates(int sampleRateHz) {
        // High-frequency attenuation above cutoff across all supported sample rates.
        double testFreqHz = sampleRateHz < 40_000 ? 0.47 * sampleRateHz : 17_000.0;
        double bypassedRms = steadySineRms(sampleRateHz, testFreqHz, null);
        double fmRms = steadySineRms(sampleRateHz, testFreqHz, MusicDspProcessor.Profile.FM);
        double modRms = steadySineRms(sampleRateHz, testFreqHz, MusicDspProcessor.Profile.MOD);
        assertThat(fmRms).isLessThan(bypassedRms * 0.75);
        assertThat(modRms).isLessThan(bypassedRms * 0.75);
        if (sampleRateHz >= 44_100) {
            assertThat(modRms).isLessThan(fmRms * 0.90);
        }

        // FM opposing-polarity early stereo spread produces wider stereo side energy (L - R) on mono 1 kHz input than
        // MOD.
        double modSideRms = monoInputSideDifferenceRms(sampleRateHz, MusicDspProcessor.Profile.MOD);
        double fmSideRms = monoInputSideDifferenceRms(sampleRateHz, MusicDspProcessor.Profile.FM);
        assertThat(fmSideRms).isGreaterThan(modSideRms * 2.0);

        // Impulse response produces monotonically decaying reverb tail (not exploding) and clears on reset/profile
        // swap.
        var dsp = new MusicDspProcessor(sampleRateHz);
        dsp.setProfile(MusicDspProcessor.Profile.FM);
        dsp.setEnabled(true);
        dsp.resetDelayLines();

        int frames = sampleRateHz / 2; // 500 ms
        short[] impulseThenSilence = new short[frames * 2];
        for (int f = 0; f < 64; f++) {
            impulseThenSilence[f * 2] = 24_000;
            impulseThenSilence[(f * 2) + 1] = 24_000;
        }
        dsp.processStereo(impulseThenSilence, frames);
        int quarter = frames / 4;
        long midTailEnergy = stereoAbsEnergy(impulseThenSilence, quarter * 2, quarter * 3);
        long lateTailEnergy = stereoAbsEnergy(impulseThenSilence, quarter * 3, frames);
        assertThat(lateTailEnergy).isPositive();
        assertThat(midTailEnergy).isGreaterThan(lateTailEnergy);

        // Switching FM -> MOD clears earlySpreadDelay immediately rather than leaking stale FM sample back on MOD ->
        // FM.
        var profileSwapDsp = new MusicDspProcessor(sampleRateHz);
        profileSwapDsp.setProfile(MusicDspProcessor.Profile.FM);
        profileSwapDsp.setEnabled(true);
        profileSwapDsp.resetDelayLines();
        short[] fmPump = new short[128 * 2];
        for (int i = 0; i < fmPump.length; i++) {
            fmPump[i] = 20_000;
        }
        profileSwapDsp.processStereo(fmPump, 128);
        profileSwapDsp.resetDelayLines();
        profileSwapDsp.setProfile(MusicDspProcessor.Profile.MOD);
        short[] modSilence = new short[64 * 2];
        profileSwapDsp.processStereo(modSilence, 64);
        profileSwapDsp.setProfile(MusicDspProcessor.Profile.FM);
        short[] afterReturn = new short[64 * 2];
        profileSwapDsp.processStereo(afterReturn, 64);
        assertThat(afterReturn).containsOnly((short) 0);
    }

    @Test
    @DisplayName("MusicDspProcessor applies C1 soft-knee compression above 0.88 while preserving lower-level linearity")
    void compressesHotPeaksAboveSoftKneeThresholdWhilePreservingLowerPeaks() {
        // Sustained 10 Hz low-frequency square-wave drive pushes MOD wet output = 0.94 + reverb > 1.0 at full scale
        // (hard clampS16 would wrap/flat-top at 32767), whereas softLimit stays strictly compressed below linear
        // extrapolation and strictly below 32767.
        double quietInAmp = 10_000.0;
        double hotInAmp = 32_767.0;
        double quietPeak = measureSustainedLowFreqDrivePeak(quietInAmp);
        double hotPeak = measureSustainedLowFreqDrivePeak(hotInAmp);

        double expectedLinearScaling = (quietPeak * hotInAmp) / quietInAmp;
        assertThat(quietPeak / quietInAmp).isBetween(1.05, 1.30);
        assertThat(expectedLinearScaling).isGreaterThan(32_767.0);
        assertThat(hotPeak).isLessThan(expectedLinearScaling * 0.96).isBetween(30_000.0, 32_766.0);

        // Verify exact C1 knee continuity and curve directly: identity <= 0.88, compressed tanh above 0.88.
        for (double linearSample : new double[] {0.0, 0.5, -0.5, 0.88, -0.88}) {
            assertThat(MusicDspProcessor.softLimit(linearSample)).isEqualTo(linearSample);
        }
        for (double hotSample : new double[] {0.95, -0.95, 1.2, -1.5}) {
            double expected = Math.copySign(0.88 + (0.12 * Math.tanh((Math.abs(hotSample) - 0.88) / 0.12)), hotSample);
            double limited = MusicDspProcessor.softLimit(hotSample);
            assertThat(limited).isCloseTo(expected, within(1e-12));
            assertThat(Math.abs(limited)).isLessThan(1.0);
        }
    }

    @Test
    @DisplayName(
            "MusicDspProcessor crossfades smoothly across ~10 ms fade-in/fade-out ramps, handles mid-ramp re-toggle, and clears stale tail after bypass")
    void crossfadesSmoothlyAcrossFadeInFadeOutAndMidRampReToggle() {
        var dsp = new MusicDspProcessor(44_100);
        dsp.setProfile(MusicDspProcessor.Profile.FM);

        // 1. Fade-in ramp: start bypassed, enable live -> sample 0 nearly dry, mid-ramp blends up, settled full DSP by
        // frame 450.
        short[] steadyInput = new short[600 * 2];
        for (int f = 0; f < 600; f++) {
            short v = (short) Math.round(16_000.0 * Math.sin(2.0 * Math.PI * 1000.0 * f / 44_100.0));
            steadyInput[f * 2] = v;
            steadyInput[(f * 2) + 1] = v;
        }
        short[] fadeInOut = steadyInput.clone();
        dsp.setEnabled(true);
        assertThat(dsp.isBypassed()).isFalse();
        dsp.processStereo(fadeInOut, 600);

        int earlyDiff = Math.abs(fadeInOut[0] - steadyInput[0]);
        int midDiff = stereoFrameMaxDiff(fadeInOut, steadyInput, 220);
        int settledDiff = stereoFrameMaxDiff(fadeInOut, steadyInput, 500);
        assertThat(earlyDiff).isLessThan(200);
        assertThat(midDiff).isGreaterThan(earlyDiff);
        assertThat(settledDiff).isGreaterThan(midDiff);

        // 2. Fade-out ramp: disable live while reverb energised -> mid-ramp transitions smoothly to 0 diff after ~441
        // frames, then exact bypass.
        short[] burst = new short[4410 * 2];
        for (int f = 0; f < 4410; f++) {
            short v = (short) Math.round(18_000.0 * Math.sin(2.0 * Math.PI * 440.0 * f / 44_100.0));
            burst[f * 2] = v;
            burst[(f * 2) + 1] = v;
        }
        dsp.processStereo(burst, 4410);

        dsp.setEnabled(false);
        assertThat(dsp.isBypassed()).isFalse();
        short[] fadeChunk = new short[600 * 2];
        for (int f = 0; f < 600; f++) {
            short v = (short) Math.round(12_000.0 * Math.sin(2.0 * Math.PI * 220.0 * f / 44_100.0));
            fadeChunk[f * 2] = v;
            fadeChunk[(f * 2) + 1] = v;
        }
        short[] dryRef = fadeChunk.clone();
        dsp.processStereo(fadeChunk, 600);
        assertThat(stereoFrameMaxDiff(fadeChunk, dryRef, 100)).isPositive();
        assertThat(stereoFrameMaxDiff(fadeChunk, dryRef, 350)).isLessThan(stereoFrameMaxDiff(fadeChunk, dryRef, 100));
        assertThat(dsp.isBypassed()).isTrue();
        for (int f = 450; f < 600; f++) {
            assertThat(fadeChunk[f * 2]).isEqualTo(dryRef[f * 2]);
            assertThat(fadeChunk[(f * 2) + 1]).isEqualTo(dryRef[(f * 2) + 1]);
        }

        // 3. Re-enabling after full bypass starts from clean zeroed delay state.
        short[] bypassedBlock = dryRef.clone();
        dsp.processStereo(bypassedBlock, 600);
        assertThat(bypassedBlock).isEqualTo(dryRef);

        dsp.setEnabled(true);
        short[] silentReEnable = new short[256 * 2];
        dsp.processStereo(silentReEnable, 256);
        assertThat(silentReEnable).containsOnly((short) 0);

        // 4. Mid-ramp re-enable (enable -> pump -> disable 200 frames -> re-enable while wetMixRamp > 0) keeps active
        // reverb smoothly rather than zeroing buffers mid-ramp.
        dsp.setEnabled(true);
        dsp.resetDelayLines();
        dsp.processStereo(burst.clone(), 4410);
        dsp.setEnabled(false);
        dsp.processStereo(new short[200 * 2], 200);
        assertThat(dsp.isBypassed()).isFalse();
        dsp.setEnabled(true);
        short[] resumeSilence = new short[256 * 2];
        dsp.processStereo(resumeSilence, 256);
        assertThat(stereoAbsEnergy(resumeSilence, 0, 256)).isPositive();
    }

    private static double measureSustainedLowFreqDrivePeak(double amplitude) {
        var dsp = new MusicDspProcessor(44_100);
        dsp.setProfile(MusicDspProcessor.Profile.MOD);
        dsp.setEnabled(true);
        dsp.resetDelayLines();
        int frames = 8192;
        short[] stereo = new short[frames * 2];
        short drive = (short) Math.round(amplitude);
        for (int f = 0; f < frames; f++) {
            short s = ((f / 2048) & 1) == 0 ? drive : (short) -drive;
            stereo[f * 2] = s;
            stereo[(f * 2) + 1] = s;
        }
        dsp.processStereo(stereo, frames);
        int peak = 0;
        for (int f = 512; f < frames; f++) {
            peak = Math.max(peak, Math.abs((int) stereo[f * 2]));
            peak = Math.max(peak, Math.abs((int) stereo[(f * 2) + 1]));
        }
        return peak;
    }

    private static int stereoFrameMaxDiff(short[] a, short[] b, int frame) {
        int idx = frame * 2;
        return Math.max(Math.abs(a[idx] - b[idx]), Math.abs(a[idx + 1] - b[idx + 1]));
    }

    private static long stereoAbsEnergy(short[] pcm, int fromFrame, int toFrame) {
        long energy = 0;
        for (int f = fromFrame; f < toFrame; f++) {
            energy += Math.abs((long) pcm[f * 2]) + Math.abs((long) pcm[(f * 2) + 1]);
        }
        return energy;
    }

    private static double steadySineRms(int sampleRateHz, double freqHz, MusicDspProcessor.Profile profile) {
        var dsp = new MusicDspProcessor(sampleRateHz);
        if (profile != null) {
            dsp.setProfile(profile);
            dsp.setEnabled(true);
            dsp.resetDelayLines();
        }
        int frames = 4096;
        short[] stereo = new short[frames * 2];
        for (int f = 0; f < frames; f++) {
            short v = (short) Math.round(20_000.0 * Math.sin((2.0 * Math.PI * freqHz * f) / sampleRateHz));
            stereo[f * 2] = v;
            stereo[(f * 2) + 1] = v;
        }
        dsp.processStereo(stereo, frames);
        double sumSq = 0.0;
        int measured = 0;
        for (int f = 2048; f < frames; f++) {
            double l = stereo[f * 2];
            double r = stereo[(f * 2) + 1];
            sumSq += (l * l) + (r * r);
            measured += 2;
        }
        return Math.sqrt(sumSq / measured);
    }

    private static double monoInputSideDifferenceRms(int sampleRateHz, MusicDspProcessor.Profile profile) {
        var dsp = new MusicDspProcessor(sampleRateHz);
        dsp.setProfile(profile);
        dsp.setEnabled(true);
        dsp.resetDelayLines();
        int frames = 4096;
        short[] stereo = new short[frames * 2];
        for (int f = 0; f < frames; f++) {
            short v = (short) Math.round(16_000.0 * Math.sin((2.0 * Math.PI * 1000.0 * f) / sampleRateHz));
            stereo[f * 2] = v;
            stereo[(f * 2) + 1] = v;
        }
        dsp.processStereo(stereo, frames);
        double sumSq = 0.0;
        int count = 0;
        for (int f = 1024; f < frames; f++) {
            double side = stereo[f * 2] - stereo[(f * 2) + 1];
            sumSq += side * side;
            count++;
        }
        return Math.sqrt(sumSq / count);
    }
}
