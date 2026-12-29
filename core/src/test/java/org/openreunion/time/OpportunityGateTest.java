package org.openreunion.time;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class OpportunityGateTest {
    @Test
    @DisplayName("Waiting opportunities admit an hour only above 100 and paused views preserve a due admission")
    void separatesIncrementFromDueDispatch() {
        var gate = new OpportunityGate(99);
        assertThat(gate.admit(OpportunityGate.Phase.WAITING, OpportunityGate.Context.RUNNING))
                .isFalse();
        assertThat(gate.counter()).isEqualTo(100);
        assertThat(gate.admit(OpportunityGate.Phase.WAITING, OpportunityGate.Context.DISK))
                .isFalse();
        assertThat(gate.admit(OpportunityGate.Phase.WAITING, OpportunityGate.Context.PRODUCTION_EDITOR))
                .isFalse();
        assertThat(gate.counter()).isEqualTo(100);
        assertThat(gate.admit(OpportunityGate.Phase.WAITING, OpportunityGate.Context.RUNNING))
                .isTrue();
        assertThat(gate.counter()).isEqualTo(101);
        gate.settleHour();
        assertThat(gate.counter()).isZero();

        var pausedButDue = new OpportunityGate(101);
        assertThat(pausedButDue.admit(OpportunityGate.Phase.WAITING, OpportunityGate.Context.DISK))
                .isTrue();
        assertThat(pausedButDue.counter()).isEqualTo(101);
    }

    @Test
    @DisplayName("A held opportunity in space battle leaves due work unadmitted until the waiting phase")
    void appliesHeldSpaceBattleException() {
        var gate = new OpportunityGate(113);
        assertThat(gate.admit(OpportunityGate.Phase.HELD, OpportunityGate.Context.SPACE_BATTLE))
                .isFalse();
        assertThat(gate.counter()).isEqualTo(113);
        assertThat(gate.admit(OpportunityGate.Phase.WAITING, OpportunityGate.Context.SPACE_BATTLE))
                .isTrue();
    }

    @Test
    @DisplayName("Clock boosts set the held and released targets without lowering existing opportunity progress")
    void clockBoostIsAnInputAction() {
        var held = new OpportunityGate(30);
        held.boost(OpportunityGate.ClockGesture.LEFT_HELD);
        assertThat(held.counter()).isEqualTo(95);
        for (int i = 0; i < 5; i++) {
            assertThat(held.admit(OpportunityGate.Phase.HELD, OpportunityGate.Context.RUNNING))
                    .isFalse();
        }
        assertThat(held.admit(OpportunityGate.Phase.HELD, OpportunityGate.Context.RUNNING))
                .isTrue();

        var waiting = new OpportunityGate(99);
        waiting.boost(OpportunityGate.ClockGesture.LEFT_HELD);
        assertThat(waiting.counter()).isEqualTo(99);
        waiting.boost(OpportunityGate.ClockGesture.LEFT_RELEASED);
        assertThat(waiting.counter()).isEqualTo(100);
        assertThat(waiting.admit(OpportunityGate.Phase.WAITING, OpportunityGate.Context.RUNNING))
                .isTrue();
        waiting.boost(OpportunityGate.ClockGesture.LEFT_HELD);
        assertThat(waiting.counter()).isEqualTo(101);
    }

    @Test
    @DisplayName("An unsigned counter wraps before the due check when the increment is enabled")
    void respectsWordArithmetic() {
        var counter = new OpportunityGate(65535);
        assertThat(counter.admit(OpportunityGate.Phase.WAITING, OpportunityGate.Context.RUNNING))
                .isFalse();
        assertThat(counter.counter()).isZero();
        assertThatThrownBy(() -> new OpportunityGate(65536)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OpportunityGate(-1)).isInstanceOf(IllegalArgumentException.class);
    }
}
