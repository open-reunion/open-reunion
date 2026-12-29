package org.openreunion.media.format.mod;

import java.util.Objects;

/**
 * Pure-Java 4-channel ProTracker {@code M.K.} streaming stereo 16-bit PCM mixer.
 *
 * <p>Uses fixed PAL clock timing ({@code 7,093,789.2 Hz}), ProTracker speed/BPM stepping, 16-row finetune pitch table,
 * hardware loop wrapping, standard Amiga stereo channel panning, and bounded {@code O(1)} chunk streaming so looping
 * modules never expand into unbounded memory buffers. Instances are not internally synchronised; callers sharing a
 * mixer across threads must synchronise externally.
 */
public final class ProTrackerMixer {
    public static final double PAL_AMIGA_CLOCK_HZ = 7_093_789.2;
    private static final int DEFAULT_SPEED = 6;
    private static final int DEFAULT_BPM = 125;
    private static final int MIN_PERIOD = 113;
    private static final int MAX_PERIOD = 856;

    // Standard 3-octave (C-1..B-3) Amiga ProTracker base periods (finetune 0).
    private static final int[] BASE_PERIODS = {
        856, 808, 762, 720, 678, 640, 604, 570, 538, 508, 480, 453,
        428, 404, 381, 360, 339, 320, 302, 285, 269, 254, 240, 226,
        214, 202, 190, 180, 170, 160, 151, 143, 135, 127, 120, 113
    };

    private static final int[][] FINETUNE_TABLE = buildFinetuneTable();
    private static final int[] SINE_TABLE = {
        0, 24, 49, 74, 97, 120, 141, 161, 180, 197, 212, 224, 235, 244, 250, 253,
        255, 253, 250, 244, 235, 224, 212, 197, 180, 161, 141, 120, 97, 74, 49, 24
    };

    private final ModModule module;
    private final int outputSampleRateHz;
    private final ChannelState[] channels = new ChannelState[ModModule.CHANNEL_COUNT];

    private int orderIndex;
    private int rowIndex;
    private int tickIndex;
    private int speed = DEFAULT_SPEED;
    private int bpm = DEFAULT_BPM;
    private int patternDelayRows;
    private int jumpOrder = -1;
    private int breakRow = -1;
    private boolean songJumpRequested;
    private double samplesRemainingInTick;
    private int loopCount;
    private int mutedSampleMask;
    private boolean loopingEnabled = true;
    private final double cubicRampStep;
    private double cubicMixRamp;
    private boolean cubicInterpolationEnabled;
    private boolean stopped;

    /** Creates a streaming mixer for {@code module} targeting {@code outputSampleRateHz} (e.g., {@code 44100}). */
    public ProTrackerMixer(ModModule module, int outputSampleRateHz) {
        this.module = Objects.requireNonNull(module, "module");
        if (outputSampleRateHz < 8_000 || outputSampleRateHz > 192_000) {
            throw new IllegalArgumentException("outputSampleRateHz out of supported range: " + outputSampleRateHz);
        }
        this.outputSampleRateHz = outputSampleRateHz;
        this.cubicRampStep = 1.0 / Math.max(1.0, outputSampleRateHz / 100.0);
        for (int ch = 0; ch < ModModule.CHANNEL_COUNT; ch++) {
            // Amiga LRRL hardware channel panning with soft stereo cross-bleed.
            boolean leftPrimary = ch == 0 || ch == 3;
            channels[ch] = new ChannelState(leftPrimary ? 0.78 : 0.22, leftPrimary ? 0.22 : 0.78);
        }
        reset();
    }

    public boolean isCubicInterpolationEnabled() {
        return cubicInterpolationEnabled;
    }

    /**
     * Controls whether sample playback uses 4-point Catmull-Rom cubic interpolation ({@code true}) or linear
     * interpolation ({@code false}), crossfaded smoothly over ~10 ms on live switches.
     */
    public void setCubicInterpolationEnabled(boolean cubicInterpolationEnabled) {
        this.cubicInterpolationEnabled = cubicInterpolationEnabled;
    }

    public int orderIndex() {
        return orderIndex;
    }

    public int rowIndex() {
        return rowIndex;
    }

    public int bpm() {
        return bpm;
    }

    public int loopCount() {
        return loopCount;
    }

