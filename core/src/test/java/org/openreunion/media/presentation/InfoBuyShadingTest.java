package org.openreunion.media.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.media.format.vec.VecModel;
import org.openreunion.media.format.vec.VecRecord;

class InfoBuyShadingTest {
    @Test
    @DisplayName("Odd starts, clipped edges and single pixels preserve span brightness and exclusive right edges")
    void spanParity() {
        byte[] rows = new byte[40];
        System.arraycopy(new byte[] {1, 2, 3, 4, -1}, 0, rows, 0, 5);
        System.arraycopy(new byte[] {3, 2, 1, -1}, 0, rows, 20, 4);
        var part = new VecPart(new VecRecord(0, 66, new short[12], new byte[] {1, 2}, rows));
        var raster = new VecSpanRasteriser();
        var canvas = new IndexedCanvas();
        for (int[] span : List.of(new int[] {1, 7}, new int[] {-2, 5}, new int[] {113, 120}, new int[] {4, 5})) {
            int left = span[0];
            int right = span[1];
            raster.beginFrame();
            raster.fill(part.faces.getFirst(), new int[] {left, right, right, left}, new int[] {0, 0, 2, 2}, 0xC0);
            raster.present(canvas);
            for (int col = 0; col < 114; col++) {
                int expected = 0x40;
                if (col >= left && col < right) {
                    expected = col == left || (col & 1) == 0 ? 0xC1 : 0xC0;
                }
                assertThat(canvas.pixelAt(6 + col, 56)).isEqualTo(expected);
            }
        }
    }

    @Test
    @DisplayName("Changing the product rebinds visibility and projection even when geometry and tick are unchanged")
    void sameGeometryDifferentProduct() {
        var viewport = new InfoBuyViewport();
        var model = triangle(true);
        var canvas = new IndexedCanvas();
        var dac = new VgaDac();
        viewport.render(canvas, dac, model, 7, 0);
        assertThat(canvas.pixelAt(64, 112)).isBetween(0xC1, 0xEF);
        viewport.render(canvas, dac, model, 1, 0);
        assertThat(canvas.pixelAt(64, 112)).isEqualTo(0x40);
        viewport.render(canvas, dac, model, 7, 0);
        var repaint = new IndexedCanvas();
        viewport.render(repaint, dac, model, 7, 0);
        assertThat(repaint.pixelAt(64, 112)).isBetween(0xC1, 0xEF);
        assertThat(repaint.pixelsCopy()).isEqualTo(canvas.pixelsCopy());
    }

    @Test
    @DisplayName(
            "Facing polygons fill alternating blue spans, ignore bytes after the terminator and preserve the border")
    void shadedFace() {
        var viewport = new InfoBuyViewport();
        var canvas = new IndexedCanvas();
        canvas.clear(7);
        var dac = new VgaDac();
        viewport.render(canvas, dac, triangle(false), 1, 0);
        assertThat(canvas.pixelAt(64, 112)).isBetween(0xC1, 0xEF);
        assertThat(canvas.pixelAt(65, 112)).isEqualTo(canvas.pixelAt(64, 112) - 1);
        assertThat(canvas.pixelAt(5, 55)).isEqualTo(7);
        assertThat(canvas.pixelAt(120, 169)).isEqualTo(7);
        assertThat(dac.sixBitChannel(0xC0, 2)).isEqualTo(10);
        assertThat(dac.sixBitChannel(0xEF, 2)).isEqualTo(49);
        viewport.render(canvas, dac, triangle(true), 1, 0);
        assertThat(canvas.pixelAt(64, 112)).isEqualTo(0x40);
        viewport.render(canvas, dac, triangle(true), 7, 0);
        assertThat(canvas.pixelAt(64, 112)).isBetween(0xC1, 0xEF);
    }

    @Test
    @DisplayName("Invalid polygon references fail solid preparation while edge data remains available")
    void invalidFace() {
        var record = triangle(false).model().records().getFirst();
        byte[] face = record.opaqueRows();
        face[2] = 4;
        var invalid = new VecRecord(0, 46, record.vertexTriples(), record.edgePairs(), face);
        var model = new PreparedVecModel(new VecModel(List.of(invalid)));
        assertThatThrownBy(model::solidParts).isInstanceOf(IllegalArgumentException.class);
        assertThat(model.totalEdgeCount()).isOne();
    }

    private static PreparedVecModel triangle(boolean reversed) {
        byte[] face = new byte[20];
        face[0] = 1;
        face[1] = (byte) (reversed ? 3 : 2);
        face[2] = (byte) (reversed ? 2 : 3);
        face[3] = -1;
        face[4] = 78;
        var record =
                new VecRecord(0, 46, new short[] {-500, 0, -500, 500, 0, -500, 0, 0, 500}, new byte[] {1, 2}, face);
        return new PreparedVecModel(new VecModel(List.of(record)));
    }
}
