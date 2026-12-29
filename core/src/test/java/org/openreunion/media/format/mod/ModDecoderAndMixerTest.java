package org.openreunion.media.format.mod;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.testing.OriginalMediaTestPaths;

class ModDecoderAndMixerTest {

    @Test
    @DisplayName(
            "ModDecoder enforces M.K. framing, inactive order maxima, loop bounds, and rejects truncated samples or invalid signatures")
    void decodesAndRejectsStrictProTrackerModules() throws ModFormatException {
        byte[] valid = buildSyntheticMod(2, new int[] {0, 1, 0, 2}, 64, true);
        ModModule mod = ModDecoder.decode(valid);
        assertThat(mod.songPositions()).isEqualTo(2);
        assertThat(mod.patternCount()).isEqualTo(3); // 1 + max(all 128 order bytes = 2)
        assertThat(mod.sample(1).lengthBytes()).isEqualTo(64);
        assertThat(mod.sample(1).hasLoop()).isTrue();
        assertThat(mod.cell(0, 0, 0).sampleNumber()).isEqualTo(1);
        assertThat(mod.cell(0, 0, 0).period()).isEqualTo(428);

        assertThatThrownBy(() -> ModDecoder.decode(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ModDecoder.decode(new byte[1083])).isInstanceOf(ModFormatException.class);
        assertThatThrownBy(() -> ModDecoder.decode(new byte[ModDecoder.MAX_ENCODED_BYTES + 1]))
                .isInstanceOf(ModFormatException.class);

        byte[] tooManyPos = valid.clone();
        tooManyPos[950] = (byte) 129;
        byte[] sampleOver31 = buildModWithSingleCell(1, 0, new int[] {0}, 64, 0, false, 0, 0, 0, 0);
        // Sample 32: b0 = 0x20, b2 = 0x00 -> sample number = 32
        sampleOver31[1084] = 0x21;
        sampleOver31[1085] = (byte) 0xAC;
        sampleOver31[1086] = 0x00;
        byte[] badLoopBounds = valid.clone();
        badLoopBounds[20 + 26] = 0;
        badLoopBounds[20 + 27] = 10; // loopStartWords = 10 -> 20 bytes
        badLoopBounds[20 + 28] = 0;
        badLoopBounds[20 + 29] = 30; // loopLenWords = 30 -> 60 bytes -> 80 > 64

        byte[] truncatedSample = Arrays.copyOf(valid, valid.length - 10);
        byte[] singleByteDeficit = Arrays.copyOf(valid, valid.length - 1);
        byte[] truncatedPattern = Arrays.copyOf(valid, 1084 + 512);
        byte[] trailer = Arrays.copyOf(valid, valid.length + 1);
        byte[] badMagic = valid.clone();
        badMagic[1080] = 'X';
        byte[] zeroSongLen = valid.clone();
        zeroSongLen[950] = 0;
        byte[] orderOver63 = valid.clone();
        orderOver63[955] = 64;
        byte[] badFinetune = valid.clone();
        badFinetune[20 + 24] = 16;
        byte[] badVolume = valid.clone();
        badVolume[20 + 25] = 65;

        for (byte[] bad : List.of(
                tooManyPos,
                sampleOver31,
                badLoopBounds,
                truncatedSample,
                singleByteDeficit,
                truncatedPattern,
                trailer,
                badMagic,
                zeroSongLen,
                orderOver63,
                badFinetune,
                badVolume)) {
            assertThatThrownBy(() -> ModDecoder.decode(bad)).isInstanceOf(ModFormatException.class);
        }

        // Valid empty sample with loopLength <= 2 (no-loop sentinel) and > 32,767 byte sample (> 0x4000 words)
        byte[] largeAndEmptyLoop = buildSyntheticMod(1, new int[] {0}, 32_800, false);
        // Set empty sample 2 loopStart=10, loopLength=1 (2 bytes, no loop)
        largeAndEmptyLoop[50 + 26] = 0;
        largeAndEmptyLoop[50 + 27] = 10;
        largeAndEmptyLoop[50 + 29] = 1;
        ModModule largeMod = ModDecoder.decode(largeAndEmptyLoop);
        assertThat(largeMod.sample(1).lengthBytes()).isEqualTo(32_800);
        assertThat(largeMod.sample(2).hasLoop()).isFalse();
        assertThatThrownBy(() -> largeMod.orderAt(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> largeMod.orderAt(128)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName(
            "ProTrackerMixer handles arpeggio finetune, Bxx/E6x/EDx/9xx/3xx/4xy/1xx/2xx/Axy/Exy/Fxx without pitch or loop regressions")
    void mixesEffectsAndBackwardLoopsAccurately() throws ModFormatException {
        // 1. Regression: Arpeggio 0xy with finetune 8 on C-2 (428 -> finetuned 453) must step +4 semitones to
        //    FINETUNE_TABLE[8][16] (359), never 381 from double-finetuning B-1.
        byte[] arpModBytes = buildModWithSingleCell(1, 0, new int[] {0}, 128, 8, true, 428, 1, 0x0, 0x44);
        // Repeat at default speed 6 (ticks 1,2,4,5 all +4 semitones)
        ModModule arpMod = ModDecoder.decode(arpModBytes);
        var checkArp = new ProTrackerMixer(arpMod, 44_100);
        short[] tick0 = new short[900 * 2];
        checkArp.mixFrames(tick0, 900); // pass tick 0 -> now inside ticks 1..2 (+4 semitones)
        short[] arpWindow = new short[1700 * 2];
        checkArp.mixFrames(arpWindow, 1700);
        int crossings = countPositiveCrossings(arpWindow);
        // At 44.1 kHz, period 359 (freq ~617.5 Hz over 16-byte square) gives ~23-24 positive edges across 1700 frames,
        // whereas 381 gives ~22 and un-arpeggiated 453 gives ~19.
        assertThat(crossings).isBetween(23, 25);

        // Compare against un-arpeggiated note to guarantee pitch changed.
        var noArp = new ProTrackerMixer(
                ModDecoder.decode(buildModWithSingleCell(1, 0, new int[] {0}, 128, 8, true, 428, 1, 0x0, 0x00)),
                44_100);
        noArp.mixFrames(tick0, 900);
        short[] flatWindow = new short[1700 * 2];
        noArp.mixFrames(flatWindow, 1700);
        assertThat(countPositiveCrossings(flatWindow)).isBetween(18, 20);

        // 2. Regression: Backward B00 loop increments loopCount and terminates cleanly when setLoopingEnabled(false);
        //    out-of-range B05 also triggers song end rather than endlessly replaying the last pattern.
        byte[] b00ModBytes = buildSyntheticMod(2, new int[] {0, 1}, 64, true);
        // At pattern 1, row 0, ch 0: B00 D00 (backward jump to order 0, row 0)
        int pat1 = 1084 + 1024;
        b00ModBytes[pat1 + 2] = 0x0B;
        b00ModBytes[pat1 + 3] = 0x00;
        b00ModBytes[pat1 + 4 + 2] = 0x0D;
        b00ModBytes[pat1 + 4 + 3] = 0x00;
        var b00Mixer = new ProTrackerMixer(ModDecoder.decode(b00ModBytes), 44_100);
        b00Mixer.setLoopingEnabled(false);
        short[] stepBuf = new short[2048 * 2];
        for (int i = 0; i < 40 && !b00Mixer.isStopped(); i++) {
            b00Mixer.mixFrames(stepBuf, 2048);
        }
        assertThat(b00Mixer.isStopped()).isTrue();
        assertThat(b00Mixer.loopCount()).isEqualTo(1);

        byte[] outOfRangeB = buildModWithSingleCell(1, 0, new int[] {0}, 64, 0, true, 428, 1, 0xB, 0x05);
        var b05Mixer = new ProTrackerMixer(ModDecoder.decode(outOfRangeB), 44_100);
        b05Mixer.setLoopingEnabled(false);
        for (int i = 0; i < 120 && !b05Mixer.isStopped(); i++) {
            b05Mixer.mixFrames(stepBuf, 2048);
        }
        assertThat(b05Mixer.isStopped()).isTrue();
        assertThat(b05Mixer.loopCount()).isEqualTo(1);

        // 3. EDx Note Delay: when delay >= speed (ED8 at default speed 6), ch volume/waveform remain unaffected.
        byte[] ed8Mod = buildModWithSingleCell(1, 0, new int[] {0}, 128, 0, true, 428, 1, 0xE, 0xD8);
        var ed8Mixer = new ProTrackerMixer(ModDecoder.decode(ed8Mod), 44_100);
        short[] edBuf = new short[1024 * 2];
        ed8Mixer.mixFrames(edBuf, 1024);
        // Row 0 never fires the delayed note because speed=6 <= 8, so PCM on row 0 stays pure silence!
        for (short s : edBuf) {
            assertThat(s).isZero();
        }

        // 4. Exercise E6x pattern loop, E8x panning, E9x retrig, EAx/EBx/ECx, E1x/E2x, EEx pattern delay, F90 BPM,
        //    1xx/2xx/3xx/4xy/5xy/6xy/9xx (looped wrap)/Axy/D10 BCD break, non-zero restartByte, and F00 stop.
        byte[] fxMod = buildSyntheticMod(2, new int[] {0, 1}, 256, true);
        fxMod[951] = 1; // non-default restartByte = 1
        // Pattern 0 row 0: ch0 note + E8F (hard right pan), ch1 idle 110 (period==0 guard!), ch2 F90 (BPM 144),
        // ch3 idle 210 (period==0 guard!)
        setCell(fxMod, 0, 0, 0, 1, 428, 0xE, 0x8F);
        setCell(fxMod, 0, 0, 1, 0, 0, 0x1, 0x10);
        setCell(fxMod, 0, 0, 2, 0, 0, 0xF, 0x90);
        setCell(fxMod, 0, 0, 3, 0, 0, 0x2, 0x10);
        // row 1: ch0 note 903 (768 bytes > 256 -> wraps cleanly on looped sample!), ch1 note + E12, ch2 E22, ch3 E60
        setCell(fxMod, 0, 1, 0, 1, 428, 0x9, 0x03);
        setCell(fxMod, 0, 1, 1, 1, 381, 0xE, 0x12);
        setCell(fxMod, 0, 1, 2, 1, 381, 0xE, 0x22);
        setCell(fxMod, 0, 1, 3, 0, 0, 0xE, 0x60);
        // row 2: ch0 310 (tone porta), ch1 423 (vibrato), ch2 511 (porta+vol), ch3 E61 (loop once!)
        setCell(fxMod, 0, 2, 0, 0, 320, 0x3, 0x10);
        setCell(fxMod, 0, 2, 1, 0, 0, 0x4, 0x23);
        setCell(fxMod, 0, 2, 2, 0, 320, 0x5, 0x10);
        setCell(fxMod, 0, 2, 3, 0, 0, 0xE, 0x61);
        // row 3: ch0 601 (vib+vol), ch1 E92, ch2 EA4/EB4/EC2, ch3 D10 (break to row 10!)
        setCell(fxMod, 0, 3, 0, 0, 0, 0x6, 0x01);
        setCell(fxMod, 0, 3, 1, 0, 0, 0xE, 0x92);
        setCell(fxMod, 0, 3, 2, 0, 0, 0xE, 0xA4);
        setCell(fxMod, 0, 3, 3, 0, 0, 0xD, 0x10);
        // Pattern 1 row 10: ch0 EE1 (pattern delay), row 11: ch0 A0F + F00 stop
        setCell(fxMod, 1, 10, 0, 1, 428, 0xE, 0xE1);
        setCell(fxMod, 1, 11, 0, 0, 0, 0xA, 0x0F);
        setCell(fxMod, 1, 11, 1, 0, 0, 0xF, 0x00);

        var fxMixer = new ProTrackerMixer(ModDecoder.decode(fxMod), 44_100);
        short[] fxBuf = new short[2048 * 2];
        int loops = 0;
        while (!fxMixer.isStopped() && loops < 100) {
            fxMixer.mixFrames(fxBuf, 2048);
            loops++;
        }
        assertThat(fxMixer.isStopped()).isTrue();
        assertThat(fxMixer.bpm()).isEqualTo(144);
    }

    private static byte[] buildModWithSingleCell(
            int songPositions,
            int pattern,
            int[] orders,
            int sampleBytesLen,
            int finetune,
            boolean looped,
            int period,
            int sampleNum,
            int effectCmd,
            int effectParam) {
        byte[] out = buildSyntheticMod(songPositions, orders, sampleBytesLen, looped);
        out[20 + 24] = (byte) finetune;
        setCell(out, pattern, 0, 0, sampleNum, period, effectCmd, effectParam);
        return out;
    }

    private static void setCell(
            byte[] mod, int pattern, int row, int ch, int sampleNum, int period, int cmd, int param) {
        int off = 1084 + (pattern * 1024) + (row * 16) + (ch * 4);
        mod[off] = (byte) ((sampleNum & 0xF0) | ((period >>> 8) & 0x0F));
        mod[off + 1] = (byte) (period & 0xFF);
        mod[off + 2] = (byte) (((sampleNum & 0x0F) << 4) | (cmd & 0x0F));
        mod[off + 3] = (byte) (param & 0xFF);
    }

    @Test
    @DisplayName(
            "ModDecoder admits all 13 ANIM/*.SPD modules and strictly rejects INTRO2.MOD deficit and SAVE/SETUP.SPD collision")
    void decodesAnimSpdCorpusAndRejectsIntro2AndSetupSpd() throws IOException, ModFormatException {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        Path animDir = floppyDir.resolve("ANIM");
        Assumptions.assumeTrue(Files.isDirectory(animDir), "Original ANIM directory unavailable");

        List<Path> spdFiles;
        try (var stream = Files.list(animDir)) {
            spdFiles = stream.filter(
                            p -> p.getFileName().toString().toUpperCase().endsWith(".SPD"))
                    .sorted()
                    .toList();
        }
        assertThat(spdFiles).hasSize(13);
        for (Path p : spdFiles) {
            ModModule mod = ModDecoder.decode(Files.readAllBytes(p));
            assertThat(mod.songPositions()).isBetween(1, 128);
            assertThat(mod.patternCount()).isBetween(1, 64);
        }

        byte[] intro2 = Files.readAllBytes(floppyDir.resolve("INTRO/INTRO2.MOD"));
        assertThatThrownBy(() -> ModDecoder.decode(intro2))
                .isInstanceOf(ModFormatException.class)
                .hasMessageContaining("differs from EOF");

        byte[] setupSpd = Files.readAllBytes(floppyDir.resolve("SAVE/SETUP.SPD"));
        assertThatThrownBy(() -> ModDecoder.decode(setupSpd)).isInstanceOf(ModFormatException.class);
    }

    @Test
    @DisplayName(
            "ProTrackerMixer streams deterministic non-silent PCM, honours speed/break/loop transitions, and stops cleanly")
    void streamsBoundedLoopingAndStopDeterministicPcm() throws ModFormatException, IOException {
        byte[] synthetic = buildSyntheticMod(1, new int[] {0}, 128, true);
        ModModule module = ModDecoder.decode(synthetic);

        var mixerA = new ProTrackerMixer(module, 44_100);
        var mixerB = new ProTrackerMixer(module, 44_100);
        short[] chunkA = new short[1024 * 2];
        short[] chunkB = new short[1024 * 2];

        assertThat(mixerA.mixFrames(chunkA, 1024)).isEqualTo(1024);
        assertThat(mixerB.mixFrames(chunkB, 1024)).isEqualTo(1024);
        assertThat(chunkA).isEqualTo(chunkB);

        boolean hasAudio = false;
        for (short s : chunkA) {
            if (s != 0) {
                hasAudio = true;
                break;
            }
        }
        assertThat(hasAudio).isTrue();

        // Synthetic module has D00 Pattern Break at row 1 -> quickly hits loop end and advances loopCount cleanly.
        for (int i = 0; i < 40 && mixerA.loopCount() < 2; i++) {
            assertThat(mixerA.mixFrames(chunkA, 1024)).isEqualTo(1024);
        }
        assertThat(mixerA.loopCount()).isGreaterThanOrEqualTo(2);

        mixerA.stop();
        assertThat(mixerA.isStopped()).isTrue();
        assertThat(mixerA.mixFrames(chunkA, 512)).isZero();
        for (int i = 0; i < 1024; i++) {
            assertThat(chunkA[i]).isZero();
        }

        mixerA.reset();
        assertThat(mixerA.isStopped()).isFalse();
        assertThat(mixerA.loopCount()).isZero();

        // Also test finite non-looping song termination cleanly stops at song end.
        mixerA.setLoopingEnabled(false);
        int chunks = 0;
        while (!mixerA.isStopped() && chunks < 100) {
            mixerA.mixFrames(chunkA, 1024);
            chunks++;
        }
        assertThat(mixerA.isStopped()).isTrue();
        assertThat(mixerA.loopCount()).isEqualTo(1);

        // Verify live ANIM/MAIN1.SPD mixes smoothly when media directory is available.
        Path main1 = OriginalMediaTestPaths.existingFloppyDir()
                .map(dir -> dir.resolve("ANIM/MAIN1.SPD"))
                .filter(Files::isRegularFile)
                .orElse(null);
        if (main1 != null) {
            var realMixer = new ProTrackerMixer(ModDecoder.decode(Files.readAllBytes(main1)), 44_100);
            short[] liveBuf = new short[2048 * 2];
            assertThat(realMixer.mixFrames(liveBuf, 2048)).isEqualTo(2048);
            long energy = 0;
            for (short s : liveBuf) {
                energy += Math.abs(s);
            }
            assertThat(energy).isPositive();
        }
    }

    @Test
    @DisplayName(
            "ProTrackerMixer supports per-sample mute/unmute mid-stream, concurrent unmuted channels, and EDx delayed notes")
    void supportsPerSampleMuteAndUnmuteWithoutCorruptingTiming() throws ModFormatException {
        // Synthetic 1-pattern module: sample 1 on ch 0 (kept active), sample 6 on ch 1, 64-byte looped waveforms.
        byte[] twoSample = buildSyntheticMod(1, new int[] {0}, 64, true);
        int s1Words = 32;
        int s6Hdr = 20 + (5 * 30);
        twoSample[s6Hdr + 22] = 0;
        twoSample[s6Hdr + 23] = (byte) s1Words;
        twoSample[s6Hdr + 25] = 64;
        twoSample[s6Hdr + 29] = (byte) s1Words;
        byte[] extended = Arrays.copyOf(twoSample, twoSample.length + 64);
        int s6Offset = twoSample.length;
        for (int i = 0; i < 64; i++) {
            extended[s6Offset + i] = (byte) ((i % 8) < 4 ? 60 : -60);
        }

        // 1. Sample 6 alone on ch 1 becomes exact zero when muted, and unmutes + resets cleanly.
        byte[] soloSix = extended.clone();
        setCell(soloSix, 0, 0, 0, 0, 0, 0, 0);
        setCell(soloSix, 0, 0, 1, 6, 428, 0, 0);
        var mutedOnly = new ProTrackerMixer(ModDecoder.decode(soloSix), 44_100);
        mutedOnly.setSampleMuted(6, true);
        assertThat(mutedOnly.isSampleMuted(6)).isTrue();
        assertThat(mutedOnly.isSampleMuted(1)).isFalse();
        assertThatThrownBy(() -> mutedOnly.setSampleMuted(0, true)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> mutedOnly.setSampleMuted(32, false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> mutedOnly.isSampleMuted(0)).isInstanceOf(IllegalArgumentException.class);

        short[] bufMuted = new short[1024 * 2];
        mutedOnly.mixFrames(bufMuted, 1024);
        assertThat(bufMuted).containsOnly((short) 0);

        // Unmuting mid-stream WITHOUT reset immediately restores sample 6 PCM while preserving timing.
        mutedOnly.setSampleMuted(6, false);
        short[] bufMidUnmuted = new short[512 * 2];
        mutedOnly.mixFrames(bufMidUnmuted, 512);
        assertThat(hasNonZeroSample(bufMidUnmuted)).isTrue();

        // Muting mid-stream WITHOUT reset immediately silences sample 6 again.
        mutedOnly.setSampleMuted(6, true);
        short[] bufMidMuted = new short[512 * 2];
        mutedOnly.mixFrames(bufMidMuted, 512);
        assertThat(bufMidMuted).containsOnly((short) 0);

        // 2. Concurrent channel preservation: sample 1 on ch 0 + muted sample 6 on ch 1 equals sample 1 alone.
        byte[] soloOne = extended.clone();
        setCell(soloOne, 0, 0, 1, 0, 0, 0, 0);
        byte[] dualChannels = extended.clone();
        setCell(dualChannels, 0, 0, 1, 6, 428, 0, 0);
        var refOne = new ProTrackerMixer(ModDecoder.decode(soloOne), 44_100);
        var dualMuted = new ProTrackerMixer(ModDecoder.decode(dualChannels), 44_100);
        dualMuted.setSampleMuted(6, true);
        short[] refPcm = new short[1024 * 2];
        short[] dualMutedPcm = new short[1024 * 2];
        refOne.mixFrames(refPcm, 1024);
        dualMuted.mixFrames(dualMutedPcm, 1024);
        assertThat(hasNonZeroSample(refPcm)).isTrue();
        assertThat(dualMutedPcm).isEqualTo(refPcm);

        // 3. Delayed note ED2 (tick 2 at speed 6) with sample 6 respects mute/unmute cleanly.
        byte[] ed2Mod = extended.clone();
        setCell(ed2Mod, 0, 0, 0, 0, 0, 0, 0);
        setCell(ed2Mod, 0, 0, 1, 6, 428, 0xE, 0xD2);
        ModModule parsedEd2 = ModDecoder.decode(ed2Mod);
        var edMuted = new ProTrackerMixer(parsedEd2, 44_100);
        edMuted.setSampleMuted(6, true);
        short[] edMutedPcm = new short[2400 * 2];
        edMuted.mixFrames(edMutedPcm, 2400);
        assertThat(edMutedPcm).containsOnly((short) 0);

        var edUnmuted = new ProTrackerMixer(parsedEd2, 44_100);
        short[] edUnmutedPcm = new short[2400 * 2];
        edUnmuted.mixFrames(edUnmutedPcm, 2400);
        assertThat(hasNonZeroSample(edUnmutedPcm)).isTrue();
    }

    @Test
    @DisplayName("ANIM/CHOISE.SPD holds sample 6 hero voice when muted and reproduces exact unmuted PCM after reset")
    void choiseSpdRespectsSampleSixMuteAndUnmuteRestart() throws ModFormatException, IOException {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        Path choisePath = floppyDir.resolve("ANIM/CHOISE.SPD");
        Assumptions.assumeTrue(Files.isRegularFile(choisePath), "Original ANIM/CHOISE.SPD unavailable");
        ModModule choise = ModDecoder.decode(Files.readAllBytes(choisePath));
        var heldMixer = new ProTrackerMixer(choise, 44_100);
        heldMixer.setSampleMuted(6, true);
        var voiceMixer = new ProTrackerMixer(choise, 44_100);

        // Rows 0..2 take 17 ticks (~15k frames at 44.1 kHz); rows 0..2 use only samples 2 & 3 -> identical PCM.
        short[] heldIntro = new short[14_000 * 2];
        short[] voiceIntro = new short[14_000 * 2];
        heldMixer.mixFrames(heldIntro, 14_000);
        voiceMixer.mixFrames(voiceIntro, 14_000);
        assertThat(heldIntro).isEqualTo(voiceIntro);

        // Next window crosses row 3 where sample 6 ("choose your hero") triggers -> held differs from voice.
        short[] heldRow3 = new short[10_000 * 2];
        short[] voiceRow3 = new short[10_000 * 2];
        heldMixer.mixFrames(heldRow3, 10_000);
        voiceMixer.mixFrames(voiceRow3, 10_000);
        assertThat(heldRow3).isNotEqualTo(voiceRow3);

        // Re-enabling sample 6 + reset reproduces exact unmuted CHOISE.SPD sequence from the start.
        heldMixer.setSampleMuted(6, false);
        heldMixer.reset();
        var freshVoice = new ProTrackerMixer(choise, 44_100);
        short[] replayed = new short[24_000 * 2];
        short[] expected = new short[24_000 * 2];
        heldMixer.mixFrames(replayed, 24_000);
        freshVoice.mixFrames(expected, 24_000);
        assertThat(replayed).isEqualTo(expected);
    }

    @Test
    @DisplayName(
            "ProTrackerMixer preserves bit-identical linear default and applies bounded loop-aware Catmull-Rom cubic interpolation when enabled")
    void supportsBitIdenticalLinearDefaultAndCatmullRomCubicInterpolation() throws ModFormatException {
        byte[] synthetic = buildSyntheticMod(1, new int[] {0}, 128, true);
        ModModule module = ModDecoder.decode(synthetic);

        var defaultMixer = new ProTrackerMixer(module, 44_100);
        var cubicMixer = new ProTrackerMixer(module, 44_100);
        assertThat(defaultMixer.isCubicInterpolationEnabled()).isFalse();
        assertThat(cubicMixer.isCubicInterpolationEnabled()).isFalse();

        short[] defaultBuf = new short[1024 * 2];
        short[] controlBuf = new short[1024 * 2];
        defaultMixer.mixFrames(defaultBuf, 1024);
        cubicMixer.mixFrames(controlBuf, 1024);
        assertThat(controlBuf).isEqualTo(defaultBuf);

        // Switch one mixer to cubic interpolation on fractional-step playback across looped samples.
        cubicMixer.reset();
        defaultMixer.reset();
        cubicMixer.setCubicInterpolationEnabled(true);
        assertThat(cubicMixer.isCubicInterpolationEnabled()).isTrue();

        short[] linearRef = new short[2048 * 2];
        short[] cubicOut = new short[2048 * 2];
        defaultMixer.mixFrames(linearRef, 2048);
        cubicMixer.mixFrames(cubicOut, 2048);

        assertThat(cubicOut).isNotEqualTo(linearRef);
        int peak = 0;
        for (short s : cubicOut) {
            peak = Math.max(peak, Math.abs((int) s));
        }
        assertThat(peak).isBetween(1_000, 32_767);
        assertThat(cubicMixer.loopCount()).isEqualTo(defaultMixer.loopCount());

        // Non-looped sample cubic interpolation runs cleanly through end and emits exact zero silence afterwards.
        ModModule nonLooped = ModDecoder.decode(buildSyntheticMod(1, new int[] {0}, 128, false));
        var nonLoopedLinear = new ProTrackerMixer(nonLooped, 44_100);
        var nonLoopedCubic = new ProTrackerMixer(nonLooped, 44_100);
        nonLoopedLinear.setLoopingEnabled(false);
        nonLoopedCubic.setLoopingEnabled(false);
        nonLoopedCubic.setCubicInterpolationEnabled(true);
        nonLoopedCubic.reset();
        short[] nonLoopedLinBuf = new short[1024 * 2];
        short[] nonLoopedCubBuf = new short[1024 * 2];
        nonLoopedLinear.mixFrames(nonLoopedLinBuf, 1024);
        nonLoopedCubic.mixFrames(nonLoopedCubBuf, 1024);
        assertThat(nonLoopedCubBuf).isNotEqualTo(nonLoopedLinBuf);
        short[] postEndSilence = new short[512 * 2];
        int drained = 0;
        while (!nonLoopedCubic.isStopped() && drained < 64) {
            nonLoopedCubic.mixFrames(postEndSilence, 512);
            drained++;
        }
        assertThat(nonLoopedCubic.isStopped()).isTrue();
        assertThat(nonLoopedCubic.mixFrames(postEndSilence, 512)).isZero();
        assertThat(postEndSilence).containsOnly((short) 0);

        // Looped sample with non-looped preamble (loopStart > 0) uses preamble sample loopStart - 1 on the first pass
        // and only wraps sM1 to loopEnd - 1 after actually wrapping around loopEnd.
        byte[] splitBytes = buildSyntheticMod(1, new int[] {0}, 96, true, 32);
        byte[] samePrefixDifferentTail = splitBytes.clone();
        int sampleBase = splitBytes.length - 96;
        Arrays.fill(splitBytes, sampleBase, sampleBase + 32, (byte) 40);
        Arrays.fill(splitBytes, sampleBase + 32, sampleBase + 95, (byte) 40);
        splitBytes[sampleBase + 95] = -120; // strongly negative tail end byte at loopEnd - 1
        Arrays.fill(samePrefixDifferentTail, sampleBase, sampleBase + 32, (byte) 40);
        Arrays.fill(samePrefixDifferentTail, sampleBase + 32, sampleBase + 95, (byte) 40);
        samePrefixDifferentTail[sampleBase + 95] = 120; // strongly positive tail end byte at loopEnd - 1

        var preWrapA = new ProTrackerMixer(ModDecoder.decode(splitBytes), 44_100);
        var preWrapB = new ProTrackerMixer(ModDecoder.decode(samePrefixDifferentTail), 44_100);
        preWrapA.setCubicInterpolationEnabled(true);
        preWrapB.setCubicInterpolationEnabled(true);
        preWrapA.reset();
        preWrapB.reset();
        // ~180 frames at period 428 / 44100 Hz reaches samplePos ~ 34 (just inside loopStart=32 before wrapping
        // loopEnd=96).
        short[] firstPassA = new short[180 * 2];
        short[] firstPassB = new short[180 * 2];
        preWrapA.mixFrames(firstPassA, 180);
        preWrapB.mixFrames(firstPassB, 180);
        assertThat(firstPassA).isEqualTo(firstPassB);
        short[] wrappedPassA = new short[512 * 2];
        short[] wrappedPassB = new short[512 * 2];
        preWrapA.mixFrames(wrappedPassA, 512);
        preWrapB.mixFrames(wrappedPassB, 512);
        assertThat(wrappedPassA).isNotEqualTo(wrappedPassB);

        // Sample-rate scaling across 22050, 48000, and 96000 Hz produces bounded non-zero cubic output.
        for (int rateHz : List.of(22_050, 48_000, 96_000)) {
            var scaled = new ProTrackerMixer(module, rateHz);
            scaled.setCubicInterpolationEnabled(true);
            scaled.reset();
            short[] rateBuf = new short[1024 * 2];
            scaled.mixFrames(rateBuf, 1024);
            assertThat(hasNonZeroSample(rateBuf)).isTrue();
        }

        // Toggling cubic interpolation off live ramps back to bit-identical linear playback after ~10 ms.
        cubicMixer.setCubicInterpolationEnabled(false);
        assertThat(cubicMixer.isCubicInterpolationEnabled()).isFalse();
        short[] fadeOutA = new short[600 * 2];
        short[] fadeOutB = new short[600 * 2];
        cubicMixer.mixFrames(fadeOutA, 600);
        defaultMixer.mixFrames(fadeOutB, 600);
        short[] postFadeCubic = new short[512 * 2];
        short[] postFadeLinear = new short[512 * 2];
        cubicMixer.mixFrames(postFadeCubic, 512);
        defaultMixer.mixFrames(postFadeLinear, 512);
        assertThat(postFadeCubic).isEqualTo(postFadeLinear);

        cubicMixer.reset();
        defaultMixer.reset();
        short[] reverted = new short[1024 * 2];
        short[] linearAgain = new short[1024 * 2];
        cubicMixer.mixFrames(reverted, 1024);
        defaultMixer.mixFrames(linearAgain, 1024);
        assertThat(reverted).isEqualTo(linearAgain);
    }

    @Test
    @DisplayName(
            "ModDecoder decodeWithFinalSampleDeficit clamps the final non-empty sample without zero-padding and rejects mismatched deficits or overflowing loops")
    void decodesWithExactFinalSampleDeficitWithoutPaddingAndRejectsInvalidCases() throws ModFormatException {
        byte[] completeMod = buildSyntheticMod(1, new int[] {0}, 64, false);
        int deficit = 12;
        byte[] truncatedMod = Arrays.copyOf(completeMod, completeMod.length - deficit);

        assertThatThrownBy(() -> ModDecoder.decode(truncatedMod)).isInstanceOf(ModFormatException.class);

        ModModule clamped = ModDecoder.decodeWithFinalSampleDeficit(truncatedMod, deficit);
        ModSample sample1 = clamped.sample(1);
        assertThat(sample1.lengthBytes()).isEqualTo(64 - deficit);
        assertThat(sample1.pcmBytes()).hasSize(64 - deficit);
        byte[] fullSample = ModDecoder.decode(completeMod).sample(1).pcmBytes();
        assertThat(sample1.pcmBytes()).isEqualTo(Arrays.copyOf(fullSample, 64 - deficit));

        assertThatThrownBy(() -> ModDecoder.decodeWithFinalSampleDeficit(completeMod, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ModDecoder.decodeWithFinalSampleDeficit(completeMod, -2))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ModDecoder.decodeWithFinalSampleDeficit(completeMod, deficit))
                .isInstanceOf(ModFormatException.class);
        assertThatThrownBy(() -> ModDecoder.decodeWithFinalSampleDeficit(truncatedMod, deficit + 2))
                .isInstanceOf(ModFormatException.class);

        byte[] loopedMod = buildSyntheticMod(1, new int[] {0}, 64, true, 16);
        byte[] truncatedLooped = Arrays.copyOf(loopedMod, loopedMod.length - deficit);
        assertThatThrownBy(() -> ModDecoder.decodeWithFinalSampleDeficit(truncatedLooped, deficit))
                .isInstanceOf(ModFormatException.class);

        byte[] allEmptyMod = buildSyntheticMod(1, new int[] {0}, 0, false);
        assertThatThrownBy(() -> ModDecoder.decodeWithFinalSampleDeficit(allEmptyMod, 2))
                .isInstanceOf(ModFormatException.class);
    }

    private static boolean hasNonZeroSample(short[] pcm) {
        for (short s : pcm) {
            if (s != 0) {
                return true;
            }
        }
        return false;
    }

    private static byte[] buildSyntheticMod(int songPositions, int[] orders, int sampleBytesLen, boolean looped) {
        return buildSyntheticMod(songPositions, orders, sampleBytesLen, looped, 0);
    }

    private static byte[] buildSyntheticMod(
            int songPositions, int[] orders, int sampleBytesLen, boolean looped, int loopStartBytes) {
        int maxOrder = 0;
        for (int ord : orders) {
            maxOrder = Math.max(maxOrder, ord);
        }
        int patterns = maxOrder + 1;
        int patternEnd = 1084 + (patterns * 1024);
        byte[] out = new byte[patternEnd + sampleBytesLen];

        out[1080] = 'M';
        out[1081] = '.';
        out[1082] = 'K';
        out[1083] = '.';
        out[950] = (byte) songPositions;
        out[951] = 127;
        for (int i = 0; i < orders.length; i++) {
            out[952 + i] = (byte) orders[i];
        }

        // Sample 1 descriptor: words, finetune=0, vol=64, loop start, loop length
        int s1Words = sampleBytesLen / 2;
        out[20 + 22] = (byte) ((s1Words >>> 8) & 0xFF);
        out[20 + 23] = (byte) (s1Words & 0xFF);
        out[20 + 24] = 0;
        out[20 + 25] = 64;
        if (looped) {
            int startWords = loopStartBytes / 2;
            int loopWords = (sampleBytesLen - loopStartBytes) / 2;
            out[20 + 26] = (byte) ((startWords >>> 8) & 0xFF);
            out[20 + 27] = (byte) (startWords & 0xFF);
            out[20 + 28] = (byte) ((loopWords >>> 8) & 0xFF);
            out[20 + 29] = (byte) (loopWords & 0xFF);
        } else {
            out[20 + 29] = 1;
        }

        // Pattern 0, row 0, ch 0: note period 428 (C-2), sample 1, effect 0xF/0x02 (fast speed 2)
        out[1084] = 0x01;
        out[1085] = (byte) 0xAC; // 0x1AC = 428
        out[1086] = 0x1F;
        out[1087] = 0x02;

        // Pattern 0, row 1, ch 0: Pattern Break D00 so loop wraps rapidly in unit tests
        out[1084 + 16 + 2] = 0x0D;
        out[1084 + 16 + 3] = 0x00;

        // Fill sample 1 with signed sawtooth/square waveform
        for (int i = 0; i < sampleBytesLen; i++) {
            out[patternEnd + i] = (byte) ((i % 16) < 8 ? 72 : -72);
        }
        return out;
    }

    private static int countPositiveCrossings(short[] stereoPcm) {
        int crossings = 0;
        for (int i = 2; i < stereoPcm.length; i += 2) {
            if (stereoPcm[i - 2] <= 0 && stereoPcm[i] > 0) {
                crossings++;
            }
        }
        return crossings;
    }
}
