package org.openreunion.media.format.adlib;

/** Immutable 2-operator YM3812 (OPL2) instrument patch decoded from an {@link AdlibTune} instrument slot. */
record FmInstrument(OperatorParameters carrier, OperatorParameters modulator, int feedbackConnection, int fineDetune) {

    /** Returns {@code true} when the channel uses additive synthesis (connection bit 0 set). */
    boolean isAdditive() {
        return (feedbackConnection & 1) != 0;
    }

    static FmInstrument fromTune(AdlibTune tune, int instrumentIndex) {
        OperatorParameters carrier = new OperatorParameters(
                tune.instrumentByte(instrumentIndex, 0),
                tune.instrumentByte(instrumentIndex, 2),
                tune.instrumentByte(instrumentIndex, 4),
                tune.instrumentByte(instrumentIndex, 6),
                tune.instrumentByte(instrumentIndex, 9));
        OperatorParameters modulator = new OperatorParameters(
                tune.instrumentByte(instrumentIndex, 1),
                tune.instrumentByte(instrumentIndex, 3),
                tune.instrumentByte(instrumentIndex, 5),
                tune.instrumentByte(instrumentIndex, 7),
                tune.instrumentByte(instrumentIndex, 10));
        int feedbackConnection = tune.instrumentByte(instrumentIndex, 8);
        int fineDetune = (tune.instrumentByte(instrumentIndex, 11) & 0xF0) >>> 4;
        return new FmInstrument(carrier, modulator, feedbackConnection, fineDetune);
    }

    /** Raw register bytes for one OPL2 operator slot. */
    record OperatorParameters(
            int characteristics, int outputLevel, int attackDecay, int sustainRelease, int waveform) {}
}
