package org.openreunion.media.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class Mode12CanvasAndDacTest {
    @Test
    @DisplayName(
            "Mode12Canvas masks strip nibbles to 0..15, zeroes trailing columns on narrow strips like 636x80, and maps pixels via EGA ATTR_MAP")
    void blitsNarrowAndFullStripsAndExpandsViaEgaAttrMap() {
        var canvas = new Mode12Canvas();
        var dac = new VgaDac();

        byte[] rawPal = new byte[IndexedPicture.PALETTE_BYTES];
        // Colour 6 maps via ATTR_MAP[6] = 0x14; colour 15 maps to 0x3F
        rawPal[6 * 3] = (byte) (40 << 2);
        rawPal[6 * 3 + 1] = (byte) (20 << 2);
        rawPal[6 * 3 + 2] = (byte) (10 << 2);
        rawPal[15 * 3] = (byte) (63 << 2);
        rawPal[15 * 3 + 1] = (byte) (63 << 2);
        rawPal[15 * 3 + 2] = (byte) (63 << 2);

        byte[] sixBit = new byte[IndexedPicture.PALETTE_BYTES];
        for (int i = 0; i < sixBit.length; i++) {
            sixBit[i] = (byte) (Byte.toUnsignedInt(rawPal[i]) >>> 2);
        }
        dac.loadMode12Palette(sixBit);
        assertThat(dac.sixBitChannel(0x14, 0)).isEqualTo(40);
        assertThat(dac.sixBitChannel(0x3F, 1)).isEqualTo(63);
        assertThat(dac.sixBitChannel(6, 0)).isZero();

        byte[] widePixels = new byte[640 * 100];
        Arrays.fill(widePixels, (byte) 0xFF);
        var fullStrip = new IndexedPicture(640, 100, widePixels, rawPal, "src1");
        canvas.blitStrip(400, 80, fullStrip);
        assertThat(canvas.pixelAt(639, 479)).isEqualTo(15);

        byte[] narrowPixels = new byte[636 * 80];
        Arrays.fill(narrowPixels, (byte) 6);
        var narrowStrip = new IndexedPicture(636, 80, narrowPixels, rawPal, "src2");
        canvas.blitStrip(400, 80, narrowStrip);

        assertThat(canvas.pixelAt(0, 400)).isEqualTo(6);
        assertThat(canvas.pixelAt(635, 479)).isEqualTo(6);
        // Columns 636..639 must be cleared to 0 instead of leaking stale pixels from fullStrip.
        assertThat(canvas.pixelAt(636, 479)).isZero();
        assertThat(canvas.pixelAt(639, 479)).isZero();

        byte[] rgba = new byte[Mode12Canvas.RGBA_BYTE_COUNT];
        canvas.expandToRgba8888(dac, rgba);
        int base = ((400 * 640) + 10) * 4;
        assertThat(Byte.toUnsignedInt(rgba[base])).isEqualTo((40 << 2) | (40 >>> 4));
        assertThat(Byte.toUnsignedInt(rgba[base + 1])).isEqualTo((20 << 2) | (20 >>> 4));
        assertThat(Byte.toUnsignedInt(rgba[base + 2])).isEqualTo((10 << 2) | (10 >>> 4));
        assertThat(Byte.toUnsignedInt(rgba[base + 3])).isEqualTo(0xFF);

        assertThatThrownBy(() -> canvas.blitStrip(-1, 10, narrowStrip)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> canvas.blitStrip(401, 80, narrowStrip)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> canvas.blitStrip(0, 81, narrowStrip)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName(
            "VgaDac continuous range scaling and whitening interpolate smoothly from base palette without accumulating error")
    void scalesAndWhitensRangesContinuouslyFromBasePalette() {
        var dac = new VgaDac();
        byte[] base = new byte[IndexedPicture.PALETTE_BYTES];
        base[10 * 3] = 21;
        base[10 * 3 + 1] = 43;
        base[10 * 3 + 2] = 63;
        base[200 * 3] = 40;
        dac.loadSixBitPalette(base);

        dac.scaleRangeBrightness(base, 0, 199, 0.5);
        assertThat(dac.sixBitChannel(10, 0)).isEqualTo(11);
        assertThat(dac.sixBitChannel(10, 1)).isEqualTo(22);
        assertThat(dac.sixBitChannel(10, 2)).isEqualTo(32);
        assertThat(dac.sixBitChannel(200, 0)).isEqualTo(40);

        dac.whitenRange(base, 10, 10, 0.5);
        assertThat(dac.sixBitChannel(10, 0)).isEqualTo(42);
        assertThat(dac.sixBitChannel(10, 1)).isEqualTo(53);
        assertThat(dac.sixBitChannel(10, 2)).isEqualTo(63);

        dac.whitenRange(base, 10, 10, 1.0);
        assertThat(dac.sixBitChannel(10, 0)).isEqualTo(63);

        dac.setBlackRange(200, 255);
        assertThat(dac.sixBitChannel(200, 0)).isZero();
        assertThat(dac.snapshotSixBit()).hasSize(IndexedPicture.PALETTE_BYTES);
    }
}