    public boolean isStopped() {
        return stopped;
    }

    /** Controls whether reaching song end wraps back to start ({@code true}) or stops playback ({@code false}). */
    public void setLoopingEnabled(boolean loopingEnabled) {
        this.loopingEnabled = loopingEnabled;
    }

    /** Mutes or unmutes a single 1-based instrument slot ({@code 1..31}) without interrupting phase or song timing. */
    public void setSampleMuted(int sampleNumber, boolean muted) {
        validateSampleNumber(sampleNumber);
        int bit = 1 << (sampleNumber - 1);
        if (muted) {
            mutedSampleMask |= bit;
        } else {
            mutedSampleMask &= ~bit;
        }
    }

    /** Returns {@code true} when 1-based instrument slot {@code sampleNumber} ({@code 1..31}) is muted. */
    public boolean isSampleMuted(int sampleNumber) {
        validateSampleNumber(sampleNumber);
        return (mutedSampleMask & (1 << (sampleNumber - 1))) != 0;
    }

    /** Halts playback immediately; subsequent {@link #mixFrames} calls emit silence without altering module data. */
    public void stop() {
        stopped = true;
        for (ChannelState ch : channels) {
            ch.active = false;
        }
    }

    /** Rewinds playback to order 0, row 0, tick 0 with default speed/BPM and {@code loopCount == 0}. */
    public void reset() {
        orderIndex = 0;
        rowIndex = 0;
        tickIndex = 0;
        speed = DEFAULT_SPEED;
        bpm = DEFAULT_BPM;
        patternDelayRows = 0;
        jumpOrder = -1;
        breakRow = -1;
        songJumpRequested = false;
        samplesRemainingInTick = 0.0;
        cubicMixRamp = cubicInterpolationEnabled ? 1.0 : 0.0;
        loopCount = 0;
        stopped = false;
        for (ChannelState ch : channels) {
            ch.reset();
        }
    }

    /**
     * Synthesises up to {@code frameCount} interleaved stereo 16-bit signed frames into {@code stereoOut}, returning
     * the actual number of frames written ({@code frameCount} while active or looping, {@code <= frameCount} if
     * stopped).
     */
    public int mixFrames(short[] stereoOut, int frameCount) {
        Objects.requireNonNull(stereoOut, "stereoOut");
        if (frameCount < 0 || frameCount > stereoOut.length / 2) {
            throw new IllegalArgumentException("stereoOut length insufficient for " + frameCount + " stereo frames");
        }
        if (stopped) {
            for (int i = 0; i < frameCount * 2; i++) {
                stereoOut[i] = 0;
            }
            return 0;
        }

        int writtenFrames = 0;
        while (writtenFrames < frameCount && !stopped) {
            if (samplesRemainingInTick <= 0.0) {
                stepTrackerTick();
                if (stopped) {
                    break;
                }
                samplesRemainingInTick += (outputSampleRateHz * 2.5) / bpm;
            }
            int chunkEnd = Math.min(frameCount, writtenFrames + Math.max(1, (int) Math.floor(samplesRemainingInTick)));
            int chunkFrames = chunkEnd - writtenFrames;
            for (int f = 0; f < chunkFrames; f++) {
                if (cubicInterpolationEnabled && cubicMixRamp < 1.0) {
                    cubicMixRamp = Math.min(1.0, cubicMixRamp + cubicRampStep);
                } else if (!cubicInterpolationEnabled && cubicMixRamp > 0.0) {
                    cubicMixRamp = Math.max(0.0, cubicMixRamp - cubicRampStep);
                }
                double leftSum = 0.0;
                double rightSum = 0.0;
                for (ChannelState ch : channels) {
                    if (!ch.active
                            || ch.sample == null
                            || ch.sample.lengthBytes() == 0
                            || ch.volume == 0
                            || isChannelSampleMuted(ch.sampleNumber)) {
                        advanceSamplePosition(ch);
                        continue;
                    }
                    double sampleNorm = fetchInterpolatedSample(ch) / 128.0;
                    double weighted = sampleNorm * (ch.volume / 64.0);
                    leftSum += weighted * ch.leftGain;
                    rightSum += weighted * ch.rightGain;
                    advanceSamplePosition(ch);
                }
                int outIdx = (writtenFrames + f) * 2;
                stereoOut[outIdx] = clampS16(leftSum * 12_000.0);
                stereoOut[outIdx + 1] = clampS16(rightSum * 12_000.0);
            }
            samplesRemainingInTick -= chunkFrames;
            writtenFrames += chunkFrames;
        }

        if (writtenFrames < frameCount) {
            for (int i = writtenFrames * 2; i < frameCount * 2; i++) {
                stereoOut[i] = 0;
            }
        }
        return writtenFrames;
    }

