package org.openreunion.ui.screen.toolbar;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import org.openreunion.ui.hit.PackedHitRect;
import org.openreunion.ui.hit.PackedHitTester;

/**
 * Priority hotspot resolver for 320x200 in-game scenes.
 *
 * <p>Evaluates top toolbar first ({@code y in 0..32}), top-bar clock control next ({@code (218, 34)..(319, 45)}), and
 * finally screen-local {@link PackedHitRect} tables with lowest-index priority.
 */
public final class ScreenHotspotTable {
    public static final int SCENE_WIDTH = 320;
    public static final int SCENE_HEIGHT = 200;
    public static final PackedHitRect DEFAULT_CLOCK_CONTROL = PackedHitRect.of(218, 34, 102, 12);

    private ScreenHotspotTable() {}

    /** Priority-ordered hit outcome inside a 320x200 in-game canvas. */
    public sealed interface HotspotResult
            permits HotspotResult.Miss, HotspotResult.Toolbar, HotspotResult.ClockControl, HotspotResult.Screen {
        record Miss() implements HotspotResult {}

        record Toolbar(ScreenToolbar.ToolbarHit hit) implements HotspotResult {
            public Toolbar {
                Objects.requireNonNull(hit, "hit");
            }
        }

        record ClockControl() implements HotspotResult {}

        record Screen(int index) implements HotspotResult {}
    }

    /** Resolves toolbar, optional clock region, and lowest-index screen hotspot in canonical precedence order. */
    public static HotspotResult resolvePriority(
            int sceneX,
            int sceneY,
            int page,
            boolean page2Available,
            boolean clockControlEnabled,
            List<PackedHitRect> screenHotspots) {
        Objects.requireNonNull(screenHotspots, "screenHotspots");
        if (sceneX < 0 || sceneX >= SCENE_WIDTH || sceneY < 0 || sceneY >= SCENE_HEIGHT) {
            return new HotspotResult.Miss();
        }
        Optional<ScreenToolbar.ToolbarHit> toolbarHit = ScreenToolbar.hitTest(sceneX, sceneY, page, page2Available);
        if (toolbarHit.isPresent()) {
            return new HotspotResult.Toolbar(toolbarHit.get());
        }
        if (clockControlEnabled && DEFAULT_CLOCK_CONTROL.contains(sceneX, sceneY)) {
            return new HotspotResult.ClockControl();
        }
        OptionalInt matched = PackedHitTester.firstMatch(screenHotspots, sceneX, sceneY);
        if (matched.isPresent()) {
            return new HotspotResult.Screen(matched.getAsInt());
        }
        return new HotspotResult.Miss();
    }
}
