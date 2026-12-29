package org.openreunion.desktop.cutscene.classic;

import java.util.Objects;
import org.openreunion.desktop.cutscene.SkipButtonBounds;
import org.openreunion.desktop.cutscene.SkipPromptKind;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.UiScreenPictureAsset;
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.Mode12Canvas;

/**
 * Pre-upload CPU RGBA8888 overlay rendering the top-right chapter-skip pill using {@code CHARSET1.PIC} glyphs and the
 * luma-mapped {@code ICONMAIN.PIC} cursor without mutating VGA DAC entries.
 */
final class OpeningIntroOverlay {
    private static final int CURSOR_SIZE = 11;
    static final int PADDING_X_1X = 4;
    static final int PADDING_Y_1X = 3;
    private static final int CURSOR_SRC_X = 144;
    private static final int CURSOR_SRC_Y = 1;

    private final CharsetGlyphSheet charset;
    private final int[] cursorLuma11x11 = new int[CURSOR_SIZE * CURSOR_SIZE];
    private TextCatalogue textCatalogue;

    OpeningIntroOverlay(MediaRoleRepository repo, AdmittedMediaSet mediaSet, TextCatalogue textCatalogue) {
        this(
                Objects.requireNonNull(repo, "repo").readCharsetSheet(Objects.requireNonNull(mediaSet, "mediaSet")),
                repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.ICON_MAIN),
                textCatalogue);
    }

    OpeningIntroOverlay(CharsetGlyphSheet charset, IndexedPicture iconMain) {
        this(charset, iconMain, TextCatalogue.keyEcho());
    }

    OpeningIntroOverlay(CharsetGlyphSheet charset, IndexedPicture iconMain, TextCatalogue textCatalogue) {
        this.charset = Objects.requireNonNull(charset, "charset");
        this.textCatalogue = Objects.requireNonNull(textCatalogue, "textCatalogue");
        Objects.requireNonNull(iconMain, "iconMain");
        byte[] rawPal = iconMain.rawPaletteBytes();
        for (int dy = 0; dy < CURSOR_SIZE; dy++) {
            for (int dx = 0; dx < CURSOR_SIZE; dx++) {
                int raw = iconMain.indexAt(CURSOR_SRC_X + dx, CURSOR_SRC_Y + dy);
                if (raw == 0) {
                    cursorLuma11x11[(dy * CURSOR_SIZE) + dx] = -1;
                    continue;
                }
                int palBase = raw * 3;
                int r6 = Byte.toUnsignedInt(rawPal[palBase]) >>> 2;
                int g6 = Byte.toUnsignedInt(rawPal[palBase + 1]) >>> 2;
                int b6 = Byte.toUnsignedInt(rawPal[palBase + 2]) >>> 2;
                int r8 = (r6 << 2) | (r6 >>> 4);
                int g8 = (g6 << 2) | (g6 >>> 4);
                int b8 = (b6 << 2) | (b6 >>> 4);
                cursorLuma11x11[(dy * CURSOR_SIZE) + dx] = ((299 * r8) + (587 * g8) + (114 * b8)) / 1000;
            }
        }
    }

    /** Updates the catalogue used to resolve chapter-skip pill labels on subsequent frames. */
    void setTextCatalogue(TextCatalogue textCatalogue) {
        this.textCatalogue = Objects.requireNonNull(textCatalogue, "textCatalogue");
    }

    /** Returns the normalised character count of {@code promptKind}'s label for the active charset layout. */
    int normalisedLabelLength(SkipPromptKind promptKind) {
        Objects.requireNonNull(promptKind, "promptKind");
        return CharsetBlitter.normaliseUnicodeForSheet(promptKind.label(textCatalogue), charset.compactCdLayout())
                .length();
    }

    /** Blends the active skip pill and pointer cursor into the staged RGBA8888 frame before GPU upload. */
    void blendOntoRgba(
            byte[] rgba,
            int width,
            int height,
            SkipPromptKind promptKind,
            double promptAlpha,
            boolean hoveringSkip,
            boolean showPointer,
            int pointerX,
            int pointerY) {
        Objects.requireNonNull(promptKind, "promptKind");
        double alpha = Double.isFinite(promptAlpha) ? Math.clamp(promptAlpha, 0.0, 1.0) : 0.0;
        if (alpha <= 0.0) {
            return;
        }
        boolean mode12 = width == Mode12Canvas.WIDTH && height == Mode12Canvas.HEIGHT;
        String normalisedLabel =
                CharsetBlitter.normaliseUnicodeForSheet(promptKind.label(textCatalogue), charset.compactCdLayout());
        SkipButtonBounds bounds = boundsForLabel(mode12, normalisedLabel);
        blendPill(rgba, width, height, bounds, normalisedLabel, alpha, hoveringSkip);

        if (showPointer) {
            int scale = bounds.scale();
            for (int dy = 0; dy < CURSOR_SIZE; dy++) {
                for (int dx = 0; dx < CURSOR_SIZE; dx++) {
                    int luma = cursorLuma11x11[(dy * CURSOR_SIZE) + dx];
                    if (luma < 0) {
                        continue;
                    }
                    for (int sy = 0; sy < scale; sy++) {
                        for (int sx = 0; sx < scale; sx++) {
                            blendPixel(
                                    rgba,
                                    width,
                                    height,
                                    pointerX + (dx * scale) + sx,
                                    pointerY + (dy * scale) + sy,
                                    luma,
                                    luma,
                                    luma,
                                    alpha);
                        }
                    }
                }
            }
        }
    }

    private void blendPill(
            byte[] rgba, int width, int height, SkipButtonBounds bounds, String label, double alpha, boolean hovering) {
        int scale = bounds.scale();
        double bgAlpha = alpha * (hovering ? 0.78 : 0.64);
        int bgR = hovering ? 22 : 12;
        int bgG = hovering ? 30 : 16;
        int bgB = hovering ? 44 : 24;
        int borderR = hovering ? 198 : 112;
        int borderG = hovering ? 216 : 128;
        int borderB = hovering ? 236 : 148;
        double borderAlpha = alpha * (hovering ? 0.92 : 0.74);

        for (int y = bounds.minY(); y <= bounds.maxY(); y++) {
            for (int x = bounds.minX(); x <= bounds.maxX(); x++) {
                boolean isBorder = x < bounds.minX() + scale
                        || x > bounds.maxX() - scale
                        || y < bounds.minY() + scale
                        || y > bounds.maxY() - scale;
                if (isBorder) {
                    blendPixel(rgba, width, height, x, y, borderR, borderG, borderB, borderAlpha);
                } else {
                    blendPixel(rgba, width, height, x, y, bgR, bgG, bgB, bgAlpha);
                }
            }
        }

        int textOriginX = bounds.minX() + (PADDING_X_1X * scale);
        int textOriginY = bounds.minY() + (PADDING_Y_1X * scale);
        int fgR = hovering ? 248 : 212;
        int fgG = hovering ? 250 : 222;
        int fgB = hovering ? 255 : 235;
        int shR = hovering ? 52 : 30;
        int shG = hovering ? 66 : 38;
        int shB = hovering ? 84 : 50;

        for (int idx = 0; idx < label.length(); idx++) {
            CharsetGlyphSheet.GlyphRegion region = charset.glyphRegionForUnicode(label.charAt(idx));
            int glyphBaseX = textOriginX + (idx * CharsetGlyphSheet.GLYPH_WIDTH * scale);
            for (int gy = 0; gy < CharsetGlyphSheet.GLYPH_HEIGHT; gy++) {
                for (int gx = 0; gx < CharsetGlyphSheet.GLYPH_WIDTH; gx++) {
                    int raw = charset.rawPixelAt(region.srcX() + gx, region.srcY() + gy);
                    if (raw == 0) {
                        continue;
                    }
                    int r = raw == 1 ? fgR : shR;
                    int g = raw == 1 ? fgG : shG;
                    int b = raw == 1 ? fgB : shB;
                    for (int sy = 0; sy < scale; sy++) {
                        for (int sx = 0; sx < scale; sx++) {
                            blendPixel(
                                    rgba,
                                    width,
                                    height,
                                    glyphBaseX + (gx * scale) + sx,
                                    textOriginY + (gy * scale) + sy,
                                    r,
                                    g,
                                    b,
                                    alpha);
                        }
                    }
                }
            }
        }
    }

    private static SkipButtonBounds boundsForLabel(boolean mode12, String normalisedLabel) {
        return SkipButtonBounds.forLabelLength(mode12, normalisedLabel.length());
    }

    private static void blendPixel(
            byte[] rgba, int width, int height, int x, int y, int srcR, int srcG, int srcB, double alpha) {
        if (x < 0 || x >= width || y < 0 || y >= height || alpha <= 0.0) {
            return;
        }
        int base = ((y * width) + x) * 4;
        int dstR = Byte.toUnsignedInt(rgba[base]);
        int dstG = Byte.toUnsignedInt(rgba[base + 1]);
        int dstB = Byte.toUnsignedInt(rgba[base + 2]);
        double inv = 1.0 - alpha;
        rgba[base] = (byte) Math.clamp(Math.round((srcR * alpha) + (dstR * inv)), 0, 255);
        rgba[base + 1] = (byte) Math.clamp(Math.round((srcG * alpha) + (dstG * inv)), 0, 255);
        rgba[base + 2] = (byte) Math.clamp(Math.round((srcB * alpha) + (dstB * inv)), 0, 255);
        rgba[base + 3] = (byte) 0xFF;
    }
}
