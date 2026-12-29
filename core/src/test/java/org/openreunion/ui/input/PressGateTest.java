package org.openreunion.ui.input;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PressGateTest {
    @Test
    @DisplayName("PressGate starts disarmed, arms on full release, and admits a single transition per release")
    void enforcesSingleShotReleaseThenPressAdmission() {
        var gate = new PressGate();

        assertThat(gate.isArmed()).isFalse();
        assertThat(gate.admit(PointerButtons.LEFT_BUTTON_BIT)).isFalse();
        assertThat(gate.admit(PointerButtons.RIGHT_BUTTON_BIT)).isFalse();
        assertThat(gate.isArmed()).isFalse();

        // Release arms without admitting.
        assertThat(gate.admit(0)).isFalse();
        assertThat(gate.isArmed()).isTrue();

        // Next press admits once and consumes arming.
        assertThat(gate.admit(PointerButtons.LEFT_BUTTON_BIT)).isTrue();
        assertThat(gate.isArmed()).isFalse();

        // Holding or switching buttons without returning to released cannot retrigger.
        assertThat(gate.admit(PointerButtons.LEFT_BUTTON_BIT | PointerButtons.RIGHT_BUTTON_BIT))
                .isFalse();
        assertThat(gate.admit(PointerButtons.RIGHT_BUTTON_BIT)).isFalse();
        assertThat(gate.isArmed()).isFalse();

        // Bits outside ACTIVE_BUTTONS_MASK treat primary/secondary buttons as released.
        assertThat(gate.admit(4)).isFalse();
        assertThat(gate.isArmed()).isTrue();
        assertThat(gate.admit(PointerButtons.RIGHT_BUTTON_BIT)).isTrue();
        assertThat(gate.isArmed()).isFalse();

        // Explicit disarm drops prior release arming until the next release.
        gate.admit(0);
        assertThat(gate.isArmed()).isTrue();
        gate.disarm();
        assertThat(gate.isArmed()).isFalse();
        assertThat(gate.admit(PointerButtons.LEFT_BUTTON_BIT)).isFalse();
    }

    @Test
    @DisplayName("PointerButtons defines non-overlapping low bits combined in ACTIVE_BUTTONS_MASK")
    void exposesLowButtonBitmaskContract() {
        assertThat(PointerButtons.LEFT_BUTTON_BIT).isEqualTo(1);
        assertThat(PointerButtons.RIGHT_BUTTON_BIT).isEqualTo(2);
        assertThat(PointerButtons.ACTIVE_BUTTONS_MASK)
                .isEqualTo(PointerButtons.LEFT_BUTTON_BIT | PointerButtons.RIGHT_BUTTON_BIT)
                .isEqualTo(3);
    }
}
