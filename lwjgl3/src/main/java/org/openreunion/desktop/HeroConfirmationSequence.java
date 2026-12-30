package org.openreunion.desktop;

import java.util.Objects;
import org.openreunion.model.HeroId;

/**
 * Tracks the hero confirmation splash and optional classic white-flash reveal sequence at {@code 60 Hz}.
 *
 * <p>The fast static splash holds {@code HERO1/2.PIC} for {@code 120} ticks without blocking campaign music. The
 * classic sequence reproduces Original DOS {@code Title::HeroSelect} pacing calibrated to {@code 60 Hz}: fading
 * {@code CHOISE.PIC} to white (keeping slot {@code 0} black), loading {@code HERO1/2.PIC} behind white, revealing it,
 * holding in FM mode for {@code SELECT2.SMP}, fading {@code 0..255} to black, and fading the Command Room in from black
 * over {@code 5} ticks.
 */
final class HeroConfirmationSequence {
    static final int FADE_TO_WHITE_TICKS = 86;
    static final int FM_FADE_TO_WHITE_TOTAL_TICKS = 98;
    static final int WHITE_HOLD_TICKS = 120;
    static final int FADE_FROM_WHITE_TICKS = 129;
    static final int FM_PORTRAIT_HOLD_TICKS = 105;
    static final int FADE_TO_BLACK_TICKS = 103;
    static final int COMMAND_ROOM_FADE_IN_TICKS = 5;

    /** Lifecycle phase of the hero confirmation transition. */
    enum Phase {
        NONE,
        STATIC_SPLASH,
        FADE_TO_WHITE,
        WHITE_HOLD,
        FADE_FROM_WHITE,
        PORTRAIT_HOLD,
        FADE_TO_BLACK,
        COMMAND_ROOM_FADE_IN
    }

    /** One-shot audio transition cue emitted on phase boundaries during FM-mode classic playback. */
    enum AudioCue {
        NONE,
        PLAY_SELECT_TWO,
        PLAY_SELECT_THREE,
        STOP_SELECT_SFX
    }

    /** Immutable snapshot of rendered hero transition state for frame cache invalidation. */
    record VisualState(HeroId hero, Phase phase, int tick) {}

    private HeroId hero;
    private Phase phase = Phase.NONE;
    private int phaseTick;
    private int staticFramesRemaining;
    private boolean fmAudioMode;

    void startStatic(HeroId hero, int frames) {
        this.hero = Objects.requireNonNull(hero, "hero");
        this.phase = Phase.STATIC_SPLASH;
        this.phaseTick = 0;
        this.staticFramesRemaining = Math.max(1, frames);
        this.fmAudioMode = false;
    }

    void startClassic(HeroId hero, boolean fmAudioMode) {
        this.hero = Objects.requireNonNull(hero, "hero");
        this.phase = Phase.FADE_TO_WHITE;
        this.phaseTick = 0;
        this.staticFramesRemaining = 0;
        this.fmAudioMode = fmAudioMode;
    }

    void clear() {
        this.hero = null;
        this.phase = Phase.NONE;
        this.phaseTick = 0;
        this.staticFramesRemaining = 0;
        this.fmAudioMode = false;
    }

