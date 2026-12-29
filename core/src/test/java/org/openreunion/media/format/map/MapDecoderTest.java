package org.openreunion.media.format.map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class MapDecoderTest {
    @Test
    @DisplayName("MapDecoder decodes unsigned width, height, and row-major tile bytes defensively")
    void decodesValidSurfaceMap() throws MapFormatException {
        byte[] encoded = new byte[] {3, 2, 10, 11, (byte) 200, 5, 6, (byte) 255};
        SurfaceMap map = MapDecoder.decode(encoded);
        assertThat(map.width()).isEqualTo(3);
        assertThat(map.height()).isEqualTo(2);
        assertThat(map.tileAt(0, 0)).isEqualTo(10);
        assertThat(map.tileAt(2, 0)).isEqualTo(200);
        assertThat(map.tileAt(2, 1)).isEqualTo(255);

        byte[] copy = map.tiles();
        copy[0] = 99;
        assertThat(map.tileAt(0, 0)).isEqualTo(10);
    }

    @Test
    @DisplayName("MapDecoder handles maximum unsigned dimensions 255x255 and rejects malformed headers or extents")
    void handlesMaxDimensionsAndRejectsInvalidInputs() throws MapFormatException {
        byte[] maxBytes = new byte[2 + 255 * 255];
        maxBytes[0] = (byte) 255;
        maxBytes[1] = (byte) 255;
        maxBytes[2 + 255 * 255 - 1] = 42;
        SurfaceMap maxMap = MapDecoder.decode(maxBytes);
        assertThat(maxMap.width()).isEqualTo(255);
        assertThat(maxMap.height()).isEqualTo(255);
        assertThat(maxMap.tileAt(254, 254)).isEqualTo(42);

        assertThatThrownBy(() -> MapDecoder.decode(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> MapDecoder.decode(new byte[] {1})).isInstanceOf(MapFormatException.class);
        assertThatThrownBy(() -> MapDecoder.decode(new byte[] {0, 4, 1, 2})).isInstanceOf(MapFormatException.class);
        assertThatThrownBy(() -> MapDecoder.decode(new byte[] {4, 0, 1, 2})).isInstanceOf(MapFormatException.class);
        assertThatThrownBy(() -> MapDecoder.decode(new byte[] {2, 2, 1, 2, 3})).isInstanceOf(MapFormatException.class);
        assertThatThrownBy(() -> MapDecoder.decode(new byte[] {2, 2, 1, 2, 3, 4, 5}))
                .isInstanceOf(MapFormatException.class);
    }
}
