package org.openreunion.media.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.media.format.vec.VecModel;
import org.openreunion.media.format.vec.VecRecord;

class RotationMatrix3dTest {
    private static final double TOLERANCE = 1e-12;

    @Test
    @DisplayName(
            "thirdDegreesToRadians converts cardinals, preserves sub-degree steps, wraps negatives, and handles int extremes")
    void convertsThirdDegreesToRadiansAccurately() {
        assertThat(RotationMatrix3d.thirdDegreesToRadians(0)).isEqualTo(0.0);
        assertThat(RotationMatrix3d.thirdDegreesToRadians(270)).isCloseTo(Math.PI * 0.5, within(TOLERANCE));
        assertThat(RotationMatrix3d.thirdDegreesToRadians(540)).isCloseTo(Math.PI, within(TOLERANCE));
        assertThat(RotationMatrix3d.thirdDegreesToRadians(810)).isCloseTo(Math.PI * 1.5, within(TOLERANCE));
        assertThat(RotationMatrix3d.thirdDegreesToRadians(1080)).isEqualTo(0.0);

        double r0 = RotationMatrix3d.thirdDegreesToRadians(0);
        double r1 = RotationMatrix3d.thirdDegreesToRadians(1);
        double r2 = RotationMatrix3d.thirdDegreesToRadians(2);
        double r5 = RotationMatrix3d.thirdDegreesToRadians(5);
        assertThat(r0).isLessThan(r1).isLessThan(r2).isLessThan(r5);

        assertThat(RotationMatrix3d.thirdDegreesToRadians(-1)).isEqualTo(RotationMatrix3d.thirdDegreesToRadians(1079));
        assertThat(RotationMatrix3d.thirdDegreesToRadians(-270)).isEqualTo(RotationMatrix3d.thirdDegreesToRadians(810));
        assertThat(RotationMatrix3d.thirdDegreesToRadians(-1080)).isEqualTo(0.0);
        assertThat(RotationMatrix3d.thirdDegreesToRadians(2165)).isEqualTo(r5);

        assertThat(RotationMatrix3d.thirdDegreesToRadians(Integer.MIN_VALUE))
                .isEqualTo(RotationMatrix3d.thirdDegreesToRadians(
                        Math.floorMod(Integer.MIN_VALUE, RotationMatrix3d.ANGLE_PERIOD_THIRD_DEGREES)));
        assertThat(RotationMatrix3d.thirdDegreesToRadians(Integer.MAX_VALUE))
                .isEqualTo(RotationMatrix3d.thirdDegreesToRadians(
                        Math.floorMod(Integer.MAX_VALUE, RotationMatrix3d.ANGLE_PERIOD_THIRD_DEGREES)));
    }

