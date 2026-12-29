package org.openreunion.desktop.scaling;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.openreunion.ui.geometry.ScenePoint;
import org.openreunion.ui.geometry.SceneViewport;

class ViewportSizingPolicyTest {

    static List<Arguments> hidpiCases() {
        return List.of(
                Arguments.of("320x200 @ 1000x700 -> 1250x875 (125% Wayland)", 320, 200, 1000, 700, 1250, 875),
                Arguments.of("320x200 @ 1280x800 -> 1920x1200 (150%)", 320, 200, 1280, 800, 1920, 1200),
                Arguments.of("320x200 @ 1001x703 (odd resize)", 320, 200, 1001, 703, 1001, 703),
                Arguments.of("640x480 @ 1000x700 -> 1250x875 (Mode 12h 125%)", 640, 480, 1000, 700, 1250, 875),
                Arguments.of("640x480 @ 400x300 (downscale fallback)", 640, 480, 400, 300, 400, 300));
    }

    @Test
    @DisplayName("UniformViewportPolicy matches standard centred SceneViewport geometry")
    void uniformViewportMatchesStandardSceneViewport() {
        ViewportSizingPolicy policy = UniformViewportPolicy.INSTANCE;
        SceneViewport expectedPhys = new SceneViewport(320, 200, 1250, 875);
        SceneViewport actualPhys = policy.physicalViewport(320, 200, 1250, 875);
        assertThat(actualPhys.scale()).isEqualTo(expectedPhys.scale());
        assertThat(actualPhys.offsetX()).isEqualTo(expectedPhys.offsetX());
        assertThat(actualPhys.offsetY()).isEqualTo(expectedPhys.offsetY());

        SceneViewport expectedLog = new SceneViewport(320, 200, 1000, 700);
        SceneViewport actualLog = policy.logicalViewport(320, 200, 1000, 700, 1250, 875);
        assertThat(actualLog.scale()).isEqualTo(expectedLog.scale());
        assertThat(actualLog.offsetX()).isEqualTo(expectedLog.offsetX());
        assertThat(actualLog.offsetY()).isEqualTo(expectedLog.offsetY());
    }

    @Test
    @DisplayName("IntegerViewportPolicy computes exact integer multiples and floors odd physical offsets")
    void integerViewportComputesWholeMultiplesAndFloorsOddOffsets() {
        ViewportSizingPolicy policy = IntegerViewportPolicy.INSTANCE;

        // 1250x875 -> 3x 320x200 = 960x600 at (145, 137)
        SceneViewport m13 = policy.physicalViewport(320, 200, 1250, 875);
        assertThat(m13.scale()).isEqualTo(3.0);
        assertThat(m13.scaledWidth()).isEqualTo(960.0);
        assertThat(m13.scaledHeight()).isEqualTo(600.0);
        assertThat(m13.offsetX()).isEqualTo(145.0);
        assertThat(m13.offsetY()).isEqualTo(137.0);

        // 1250x875 -> 1x 640x480 = 640x480 at (305, 197)
        SceneViewport m12 = policy.physicalViewport(640, 480, 1250, 875);
        assertThat(m12.scale()).isEqualTo(1.0);
        assertThat(m12.scaledWidth()).isEqualTo(640.0);
        assertThat(m12.scaledHeight()).isEqualTo(480.0);
        assertThat(m12.offsetX()).isEqualTo(305.0);
        assertThat(m12.offsetY()).isEqualTo(197.0);

        // Sub-native 400x300 for 640x480 falls back cleanly to uniform downscale
        SceneViewport downscale = policy.physicalViewport(640, 480, 400, 300);
        assertThat(downscale.scale()).isEqualTo(0.625);
        assertThat(downscale.scaledWidth()).isEqualTo(400.0);
        assertThat(downscale.scaledHeight()).isEqualTo(300.0);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("hidpiCases")
    @DisplayName("IntegerViewportPolicy keeps physical pixel centres and logical pointer coordinates synchronised")
    void integerViewportSynchronisesPhysicalAndLogicalPointers(
            String label, int sceneW, int sceneH, int logicalW, int logicalH, int physicalW, int physicalH) {
        ViewportSizingPolicy policy = IntegerViewportPolicy.INSTANCE;
        SceneViewport physVp = policy.physicalViewport(sceneW, sceneH, physicalW, physicalH);
        SceneViewport logVp = policy.logicalViewport(sceneW, sceneH, logicalW, logicalH, physicalW, physicalH);

        for (int py = 0; py < physicalH; py++) {
            for (int px = 0; px < physicalW; px++) {
                double physX = px + 0.5;
                double physY = py + 0.5;
                double logX = (physX * logicalW) / physicalW;
                double logY = (physY * logicalH) / physicalH;
                Optional<ScenePoint> physHit = physVp.viewportToScene(physX, physY);
                Optional<ScenePoint> logHit = logVp.viewportToScene(logX, logY);
                assertThat(logHit).isEqualTo(physHit);
            }
        }
    }
}
