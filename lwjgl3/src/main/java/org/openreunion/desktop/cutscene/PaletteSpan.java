package org.openreunion.desktop.cutscene;

/** Inclusive range of palette entries ({@code 0..255}) affected by a palette fade. */
public record PaletteSpan(int firstIndex, int lastIndex) {
    /** Number of entries in a classic 256-colour palette. */
    public static final int ENTRY_COUNT = 256;

    /** Entire 256-colour palette ({@code 0..255}). */
    public static final PaletteSpan ALL = new PaletteSpan(0, ENTRY_COUNT - 1);

    /** Non-zero foreground palette entries ({@code 1..255}), leaving index {@code 0} untouched. */
    public static final PaletteSpan NON_ZERO = new PaletteSpan(1, ENTRY_COUNT - 1);

    /** Validates inclusive bounds inside {@code 0..255}. */
    public PaletteSpan {
        if (firstIndex < 0 || lastIndex >= ENTRY_COUNT || firstIndex > lastIndex) {
            throw new IllegalArgumentException("Invalid palette span: [" + firstIndex + ".." + lastIndex + "]");
        }
    }
}