    @Test
    @DisplayName("computeInto validates target matrix dimensions and rejects null, malformed, or aliased rows")
    void validatesTargetMatrixShapeAndDistinctRows() {
        assertThatThrownBy(() -> RotationMatrix3d.computeInto(null, 0, 0, 0)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> RotationMatrix3d.computeInto(new double[2][3], 0, 0, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RotationMatrix3d.computeInto(new double[4][3], 0, 0, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RotationMatrix3d.computeInto(new double[3][2], 0, 0, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RotationMatrix3d.computeInto(new double[3][4], 0, 0, 0))
                .isInstanceOf(IllegalArgumentException.class);
        double[][] nullRow = new double[][] {new double[3], null, new double[3]};
        assertThatThrownBy(() -> RotationMatrix3d.computeInto(nullRow, 0, 0, 0))
                .isInstanceOf(IllegalArgumentException.class);
        double[] shared = new double[3];
        double[][] aliased = new double[][] {shared, shared, new double[3]};
        assertThatThrownBy(() -> RotationMatrix3d.computeInto(aliased, 0, 0, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName(
            "computeInto preserves row aliasing, canonical +0.0 cardinals, orthonormality, gimbal lock, wrap parity, and sub-degree steps")
    void preservesAliasingOrthonormalityWrappingAndSubDegreeSteps() {
        double[][] matrix = new double[3][3];
        double[] row0 = matrix[0];
        double[] row1 = matrix[1];
        double[] row2 = matrix[2];

        RotationMatrix3d.computeInto(matrix, 0, 0, 0);
        assertThat(matrix[0]).isSameAs(row0);
        assertThat(matrix[1]).isSameAs(row1);
        assertThat(matrix[2]).isSameAs(row2);
        assertRowClose(matrix[0], 1.0, 0.0, 0.0);
        assertRowClose(matrix[1], 0.0, -1.0, 0.0);
        assertRowClose(matrix[2], 0.0, 0.0, 1.0);
        assertPositiveZero(matrix[1][2]);
        assertPositiveZero(matrix[2][1]);

        RotationMatrix3d.computeInto(matrix, 270, 0, 0);
        assertRowClose(matrix[0], 0.0, 1.0, 0.0);
        assertRowClose(matrix[1], 1.0, 0.0, 0.0);
        assertRowClose(matrix[2], 0.0, 0.0, 1.0);
        assertPositiveZero(matrix[1][2]);
        assertPositiveZero(matrix[2][1]);

        RotationMatrix3d.computeInto(matrix, 0, 270, 0);
        assertRowClose(matrix[0], 0.0, 0.0, 1.0);
        assertRowClose(matrix[1], 0.0, -1.0, 0.0);
        assertRowClose(matrix[2], -1.0, 0.0, 0.0);
        assertPositiveZero(matrix[1][2]);
        assertPositiveZero(matrix[2][1]);

        RotationMatrix3d.computeInto(matrix, 0, 0, 270);
        assertRowClose(matrix[0], 1.0, 0.0, 0.0);
        assertRowClose(matrix[1], 0.0, 0.0, -1.0);
        assertRowClose(matrix[2], 0.0, -1.0, 0.0);

        RotationMatrix3d.computeInto(matrix, 540, 0, 0);
        assertPositiveZero(matrix[1][2]);
        RotationMatrix3d.computeInto(matrix, 0, 540, 0);
        assertPositiveZero(matrix[0][1]);
        assertPositiveZero(matrix[2][1]);

        int[][] samples = {
            {137, 511, 902},
            {-1, -2, -3},
            {1, 2, 5},
            {Integer.MIN_VALUE, Integer.MAX_VALUE, -2161},
            {269, 541, 809},
            {37, 270, 119},
            {37, 810, 119}
        };
        double[][] wrapped = new double[3][3];
        for (int[] sample : samples) {
            RotationMatrix3d.computeInto(matrix, sample[0], sample[1], sample[2]);
            assertOrthonormalAndMirroredY(matrix);
            RotationMatrix3d.computeInto(wrapped, sample[0] + 1080, sample[1] - 1080, sample[2] + 2160);
            assertThat(wrapped).isDeepEqualTo(matrix);
        }

        for (int step = 0; step < RotationMatrix3d.ANGLE_PERIOD_THIRD_DEGREES; step += 15) {
            RotationMatrix3d.computeInto(matrix, step, (step * 2) + 3, (step * 5) + 7);
            assertOrthonormalAndMirroredY(matrix);
        }

        // Consecutive 1/3-degree steps on Z alone must produce distinct matrices and projected values.
        double[][] step0 = new double[3][3];
        double[][] step1 = new double[3][3];
        double[][] step2 = new double[3][3];
        RotationMatrix3d.computeInto(step0, 0, 0, 300);
        RotationMatrix3d.computeInto(step1, 0, 0, 301);
        RotationMatrix3d.computeInto(step2, 0, 0, 302);
        assertThat(Arrays.deepEquals(step1, step0)).isFalse();
        assertThat(Arrays.deepEquals(step2, step1)).isFalse();
        assertThat(Arrays.deepEquals(step2, step0)).isFalse();

        var offAxis = new VecPart.Point(0, 100, 100);
        int p0 = offAxis.project(step0[1], 78);
        int p1 = offAxis.project(step1[1], 78);
        int p2 = offAxis.project(step2[1], 78);
        assertThat(p0 != p1 || p1 != p2).isTrue();
    }

    @Test
    @DisplayName(
            "VecPart.Point.project uses all three axes, rounds symmetrically away from zero, avoids right-angle floor artefacts, and wraps bytes")
    void pointProjectUsesAllAxesAndRoundsSymmetrically() {
        double[][] matrix = new double[3][3];
        RotationMatrix3d.computeInto(matrix, 270, 0, 0);
        var positiveX = new VecPart.Point(100, 0, 0);
        var negativeX = new VecPart.Point(-100, 0, 0);
        assertThat(positiveX.project(matrix[0], 64)).isZero();
        assertThat(negativeX.project(matrix[0], 64)).isZero();

        RotationMatrix3d.computeInto(matrix, 810, 0, 0);
        assertThat(positiveX.project(matrix[0], 64)).isZero();
        assertThat(negativeX.project(matrix[0], 64)).isZero();

        // Exact half-integer boundary: -128 * 64 * 500 / 65536 = -62.5 must round symmetrically to -63 vs +63.
        var boundary = new VecPart.Point(-128, 0, 0);
        RotationMatrix3d.computeInto(matrix, 0, 0, 0);
        assertThat(boundary.project(matrix[0], 64)).isEqualTo(-63);
        RotationMatrix3d.computeInto(matrix, 540, 0, 0);
        assertThat(boundary.project(matrix[0], 64)).isEqualTo(63);

        // Signed-byte truncation: 128 wraps to -128.
        var wrappedByte = new VecPart.Point(128, 0, 0);
        RotationMatrix3d.computeInto(matrix, 0, 0, 0);
        assertThat(wrappedByte.project(matrix[0], 64)).isEqualTo(boundary.project(matrix[0], 64));

        // Exercise non-zero Y and Z contributions and non-64 scales (50 and 78).
        var diag = new VecPart.Point(20, 40, -30);
        RotationMatrix3d.computeInto(matrix, 137, 511, 902);
        int dotScaled50 = diag.project(matrix[0], 50);
        int dotScaled78 = diag.project(matrix[0], 78);
        assertThat(Math.abs(dotScaled78)).isGreaterThan(Math.abs(dotScaled50));
        assertThat(new VecPart.Point(-20, -40, 30).project(matrix[0], 78)).isEqualTo(-dotScaled78);
        assertThat(new VecPart.Point(0, 40, 0).project(matrix[1], 78)).isNotZero();
        assertThat(new VecPart.Point(0, 0, -30).project(matrix[2], 78)).isNotZero();
    }

    @Test
    @DisplayName(
            "InfoBuyModelRenderer renders multi-part, two-sided, slot-swapped, and single-layer products with 1080-tick wrap equivalence")
    void infoBuyModelRendererUsesUnitMatrixAcrossProductVariants() {
        List<VecPart> fourParts = syntheticCubeAssembly(4);
        byte[] product1At67 = null;
        for (int product : new int[] {1, 4, 21, 27}) {
            var renderer = new InfoBuyModelRenderer(fourParts, product);
            byte[] at0 = renderInfoBuy(renderer, 0);
            byte[] at67 = renderInfoBuy(renderer, 67);
            byte[] atWrapped = renderInfoBuy(renderer, 67 + 1080);
            assertThat(at67).as("product %d tick 67 vs 0", product).isNotEqualTo(at0);
            assertThat(atWrapped).as("product %d wrap equivalence", product).isEqualTo(at67);
            if (product == 1) {
                product1At67 = at67;
            } else if (product == 4 || product == 27) {
                assertThat(at67)
                        .as("product %d differs from product 1", product)
                        .isNotEqualTo(product1At67);
            }
            assertBoundedShadedOutput(product, at67);
        }

        // Cover product 12/18 (two-sided + hidden faces), product 32 (slot 6/7 swap + offsets), and product 35 (single
        // layer).
        List<VecPart> elevenParts = syntheticCubeAssembly(11);
        for (int product : new int[] {12, 18, 32, 35}) {
            var renderer = new InfoBuyModelRenderer(elevenParts, product);
            byte[] at67 = renderInfoBuy(renderer, 67);
            byte[] atWrapped = renderInfoBuy(renderer, 67 + 1080);
            assertThat(atWrapped).as("product %d wrap equivalence", product).isEqualTo(at67);
            assertBoundedShadedOutput(product, at67);
        }
    }

    @Test
    @DisplayName(
            "VecViewportRenderer hologram wireframe clips edge-crossing segments, handles negative angles, rotates on sub-degree steps, and wraps at 1080")
    void hologramWireframeClipsRotatesSmoothlyAndWraps() {
        var model = new PreparedVecModel(new VecModel(List.of(syntheticCubeRecord(0, 0, 0, 400))));
        var base = new IndexedCanvas();
        var rotated = new IndexedCanvas();
        var wrapped = new IndexedCanvas();
        var negOne = new IndexedCanvas();
        var wrappedNegOne = new IndexedCanvas();
        base.clear(0x11);
        rotated.clear(0x11);
        wrapped.clear(0x11);
        negOne.clear(0x11);
        wrappedNegOne.clear(0x11);

        VecViewportRenderer.renderHologramWireframe(base, model, 0, 0, 300, 0x41);
        VecViewportRenderer.renderHologramWireframe(rotated, model, 45, 90, 300, 0x41);
        VecViewportRenderer.renderHologramWireframe(wrapped, model, 45 + 1080, 90 - 1080, 300 + 2160, 0x41);
        VecViewportRenderer.renderHologramWireframe(negOne, model, -1, 0, 300, 0x41);
        VecViewportRenderer.renderHologramWireframe(wrappedNegOne, model, 1079, 0, 300, 0x41);

        assertThat(rotated.pixelsCopy()).isNotEqualTo(base.pixelsCopy());
        assertThat(wrapped.pixelsCopy()).isEqualTo(rotated.pixelsCopy());
        assertThat(negOne.pixelsCopy()).isEqualTo(wrappedNegOne.pixelsCopy());
        assertHologramClipped(rotated, 0x11);

        // Wide cube crosses panel edges and must still clip strictly inside [125..202] x [49..113].
        var wideModel = new PreparedVecModel(new VecModel(List.of(syntheticCubeRecord(0, 0, 0, 1200))));
        var sub0 = new IndexedCanvas();
        var sub1 = new IndexedCanvas();
        var sub2 = new IndexedCanvas();
        sub0.clear(0x11);
        sub1.clear(0x11);
        sub2.clear(0x11);
        VecViewportRenderer.renderHologramWireframe(sub0, wideModel, 0, 0, 0, 0x41);
        VecViewportRenderer.renderHologramWireframe(sub1, wideModel, 1, 0, 0, 0x41);
        VecViewportRenderer.renderHologramWireframe(sub2, wideModel, 2, 0, 0, 0x41);
        assertHologramClipped(sub0, 0x11);
        assertHologramClipped(sub1, 0x11);
        assertHologramClipped(sub2, 0x11);
        boolean subDegreeChanged = !Arrays.equals(sub0.pixelsCopy(), sub1.pixelsCopy())
                || !Arrays.equals(sub1.pixelsCopy(), sub2.pixelsCopy());
        assertThat(subDegreeChanged).isTrue();
    }

    private static void assertBoundedShadedOutput(int product, byte[] frame) {
        int shadedPixels = 0;
        for (byte pixel : frame) {
            int colour = Byte.toUnsignedInt(pixel);
            if (colour != 0x40) {
                assertThat(colour).as("product %d colour", product).isBetween(0xC0, 0xEF);
                shadedPixels++;
            }
        }
        assertThat(shadedPixels).as("product %d shaded pixels", product).isPositive();
    }

    private static void assertHologramClipped(IndexedCanvas canvas, int bg) {
        int wirePixels = 0;
        for (int y = 0; y < IndexedCanvas.HEIGHT; y++) {
            for (int x = 0; x < IndexedCanvas.WIDTH; x++) {
                boolean inside = x >= VecViewportRenderer.COMMAND_ROOM_HOLO_X
                        && x < VecViewportRenderer.COMMAND_ROOM_HOLO_X + VecViewportRenderer.COMMAND_ROOM_HOLO_W
                        && y >= VecViewportRenderer.COMMAND_ROOM_HOLO_Y
                        && y < VecViewportRenderer.COMMAND_ROOM_HOLO_Y + VecViewportRenderer.COMMAND_ROOM_HOLO_H;
                int px = canvas.pixelAt(x, y);
                if (!inside) {
                    assertThat(px).isEqualTo(bg);
                } else if (px == 0x41) {
                    wirePixels++;
                } else {
                    assertThat(px).isEqualTo(bg);
                }
            }
        }
        assertThat(wirePixels).isPositive();
    }

    private static void assertPositiveZero(double value) {
        assertThat(Double.doubleToRawLongBits(value)).isZero();
    }

    private static void assertRowClose(double[] actual, double x, double y, double z) {
        assertThat(actual[0]).isCloseTo(x, within(TOLERANCE));
        assertThat(actual[1]).isCloseTo(y, within(TOLERANCE));
        assertThat(actual[2]).isCloseTo(z, within(TOLERANCE));
    }

    private static void assertOrthonormalAndMirroredY(double[][] m) {
        for (int r = 0; r < 3; r++) {
            assertThat(dot(m[r], m[r])).isCloseTo(1.0, within(TOLERANCE));
            for (int other = r + 1; other < 3; other++) {
                assertThat(dot(m[r], m[other])).isCloseTo(0.0, within(TOLERANCE));
            }
        }
        double det = m[0][0] * (m[1][1] * m[2][2] - m[1][2] * m[2][1])
                - m[0][1] * (m[1][0] * m[2][2] - m[1][2] * m[2][0])
                + m[0][2] * (m[1][0] * m[2][1] - m[1][1] * m[2][0]);
        assertThat(det).isCloseTo(-1.0, within(TOLERANCE));
    }

    private static double dot(double[] a, double[] b) {
        return (a[0] * b[0]) + (a[1] * b[1]) + (a[2] * b[2]);
    }

    private static byte[] renderInfoBuy(InfoBuyModelRenderer renderer, int tick) {
        var raster = new VecSpanRasteriser();
        var canvas = new IndexedCanvas();
        canvas.clear(0);
        raster.beginFrame();
        renderer.draw(raster, tick);
        raster.present(canvas);
        return canvas.snapshotRegion(
                VecViewportRenderer.INFO_BUY_VIEWPORT_X,
                VecViewportRenderer.INFO_BUY_VIEWPORT_Y,
                VecViewportRenderer.INFO_BUY_VIEWPORT_W,
                VecViewportRenderer.INFO_BUY_VIEWPORT_H);
    }

    private static List<VecPart> syntheticCubeAssembly(int count) {
        var parts = new ArrayList<VecPart>(count);
        for (int i = 0; i < count; i++) {
            int ox = ((i % 4) - 1) * 180;
            int oy = ((i / 4) - 1) * 140;
            int oz = ((i % 3) - 1) * 120;
            int halfSize = 150 + ((i % 3) * 25);
            parts.add(new VecPart(syntheticCubeRecord(ox, oy, oz, halfSize)));
        }
        return List.copyOf(parts);
    }

    private static VecRecord syntheticCubeRecord(int ox, int oy, int oz, int halfSize) {
        short[] vertices = new short[] {
            (short) (ox - halfSize), (short) (oy - halfSize), (short) (oz - halfSize),
            (short) (ox + halfSize), (short) (oy - halfSize), (short) (oz - halfSize),
            (short) (ox + halfSize), (short) (oy + halfSize), (short) (oz - halfSize),
            (short) (ox - halfSize), (short) (oy + halfSize), (short) (oz - halfSize),
            (short) (ox - halfSize), (short) (oy - halfSize), (short) (oz + halfSize),
            (short) (ox + halfSize), (short) (oy - halfSize), (short) (oz + halfSize),
            (short) (ox + halfSize), (short) (oy + halfSize), (short) (oz + halfSize),
            (short) (ox - halfSize), (short) (oy + halfSize), (short) (oz + halfSize)
        };
        byte[] edges = new byte[] {1, 2, 2, 3, 3, 4, 4, 1, 5, 6, 6, 7, 7, 8, 8, 5, 1, 5, 2, 6, 3, 7, 4, 8};
        int[][] quads = {
            {1, 2, 3, 4},
            {5, 6, 7, 8},
            {1, 2, 6, 5},
            {2, 3, 7, 6},
            {3, 4, 8, 7},
            {4, 1, 5, 8}
        };
        byte[] rows = new byte[quads.length * VecRecord.OPAQUE_ROW_BYTES];
        for (int i = 0; i < quads.length; i++) {
            int base = i * VecRecord.OPAQUE_ROW_BYTES;
            for (int c = 0; c < quads[i].length; c++) {
                rows[base + c] = (byte) quads[i][c];
            }
            rows[base + quads[i].length] = (byte) 0xFF;
        }
        return new VecRecord(0, 1, vertices, edges, rows);
    }
}
