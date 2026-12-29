package org.openreunion.desktop.cutscene;

import java.util.Objects;

/**
 * Immutable snapshot of the chapter-skip pill and pointer overlay state passed to a {@link CutsceneVisualBackend}
 * during frame presentation.
 */
public record SkipOverlayState(
        SkipPromptKind promptKind,
        double promptAlpha,
        boolean hoveringSkipButton,
        boolean pointerInScene,
        int pointerSceneX,
        int pointerSceneY) {
    /**
     * Validates {@code promptKind} and clamps {@code promptAlpha} into {@code [0.0, 1.0]} (non-finite maps to zero).
     */
    public SkipOverlayState {
        Objects.requireNonNull(promptKind, "promptKind");
        promptAlpha = Double.isFinite(promptAlpha) ? Math.clamp(promptAlpha, 0.0, 1.0) : 0.0;
    }

    /** Returns {@code true} when the skip pill has non-zero opacity and should be drawn. */
    public boolean isVisible() {
        return promptAlpha > 0.0;
    }
}
