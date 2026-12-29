package org.openreunion.media.presentation;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Immutable raw {@code 320x32} bitmap glyph sheet ({@code GRAFIKA/CHARSET1.PIC}) storing unmodified pixel values
 * {@code {0, 1, 2}} without altering the live DAC palette, together with floppy ({@code 20x16}) and English CD
 * ({@code 40x8}) glyph mapping rules.
 */
public final class CharsetGlyphSheet {
    public static final int SHEET_WIDTH = 320;
    public static final int SHEET_HEIGHT = 32;
    public static final int GLYPH_WIDTH = 6;
    public static final int GLYPH_HEIGHT = 8;
    public static final String BASE_GLYPH_ORDER =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz?!()'\"+-:;.,1234567890%& /";

    /** Source rectangle inside the charset glyph sheet for a single glyph. */
    public record GlyphRegion(int srcX, int srcY, int width, int height) {
        public GlyphRegion {
            if (srcX < 0 || srcY < 0 || width <= 0 || height <= 0) {
                throw new IllegalArgumentException(
                        "Invalid glyph region: " + srcX + "," + srcY + " " + width + "x" + height);
            }
        }
    }

    static final int CD_SPACE_ORDINAL = 76;
    static final int FLOPPY_BLANK_ORDINAL = 78;
    private static final int MAX_BYTE_CODEPOINT = 0xFF;

    private record CdGlyphMapping(int cp437Byte, int ordinal) {}

    private record CdUnicodeGlyphMapping(char unicodeChar, int ordinal) {}

    // Authentic extended CP437 byte-to-ordinal entries on the English CD sheet (ordinals 80..99, excluding 92), plus
    // legacy single-byte alias 0x01 for ß.
    private static final List<CdGlyphMapping> CD_EXTENDED_GLYPHS = List.of(
            new CdGlyphMapping(0x8E, 80), // Ä
            new CdGlyphMapping(0x99, 81), // Ö
            new CdGlyphMapping(0x9A, 82), // Ü
            new CdGlyphMapping(0x84, 83), // ä
            new CdGlyphMapping(0x94, 84), // ö
            new CdGlyphMapping(0x81, 85), // ü
            new CdGlyphMapping(0xE1, 86), // ß
            new CdGlyphMapping(0x01, 86), // ß legacy single-byte alias
            new CdGlyphMapping(0x88, 87), // ê
            new CdGlyphMapping(0x82, 88), // é
            new CdGlyphMapping(0x8A, 89), // è
            new CdGlyphMapping(0x85, 90), // à
            new CdGlyphMapping(0x90, 91), // É
            new CdGlyphMapping(0x80, 93), // Ç
            new CdGlyphMapping(0x87, 94), // ç
            new CdGlyphMapping(0x93, 95), // ô
            new CdGlyphMapping(0x96, 96), // û
            new CdGlyphMapping(0x97, 97), // ù
            new CdGlyphMapping(0x95, 98), // ò
            new CdGlyphMapping(0x8D, 99)); // ì

    // Authentic Unicode codepoints present on the English CD sheet (ordinals 80..99, excluding 92).
    private static final List<CdUnicodeGlyphMapping> CD_UNICODE_EXTENDED_GLYPHS = List.of(
            new CdUnicodeGlyphMapping('\u00C4', 80), // Ä
            new CdUnicodeGlyphMapping('\u00D6', 81), // Ö
            new CdUnicodeGlyphMapping('\u00DC', 82), // Ü
            new CdUnicodeGlyphMapping('\u00E4', 83), // ä
            new CdUnicodeGlyphMapping('\u00F6', 84), // ö
            new CdUnicodeGlyphMapping('\u00FC', 85), // ü
            new CdUnicodeGlyphMapping('\u00DF', 86), // ß
            new CdUnicodeGlyphMapping('\u00EA', 87), // ê
            new CdUnicodeGlyphMapping('\u00E9', 88), // é
            new CdUnicodeGlyphMapping('\u00E8', 89), // è
            new CdUnicodeGlyphMapping('\u00E0', 90), // à
            new CdUnicodeGlyphMapping('\u00C9', 91), // É
            new CdUnicodeGlyphMapping('\u00C7', 93), // Ç
            new CdUnicodeGlyphMapping('\u00E7', 94), // ç
            new CdUnicodeGlyphMapping('\u00F4', 95), // ô
            new CdUnicodeGlyphMapping('\u00FB', 96), // û
            new CdUnicodeGlyphMapping('\u00F9', 97), // ù
            new CdUnicodeGlyphMapping('\u00F2', 98), // ò
            new CdUnicodeGlyphMapping('\u00EC', 99)); // ì