    private void stepTrackerTick() {
        if (tickIndex == 0) {
            if (patternDelayRows > 0) {
                patternDelayRows--;
            } else {
                processRowZeroTick();
                if (stopped) {
                    return;
                }
            }
        } else {
            processNonZeroTick();
        }

        tickIndex++;
        if (tickIndex >= speed) {
            tickIndex = 0;
            advancePosition();
        }
    }

    private void processRowZeroTick() {
        int patternIndex = module.orderAt(orderIndex);
        jumpOrder = -1;
        breakRow = -1;
        songJumpRequested = false;
        for (int c = 0; c < ModModule.CHANNEL_COUNT; c++) {
            ModCell cell = module.cell(patternIndex, rowIndex, c);
            ChannelState ch = channels[c];

            boolean isTonePorta = cell.effectCommand() == 0x3 || cell.effectCommand() == 0x5;
            boolean delayedNote =
                    cell.effectCommand() == 0xE && (cell.effectParam() >>> 4) == 0xD && (cell.effectParam() & 0x0F) > 0;

            if (!delayedNote && cell.sampleNumber() != 0) {
                ModSample loaded = module.sample(cell.sampleNumber());
                ch.finetune = loaded.finetune();
                ch.volume = loaded.volume();
                if (cell.period() != 0 || !ch.active || cell.effectCommand() == 0x9) {
                    ch.sample = loaded;
                    ch.sampleNumber = cell.sampleNumber();
                }
            }

            if (cell.period() != 0 && !delayedNote) {
                int adjusted = applyFinetune(cell.period(), ch.finetune);
                if (isTonePorta) {
                    ch.targetPeriod = adjusted;
                    if (ch.period == 0) {
                        triggerNote(ch, adjusted, 0);
                    }
                } else {
                    int startOffset = cell.effectCommand() == 0x9 ? chooseSampleOffset(ch, cell.effectParam()) : 0;
                    triggerNote(ch, adjusted, startOffset);
                }
            } else if (!delayedNote && cell.sampleNumber() != 0 && cell.effectCommand() == 0x9 && ch.sample != null) {
                applySampleOffsetToChannel(ch, chooseSampleOffset(ch, cell.effectParam()));
            }

            applyTickZeroEffect(ch, cell.effectCommand(), cell.effectParam());
            updateChannelStep(ch);
            if (stopped) {
                return;
            }
        }
    }

