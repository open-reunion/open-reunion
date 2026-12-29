package org.openreunion.desktop.scaling;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.openreunion.ui.geometry.SceneViewport;

class ScalingReferenceEvaluatorTest {

    static List<Arguments> integerScaleCases() {
        return List.of(
                Arguments.of("320x200 @ 320x200 (1x)", 320, 200, 320, 200),
                Arguments.of("320x200 @ 640x400 (2x)", 320, 200, 640, 400),
                Arguments.of("320x200 @ 960x600 (3x)", 320, 200, 960, 600),
                Arguments.of("320x200 @ 1000x600 (3x exact integer offsetX=20)", 320, 200, 1000, 600),
                Arguments.of("320x200 @ 1280x800 (4x)", 320, 200, 1280, 800),
                Arguments.of("320x200 @ 1920x1200 (6x)", 320, 200, 1920, 1200),
                Arguments.of("640x480 @ 640x480 (1x Mode 12h)", 640, 480, 640, 480),
                Arguments.of("640x480 @ 1280x960 (2x Mode 12h)", 640, 480, 1280, 960));
    }

    static List<Arguments> fractionalScaleCases() {
        return List.of(
                Arguments.of("320x200 @ 1000x700 (3.125x)", 320, 200, 1000, 700),
                Arguments.of("320x200 @ 1250x875 (3.90625x Wayland)", 320, 200, 1250, 875),
                Arguments.of("320x200 @ 1920x1080 (5.4x)", 320, 200, 1920, 1080),
                Arguments.of("320x200 @ 1600x900 (4.5x)", 320, 200, 1600, 900),
                Arguments.of("320x200 @ 1001x703 (odd)", 320, 200, 1001, 703),
                Arguments.of("640x480 @ 1250x875 (1.8229x Mode 12h)", 640, 480, 1250, 875),
                Arguments.of("640x480 @ 400x300 (0.625x Mode 12h downscale)", 640, 480, 400, 300));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("integerScaleCases")
    @DisplayName("PIXEL_ART matches NEAREST bit-identically across all pixels at exact integer scales")
    void pixelArtEqualsNearestAtIntegerScales(String label, int sceneW, int sceneH, int fbW, int fbH) {
        byte[] source = buildStrokePattern(sceneW, sceneH);
        SceneViewport vp = UniformViewportPolicy.INSTANCE.physicalViewport(sceneW, sceneH, fbW, fbH);
        byte[] nearest = ScalingReferenceEvaluator.evaluateNearest(source, sceneW, sceneH, vp, fbW, fbH);
        byte[] pixelArt = ScalingReferenceEvaluator.evaluatePixelArt(source, sceneW, sceneH, vp, fbW, fbH);
        assertThat(pixelArt).isEqualTo(nearest);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("fractionalScaleCases")
    @DisplayName("PIXEL_ART preserves exact black margins, 0-diff interiors, and convex-hull seam bounds")
    void pixelArtPreservesInteriorsAndBoundedSeams(String label, int sceneW, int sceneH, int fbW, int fbH) {
        byte[] source = buildStrokePattern(sceneW, sceneH);
        SceneViewport vp = UniformViewportPolicy.INSTANCE.physicalViewport(sceneW, sceneH, fbW, fbH);
        byte[] actual = ScalingReferenceEvaluator.evaluatePixelArt(source, sceneW, sceneH, vp, fbW, fbH);

        for (int py = 0; py < fbH; py++) {
            for (int px = 0; px < fbW; px++) {
                int off = ((py * fbW) + px) * 4;
                int r = actual[off] & 0xFF;
                int g = actual[off + 1] & 0xFF;
                int b = actual[off + 2] & 0xFF;
                int a = actual[off + 3] & 0xFF;

                var cls = ScalingReferenceEvaluator.classifyPixelArtPixel(px, py, vp, sceneW, sceneH);
                switch (cls) {
                    case ScalingReferenceEvaluator.PixelClass.Outside() -> {
                        assertThat(r).isZero();
                        assertThat(g).isZero();
                        assertThat(b).isZero();
                        assertThat(a).isEqualTo(255);
                    }
                    case ScalingReferenceEvaluator.PixelClass.Interior(int cx, int cy) -> {
                        int srcOff = ((cy * sceneW) + cx) * 4;
                        assertThat(r).isEqualTo(source[srcOff] & 0xFF);
                        assertThat(g).isEqualTo(source[srcOff + 1] & 0xFF);
                        assertThat(b).isEqualTo(source[srcOff + 2] & 0xFF);
                        assertThat(a).isEqualTo(255);
                    }
                    case ScalingReferenceEvaluator.PixelClass.Seam(int x0, int y0, int x1, int y1) -> {
                        int[] bounds = neighbourChannelBounds(source, sceneW, x0, y0, x1, y1);
                        assertThat(r).isBetween(bounds[0], bounds[1]);
                        assertThat(g).isBetween(bounds[2], bounds[3]);
                        assertThat(b).isBetween(bounds[4], bounds[5]);
                        assertThat(a).isEqualTo(255);
                    }
                }
            }
        }
    }

    @Test
    @DisplayName("PIXEL_ART keeps 1-px vertical stroke energy uniform at 1250x875 unlike GL_NEAREST width jitter")
    void pixelArtEliminatesOnePixelStrokeEnergyJitter() {
        int sceneW = 320;
        int sceneH = 200;
        int fbW = 1250;
        int fbH = 875;
        byte[] bars = new byte[sceneW * sceneH * 4];
        for (int y = 0; y < sceneH; y++) {
            for (int x = 0; x < sceneW; x++) {
                int off = ((y * sceneW) + x) * 4;
                // Isolated 1-px white vertical bars spaced 6 px apart (CHARSET1 stroke cadence)
                boolean lit = (x >= 10 && x <= 300) && ((x - 10) % 6 == 0);
                byte v = lit ? (byte) 0xFF : 0;
                bars[off] = v;
                bars[off + 1] = v;
                bars[off + 2] = v;
                bars[off + 3] = (byte) 0xFF;
            }
        }

        SceneViewport vp = UniformViewportPolicy.INSTANCE.physicalViewport(sceneW, sceneH, fbW, fbH);
        byte[] nearest = ScalingReferenceEvaluator.evaluateNearest(bars, sceneW, sceneH, vp, fbW, fbH);
        byte[] pixelArt = ScalingReferenceEvaluator.evaluatePixelArt(bars, sceneW, sceneH, vp, fbW, fbH);

        int py = (int) Math.floor(vp.offsetY() + (50.5 * vp.scale()));
        double minNearestSum = Double.MAX_VALUE;
        double maxNearestSum = 0.0;
        double minPixelArtSum = Double.MAX_VALUE;
        double maxPixelArtSum = 0.0;

        for (int sx = 10; sx <= 298; sx += 6) {
            int pxStart = Math.max(0, (int) Math.floor(vp.offsetX() + ((sx - 0.5) * vp.scale())));
            int pxEnd = Math.min(fbW - 1, (int) Math.ceil(vp.offsetX() + ((sx + 1.5) * vp.scale())));
            double nSum = 0.0;
            double pSum = 0.0;
            for (int px = pxStart; px <= pxEnd; px++) {
                int off = ((py * fbW) + px) * 4;
                nSum += nearest[off] & 0xFF;
                pSum += pixelArt[off] & 0xFF;
            }
            minNearestSum = Math.min(minNearestSum, nSum);
            maxNearestSum = Math.max(maxNearestSum, nSum);
            minPixelArtSum = Math.min(minPixelArtSum, pSum);
            maxPixelArtSum = Math.max(maxPixelArtSum, pSum);
        }

        // Plain GL_NEAREST swings between 3 and 4 physical pixels (255 energy swing = 1 full texel!)
        assertThat(maxNearestSum - minNearestSum).isGreaterThanOrEqualTo(250.0);
        // Sharp-Bilinear keeps per-stroke integrated brightness nearly constant across all positions
        assertThat(maxPixelArtSum - minPixelArtSum).isLessThanOrEqualTo(12.0);
    }

    @Test
    @DisplayName("INTEGER reference produces uniform whole-pixel blocks and opaque black margins on 1250x875")
    void integerReferenceProducesExactBlocksAndBlackMargins() {
        byte[] source = buildStrokePattern(320, 200);
        SceneViewport vp = IntegerViewportPolicy.INSTANCE.physicalViewport(320, 200, 1250, 875);
        byte[] integerImg = ScalingReferenceEvaluator.evaluateNearest(source, 320, 200, vp, 1250, 875);

        // Top margin py = 0..136 is pure opaque black
        for (int py = 0; py < 137; py++) {
            int off = (py * 1250 + 625) * 4;
            assertThat(integerImg[off] & 0xFF).isZero();
            assertThat(integerImg[off + 3] & 0xFF).isEqualTo(255);
        }
        // Every texel maps to an exact 3x3 uniform block at (145 + cx*3, 137 + cy*3)
        for (int cy = 0; cy < 200; cy += 17) {
            for (int cx = 0; cx < 320; cx += 19) {
                int srcOff = ((cy * 320) + cx) * 4;
                for (int dy = 0; dy < 3; dy++) {
                    for (int dx = 0; dx < 3; dx++) {
                        int px = 145 + (cx * 3) + dx;
                        int py = 137 + (cy * 3) + dy;
                        int off = ((py * 1250) + px) * 4;
                        assertThat(integerImg[off]).isEqualTo(source[srcOff]);
                        assertThat(integerImg[off + 1]).isEqualTo(source[srcOff + 1]);
                        assertThat(integerImg[off + 2]).isEqualTo(source[srcOff + 2]);
                        assertThat(integerImg[off + 3]).isEqualTo((byte) 0xFF);
                    }
                }
            }
        }
    }

    private static byte[] buildStrokePattern(int w, int h) {
        byte[] rgba = new byte[w * h * 4];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int off = ((y * w) + x) * 4;
                boolean stripe = ((x + y) % 5 == 0) || (x % 7 == 0);
                rgba[off] = stripe ? (byte) 0xFF : (byte) ((x * 3) & 0x7F);
                rgba[off + 1] = stripe ? (byte) 0xC8 : (byte) ((y * 5) & 0x7F);
                rgba[off + 2] = stripe ? (byte) 0x40 : (byte) 0x30;
                rgba[off + 3] = (byte) 0xFF;
            }
        }
        return rgba;
    }

    private static int[] neighbourChannelBounds(byte[] source, int w, int x0, int y0, int x1, int y1) {
        int[] minMax = {255, 0, 255, 0, 255, 0};
        int[][] coords = {{x0, y0}, {x1, y0}, {x0, y1}, {x1, y1}};
        for (int[] c : coords) {
            int off = ((c[1] * w) + c[0]) * 4;
            for (int ch = 0; ch < 3; ch++) {
                int v = source[off + ch] & 0xFF;
                minMax[ch * 2] = Math.min(minMax[ch * 2], v);
                minMax[ch * 2 + 1] = Math.max(minMax[ch * 2 + 1], v);
            }
        }
        return minMax;
    }
}
