package org.openreunion.desktop;

import java.util.Objects;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.VgaDac;

/**
 * Tracks quick {@code 60 Hz} scene and sub-panel palette fades ({@code 5}-tick fade-out followed by {@code 5}-tick
 * fade-in).
 *
 * <p>Retains reusable {@code 64,000}-byte pixel and {@code 768}-byte DAC snapshot buffers so fade-out continues
 * displaying the outgoing clean frame without allocating per frame and without baking software cursors, focus
 * crosshairs, or deferred blocking modals into the outgoing image.
 */
final class SceneFadeTransitionState {
    static final int FADE_OUT_TICKS = 5;
    static final int FADE_IN_TICKS = 5;
    static final int SCENE_START_ROW = 49;
    static final int SCENE_ROW_COUNT = IndexedCanvas.HEIGHT - SCENE_START_ROW;

    /** Active scene-fade phase. */
    enum Phase {
        NONE,
        FADE_OUT,
        FADE_IN
    }

    /** Palette slot range and viewport coverage for a scene or sub-panel fade. */
    enum FadeScope {
        SCENE_VIEWPORT(0x40, 0xFE, false),
        INFO_BUY_PANEL(0x60, 0xF6, false),
        COMMANDERS_PORTRAITS(0x40, 0xCF, false),
        FULL_SCREEN(0x00, 0xFF, true);

        private final int firstSlot;
        private final int lastSlot;
        private final boolean fullScreen;

        FadeScope(int firstSlot, int lastSlot, boolean fullScreen) {
            this.firstSlot = firstSlot;
            this.lastSlot = lastSlot;
            this.fullScreen = fullScreen;
        }

        int firstSlot() {
            return firstSlot;
        }

        int lastSlot() {
            return lastSlot;
        }

        boolean isFullScreen() {
            return fullScreen;
        }

        /** Widens two scopes when distinct updates coalesce on the same tick prior to rendering. */
        FadeScope widen(FadeScope other) {
            Objects.requireNonNull(other, "other");
            if (this == other) {
                return this;
            }
            if (this == FULL_SCREEN || other == FULL_SCREEN) {
                return FULL_SCREEN;
            }
            return SCENE_VIEWPORT;
        }
    }

    /** Compact immutable visual key folded into frame-cache keys. */
    record VisualState(Phase phase, int firstSlot, int lastSlot, int tick) {}

    private static final VisualState IDLE_VISUAL_STATE = new VisualState(Phase.NONE, 0, 0, 0);

    private final byte[] lastCleanPixels = new byte[IndexedCanvas.PIXEL_COUNT];
    private final byte[] lastCleanDac = new byte[VgaDac.ENTRY_COUNT * 3];
    private final byte[] outgoingPixels = new byte[IndexedCanvas.PIXEL_COUNT];
    private final byte[] outgoingDac = new byte[VgaDac.ENTRY_COUNT * 3];

    private boolean hasCleanSnapshot;
    private boolean hasOutgoingSnapshot;
    private Phase phase = Phase.NONE;
    private FadeScope scope = FadeScope.SCENE_VIEWPORT;
    private int tick;
    private double fadeOutStartBrightness = 1.0;
    private boolean renderedSinceStart;

    /** Captures the latest clean (cursor-free, modal-free) framebuffer and 6-bit DAC palette. */
    void captureCleanFrame(IndexedCanvas canvas, VgaDac dac) {
        Objects.requireNonNull(canvas, "canvas");
        Objects.requireNonNull(dac, "dac");
        canvas.copyPixelsTo(lastCleanPixels);
        dac.copySixBitTo(lastCleanDac);
        hasCleanSnapshot = true;
    }

