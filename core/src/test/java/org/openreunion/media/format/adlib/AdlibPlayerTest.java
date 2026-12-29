package org.openreunion.media.format.adlib;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.testing.OriginalMediaAssumptions;

class AdlibPlayerTest {

    @Test
    @DisplayName(
            "AdlibTuneDecoder unobfuscates reversed +0x2F tune bytes, validates order bounds, and rejects malformed inputs")
    void decodesValidTunesAndRejectsMalformedInputs() throws AdlibFormatException {
        byte[] decoded = buildSyntheticTune(new int[] {0, AdlibTune.END_OF_ORDER_LIST}, 1, 49, 2, 1);
        byte[] obfuscated = obfuscate(decoded);

        AdlibTune tune = AdlibTuneDecoder.decode(obfuscated);
        assertThat(tune.byteCount()).isEqualTo(decoded.length);
        assertThat(tune.orderCount()).isEqualTo(1);
        assertThat(tune.orderAt(0)).isZero();
        assertThat(tune.orderAt(1)).isEqualTo(AdlibTune.END_OF_ORDER_LIST);
        assertThat(tune.byteAt(AdlibTune.PATTERN_DATA_OFFSET + (2 * 2))).isEqualTo(49);
        assertThat(tune.byteAt(decoded.length)).isZero();

        assertThatThrownBy(() -> AdlibTuneDecoder.decode(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> AdlibTuneDecoder.decode(new byte[AdlibTuneDecoder.MIN_TUNE_BYTES - 1]))
                .isInstanceOf(AdlibFormatException.class);
        assertThatThrownBy(() -> AdlibTuneDecoder.decode(new byte[AdlibTuneDecoder.MAX_TUNE_BYTES + 1]))
                .isInstanceOf(AdlibFormatException.class);

        byte[] emptyOrders = decoded.clone();
        emptyOrders[0] = (byte) AdlibTune.END_OF_ORDER_LIST;
        assertThatThrownBy(() -> AdlibTuneDecoder.decode(obfuscate(emptyOrders)))
                .isInstanceOf(AdlibFormatException.class);

        byte[] missingSentinel = decoded.clone();
        for (int i = 0; i < AdlibTune.ORDER_LIST_CAPACITY; i++) {
            missingSentinel[i] = 0;
        }
        assertThatThrownBy(() -> AdlibTuneDecoder.decode(obfuscate(missingSentinel)))
                .isInstanceOf(AdlibFormatException.class);

        byte[] outOfBoundsOrder = decoded.clone();
        outOfBoundsOrder[0] = 5;
        assertThatThrownBy(() -> AdlibTuneDecoder.decode(obfuscate(outOfBoundsOrder)))
                .isInstanceOf(AdlibFormatException.class);
    }

    @Test
    @DisplayName("Opl2Synthesizer write buffer delays key-off before key-on so percussive envelopes retrigger cleanly")
    void opl2SynthesiserRetriggersPercussiveEnvelopeAcrossImmediateKeyOffAndKeyOn() {
        var synth = new Opl2Synthesizer(44_100);
        // Silent before any registers are programmed
        assertThat(peakForOneSecond(synth)).isZero();

        // Program channel 0 percussive instrument to verify immediate key-off/key-on retrigger behaviour
        synth.writeRegBuffered(0x20, 0x01); // modulator mult 1
        synth.writeRegBuffered(0x23, 0x01); // carrier percussive (no sustain)
        synth.writeRegBuffered(0x40, 0x3F);
        synth.writeRegBuffered(0x43, 0x00);
        synth.writeRegBuffered(0x60, 0xFF);
        synth.writeRegBuffered(0x63, 0xF8); // fast attack + decay
        synth.writeRegBuffered(0x80, 0xFF);
        synth.writeRegBuffered(0x83, 0xFF);
        synth.writeRegBuffered(0xC0, 0x00);
        synth.writeRegBuffered(0xA0, 0x6B);
        synth.writeRegBuffered(0xB0, 0x31); // key on

        assertThat(peakForOneSecond(synth)).isGreaterThan(1_000);
        assertThat(peakForOneSecond(synth)).isLessThan(50);

        // Immediate key-off followed by key-on must retrigger via the 2-sample write buffer
        synth.writeRegBuffered(0xB0, 0x00);
        synth.writeRegBuffered(0xB0, 0x31);
        assertThat(peakForOneSecond(synth)).isGreaterThan(1_000);
    }

    @Test
    @DisplayName("AdlibMusicPlayer streams non-silent PCM, tracks order/loop progression, and silences cleanly on stop")
    void streamsLoopingAndStopBehaviourDeterministically() throws AdlibFormatException {
        byte[] decoded = buildSyntheticTune(new int[] {0, AdlibTune.END_OF_ORDER_LIST}, 1, 49, 2, 1);
        AdlibTune tune = AdlibTuneDecoder.decode(obfuscate(decoded));
        var player = new AdlibMusicPlayer(tune, 44_100);

        short[] chunk = new short[4096 * 2];
        int peak = 0;
        for (int i = 0; i < 12; i++) {
            assertThat(player.mixFrames(chunk, 4096)).isEqualTo(4096);
            for (short s : chunk) {
                peak = Math.max(peak, Math.abs(s));
            }
        }
        assertThat(peak).isGreaterThan(500);
        assertThat(player.isStopped()).isFalse();

        // Non-looping playback stops after finishing order 0 (with pattern break on row 0)
        player.reset();
        player.setLoopingEnabled(false);
        for (int i = 0; i < 12 && !player.isStopped(); i++) {
            player.mixFrames(chunk, 4096);
        }
        assertThat(player.isStopped()).isTrue();
        assertThat(player.loopCount()).isEqualTo(1);
        assertThat(player.mixFrames(chunk, 512)).isZero();
        for (int i = 0; i < 512 * 2; i++) {
            assertThat(chunk[i]).isZero();
        }
    }

    @Test
    @DisplayName(
            "AdlibMusicPlayer exercises 0x80 instrument switch, pitch slides, level effects, 0x7F/98+ notes, gain scaling, and non-looping final-row completion")
    void exercisesSequencerEffectsOutputGainAndFinalRowCompletion() throws AdlibFormatException {
        byte[] fxTune = buildEffectsAndFinalRowTune();
        AdlibTune decodedFx = AdlibTuneDecoder.decode(obfuscate(fxTune));
        var fxPlayer = new AdlibMusicPlayer(decodedFx, 44_100);
        fxPlayer.setLoopingEnabled(false);

        // Verify gain bounds & scaling (0.0 -> silence, 1.0 > 0.5, negative/NaN -> IAE)
        assertThatThrownBy(() -> fxPlayer.setOutputGain(-0.1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fxPlayer.setOutputGain(Double.NaN)).isInstanceOf(IllegalArgumentException.class);
        fxPlayer.setOutputGain(0.0);
        short[] zeroChunk = new short[2048 * 2];
        fxPlayer.mixFrames(zeroChunk, 2048);
        assertThat(maxAbs(zeroChunk)).isZero();

        fxPlayer.reset();
        fxPlayer.setOutputGain(0.5);
        short[] halfChunk = new short[4096 * 2];
        int halfPeak = 0;
        for (int i = 0; i < 4; i++) {
            fxPlayer.mixFrames(halfChunk, 4096);
            halfPeak = Math.max(halfPeak, maxAbs(halfChunk));
        }
        assertThat(halfPeak).isGreaterThan(200);

        fxPlayer.reset();
        fxPlayer.setOutputGain(1.0);
        short[] fullChunk = new short[4096 * 2];
        int fullPeak = 0;
        for (int i = 0; i < 4; i++) {
            fxPlayer.mixFrames(fullChunk, 4096);
            fullPeak = Math.max(fullPeak, maxAbs(fullChunk));
        }
        assertThat(fullPeak).isGreaterThan(halfPeak);

        // Drain to completion (row 3 break triggers after row 0..3 play cleanly).
        short[] tailChunk = new short[4096 * 2];
        for (int i = 0; i < 16 && !fxPlayer.isStopped(); i++) {
            fxPlayer.mixFrames(tailChunk, 4096);
        }
        assertThat(fxPlayer.isStopped()).isTrue();
        assertThat(fxPlayer.loopCount()).isEqualTo(1);

        // Specifically verify non-looping final / 0x01 break row plays all its speed ticks (regression check against
        // premature cutoff before updateChannels).
        byte[] finalNoteTune = new byte[AdlibTune.PATTERN_DATA_OFFSET + AdlibTune.PATTERN_BYTES];
        finalNoteTune[0] = 0;
        finalNoteTune[1] = (byte) AdlibTune.END_OF_ORDER_LIST;
        programInstrument(finalNoteTune, 0, false, 0, 0);
        int pat0 = AdlibTune.PATTERN_DATA_OFFSET;
        finalNoteTune[pat0 + 1] = (byte) 0xF3; // speed 4 on row 0 (no note)
        int row2 = pat0 + (2 * AdlibTune.CHANNEL_COUNT * 2);
        finalNoteTune[row2] = 49; // note on row 2 + immediate break 0x01
        finalNoteTune[row2 + 1] = 0x01;

        var finalPlayer = new AdlibMusicPlayer(AdlibTuneDecoder.decode(obfuscate(finalNoteTune)), 44_100);
        finalPlayer.setLoopingEnabled(false);
        short[] stepBuf = new short[4096 * 2];
        int finalRowPeak = 0;
        for (int i = 0; i < 8 && !finalPlayer.isStopped(); i++) {
            finalPlayer.mixFrames(stepBuf, 4096);
            finalRowPeak = Math.max(finalRowPeak, maxAbs(stepBuf));
        }
        assertThat(finalPlayer.isStopped()).isTrue();
        assertThat(finalPlayer.loopCount()).isEqualTo(1);
        assertThat(finalPlayer.speed()).isEqualTo(4);
        assertThat(finalRowPeak)
                .as("Final break row must synthesise non-zero PCM before stopping")
                .isGreaterThan(500);

        // Out-of-range note (>97) must silence safely without crashing or wrapping.
        byte[] highNoteTune = new byte[AdlibTune.PATTERN_DATA_OFFSET + AdlibTune.PATTERN_BYTES];
        highNoteTune[0] = 0;
        highNoteTune[1] = (byte) AdlibTune.END_OF_ORDER_LIST;
        programInstrument(highNoteTune, 0, false, 0, 0);
        highNoteTune[pat0] = 99;
        highNoteTune[pat0 + 1] = (byte) 0xF0;
        highNoteTune[pat0 + (AdlibTune.CHANNEL_COUNT * 2) + 1] = 0x01;
        var highNotePlayer = new AdlibMusicPlayer(AdlibTuneDecoder.decode(obfuscate(highNoteTune)), 44_100);
        short[] silentNoteBuf = new short[4096 * 2];
        highNotePlayer.mixFrames(silentNoteBuf, 4096);
        assertThat(maxAbs(silentNoteBuf)).isZero();
    }

    @Test
    @DisplayName("Opl2Synthesizer produces distinct non-zero output across waveforms 0..3 and additive mode")
    void opl2SynthesiserWaveformsAndAdditiveModeProduceDistinctOutput() {
        int[] waveformPeaks = new int[4];
        short[][] waveformSamples = new short[4][4096];
        for (int wf = 0; wf < 4; wf++) {
            var synth = new Opl2Synthesizer(44_100);
            synth.writeRegBuffered(0x01, 0x20); // enable OPL2 waveform select
            synth.writeRegBuffered(0x20, 0x21);
            synth.writeRegBuffered(0x23, 0x21);
            synth.writeRegBuffered(0x40, 0x18);
            synth.writeRegBuffered(0x43, 0x00);
            synth.writeRegBuffered(0x60, 0xF4);
            synth.writeRegBuffered(0x63, 0xF4);
            synth.writeRegBuffered(0x80, 0x27);
            synth.writeRegBuffered(0x83, 0x27);
            synth.writeRegBuffered(0xC0, 0x00); // FM mode
            synth.writeRegBuffered(0xE3, wf);
            synth.writeRegBuffered(0xA0, 0x6B);
            synth.writeRegBuffered(0xB0, 0x31);
            int peak = 0;
            for (int i = 0; i < 44_100; i++) {
                short s = synth.generateResampledSample();
                if (i < waveformSamples[wf].length) {
                    waveformSamples[wf][i] = s;
                }
                peak = Math.max(peak, Math.abs(s));
            }
            waveformPeaks[wf] = peak;
            assertThat(waveformPeaks[wf]).as("Waveform %d peak", wf).isGreaterThan(500);
        }
        assertThat(waveformSamples[0]).isNotEqualTo(waveformSamples[1]);
        assertThat(waveformSamples[1]).isNotEqualTo(waveformSamples[2]);
        assertThat(waveformSamples[2]).isNotEqualTo(waveformSamples[3]);

        var additiveSynth = new Opl2Synthesizer(44_100);
        additiveSynth.writeRegBuffered(0x01, 0x20);
        additiveSynth.writeRegBuffered(0x20, 0x21);
        additiveSynth.writeRegBuffered(0x23, 0x21);
        additiveSynth.writeRegBuffered(0x40, 0x04);
        additiveSynth.writeRegBuffered(0x43, 0x04);
        additiveSynth.writeRegBuffered(0x60, 0xF4);
        additiveSynth.writeRegBuffered(0x63, 0xF4);
        additiveSynth.writeRegBuffered(0x80, 0x27);
        additiveSynth.writeRegBuffered(0x83, 0x27);
        additiveSynth.writeRegBuffered(0xC0, 0x05); // additive connection + feedback 2
        additiveSynth.writeRegBuffered(0xA0, 0x6B);
        additiveSynth.writeRegBuffered(0xB0, 0x31);
        assertThat(peakForOneSecond(additiveSynth)).isGreaterThan(500);
    }

    @Test
    @DisplayName(
            "Opl2Synthesizer and AdlibMusicPlayer preserve bit-identical default linear interpolation, attenuate highs across sample rates, and fade smoothly")
    void supportsBitIdenticalLinearDefaultAndAntiAliasedCubicResampling() throws AdlibFormatException {
        byte[] decoded = buildSyntheticTune(new int[] {0, AdlibTune.END_OF_ORDER_LIST}, 1, 72, 2, 1);
        AdlibTune tune = AdlibTuneDecoder.decode(obfuscate(decoded));

        var rawSynth = new Opl2Synthesizer(44_100);
        var hqSynth = new Opl2Synthesizer(44_100);
        assertThat(rawSynth.isAntiAliasedResamplingEnabled()).isFalse();
        assertThat(hqSynth.isAntiAliasedResamplingEnabled()).isFalse();

        for (Opl2Synthesizer synth : List.of(rawSynth, hqSynth)) {
            configureHarshFeedbackPatch(synth);
        }

        short[] rawPcm = new short[2048];
        short[] controlPcm = new short[2048];
        for (int i = 0; i < 2048; i++) {
            rawPcm[i] = rawSynth.generateResampledSample();
            controlPcm[i] = hqSynth.generateResampledSample();
        }
        assertThat(controlPcm).isEqualTo(rawPcm);

        hqSynth.setAntiAliasedResamplingEnabled(true);
        hqSynth.reset(44_100);
        rawSynth.reset(44_100);
        for (Opl2Synthesizer synth : List.of(rawSynth, hqSynth)) {
            configureHarshFeedbackPatch(synth);
        }
        assertThat(hqSynth.isAntiAliasedResamplingEnabled()).isTrue();

        short[] linearBlock = new short[4096];
        short[] aaCubicBlock = new short[4096];
        int peakAa = 0;
        for (int i = 0; i < 4096; i++) {
            linearBlock[i] = rawSynth.generateResampledSample();
            aaCubicBlock[i] = hqSynth.generateResampledSample();
            peakAa = Math.max(peakAa, Math.abs((int) aaCubicBlock[i]));
        }
        assertThat(aaCubicBlock).isNotEqualTo(linearBlock);
        assertThat(peakAa).isGreaterThan(500);

        // Verify stopband attenuation directly with a pure ~20 kHz OPL2 carrier sine (>18.5 kHz cutoff at 44.1/48/96
        // kHz, and >0.42*fs at 22.05 kHz using block 6 ~10 kHz).
        for (int rateHz : List.of(22_050, 44_100, 48_000, 96_000)) {
            int block = rateHz < 40_000 ? 6 : 7;
            var toneRaw = new Opl2Synthesizer(rateHz);
            var toneHq = new Opl2Synthesizer(rateHz);
            toneHq.setAntiAliasedResamplingEnabled(true);
            toneHq.reset(rateHz);
            configurePureHighCarrierTone(toneRaw, block);
            configurePureHighCarrierTone(toneHq, block);
            int samples = Math.max(4096, rateHz / 4);
            short[] tLin = new short[samples];
            short[] tHq = new short[samples];
            for (int i = 0; i < samples; i++) {
                tLin[i] = toneRaw.generateResampledSample();
                tHq[i] = toneHq.generateResampledSample();
            }
            assertThat(rms(tHq, samples / 2, samples))
                    .as("Anti-aliased stopband attenuation at %d Hz", rateHz)
                    .isLessThan(rms(tLin, samples / 2, samples) * 0.80);

            var ratePlayer = new AdlibMusicPlayer(tune, rateHz);
            ratePlayer.setHighQualityResamplingEnabled(true);
            ratePlayer.reset();
            int playerFrames = Math.max(4096, rateHz / 4);
            short[] rateMix = new short[playerFrames * 2];
            ratePlayer.mixFrames(rateMix, playerFrames);
            assertThat(maxAbs(rateMix)).isGreaterThan(200);
        }

        // Verify AdlibMusicPlayer wraps HQ flag cleanly, fades back to bit-identical linear after live toggle-off, and
        // preserves determinism on reset.
        var rawPlayer = new AdlibMusicPlayer(tune, 44_100);
        var hqPlayer = new AdlibMusicPlayer(tune, 44_100);
        assertThat(rawPlayer.isHighQualityResamplingEnabled()).isFalse();
        hqPlayer.setHighQualityResamplingEnabled(true);
        assertThat(hqPlayer.isHighQualityResamplingEnabled()).isTrue();

        short[] playerRaw = new short[4096 * 2];
        short[] playerHq = new short[4096 * 2];
        rawPlayer.mixFrames(playerRaw, 4096);
        hqPlayer.mixFrames(playerHq, 4096);
        assertThat(playerHq).isNotEqualTo(playerRaw);

        hqPlayer.setHighQualityResamplingEnabled(false);
        assertThat(hqPlayer.isHighQualityResamplingEnabled()).isFalse();
        // Drain past the ~10 ms (441-sample) crossfade ramp, then confirm exact bit-identical linear return.
        rawPlayer.mixFrames(new short[600 * 2], 600);
        hqPlayer.mixFrames(new short[600 * 2], 600);
        short[] postFadeRaw = new short[1024 * 2];
        short[] postFadeHq = new short[1024 * 2];
        rawPlayer.mixFrames(postFadeRaw, 1024);
        hqPlayer.mixFrames(postFadeHq, 1024);
        assertThat(postFadeHq).isEqualTo(postFadeRaw);

        hqPlayer.reset();
        rawPlayer.reset();
        short[] playerReverted = new short[4096 * 2];
        short[] playerLinearAgain = new short[4096 * 2];
        hqPlayer.mixFrames(playerReverted, 4096);
        rawPlayer.mixFrames(playerLinearAgain, 4096);
        assertThat(playerReverted).isEqualTo(playerLinearAgain);
    }

    private static void configureHarshFeedbackPatch(Opl2Synthesizer synth) {
        synth.writeRegBuffered(0x20, 0x2F); // high harmonic multiplier 15x on modulator
        synth.writeRegBuffered(0x23, 0x24); // multiplier 4x on carrier
        synth.writeRegBuffered(0x40, 0x10);
        synth.writeRegBuffered(0x43, 0x00);
        synth.writeRegBuffered(0x60, 0xF4);
        synth.writeRegBuffered(0x63, 0xF4);
        synth.writeRegBuffered(0x80, 0x27);
        synth.writeRegBuffered(0x83, 0x27);
        synth.writeRegBuffered(0xC0, 0x0E); // max feedback FM -> rich high-frequency harmonics
        synth.writeRegBuffered(0xA0, 0xAE);
        synth.writeRegBuffered(0xB0, 0x3C); // octave 7 note -> harsh aliasing without LPF
    }

    private static void configurePureHighCarrierTone(Opl2Synthesizer synth, int block) {
        synth.writeRegBuffered(0x20, 0x20); // modulator silent
        synth.writeRegBuffered(0x23, 0x26); // carrier mult = 6 (~20.0 kHz at block 7, ~10.0 kHz at block 6)
        synth.writeRegBuffered(0x40, 0x3F); // max TL on modulator -> pure carrier sine
        synth.writeRegBuffered(0x43, 0x00);
        synth.writeRegBuffered(0x60, 0xF0);
        synth.writeRegBuffered(0x63, 0xF0);
        synth.writeRegBuffered(0x80, 0x0F);
        synth.writeRegBuffered(0x83, 0x0F);
        synth.writeRegBuffered(0xC0, 0x00);
        synth.writeRegBuffered(0xA0, 0x26); // fNum = 550 (0x226)
        synth.writeRegBuffered(0xB0, 0x22 | ((block & 0x07) << 2));
    }

    private static double rms(short[] monoPcm, int from, int to) {
        double sumSq = 0.0;
        int count = 0;
        for (int i = from; i < to; i++) {
            double v = monoPcm[i];
            sumSq += v * v;
            count++;
        }
        return Math.sqrt(sumSq / count);
    }

    private static int maxAbs(short[] buf) {
        int peak = 0;
        for (short s : buf) {
            int abs = s == Short.MIN_VALUE ? Short.MAX_VALUE : Math.abs(s);
            if (abs > peak) {
                peak = abs;
            }
        }
        return peak;
    }

    private static byte[] buildEffectsAndFinalRowTune() {
        byte[] data = new byte[AdlibTune.PATTERN_DATA_OFFSET + AdlibTune.PATTERN_BYTES];
        data[0] = 0;
        data[1] = (byte) AdlibTune.END_OF_ORDER_LIST;
        programInstrument(data, 0, false, 0x40, 0);
        programInstrument(data, 5, true, 0x80, 3);
        int pat0 = AdlibTune.PATTERN_DATA_OFFSET;
        int stride = AdlibTune.CHANNEL_COUNT * 2;
        // Row 0: speed 2, switch ch0 to additive instrument 5 (freqOffset=3, KSL=0x80), repeat 0x80 cache no-op on ch1
        data[pat0] = (byte) 0x80;
        data[pat0 + 1] = 0x05;
        data[pat0 + 2] = (byte) 0x80;
        data[pat0 + 3] = 0x01;
        // Row 1: note 49 + pitch slide up (0x14)
        data[pat0 + stride] = 49;
        data[pat0 + stride + 1] = 0x14;
        // Row 2: 0x7F key-off (no-op keeps note sounding) + additive level effect 0xC8 on ch0, 0xA4 on ch1
        data[pat0 + (2 * stride)] = 0x7F;
        data[pat0 + (2 * stride) + 1] = (byte) 0xC8;
        data[pat0 + (2 * stride) + 2] = 45;
        data[pat0 + (2 * stride) + 3] = (byte) 0xA4;
        // Row 3: slide down (0x24) and end pattern
        data[pat0 + (3 * stride)] = (byte) 0x80;
        data[pat0 + (3 * stride) + 1] = 0x05; // same-instrument cache hit
        int row4 = pat0 + (4 * stride);
        data[row4] = 0x00;
        data[row4 + 1] = 0x24;
        int row5 = pat0 + (5 * stride);
        data[row5 + 1] = 0x01;
        return data;
    }

    private static void programInstrument(byte[] data, int ins, boolean additive, int kslBits, int freqOffsetNibble) {
        int base = AdlibTune.INSTRUMENT_TABLE_OFFSET + (ins * AdlibTune.INSTRUMENT_STRIDE);
        data[base] = 0x21;
        data[base + 1] = 0x21;
        data[base + 2] = (byte) (kslBits | 0x04);
        data[base + 3] = (byte) (kslBits | 0x14);
        data[base + 4] = (byte) 0xF4;
        data[base + 5] = (byte) 0xF4;
        data[base + 6] = 0x27;
        data[base + 7] = 0x27;
        data[base + 8] = (byte) (additive ? 0x05 : 0x04);
        data[base + 9] = 0x01;
        data[base + 10] = 0x02;
        data[base + 11] = (byte) ((freqOffsetNibble & 0x0F) << 4);
    }

    @Test
    @DisplayName(
            "Opl2NotePitch derives all 96 playable OPL2 frequency words across 8 octaves, silences out-of-range notes, wraps low-byte slides, and remaps KSL bits")
    void derivesPitchWordsSlidesAndKslEncoding() {
        int[] expectedBaseFNumbers = {0x16B, 0x181, 0x198, 0x1B0, 0x1CA, 0x1E5, 0x202, 0x220, 0x241, 0x263, 0x287, 0x2AE
        };
        for (int semitone = 0; semitone < expectedBaseFNumbers.length; semitone++) {
            assertThat(Opl2NotePitch.semitoneFNumber(semitone))
                    .as("Derived F-number for semitone %d", semitone)
                    .isEqualTo(expectedBaseFNumbers[semitone]);
        }

        for (int octave = 0; octave < 8; octave++) {
            for (int semitone = 0; semitone < 12; semitone++) {
                int noteCode = 2 + (octave * 12) + semitone;
                int expectedWord = 0x2000 | (octave << 10) | expectedBaseFNumbers[semitone];
                assertThat(Opl2NotePitch.frequencyWordForNote(noteCode))
                        .as("Frequency word for note %d (octave %d, semitone %d)", noteCode, octave, semitone)
                        .isEqualTo(expectedWord);
            }
        }

        for (int silentNote : new int[] {-1, 0, 1, 98, 126, 129, 255}) {
            assertThat(Opl2NotePitch.frequencyWordForNote(silentNote))
                    .as("Out-of-range note %d must be silent", silentNote)
                    .isEqualTo(Opl2NotePitch.SILENT_WORD);
        }

        // Low-byte pitch slides must wrap within 0x00..0xFF without disturbing key-on or block bits.
        assertThat(Opl2NotePitch.slideLowByte(0x21FE, 5)).isEqualTo(0x2103);
        assertThat(Opl2NotePitch.slideLowByte(0x2102, -5)).isEqualTo(0x21FD);

        // Exhaustive check over 0..255: preserves 6-bit attenuation and swaps KSL codes 1 (0x40) and 3 (0xC0).
        for (int raw = 0; raw < 256; raw++) {
            int ksl = (raw >>> 6) & 0x03;
            int expectedKsl = switch (ksl) {
                case 1 -> 3;
                case 3 -> 1;
                default -> ksl;
            };
            int expected = (expectedKsl << 6) | (raw & 0x3F);
            assertThat(Opl2NotePitch.encodeScaledLevelRegister(raw))
                    .as("Scaled level encoding for raw byte 0x%02X", raw)
                    .isEqualTo(expected);
        }
    }

    @Test
    @DisplayName(
            "AdlibMusicPlayer applies 0xCx combined level to modulator only in additive mode and remaps KSL per connection mode")
    void distinguishesAdditiveAndFmAttenuationAndKslHandling() throws AdlibFormatException {
        byte[] fmCombined = buildSingleChannelEffectTune(false, 0x00, 0x00, (byte) 0xCF);
        byte[] fmCarrierOnly = buildSingleChannelEffectTune(false, 0x00, 0x00, (byte) 0xAF);
        // In FM mode, 0xCF must behave identically to 0xAF because the modulator level is untouched.
        assertThat(renderSamples(fmCombined, 44_100, 12_000)).isEqualTo(renderSamples(fmCarrierOnly, 44_100, 12_000));

        byte[] addCombined = buildSingleChannelEffectTune(true, 0x00, 0x00, (byte) 0xCF);
        byte[] addCarrierOnly = buildSingleChannelEffectTune(true, 0x00, 0x00, (byte) 0xAF);
        // In additive mode, 0xCF also attenuates the modulator, producing distinct PCM from 0xAF.
        assertThat(renderSamples(addCombined, 44_100, 12_000))
                .isNotEqualTo(renderSamples(addCarrierOnly, 44_100, 12_000));

        byte[] addModOnly = buildSingleChannelEffectTune(true, 0x00, 0x00, (byte) 0xBF);
        byte[] addNoEffect = buildSingleChannelEffectTune(true, 0x00, 0x00, (byte) 0x00);
        assertThat(renderSamples(addModOnly, 44_100, 12_000)).isNotEqualTo(renderSamples(addNoEffect, 44_100, 12_000));
        assertThat(renderSamples(addModOnly, 44_100, 12_000))
                .as("Additive 0xBF sets modulator level register directly")
                .isEqualTo(renderDirectChannel0(44_100, 12_000, true, 0x00, 0x00, 0x04, 0x3C, 0, 0, 49));
        assertThat(renderSamples(buildSingleChannelEffectTune(false, 0x00, 0x00, (byte) 0xBF), 44_100, 12_000))
                .as("FM 0xBF leaves raw modulator level unscaled")
                .isEqualTo(renderDirectChannel0(44_100, 12_000, false, 0x00, 0x00, 0x04, 0x3C, 0, 0, 49));

        // Verify KSL remapping directly via AdlibMusicPlayer vs Opl2Synthesizer PCM equivalence:
        // FM mode keeps modulator KSL raw (0x40 stays 0x40) while swapping carrier KSL 1 <-> 3 (0x40 <-> 0xC0);
        // additive mode swaps both carrier and modulator KSL 1 <-> 3.
        assertThat(renderSamples(buildSingleChannelKslTune(false, 0x40, 0x40), 44_100, 12_000))
                .as("FM mode swaps carrier KSL 1->3 and preserves modulator KSL 1")
                .isEqualTo(renderDirectChannel0(44_100, 12_000, false, 0xC0, 0x40, 0x04, 0x10, 0, 0, 0));
        assertThat(renderSamples(buildSingleChannelKslTune(false, 0x40, 0x40), 44_100, 12_000))
                .as("FM mode differs when modulator KSL is erroneously swapped")
                .isNotEqualTo(renderDirectChannel0(44_100, 12_000, false, 0xC0, 0xC0, 0x04, 0x10, 0, 0, 0));
        assertThat(renderSamples(buildSingleChannelKslTune(true, 0x40, 0x40), 44_100, 12_000))
                .as("Additive mode swaps both carrier and modulator KSL 1->3")
                .isEqualTo(renderDirectChannel0(44_100, 12_000, true, 0xC0, 0xC0, 0x04, 0x10, 0, 0, 0));
        assertThat(renderSamples(buildSingleChannelKslTune(true, 0xC0, 0xC0), 44_100, 12_000))
                .as("Additive mode swaps both carrier and modulator KSL 3->1")
                .isEqualTo(renderDirectChannel0(44_100, 12_000, true, 0x40, 0x40, 0x04, 0x10, 0, 0, 0));

        // Verify fineDetune (high nibble of instrument byte 11) and low-byte pitch slides apply cleanly.
        assertThat(renderSamples(buildSingleChannelDetuneTune(3), 44_100, 12_000))
                .as("Fine detune shifts channel F-number low byte")
                .isEqualTo(renderDirectChannel0(44_100, 12_000, false, 0x00, 0x00, 0x04, 0x10, 3, 0, 0))
                .isNotEqualTo(renderSamples(buildSingleChannelDetuneTune(0), 44_100, 12_000));
        assertThat(renderSamples(buildSingleChannelEffectTune(false, 0x00, 0x00, (byte) 0x14), 44_100, 12_000))
                .as("Pitch slide up (0x14) alters live frequency word")
                .isEqualTo(renderDirectChannel0(44_100, 12_000, false, 0x00, 0x00, 0x04, 0x10, 0, 5, 49))
                .isNotEqualTo(
                        renderSamples(buildSingleChannelEffectTune(false, 0x00, 0x00, (byte) 0x00), 44_100, 12_000));
    }

    private static short[] renderDirectChannel0(
            int sampleRateHz,
            int frameCount,
            boolean additive,
            int carrierKsl,
            int modulatorKsl,
            int carrierTl,
            int modulatorTl,
            int fineDetune,
            int lowByteSlideDelta,
            int noteOverride) {
        var synth = new Opl2Synthesizer(sampleRateHz);
        // Mirror AdlibMusicPlayer reset sequence: silence, global regs, load instruments 0..8, then row 0 note.
        synth.writeRegBuffered(0x01, 0x00);
        for (int ch = 0; ch < 9; ch++) {
            synth.writeRegBuffered(0xB0 + ch, 0x00);
        }
        for (int bank = 0; bank < 3; bank++) {
            for (int slot = 0; slot < 6; slot++) {
                synth.writeRegBuffered(0x80 + (bank * 8) + slot, 0xFF);
            }
        }
        synth.writeRegBuffered(0x01, 0x20);
        synth.writeRegBuffered(0x08, 0x40);
        synth.writeRegBuffered(0xBD, 0x00);
        int rawCarrierKsl = Opl2NotePitch.encodeScaledLevelRegister(carrierKsl);
        int rawModulatorKsl = additive ? Opl2NotePitch.encodeScaledLevelRegister(modulatorKsl) : modulatorKsl;
        int rawCarrierLevel = rawCarrierKsl | 0x04;
        int rawModulatorLevel = rawModulatorKsl | 0x10;
        for (int ch = 0; ch < 9; ch++) {
            int bankBase = ((ch / 3) * 8) + (ch % 3);
            int opA = bankBase + 3;
            int opB = bankBase;
            synth.writeRegBuffered(0xB0 + ch, 0x00);
            if (ch == 0) {
                synth.writeRegBuffered(0xC0 + ch, additive ? 0x05 : 0x04);
                synth.writeRegBuffered(0x20 + opA, 0x21);
                synth.writeRegBuffered(0x20 + opB, 0x21);
                synth.writeRegBuffered(0x60 + opA, 0xF4);
                synth.writeRegBuffered(0x60 + opB, 0xF4);
                synth.writeRegBuffered(0x80 + opA, 0x27);
                synth.writeRegBuffered(0x80 + opB, 0x27);
                synth.writeRegBuffered(0xE0 + opA, 0x00);
                synth.writeRegBuffered(0xE0 + opB, 0x00);
                synth.writeRegBuffered(0x40 + opA, rawCarrierLevel);
                synth.writeRegBuffered(0x40 + opB, rawModulatorLevel);
            } else {
                synth.writeRegBuffered(0xC0 + ch, 0x00);
                synth.writeRegBuffered(0x20 + opA, 0x00);
                synth.writeRegBuffered(0x20 + opB, 0x00);
                synth.writeRegBuffered(0x60 + opA, 0x00);
                synth.writeRegBuffered(0x60 + opB, 0x00);
                synth.writeRegBuffered(0x80 + opA, 0x00);
                synth.writeRegBuffered(0x80 + opB, 0x00);
                synth.writeRegBuffered(0xE0 + opA, 0x00);
                synth.writeRegBuffered(0xE0 + opB, 0x00);
                synth.writeRegBuffered(0x40 + opA, 0x00);
                synth.writeRegBuffered(0x40 + opB, 0x00);
            }
        }
        int note = noteOverride > 0 ? noteOverride : 73;
        int word = Opl2NotePitch.slideLowByte(Opl2NotePitch.frequencyWordForNote(note), lowByteSlideDelta);
        long period = AdlibMusicPlayer.BIOS_TICK_DIVISOR * sampleRateHz;
        long acc = 0L;
        int ticks = 1;
        boolean initialCommitDone = false;
        short[] out = new short[frameCount * 2];
        for (int f = 0; f < frameCount; f++) {
            acc += AdlibMusicPlayer.PIT_HZ;
            if (acc >= period) {
                acc -= period;
                ticks--;
                boolean commitInitial = false;
                if (ticks == 0) {
                    ticks = 2;
                    if (!initialCommitDone) {
                        initialCommitDone = true;
                        commitInitial = true;
                    }
                }
                if (commitInitial) {
                    synth.writeRegBuffered(0xB0, 0x00);
                    for (int ch = 8; ch >= 0; ch--) {
                        int bankBase = ((ch / 3) * 8) + (ch % 3);
                        int opA = bankBase + 3;
                        int opB = bankBase;
                        if (ch == 0) {
                            synth.writeRegBuffered(0xA0, (word + fineDetune) & 0xFF);
                            synth.writeRegBuffered(0xB0, (word >>> 8) & 0xFF);
                            synth.writeRegBuffered(0x40 + opA, carrierKsl | carrierTl);
                            synth.writeRegBuffered(0x40 + opB, modulatorKsl | modulatorTl);
                        } else {
                            synth.writeRegBuffered(0xA0 + ch, 0x00);
                            synth.writeRegBuffered(0xB0 + ch, 0x00);
                            synth.writeRegBuffered(0x40 + opA, 0x00);
                            synth.writeRegBuffered(0x40 + opB, 0x00);
                        }
                    }
                } else if (fineDetune != 0) {
                    synth.writeRegBuffered(0xA0, (word + fineDetune) & 0xFF);
                    synth.writeRegBuffered(0xB0, (word >>> 8) & 0xFF);
                }
            }
            short s = synth.generateResampledSample();
            s = (short)
                    Math.clamp(Math.round(s * AdlibMusicPlayer.DEFAULT_OUTPUT_GAIN), Short.MIN_VALUE, Short.MAX_VALUE);
            out[f * 2] = s;
            out[(f * 2) + 1] = s;
        }
        return out;
    }

    @Test
    @DisplayName(
            "AdlibScore masks 0x80 instrument index to 7 bits, separates 0x7F no-op from note 1 silence, and maps misc effects to speed")
    void decodesCellOpcodesAndExecutesLaterChannelsOnPatternBreak() throws AdlibFormatException {
        assertThat(AdlibScore.decodeCell(0x00, 0x00)).isEqualTo(AdlibScore.CellAction.NoOp.INSTANCE);
        assertThat(AdlibScore.decodeCell(0x80, 0x85)).isEqualTo(new AdlibScore.CellAction.SelectInstrument(5));
        assertThat(AdlibScore.decodeCell(0x80, 0x01)).isEqualTo(new AdlibScore.CellAction.SelectInstrument(1));
        assertThat(AdlibScore.decodeCell(0x00, 0xA3))
                .isEqualTo(new AdlibScore.CellAction.VoiceStep(
                        AdlibScore.NoteCommand.None.INSTANCE, new AdlibScore.EffectCommand.SetCarrierLevel(0x0C)));
        assertThat(AdlibScore.decodeCell(0x00, 0xB5))
                .isEqualTo(new AdlibScore.CellAction.VoiceStep(
                        AdlibScore.NoteCommand.None.INSTANCE, new AdlibScore.EffectCommand.SetModulatorLevel(0x14)));
        assertThat(AdlibScore.decodeCell(0x00, 0xC7))
                .isEqualTo(new AdlibScore.CellAction.VoiceStep(
                        AdlibScore.NoteCommand.None.INSTANCE, new AdlibScore.EffectCommand.SetCombinedLevel(0x1C)));
        assertThat(AdlibScore.decodeCell(0x7F, 0x00))
                .isEqualTo(new AdlibScore.CellAction.VoiceStep(
                        AdlibScore.NoteCommand.KeyOffNoOp.INSTANCE, AdlibScore.EffectCommand.None.INSTANCE));
        assertThat(AdlibScore.decodeCell(0x01, 0x00))
                .isEqualTo(new AdlibScore.CellAction.VoiceStep(
                        AdlibScore.NoteCommand.Silence.INSTANCE, AdlibScore.EffectCommand.None.INSTANCE));
        assertThat(AdlibScore.decodeCell(0x00, 0x01))
                .isEqualTo(new AdlibScore.CellAction.VoiceStep(
                        AdlibScore.NoteCommand.None.INSTANCE, AdlibScore.EffectCommand.PatternBreak.INSTANCE));
        assertThat(AdlibScore.decodeCell(0x00, 0x13))
                .isEqualTo(new AdlibScore.CellAction.VoiceStep(
                        AdlibScore.NoteCommand.None.INSTANCE, new AdlibScore.EffectCommand.PitchSlide(4)));
        assertThat(AdlibScore.decodeCell(0x00, 0x23))
                .isEqualTo(new AdlibScore.CellAction.VoiceStep(
                        AdlibScore.NoteCommand.None.INSTANCE, new AdlibScore.EffectCommand.PitchSlide(-4)));
        assertThat(AdlibScore.decodeCell(0x00, 0x02))
                .isEqualTo(new AdlibScore.CellAction.VoiceStep(
                        AdlibScore.NoteCommand.None.INSTANCE, new AdlibScore.EffectCommand.SetSpeed(3)));
        assertThat(AdlibScore.decodeCell(0x00, 0x35))
                .isEqualTo(new AdlibScore.CellAction.VoiceStep(
                        AdlibScore.NoteCommand.None.INSTANCE, new AdlibScore.EffectCommand.SetSpeed(6)));
        assertThat(AdlibScore.decodeCell(0x00, 0xD4))
                .isEqualTo(new AdlibScore.CellAction.VoiceStep(
                        AdlibScore.NoteCommand.None.INSTANCE, new AdlibScore.EffectCommand.SetSpeed(5)));

        // Channel 0 issues 0x01 pattern break on row 0, yet channel 1 must still trigger note 49 on the same row.
        byte[] breakWithLaterNote = new byte[AdlibTune.PATTERN_DATA_OFFSET + AdlibTune.PATTERN_BYTES];
        breakWithLaterNote[0] = 0;
        breakWithLaterNote[1] = (byte) AdlibTune.END_OF_ORDER_LIST;
        programInstrument(breakWithLaterNote, 0, false, 0x00, 0);
        programInstrument(breakWithLaterNote, 1, false, 0x00, 0);
        int pat0 = AdlibTune.PATTERN_DATA_OFFSET;
        breakWithLaterNote[pat0 + 1] = 0x01; // ch0 pattern break
        breakWithLaterNote[pat0 + 2] = 49; // ch1 note on same row
        var player = new AdlibMusicPlayer(AdlibTuneDecoder.decode(obfuscate(breakWithLaterNote)), 44_100);
        player.setLoopingEnabled(false);
        short[] chunk = new short[8192 * 2];
        int peak = 0;
        for (int i = 0; i < 4 && !player.isStopped(); i++) {
            player.mixFrames(chunk, 8192);
            peak = Math.max(peak, maxAbs(chunk));
        }
        assertThat(player.isStopped()).isTrue();
        assertThat(peak).isGreaterThan(500);

        // Note 1 and out-of-range note 99 must silence an already-sounding channel, whereas 0x7F leaves it sounding.
        byte[] note1Silence = buildTwoRowNoteTune(49, 1);
        byte[] note99Silence = buildTwoRowNoteTune(49, 99);
        byte[] keyOffNoOp = buildTwoRowNoteTune(49, 0x7F);
        short[] silencedTail = renderTail(note1Silence, 44_100, 12_000, 12_000);
        short[] outOfRangeTail = renderTail(note99Silence, 44_100, 12_000, 12_000);
        short[] sustainedTail = renderTail(keyOffNoOp, 44_100, 12_000, 12_000);
        assertThat(maxAbs(silencedTail)).isLessThan(maxAbs(sustainedTail));
        assertThat(outOfRangeTail).isEqualTo(silencedTail);
    }

    @Test
    @DisplayName(
            "AdlibMusicPlayer validates arguments, handles multi-order looping and mid-chunk stop, honours dynamic loop re-enable, and replays identically after reset")
    void validatesArgumentsAndHandlesLifecycleEdgeCases() throws AdlibFormatException {
        byte[] multiOrder = buildSyntheticTune(new int[] {0, 0, AdlibTune.END_OF_ORDER_LIST}, 1, 49, 0, 2);
        AdlibTune tune = AdlibTuneDecoder.decode(obfuscate(multiOrder));

        assertThatThrownBy(() -> new AdlibMusicPlayer(null, 44_100)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new AdlibMusicPlayer(tune, 7_999)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AdlibMusicPlayer(tune, 192_001)).isInstanceOf(IllegalArgumentException.class);

        var player = new AdlibMusicPlayer(tune, 44_100);
        assertThat(player.sampleRateHz()).isEqualTo(44_100);
        assertThat(player.isLoopingEnabled()).isTrue();
        assertThat(player.outputGain()).isEqualTo(AdlibMusicPlayer.DEFAULT_OUTPUT_GAIN);
        assertThat(player.orderIndex()).isZero();
        assertThat(player.rowIndex()).isZero();
        assertThat(player.speed()).isEqualTo(2);

        assertThatThrownBy(() -> player.mixFrames(null, 1)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> player.mixFrames(new short[4], -1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> player.mixFrames(new short[4], 3)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> player.setOutputGain(Double.POSITIVE_INFINITY))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(player.mixFrames(new short[0], 0)).isZero();

        // High gain must clamp cleanly within signed 16-bit bounds.
        player.setOutputGain(50.0);
        short[] clamped = new short[4096 * 2];
        player.mixFrames(clamped, 4096);
        assertThat(maxAbs(clamped)).isEqualTo(Short.MAX_VALUE);

        // Looping wrap-around advances loopCount without stopping.
        player.reset();
        player.setOutputGain(AdlibMusicPlayer.DEFAULT_OUTPUT_GAIN);
        short[] loopBuf = new short[4096 * 2];
        for (int i = 0; i < 16; i++) {
            player.mixFrames(loopBuf, 4096);
        }
        assertThat(player.loopCount()).isGreaterThanOrEqualTo(1);
        assertThat(player.isStopped()).isFalse();

        // Non-looping mid-chunk stop returns writtenFrames < frameCount and zero-fills the remainder.
        player.reset();
        player.setLoopingEnabled(false);
        short[] largeChunk = new short[40_000 * 2];
        int written = player.mixFrames(largeChunk, 40_000);
        assertThat(written).isGreaterThan(0).isLessThan(40_000);
        assertThat(player.isStopped()).isTrue();
        assertThat(player.loopCount()).isEqualTo(1);
        for (int i = written * 2; i < largeChunk.length; i++) {
            assertThat(largeChunk[i]).isZero();
        }

        // Active mid-playback stop() halts synthesis immediately, zero-fills caller buffer, and reset() recovers.
        player.reset();
        short[] activeBuf = new short[4096 * 2];
        assertThat(player.mixFrames(activeBuf, 4096)).isEqualTo(4096);
        assertThat(maxAbs(activeBuf)).isGreaterThan(200);
        player.stop();
        assertThat(player.isStopped()).isTrue();
        assertThat(player.mixFrames(activeBuf, 256)).isZero();
        for (int i = 0; i < 256 * 2; i++) {
            assertThat(activeBuf[i]).isZero();
        }
        // Idempotent stop().
        player.stop();
        assertThat(player.isStopped()).isTrue();
        player.reset();
        assertThat(player.isStopped()).isFalse();
        assertThat(player.mixFrames(activeBuf, 4096)).isEqualTo(4096);
        assertThat(maxAbs(activeBuf)).isGreaterThan(200);

        // Re-enabling looping while the final row is pending wraps to order 0 instead of stopping.
        player.reset();
        player.setLoopingEnabled(false);
        short[] stepBuf = new short[256 * 2];
        int safety = 0;
        while (player.orderIndex() < 2 && safety < 200) {
            player.mixFrames(stepBuf, 256);
            safety++;
        }
        assertThat(player.orderIndex()).isEqualTo(2);
        assertThat(player.isStopped()).isFalse();
        player.setLoopingEnabled(true);
        for (int i = 0; i < 40; i++) {
            player.mixFrames(stepBuf, 256);
        }
        assertThat(player.isStopped()).isFalse();
        assertThat(player.loopCount()).isGreaterThanOrEqualTo(1);

        // Reset restores bit-identical playback across all supported boundary sample rates.
        player.reset();
        short[] replayA = new short[4096 * 2];
        short[] replayB = new short[4096 * 2];
        player.mixFrames(replayA, 4096);
        player.reset();
        player.mixFrames(replayB, 4096);
        assertThat(replayB).isEqualTo(replayA);

        for (int rateHz : new int[] {8_000, 22_050, 44_100, 48_000, 96_000, 192_000}) {
            var ratePlayer = new AdlibMusicPlayer(tune, rateHz);
            short[] buf = new short[(rateHz / 4) * 2];
            int count = ratePlayer.mixFrames(buf, rateHz / 4);
            assertThat(count).isEqualTo(rateHz / 4);
            assertThat(maxAbs(buf)).as("Non-silent output at %d Hz", rateHz).isGreaterThan(200);
        }
    }

    private static short[] renderSamples(byte[] decodedTune, int sampleRateHz, int frameCount)
            throws AdlibFormatException {
        var player = new AdlibMusicPlayer(AdlibTuneDecoder.decode(obfuscate(decodedTune)), sampleRateHz);
        short[] out = new short[frameCount * 2];
        player.mixFrames(out, frameCount);
        return out;
    }

    private static short[] renderTail(byte[] decodedTune, int sampleRateHz, int skipFrames, int tailFrames)
            throws AdlibFormatException {
        var player = new AdlibMusicPlayer(AdlibTuneDecoder.decode(obfuscate(decodedTune)), sampleRateHz);
        player.mixFrames(new short[skipFrames * 2], skipFrames);
        short[] tail = new short[tailFrames * 2];
        player.mixFrames(tail, tailFrames);
        return tail;
    }

    private static byte[] buildSingleChannelEffectTune(
            boolean additive, int carrierKsl, int modulatorKsl, byte effect) {
        byte[] data = new byte[AdlibTune.PATTERN_DATA_OFFSET + AdlibTune.PATTERN_BYTES];
        data[0] = 0;
        data[1] = (byte) AdlibTune.END_OF_ORDER_LIST;
        programInstrumentWithKsl(data, 0, additive, carrierKsl, modulatorKsl, 0);
        int pat0 = AdlibTune.PATTERN_DATA_OFFSET;
        data[pat0] = 49;
        data[pat0 + 1] = effect;
        return data;
    }

    private static byte[] buildSingleChannelKslTune(boolean additive, int carrierKsl, int modulatorKsl) {
        byte[] data = new byte[AdlibTune.PATTERN_DATA_OFFSET + AdlibTune.PATTERN_BYTES];
        data[0] = 0;
        data[1] = (byte) AdlibTune.END_OF_ORDER_LIST;
        programInstrumentWithKsl(data, 0, additive, carrierKsl, modulatorKsl, 0);
        int pat0 = AdlibTune.PATTERN_DATA_OFFSET;
        data[pat0] = 73; // high octave so KSL difference is prominent
        return data;
    }

    private static byte[] buildSingleChannelDetuneTune(int fineDetuneNibble) {
        byte[] data = new byte[AdlibTune.PATTERN_DATA_OFFSET + AdlibTune.PATTERN_BYTES];
        data[0] = 0;
        data[1] = (byte) AdlibTune.END_OF_ORDER_LIST;
        programInstrumentWithKsl(data, 0, false, 0x00, 0x00, fineDetuneNibble);
        int pat0 = AdlibTune.PATTERN_DATA_OFFSET;
        data[pat0] = 73;
        return data;
    }

    private static byte[] buildTwoRowNoteTune(int firstNote, int secondNote) {
        byte[] data = new byte[AdlibTune.PATTERN_DATA_OFFSET + AdlibTune.PATTERN_BYTES];
        data[0] = 0;
        data[1] = (byte) AdlibTune.END_OF_ORDER_LIST;
        programInstrument(data, 0, false, 0x00, 0);
        int pat0 = AdlibTune.PATTERN_DATA_OFFSET;
        int stride = AdlibTune.CHANNEL_COUNT * 2;
        data[pat0] = (byte) firstNote;
        data[pat0 + 1] = (byte) 0xF1; // speed 2
        data[pat0 + stride] = (byte) secondNote;
        return data;
    }

    private static void programInstrumentWithKsl(
            byte[] data, int ins, boolean additive, int carrierKsl, int modulatorKsl, int freqOffsetNibble) {
        int base = AdlibTune.INSTRUMENT_TABLE_OFFSET + (ins * AdlibTune.INSTRUMENT_STRIDE);
        data[base] = 0x21;
        data[base + 1] = 0x21;
        data[base + 2] = (byte) (carrierKsl | 0x04);
        data[base + 3] = (byte) (modulatorKsl | 0x10);
        data[base + 4] = (byte) 0xF4;
        data[base + 5] = (byte) 0xF4;
        data[base + 6] = 0x27;
        data[base + 7] = 0x27;
        data[base + 8] = (byte) (additive ? 0x05 : 0x04);
        data[base + 9] = 0x00;
        data[base + 10] = 0x00;
        data[base + 11] = (byte) ((freqOffsetNibble & 0x0F) << 4);
    }

    @Test
    @DisplayName("All 12 original GRWAR FM tunes decode and synthesise audible PCM when local media is present")
    void decodesAndSynthesisesAllTwelveOriginalFmCues() throws IOException, AdlibFormatException {
        Path mediaDir = OriginalMediaAssumptions.assumeFirstMediaDir();

        AdlibTune main1 = AdlibTuneDecoder.decode(Files.readAllBytes(mediaDir.resolve("GRWAR/MAIN1.PIC")));
        assertThat(main1.orderAt(0)).isZero();
        assertThat(main1.orderAt(1)).isEqualTo(1);
        assertThat(main1.orderAt(2)).isEqualTo(2);
        assertThat(main1.orderAt(11)).isEqualTo(11);

        List<String> cues = List.of(
                "ATV1", "ATV2", "ATV3", "ATV4", "ATV5", "CHOISE", "EARTH", "FAILURE", "MAIN1", "MAIN2", "SPACE",
                "TALK");
        short[] secBuf = new short[44_100 * 2];
        for (String cue : cues) {
            AdlibTune tune = AdlibTuneDecoder.decode(Files.readAllBytes(mediaDir.resolve("GRWAR/" + cue + ".PIC")));
            var player = new AdlibMusicPlayer(tune, 44_100);
            int peak = 0;
            double sumSq = 0.0;
            int seconds = 6;
            for (int s = 0; s < seconds; s++) {
                player.mixFrames(secBuf, 44_100);
                for (short v : secBuf) {
                    peak = Math.max(peak, Math.abs(v));
                    sumSq += (double) v * v;
                }
            }
            double rms = Math.sqrt(sumSq / (seconds * 44_100.0 * 2.0));
            assertThat(peak).as("Peak for GRWAR/%s.PIC", cue).isGreaterThan(1_000);
            assertThat(rms).as("RMS for GRWAR/%s.PIC", cue).isGreaterThan(100.0);
        }
    }

    private static int peakForOneSecond(Opl2Synthesizer synth) {
        int peak = 0;
        for (int i = 0; i < 44_100; i++) {
            peak = Math.max(peak, Math.abs(synth.generateResampledSample()));
        }
        return peak;
    }

    private static byte[] obfuscate(byte[] decoded) {
        int n = decoded.length;
        byte[] out = new byte[n];
        for (int i = 0; i < n; i++) {
            out[n - 1 - i] = (byte) ((decoded[i] - 0x2F) & 0xFF);
        }
        return out;
    }

    private static byte[] buildSyntheticTune(int[] orders, int patternCount, int note, int ch, int speed) {
        byte[] data = new byte[AdlibTune.PATTERN_DATA_OFFSET + (patternCount * AdlibTune.PATTERN_BYTES)];
        for (int i = 0; i < orders.length; i++) {
            data[i] = (byte) orders[i];
        }
        // Instrument 0: sustained audible organ/synth patch
        int insBase = AdlibTune.INSTRUMENT_TABLE_OFFSET;
        data[insBase] = 0x21; // opA (carrier): sustain on, mult 1
        data[insBase + 1] = 0x21; // opB (modulator): sustain on, mult 1
        data[insBase + 2] = 0x04; // opA TL
        data[insBase + 3] = 0x18; // opB TL
        data[insBase + 4] = (byte) 0xF4; // opA AR/DR
        data[insBase + 5] = (byte) 0xF4; // opB AR/DR
        data[insBase + 6] = 0x27; // opA SL/RR
        data[insBase + 7] = 0x27; // opB SL/RR
        data[insBase + 8] = 0x04; // C0: feedback 2, FM

        // Copy instrument 0 into slot ch as well
        System.arraycopy(
                data, insBase, data, insBase + (ch * AdlibTune.INSTRUMENT_STRIDE), AdlibTune.INSTRUMENT_STRIDE);

        int pat0 = AdlibTune.PATTERN_DATA_OFFSET;
        // Row 0: set speed on channel 0, note on channel ch
        data[pat0 + 1] = (byte) (0xF0 | ((speed - 1) & 0x0F));
        data[pat0 + (ch * 2)] = (byte) note;
        // Row 1: pattern break on channel 0
        int row1 = pat0 + (AdlibTune.CHANNEL_COUNT * 2);
        data[row1 + 1] = 0x01;
        return data;
    }
}
