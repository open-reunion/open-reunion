package org.openreunion.media.format.adlib;

/**
 * Exact rational accumulator emitting sequencer ticks at {@code PIT_HZ / BIOS_TICK_DIVISOR} (~18.2065 Hz) relative to
 * an arbitrary PCM sample rate.
 */
final class PitTickClock {
    private final long periodNumerator;
    private long accumulator;

    PitTickClock(int outputSampleRateHz) {
        this.periodNumerator = AdlibMusicPlayer.BIOS_TICK_DIVISOR * outputSampleRateHz;
    }

    boolean advanceSample() {
        accumulator += AdlibMusicPlayer.PIT_HZ;
        if (accumulator >= periodNumerator) {
            accumulator -= periodNumerator;
            return true;
        }
        return false;
    }

    void reset() {
        accumulator = 0L;
    }
}
