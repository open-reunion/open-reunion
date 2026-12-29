package org.openreunion.forces.ground;

import org.openreunion.model.CardinalDirection;
import org.openreunion.model.GroundCombatEffect;
import org.openreunion.model.GroundUnitType;

/**
 * Executes one tactical round's attack and movement passes against the shared grid and projectile engine.
 *
 * <p>Surviving units whose target is destroyed transition to {@link UnitOrder.Hold} when no live enemy remains during
 * death-effect or projectile drain. During {@link UnitOrder.AttackSlot} tile arrival, range checks evaluate using the
 * decremented substep counter ({@code step - 1}) prior to rotating the unit towards its next path direction.
 */
final class GroundCombatRound {
    private static final int DIRECT_DAMAGE_DIVISOR = 500;
    private static final int MIN_DAMAGE = 1;
    private static final int MAX_DAMAGE = 15;
    private static final int TILE_SUBSTEPS = 16;

    private GroundCombatRound() {}

    static void executeAttackPass(
            TacticalBattleSide acting, TacticalBattleSide opposing, GroundProjectileEngine projectiles) {
        int ownCount = acting.slotCount();
        int enemyCount = opposing.slotCount();
        for (int slot = 1; slot <= ownCount; slot++) {
            TacticalUnit unit = acting.combatUnit(slot);
            if (!unit.isAlive()) {
                continue;
            }
            if (unit.order() instanceof UnitOrder.AttackSlot(int enemySlot)) {
                TacticalUnit currentTarget = opposing.findCombatUnit(enemySlot);
                if (currentTarget == null || !currentTarget.isAlive()) {
                    retargetAfterLoss(acting, opposing, unit);
                }
            }
            if (enemyCount != 0 && unit.effect() == GroundCombatEffect.NONE && unit.cooldown() == 0) {
                int targetSlot = selectWeaponTarget(unit, opposing);
                if (targetSlot > 0) {
                    fireWeapon(acting, unit, opposing.findCombatUnit(targetSlot), projectiles);
                }
            }
            unit.decrementCooldown();
        }
    }

    static void executeMovementPass(TacticalBattleSide attackers, TacticalBattleSide defenders, TacticalGrid grid) {
        advanceSideMovement(attackers, defenders, grid);
        advanceSideMovement(defenders, attackers, grid);
    }

    private static void retargetAfterLoss(TacticalBattleSide acting, TacticalBattleSide opposing, TacticalUnit unit) {
        if (acting.isAttackerSide()) {
            unit.assignOrder(UnitOrder.Hold.INSTANCE);
            return;
        }
        int nearest = acting.findNearestLiveSlot(unit, opposing);
        if (nearest > 0) {
            unit.assignOrder(new UnitOrder.AttackSlot(nearest));
        } else {
            unit.assignOrder(UnitOrder.Hold.INSTANCE);
        }
    }

    private static int selectWeaponTarget(TacticalUnit unit, TacticalBattleSide opposing) {
        if (unit.order() instanceof UnitOrder.AttackSlot(int enemySlot)
                && enemySlot > 0
                && opposing.isLiveUnit(enemySlot)
                && BattlefieldGeometry.inWeaponRange(unit.type(), unit, opposing.findCombatUnit(enemySlot))) {
            return enemySlot;
        }
        int fallbackTarget = 0;
        for (int candidateSlot = 1; candidateSlot <= opposing.slotCount(); candidateSlot++) {
            TacticalUnit candidate = opposing.combatUnit(candidateSlot);
            if (candidate.isAlive() && BattlefieldGeometry.inWeaponRange(unit.type(), unit, candidate)) {
                // Keep scanning so the highest-indexed live target in range wins when no ordered target matches.
                fallbackTarget = candidateSlot;
            }
        }
        return fallbackTarget;
    }

    private static void fireWeapon(
            TacticalBattleSide acting, TacticalUnit shooter, TacticalUnit target, GroundProjectileEngine projectiles) {
        if (target == null || !target.isAlive()) {
            return;
        }
        GroundUnitType shooterType = shooter.type();
        int sideTotal = acting.totalFor(shooterType);
        if (BattlefieldGeometry.isAdjacent(shooter, target) || shooterType != GroundUnitType.MISSILE_LAUNCHER) {
            int sideAttack = acting.attackFor(shooterType);
            int scaledAttack = sideTotal == 0 ? 0 : (shooter.count() * sideAttack) / sideTotal;
            int damage =
                    Math.clamp((target.vulnerability() * scaledAttack) / DIRECT_DAMAGE_DIVISOR, MIN_DAMAGE, MAX_DAMAGE);
            target.applyDamage(damage);
            shooter.startEffect(GroundCombatEffect.firingEffectFor(shooterType));
            if (!shooter.isMoving()) {
                shooter.setDirection(
                        BattlefieldGeometry.directionTowards(shooter.x(), shooter.y(), target.x(), target.y()));
            }
        } else {
            int sideDefence = acting.defenceFor(shooterType);
            int power = sideTotal == 0 ? 0 : (shooter.count() * sideDefence) / sideTotal;
            shooter.startEffect(GroundCombatEffect.ARTILLERY_LAUNCH);
            projectiles.launch(acting.isAttackerSide(), shooter, target, power);
        }
        shooter.setCooldown(GroundUnitRules.cooldown(shooterType));
    }

