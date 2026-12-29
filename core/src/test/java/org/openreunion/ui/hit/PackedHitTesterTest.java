package org.openreunion.ui.hit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PackedHitTesterTest {
    @Test
    @DisplayName(
            "Packed hit tester applies signed 16-bit right and unsigned 8-bit bottom bounds with first-match priority")
    void enforcesPackedHitRectangleArithmetic() {
        var edgeRect = PackedHitRect.of(10, 20, 3, 5);
        assertThat(edgeRect.inclusiveRight()).isEqualTo((short) 12);
        assertThat(edgeRect.inclusiveBottom()).isEqualTo(24);
        assertThat(edgeRect.contains(9, 20)).isFalse();
        assertThat(edgeRect.contains(10, 20)).isTrue();
        assertThat(edgeRect.contains(12, 24)).isTrue();
        assertThat(edgeRect.contains(13, 20)).isFalse();
        assertThat(edgeRect.contains(10, 25)).isFalse();

        // Overlapping rects pick lowest index.
        var first = PackedHitRect.of(10, 10, 20, 20);
        var second = PackedHitRect.of(15, 15, 20, 20);
        assertThat(PackedHitTester.firstMatch(List.of(first, second), 16, 16)).hasValue(0);

        // Signed 16-bit right wrap and unsigned 8-bit bottom wrap match packed end-coordinate narrowing.
        var signedRightWrap = PackedHitRect.of(32760, 10, 20, 5);
        assertThat(signedRightWrap.inclusiveRight()).isEqualTo((short) -32757);
        assertThat(signedRightWrap.contains(32765, 10)).isFalse();

        var unsignedBottomWrap = PackedHitRect.of(10, 250, 5, 10);
        assertThat(unsignedBottomWrap.inclusiveBottom()).isEqualTo(3);
        assertThat(unsignedBottomWrap.contains(10, 252)).isFalse();
    }
}
