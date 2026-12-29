package org.openreunion.ui.geometry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class SceneViewportTest {
    @Test
    @DisplayName(
            "Centred uniform viewport aligns forward/inverse transforms and rejects margins, zero extent, and nonfinite inputs")
    void mapsCentredViewportsAndRejectsEdgesAndInvalidInputs() {
        var logical = new SceneViewport(320, 200, 1000.0, 700.0);
        assertThat(logical.hasPositiveExtent()).isTrue();
        assertThat(logical.scale()).isEqualTo(3.125);
        assertThat(logical.offsetX()).isZero();
        assertThat(logical.offsetY()).isEqualTo(37.5);

        // 125% fractional framebuffer scale (1250x875) preserves exact proportional mapping.
        var hidpi = new SceneViewport(320, 200, 1250.0, 875.0);
        assertThat(hidpi.scale()).isEqualTo(3.90625);
        assertThat(hidpi.offsetY()).isEqualTo(46.875);

        var centreLogical = logical.sceneToViewport(75.5, 48.5);
        var centreHidpi = hidpi.sceneToViewport(75.5, 48.5);
        assertThat(logical.viewportToScene(centreLogical.x(), centreLogical.y()))
                .contains(new ScenePoint(75, 48));
        assertThat(hidpi.viewportToScene(centreHidpi.x(), centreHidpi.y())).contains(new ScenePoint(75, 48));

        // Top-left inclusive corner hits (0,0); top letterbox margin and exclusive right/bottom edges reject.
        assertThat(logical.viewportToScene(0.0, 37.5)).contains(new ScenePoint(0, 0));
        assertThat(logical.viewportToScene(0.0, 37.49)).isEmpty();
        assertThat(logical.viewportToScene(1000.0, 37.5)).isEmpty();
        assertThat(logical.viewportToScene(0.0, 662.5)).isEmpty();
        assertThat(logical.viewportToScene(Double.NaN, 100.0)).isEmpty();
        assertThat(logical.viewportToScene(100.0, Double.POSITIVE_INFINITY)).isEmpty();
        assertThat(logical.viewportToScene(Double.NEGATIVE_INFINITY, 100.0)).isEmpty();

        // Pillarbox (1920x1080) rejects horizontal letterbox margins.
        var wide = new SceneViewport(320, 200, 1920.0, 1080.0);
        assertThat(wide.offsetX()).isEqualTo(96.0);
        assertThat(wide.viewportToScene(95.99, 100.0)).isEmpty();
        assertThat(wide.viewportToScene(96.0, 0.0)).contains(new ScenePoint(0, 0));

        // Zero-extent viewport rejects all pointer coordinates safely without dividing by zero.
        var zeroWidth = new SceneViewport(320, 200, 0.0, 700.0);
        var zeroBoth = new SceneViewport(320, 200, 0.0, 0.0);
        assertThat(zeroWidth.hasPositiveExtent()).isFalse();
        assertThat(zeroBoth.viewportToScene(100.0, 100.0)).isEmpty();
        assertThatThrownBy(() -> zeroWidth.sceneToViewport(10.0, 10.0)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("Explicit-bounds viewport preserves integer margins and fractional DPI-projected pointer sync")
    void mapsExplicitBoundsViewportsAndRejectsInvalidExplicitBounds() {
        // 320x200 integer 3x inside 1250x875 physical -> 960x600 at (145, 137)
        var physical = SceneViewport.withExplicitBounds(320, 200, 1250.0, 875.0, 145.0, 137.0, 3.0, 3.0);
        // Projected to 1000x700 logical at 1.25x -> (116.0, 109.6), scale 2.4
        var logical = SceneViewport.withExplicitBounds(320, 200, 1000.0, 700.0, 116.0, 109.6, 2.4, 2.4);

        assertThat(physical.scale()).isEqualTo(3.0);
        assertThat(physical.scaledWidth()).isEqualTo(960.0);
        assertThat(physical.scaledHeight()).isEqualTo(600.0);
        assertThat(physical.viewportToScene(144.99, 200.0)).isEmpty();
        assertThat(physical.viewportToScene(145.0, 137.0)).contains(new ScenePoint(0, 0));
        assertThat(physical.viewportToScene(1104.5, 736.5)).contains(new ScenePoint(319, 199));
        assertThat(physical.viewportToScene(1105.0, 736.5)).isEmpty();

        var logicalPt = logical.sceneToViewport(159.5, 99.5);
        assertThat(logical.viewportToScene(logicalPt.x(), logicalPt.y())).contains(new ScenePoint(159, 99));
        assertThat(logical.viewportToScene(115.99, 200.0)).isEmpty();
        assertThat(logical.viewportToScene(116.0, 109.6)).contains(new ScenePoint(0, 0));

        assertThat(SceneViewport.withExplicitBounds(320, 200, 0.0, 700.0, 0.0, 0.0, 1.0, 1.0)
                        .hasPositiveExtent())
                .isFalse();
        assertThatThrownBy(() -> SceneViewport.withExplicitBounds(320, 200, 1000.0, 700.0, 0.0, 0.0, 0.0, 1.0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SceneViewport.withExplicitBounds(320, 200, 1000.0, 700.0, -1.0, 0.0, 1.0, 1.0))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
