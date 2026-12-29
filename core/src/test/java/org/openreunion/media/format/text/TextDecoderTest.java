package org.openreunion.media.format.text;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TextDecoderTest {
    @Test
    @DisplayName("TextTransform inverts modular line transform, preserves empty lines, and resets counter on CR/LF")
    void decodesTransformedLinesAndPreservesDelimiters() throws TextFormatException {
        String plain = "Hello!\r\n\r\nCredits: 100";
        byte[] encoded = encodePlain(plain);
        byte[] decoded = TextTransform.decode(encoded);
        assertThat(new String(decoded, StandardCharsets.US_ASCII)).isEqualTo(plain);

        assertThat(TextTransform.decodeLines(encoded)).containsExactly("Hello!", "", "Credits: 100");
    }

    @Test
    @DisplayName("TextTransform enforces 255-byte run limit and 1 MiB source ceiling")
    void enforcesRunLimitAndSizeBudget() {
        byte[] run256 = new byte[256];
        assertThatThrownBy(() -> TextTransform.decode(run256)).isInstanceOf(TextFormatException.class);
        byte[] oversized = new byte[(1024 * 1024) + 1];
        assertThatThrownBy(() -> TextTransform.decode(oversized)).isInstanceOf(TextFormatException.class);
    }

    @Test
    @DisplayName("RawTextSlots preserves content and opaque suffixes and rejects invalid lengths or bad characters")
    void decodesRawSlotsAndPreservesOpaqueSuffixes() throws TextFormatException {
        // Capacity 4 -> stride 5 bytes. Slot 0: "Ok", opaque suffix [0x99, 0x01]; Slot 1: empty, opaque [0xFF..].
        byte[] raw = new byte[] {2, 'O', 'k', (byte) 0x99, 0x01, 0, (byte) 0xFF, 0x7F, 0x10, 0x20};
        RawTextSlots table = RawTextSlots.decode(raw, 4);
        assertThat(table.slotCount()).isEqualTo(2);
        assertThat(table.contentAscii(0)).isEqualTo("Ok");
        assertThat(table.suffixBytes(0)).containsExactly((byte) 0x99, (byte) 0x01);
        assertThat(table.contentAscii(1)).isEmpty();

        byte[] badLength = new byte[] {5, 'A', 'B', 'C', 'D'};
        assertThatThrownBy(() -> RawTextSlots.decode(badLength, 4)).isInstanceOf(TextFormatException.class);
        byte[] badChar = new byte[] {1, 0x1F, 0, 0, 0};
        assertThatThrownBy(() -> RawTextSlots.decode(badChar, 4)).isInstanceOf(TextFormatException.class);
        assertThatThrownBy(() -> RawTextSlots.decode(new byte[3], 4)).isInstanceOf(TextFormatException.class);
    }

    private static byte[] encodePlain(String plain) {
        byte[] ascii = plain.getBytes(StandardCharsets.US_ASCII);
        byte[] out = new byte[ascii.length];
        int p = 0;
        for (int i = 0; i < ascii.length; i++) {
            int b = ascii[i] & 0xFF;
            if (b == '\r' || b == '\n') {
                out[i] = (byte) b;
                p = 0;
            } else {
                p++;
                int target = (b + 32) % 224;
                int x = (target + (79 * p)) % 224;
                if (x < 32) {
                    x += 224;
                }
                out[i] = (byte) x;
            }
        }
        return out;
    }
}
