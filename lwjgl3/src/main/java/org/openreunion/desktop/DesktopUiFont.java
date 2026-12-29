package org.openreunion.desktop;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import org.lwjgl.stb.STBTTFontinfo;
import org.lwjgl.stb.STBTruetype;
import org.lwjgl.system.MemoryUtil;
import org.openreunion.diagnostics.OperationalFailure;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;

/**
 * Generates an anti-aliased native-DPI {@link BitmapFont} atlas for Open Reunion UI overlays using the bundled TrueType
 * font and {@link STBTruetype}.
 *
 * <p>Original game pixel art keeps nearest-neighbour scaling separately in {@link OriginalCanvasPresenter}; only
 * overlay UI text uses linear-filtered anti-aliased rasterisation scaled to the active framebuffer density.
 */
public final class DesktopUiFont {
    private static final Logger LOG = LoggerFactory.getLogger(DesktopUiFont.class);
    private static final String FONT_RESOURCE = "/org/openreunion/desktop/fonts/LiberationSans-Regular.ttf";
    private static final int GLYPH_INK_PAD = 1;
    private static final int CELL_GAP = 2;
    private static final int MIN_ATLAS_WIDTH = 512;
    private static final char[] EXTRA_CHARS = {'\u2013', '\u2014', '\u2026'};
    private static final float MIN_LOGICAL_SIZE = 4.0f;
    private static final float MAX_LOGICAL_SIZE = 128.0f;
    private static final int MAX_POWER_OF_TWO = 1 << 30;
    private static final AtomicReference<byte[]> CACHED_TTF_BYTES = new AtomicReference<>();

    private DesktopUiFont() {}

    /** CPU-rasterised RGBA8888 font atlas and matching AngelCode BMFont descriptor. */
    static final class AtlasData {
        private final int width;
        private final int height;
        private final byte[] rgbaBytes;
        private final String fntDescriptor;
        private final float dpiScale;
        private final int pixelSize;

        AtlasData(int width, int height, byte[] rgbaBytes, String fntDescriptor, float dpiScale, int pixelSize) {
            this.width = width;
            this.height = height;
            this.rgbaBytes = rgbaBytes.clone();
            this.fntDescriptor = fntDescriptor;
            this.dpiScale = dpiScale;
            this.pixelSize = pixelSize;
        }

        int width() {
            return width;
        }

        int height() {
            return height;
        }

        byte[] rgbaBytes() {
            return rgbaBytes.clone();
        }

        float dpiScale() {
            return dpiScale;
        }

        int pixelSize() {
            return pixelSize;
        }

        BitmapFont.BitmapFontData parseBitmapFontData() {
            return new BitmapFont.BitmapFontData(new InMemoryFntHandle(fntDescriptor), false);
        }
    }

    private record GlyphMetrics(
            char ch,
            int srcX,
            int srcY,
            int width,
            int height,
            int xoffset,
            int yoffset,
            int xadvance,
            int rawW,
            int rawH) {}

    /**
     * Builds a libGDX {@link BitmapFont} rasterised at {@code logicalSize * dpiScale} physical pixels with
     * anti-aliasing enabled, falling back cleanly to libGDX's bundled bitmap font with linear filtering if font loading
     * fails.
     */
    public static BitmapFont create(float logicalSize, float dpiScale) {
        return create(logicalSize, dpiScale, "");
    }

    /**
     * Builds a libGDX {@link BitmapFont} including printable BMP characters from {@code extraCharacters} that exist in
     * the bundled TrueType font, falling back cleanly to libGDX's bundled bitmap font if rasterisation fails.
     */
    public static BitmapFont create(float logicalSize, float dpiScale, CharSequence extraCharacters) {
        Objects.requireNonNull(extraCharacters, "extraCharacters");
        try {
            AtlasData atlas = rasteriseAtlas(logicalSize, dpiScale, extraCharacters);
            return uploadAtlas(atlas);
        } catch (RuntimeException | LinkageError failure) {
            OperationalFailure.report(
                    LOG, Level.WARN, "Falling back to bundled UI bitmap font after rasterisation failure", failure);
            return createFallbackFont();
        }
    }

