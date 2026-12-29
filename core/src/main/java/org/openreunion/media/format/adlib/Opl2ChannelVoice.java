package org.openreunion.media.format.adlib;

/** Mutable per-channel voice state and YM3812 (OPL2) register writer for one of the 9 melodic channels. */
final class Opl2ChannelVoice {
    private static final int UNLOADED_INSTRUMENT = -1;
    private static final int CHANNELS_PER_BANK = 3;
    private static final int BANK_REGISTER_STRIDE = 8;
    private static final int CARRIER_SLOT_DELTA = 3;

    private static final int REG_CHARACTERISTICS = 0x20;
    private static final int REG_KSL_TL = 0x40;
    private static final int REG_ATTACK_DECAY = 0x60;
    private static final int REG_SUSTAIN_RELEASE = 0x80;
    private static final int REG_FNUM_LO = 0xA0;
    private static final int REG_KEY_BLOCK_FNUM_HI = 0xB0;
    private static final int REG_FEEDBACK_CONNECTION = 0xC0;
    private static final int REG_WAVEFORM = 0xE0;

    private final int channelIndex;
    private final int modulatorSlotOffset;
    private final int carrierSlotOffset;

    private int loadedInstrumentIndex = UNLOADED_INSTRUMENT;
    private FmInstrument loadedInstrument;
    private int frequencyWord;
    private boolean frequencyPending = true;
    private int carrierLevel;
    private int modulatorLevel;
    private boolean carrierLevelPending = true;
    private boolean modulatorLevelPending = true;
    private int fineDetune;

    Opl2ChannelVoice(int channelIndex) {
        this.channelIndex = channelIndex;
        int bankBase = ((channelIndex / CHANNELS_PER_BANK) * BANK_REGISTER_STRIDE) + (channelIndex % CHANNELS_PER_BANK);
        this.modulatorSlotOffset = bankBase;
        this.carrierSlotOffset = bankBase + CARRIER_SLOT_DELTA;
    }

    void resetToSilentState() {
        loadedInstrumentIndex = UNLOADED_INSTRUMENT;
        loadedInstrument = null;
        frequencyWord = 0;
        frequencyPending = true;
        carrierLevel = 0;
        modulatorLevel = 0;
        carrierLevelPending = true;
        modulatorLevelPending = true;
        fineDetune = 0;
    }

    void keyOff(Opl2Synthesizer synth) {
        synth.writeRegBuffered(REG_KEY_BLOCK_FNUM_HI + channelIndex, 0x00);
    }

    void loadInstrument(int instrumentIndex, FmInstrument patch, Opl2Synthesizer synth) {
        if (loadedInstrumentIndex == instrumentIndex) {
            return;
        }
        loadedInstrumentIndex = instrumentIndex;
        loadedInstrument = patch;

        // Buffered OPL2 writes are spaced by 2 native chip samples, so write order is part of the onset timing.
        keyOff(synth);
        synth.writeRegBuffered(REG_FEEDBACK_CONNECTION + channelIndex, patch.feedbackConnection());
        synth.writeRegBuffered(
                REG_CHARACTERISTICS + carrierSlotOffset, patch.carrier().characteristics());
        synth.writeRegBuffered(
                REG_CHARACTERISTICS + modulatorSlotOffset, patch.modulator().characteristics());
        synth.writeRegBuffered(
                REG_ATTACK_DECAY + carrierSlotOffset, patch.carrier().attackDecay());
        synth.writeRegBuffered(
                REG_ATTACK_DECAY + modulatorSlotOffset, patch.modulator().attackDecay());
        synth.writeRegBuffered(
                REG_SUSTAIN_RELEASE + carrierSlotOffset, patch.carrier().sustainRelease());
        synth.writeRegBuffered(
                REG_SUSTAIN_RELEASE + modulatorSlotOffset, patch.modulator().sustainRelease());
        synth.writeRegBuffered(REG_WAVEFORM + carrierSlotOffset, patch.carrier().waveform());
        synth.writeRegBuffered(
                REG_WAVEFORM + modulatorSlotOffset, patch.modulator().waveform());
        synth.writeRegBuffered(REG_KSL_TL + carrierSlotOffset, patch.carrier().outputLevel());
        synth.writeRegBuffered(
                REG_KSL_TL + modulatorSlotOffset, patch.modulator().outputLevel());

        carrierLevel = patch.carrier().outputLevel();
        carrierLevelPending = true;
        modulatorLevel = patch.modulator().outputLevel();
        modulatorLevelPending = true;
        fineDetune = patch.fineDetune();
    }

    void triggerPitch(int pitchWord, Opl2Synthesizer synth) {
        keyOff(synth);
        frequencyWord = pitchWord;
        frequencyPending = true;
    }

    void silenceChannel(Opl2Synthesizer synth) {
        keyOff(synth);
        frequencyWord = 0;
        frequencyPending = true;
    }

    void slidePitchLowByte(int lowByteDelta) {
        frequencyWord = Opl2NotePitch.slideLowByte(frequencyWord, lowByteDelta);
        frequencyPending = true;
    }

    void setCarrierLevel(int levelByte) {
        carrierLevel = levelByte;
        carrierLevelPending = true;
    }

    void setModulatorLevel(int levelByte) {
        modulatorLevel = levelByte;
        modulatorLevelPending = true;
    }

    void setCombinedLevel(int levelByte) {
        setCarrierLevel(levelByte);
        if (isAdditive()) {
            setModulatorLevel(levelByte);
        }
    }

    void commitPendingRegisters(Opl2Synthesizer synth) {
        if (fineDetune != 0 || frequencyPending) {
            frequencyPending = false;
            synth.writeRegBuffered(REG_FNUM_LO + channelIndex, (frequencyWord + fineDetune) & 0xFF);
            synth.writeRegBuffered(REG_KEY_BLOCK_FNUM_HI + channelIndex, (frequencyWord >>> 8) & 0xFF);
        }
        if (carrierLevelPending) {
            carrierLevelPending = false;
            synth.writeRegBuffered(
                    REG_KSL_TL + carrierSlotOffset, Opl2NotePitch.encodeScaledLevelRegister(carrierLevel));
        }
        if (modulatorLevelPending) {
            modulatorLevelPending = false;
            int levelValue = isAdditive() ? Opl2NotePitch.encodeScaledLevelRegister(modulatorLevel) : modulatorLevel;
            synth.writeRegBuffered(REG_KSL_TL + modulatorSlotOffset, levelValue);
        }
    }

    private boolean isAdditive() {
        return loadedInstrument != null && loadedInstrument.isAdditive();
    }
}