    private static final int[] CD_EXTENDED_BYTE_ORDINALS = buildCdExtendedByteOrdinals();
    private static final int[] CD_UNICODE_EXTENDED_ORDINALS = buildCdUnicodeExtendedOrdinals();

    private final boolean compactCdLayout;
    private final int columns;
    private final int cellPitchX;
    private final int cellPitchY;
    private final byte[] rawIndices;
    private final String sourceSha256;

    /** Constructs an immutable charset glyph sheet validating dimensions and {@code {0, 1, 2}} glyph pixel values. */
    public CharsetGlyphSheet(boolean compactCdLayout, byte[] rawIndices, String sourceSha256) {
        Objects.requireNonNull(rawIndices, "rawIndices");
        Objects.requireNonNull(sourceSha256, "sourceSha256");
        if (rawIndices.length != SHEET_WIDTH * SHEET_HEIGHT) {
            throw new IllegalArgumentException(
                    "Charset sheet must contain " + (SHEET_WIDTH * SHEET_HEIGHT) + " bytes, got " + rawIndices.length);
        }
        for (int i = 0; i < rawIndices.length; i++) {
            int val = rawIndices[i] & 0xFF;
            if (val > 2) {
                throw new IllegalArgumentException(
                        "CHARSET1.PIC pixel at offset " + i + " exceeded 0..2 range: " + val);
            }
        }
        this.compactCdLayout = compactCdLayout;
        this.columns = compactCdLayout ? 40 : 20;
        this.cellPitchX = compactCdLayout ? 8 : 16;
        this.cellPitchY = GLYPH_HEIGHT;
        this.rawIndices = rawIndices.clone();
        this.sourceSha256 = sourceSha256;
    }

    public boolean compactCdLayout() {
        return compactCdLayout;
    }

    public int columns() {
        return columns;
    }

    public int cellPitchX() {
        return cellPitchX;
    }

    /**
     * Resolves an ordinal atlas cell {@link GlyphRegion} for a base ASCII character, an authentic single-byte CP437
     * extended character, or legacy alias {@code 0x01} for {@code ß}.
     *
     * <p>Characters in {@link #BASE_GLYPH_ORDER} map directly to ordinals {@code 0..77}, including
     * {@code '('}/{@code ')'} at {@code 54}/{@code 55}. Outside the base set, Floppy resolves to blank ordinal
     * {@value #FLOPPY_BLANK_ORDINAL}; English CD resolves authentic extended CP437 bytes to ordinals {@code 80..99}
     * (omitting {@code 92}) and maps unmapped bytes and codepoints above {@code 0xFF} to space ordinal
     * {@value #CD_SPACE_ORDINAL}.
     */
    public GlyphRegion glyphRegionFor(char ch) {
        return regionForOrdinal(resolveOrdinal(ch));
    }

    /**
     * Resolves an ordinal atlas cell {@link GlyphRegion} for a Unicode BMP character.
     *
     * <p>Characters in {@link #BASE_GLYPH_ORDER} map directly to ordinals {@code 0..77}. Outside the base set, Floppy
     * resolves to blank ordinal {@value #FLOPPY_BLANK_ORDINAL}; English CD maps only the 19 authentic accented/sharp-s
     * Unicode characters to ordinals {@code 80..99} (excluding {@code 92}) and resolves all other codepoints (including
     * {@code U+00E1} {@code 'á'}, {@code 0x80..0x9F}, and codepoints above {@code 0xFF}) to space ordinal
     * {@value #CD_SPACE_ORDINAL}.
     */
    public GlyphRegion glyphRegionForUnicode(char unicodeChar) {
        return regionForOrdinal(resolveUnicodeOrdinal(unicodeChar));
    }

