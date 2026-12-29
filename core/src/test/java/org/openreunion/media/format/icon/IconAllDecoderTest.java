package org.openreunion.media.format.icon;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class IconAllDecoderTest {
    @Test
    @DisplayName("IconAllDecoder decodes concatenated 40x24 RLE icon records ending with 0x0C")
    void decodesValidIconRecords() throws IconAllFormatException {
        byte[] firstRle = encodeUniformRows((byte) 7);
        byte[] secondRle = encodeMixedRowIcon((byte) 19, (byte) 0xFF);
        byte[] stream = concatRecords(List.of(firstRle, secondRle));

        List<IconSprite> sprites = IconAllDecoder.decodeAll(stream);
        assertThat(sprites).hasSize(2);
        assertThat(sprites.get(0).indexAt(0, 0)).isEqualTo(7);
        assertThat(sprites.get(0).indexAt(39, 23)).isEqualTo(7);
        assertThat(sprites.get(1).indexAt(0, 0)).isEqualTo(19);
        assertThat(sprites.get(1).indexAt(39, 0)).isEqualTo(255);
        assertThat(sprites.get(1).indexAt(15, 23)).isEqualTo(19);
    }

    @Test
    @DisplayName("IconAllDecoder rejects empty input, bad suffixes, 0xC0 runs, row-crossing runs, and trailing bytes")
    void rejectsMalformedIconStreams() {
        assertThatThrownBy(() -> IconAllDecoder.decodeAll(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> IconAllDecoder.decodeAll(new byte[0])).isInstanceOf(IconAllFormatException.class);

        byte[] badSuffix = concatRecords(List.of(encodeUniformRows((byte) 3)));
        badSuffix[badSuffix.length - 1] = 0x0D;
        assertThatThrownBy(() -> IconAllDecoder.decodeAll(badSuffix)).isInstanceOf(IconAllFormatException.class);

        // Zero-length RLE token 0xC0 forbidden.
        byte[] zeroRun = new byte[] {3, 0, (byte) 0xC0, 0x00, 0x0C};
        assertThatThrownBy(() -> IconAllDecoder.decodeAll(zeroRun)).isInstanceOf(IconAllFormatException.class);

        // Run of 41 exceeds 40-byte row stride.
        byte[] wideRun = new byte[] {3, 0, (byte) 0xE9, 0x05, 0x0C};
        assertThatThrownBy(() -> IconAllDecoder.decodeAll(wideRun)).isInstanceOf(IconAllFormatException.class);

        // Trailing extra length byte after record end.
        byte[] valid = concatRecords(List.of(encodeUniformRows((byte) 1)));
        byte[] trailing = new byte[valid.length + 1];
        System.arraycopy(valid, 0, trailing, 0, valid.length);
        assertThatThrownBy(() -> IconAllDecoder.decodeAll(trailing)).isInstanceOf(IconAllFormatException.class);
    }

    private static byte[] encodeUniformRows(byte value) {
        var out = new ByteArrayOutputStream(48);
        for (int row = 0; row < 24; row++) {
            out.write(0xC0 | 40);
            out.write(value & 0xFF);
        }
        return out.toByteArray();
    }

    private static byte[] encodeMixedRowIcon(byte prefixValue, byte escapedTailValue) {
        var out = new ByteArrayOutputStream(96);
        for (int row = 0; row < 24; row++) {
            if (row == 0) {
                out.write(0xC0 | 39);
                out.write(prefixValue & 0xFF);
                out.write(0xC1);
                out.write(escapedTailValue & 0xFF);
            } else {
                out.write(0xC0 | 40);
                out.write(prefixValue & 0xFF);
            }
        }
        return out.toByteArray();
    }

    private static byte[] concatRecords(List<byte[]> rlePayloads) {
        var out = new ByteArrayOutputStream();
        for (byte[] rle : rlePayloads) {
            int payloadLen = rle.length + 1;
            out.write(payloadLen & 0xFF);
            out.write((payloadLen >>> 8) & 0xFF);
            out.writeBytes(rle);
            out.write(0x0C);
        }
        return out.toByteArray();
    }
}
