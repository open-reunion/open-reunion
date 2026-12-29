package org.openreunion.media.format.pic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PicDecoderTest {

    @Test
    @DisplayName(
            "PIC decoder preserves odd-width row padding, escaped high indices, literal 0x0C, and raw palette bytes")
    void decodesOddWidthHighIndicesAndRawPalette() throws PicFormatException {
        // 3x2 image -> stride 4. Row 0: [10, 0xC5(escaped), 0x0C(literal), padding=0xFF(escaped)].
        // Row 1: run of 4 x index 200.
        byte[] rle = new byte[] {10, (byte) 0xC1, (byte) 0xC5, 0x0C, (byte) 0xC1, (byte) 0xFF, (byte) 0xC4, (byte) 200};
        byte[] palette = new byte[768];
        for (int i = 0; i < 768; i++) {
            palette[i] = (byte) (i & 0xFF);
        }
        byte[] encoded = encodePic(3, 2, rle, palette);

        PicImage image = PicDecoder.decode(encoded);
        assertThat(PicDecoder.DECODER_ID).isEqualTo("pic-indexed");
        assertThat(PicDecoder.DECODER_REVISION).isEqualTo(1);
        assertThat(image.width()).isEqualTo(3);
        assertThat(image.height()).isEqualTo(2);
        assertThat(image.stride()).isEqualTo(4);
        assertThat(image.indexAt(0, 0)).isEqualTo(10);
        assertThat(image.indexAt(1, 0)).isEqualTo(0xC5);
        assertThat(image.indexAt(2, 0)).isEqualTo(0x0C);
        assertThat(image.storedIndices()[3] & 0xFF).isEqualTo(255);
        assertThat(image.indexAt(2, 1)).isEqualTo(200);
        assertThat(image.storedIndices()[7] & 0xFF).isEqualTo(200);
        assertThat(image.paletteBytes()).isEqualTo(palette);

        // Verify defensive copies
        byte[] copiedPalette = image.paletteBytes();
        copiedPalette[0] = (byte) 99;
        assertThat(image.paletteBytes()[0]).isZero();
    }

    @Test
    @DisplayName("PIC decoder rejects null, malformed headers, oversized budgets, invalid RLE, and bad trailers")
    void rejectsMalformedPicVectors() {
        assertThatThrownBy(() -> PicDecoder.decode(null)).isInstanceOf(NullPointerException.class);

        byte[] emptyPalette = new byte[768];
        byte[] badMagic = encodePic(2, 1, new byte[] {1, 2}, emptyPalette);
        badMagic[3] = 'X';
        assertThatThrownBy(() -> PicDecoder.decode(badMagic))
                .isInstanceOf(PicFormatException.class)
                .satisfies(
                        ex -> assertThat(((PicFormatException) ex).byteOffset()).isEqualTo(3));

        assertThatThrownBy(() -> PicDecoder.decode(encodePic(0, 1, new byte[0], emptyPalette)))
                .isInstanceOf(PicFormatException.class);
        assertThatThrownBy(() -> PicDecoder.decode(encodePic(2, 0, new byte[0], emptyPalette)))
                .isInstanceOf(PicFormatException.class);

        // 5000 x 5000 = 25,000,000 > 16 MiB must reject prior to allocation.
        assertThatThrownBy(() -> PicDecoder.decode(encodePic(5000, 5000, new byte[] {1}, emptyPalette)))
                .isInstanceOf(PicFormatException.class)
                .hasMessageContaining("maximum budget");

        // Zero-length token 0xC0
        assertThatThrownBy(() -> PicDecoder.decode(encodePic(2, 1, new byte[] {(byte) 0xC0, 1}, emptyPalette)))
                .isInstanceOf(PicFormatException.class)
                .satisfies(
                        ex -> assertThat(((PicFormatException) ex).byteOffset()).isEqualTo(12));

        // Truncated run missing value byte
        assertThatThrownBy(() -> PicDecoder.decode(encodePic(2, 1, new byte[] {(byte) 0xC2}, emptyPalette)))
                .isInstanceOf(PicFormatException.class);

        // Row-crossing run (width 2, stride 2, run of 3)
        assertThatThrownBy(() -> PicDecoder.decode(encodePic(2, 2, new byte[] {(byte) 0xC3, 5, 5}, emptyPalette)))
                .isInstanceOf(PicFormatException.class);

        // Pixel underflow
        assertThatThrownBy(() -> PicDecoder.decode(encodePic(2, 1, new byte[] {5}, emptyPalette)))
                .isInstanceOf(PicFormatException.class);

        // Extra RLE byte
        assertThatThrownBy(() -> PicDecoder.decode(encodePic(2, 1, new byte[] {1, 2, 3}, emptyPalette)))
                .isInstanceOf(PicFormatException.class);

        // Wrong palette marker
        byte[] badMarker = encodePic(2, 1, new byte[] {1, 2}, emptyPalette);
        badMarker[12 + 2] = 0x0D;
        assertThatThrownBy(() -> PicDecoder.decode(badMarker)).isInstanceOf(PicFormatException.class);

        // Trailing byte after palette
        byte[] valid = encodePic(2, 1, new byte[] {1, 2}, emptyPalette);
        byte[] trailing = new byte[valid.length + 1];
        System.arraycopy(valid, 0, trailing, 0, valid.length);
        assertThatThrownBy(() -> PicDecoder.decode(trailing)).isInstanceOf(PicFormatException.class);
    }

    private static byte[] encodePic(int width, int height, byte[] rleBytes, byte[] palette768) {
        var out = new ByteArrayOutputStream();
        out.writeBytes("SpidyGfx".getBytes(StandardCharsets.US_ASCII));
        out.write(width & 0xFF);
        out.write((width >>> 8) & 0xFF);
        out.write(height & 0xFF);
        out.write((height >>> 8) & 0xFF);
        out.writeBytes(rleBytes);
        out.write(0x0C);
        out.writeBytes(palette768);
        return out.toByteArray();
    }
}
