package org.openreunion.media.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.media.format.vec.VecDecoder;
import org.openreunion.media.format.vec.VecFormatException;
import org.openreunion.media.format.vec.VecModel;

class MediaPresentationSurveyTest {
    @Test
    @DisplayName(
            "PcmResampler converts small, 1-sample, and large >=62,175-sample clips at 44.1/96/192 kHz without integer overflow")
    void resamplesSmallAndLargeSfxClipsWithoutOverflow() {
        var silentClip = new PreparedSfxClip(
                1_000_000.0 / (256 - 174), new byte[] {(byte) 128, (byte) 128, (byte) 128, (byte) 128});
        short[] silentPcm = silentClip.resampleToStereo(44_100);
        assertThat(silentPcm.length).isGreaterThanOrEqualTo(2);
        for (short s : silentPcm) {
            assertThat(s).isZero();
        }

        var singleSample = new PreparedSfxClip(1_000_000.0 / (256 - 174), new byte[] {(byte) 200});
        short[] singlePcm = singleSample.resampleToStereo(44_100);
        assertThat(singlePcm.length).isGreaterThanOrEqualTo(2);
        assertThat(singlePcm[0]).isPositive().isEqualTo(singlePcm[1]);

        // Verify exact divisor -> Hz ratio length scaling (divisor 56 -> 5,000 Hz vs divisor 206 -> 20,000 Hz).
        byte[] ramp = new byte[] {0, 64, (byte) 128, (byte) 192, (byte) 255};
        var slowClip = new PreparedSfxClip(5_000.0, ramp);
        var fastClip = new PreparedSfxClip(20_000.0, ramp);
        short[] slowOut = slowClip.resampleToStereo(44_100);
        short[] fastOut = fastClip.resampleToStereo(44_100);
        assertThat(slowOut.length).isGreaterThan(fastOut.length * 3);

        var loudClip = new PreparedSfxClip(20_000.0, new byte[] {(byte) 255, 0, (byte) 255, 0});
        short[] loudPcm = loudClip.resampleToStereo(44_100);
        assertThat(loudPcm.length % 2).isZero();
        boolean nonZero = false;
        for (int i = 0; i < loudPcm.length; i += 2) {
            assertThat(loudPcm[i]).isEqualTo(loudPcm[i + 1]);
            if (loudPcm[i] != 0) {
                nonZero = true;
            }
        }
        assertThat(nonZero).isTrue();

        // Large-clip overflow regression (formerly srcCount * targetSampleRateHz wrapped 32-bit int negative).
        byte[] largeUnsigned = new byte[62_175];
        for (int i = 0; i < largeUnsigned.length; i++) {
            largeUnsigned[i] = (i & 1) == 0 ? (byte) 200 : (byte) 56;
        }
        double minRate = 1_000_000.0 / (256 - 56);
        var largeClip = new PreparedSfxClip(minRate, largeUnsigned);
        for (int rate : new int[] {44_100, 96_000, 192_000}) {
            short[] resampled = largeClip.resampleToStereo(rate);
            int expectedMinFrames = (int) Math.floor(((double) largeUnsigned.length * rate) / minRate) - 2;
            assertThat(resampled.length / 2).isGreaterThanOrEqualTo(expectedMinFrames);
        }

        assertThatThrownBy(() -> PcmResampler.resampleUnsignedMonoToStereo(null, 5_000.0, 44_100))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> silentClip.resampleToStereo(7_999)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> silentClip.resampleToStereo(192_001)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName(
            "VecViewportRenderer Cohen-Sutherland clips far offscreen crossing segments and skips degenerate viewports")
    void clipsCrossingVectorsWithoutDroppingLongSegments() throws VecFormatException {
        byte[] syntheticVec = new byte[] {
            // rec len = 6 + 12 + 2 + 20 = 40
            40,
            0,
            // A = 2 verts: (-1024, -1024, 0) and (1024, 1024, 0) -> diagonal crossing
            2,
            0,
            0x00,
            (byte) 0xFC,
            0x00,
            (byte) 0xFC,
            0x00,
            0x00,
            0x00,
            0x04,
            0x00,
            0x04,
            0x00,
            0x00,
            // B = 1 edge: (1, 2)
            1,
            0,
            1,
            2,
            // C = 1 opaque row (20 zeros)
            1,
            0,
            0,
            0,
            0,
            0,
            0,
            0,
            0,
            0,
            0,
            0,
            0,
            0,
            0,
            0,
            0,
            0,
            0,
            0,
            0,
            0,
            // EOF marker 0xFFFF
            (byte) 0xFF,
            (byte) 0xFF
        };
        VecModel raw = VecDecoder.decode(syntheticVec);
        var model = new PreparedVecModel(raw);
        assertThat(model.recordCount()).isEqualTo(1);
        assertThat(model.totalVertexCount()).isEqualTo(2);
        assertThat(model.totalEdgeCount()).isEqualTo(1);

        var canvas = new IndexedCanvas();
        canvas.clear(0x77);
        // Segment y = x does not intersect [20..39] x [60..79] and must leave all pixels untouched.
        VecViewportRenderer.drawClippedSegment(canvas, -2000.0, -2000.0, 2000.0, 2000.0, 20, 60, 39, 79, 0x42);
        for (int y = 0; y < IndexedCanvas.HEIGHT; y++) {
            for (int x = 0; x < IndexedCanvas.WIDTH; x++) {
                assertThat(canvas.pixelAt(x, y)).isEqualTo(0x77);
            }
        }
        // Far diagonal crossing segment y = x + 40 with both endpoints way outside [20..39] x [60..79]
        VecViewportRenderer.drawClippedSegment(canvas, -2000.0, -1960.0, 2000.0, 2040.0, 20, 60, 39, 79, 0x42);
        boolean drewInside = false;
        for (int y = 0; y < IndexedCanvas.HEIGHT; y++) {
            for (int x = 0; x < IndexedCanvas.WIDTH; x++) {
                boolean inside = x >= 20 && x <= 39 && y >= 60 && y <= 79;
                if (!inside) {
                    assertThat(canvas.pixelAt(x, y)).isEqualTo(0x77);
                } else if (canvas.pixelAt(x, y) == 0x42) {
                    drewInside = true;
                }
            }
        }
        assertThat(drewInside).isTrue();

        // Degenerate zero-width / zero-height viewports must be safe no-ops.
        VecViewportRenderer.renderWireframe(canvas, model, 10, 10, 0, 20, 0.0, 0.0, 0x40, 0x42, 0x44, 0x46);
        VecViewportRenderer.renderWireframe(canvas, model, 10, 10, 20, -5, 0.0, 0.0, 0x40, 0x42, 0x44, 0x46);
    }
}