    private void processNonZeroTick() {
        int patternIndex = module.orderAt(orderIndex);
        for (int c = 0; c < ModModule.CHANNEL_COUNT; c++) {
            ModCell cell = module.cell(patternIndex, rowIndex, c);
            ChannelState ch = channels[c];
            int cmd = cell.effectCommand();
            int param = cell.effectParam();
            int effectivePeriod = ch.period;

            switch (cmd) {
                case 0x0 -> {
                    if (param != 0 && ch.period > 0) {
                        int step = tickIndex % 3;
                        int semitones = switch (step) {
                            case 1 -> (param >>> 4) & 0x0F;
                            case 2 -> param & 0x0F;
                            default -> 0;
                        };
                        effectivePeriod = shiftPeriodSemitones(ch.period, ch.finetune, semitones);
                    }
                }
                case 0x1 -> {
                    if (ch.period > 0) {
                        ch.period = Math.max(MIN_PERIOD, ch.period - param);
                        effectivePeriod = ch.period;
                    }
                }
                case 0x2 -> {
                    if (ch.period > 0) {
                        ch.period = Math.min(MAX_PERIOD, ch.period + param);
                        effectivePeriod = ch.period;
                    }
                }
                case 0x3 -> applyTonePortamentoStep(ch, param);
                case 0x4 -> effectivePeriod = applyVibratoStep(ch, param);
                case 0x5 -> {
                    applyTonePortamentoStep(ch, 0);
                    applyVolumeSlide(ch, param);
                    effectivePeriod = ch.period;
                }
                case 0x6 -> {
                    effectivePeriod = applyVibratoStep(ch, 0);
                    applyVolumeSlide(ch, param);
                }
                case 0xA -> applyVolumeSlide(ch, param);
                case 0xE -> {
                    int ext = (param >>> 4) & 0x0F;
                    int val = param & 0x0F;
                    if (ext == 0x9 && val > 0 && (tickIndex % val) == 0 && ch.sample != null && ch.period > 0) {
                        ch.samplePos = 0.0;
                        ch.active = true;
                    } else if (ext == 0xC && tickIndex == val) {
                        ch.volume = 0;
                    } else if (ext == 0xD && tickIndex == val) {
                        if (cell.sampleNumber() != 0) {
                            ModSample loaded = module.sample(cell.sampleNumber());
                            ch.finetune = loaded.finetune();
                            ch.volume = loaded.volume();
                            if (cell.period() != 0 || !ch.active) {
                                ch.sample = loaded;
                                ch.sampleNumber = cell.sampleNumber();
                            }
                        }
                        if (cell.period() != 0) {
                            int adjusted = applyFinetune(cell.period(), ch.finetune);
                            triggerNote(ch, adjusted, 0);
                            effectivePeriod = ch.period;
                        }
                    }
                }
                default -> {}
            }
            if (cmd == 0x3) {
                effectivePeriod = ch.period;
            }
            updateChannelStep(ch, effectivePeriod);
        }
    }

    private void applyTickZeroEffect(ChannelState ch, int cmd, int param) {
        switch (cmd) {
            case 0x3 -> {
                if (param != 0) {
                    ch.tonePortaSpeed = param;
                }
            }
            case 0x4 -> {
                if ((param >>> 4) != 0) {
                    ch.vibratoSpeed = param >>> 4;
                }
                if ((param & 0x0F) != 0) {
                    ch.vibratoDepth = param & 0x0F;
                }
            }
            case 0xB -> {
                jumpOrder = param;
                songJumpRequested = true;
                if (breakRow < 0) {
                    breakRow = 0;
                }
            }
            case 0xC -> ch.volume = Math.min(64, param);
            case 0xD -> {
                int targetRow = ((param >>> 4) * 10) + (param & 0x0F);
                breakRow = targetRow >= ModModule.ROWS_PER_PATTERN ? 0 : targetRow;
                if (jumpOrder < 0) {
                    jumpOrder = orderIndex + 1;
                }
                songJumpRequested = true;
            }
            case 0xE -> {
                int ext = (param >>> 4) & 0x0F;
                int val = param & 0x0F;
                switch (ext) {
                    case 0x1 -> {
                        if (ch.period > 0) {
                            ch.period = Math.max(MIN_PERIOD, ch.period - val);
                        }
                    }
                    case 0x2 -> {
                        if (ch.period > 0) {
                            ch.period = Math.min(MAX_PERIOD, ch.period + val);
                        }
                    }
                    case 0x6 -> {
                        if (val == 0) {
                            ch.patternLoopStartRow = rowIndex;
                        } else if (ch.patternLoopCounter == 0) {
                            ch.patternLoopCounter = val;
                            jumpOrder = orderIndex;
                            breakRow = ch.patternLoopStartRow;
                        } else {
                            ch.patternLoopCounter--;
                            if (ch.patternLoopCounter > 0) {
                                jumpOrder = orderIndex;
                                breakRow = ch.patternLoopStartRow;
                            }
                        }
                    }
                    case 0x8 -> {
                        double pan = val / 15.0;
                        ch.leftGain = 1.0 - pan;
                        ch.rightGain = pan;
                    }
                    case 0xA -> ch.volume = Math.min(64, ch.volume + val);
                    case 0xB -> ch.volume = Math.max(0, ch.volume - val);
                    case 0xC -> {
                        if (val == 0) {
                            ch.volume = 0;
                        }
                    }
                    case 0xE -> patternDelayRows = val;
                    default -> {}
                }
            }
            case 0xF -> {
                if (param == 0) {
                    stop();
                } else if (param < 32) {
                    speed = param;
                } else {
                    bpm = param;
                }
            }
            default -> {}
        }
    }

