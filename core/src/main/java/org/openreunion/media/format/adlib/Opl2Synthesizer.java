/*
 * Nuked OPL3 (OPL2 YM3812 melodic 9-channel / 18-operator subset) pure-Java port.
 *
 * Adapted from Nuked OPL3 v1.8:
 * Copyright (C) 2013-2020 Nuke.YKT
 *
 * Open Reunion modifications (LGPL-2.1 Section 2(b)):
 * - 2026-12-12: Ported the YM3812 (OPL2) 9-channel / 18-operator melodic subset
 *   of Nuked OPL3 v1.8 from C to pure Java for Open Reunion.
 * - 2026-12-13: Added optional ~10 ms crossfaded anti-aliased cubic resampling
 *   to caller-selected PCM sample rates.
 *
 * This file is free software; you can redistribute it and/or modify it under the
 * terms of the GNU Lesser General Public License as published by the Free
 * Software Foundation; either version 2.1 of the License, or (at your option)
 * any later version.
 *
 * This file is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A
 * PARTICULAR PURPOSE. See the GNU Lesser General Public License for more
 * details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this program; see Section B of THIRD-PARTY-NOTICES.txt or
 * <https://www.gnu.org/licenses/>.
 *
 * Acknowledgements from upstream Nuked OPL3:
 * - MAME Development Team (Jarek Burczynski, Tatsuyuki Satoh): Feedback and Rhythm part calculation information.
 * - forums.submarine.org.uk (carbon14, opl3): Tremolo and phase generator calculation information.
 * - OPLx decapsulated (Matthew Gambrell, Olli Niemitalo): OPL2 ROMs.
 * - siliconpr0n.org (John McMaster, digshadow): YMF262 and VRC VII decaps and die shots.
 */
package org.openreunion.media.format.adlib;

import java.util.Arrays;

/**
 * Cycle-accurate pure-Java YM3812 (AdLib OPL2) 9-channel 2-operator melodic synthesiser.
 *
 * <p>Emulates decapped OPL2 logsin/exp lookup tables, 2-sample hardware write buffering ({@link #writeRegBuffered}),
 * phase/envelope/KSL/tremolo/vibrato/feedback generators at the native {@code 49,716 Hz} chip clock, and linear default
 * or optional ~10 ms crossfaded anti-aliased cubic resampling to the caller's PCM sample rate with zero per-sample heap
 * allocations. Callers sharing an instance across threads must synchronise externally.
 */
public final class Opl2Synthesizer {
    public static final int NATIVE_SAMPLE_RATE_HZ = 49_716;
    private static final int CHANNEL_COUNT = 9;
    private static final int SLOT_COUNT = 18;
    private static final int WRITE_BUF_SIZE = 1024;
    private static final int WRITE_BUF_DELAY = 2;

    private static final int EG_ATTACK = 0;
    private static final int EG_DECAY = 1;
    private static final int EG_SUSTAIN = 2;
    private static final int EG_RELEASE = 3;

