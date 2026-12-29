package org.openreunion.forces.ground;

import java.util.Objects;
import org.openreunion.forces.ground.GroundCombatSimulator.UnitSnapshot;
import org.openreunion.model.CardinalDirection;
import org.openreunion.model.GroundCombatEffect;
import org.openreunion.model.GroundUnitType;

/**
 * Mutable runtime state for a single mobile tactical ground unit slot.
 *
 * <p>Retains {@code retainedMoveTargetY} across order transitions so {@link UnitSnapshot#targetY()} stays consistent
 * with prior move commands. All snapshots report {@code hitPoints == 100}.
 */
final class TacticalUnit {
    private static final int SNAPSHOT_HIT_POINTS = 100;
    private static final int INITIAL_EFFECT_DELAY_TICKS = 3;
    private static final int SUBSEQUENT_EFFECT_DELAY_TICKS = 1;

    private final GroundUnitType type;
    private int count;
    private int x;
    private int y;
    private CardinalDirection direction;
    private int step;
    private boolean moving;
    private int moveDelay;
    private int cooldown;
    private UnitOrder order;
    private int retainedMoveTargetY;
    private GroundCombatEffect effect = GroundCombatEffect.NONE;
    private int effectTimer;
    private int effectDelay;

    TacticalUnit(GroundUnitType type, int count, CardinalDirection initialDirection) {
        this.type = Objects.requireNonNull(type, "type");
        this.count = count;
        this.direction = Objects.requireNonNull(initialDirection, "initialDirection");
        this.order = UnitOrder.Hold.INSTANCE;
    }

    GroundUnitType type() {
        return type;
    }

    int count() {
        return count;
    }

    boolean isAlive() {
        return count > 0;
    }

    int x() {
        return x;
    }

    int y() {
        return y;
    }

    void setPosition(int x, int y) {
        this.x = x;
        this.y = y;
    }

    CardinalDirection direction() {
        return direction;
    }

    void setDirection(CardinalDirection direction) {
        this.direction = Objects.requireNonNull(direction, "direction");
    }

    int step() {
        return step;
    }

    void setStep(int step) {
        this.step = step;
    }

    void incrementStep() {
        this.step++;
    }

    boolean isMoving() {
        return moving;
    }

    void setMoving(boolean moving) {
        this.moving = moving;
    }

    int moveDelay() {
        return moveDelay;
    }

    void setMoveDelay(int moveDelay) {
        this.moveDelay = moveDelay;
    }

    void decrementMoveDelay() {
        this.moveDelay--;
    }

    int cooldown() {
        return cooldown;
    }

    void setCooldown(int cooldown) {
        this.cooldown = cooldown;
    }

    void decrementCooldown() {
        if (this.cooldown > 0) {
            this.cooldown--;
        }
    }

    UnitOrder order() {
        return order;
    }

    void assignOrder(UnitOrder newOrder) {
        this.order = Objects.requireNonNull(newOrder, "newOrder");
        if (newOrder instanceof UnitOrder.MoveTo(int _, int targetY)) {
            this.retainedMoveTargetY = targetY;
        }
    }

    GroundCombatEffect effect() {
        return effect;
    }

    boolean isDrainingDeathEffect() {
        return count == 0 && effectTimer != 0;
    }

    int vulnerability() {
        return GroundUnitRules.vulnerability(type);
    }

    void applyDamage(int damage) {
        count = Math.max(0, count - damage);
        startEffect(count == 0 ? GroundCombatEffect.DESTROYED : GroundCombatEffect.HIT);
    }

    void startEffect(GroundCombatEffect newEffect) {
        Objects.requireNonNull(newEffect, "newEffect");
        effect = newEffect;
        effectTimer = GroundUnitRules.effectFrames(newEffect);
        effectDelay = INITIAL_EFFECT_DELAY_TICKS;
    }

    void stepEffectTimer() {
        if (effect == GroundCombatEffect.NONE) {
            return;
        }
        if (effectDelay == 0) {
            if (effectTimer != 0) {
                effectTimer--;
            }
            if (effectTimer == 0) {
                effect = GroundCombatEffect.NONE;
            } else {
                effectDelay = SUBSEQUENT_EFFECT_DELAY_TICKS;
            }
        } else {
            effectDelay--;
        }
    }

    UnitSnapshot toSnapshot(boolean attackerSide, int slotIndex) {
        int targetX = order instanceof UnitOrder.MoveTo(int tx, int _) ? tx : 0;
        int targetSlot = order instanceof UnitOrder.AttackSlot(int enemySlot) ? enemySlot : 0;
        return new UnitSnapshot(
                attackerSide,
                slotIndex,
                type,
                count,
                SNAPSHOT_HIT_POINTS,
                x,
                y,
                direction,
                step,
                order.mode(),
                targetX,
                retainedMoveTargetY,
                targetSlot,
                moveDelay,
                cooldown,
                effect,
                effectTimer,
                effectDelay,
                moving,
                GroundUnitRules.displayStrength(type, count));
    }
}