    private void advancePosition() {
        if (patternDelayRows > 0) {
            return;
        }
        if (jumpOrder >= 0 || breakRow >= 0) {
            int nextOrder = jumpOrder >= 0 ? jumpOrder : orderIndex + 1;
            int nextRow = Math.max(0, breakRow);
            boolean fromSongCmd = songJumpRequested;
            jumpOrder = -1;
            breakRow = -1;
            songJumpRequested = false;
            if (nextOrder >= module.songPositions()) {
                handleSongEnd();
            } else if (fromSongCmd && nextOrder <= orderIndex) {
                loopCount++;
                if (!loopingEnabled) {
                    stop();
                    return;
                }
                if (nextOrder != orderIndex) {
                    resetPatternLoopMarkers();
                }
                orderIndex = nextOrder;
                rowIndex = nextRow;
            } else {
                if (nextOrder != orderIndex) {
                    resetPatternLoopMarkers();
                }
                orderIndex = nextOrder;
                rowIndex = nextRow;
            }
            return;
        }
        rowIndex++;
        if (rowIndex >= ModModule.ROWS_PER_PATTERN) {
            rowIndex = 0;
            orderIndex++;
            resetPatternLoopMarkers();
            if (orderIndex >= module.songPositions()) {
                handleSongEnd();
            }
        }
    }

    private void handleSongEnd() {
        loopCount++;
        if (!loopingEnabled) {
            stop();
            return;
        }
        int restartPos = module.restartByte() < module.songPositions() ? module.restartByte() : 0;
        orderIndex = restartPos;
        rowIndex = 0;
        resetPatternLoopMarkers();
    }

    private void resetPatternLoopMarkers() {
        for (ChannelState ch : channels) {
            ch.patternLoopStartRow = 0;
            ch.patternLoopCounter = 0;
        }
    }

    private static int chooseSampleOffset(ChannelState ch, int param) {
        if (param != 0) {
            ch.lastSampleOffset = param << 8;
        }
        return ch.lastSampleOffset;
    }

    private static void triggerNote(ChannelState ch, int period, int startOffsetBytes) {
        ch.period = period;
        ch.vibratoPos = 0;
        ch.hasWrappedLoop = false;
        if (ch.sample == null || ch.sample.lengthBytes() == 0) {
            ch.active = false;
            return;
        }
        applySampleOffsetToChannel(ch, startOffsetBytes);
    }

    private static void applySampleOffsetToChannel(ChannelState ch, int offsetBytes) {
        ModSample sample = ch.sample;
        if (sample == null || sample.lengthBytes() == 0) {
            ch.active = false;
            return;
        }
        if (offsetBytes < sample.lengthBytes()) {
            ch.samplePos = offsetBytes;
            ch.hasWrappedLoop = false;
            ch.active = true;
        } else if (sample.hasLoop()) {
            int loopStart = sample.loopStartBytes();
            int loopLen = sample.loopLengthBytes();
            ch.samplePos = loopStart + ((offsetBytes - loopStart) % loopLen);
            ch.hasWrappedLoop = true;
            ch.active = true;
        } else {
            ch.active = false;
        }
    }

    private static void applyTonePortamentoStep(ChannelState ch, int param) {
        if (param != 0) {
            ch.tonePortaSpeed = param;
        }
        if (ch.targetPeriod <= 0 || ch.period <= 0) {
            return;
        }
        if (ch.period < ch.targetPeriod) {
            ch.period = Math.min(ch.targetPeriod, ch.period + ch.tonePortaSpeed);
        } else if (ch.period > ch.targetPeriod) {
            ch.period = Math.max(ch.targetPeriod, ch.period - ch.tonePortaSpeed);
        }
    }

    private static int applyVibratoStep(ChannelState ch, int param) {
        if ((param >>> 4) != 0) {
            ch.vibratoSpeed = param >>> 4;
        }
        if ((param & 0x0F) != 0) {
            ch.vibratoDepth = param & 0x0F;
        }
        int delta = (SINE_TABLE[ch.vibratoPos & 31] * ch.vibratoDepth) >> 7;
        if ((ch.vibratoPos & 32) != 0) {
            delta = -delta;
        }
        if (ch.period <= 0) {
            return 0;
        }
        ch.vibratoPos = (ch.vibratoPos + ch.vibratoSpeed) & 63;
        return Math.clamp(ch.period + delta, MIN_PERIOD, MAX_PERIOD);
    }