    private static final int[] LOGSIN_ROM = {
        0x859, 0x6c3, 0x607, 0x58b, 0x52e, 0x4e4, 0x4a6, 0x471,
        0x443, 0x41a, 0x3f5, 0x3d3, 0x3b5, 0x398, 0x37e, 0x365,
        0x34e, 0x339, 0x324, 0x311, 0x2ff, 0x2ed, 0x2dc, 0x2cd,
        0x2bd, 0x2af, 0x2a0, 0x293, 0x286, 0x279, 0x26d, 0x261,
        0x256, 0x24b, 0x240, 0x236, 0x22c, 0x222, 0x218, 0x20f,
        0x206, 0x1fd, 0x1f5, 0x1ec, 0x1e4, 0x1dc, 0x1d4, 0x1cd,
        0x1c5, 0x1be, 0x1b7, 0x1b0, 0x1a9, 0x1a2, 0x19b, 0x195,
        0x18f, 0x188, 0x182, 0x17c, 0x177, 0x171, 0x16b, 0x166,
        0x160, 0x15b, 0x155, 0x150, 0x14b, 0x146, 0x141, 0x13c,
        0x137, 0x133, 0x12e, 0x129, 0x125, 0x121, 0x11c, 0x118,
        0x114, 0x10f, 0x10b, 0x107, 0x103, 0x0ff, 0x0fb, 0x0f8,
        0x0f4, 0x0f0, 0x0ec, 0x0e9, 0x0e5, 0x0e2, 0x0de, 0x0db,
        0x0d7, 0x0d4, 0x0d1, 0x0cd, 0x0ca, 0x0c7, 0x0c4, 0x0c1,
        0x0be, 0x0bb, 0x0b8, 0x0b5, 0x0b2, 0x0af, 0x0ac, 0x0a9,
        0x0a7, 0x0a4, 0x0a1, 0x09f, 0x09c, 0x099, 0x097, 0x094,
        0x092, 0x08f, 0x08d, 0x08a, 0x088, 0x086, 0x083, 0x081,
        0x07f, 0x07d, 0x07a, 0x078, 0x076, 0x074, 0x072, 0x070,
        0x06e, 0x06c, 0x06a, 0x068, 0x066, 0x064, 0x062, 0x060,
        0x05e, 0x05c, 0x05b, 0x059, 0x057, 0x055, 0x053, 0x052,
        0x050, 0x04e, 0x04d, 0x04b, 0x04a, 0x048, 0x046, 0x045,
        0x043, 0x042, 0x040, 0x03f, 0x03e, 0x03c, 0x03b, 0x039,
        0x038, 0x037, 0x035, 0x034, 0x033, 0x031, 0x030, 0x02f,
        0x02e, 0x02d, 0x02b, 0x02a, 0x029, 0x028, 0x027, 0x026,
        0x025, 0x024, 0x023, 0x022, 0x021, 0x020, 0x01f, 0x01e,
        0x01d, 0x01c, 0x01b, 0x01a, 0x019, 0x018, 0x017, 0x017,
        0x016, 0x015, 0x014, 0x014, 0x013, 0x012, 0x011, 0x011,
        0x010, 0x00f, 0x00f, 0x00e, 0x00d, 0x00d, 0x00c, 0x00c,
        0x00b, 0x00a, 0x00a, 0x009, 0x009, 0x008, 0x008, 0x007,
        0x007, 0x007, 0x006, 0x006, 0x005, 0x005, 0x005, 0x004,
        0x004, 0x004, 0x003, 0x003, 0x003, 0x002, 0x002, 0x002,
        0x002, 0x001, 0x001, 0x001, 0x001, 0x001, 0x001, 0x001,
        0x000, 0x000, 0x000, 0x000, 0x000, 0x000, 0x000, 0x000
    };

    private static final int[] EXP_ROM = {
        0x7fa, 0x7f5, 0x7ef, 0x7ea, 0x7e4, 0x7df, 0x7da, 0x7d4,
        0x7cf, 0x7c9, 0x7c4, 0x7bf, 0x7b9, 0x7b4, 0x7ae, 0x7a9,
        0x7a4, 0x79f, 0x799, 0x794, 0x78f, 0x78a, 0x784, 0x77f,
        0x77a, 0x775, 0x770, 0x76a, 0x765, 0x760, 0x75b, 0x756,
        0x751, 0x74c, 0x747, 0x742, 0x73d, 0x738, 0x733, 0x72e,
        0x729, 0x724, 0x71f, 0x71a, 0x715, 0x710, 0x70b, 0x706,
        0x702, 0x6fd, 0x6f8, 0x6f3, 0x6ee, 0x6e9, 0x6e5, 0x6e0,
        0x6db, 0x6d6, 0x6d2, 0x6cd, 0x6c8, 0x6c4, 0x6bf, 0x6ba,
        0x6b5, 0x6b1, 0x6ac, 0x6a8, 0x6a3, 0x69e, 0x69a, 0x695,
        0x691, 0x68c, 0x688, 0x683, 0x67f, 0x67a, 0x676, 0x671,
        0x66d, 0x668, 0x664, 0x65f, 0x65b, 0x657, 0x652, 0x64e,
        0x649, 0x645, 0x641, 0x63c, 0x638, 0x634, 0x630, 0x62b,
        0x627, 0x623, 0x61e, 0x61a, 0x616, 0x612, 0x60e, 0x609,
        0x605, 0x601, 0x5fd, 0x5f9, 0x5f5, 0x5f0, 0x5ec, 0x5e8,
        0x5e4, 0x5e0, 0x5dc, 0x5d8, 0x5d4, 0x5d0, 0x5cc, 0x5c8,
        0x5c4, 0x5c0, 0x5bc, 0x5b8, 0x5b4, 0x5b0, 0x5ac, 0x5a8,
        0x5a4, 0x5a0, 0x59c, 0x599, 0x595, 0x591, 0x58d, 0x589,
        0x585, 0x581, 0x57e, 0x57a, 0x576, 0x572, 0x56f, 0x56b,
        0x567, 0x563, 0x560, 0x55c, 0x558, 0x554, 0x551, 0x54d,
        0x549, 0x546, 0x542, 0x53e, 0x53b, 0x537, 0x534, 0x530,
        0x52c, 0x529, 0x525, 0x522, 0x51e, 0x51b, 0x517, 0x514,
        0x510, 0x50c, 0x509, 0x506, 0x502, 0x4ff, 0x4fb, 0x4f8,
        0x4f4, 0x4f1, 0x4ed, 0x4ea, 0x4e7, 0x4e3, 0x4e0, 0x4dc,
        0x4d9, 0x4d6, 0x4d2, 0x4cf, 0x4cc, 0x4c8, 0x4c5, 0x4c2,
        0x4be, 0x4bb, 0x4b8, 0x4b5, 0x4b1, 0x4ae, 0x4ab, 0x4a8,
        0x4a4, 0x4a1, 0x49e, 0x49b, 0x498, 0x494, 0x491, 0x48e,
        0x48b, 0x488, 0x485, 0x482, 0x47e, 0x47b, 0x478, 0x475,
        0x472, 0x46f, 0x46c, 0x469, 0x466, 0x463, 0x460, 0x45d,
        0x45a, 0x457, 0x454, 0x451, 0x44e, 0x44b, 0x448, 0x445,
        0x442, 0x43f, 0x43c, 0x439, 0x436, 0x433, 0x430, 0x42d,
        0x42a, 0x428, 0x425, 0x422, 0x41f, 0x41c, 0x419, 0x416,
        0x414, 0x411, 0x40e, 0x40b, 0x408, 0x406, 0x403, 0x400
    };

