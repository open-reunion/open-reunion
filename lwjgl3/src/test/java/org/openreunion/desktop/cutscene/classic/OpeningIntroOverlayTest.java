package org.openreunion.desktop.cutscene.classic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.desktop.cutscene.SkipButtonBounds;
import org.openreunion.desktop.cutscene.SkipPromptKind;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.Mode12Canvas;

class OpeningIntroOverlayTest {

    @Test
    @DisplayName("SkipButtonBounds right-aligns 1x Mode 13h and 2x Mode 12h pills and rejects invalid dimensions")
    void skipButtonBoundsComputes1xAnd2xRightAlignedRects() {
        SkipButtonBounds credits1x = SkipButtonBounds.forPrompt(false, SkipPromptKind.SKIP_CREDITS);
        SkipButtonBounds intro1x = SkipButtonBounds.forPrompt(false, SkipPromptKind.SKIP_INTRO);
        assertThat(credits1x.scale()).isEqualTo(1);
        assertThat(credits1x.maxX()).isEqualTo(IndexedCanvas.WIDTH - 1 - 6);
        assertThat(credits1x.maxX()).isEqualTo(intro1x.maxX());
        assertThat(credits1x.minX()).isLessThan(intro1x.minX());
        assertThat(credits1x.contains(credits1x.minX(), credits1x.minY())).isTrue();
        assertThat(credits1x.contains(credits1x.minX() - 1, credits1x.minY())).isFalse();

        SkipButtonBounds credits2x = SkipButtonBounds.forPrompt(true, SkipPromptKind.SKIP_CREDITS);
        assertThat(credits2x.scale()).isEqualTo(2);
        assertThat(credits2x.maxX()).isEqualTo(Mode12Canvas.WIDTH - 1 - 12);
        assertThat(credits2x.minY()).isEqualTo(12);

        assertThatIllegalArgumentException().isThrownBy(() -> new SkipButtonBounds(10, 5, 0, 5, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> new SkipButtonBounds(0, 5, 0, 5, 0));
    }

    @Test
    @DisplayName(
            "OpeningIntroOverlay skips zero/NaN/negative alpha, distinguishes glyph fg/shadow/transparent, applies BT.601 luma cursor, handles Mode 12h 2x and edge clipping")
    void blendsPillGlyphsCursorAndClipsSafely() {
        byte[] charsetRaw = new byte[CharsetGlyphSheet.SHEET_WIDTH * CharsetGlyphSheet.SHEET_HEIGHT];
        var probes = new CharsetGlyphSheet(false, charsetRaw, "cs-probe");
        var firstRegion = probes.glyphRegionFor('S');
        // Paint pixel (0,0)=1 (fg), (1,0)=2 (shadow), leaving (2,0)=0 (transparent) on 'S'.
        charsetRaw[(firstRegion.srcY() * CharsetGlyphSheet.SHEET_WIDTH) + firstRegion.srcX()] = 1;
        charsetRaw[(firstRegion.srcY() * CharsetGlyphSheet.SHEET_WIDTH) + firstRegion.srcX() + 1] = 2;
        var charset = new CharsetGlyphSheet(false, charsetRaw, "cs");

        byte[] iconPixels = new byte[IndexedCanvas.PIXEL_COUNT];
        iconPixels[(1 * IndexedCanvas.WIDTH) + 144] = 1; // non-grey cursor pixel at (0,0)
        iconPixels[(1 * IndexedCanvas.WIDTH) + 145] = 0; // transparent cursor pixel at (1,0)
        byte[] iconPal = new byte[IndexedPicture.PALETTE_BYTES];
        // Pure red (r6=63 -> r8=255, g=0, b=0): BT.601 luma = (299 * 255) / 1000 = 76.
        iconPal[3] = (byte) 252;
        var iconMain = new IndexedPicture(IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, iconPixels, iconPal, "ic");
        var overlay = new OpeningIntroOverlay(charset, iconMain, skipLabelCatalogue());

        byte[] rgba = new byte[IndexedCanvas.RGBA_BYTE_COUNT];
        byte[] untouched = rgba.clone();
        overlay.blendOntoRgba(rgba, 320, 200, SkipPromptKind.SKIP_INTRO, 0.0, false, true, 10, 10);
        assertThat(rgba).isEqualTo(untouched);
        overlay.blendOntoRgba(rgba, 320, 200, SkipPromptKind.SKIP_INTRO, -0.5, false, true, 10, 10);
        assertThat(rgba).isEqualTo(untouched);
        overlay.blendOntoRgba(rgba, 320, 200, SkipPromptKind.SKIP_INTRO, Double.NaN, false, true, 10, 10);
        assertThat(rgba).isEqualTo(untouched);
        overlay.blendOntoRgba(rgba, 320, 200, SkipPromptKind.SKIP_INTRO, Double.POSITIVE_INFINITY, false, true, 10, 10);
        assertThat(rgba).isEqualTo(untouched); // non-finite alpha is treated as 0.0

        // Full alpha hover pill + cursor at (319, 199) and (-1, -1) clips safely without throwing.
        Arrays.fill(rgba, (byte) 0);
        overlay.blendOntoRgba(rgba, 320, 200, SkipPromptKind.SKIP_INTRO, 1.0, true, true, 319, 199);
        SkipButtonBounds bounds = SkipButtonBounds.forPrompt(false, SkipPromptKind.SKIP_INTRO);
        int borderIdx = ((bounds.minY() * 320) + bounds.minX()) * 4;
        assertThat(Byte.toUnsignedInt(rgba[borderIdx])).isGreaterThan(150);
        assertThat(Byte.toUnsignedInt(rgba[borderIdx + 3])).isEqualTo(255);

        int textX = bounds.minX() + OpeningIntroOverlay.PADDING_X_1X;
        int textY = bounds.minY() + OpeningIntroOverlay.PADDING_Y_1X;
        int fgIdx = ((textY * 320) + textX) * 4;
        int shIdx = ((textY * 320) + textX + 1) * 4;
        int trIdx = ((textY * 320) + textX + 2) * 4;
        assertThat(Byte.toUnsignedInt(rgba[fgIdx])).isEqualTo(248);
        assertThat(Byte.toUnsignedInt(rgba[shIdx])).isEqualTo(52);
        assertThat(Byte.toUnsignedInt(rgba[trIdx])).isEqualTo(Math.round(22 * 0.78)); // pill bg preserved

        int cursorIdx = ((199 * 320) + 319) * 4;
        assertThat(Byte.toUnsignedInt(rgba[cursorIdx])).isEqualTo(76);
        assertThat(Byte.toUnsignedInt(rgba[cursorIdx + 1])).isEqualTo(76);
        assertThat(Byte.toUnsignedInt(rgba[cursorIdx + 2])).isEqualTo(76);

        // Transparent cursor pixel (1,0) leaves destination untouched at (11, 10) when drawn at (10, 10).
        Arrays.fill(rgba, (byte) 0);
        overlay.blendOntoRgba(rgba, 320, 200, SkipPromptKind.SKIP_CREDITS, 0.5, false, true, 10, 10);
        int c0 = ((10 * 320) + 10) * 4;
        int c1 = ((10 * 320) + 11) * 4;
        assertThat(Byte.toUnsignedInt(rgba[c0])).isEqualTo(38); // round(76 * 0.5)
        assertThat(Byte.toUnsignedInt(rgba[c1])).isZero();
        overlay.blendOntoRgba(rgba, 320, 200, SkipPromptKind.SKIP_CREDITS, 1.0, false, true, -1, -1);

        // Mode 12h 2x renders border and scaled glyph at top-right 2x coordinates.
        byte[] rgba12 = new byte[Mode12Canvas.RGBA_BYTE_COUNT];
        overlay.blendOntoRgba(rgba12, 640, 480, SkipPromptKind.SKIP_CREDITS, 1.0, false, true, 20, 20);
        SkipButtonBounds bounds12 = SkipButtonBounds.forPrompt(true, SkipPromptKind.SKIP_CREDITS);
        int b12 = ((bounds12.minY() * 640) + bounds12.minX()) * 4;
        assertThat(Byte.toUnsignedInt(rgba12[b12])).isEqualTo(Math.round(112 * 0.74)); // non-hover border over black
        int c12 = ((20 * 640) + 21) * 4; // second pixel of 2x-scaled cursor pixel (0,0)
        assertThat(Byte.toUnsignedInt(rgba12[c12])).isEqualTo(76);
    }

    private static TextCatalogue skipLabelCatalogue() {
        TextCatalogue fallback = TextCatalogue.keyEcho();
        return new TextCatalogue() {
            @Override
            public String locale() {
                return "en";
            }

            @Override
            public String get(TextKey key) {
                if (key == TextKey.INTRO_SKIP_INTRO) {
                    return "SKIP INTRO";
                }
                if (key == TextKey.INTRO_SKIP_CREDITS) {
                    return "SKIP CREDITS";
                }
                return fallback.get(key);
            }

            @Override
            public List<String> getLines(TextKey key) {
                return List.of(get(key));
            }

            @Override
            public String format(TextKey key, Map<String, ?> arguments) {
                return fallback.format(key, arguments);
            }

            @Override
            public List<String> formatLines(TextKey key, Map<String, ?> arguments) {
                return fallback.formatLines(key, arguments);
            }

            @Override
            public String formatPlural(
                    TextKey singularKey, TextKey pluralKey, long count, Map<String, ?> extraArguments) {
                return fallback.formatPlural(singularKey, pluralKey, count, extraArguments);
            }

            @Override
            public String format(LocalisedText text) {
                return fallback.format(text);
            }

            @Override
            public List<String> formatLines(LocalisedText text) {
                return fallback.formatLines(text);
            }

            @Override
            public String uniqueCharacters() {
                return fallback.uniqueCharacters();
            }
        };
    }
}
