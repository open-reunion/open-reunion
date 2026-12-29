package org.openreunion.ui.screen.toolbar;

import java.util.Optional;

/**
 * Pure 320x32 top toolbar hit resolver for in-game scenes.
 *
 * <p>Hit testing accepts {@code y in 0..32} (including the 1-pixel shared bottom border {@code y=32}) and divides
 * {@code x in 0..287} into six {@code 48px} slots; {@code x in 288..319} maps to page toggle when slot 7 is non-empty
 * ({@code page2Available == true}).
 */
public final class ScreenToolbar {
    public static final int SCENE_WIDTH = 320;
    public static final int HIT_MAX_Y = 32;
    public static final int CELL_WIDTH = 48;
    public static final int PAGE_ARROW_MIN_X = 288;

    private ScreenToolbar() {}

    /** Result of hitting the active 320x32 top toolbar strip. */
    public sealed interface ToolbarHit permits ToolbarHit.Slot, ToolbarHit.PageToggle {
        /** One of the visible toolbar cells mapped to logical slots {@code 1..12}. */
        record Slot(int slotIndex) implements ToolbarHit {
            public Slot {
                if (slotIndex < 1 || slotIndex > 12) {
                    throw new IllegalArgumentException("Toolbar slotIndex must be in 1..12: " + slotIndex);
                }
            }
        }

        /** Page-flip arrow at {@code x in 288..319} when second-page slots are enabled. */
        record PageToggle() implements ToolbarHit {}
    }

    /** Resolves {@code (sceneX, sceneY)} against the 320x32 toolbar and bottom border row {@code y=32}. */
    public static Optional<ToolbarHit> hitTest(int sceneX, int sceneY, int page, boolean page2Available) {
        if (sceneX < 0 || sceneX >= SCENE_WIDTH || sceneY < 0 || sceneY > HIT_MAX_Y) {
            return Optional.empty();
        }
        if (sceneX >= PAGE_ARROW_MIN_X) {
            return page2Available ? Optional.of(new ToolbarHit.PageToggle()) : Optional.empty();
        }
        int cell = sceneX / CELL_WIDTH;
        int baseSlot = (page == 2 && page2Available) ? 7 : 1;
        return Optional.of(new ToolbarHit.Slot(baseSlot + cell));
    }
}
