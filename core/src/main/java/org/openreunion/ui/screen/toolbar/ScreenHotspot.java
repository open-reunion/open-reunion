package org.openreunion.ui.screen.toolbar;

import java.util.Objects;
import org.openreunion.ui.hit.PackedHitRect;

/** Semantic scene hotspot definition carrying exact bounds, caption, cursor ID, and release gate mode. */
public record ScreenHotspot(int logicalId, PackedHitRect bounds, String caption, int cursorId, boolean pushable) {
    public ScreenHotspot {
        Objects.requireNonNull(bounds, "bounds");
        Objects.requireNonNull(caption, "caption");
        if (cursorId < 0 || cursorId > 5) {
            throw new IllegalArgumentException("cursorId must be in 0..5: " + cursorId);
        }
    }

    /** Returns the 1-based hit rectangle matching {@code bounds}. */
    public PackedHitRect toHitRect() {
        return bounds;
    }
}
