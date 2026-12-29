package org.openreunion.media.presentation;

import java.text.Normalizer;
import java.util.Objects;

/**
 * Canonical {@code 6x8} bitmap text blitter for {@code GRAFIKA/CHARSET1.PIC}.
 *
 * <p>Opaque blitters write {@code (charset_px + baseColour) & 0xFF} across every pixel inside each {@code widthChars *
 * 6} by {@code 8} box so background cell pixels ({@code charset_px == 0 -> baseColour}) cleanly overwrite prior text.
 * The transparent blitter writes only non-zero glyph pixels, preserving underlying panel fills.
 */
public final class CharsetBlitter {
    private CharsetBlitter() {}

    /**
     * Normalises Unicode text for the active {@code CHARSET1.PIC} layout.
     *
     * <p>Typographic dashes and curly quotes always map to ASCII equivalents. On English CD layouts, text is composed
     * to NFC so authentic accented glyphs match {@link CharsetGlyphSheet#glyphRegionForUnicode(char)}. On Floppy
     * layouts, German sharp-s and common Latin ligatures expand ({@code ß -> ss}, {@code ẞ -> SS}, {@code Æ -> AE},
     * {@code æ -> ae}, {@code Œ -> OE}, {@code œ -> oe}), then text is decomposed to NFD with non-spacing combining
     * marks removed.
     */
    public static String normaliseUnicodeForSheet(String text, boolean cdExtendedLayout) {
        Objects.requireNonNull(text, "text");
        var mapped = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char ch = normaliseTypographyChar(text.charAt(i));
            if (!cdExtendedLayout) {
                switch (ch) {
                    case '\u00DF' -> mapped.append("ss");
                    case '\u1E9E' -> mapped.append("SS");
                    case '\u00C6' -> mapped.append("AE");
                    case '\u00E6' -> mapped.append("ae");
                    case '\u0152' -> mapped.append("OE");
                    case '\u0153' -> mapped.append("oe");
                    default -> mapped.append(ch);
                }
            } else {
                mapped.append(ch);
            }
        }
        if (cdExtendedLayout) {
            return Normalizer.normalize(mapped, Normalizer.Form.NFC);
        }
        String decomposed = Normalizer.normalize(mapped, Normalizer.Form.NFD);
        var stripped = new StringBuilder(decomposed.length());
        int index = 0;
        while (index < decomposed.length()) {
            int codePoint = decomposed.codePointAt(index);
            if (Character.getType(codePoint) != Character.NON_SPACING_MARK) {
                stripped.appendCodePoint(codePoint);
            }
            index += Character.charCount(codePoint);
        }
        return stripped.toString();
    }

    /**
     * Draws legacy single-byte CP437 {@code text} padded/truncated to exact {@code widthChars} columns at {@code (x,
     * y)} inside {@code canvas}.
     */
    public static void drawCp437Text6x8(
            IndexedCanvas canvas,
            CharsetGlyphSheet charset,
            int x,
            int y,
            int widthChars,
            String text,
            int baseColour) {
        validateDrawArguments(canvas, charset, widthChars, text);
        for (int charIdx = 0; charIdx < widthChars; charIdx++) {
            char ch = charIdx < text.length() ? normaliseTypographyChar(text.charAt(charIdx)) : ' ';
            CharsetGlyphSheet.GlyphRegion region = charset.glyphRegionFor(ch);
            blitGlyph(canvas, charset, region, x + (charIdx * CharsetGlyphSheet.GLYPH_WIDTH), y, baseColour, false);
        }
    }

    /**
     * Draws normalised Unicode {@code text} opaquely padded/truncated to exact {@code widthChars} columns at {@code (x,
     * y)} inside {@code canvas}.
     */
    public static void drawText6x8(
            IndexedCanvas canvas,
            CharsetGlyphSheet charset,
            int x,
            int y,
            int widthChars,
            String text,
            int baseColour) {
        validateDrawArguments(canvas, charset, widthChars, text);
        String normalised = normaliseUnicodeForSheet(text, charset.compactCdLayout());
        for (int charIdx = 0; charIdx < widthChars; charIdx++) {
            char ch = charIdx < normalised.length() ? normalised.charAt(charIdx) : ' ';
            CharsetGlyphSheet.GlyphRegion region = charset.glyphRegionForUnicode(ch);
            blitGlyph(canvas, charset, region, x + (charIdx * CharsetGlyphSheet.GLYPH_WIDTH), y, baseColour, false);
        }
    }

    /**
     * Draws normalised Unicode {@code text} transparently up to {@code widthChars} columns at {@code (x, y)}, writing
     * {@code (rawGlyphPx + baseColour) & 0xFF} only where {@code rawGlyphPx != 0} so background fills stay intact.
     */
    public static void drawTransparentText6x8(
            IndexedCanvas canvas,
            CharsetGlyphSheet charset,
            int x,
            int y,
            int widthChars,
            String text,
            int baseColour) {
        validateDrawArguments(canvas, charset, widthChars, text);
        String normalised = normaliseUnicodeForSheet(text, charset.compactCdLayout());
        int count = Math.min(widthChars, normalised.length());
        for (int charIdx = 0; charIdx < count; charIdx++) {
            char ch = normalised.charAt(charIdx);
            CharsetGlyphSheet.GlyphRegion region = charset.glyphRegionForUnicode(ch);
            blitGlyph(canvas, charset, region, x + (charIdx * CharsetGlyphSheet.GLYPH_WIDTH), y, baseColour, true);
        }
    }

    private static void validateDrawArguments(
            IndexedCanvas canvas, CharsetGlyphSheet charset, int widthChars, String text) {
        Objects.requireNonNull(canvas, "canvas");
        Objects.requireNonNull(charset, "charset");
        Objects.requireNonNull(text, "text");
        if (widthChars < 0) {
            throw new IllegalArgumentException("widthChars must be non-negative: " + widthChars);
        }
    }

    private static void blitGlyph(
            IndexedCanvas canvas,
            CharsetGlyphSheet charset,
            CharsetGlyphSheet.GlyphRegion region,
            int dstBaseX,
            int y,
            int baseColour,
            boolean transparent) {
        for (int row = 0; row < CharsetGlyphSheet.GLYPH_HEIGHT; row++) {
            int py = y + row;
            for (int col = 0; col < CharsetGlyphSheet.GLYPH_WIDTH; col++) {
                int rawGlyphPx = charset.rawPixelAt(region.srcX() + col, region.srcY() + row);
                if (transparent && rawGlyphPx == 0) {
                    continue;
                }
                canvas.setPixel(dstBaseX + col, py, (rawGlyphPx + baseColour) & 0xFF);
            }
        }
    }

    private static char normaliseTypographyChar(char ch) {
        return switch (ch) {
            case '\u2013', '\u2014' -> '-';
            case '\u2018', '\u2019' -> '\'';
            case '\u201C', '\u201D' -> '"';
            default -> ch;
        };
    }
}