    private static final int[] FREQ_MULT = {1, 2, 4, 6, 8, 10, 12, 14, 16, 18, 20, 20, 24, 24, 30, 30};
    private static final int[] KSL_ROM = {0, 32, 40, 45, 48, 51, 53, 55, 56, 58, 59, 60, 61, 62, 63, 64};
    private static final int[] KSL_SHIFT = {8, 1, 2, 0};
    private static final int[][] EG_INC_STEP = {
        {0, 0, 0, 0},
        {1, 0, 0, 0},
        {1, 0, 1, 0},
        {1, 1, 1, 0}
    };
    private static final int[] AD_SLOT = {
        0, 1, 2, 3, 4, 5, -1, -1, 6, 7, 8, 9, 10, 11, -1, -1,
        12, 13, 14, 15, 16, 17, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1
    };
    private static final int[] CH_MOD_SLOT = {0, 1, 2, 6, 7, 8, 12, 13, 14};
    private static final int[] SLOT_TO_CHANNEL = {
        0, 1, 2, 0, 1, 2,
        3, 4, 5, 3, 4, 5,
        6, 7, 8, 6, 7, 8
    };
    private static final boolean[] SLOT_IS_CARRIER = {
        false, false, false, true, true, true,
        false, false, false, true, true, true,
        false, false, false, true, true, true
    };

    // Per-slot state (18 OPL2 operators)
    private final int[] slotOut = new int[SLOT_COUNT];
    private final int[] slotFbMod = new int[SLOT_COUNT];
    private final int[] slotPrOut = new int[SLOT_COUNT];
    private final int[] slotEgRout = new int[SLOT_COUNT];
    private final int[] slotEgOut = new int[SLOT_COUNT];
    private final int[] slotEgGen = new int[SLOT_COUNT];
    private final int[] slotEgKsl = new int[SLOT_COUNT];
    private final boolean[] slotUseTrem = new boolean[SLOT_COUNT];
    private final int[] slotRegVib = new int[SLOT_COUNT];
    private final int[] slotRegType = new int[SLOT_COUNT];
    private final int[] slotRegKsr = new int[SLOT_COUNT];
    private final int[] slotRegMult = new int[SLOT_COUNT];
    private final int[] slotRegKsl = new int[SLOT_COUNT];
    private final int[] slotRegTl = new int[SLOT_COUNT];
    private final int[] slotRegAr = new int[SLOT_COUNT];
    private final int[] slotRegDr = new int[SLOT_COUNT];
    private final int[] slotRegSl = new int[SLOT_COUNT];
    private final int[] slotRegRr = new int[SLOT_COUNT];
    private final int[] slotRegWf = new int[SLOT_COUNT];
    private final boolean[] slotKey = new boolean[SLOT_COUNT];
    private final boolean[] slotPgReset = new boolean[SLOT_COUNT];
    private final int[] slotPgPhase = new int[SLOT_COUNT];
    private final int[] slotPgPhaseOut = new int[SLOT_COUNT];

