package org.openreunion.media.format.init;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class InitDecoderTest {
    @Test
    @DisplayName("INIT preserves unsigned samples, signed little-endian allocations and the order of active records")
    void readsOnlyActiveRecordsInOrder() {
        var buffer = ByteBuffer.allocate(14_002).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putShort((short) 2);
        buffer.put(new byte[] {4, 1, 5, 0, 11, 12, 7, (byte) 234, 0});
        buffer.putShort((short) -259).putShort((short) 513).put((byte) 99);
        buffer.put(new byte[] {2, 1, 5, 1, 17, 18, 0, 53, 1});
        buffer.putShort((short) 850).putShort((short) -514).put((byte) 100);
        Arrays.fill(buffer.array(), buffer.position(), buffer.capacity(), (byte) 255);
        assertThat(InitDecoder.decode(buffer.array()))
                .containsExactly(
                        new InitDecoder.Facility(
                                new InitDecoder.Location(1, 5, 0, 11, 12),
                                4,
                                new InitDecoder.Samples(7, 234, false, -259, 513, 99)),
                        new InitDecoder.Facility(
                                new InitDecoder.Location(1, 5, 1, 17, 18),
                                2,
                                new InitDecoder.Samples(0, 53, true, 850, -514, 100)));
    }

    @Test
    @DisplayName("INIT rejects incorrect extents, overflowing counts and an invalid active power flag")
    void rejectsMalformedInputs() {
        assertThatThrownBy(() -> InitDecoder.decode(new byte[14_001])).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> InitDecoder.decode(new byte[14_003])).isInstanceOf(IllegalArgumentException.class);
        var buffer = ByteBuffer.allocate(14_002).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putShort((short) 1001);
        assertThatThrownBy(() -> InitDecoder.decode(buffer.array())).isInstanceOf(IllegalArgumentException.class);
        buffer.putShort(0, (short) -1);
        assertThatThrownBy(() -> InitDecoder.decode(buffer.array())).isInstanceOf(IllegalArgumentException.class);
        buffer.putShort(0, (short) 1).put(10, (byte) 2);
        assertThatThrownBy(() -> InitDecoder.decode(buffer.array())).isInstanceOf(IllegalArgumentException.class);
    }
}
