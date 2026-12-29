package org.openreunion.media.format.adlib;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Pure-Java streaming player for 9-channel YM3812 (AdLib OPL2) FM tunes decoded into {@link AdlibTune}.
 *
 * <p>Drives an {@link Opl2Synthesizer} from an exact {@code 1,193,182 / 65,536 Hz} (~18.2065 Hz) timer interleaved
 * sample-by-sample with PCM generation. Preserves fine-detune frequency offsets, KSL/attenuation scaling, low-byte
 * pitch slides, and no-op {@code 0x7F} key-off timing. Instances are not internally synchronised; callers sharing a
 * player across threads must synchronise externally.
 */
public final class AdlibMusicPlayer {
    public static final long PIT_HZ = 1_193_182L;
    public static final long BIOS_TICK_DIVISOR = 65_536L;
    public static final double DEFAULT_OUTPUT_GAIN = 0.45;

    private static final int CHANNEL_COUNT = AdlibTune.CHANNEL_COUNT;
    private static final int DEFAULT_SPEED = 2;
    private static final int MIN_SAMPLE_RATE_HZ = 8_000;
    private static final int MAX_SAMPLE_RATE_HZ = 192_000;
    private static final int OPERATOR_BANK_COUNT = 3;
    private static final int SLOTS_PER_BANK = 6;
    private static final int OPERATOR_BANK_STRIDE = 8;

    private final AdlibScore score;
    private final int outputSampleRateHz;
    private final PitTickClock tickClock;
    private final Opl2Synthesizer synth;
    private final List<Opl2ChannelVoice> voices;

    private int orderIndex;
    private int rowIndex;
    private int ticksPerRow = DEFAULT_SPEED;
    private int ticksUntilNextRow = 1;
    private int loopCount;
    private double outputGain = DEFAULT_OUTPUT_GAIN;
    private boolean loopingEnabled = true;
    private boolean stopped;
    private boolean endOfSongPending;

    /** Creates a streaming AdLib player for {@code tune} targeting {@code outputSampleRateHz}. */
    public AdlibMusicPlayer(AdlibTune tune, int outputSampleRateHz) {
        Objects.requireNonNull(tune, "tune");
        if (outputSampleRateHz < MIN_SAMPLE_RATE_HZ || outputSampleRateHz > MAX_SAMPLE_RATE_HZ) {
            throw new IllegalArgumentException("outputSampleRateHz out of supported range: " + outputSampleRateHz);
        }
        this.score = AdlibScore.fromTune(tune);
        this.outputSampleRateHz = outputSampleRateHz;
        this.tickClock = new PitTickClock(outputSampleRateHz);
        this.synth = new Opl2Synthesizer(outputSampleRateHz);
        List<Opl2ChannelVoice> channelVoices = new ArrayList<>(CHANNEL_COUNT);
        for (int channel = 0; channel < CHANNEL_COUNT; channel++) {
            channelVoices.add(new Opl2ChannelVoice(channel));
        }
        this.voices = List.copyOf(channelVoices);
        reset();
    }

    public int sampleRateHz() {
        return outputSampleRateHz;
    }

    public boolean isLoopingEnabled() {
        return loopingEnabled;
    }

    public boolean isHighQualityResamplingEnabled() {
        return synth.isAntiAliasedResamplingEnabled();
    }

    /**
     * Controls whether OPL2 resampling applies the Butterworth anti-aliasing filter (cutoff {@code min(18.5 kHz, 0.42 *
     * sampleRateHz)}) and Catmull-Rom cubic interpolation with a ~10 ms live crossfade.
     */
    public void setHighQualityResamplingEnabled(boolean highQualityResamplingEnabled) {
        synth.setAntiAliasedResamplingEnabled(highQualityResamplingEnabled);
    }

    /**
     * Controls whether reaching the end of the order list loops back to order 0 ({@code true}) or halts after the final
     * row finishes playing its full tick duration ({@code false}).
     */
    public void setLoopingEnabled(boolean loopingEnabled) {
        this.loopingEnabled = loopingEnabled;
    }

