package org.openreunion.forces.ground;

import java.util.ArrayList;
import java.util.List;
import org.openreunion.forces.ground.GroundCombatSimulator.ProjectileSnapshot;
import org.openreunion.forces.ground.TacticalGrid.CellOccupant;
import org.openreunion.model.ProjectileHeading;

/**
 * Manages in-flight ground artillery projectiles in board-space sub-tile coordinates, including step advancement,
 * impact damage resolution against the occupied destination tile, and immediate compaction on removal.
 */
final class GroundProjectileEngine {
    private static final int ARTILLERY_DAMAGE_DIVISOR = 180;
    private static final int MIN_DAMAGE = 1;
    private static final int MAX_DAMAGE = 15;

    private static final class InFlightProjectile {
        final int x0;
        final int y0;
        final int x1;
        final int y1;
        final int totalSteps;
        final ProjectileHeading sprite;
        final int damage;
        int step;

        InFlightProjectile(int x0, int y0, int x1, int y1, int totalSteps, ProjectileHeading sprite, int damage) {
            this.x0 = x0;
            this.y0 = y0;
            this.x1 = x1;
            this.y1 = y1;
            this.totalSteps = totalSteps;
            this.sprite = sprite;
            this.damage = damage;
            this.step = 1;
        }
    }

    private final List<InFlightProjectile> attackerProjectiles = new ArrayList<>();
    private final List<InFlightProjectile> defenderProjectiles = new ArrayList<>();

    void launch(boolean attackerSide, TacticalUnit shooter, TacticalUnit target, int power) {
        var projectile = new InFlightProjectile(
                BattlefieldGeometry.boardX(shooter),
                BattlefieldGeometry.boardY(shooter),
                BattlefieldGeometry.boardX(target),
                BattlefieldGeometry.boardY(target),
                BattlefieldGeometry.projectileTotalSteps(shooter, target),
                BattlefieldGeometry.projectileHeading16(shooter.x(), shooter.y(), target.x(), target.y()),
                power);
        listForSide(attackerSide).add(projectile);
    }

    void advanceAll(TacticalGrid grid, TacticalBattleSide attackers, TacticalBattleSide defenders) {
        advanceSide(true, attackerProjectiles, grid, defenders);
        advanceSide(false, defenderProjectiles, grid, attackers);
    }

    boolean hasActiveProjectiles() {
        return !attackerProjectiles.isEmpty() || !defenderProjectiles.isEmpty();
    }

    List<ProjectileSnapshot> snapshots() {
        var out = new ArrayList<ProjectileSnapshot>(attackerProjectiles.size() + defenderProjectiles.size());
        appendSnapshots(out, true, attackerProjectiles);
        appendSnapshots(out, false, defenderProjectiles);
        return List.copyOf(out);
    }

    private static void advanceSide(
            boolean attackerSide, List<InFlightProjectile> list, TacticalGrid grid, TacticalBattleSide opposing) {
        int index = 0;
        while (index < list.size()) {
            InFlightProjectile projectile = list.get(index);
            if (projectile.step == projectile.totalSteps) {
                resolveImpact(attackerSide, projectile, grid, opposing);
                // Keep index unchanged so the element shifted into this slot is processed in the same pass.
                list.remove(index);
            } else {
                projectile.step++;
                index++;
            }
        }
    }

    private static void resolveImpact(
            boolean attackerSide, InFlightProjectile projectile, TacticalGrid grid, TacticalBattleSide opposing) {
        int cellX = projectile.x1 / BattlefieldGeometry.SUBTILE_SCALE;
        int cellY = projectile.y1 / BattlefieldGeometry.SUBTILE_SCALE;
        if (!TacticalGrid.inBounds(cellX, cellY)) {
            return;
        }
        CellOccupant occupant = grid.occupantAt(cellX, cellY);
        if (!(occupant instanceof CellOccupant.CombatUnit(boolean cellAttackerSide, int slotIndex))
                || cellAttackerSide == attackerSide) {
            return;
        }
        TacticalUnit hit = opposing.findCombatUnit(slotIndex);
        if (hit == null) {
            return;
        }
        int damage = Math.clamp(
                (hit.vulnerability() * projectile.damage) / ARTILLERY_DAMAGE_DIVISOR, MIN_DAMAGE, MAX_DAMAGE);
        hit.applyDamage(damage);
    }

    private List<InFlightProjectile> listForSide(boolean attackerSide) {
        return attackerSide ? attackerProjectiles : defenderProjectiles;
    }

    private static void appendSnapshots(
            List<ProjectileSnapshot> out, boolean attackerSide, List<InFlightProjectile> list) {
        for (InFlightProjectile p : list) {
            out.add(new ProjectileSnapshot(
                    attackerSide, p.x0, p.y0, p.x1, p.y1, p.step, p.totalSteps, p.sprite, p.damage));
        }
    }
}