    private static void applyVolumeSlide(ChannelState ch, int param) {
        int up = (param >>> 4) & 0x0F;
        int down = param & 0x0F;
        if (up > 0) {
            ch.volume = Math.min(64, ch.volume + up);
        } else if (down > 0) {
            ch.volume = Math.max(0, ch.volume - down);
        }
    }

    private void updateChannelStep(ChannelState ch) {
        updateChannelStep(ch, ch.period);
    }

    private void updateChannelStep(ChannelState ch, int effectivePeriod) {
        if (effectivePeriod <= 0) {
            ch.stepPerFrame = 0.0;
            return;
        }
        double amigaRate = PAL_AMIGA_CLOCK_HZ / (2.0 * effectivePeriod);
        ch.stepPerFrame = amigaRate / outputSampleRateHz;
    }

    private static void advanceSamplePosition(ChannelState ch) {
        if (!ch.active || ch.sample == null || ch.stepPerFrame <= 0.0) {
            return;
        }
        ch.samplePos += ch.stepPerFrame;
        int len = ch.sample.lengthBytes();
        if (ch.sample.hasLoop()) {
            int loopStart = ch.sample.loopStartBytes();
            int loopLen = ch.sample.loopLengthBytes();
            int loopEnd = loopStart + loopLen;
            if (ch.samplePos >= loopEnd) {
                ch.samplePos = loopStart + ((ch.samplePos - loopStart) % loopLen);
                ch.hasWrappedLoop = true;
            }
        } else if (ch.samplePos >= len) {
            ch.active = false;
        }
    }

    private double fetchInterpolatedSample(ChannelState ch) {
        ModSample sample = ch.sample;
        int idx0 = (int) Math.floor(ch.samplePos);
        double frac = ch.samplePos - idx0;
        if (!cubicInterpolationEnabled && cubicMixRamp <= 0.0) {
            int s0 = sampleValueAtWrapped(sample, idx0);
            int s1 = sampleValueAtWrapped(sample, idx0 + 1);
            return s0 + (frac * (s1 - s0));
        }
        int sM1 = sampleValueAtForCubic(sample, idx0 - 1, ch.hasWrappedLoop);
        int s0 = sampleValueAtWrapped(sample, idx0);
        int s1 = sampleValueAtWrapped(sample, idx0 + 1);
        int s2 = sampleValueAtWrapped(sample, idx0 + 2);
        double linear = s0 + (frac * (s1 - s0));
        double a = (-0.5 * sM1) + (1.5 * s0) - (1.5 * s1) + (0.5 * s2);
        double b = sM1 - (2.5 * s0) + (2.0 * s1) - (0.5 * s2);
        double c = (-0.5 * sM1) + (0.5 * s1);
        double cubic = Math.clamp((((((a * frac) + b) * frac) + c) * frac) + s0, -128.0, 127.0);
        return linear + (cubicMixRamp * (cubic - linear));
    }

    private static int sampleValueAtForCubic(ModSample sample, int index, boolean hasWrappedLoop) {
        if (sample.hasLoop()) {
            int loopStart = sample.loopStartBytes();
            int loopLen = sample.loopLengthBytes();
            int loopEnd = loopStart + loopLen;
            if (index >= loopEnd) {
                index = loopStart + ((index - loopStart) % loopLen);
            } else if (index < loopStart) {
                if (hasWrappedLoop) {
                    index = Math.max(loopStart, loopEnd - 1);
                } else if (index < 0) {
                    index = 0;
                }
            }
            return sample.sampleAt(index);
        }
        if (index < 0) {
            return sample.sampleAt(0);
        }
        return index < sample.lengthBytes() ? sample.sampleAt(index) : 0;
    }

    private static int sampleValueAtWrapped(ModSample sample, int index) {
        if (sample.hasLoop()) {
            int loopStart = sample.loopStartBytes();
            int loopLen = sample.loopLengthBytes();
            if (index >= loopStart + loopLen) {
                index = loopStart + ((index - loopStart) % loopLen);
            }
            return sample.sampleAt(index);
        }
        return index < sample.lengthBytes() ? sample.sampleAt(index) : 0;
    }