    public int loopCount() {
        return loopCount;
    }

    public boolean isStopped() {
        return stopped;
    }

    /**
     * Returns the active order index; when looping is disabled and the final row is finishing its tick duration before
     * stopping, this transiently equals the number of active orders.
     */
    public int orderIndex() {
        return orderIndex;
    }

    public int rowIndex() {
        return rowIndex;
    }

    public int speed() {
        return ticksPerRow;
    }

    /** Sets a linear output gain factor ({@code >= 0.0} and finite) applied prior to 16-bit PCM clamping. */
    public void setOutputGain(double outputGain) {
        if (!Double.isFinite(outputGain) || outputGain < 0.0) {
            throw new IllegalArgumentException("outputGain must be finite and non-negative: " + outputGain);
        }
        this.outputGain = outputGain;
    }

    public double outputGain() {
        return outputGain;
    }

    /** Silences all OPL2 channels and halts playback immediately. */
    public void stop() {
        if (!stopped) {
            silenceChipAndVoices();
            stopped = true;
        }
        endOfSongPending = false;
    }

    /** Rewinds playback to order 0, row 0 and reinitialises OPL2 instruments {@code 0..8}. */
    public void reset() {
        synth.reset(outputSampleRateHz);
        silenceChipAndVoices();
        // Buffered writes preserve exact 2-sample onset spacing; 0xBD selects shallow AM/VIB depth in Opl2Synthesizer.
        synth.writeRegBuffered(0x01, 0x20); // waveform select register (always active in Opl2Synthesizer)
        synth.writeRegBuffered(0x08, 0x40); // enable keyboard split mode
        synth.writeRegBuffered(0xBD, 0x00); // shallow AM/VIB depth (melodic-only model)
        for (int channel = 0; channel < CHANNEL_COUNT; channel++) {
            voices.get(channel).loadInstrument(channel, score.instrument(channel), synth);
        }
        orderIndex = 0;
        rowIndex = 0;
        ticksPerRow = DEFAULT_SPEED;
        ticksUntilNextRow = 1;
        tickClock.reset();
        loopCount = 0;
        stopped = false;
        endOfSongPending = false;
    }

    /**
     * Synthesises up to {@code frameCount} interleaved stereo signed 16-bit PCM frames into {@code stereoOut},
     * returning the number of active frames rendered ({@code 0} when already stopped) and zero-filling any trailing
     * frames after playback ends.
     */
    public int mixFrames(short[] stereoOut, int frameCount) {
        Objects.requireNonNull(stereoOut, "stereoOut");
        if (frameCount < 0 || frameCount > stereoOut.length / 2) {
            throw new IllegalArgumentException("stereoOut length insufficient for " + frameCount + " stereo frames");
        }
        if (stopped) {
            Arrays.fill(stereoOut, 0, frameCount * 2, (short) 0);
            return 0;
        }

        int writtenFrames = 0;
        for (int frame = 0; frame < frameCount; frame++) {
            if (tickClock.advanceSample()) {
                processSequencerTick();
                if (stopped) {
                    break;
                }
            }
            short sample = synth.generateResampledSample();
            if (outputGain != 1.0) {
                sample = (short) Math.clamp(Math.round(sample * outputGain), Short.MIN_VALUE, Short.MAX_VALUE);
            }
            int sampleOffset = frame * 2;
            stereoOut[sampleOffset] = sample;
            stereoOut[sampleOffset + 1] = sample;
            writtenFrames++;
        }
        if (writtenFrames < frameCount) {
            Arrays.fill(stereoOut, writtenFrames * 2, frameCount * 2, (short) 0);
        }
        return writtenFrames;
    }

    private void processSequencerTick() {
        ticksUntilNextRow--;
        if (ticksUntilNextRow == 0) {
            ticksUntilNextRow = ticksPerRow;
            stepRow();
            if (stopped) {
                return;
            }
        }
        // Descending channel commit order preserves exact 2-sample write-buffer onset spacing on multi-channel rows.
        for (Opl2ChannelVoice voice : voices.reversed()) {
            voice.commitPendingRegisters(synth);
        }
    }