    // Per-channel state (9 OPL2 melodic channels)
    private final int[] chFNum = new int[CHANNEL_COUNT];
    private final int[] chBlock = new int[CHANNEL_COUNT];
    private final int[] chFb = new int[CHANNEL_COUNT];
    private final int[] chCon = new int[CHANNEL_COUNT];
    private final int[] chKsv = new int[CHANNEL_COUNT];

    // Write delay ring buffer (2 native chip samples spacing matches ISA delay loops)
    private final int[] writeBufReg = new int[WRITE_BUF_SIZE];
    private final int[] writeBufData = new int[WRITE_BUF_SIZE];
    private final long[] writeBufTime = new long[WRITE_BUF_SIZE];

    private int outputSampleRateHz;
    private int timer;
    private long egTimer;
    private int egTimerRem;
    private int egState;
    private int egAdd;
    private int egTimerLo;
    private int nts;
    private int vibPos;
    private int vibShift = 1;
    private int tremolo;
    private int tremoloPos;
    private int tremoloShift = 4;

    private int sampleCnt;
    private int oldSample;
    private int curSample;
    private boolean antiAliasedResamplingEnabled;
    private double aaMixRamp;
    private double aaRampStep;
    private double aaB0;
    private double aaB1;
    private double aaB2;
    private double aaA1;
    private double aaA2;
    private double aaZ1;
    private double aaZ2;
    private double histM1;
    private double hist0;
    private double hist1;
    private double hist2;

    private long writeBufSampleCnt;
    private int writeBufCur;
    private int writeBufLast;
    private long writeBufLastTime;

    /** Creates an OPL2 synthesiser initialised for {@code outputSampleRateHz}. */
    public Opl2Synthesizer(int outputSampleRateHz) {
        reset(outputSampleRateHz);
    }

    public boolean isAntiAliasedResamplingEnabled() {
        return antiAliasedResamplingEnabled;
    }

    /**
     * Controls whether resampling uses a Butterworth anti-aliasing low-pass filter (cutoff {@code min(18.5 kHz, 0.42 *
     * outputSampleRateHz)}) and 4-point Catmull-Rom cubic interpolation ({@code true}) or direct linear interpolation
     * ({@code false}), crossfaded smoothly over ~10 ms on live switches.
     */
    public void setAntiAliasedResamplingEnabled(boolean antiAliasedResamplingEnabled) {
        this.antiAliasedResamplingEnabled = antiAliasedResamplingEnabled;
    }

    /** Resets all OPL2 registers, operators, envelopes, and resampling phase for {@code outputSampleRateHz}. */
    public void reset(int outputSampleRateHz) {
        if (outputSampleRateHz < 8_000 || outputSampleRateHz > 192_000) {
            throw new IllegalArgumentException("outputSampleRateHz out of supported range: " + outputSampleRateHz);
        }
        this.outputSampleRateHz = outputSampleRateHz;

        Arrays.fill(slotOut, 0);
        Arrays.fill(slotFbMod, 0);
        Arrays.fill(slotPrOut, 0);
        Arrays.fill(slotEgRout, 0x1FF);
        Arrays.fill(slotEgOut, 0x1FF);
        Arrays.fill(slotEgGen, EG_RELEASE);
        Arrays.fill(slotEgKsl, 0);
        Arrays.fill(slotUseTrem, false);
        Arrays.fill(slotRegVib, 0);
        Arrays.fill(slotRegType, 0);
        Arrays.fill(slotRegKsr, 0);
        Arrays.fill(slotRegMult, 0);
        Arrays.fill(slotRegKsl, 0);
        Arrays.fill(slotRegTl, 0);
        Arrays.fill(slotRegAr, 0);
        Arrays.fill(slotRegDr, 0);
        Arrays.fill(slotRegSl, 0);
        Arrays.fill(slotRegRr, 0);
        Arrays.fill(slotRegWf, 0);
        Arrays.fill(slotKey, false);
        Arrays.fill(slotPgReset, false);
        Arrays.fill(slotPgPhase, 0);
        Arrays.fill(slotPgPhaseOut, 0);

        Arrays.fill(chFNum, 0);
        Arrays.fill(chBlock, 0);
        Arrays.fill(chFb, 0);
        Arrays.fill(chCon, 0);
        Arrays.fill(chKsv, 0);

        Arrays.fill(writeBufReg, 0);
        Arrays.fill(writeBufData, 0);
        Arrays.fill(writeBufTime, 0L);

        timer = 0;
        egTimer = 0L;
        egTimerRem = 0;
        egState = 0;
        egAdd = 0;
        egTimerLo = 0;
        nts = 0;
        vibPos = 0;
        vibShift = 1;
        tremolo = 0;
        tremoloPos = 0;
        tremoloShift = 4;

        sampleCnt = 0;
        oldSample = 0;
        curSample = 0;
        aaRampStep = 1.0 / Math.max(1.0, outputSampleRateHz / 100.0);
        aaMixRamp = antiAliasedResamplingEnabled ? 1.0 : 0.0;
        aaZ1 = 0.0;
        aaZ2 = 0.0;
        histM1 = 0.0;
        hist0 = 0.0;
        hist1 = 0.0;
        hist2 = 0.0;
        updateAntiAliasCoefficients(outputSampleRateHz);

        writeBufSampleCnt = 0L;
        writeBufCur = 0;
        writeBufLast = 0;
        writeBufLastTime = 0L;
    }

