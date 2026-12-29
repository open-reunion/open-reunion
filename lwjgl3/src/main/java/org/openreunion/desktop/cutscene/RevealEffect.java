package org.openreunion.desktop.cutscene;

/** Visual transition used when revealing a staged still image or Mode 12h slide. */
public sealed interface RevealEffect
        permits RevealEffect.InstantCut, RevealEffect.FadeFromBlack, RevealEffect.FlashReveal {
    /** Commits the target palette immediately without an intermediate fade. */
    InstantCut INSTANT_CUT = new InstantCut();

    /** Reveals with a quick fade-in followed by a half-white flash settling back into the target palette. */
    FlashReveal FLASH_REVEAL = new FlashReveal();

    /** Creates a fade-in from black lasting {@code retraces} vertical retraces. */
    static FadeFromBlack fadeFromBlack(int retraces) {
        return new FadeFromBlack(retraces);
    }

    /** Immediate palette commit without fading. */
    record InstantCut() implements RevealEffect {}

    /** Linear fade from black into the target palette over {@code retraces} vertical retraces. */
    record FadeFromBlack(int retraces) implements RevealEffect {
        public FadeFromBlack {
            if (retraces < 1) {
                throw new IllegalArgumentException("fadeFromBlack retraces must be positive: " + retraces);
            }
        }
    }

    /** Dramatic flash reveal (5-retrace fade from black, 5-retrace half-white pulse, 10-retrace settle to palette). */
    record FlashReveal() implements RevealEffect {}
}