    /** Starts or smoothly chains a palette fade covering {@code requestedScope}. */
    void startFade(FadeScope requestedScope, boolean transitionsEnabled) {
        Objects.requireNonNull(requestedScope, "requestedScope");
        if (!transitionsEnabled) {
            finish();
            return;
        }
        if (phase == Phase.FADE_OUT && tick == 0 && !renderedSinceStart) {
            scope = scope.widen(requestedScope);
            return;
        }
        if (phase == Phase.FADE_IN && tick == 0 && !renderedSinceStart && !hasCleanSnapshot) {
            scope = scope.widen(requestedScope);
            return;
        }
        if (!hasCleanSnapshot) {
            phase = Phase.FADE_IN;
            scope = requestedScope;
            tick = 0;
            fadeOutStartBrightness = 1.0;
            hasOutgoingSnapshot = false;
            renderedSinceStart = false;
            return;
        }
        if (phase == Phase.FADE_OUT) {
            double current = currentBrightness();
            if (current <= 0.0) {
                phase = Phase.FADE_IN;
                scope = requestedScope;
                tick = 0;
                fadeOutStartBrightness = 1.0;
                hasOutgoingSnapshot = false;
                renderedSinceStart = false;
                return;
            }
            fadeOutStartBrightness = current;
        } else {
            fadeOutStartBrightness = phase == Phase.FADE_IN ? currentBrightness() : 1.0;
            System.arraycopy(lastCleanPixels, 0, outgoingPixels, 0, IndexedCanvas.PIXEL_COUNT);
            System.arraycopy(lastCleanDac, 0, outgoingDac, 0, VgaDac.ENTRY_COUNT * 3);
            hasOutgoingSnapshot = true;
        }
        phase = Phase.FADE_OUT;
        scope = requestedScope;
        tick = 0;
        renderedSinceStart = false;
    }

    /** Advances the active fade by one {@code 60 Hz} presentation tick. */
    void advanceOneTick() {
        switch (phase) {
            case NONE -> {}
            case FADE_OUT -> {
                tick++;
                if (tick >= FADE_OUT_TICKS) {
                    phase = Phase.FADE_IN;
                    tick = 0;
                    hasOutgoingSnapshot = false;
                    fadeOutStartBrightness = 1.0;
                    renderedSinceStart = false;
                }
            }
            case FADE_IN -> {
                tick++;
                if (tick >= FADE_IN_TICKS) {
                    finish();
                }
            }
        }
    }

    /** Returns the palette brightness multiplier ({@code 0.0..1.0}) for the current tick. */
    double currentBrightness() {
        return switch (phase) {
            case NONE -> 1.0;
            case FADE_OUT -> fadeOutStartBrightness * (FADE_OUT_TICKS - 1 - tick) / (double) FADE_OUT_TICKS;
            case FADE_IN -> tick / (double) FADE_IN_TICKS;
        };
    }

    /** Records that the current fade phase has been composited at least once. */
    void markRendered() {
        renderedSinceStart = true;
    }

    /** Immediately settles any active fade while keeping {@code lastClean*} valid for subsequent transitions. */
    void finish() {
        phase = Phase.NONE;
        tick = 0;
        hasOutgoingSnapshot = false;
        fadeOutStartBrightness = 1.0;
        renderedSinceStart = false;
    }

    /** Clears both active fade state and cached clean snapshots. */
    void reset() {
        finish();
        hasCleanSnapshot = false;
    }

    Phase phase() {
        return phase;
    }

    FadeScope scope() {
        return scope;
    }

    int tick() {
        return tick;
    }

    boolean isActive() {
        return phase != Phase.NONE;
    }

    boolean isFadeOutActive() {
        return phase == Phase.FADE_OUT;
    }

    boolean hasCleanSnapshot() {
        return hasCleanSnapshot;
    }

    boolean hasOutgoingSnapshot() {
        return hasOutgoingSnapshot;
    }

    byte[] outgoingPixels() {
        return outgoingPixels;
    }

    byte[] outgoingDac() {
        return outgoingDac;
    }

    byte[] lastCleanDac() {
        return lastCleanDac;
    }

    VisualState visualState() {
        if (phase == Phase.NONE) {
            return IDLE_VISUAL_STATE;
        }
        return new VisualState(phase, scope.firstSlot(), scope.lastSlot(), tick);
    }
}