    /** Queues an OPL2 register write with 2-sample minimum hardware delay spacing. */
    public void writeRegBuffered(int reg, int value) {
        int maskedReg = reg & 0xFF;
        int maskedVal = value & 0xFF;
        if ((writeBufReg[writeBufLast] & 0x200) != 0) {
            writeReg(writeBufReg[writeBufLast] & 0xFF, writeBufData[writeBufLast]);
            writeBufCur = (writeBufLast + 1) % WRITE_BUF_SIZE;
            writeBufSampleCnt = writeBufTime[writeBufLast];
        }
        writeBufReg[writeBufLast] = maskedReg | 0x200;
        writeBufData[writeBufLast] = maskedVal;
        long targetTime = Math.max(writeBufLastTime + WRITE_BUF_DELAY, writeBufSampleCnt);
        writeBufTime[writeBufLast] = targetTime;
        writeBufLastTime = targetTime;
        writeBufLast = (writeBufLast + 1) % WRITE_BUF_SIZE;
    }

    /** Applies an OPL2 register write immediately without write-delay buffering. */
    public void writeReg(int reg, int value) {
        int regm = reg & 0xFF;
        int v = value & 0xFF;
        switch (regm & 0xF0) {
            case 0x00 -> {
                if ((regm & 0x0F) == 0x08) {
                    nts = (v >>> 6) & 0x01;
                }
            }
            case 0x20, 0x30 -> {
                int slot = AD_SLOT[regm & 0x1F];
                if (slot >= 0) {
                    slotWrite20(slot, v);
                }
            }
            case 0x40, 0x50 -> {
                int slot = AD_SLOT[regm & 0x1F];
                if (slot >= 0) {
                    slotWrite40(slot, v);
                }
            }
            case 0x60, 0x70 -> {
                int slot = AD_SLOT[regm & 0x1F];
                if (slot >= 0) {
                    slotWrite60(slot, v);
                }
            }
            case 0x80, 0x90 -> {
                int slot = AD_SLOT[regm & 0x1F];
                if (slot >= 0) {
                    slotWrite80(slot, v);
                }
            }
            case 0xE0, 0xF0 -> {
                int slot = AD_SLOT[regm & 0x1F];
                if (slot >= 0) {
                    slotRegWf[slot] = v & 0x03;
                }
            }
            case 0xA0 -> {
                int ch = regm & 0x0F;
                if (ch < CHANNEL_COUNT) {
                    chFNum[ch] = (chFNum[ch] & 0x300) | v;
                    channelUpdateFrequency(ch);
                }
            }
            case 0xB0 -> {
                if (regm == 0xBD) {
                    tremoloShift = (((v >>> 7) ^ 1) << 1) + 2;
                    vibShift = ((v >>> 6) & 0x01) ^ 1;
                } else {
                    int ch = regm & 0x0F;
                    if (ch < CHANNEL_COUNT) {
                        chFNum[ch] = (chFNum[ch] & 0xFF) | ((v & 0x03) << 8);
                        chBlock[ch] = (v >>> 2) & 0x07;
                        channelUpdateFrequency(ch);
                        boolean keyOn = (v & 0x20) != 0;
                        int modSlot = CH_MOD_SLOT[ch];
                        slotKey[modSlot] = keyOn;
                        slotKey[modSlot + 3] = keyOn;
                    }
                }
            }
            case 0xC0 -> {
                int ch = regm & 0x0F;
                if (ch < CHANNEL_COUNT) {
                    chFb[ch] = (v & 0x0E) >>> 1;
                    chCon[ch] = v & 0x01;
                }
            }
            default -> {}
        }
    }

