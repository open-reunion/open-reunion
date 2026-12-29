package org.openreunion.desktop.cutscene;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CutsceneArtworkOverrideTest {
    @Test
    @DisplayName("CutsceneArtworkOverride defensively copies pixel bytes and preserves value equality")
    void defensivelyCopiesPixelsAndPreservesValueEquality() {
        byte[] source = {1, 2, 3, (byte) 255, 4, 5, 6, 0};
        var first = new CutsceneArtworkOverride(2, 1, source);
        source[0] = 99;

        assertThat(first.rgba8888()[0]).isEqualTo((byte) 1);
        byte[] copy = first.rgba8888();
        copy[1] = 88;
        assertThat(first.rgba8888()[1]).isEqualTo((byte) 2);

        var second = new CutsceneArtworkOverride(2, 1, new byte[] {1, 2, 3, (byte) 255, 4, 5, 6, 0});
        var different = new CutsceneArtworkOverride(2, 1, new byte[] {1, 2, 3, (byte) 255, 4, 5, 7, 0});
        assertThat(first).isEqualTo(second);
        assertThat(first.hashCode()).isEqualTo(second.hashCode());
        assertThat(first).isNotEqualTo(different);
        assertThat(first.toString()).contains("width=2", "height=1", "byteCount=8");
    }

    @ParameterizedTest(name = "rejects invalid dimensions {0}x{1}")
    @CsvSource({"0, 1", "1, 0", "-1, 4", "4, -2"})
    @DisplayName("CutsceneArtworkOverride rejects non-positive width or height")
    void rejectsNonPositiveDimensions(int width, int height) {
        assertThatThrownBy(() -> new CutsceneArtworkOverride(width, height, new byte[4]))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("CutsceneArtworkOverride rejects null pixel buffer and byte-length mismatches")
    void rejectsNullOrMismatchedBuffer() {
        assertThatThrownBy(() -> new CutsceneArtworkOverride(1, 1, null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new CutsceneArtworkOverride(2, 2, new byte[12]))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("CutsceneArtworkOverrideSource.none returns empty for slides and stills")
    void noneReturnsEmptyOptionals() {
        CutsceneArtworkOverrideSource source = CutsceneArtworkOverrideSource.none();

        assertThat(source.loadSlideOverride("INTROP/3X")).isEmpty();
        assertThat(source.loadStillOverride("INTRO/ATTACK.PIC")).isEmpty();
        assertThat(CutsceneArtworkOverrideSource.none()).isSameAs(source);
    }
}
