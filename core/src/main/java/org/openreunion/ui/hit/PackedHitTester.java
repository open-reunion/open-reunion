package org.openreunion.ui.hit;

import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;

/** Resolves the first matching {@link PackedHitRect} in list order. */
public final class PackedHitTester {
    private PackedHitTester() {}

    /** Returns the lowest index whose rectangle contains {@code (px, py)}, or empty when none matches. */
    public static OptionalInt firstMatch(List<PackedHitRect> rectangles, int px, int py) {
        Objects.requireNonNull(rectangles, "rectangles");
        for (int i = 0; i < rectangles.size(); i++) {
            var rect = Objects.requireNonNull(rectangles.get(i), "rectangle");
            if (rect.contains(px, py)) {
                return OptionalInt.of(i);
            }
        }
        return OptionalInt.empty();
    }
}
