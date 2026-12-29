package org.openreunion.ui.screen.entry;

import java.util.Objects;
import java.util.Optional;
import org.openreunion.ui.geometry.SceneViewport;
import org.openreunion.ui.input.PressGate;

/**
 * Release-then-press pointer adapter mapping logical viewport coordinates onto entry-menu semantic actions.
 *
 * <p>Delegates release-then-press arming to {@link PressGate}; presses consume that arming even if they miss in
 * letterbox margins or blank scene pixels.
 */
public final class EntryPointerAdapter {
    private final PressGate gate = new PressGate();

    /** Creates a disarmed entry pointer adapter requiring a full release before accepting a press. */
    public EntryPointerAdapter() {}

    /** Returns {@code true} when both buttons have been observed released since initialisation or the last press. */
    public boolean isArmed() {
        return gate.isArmed();
    }

    /** Forces the adapter back to disarmed state (for example on scene entry or focus loss). */
    public void disarm() {
        gate.disarm();
    }

    /**
     * Processes one pointer observation with {@code buttonMask} bits ({@code 1}=left, {@code 2}=right) at logical
     * viewport position {@code (viewportX, viewportY)}.
     */
    public Optional<EntryMenuAction> observe(
            int buttonMask, double viewportX, double viewportY, SceneViewport viewport) {
        Objects.requireNonNull(viewport, "viewport");
        if (!gate.admit(buttonMask)) {
            return Optional.empty();
        }
        return viewport.viewportToScene(viewportX, viewportY)
                .flatMap(point -> EntryMenuHotspots.resolve(point.x(), point.y()));
    }
}