    private static void advanceSideMovement(TacticalBattleSide acting, TacticalBattleSide opposing, TacticalGrid grid) {
        boolean attackerSide = acting.isAttackerSide();
        int count = acting.slotCount();
        for (int slot = 1; slot <= count; slot++) {
            TacticalUnit unit = acting.combatUnit(slot);
            if (!unit.isAlive()) {
                continue;
            }
            if (unit.moveDelay() != 0) {
                unit.decrementMoveDelay();
                continue;
            }
            CardinalDirection oldDir = unit.direction();
            int aheadX = unit.x() + oldDir.dx();
            int aheadY = unit.y() + oldDir.dy();
            boolean aheadAvailable =
                    !TacticalGrid.inBounds(aheadX, aheadY) || grid.isFreeOrOwnedBy(aheadX, aheadY, attackerSide, slot);
            if (!unit.isMoving() || aheadAvailable || !(unit.order() instanceof UnitOrder.Hold)) {
                if (aheadAvailable) {
                    unit.incrementStep();
                }
                if (unit.step() == TILE_SUBSTEPS || !unit.isMoving()) {
                    advanceUnitTile(attackerSide, slot, unit, oldDir, opposing, grid);
                }
                unit.setMoveDelay(GroundUnitRules.moveDelay(unit.type()));
            }
        }
    }

    private static void advanceUnitTile(
            boolean attackerSide,
            int slot,
            TacticalUnit unit,
            CardinalDirection oldDir,
            TacticalBattleSide opposing,
            TacticalGrid grid) {
        grid.clearCell(unit.x(), unit.y());
        if (unit.isMoving()) {
            int oldAheadX = unit.x() + oldDir.dx();
            int oldAheadY = unit.y() + oldDir.dy();
            if (TacticalGrid.inBounds(oldAheadX, oldAheadY)) {
                grid.clearCell(oldAheadX, oldAheadY);
            }
            unit.setPosition(oldAheadX, oldAheadY);
        }
        unit.setMoving(true);

        CardinalDirection nextDir = switch (unit.order()) {
            case UnitOrder.Hold _ -> null;
            case UnitOrder.MoveTo(int targetX, int targetY) -> {
                CardinalDirection dir = GridPathfinder.nextStep(grid, unit.x(), unit.y(), targetX, targetY);
                if (unit.x() == targetX && unit.y() == targetY) {
                    unit.assignOrder(UnitOrder.Hold.INSTANCE);
                }
                yield dir;
            }
            case UnitOrder.AttackSlot(int enemySlot) -> {
                TacticalUnit target = opposing.findCombatUnit(enemySlot);
                if (target == null || !target.isAlive()) {
                    unit.assignOrder(UnitOrder.Hold.INSTANCE);
                    unit.setMoving(false);
                    yield null;
                }
                CardinalDirection dir = GridPathfinder.nextStep(grid, unit.x(), unit.y(), target.x(), target.y());
                int savedStep = unit.step();
                if (savedStep != 0) {
                    unit.setStep(savedStep - 1);
                }
                if (BattlefieldGeometry.inWeaponRange(unit.type(), unit, target)) {
                    unit.setMoving(false);
                }
                unit.setStep(savedStep);
                yield dir;
            }
        };

        if (nextDir == null) {
            unit.setMoving(false);
        } else {
            unit.setDirection(nextDir);
        }
        if (BattlefieldGeometry.isAtGridEdge(unit.direction(), unit.x(), unit.y())) {
            unit.setMoving(false);
        }
        if (unit.isMoving()) {
            int nx = unit.x() + unit.direction().dx();
            int ny = unit.y() + unit.direction().dy();
            if (!TacticalGrid.inBounds(nx, ny) || !grid.isFreeOrOwnedBy(nx, ny, attackerSide, slot)) {
                unit.setMoving(false);
            }
        }
        grid.occupy(unit.x(), unit.y(), attackerSide, slot);
        if (unit.isMoving()) {
            grid.occupy(
                    unit.x() + unit.direction().dx(),
                    unit.y() + unit.direction().dy(),
                    attackerSide,
                    slot);
        }
        unit.setStep(0);
    }
}
