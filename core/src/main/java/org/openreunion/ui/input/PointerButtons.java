package org.openreunion.ui.input;

/** Bitmask constants representing the qualified primary and secondary pointer buttons. */
public final class PointerButtons {
    public static final int LEFT_BUTTON_BIT = 1;
    public static final int RIGHT_BUTTON_BIT = 2;
    public static final int ACTIVE_BUTTONS_MASK = LEFT_BUTTON_BIT | RIGHT_BUTTON_BIT;

    private PointerButtons() {}
}