    /** Generates one signed 16-bit mono sample resampled to {@code outputSampleRateHz}. */
    public short generateResampledSample() {
        while (sampleCnt >= outputSampleRateHz) {
            oldSample = curSample;
            curSample = generateNativeSample();
            double filtered = (aaB0 * curSample) + aaZ1;
            aaZ1 = (aaB1 * curSample) - (aaA1 * filtered) + aaZ2;
            aaZ2 = (aaB2 * curSample) - (aaA2 * filtered);
            histM1 = hist0;
            hist0 = hist1;
            hist1 = hist2;
            hist2 = filtered;
            sampleCnt -= outputSampleRateHz;
        }
        if (antiAliasedResamplingEnabled && aaMixRamp < 1.0) {
            aaMixRamp = Math.min(1.0, aaMixRamp + aaRampStep);
        } else if (!antiAliasedResamplingEnabled && aaMixRamp > 0.0) {
            aaMixRamp = Math.max(0.0, aaMixRamp - aaRampStep);
        }
        int interpolated;
        if (!antiAliasedResamplingEnabled && aaMixRamp <= 0.0) {
            interpolated =
                    (int) ((((long) oldSample * (outputSampleRateHz - sampleCnt)) + ((long) curSample * sampleCnt))
                            / outputSampleRateHz);
        } else {
            double linear = (((long) oldSample * (outputSampleRateHz - sampleCnt)) + ((long) curSample * sampleCnt))
                    / (double) outputSampleRateHz;
            double t = (double) sampleCnt / outputSampleRateHz;
            double a = (-0.5 * histM1) + (1.5 * hist0) - (1.5 * hist1) + (0.5 * hist2);
            double b = histM1 - (2.5 * hist0) + (2.0 * hist1) - (0.5 * hist2);
            double c = (-0.5 * histM1) + (0.5 * hist1);
            double cubic = (((((a * t) + b) * t) + c) * t) + hist0;
            interpolated = (int) Math.round(linear + (aaMixRamp * (cubic - linear)));
        }
        sampleCnt += NATIVE_SAMPLE_RATE_HZ;
        return (short) Math.clamp(interpolated, Short.MIN_VALUE, Short.MAX_VALUE);
    }

    private void updateAntiAliasCoefficients(int outputRateHz) {
        double fc = Math.min(18_500.0, 0.42 * outputRateHz);
        double omega = (2.0 * Math.PI * fc) / NATIVE_SAMPLE_RATE_HZ;
        double sinW = Math.sin(omega);
        double cosW = Math.cos(omega);
        double alpha = sinW / Math.sqrt(2.0);
        double a0 = 1.0 + alpha;
        aaB0 = ((1.0 - cosW) * 0.5) / a0;
        aaB1 = (1.0 - cosW) / a0;
        aaB2 = aaB0;
        aaA1 = (-2.0 * cosW) / a0;
        aaA2 = (1.0 - alpha) / a0;
    }

    /** Generates one signed 16-bit mono sample at the native {@code 49,716 Hz} chip rate. */
    short generateNativeSample() {
        for (int s = 0; s < SLOT_COUNT; s++) {
            processSlot(s);
        }

        int mix = 0;
        for (int ch = 0; ch < CHANNEL_COUNT; ch++) {
            int modSlot = CH_MOD_SLOT[ch];
            int carSlot = modSlot + 3;
            int chOut = chCon[ch] == 0 ? slotOut[carSlot] : (slotOut[modSlot] + slotOut[carSlot]);
            mix += (short) chOut;
        }

        if ((timer & 0x3F) == 0x3F) {
            tremoloPos = (tremoloPos + 1) % 210;
        }
        if (tremoloPos < 105) {
            tremolo = tremoloPos >>> tremoloShift;
        } else {
            tremolo = (210 - tremoloPos) >>> tremoloShift;
        }
        if ((timer & 0x3FF) == 0x3FF) {
            vibPos = (vibPos + 1) & 7;
        }
        timer = (timer + 1) & 0xFFFF;

        if (egState != 0) {
            int shift = 0;
            while (shift < 13 && ((egTimer >>> shift) & 1L) == 0L) {
                shift++;
            }
            egAdd = shift > 12 ? 0 : shift + 1;
            egTimerLo = (int) (egTimer & 0x3L);
        }
        if (egTimerRem != 0 || egState != 0) {
            if (egTimer == 0xFFFFFFFFFL) {
                egTimer = 0L;
                egTimerRem = 1;
            } else {
                egTimer++;
                egTimerRem = 0;
            }
        }
        egState ^= 1;

        while ((writeBufReg[writeBufCur] & 0x200) != 0 && writeBufTime[writeBufCur] <= writeBufSampleCnt) {
            int reg = writeBufReg[writeBufCur] & 0xFF;
            writeBufReg[writeBufCur] = reg;
            writeReg(reg, writeBufData[writeBufCur]);
            writeBufCur = (writeBufCur + 1) % WRITE_BUF_SIZE;
        }
        writeBufSampleCnt++;

        return (short) Math.clamp(mix, Short.MIN_VALUE, Short.MAX_VALUE);
    }