    /** CPU rasterises an anti-aliased RGBA8888 glyph atlas without requiring an active OpenGL context. */
    static AtlasData rasteriseAtlas(float logicalSize, float dpiScale) {
        return rasteriseAtlas(logicalSize, dpiScale, "");
    }

    /**
     * CPU rasterises an anti-aliased RGBA8888 glyph atlas including supported BMP characters from
     * {@code extraCharacters} without requiring an active OpenGL context.
     */
    static AtlasData rasteriseAtlas(float logicalSize, float dpiScale, CharSequence extraCharacters) {
        Objects.requireNonNull(extraCharacters, "extraCharacters");
        if (!Float.isFinite(logicalSize) || logicalSize <= 0.0f) {
            throw new IllegalArgumentException("logicalSize must be finite and positive: " + logicalSize);
        }
        if (!Float.isFinite(dpiScale) || dpiScale <= 0.0f) {
            throw new IllegalArgumentException("dpiScale must be finite and positive: " + dpiScale);
        }
        float clampedLogical = Math.clamp(logicalSize, MIN_LOGICAL_SIZE, MAX_LOGICAL_SIZE);
        float clampedDpi = Math.clamp(dpiScale, 1.0f, 4.0f);
        int pixelSize = Math.max(10, Math.round(clampedLogical * clampedDpi));
        byte[] ttfBytes = bundledFontBytes();

        ByteBuffer fontBuffer = null;
        STBTTFontinfo fontInfo = null;
        ByteBuffer glyphBitmap = null;
        try {
            fontBuffer = MemoryUtil.memAlloc(ttfBytes.length);
            fontInfo = STBTTFontinfo.calloc();
            fontBuffer.put(ttfBytes).flip();
            if (!STBTruetype.stbtt_InitFont(fontInfo, fontBuffer)) {
                throw new IllegalStateException("Failed to initialise bundled UI TrueType font");
            }
            List<Character> chars = supportedCharacters(fontInfo, extraCharacters);

            float scale = STBTruetype.stbtt_ScaleForMappingEmToPixels(fontInfo, pixelSize);
            int[] ascentArr = new int[1];
            int[] descentArr = new int[1];
            int[] lineGapArr = new int[1];
            STBTruetype.stbtt_GetFontVMetrics(fontInfo, ascentArr, descentArr, lineGapArr);

            int ascent = Math.max(1, Math.round(ascentArr[0] * scale));
            int descent = Math.max(0, Math.round(-descentArr[0] * scale));
            int leading = Math.max(1, Math.round(lineGapArr[0] * scale));
            int base = ascent + GLYPH_INK_PAD;
            int lineHeight = ascent + descent + leading + (GLYPH_INK_PAD * 2);

            List<GlyphMetrics> placed = new ArrayList<>(chars.size());
            int atlasWidth = Math.max(MIN_ATLAS_WIDTH, nextPowerOfTwo(pixelSize * 24));
            int cursorX = CELL_GAP;
            int cursorY = CELL_GAP;
            int rowHeight = 0;
            int maxBitmapBytes = 1;

            int[] advanceArr = new int[1];
            int[] lsbArr = new int[1];
            int[] ix0 = new int[1];
            int[] iy0 = new int[1];
            int[] ix1 = new int[1];
            int[] iy1 = new int[1];

            for (char ch : chars) {
                STBTruetype.stbtt_GetCodepointHMetrics(fontInfo, ch, advanceArr, lsbArr);
                int xadvance = Math.max(1, Math.round(advanceArr[0] * scale));
                if (ch == ' ') {
                    placed.add(new GlyphMetrics(ch, 0, 0, 0, 0, 0, 0, xadvance, 0, 0));
                    continue;
                }
                STBTruetype.stbtt_GetCodepointBitmapBox(fontInfo, ch, scale, scale, ix0, iy0, ix1, iy1);
                int rawW = ix1[0] - ix0[0];
                int rawH = iy1[0] - iy0[0];
                if (rawW <= 0 || rawH <= 0) {
                    placed.add(new GlyphMetrics(ch, 0, 0, 0, 0, 0, 0, xadvance, 0, 0));
                    continue;
                }
                int gx = ix0[0] - GLYPH_INK_PAD;
                int gy = iy0[0] - GLYPH_INK_PAD;
                int gw = rawW + (GLYPH_INK_PAD * 2);
                int gh = rawH + (GLYPH_INK_PAD * 2);

                if (cursorX + gw + CELL_GAP > atlasWidth) {
                    cursorX = CELL_GAP;
                    cursorY += rowHeight + CELL_GAP;
                    rowHeight = 0;
                }
                placed.add(new GlyphMetrics(ch, cursorX, cursorY, gw, gh, gx, base + gy, xadvance, rawW, rawH));
                cursorX += gw + CELL_GAP;
                rowHeight = Math.max(rowHeight, gh);
                maxBitmapBytes = Math.max(maxBitmapBytes, rawW * rawH);
            }

            int atlasHeight = Math.max(64, nextPowerOfTwo(cursorY + rowHeight + CELL_GAP));
            byte[] rgbaBytes = new byte[atlasWidth * atlasHeight * 4];
            for (int i = 0; i < rgbaBytes.length; i += 4) {
                rgbaBytes[i] = (byte) 0xFF;
                rgbaBytes[i + 1] = (byte) 0xFF;
                rgbaBytes[i + 2] = (byte) 0xFF;
            }

            glyphBitmap = MemoryUtil.memAlloc(maxBitmapBytes);
            for (GlyphMetrics glyph : placed) {
                if (glyph.rawW() <= 0 || glyph.rawH() <= 0) {
                    continue;
                }
                glyphBitmap.clear();
                STBTruetype.stbtt_MakeCodepointBitmap(
                        fontInfo, glyphBitmap, glyph.rawW(), glyph.rawH(), glyph.rawW(), scale, scale, glyph.ch());
                int destX0 = glyph.srcX() + GLYPH_INK_PAD;
                int destY0 = glyph.srcY() + GLYPH_INK_PAD;
                for (int row = 0; row < glyph.rawH(); row++) {
                    int rowBase = (destY0 + row) * atlasWidth + destX0;
                    int srcBase = row * glyph.rawW();
                    for (int col = 0; col < glyph.rawW(); col++) {
                        byte alpha = glyphBitmap.get(srcBase + col);
                        rgbaBytes[(rowBase + col) * 4 + 3] = alpha;
                    }
                }
            }

            String fnt = buildFntDescriptor(pixelSize, lineHeight, base, atlasWidth, atlasHeight, placed);
            return new AtlasData(atlasWidth, atlasHeight, rgbaBytes, fnt, clampedDpi, pixelSize);
        } finally {
            if (glyphBitmap != null) {
                MemoryUtil.memFree(glyphBitmap);
            }
            if (fontInfo != null) {
                fontInfo.free();
            }
            if (fontBuffer != null) {
                MemoryUtil.memFree(fontBuffer);
            }
        }
    }