    /**
     * Returns {@code true} when {@code unicodeChar} maps directly to a dedicated glyph on this sheet without falling
     * back to blank or space.
     */
    public boolean canRenderUnicodeDirectly(char unicodeChar) {
        if (BASE_GLYPH_ORDER.indexOf(unicodeChar) >= 0) {
            return true;
        }
        if (!compactCdLayout || unicodeChar > MAX_BYTE_CODEPOINT) {
            return false;
        }
        return CD_UNICODE_EXTENDED_ORDINALS[unicodeChar] >= 0;
    }

    private GlyphRegion regionForOrdinal(int ordinal) {
        int col = ordinal % columns;
        int row = ordinal / columns;
        int srcX = col * cellPitchX;
        int srcY = row * cellPitchY;
        if (srcX + GLYPH_WIDTH > SHEET_WIDTH || srcY + GLYPH_HEIGHT > SHEET_HEIGHT) {
            int fallbackOrdinal = compactCdLayout ? CD_SPACE_ORDINAL : FLOPPY_BLANK_ORDINAL;
            int fallbackCol = fallbackOrdinal % columns;
            int fallbackRow = fallbackOrdinal / columns;
            return new GlyphRegion(fallbackCol * cellPitchX, fallbackRow * cellPitchY, GLYPH_WIDTH, GLYPH_HEIGHT);
        }
        return new GlyphRegion(srcX, srcY, GLYPH_WIDTH, GLYPH_HEIGHT);
    }

    /** Returns raw glyph pixel value {@code {0, 1, 2}} at atlas coordinate {@code (x, y)}. */
    public int rawPixelAt(int x, int y) {
        if (x < 0 || x >= SHEET_WIDTH || y < 0 || y >= SHEET_HEIGHT) {
            throw new IndexOutOfBoundsException("Charset coordinate (" + x + ", " + y + ") out of 320x32");
        }
        return rawIndices[(y * SHEET_WIDTH) + x] & 0xFF;
    }

    private int resolveOrdinal(char ch) {
        int baseIndex = BASE_GLYPH_ORDER.indexOf(ch);
        if (baseIndex >= 0) {
            return baseIndex;
        }
        if (!compactCdLayout) {
            return FLOPPY_BLANK_ORDINAL;
        }
        return resolveCdExtendedOrdinal(ch);
    }

    private static int resolveCdExtendedOrdinal(char ch) {
        if (ch > MAX_BYTE_CODEPOINT) {
            return CD_SPACE_ORDINAL;
        }
        return CD_EXTENDED_BYTE_ORDINALS[ch];
    }

    private int resolveUnicodeOrdinal(char unicodeChar) {
        int baseIndex = BASE_GLYPH_ORDER.indexOf(unicodeChar);
        if (baseIndex >= 0) {
            return baseIndex;
        }
        if (!compactCdLayout) {
            return FLOPPY_BLANK_ORDINAL;
        }
        if (unicodeChar > MAX_BYTE_CODEPOINT) {
            return CD_SPACE_ORDINAL;
        }
        int mapped = CD_UNICODE_EXTENDED_ORDINALS[unicodeChar];
        return mapped >= 0 ? mapped : CD_SPACE_ORDINAL;
    }

    private static int[] buildCdExtendedByteOrdinals() {
        int[] table = new int[MAX_BYTE_CODEPOINT + 1];
        Arrays.fill(table, CD_SPACE_ORDINAL);
        for (CdGlyphMapping mapping : CD_EXTENDED_GLYPHS) {
            table[mapping.cp437Byte()] = mapping.ordinal();
        }
        return table;
    }

    private static int[] buildCdUnicodeExtendedOrdinals() {
        int[] table = new int[MAX_BYTE_CODEPOINT + 1];
        Arrays.fill(table, -1);
        for (CdUnicodeGlyphMapping mapping : CD_UNICODE_EXTENDED_GLYPHS) {
            table[mapping.unicodeChar()] = mapping.ordinal();
        }
        return table;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof CharsetGlyphSheet that)) {
            return false;
        }
        return compactCdLayout == that.compactCdLayout
                && sourceSha256.equals(that.sourceSha256)
                && Arrays.equals(rawIndices, that.rawIndices);
    }

    @Override
    public int hashCode() {
        return 31 * Objects.hash(compactCdLayout, sourceSha256) + Arrays.hashCode(rawIndices);
    }
}