    /** Advances one {@code 60 Hz} presentation tick and returns any audio cue triggered on a phase boundary. */
    AudioCue advanceOneTick() {
        return switch (phase) {
            case NONE -> AudioCue.NONE;
            case STATIC_SPLASH -> {
                staticFramesRemaining--;
                if (staticFramesRemaining <= 0) {
                    clear();
                }
                yield AudioCue.NONE;
            }
            case FADE_TO_WHITE -> {
                phaseTick++;
                int phaseLength = fmAudioMode ? FM_FADE_TO_WHITE_TOTAL_TICKS : FADE_TO_WHITE_TICKS;
                if (phaseTick >= phaseLength) {
                    phase = Phase.WHITE_HOLD;
                    phaseTick = 0;
                    yield fmAudioMode ? AudioCue.PLAY_SELECT_TWO : AudioCue.NONE;
                }
                yield AudioCue.NONE;
            }
            case WHITE_HOLD -> {
                phaseTick++;
                if (phaseTick >= WHITE_HOLD_TICKS) {
                    phase = Phase.FADE_FROM_WHITE;
                    phaseTick = 0;
                }
                yield AudioCue.NONE;
            }
            case FADE_FROM_WHITE -> {
                phaseTick++;
                if (phaseTick >= FADE_FROM_WHITE_TICKS) {
                    if (fmAudioMode) {
                        phase = Phase.PORTRAIT_HOLD;
                        phaseTick = 0;
                        yield AudioCue.NONE;
                    }
                    phase = Phase.FADE_TO_BLACK;
                    phaseTick = 0;
                }
                yield AudioCue.NONE;
            }
            case PORTRAIT_HOLD -> {
                phaseTick++;
                if (phaseTick >= FM_PORTRAIT_HOLD_TICKS) {
                    phase = Phase.FADE_TO_BLACK;
                    phaseTick = 0;
                    yield fmAudioMode ? AudioCue.PLAY_SELECT_THREE : AudioCue.NONE;
                }
                yield AudioCue.NONE;
            }
            case FADE_TO_BLACK -> {
                phaseTick++;
                if (phaseTick >= FADE_TO_BLACK_TICKS) {
                    boolean stopSelect = fmAudioMode;
                    phase = Phase.COMMAND_ROOM_FADE_IN;
                    phaseTick = 1;
                    fmAudioMode = false;
                    yield stopSelect ? AudioCue.STOP_SELECT_SFX : AudioCue.NONE;
                }
                yield AudioCue.NONE;
            }
            case COMMAND_ROOM_FADE_IN -> {
                phaseTick++;
                if (phaseTick >= COMMAND_ROOM_FADE_IN_TICKS) {
                    clear();
                }
                yield AudioCue.NONE;
            }
        };
    }

    HeroId activeSplashHero() {
        return switch (phase) {
            case NONE, COMMAND_ROOM_FADE_IN -> null;
            case STATIC_SPLASH, FADE_TO_WHITE, WHITE_HOLD, FADE_FROM_WHITE, PORTRAIT_HOLD, FADE_TO_BLACK -> hero;
        };
    }

    int staticFramesRemaining() {
        return staticFramesRemaining;
    }

    boolean isBlockingCampaignMusic() {
        return switch (phase) {
            case FADE_TO_WHITE, WHITE_HOLD, FADE_FROM_WHITE, PORTRAIT_HOLD, FADE_TO_BLACK -> true;
            case NONE, STATIC_SPLASH, COMMAND_ROOM_FADE_IN -> false;
        };
    }

    boolean isCommandRoomFadeInActive() {
        return phase == Phase.COMMAND_ROOM_FADE_IN;
    }

    int commandRoomFadeInTick() {
        return phase == Phase.COMMAND_ROOM_FADE_IN ? Math.clamp(phaseTick, 1, COMMAND_ROOM_FADE_IN_TICKS) : 0;
    }

    Phase phase() {
        return phase;
    }

    int phaseTick() {
        return phaseTick;
    }

    boolean fmAudioMode() {
        return fmAudioMode;
    }

    double fadeToWhiteWhiteness() {
        if (phase != Phase.FADE_TO_WHITE) {
            return 0.0;
        }
        return Math.clamp(phaseTick / (double) (FADE_TO_WHITE_TICKS - 1), 0.0, 1.0);
    }

    double phaseProgress() {
        int duration = switch (phase) {
            case FADE_TO_WHITE -> FADE_TO_WHITE_TICKS;
            case WHITE_HOLD -> WHITE_HOLD_TICKS;
            case FADE_FROM_WHITE -> FADE_FROM_WHITE_TICKS;
            case PORTRAIT_HOLD -> FM_PORTRAIT_HOLD_TICKS;
            case FADE_TO_BLACK -> FADE_TO_BLACK_TICKS;
            case COMMAND_ROOM_FADE_IN -> COMMAND_ROOM_FADE_IN_TICKS;
            case NONE, STATIC_SPLASH -> 1;
        };
        if (duration <= 1) {
            return 1.0;
        }
        return Math.clamp(phaseTick / (double) (duration - 1), 0.0, 1.0);
    }

    VisualState visualState() {
        return new VisualState(hero, phase, phase == Phase.STATIC_SPLASH ? 0 : phaseTick);
    }
}
