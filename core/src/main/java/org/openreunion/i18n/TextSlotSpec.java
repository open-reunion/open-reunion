package org.openreunion.i18n;

/**
 * Rendering target constraint associated with a localised text key.
 *
 * <p>{@link InGame6x8} entries render on the {@code 320x200} {@code CHARSET1.PIC} bitmap grid and enforce exact box
 * limits across both English CD and Floppy layouts. {@link DesktopUi} entries render via proportional TrueType UI
 * fonts.
 */
public sealed interface TextSlotSpec permits TextSlotSpec.InGame6x8, TextSlotSpec.DesktopUi {

    /** Fixed-cell {@code 6x8} bitmap text slot allowing at most {@code maxChars} columns and {@code maxLines} lines. */
    record InGame6x8(int maxChars, int maxLines) implements TextSlotSpec {
        public InGame6x8 {
            if (maxChars <= 0) {
                throw new IllegalArgumentException("maxChars must be positive: " + maxChars);
            }
            if (maxLines <= 0) {
                throw new IllegalArgumentException("maxLines must be positive: " + maxLines);
            }
        }
    }

    /** Variable-width proportional desktop UI text slot rendered outside the {@code 320x200} bitmap canvas. */
    record DesktopUi() implements TextSlotSpec {}
}