    private void processSlot(int slot) {
        int ch = SLOT_TO_CHANNEL[slot];
        if (!SLOT_IS_CARRIER[slot]) {
            if (chFb[ch] != 0) {
                slotFbMod[slot] = (slotPrOut[slot] + slotOut[slot]) >> (0x09 - chFb[ch]);
            } else {
                slotFbMod[slot] = 0;
            }
            slotPrOut[slot] = slotOut[slot];
        }

        envelopeCalc(slot, ch);
        phaseGenerate(slot, ch);

        int modInput;
        if (!SLOT_IS_CARRIER[slot]) {
            modInput = slotFbMod[slot];
        } else {
            modInput = chCon[ch] == 0 ? slotOut[slot - 3] : 0;
        }
        slotOut[slot] = calcWaveform(slotRegWf[slot], slotPgPhaseOut[slot] + modInput, slotEgOut[slot]);
    }

    private void envelopeCalc(int slot, int ch) {
        int trem = slotUseTrem[slot] ? tremolo : 0;
        slotEgOut[slot] =
                slotEgRout[slot] + (slotRegTl[slot] << 2) + (slotEgKsl[slot] >>> KSL_SHIFT[slotRegKsl[slot]]) + trem;

        boolean reset = false;
        int regRate = 0;
        if (slotKey[slot] && slotEgGen[slot] == EG_RELEASE) {
            reset = true;
            regRate = slotRegAr[slot];
        } else {
            switch (slotEgGen[slot]) {
                case EG_ATTACK -> regRate = slotRegAr[slot];
                case EG_DECAY -> regRate = slotRegDr[slot];
                case EG_SUSTAIN -> {
                    if (slotRegType[slot] == 0) {
                        regRate = slotRegRr[slot];
                    }
                }
                case EG_RELEASE -> regRate = slotRegRr[slot];
                default -> {}
            }
        }
        slotPgReset[slot] = reset;

        int ks = chKsv[ch] >>> ((slotRegKsr[slot] ^ 1) << 1);
        int rate = ks + (regRate << 2);
        int rateHi = rate >>> 2;
        int rateLo = rate & 0x03;
        if ((rateHi & 0x10) != 0) {
            rateHi = 0x0F;
        }
        int egShift = rateHi + egAdd;
        int shift = 0;
        if (regRate != 0) {
            if (rateHi < 12) {
                if (egState != 0) {
                    shift = switch (egShift) {
                        case 12 -> 1;
                        case 13 -> (rateLo >>> 1) & 0x01;
                        case 14 -> rateLo & 0x01;
                        default -> 0;
                    };
                }
            } else {
                shift = (rateHi & 0x03) + EG_INC_STEP[rateLo][egTimerLo];
                if ((shift & 0x04) != 0) {
                    shift = 0x03;
                }
                if (shift == 0) {
                    shift = egState;
                }
            }
        }

        int egRout = slotEgRout[slot];
        int egInc = 0;
        boolean egOff = (slotEgRout[slot] & 0x1F8) == 0x1F8;
        if (reset && rateHi == 0x0F) {
            egRout = 0;
        }
        if (slotEgGen[slot] != EG_ATTACK && !reset && egOff) {
            egRout = 0x1FF;
        }

        switch (slotEgGen[slot]) {
            case EG_ATTACK -> {
                if (slotEgRout[slot] == 0) {
                    slotEgGen[slot] = EG_DECAY;
                } else if (slotKey[slot] && shift > 0 && rateHi != 0x0F) {
                    // Arithmetic right shift keeps negative increment while egRout ramps down from 0x1FF to 0.
                    egInc = (~slotEgRout[slot]) >> (4 - shift);
                }
            }
            case EG_DECAY -> {
                if ((slotEgRout[slot] >>> 4) == slotRegSl[slot]) {
                    slotEgGen[slot] = EG_SUSTAIN;
                } else if (!egOff && !reset && shift > 0) {
                    egInc = 1 << (shift - 1);
                }
            }
            case EG_SUSTAIN, EG_RELEASE -> {
                if (!egOff && !reset && shift > 0) {
                    egInc = 1 << (shift - 1);
                }
            }
            default -> {}
        }

        slotEgRout[slot] = (egRout + egInc) & 0x1FF;
        if (reset) {
            slotEgGen[slot] = EG_ATTACK;
        }
        if (!slotKey[slot]) {
            slotEgGen[slot] = EG_RELEASE;
        }
    }

