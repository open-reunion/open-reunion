package org.openreunion.ui.input;

/**
 * Release-then-press gate enforcing single-shot pointer button admission.
 *
 * <p>Starts disarmed and becomes armed only after observing both low mouse button bits
 * ({@link PointerButtons#ACTIVE_BUTTONS_MASK}) released. The next press consumes that arming even if a caller ignores
 * or misses the target; holding or switching buttons cannot retrigger until both buttons return to released.
 */
public final class PressGate {
    private boolean armed;

    /** Creates a disarmed press gate requiring a full button release before admitting a press. */
    public PressGate() {
        this.armed = false;
    }

    /** Returns {@code true} when both buttons have been observed released since initialisation or the last press. */
    public boolean isArmed() {
        return armed;
    }

    /** Forces the gate back to disarmed state (for example on scene entry or focus loss). */
    public void disarm() {
        armed = false;
    }

    /**
     * Observes {@code buttonMask} against {@link PointerButtons#ACTIVE_BUTTONS_MASK} and returns {@code true} on the
     * single press transition that consumes an armed release state.
     */
    public boolean admit(int buttonMask) {
        int activeButtons = buttonMask & PointerButtons.ACTIVE_BUTTONS_MASK;
        if (activeButtons == 0) {
            armed = true;
            return false;
        }
        if (!armed) {
            return false;
        }
        armed = false;
        return true;
    }
}
