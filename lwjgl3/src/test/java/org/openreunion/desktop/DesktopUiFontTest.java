package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class DesktopUiFontTest {
    @Test
    @DisplayName("CPU font atlas rasterises anti-aliased glyphs with em-dash support and DPI scaling")
    void rasterisesAntialiasedAtlasAcrossDpiScales() {
        var standard = DesktopUiFont.rasteriseAtlas(14.5f, 1.0f);
        var hidpi = DesktopUiFont.rasteriseAtlas(14.5f, 1.25f);

        assertThat(Integer.bitCount(standard.width())).isEqualTo(1);
        assertThat(Integer.bitCount(standard.height())).isEqualTo(1);
        assertThat(standard.rgbaBytes()).hasSize(standard.width() * standard.height() * 4);
        assertThat(hidpi.pixelSize()).isGreaterThan(standard.pixelSize());

        byte[] rgba = hidpi.rgbaBytes();
        int partialAlphaPixels = 0;
        for (int i = 3; i < rgba.length; i += 4) {
            int alpha = rgba[i] & 0xFF;
            if (alpha > 0 && alpha < 255) {
                partialAlphaPixels++;
            }
        }
        assertThat(partialAlphaPixels)
                .as("Anti-aliased glyph edges should produce intermediate alpha coverage values")
                .isGreaterThan(100);

        var fontData = hidpi.parseBitmapFontData();
        assertThat(fontData.lineHeight).isPositive();
        assertThat(fontData.capHeight).isPositive();
        assertThat(fontData.hasGlyph('A')).isTrue();
        assertThat(fontData.hasGlyph('g')).isTrue();
        assertThat(fontData.hasGlyph(' ')).isTrue();
        assertThat(fontData.hasGlyph('\u2013')).isTrue();
        assertThat(fontData.hasGlyph('\u2014')).isTrue();
        assertThat(fontData.hasGlyph('\u2026')).isTrue();
        assertThat(fontData.getGlyph('A').xadvance).isGreaterThan(0);
        assertThat(fontData.getGlyph('\u2014')).isNotNull();
        assertThat(fontData.getGlyph('\u2014').width).isGreaterThan(0);
        assertThat(fontData.getGlyph('\u00E9')).isNull();
        assertThat(fontData.missingGlyph).isNotNull();
        assertThat(fontData.missingGlyph.id).isZero();
        assertThat(fontData.missingGlyph.width).isEqualTo(fontData.getGlyph('?').width);
    }

    @Test
    @DisplayName("CPU font atlas validates finite positive dimensions and guards power-of-two bounds")
    void validatesFontScaleAndAtlasDimensionBounds() {
        assertThatThrownBy(() -> DesktopUiFont.rasteriseAtlas(Float.NaN, 1.0f))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DesktopUiFont.rasteriseAtlas(14.0f, Float.POSITIVE_INFINITY))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DesktopUiFont.rasteriseAtlas(0.0f, 1.0f)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DesktopUiFont.nextPowerOfTwo((1 << 30) + 1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Three-argument CPU font atlas rasterises requested Unicode glyphs while two-argument keeps ASCII set")
    void rasterisesExtraUnicodeCharactersOnDemand() {
        var asciiOnly = DesktopUiFont.rasteriseAtlas(14.5f, 1.25f);
        var asciiData = asciiOnly.parseBitmapFontData();
        assertThat(asciiData.getGlyph('\u00E9')).isNull();
        assertThat(asciiData.getGlyph('\u00DF')).isNull();

        var extended = DesktopUiFont.rasteriseAtlas(14.5f, 1.25f, "éßΩД");
        var extendedData = extended.parseBitmapFontData();
        for (char expected : new char[] {'\u00E9', '\u00DF', '\u03A9', '\u0414'}) {
            var glyph = extendedData.getGlyph(expected);
            assertThat(glyph)
                    .as("Expected rasterised glyph for U+%04X", (int) expected)
                    .isNotNull();
            assertThat(glyph.width).isGreaterThan(0);
            assertThat(glyph.xadvance).isGreaterThan(0);
        }
    }
}
