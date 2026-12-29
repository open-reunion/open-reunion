package org.openreunion.desktop.cutscene;

/** Palette interpolation direction applied to a {@link PaletteSpan} during a fade event. */
public enum PaletteTransitionKind {
    TO_BLACK,
    FROM_BLACK,
    TO_WHITE,
    TO_HALF_WHITE,
    HALF_WHITE_TO_PALETTE,
    WHITE_TO_PALETTE
}