    private static int applyFinetune(int rawPeriod, int finetune) {
        if (finetune == 0) {
            return rawPeriod;
        }
        int noteIdx = findNearestBaseNote(rawPeriod);
        return noteIdx >= 0 ? FINETUNE_TABLE[finetune][noteIdx] : rawPeriod;
    }

    private static int shiftPeriodSemitones(int currentPeriod, int finetune, int semitones) {
        if (semitones == 0) {
            return currentPeriod;
        }
        int idx = findNearestNoteInTable(FINETUNE_TABLE[finetune], currentPeriod);
        if (idx >= 0) {
            int shifted = Math.min(BASE_PERIODS.length - 1, idx + semitones);
            return FINETUNE_TABLE[finetune][shifted];
        }
        return Math.max(MIN_PERIOD, (int) Math.round(currentPeriod / Math.pow(2.0, semitones / 12.0)));
    }

    private static int findNearestBaseNote(int period) {
        return findNearestNoteInTable(BASE_PERIODS, period);
    }

    private static int findNearestNoteInTable(int[] periodTable, int period) {
        int bestIdx = -1;
        int bestDiff = Integer.MAX_VALUE;
        for (int i = 0; i < periodTable.length; i++) {
            int diff = Math.abs(periodTable[i] - period);
            if (diff < bestDiff) {
                bestDiff = diff;
                bestIdx = i;
            }
        }
        return bestIdx;
    }

    private static int[][] buildFinetuneTable() {
        var table = new int[16][BASE_PERIODS.length];
        for (int f = 0; f < 16; f++) {
            int signed = f <= 7 ? f : f - 16;
            double ratio = Math.pow(2.0, -signed / 96.0);
            for (int n = 0; n < BASE_PERIODS.length; n++) {
                table[f][n] = f == 0 ? BASE_PERIODS[n] : (int) Math.round(BASE_PERIODS[n] * ratio);
            }
        }
        return table;
    }

    private static void validateSampleNumber(int sampleNumber) {
        if (sampleNumber < 1 || sampleNumber > ModModule.SAMPLE_SLOT_COUNT) {
            throw new IllegalArgumentException(
                    "sampleNumber must be in 1.." + ModModule.SAMPLE_SLOT_COUNT + ": " + sampleNumber);
        }
    }

    private boolean isChannelSampleMuted(int sampleNumber) {
        return sampleNumber >= 1
                && sampleNumber <= ModModule.SAMPLE_SLOT_COUNT
                && (mutedSampleMask & (1 << (sampleNumber - 1))) != 0;
    }

    private static short clampS16(double value) {
        int rounded = (int) Math.round(value);
        return (short) Math.clamp(rounded, Short.MIN_VALUE, Short.MAX_VALUE);
    }

    private static final class ChannelState {
        private double leftGain;
        private double rightGain;
        private final double initialLeft;
        private final double initialRight;
        private ModSample sample;
        private int sampleNumber;
        private int finetune;
        private int volume;
        private int period;
        private int targetPeriod;
        private double samplePos;
        private double stepPerFrame;
        private int tonePortaSpeed;
        private int vibratoSpeed;
        private int vibratoDepth;
        private int vibratoPos;
        private int lastSampleOffset;
        private int patternLoopStartRow;
        private int patternLoopCounter;
        private boolean active;
        private boolean hasWrappedLoop;

        ChannelState(double leftGain, double rightGain) {
            this.initialLeft = leftGain;
            this.initialRight = rightGain;
            reset();
        }

        void reset() {
            leftGain = initialLeft;
            rightGain = initialRight;
            sample = null;
            sampleNumber = 0;
            finetune = 0;
            volume = 0;
            period = 0;
            targetPeriod = 0;
            samplePos = 0.0;
            stepPerFrame = 0.0;
            tonePortaSpeed = 0;
            vibratoSpeed = 0;
            vibratoDepth = 0;
            vibratoPos = 0;
            lastSampleOffset = 0;
            patternLoopStartRow = 0;
            patternLoopCounter = 0;
            active = false;
            hasWrappedLoop = false;
        }
    }
}
