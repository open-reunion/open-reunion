package org.openreunion.forces.ground;

import org.openreunion.model.GroundUnitMode;

/** Closed set of tactical unit orders replacing numeric mode flags and overloaded target slots. */
sealed interface UnitOrder permits UnitOrder.Hold, UnitOrder.MoveTo, UnitOrder.AttackSlot {
    GroundUnitMode mode();

    record Hold() implements UnitOrder {
        static final Hold INSTANCE = new Hold();

        @Override
        public GroundUnitMode mode() {
            return GroundUnitMode.HOLD;
        }
    }

    record MoveTo(int targetX, int targetY) implements UnitOrder {
        @Override
        public GroundUnitMode mode() {
            return GroundUnitMode.MOVE;
        }
    }

    record AttackSlot(int enemySlot) implements UnitOrder {
        @Override
        public GroundUnitMode mode() {
            return GroundUnitMode.ATTACK;
        }
    }
}
