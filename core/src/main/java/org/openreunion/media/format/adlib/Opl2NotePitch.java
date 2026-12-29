package org.openreunion.media.format.adlib;

/** Derives YM3812 (OPL2) melodic pitch words and level-scaling register encodings without copied lookup tables. */
final class Opl2NotePitch {
    static final int SILENT_WORD = 0x0000;
    static final int KEY_ON_BIT = 0x2000;
    static final int MIN_PLAYABLE_NOTE = 2;
    static final int MAX_PLAYABLE_NOTE = 97;

    private static final int SEMITONES_PER_OCTAVE = 12;
    private static final int CONCERT_A_SEMITONE_INDEX = 8; // C#4..C5 scale places A4 at index 8
    private static final double CONCERT_A_HZ = 440.0;
    private static final double NOMINAL_OPL2_RATE_HZ = 50_000.0;
    private static final double F_NUMBER_SCALE = 65_536.0 / NOMINAL_OPL2_RATE_HZ;
    private static final int[] SEMITONE_F_NUMBERS = deriveSemitoneFNumbers();

    private Opl2NotePitch() {}

    /**
     * Returns the 16-bit OPL2 key-on/block/F-number word for {@code noteCode} ({@code 2..97}), or {@link #SILENT_WORD}
     * outside that range.
     */
    static int frequencyWordForNote(int noteCode) {
        if (noteCode < MIN_PLAYABLE_NOTE || noteCode > MAX_PLAYABLE_NOTE) {
            return SILENT_WORD;
        }
        int pitchIndex = noteCode - MIN_PLAYABLE_NOTE;
        int octave = pitchIndex / SEMITONES_PER_OCTAVE;
        int semitone = pitchIndex % SEMITONES_PER_OCTAVE;
        return KEY_ON_BIT | (octave << 10) | SEMITONE_F_NUMBERS[semitone];
    }

    /** Adjusts only the low byte of an OPL2 frequency word, wrapping modulo 256 without altering block or key-on. */
    static int slideLowByte(int frequencyWord, int lowByteDelta) {
        return (frequencyWord & 0xFF00) | ((frequencyWord + lowByteDelta) & 0xFF);
    }

    /**
     * Encodes an OPL2 {@code 0x40} KSL/TL register byte, preserving the 6-bit attenuation and swapping KSL codes 1 and
     * 3 (negating the 2-bit key-scale field modulo 4 while leaving 0 and 2 unchanged).
     */
    static int encodeScaledLevelRegister(int rawLevelByte) {
        int kslCode = (rawLevelByte >>> 6) & 0x03;
        int remappedKsl = (4 - kslCode) & 0x03;
        int attenuation = rawLevelByte & 0x3F;
        return (remappedKsl << 6) | attenuation;
    }

    static int semitoneFNumber(int semitoneIndex) {
        return SEMITONE_F_NUMBERS[semitoneIndex];
    }

    private static int[] deriveSemitoneFNumbers() {
        int[] fNumbers = new int[SEMITONES_PER_OCTAVE];
        for (int semitone = 0; semitone < SEMITONES_PER_OCTAVE; semitone++) {
            double hz = CONCERT_A_HZ * Math.pow(2.0, (semitone - CONCERT_A_SEMITONE_INDEX) / 12.0);
            fNumbers[semitone] = (int) Math.round(hz * F_NUMBER_SCALE);
        }
        return fNumbers;
    }
}
