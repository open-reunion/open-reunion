package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.openreunion.desktop.scaling.IntegerViewportPolicy;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.ui.geometry.ScenePoint;
import org.openreunion.ui.geometry.SceneViewport;

class FractionalHiDpiSeamRoundTripTest {

    static List<Arguments> viewportDimensionPairs() {
        return List.of(
                Arguments.of("1000x700 @ 1.0x", 1000, 700, 1000, 700),
                Arguments.of("1000x700 @ 1.25x (Wayland)", 1000, 700, 1250, 875),
                Arguments.of("1536x864 @ 1.25x (1920x1080)", 1536, 864, 1920, 1080),
                Arguments.of("1920x1080 @ 1.0x", 1920, 1080, 1920, 1080),
                Arguments.of("1280x800 @ 1.5x (1920x1200)", 1280, 800, 1920, 1200),
                Arguments.of("1280x800 @ 1.0x", 1280, 800, 1280, 800),
                Arguments.of("1600x900 @ 1.0x (pillarboxed)", 1600, 900, 1600, 900),
                Arguments.of("1001x703 @ 1.0x (odd resize)", 1001, 703, 1001, 703));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("viewportDimensionPairs")
    @DisplayName("IntegerViewportPolicy round-trips all 64,000 canonical texels and margins cleanly across HiDPI sizes")
    void integerPolicyRoundTripsBetweenPhysicalQuadAndLogicalPointer(
            String label, int logicalW, int logicalH, int physicalW, int physicalH) {
        SceneViewport physicalVp = IntegerViewportPolicy.INSTANCE.physicalViewport(320, 200, physicalW, physicalH);
        SceneViewport logicalVp =
                IntegerViewportPolicy.INSTANCE.logicalViewport(320, 200, logicalW, logicalH, physicalW, physicalH);
        for (int py = 0; py < physicalH; py++) {
            for (int px = 0; px < physicalW; px++) {
                double centreX = px + 0.5;
                double centreY = py + 0.5;
                Optional<ScenePoint> physHit = physicalVp.viewportToScene(centreX, centreY);
                double logicalX = (centreX * logicalW) / physicalW;
                double logicalY = (centreY * logicalH) / physicalH;
                Optional<ScenePoint> logicalHit = logicalVp.viewportToScene(logicalX, logicalY);
                assertThat(logicalHit).isEqualTo(physHit);
            }
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("viewportDimensionPairs")
    @DisplayName("All 64,000 canonical 320x200 texels, edges, seams, and letterbox misses round-trip without drift")
    void allTexelsAndSeamsRoundTripBetweenGpuShaderAndPointer(
            String label, int logicalW, int logicalH, int physicalW, int physicalH) {
        SceneViewport logicalVp = OriginalCanvasPresenter.logicalViewport(logicalW, logicalH);
        SceneViewport physicalVp = OriginalCanvasPresenter.physicalViewport(physicalW, physicalH);

        float uVx = (float) physicalVp.offsetX();
        float uVy = (float) physicalVp.offsetY();
        float uVw = (float) physicalVp.scaledWidth();
        float uVh = (float) physicalVp.scaledHeight();
        float uScale = (float) physicalVp.scale();

        // 1) Sweep all 64,000 texels: centre + 4 interior sub-texel margins round-trip strictly back to (cx, cy).
        double eps = 1e-4;
        for (int cy = 0; cy < IndexedCanvas.HEIGHT; cy++) {
            for (int cx = 0; cx < IndexedCanvas.WIDTH; cx++) {
                var centrePt = logicalVp.viewportToScene(
                        logicalVp.offsetX() + ((cx + 0.5) * logicalVp.scale()),
                        logicalVp.offsetY() + ((cy + 0.5) * logicalVp.scale()));
                assertThat(centrePt).contains(new ScenePoint(cx, cy));

                double[][] interiorSamples = {
                    {cx + eps, cy + eps},
                    {cx + 1.0 - eps, cy + eps},
                    {cx + eps, cy + 1.0 - eps},
                    {cx + 1.0 - eps, cy + 1.0 - eps}
                };
                for (double[] s : interiorSamples) {
                    var edgeVp = logicalVp.sceneToViewport(s[0], s[1]);
                    assertThat(logicalVp.viewportToScene(edgeVp.x(), edgeVp.y()))
                            .contains(new ScenePoint(cx, cy));
                }

                // Physical centre falls inside [vx, vx+vw) x [vy, vy+vh) and matches shader texel lookup
                double physCentreX = physicalVp.offsetX() + ((cx + 0.5) * physicalVp.scale());
                double physCentreY = physicalVp.offsetY() + ((cy + 0.5) * physicalVp.scale());
                assertThat(physicalVp.viewportToScene(physCentreX, physCentreY)).contains(new ScenePoint(cx, cy));
                int[] shaderTexel =
                        simulateShaderSample((float) physCentreX, (float) physCentreY, uVx, uVy, uVw, uVh, uScale);
                assertThat(shaderTexel).containsExactly(cx, cy);
            }
        }

        // 2) Sweep every physical backbuffer pixel (px, py): shader and logical pointer transforms never disagree.
        for (int py = 0; py < physicalH; py++) {
            for (int px = 0; px < physicalW; px++) {
                float centreX = px + 0.5f;
                float centreY = py + 0.5f;
                int[] shader = simulateShaderSample(centreX, centreY, uVx, uVy, uVw, uVh, uScale);
                Optional<ScenePoint> physHit = physicalVp.viewportToScene(centreX, centreY);
                double logicalX = ((px + 0.5) * logicalW) / physicalW;
                double logicalY = ((py + 0.5) * logicalH) / physicalH;
                Optional<ScenePoint> logicalHit = logicalVp.viewportToScene(logicalX, logicalY);

                if (shader == null) {
                    assertThat(physHit).isEmpty();
                    assertThat(logicalHit).isEmpty();
                } else {
                    assertThat(physHit).contains(new ScenePoint(shader[0], shader[1]));
                    assertThat(logicalHit).contains(new ScenePoint(shader[0], shader[1]));
                }
            }
        }

        // 3) Explicit seam transitions across Toolbar bottom (y=32 vs y=33) and Page Arrow left edge (x=287 vs x=288)
        double[] seamYs = {32.5, 33.5};
        for (int syIdx = 0; syIdx < seamYs.length; syIdx++) {
            var lp = logicalVp.sceneToViewport(160.5, seamYs[syIdx]);
            assertThat(logicalVp.viewportToScene(lp.x(), lp.y())).contains(new ScenePoint(160, 32 + syIdx));
        }
        double[] seamXs = {287.5, 288.5};
        for (int sxIdx = 0; sxIdx < seamXs.length; sxIdx++) {
            var lp = logicalVp.sceneToViewport(seamXs[sxIdx], 16.5);
            assertThat(logicalVp.viewportToScene(lp.x(), lp.y())).contains(new ScenePoint(287 + sxIdx, 16));
        }

        // 4) Immediate 1px physical misses outside scaled viewport into letterbox / pillarbox bars
        int leftOut = (int) Math.floor(physicalVp.offsetX()) - 1;
        int rightOut = (int) Math.ceil(physicalVp.offsetX() + physicalVp.scaledWidth());
        int topOut = (int) Math.floor(physicalVp.offsetY()) - 1;
        int bottomOut = (int) Math.ceil(physicalVp.offsetY() + physicalVp.scaledHeight());
        if (leftOut >= 0) {
            assertOutsidePixelMisses(
                    physicalVp, logicalVp, logicalW, logicalH, physicalW, physicalH, leftOut, physicalH / 2);
        }
        if (rightOut < physicalW) {
            assertOutsidePixelMisses(
                    physicalVp, logicalVp, logicalW, logicalH, physicalW, physicalH, rightOut, physicalH / 2);
        }
        if (topOut >= 0) {
            assertOutsidePixelMisses(
                    physicalVp, logicalVp, logicalW, logicalH, physicalW, physicalH, physicalW / 2, topOut);
        }
        if (bottomOut < physicalH) {
            assertOutsidePixelMisses(
                    physicalVp, logicalVp, logicalW, logicalH, physicalW, physicalH, physicalW / 2, bottomOut);
        }
    }

    private static void assertOutsidePixelMisses(
            SceneViewport physicalVp, SceneViewport logicalVp, int lw, int lh, int pw, int ph, int px, int py) {
        double physX = px + 0.5;
        double physY = py + 0.5;
        assertThat(physicalVp.viewportToScene(physX, physY)).isEmpty();
        assertThat(logicalVp.viewportToScene((physX * lw) / pw, (physY * lh) / ph))
                .isEmpty();
        assertThat(simulateShaderSample(
                        (float) physX,
                        (float) physY,
                        (float) physicalVp.offsetX(),
                        (float) physicalVp.offsetY(),
                        (float) physicalVp.scaledWidth(),
                        (float) physicalVp.scaledHeight(),
                        (float) physicalVp.scale()))
                .isNull();
    }

    private static int[] simulateShaderSample(
            float centreX, float centreY, float uVx, float uVy, float uVw, float uVh, float uScale) {
        if (centreX < uVx || centreX >= uVx + uVw || centreY < uVy || centreY >= uVy + uVh) {
            return null;
        }
        int cx = Math.clamp((int) Math.floor((centreX - uVx) / uScale), 0, 319);
        int cy = Math.clamp((int) Math.floor((centreY - uVy) / uScale), 0, 199);
        return new int[] {cx, cy};
    }
}
