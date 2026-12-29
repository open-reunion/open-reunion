package org.openreunion.desktop;

/** Ordered visual stages for the full-screen {@code VICTORY_ENDING} sequence. */
enum VictoryStage {
    TX1(140),
    TX2(300),
    PAL1(100),
    ANIM1(85),
    RETURN(240),
    TX3(220),
    EARTH(280),
    END(280),
    TX4(250),
    TX5(290),
    CREDITS_SCROLL(800),
    COMPLETED(0);

    private final int lastTick;

    VictoryStage(int lastTick) {
        this.lastTick = lastTick;
    }

    int lastTick() {
        return lastTick;
    }
}