    private void stepRow() {
        if (endOfSongPending) {
            endOfSongPending = false;
            finishSongPass();
            return;
        }
        if (orderIndex >= score.orderCount()) {
            finishSongPass();
            return;
        }
        boolean patternBreakRequested = applyRow(score.rowAt(orderIndex, rowIndex));
        if (patternBreakRequested) {
            rowIndex = AdlibTune.PATTERN_ROWS;
        } else {
            rowIndex++;
        }
        if (rowIndex == AdlibTune.PATTERN_ROWS) {
            rowIndex = 0;
            orderIndex++;
            if (orderIndex >= score.orderCount()) {
                if (loopingEnabled) {
                    loopCount++;
                    orderIndex = 0;
                } else {
                    // Allow the final row to commit its registers and play its full tick duration before stopping.
                    endOfSongPending = true;
                }
            }
        }
    }

    private boolean applyRow(AdlibScore.PatternRow row) {
        boolean patternBreakRequested = false;
        for (int channel = 0; channel < CHANNEL_COUNT; channel++) {
            Opl2ChannelVoice voice = voices.get(channel);
            switch (row.cell(channel)) {
                case AdlibScore.CellAction.NoOp _ -> {}
                case AdlibScore.CellAction.SelectInstrument select ->
                    voice.loadInstrument(select.instrumentIndex(), score.instrument(select.instrumentIndex()), synth);
                case AdlibScore.CellAction.VoiceStep step -> {
                    applyNote(voice, step.note());
                    if (applyEffect(voice, step.effect())) {
                        patternBreakRequested = true;
                    }
                }
            }
        }
        return patternBreakRequested;
    }

    private void applyNote(Opl2ChannelVoice voice, AdlibScore.NoteCommand note) {
        switch (note) {
            case AdlibScore.NoteCommand.None _ -> {}
            case AdlibScore.NoteCommand.KeyOffNoOp _ -> {}
            case AdlibScore.NoteCommand.Silence _ -> voice.silenceChannel(synth);
            case AdlibScore.NoteCommand.TriggerPitch trigger -> voice.triggerPitch(trigger.frequencyWord(), synth);
        }
    }

    private boolean applyEffect(Opl2ChannelVoice voice, AdlibScore.EffectCommand effect) {
        switch (effect) {
            case AdlibScore.EffectCommand.None _ -> {}
            case AdlibScore.EffectCommand.PatternBreak _ -> {
                return true;
            }
            case AdlibScore.EffectCommand.PitchSlide slide -> voice.slidePitchLowByte(slide.lowByteDelta());
            case AdlibScore.EffectCommand.SetCarrierLevel level -> voice.setCarrierLevel(level.levelByte());
            case AdlibScore.EffectCommand.SetModulatorLevel level -> voice.setModulatorLevel(level.levelByte());
            case AdlibScore.EffectCommand.SetCombinedLevel level -> voice.setCombinedLevel(level.levelByte());
            case AdlibScore.EffectCommand.SetSpeed setSpeed -> {
                ticksPerRow = setSpeed.ticksPerRow();
                ticksUntilNextRow = setSpeed.ticksPerRow();
            }
        }
        return false;
    }

    private void finishSongPass() {
        loopCount++;
        if (loopingEnabled) {
            orderIndex = 0;
        } else {
            silenceChipAndVoices();
            stopped = true;
        }
    }

    private void silenceChipAndVoices() {
        synth.writeRegBuffered(0x01, 0x00);
        for (Opl2ChannelVoice voice : voices) {
            voice.keyOff(synth);
        }
        for (int bank = 0; bank < OPERATOR_BANK_COUNT; bank++) {
            for (int slot = 0; slot < SLOTS_PER_BANK; slot++) {
                synth.writeRegBuffered(0x80 + (bank * OPERATOR_BANK_STRIDE) + slot, 0xFF);
            }
        }
        for (Opl2ChannelVoice voice : voices) {
            voice.resetToSilentState();
        }
    }
}
