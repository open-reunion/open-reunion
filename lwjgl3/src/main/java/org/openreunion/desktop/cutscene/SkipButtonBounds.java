package org.openreunion.desktop.cutscene;

import java.util.Objects;

/**
 * Inclusive scene-space bounding rectangle and integer pixel scale for the top-right chapter-skip pill.
 *
 * <p>Uses {@code 1x} scale on classic Mode 13h ({@code 320x200}) and {@code 2x} scale on classic Mode 12h
 * ({@code 640x480}).
 */
public record SkipButtonBounds(int minX, int maxX, int minY, int maxY, int scale) {
    private static final int PADDING_X_1X = 4;
    private static final int PADDING_Y_1X = 3;
    private static final int MARGIN_1X = 6;
    private static final int CLASSIC_MODE13_WIDTH = 320;
    private static final int CLASSIC_MODE12_WIDTH = 640;
    private static final int CLASSIC_GLYPH_WIDTH = 6;
    private static final int CLASSIC_GLYPH_HEIGHT = 8;

    /** Validates positive scale and ordered inclusive rectangle coordinates. */
    public SkipButtonBounds {
        if (scale < 1) {
            throw new IllegalArgumentException("scale must be positive: " + scale);
        }
        if (minX > maxX || minY > maxY) {
            throw new IllegalArgumentException(
                    "Invalid bounds: [" + minX + ".." + maxX + ", " + minY + ".." + maxY + "]");
        }
    }

    /** Returns {@code true} when scene coordinate {@code (x, y)} lies inside this inclusive rectangle. */
    public boolean contains(int x, int y) {
        return x >= minX && x <= maxX && y >= minY && y <= maxY;
    }

    /**
     * Computes the top-right skip pill bounds for {@code promptKind} using its default English label length in Mode 13h
     * ({@code false}) or Mode 12h ({@code true}).
     */
    public static SkipButtonBounds forPrompt(boolean mode12, SkipPromptKind promptKind) {
        Objects.requireNonNull(promptKind, "promptKind");
        return forLabelLength(mode12, promptKind.defaultLabelLength());
    }

    /** Computes the top-right skip pill bounds for a pre-normalised label length in Mode 13h or Mode 12h. */
    public static SkipButtonBounds forLabelLength(boolean mode12, int labelCharCount) {
        if (labelCharCount < 0) {
            throw new IllegalArgumentException("labelCharCount must be non-negative: " + labelCharCount);
        }
        int scale = mode12 ? 2 : 1;
        int sceneW = mode12 ? CLASSIC_MODE12_WIDTH : CLASSIC_MODE13_WIDTH;
        int labelW = labelCharCount * CLASSIC_GLYPH_WIDTH;
        int boxW = (labelW + (PADDING_X_1X * 2)) * scale;
        int boxH = (CLASSIC_GLYPH_HEIGHT + (PADDING_Y_1X * 2)) * scale;
        int margin = MARGIN_1X * scale;
        int minX = sceneW - margin - boxW;
        int minY = margin;
        return new SkipButtonBounds(minX, minX + boxW - 1, minY, minY + boxH - 1, scale);
    }
}