    private void phaseGenerate(int slot, int ch) {
        int fNum = chFNum[ch];
        if (slotRegVib[slot] != 0) {
            int range = (fNum >>> 7) & 7;
            if ((vibPos & 3) == 0) {
                range = 0;
            } else if ((vibPos & 1) != 0) {
                range >>>= 1;
            }
            range >>>= vibShift;
            if ((vibPos & 4) != 0) {
                range = -range;
            }
            fNum = (fNum + range) & 0xFFFF;
        }
        int baseFreq = (fNum << chBlock[ch]) >>> 1;
        int phase = (slotPgPhase[slot] >>> 9) & 0xFFFF;
        if (slotPgReset[slot]) {
            slotPgPhase[slot] = 0;
        }
        slotPgPhase[slot] += (baseFreq * FREQ_MULT[slotRegMult[slot]]) >>> 1;
        slotPgPhaseOut[slot] = phase;
    }

    private void slotWrite20(int slot, int data) {
        slotUseTrem[slot] = ((data >>> 7) & 0x01) != 0;
        slotRegVib[slot] = (data >>> 6) & 0x01;
        slotRegType[slot] = (data >>> 5) & 0x01;
        slotRegKsr[slot] = (data >>> 4) & 0x01;
        slotRegMult[slot] = data & 0x0F;
    }

    private void slotWrite40(int slot, int data) {
        slotRegKsl[slot] = (data >>> 6) & 0x03;
        slotRegTl[slot] = data & 0x3F;
        envelopeUpdateKsl(slot, SLOT_TO_CHANNEL[slot]);
    }

    private void slotWrite60(int slot, int data) {
        slotRegAr[slot] = (data >>> 4) & 0x0F;
        slotRegDr[slot] = data & 0x0F;
    }

    private void slotWrite80(int slot, int data) {
        int sl = (data >>> 4) & 0x0F;
        slotRegSl[slot] = sl == 0x0F ? 0x1F : sl;
        slotRegRr[slot] = data & 0x0F;
    }

    private void channelUpdateFrequency(int ch) {
        chKsv[ch] = (chBlock[ch] << 1) | ((chFNum[ch] >>> (0x09 - nts)) & 0x01);
        int modSlot = CH_MOD_SLOT[ch];
        envelopeUpdateKsl(modSlot, ch);
        envelopeUpdateKsl(modSlot + 3, ch);
    }

    private void envelopeUpdateKsl(int slot, int ch) {
        int ksl = (KSL_ROM[chFNum[ch] >>> 6] << 2) - ((0x08 - chBlock[ch]) << 5);
        slotEgKsl[slot] = Math.max(0, ksl);
    }

    private static int calcExp(int level) {
        int clamped = Math.min(level, 0x1FFF);
        return (EXP_ROM[clamped & 0xFF] << 1) >>> (clamped >>> 8);
    }

    private static int calcWaveform(int wf, int phase, int envelope) {
        int p = phase & 0x3FF;
        int env = envelope << 3;
        return switch (wf & 0x03) {
            case 0 -> {
                int out = (p & 0x100) != 0 ? LOGSIN_ROM[(p & 0xFF) ^ 0xFF] : LOGSIN_ROM[p & 0xFF];
                int val = calcExp(out + env);
                yield (p & 0x200) != 0 ? ~val : val;
            }
            case 1 -> {
                int out;
                if ((p & 0x200) != 0) {
                    out = 0x1000;
                } else if ((p & 0x100) != 0) {
                    out = LOGSIN_ROM[(p & 0xFF) ^ 0xFF];
                } else {
                    out = LOGSIN_ROM[p & 0xFF];
                }
                yield calcExp(out + env);
            }
            case 2 -> {
                int out = (p & 0x100) != 0 ? LOGSIN_ROM[(p & 0xFF) ^ 0xFF] : LOGSIN_ROM[p & 0xFF];
                yield calcExp(out + env);
            }
            case 3 -> {
                int out = (p & 0x100) != 0 ? 0x1000 : LOGSIN_ROM[p & 0xFF];
                yield calcExp(out + env);
            }
            default -> 0;
        };
    }
}