    private static byte[] bundledFontBytes() {
        byte[] cached = CACHED_TTF_BYTES.get();
        if (cached != null) {
            return cached;
        }
        byte[] loaded = loadFontBytes();
        CACHED_TTF_BYTES.compareAndSet(null, loaded);
        return loaded;
    }

    private static byte[] loadFontBytes() {
        try (InputStream stream = DesktopUiFont.class.getResourceAsStream(FONT_RESOURCE)) {
            if (stream == null) {
                throw new IllegalStateException("Bundled UI font resource missing: " + FONT_RESOURCE);
            }
            return stream.readAllBytes();
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to read bundled UI font resource: " + FONT_RESOURCE, ex);
        }
    }

    private static BitmapFont uploadAtlas(AtlasData atlas) {
        Pixmap pixmap = new Pixmap(atlas.width(), atlas.height(), Pixmap.Format.RGBA8888);
        Texture texture = null;
        boolean transferred = false;
        try {
            ByteBuffer pixels = pixmap.getPixels();
            pixels.clear();
            pixels.put(atlas.rgbaBytes());
            pixels.flip();
            texture = new Texture(pixmap);
            texture.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
            texture.setWrap(Texture.TextureWrap.ClampToEdge, Texture.TextureWrap.ClampToEdge);

            BitmapFont.BitmapFontData data = atlas.parseBitmapFontData();
            BitmapFont font = new BitmapFont(data, new TextureRegion(texture), false);
            font.setOwnsTexture(true);
            font.getData().markupEnabled = false;
            font.getData().setScale(1.0f / atlas.dpiScale());
            transferred = true;
            return font;
        } finally {
            if (!transferred) {
                DesktopResources.dispose(texture, pixmap);
            } else {
                DesktopResources.dispose(pixmap);
            }
        }
    }

    private static BitmapFont createFallbackFont() {
        BitmapFont fallback = new BitmapFont();
        fallback.getData().markupEnabled = false;
        fallback.getRegion().getTexture().setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
        return fallback;
    }

    private static List<Character> supportedCharacters(STBTTFontinfo fontInfo, CharSequence extraCharacters) {
        var chars = new LinkedHashSet<Character>((126 - 32 + 1) + EXTRA_CHARS.length + extraCharacters.length());
        for (char c = 32; c <= 126; c++) {
            chars.add(c);
        }
        for (char extra : EXTRA_CHARS) {
            chars.add(extra);
        }
        extraCharacters.codePoints().forEach(cp -> {
            if (cp > 32
                    && cp <= Character.MAX_VALUE
                    && cp != 127
                    && !Character.isISOControl(cp)
                    && !Character.isSurrogate((char) cp)
                    && STBTruetype.stbtt_FindGlyphIndex(fontInfo, cp) != 0) {
                chars.add((char) cp);
            }
        });
        return new ArrayList<>(chars);
    }

    private static String buildFntDescriptor(
            int pixelSize, int lineHeight, int base, int scaleW, int scaleH, List<GlyphMetrics> glyphs) {
        GlyphMetrics fallbackGlyph = null;
        for (GlyphMetrics glyph : glyphs) {
            if (glyph.ch() == '?') {
                fallbackGlyph = glyph;
                break;
            }
        }
        int totalChars = glyphs.size() + (fallbackGlyph != null ? 1 : 0);
        var descriptor = new StringBuilder(4096);
        descriptor.append("""
                info face="OpenReunionSans" size=%d bold=0 italic=0 charset="" unicode=1 stretchH=100 smooth=1 aa=1 padding=0,0,0,0 spacing=2,2
                common lineHeight=%d base=%d scaleW=%d scaleH=%d pages=1 packed=0
                page id=0 file="desktop-ui-font.png"
                chars count=%d
                """.formatted(pixelSize, lineHeight, base, scaleW, scaleH, totalChars));
        if (fallbackGlyph != null) {
            appendCharLine(descriptor, 0, fallbackGlyph);
        }
        for (GlyphMetrics glyph : glyphs) {
            appendCharLine(descriptor, glyph.ch(), glyph);
        }
        return descriptor.toString();
    }

    private static void appendCharLine(StringBuilder descriptor, int id, GlyphMetrics glyph) {
        descriptor.append("char id=%d x=%d y=%d width=%d height=%d xoffset=%d yoffset=%d xadvance=%d page=0 chnl=15\n"
                .formatted(
                        id,
                        glyph.srcX(),
                        glyph.srcY(),
                        glyph.width(),
                        glyph.height(),
                        glyph.xoffset(),
                        glyph.yoffset(),
                        glyph.xadvance()));
    }

    static int nextPowerOfTwo(int value) {
        if (value <= 1) {
            return 1;
        }
        if (value > MAX_POWER_OF_TWO) {
            throw new IllegalArgumentException("Atlas dimension exceeds maximum power of two: " + value);
        }
        int candidate = 1;
        while (candidate < value) {
            candidate <<= 1;
        }
        return candidate;
    }

    private static final class InMemoryFntHandle extends FileHandle {
        private final byte[] bytes;

        InMemoryFntHandle(String fntDescriptor) {
            super("desktop-ui-font.fnt");
            this.bytes = fntDescriptor.getBytes(StandardCharsets.UTF_8);
        }

        @Override
        public InputStream read() {
            return new ByteArrayInputStream(bytes);
        }

        @Override
        public FileHandle parent() {
            return new FileHandle(".");
        }
    }
}
