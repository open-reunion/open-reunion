package org.openreunion.forces.ground;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.forces.ground.GroundEncounterRoster.AssignedSlot;
import org.openreunion.model.CardinalDirection;
import org.openreunion.model.GroundCombatEffect;
import org.openreunion.model.GroundUnitMode;
import org.openreunion.model.GroundUnitType;
import org.openreunion.model.ProjectileHeading;
import org.openreunion.random.SemanticRandom;

/**
 * Pure deterministic ground-combat tactical simulator operating solely on an encounter roster, tactical grid, and
 * campaign {@link SemanticRandom} stream.
 *
 * <p>Each active, unpaused round consumes exactly one {@code random.nextWord(2)} draw for side initiative and zero
 * decorative draws. When no live enemy remains while death effects or in-flight projectiles drain, surviving units hold
 * position. Strategic casualty settlement is performed separately by {@link GroundBattleBooker} from
 * {@link #outcome(boolean)}. Bases are represented strictly as immutable obstacle footprints on the tactical grid and
 * cannot be targeted or damaged.
 */
public final class GroundCombatSimulator {
    public static final int GRID_WIDTH = 16;
    public static final int GRID_HEIGHT = 9;
    public static final int BASE_SLOT = 21;

    /** Immutable tactical snapshot of one mobile ground combat unit slot. */
    public record UnitSnapshot(
            boolean attackerSide,
            int slotIndex,
            GroundUnitType type,
            int count,
            int hitPoints,
            int x,
            int y,
            CardinalDirection direction,
            int step,
            GroundUnitMode mode,
            int targetX,
            int targetY,
            int targetSlot,
            int moveDelay,
            int cooldown,
            GroundCombatEffect effect,
            int effectTimer,
            int effectDelay,
            boolean moving,
            int displayStrength) {
        public UnitSnapshot {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(direction, "direction");
            Objects.requireNonNull(mode, "mode");
            Objects.requireNonNull(effect, "effect");
        }
    }

    /** Immutable snapshot of a static base footprint on the tactical grid. */
    public record BaseSnapshot(boolean attackerSide, int slotIndex, int x, int y, boolean twoByTwo) {}

    /** Immutable snapshot of an in-flight artillery projectile in board-space sub-tile coordinates. */
    public record ProjectileSnapshot(
            boolean attackerSide,
            int x0,
            int y0,
            int x1,
            int y1,
            int step,
            int totalSteps,
            ProjectileHeading sprite,
            int damage) {
        public ProjectileSnapshot {
            Objects.requireNonNull(sprite, "sprite");
        }
    }

    /** Validation outcome for manual unit Move or Attack orders. */
    public enum OrderOutcome {
        APPLIED,
        BATTLE_ALREADY_OVER,
        INVALID_SLOT,
        DEAD_UNIT,
        OUT_OF_BOUNDS,
        CELL_OCCUPIED,
        INVALID_TARGET
    }

    private final BodyRef battleBody;
    private final boolean playerAttack;
    private final TacticalBattleSide attackers;
    private final TacticalBattleSide defenders;
    private final TacticalGrid grid = new TacticalGrid();
    private final GroundProjectileEngine projectiles = new GroundProjectileEngine();

    private boolean battleOver;
    private boolean playerWon;
    private boolean paused;
    private int selectedSlot;
    private boolean selectedOwnSide = true;

    private GroundCombatSimulator(
            BodyRef battleBody,
            boolean playerAttack,
            List<Integer> attackerTotals,
            List<Integer> attackerAttack,
            List<Integer> attackerDefence,
            List<Integer> attackerPool,
            List<AssignedSlot> attackerSlots,
            List<Integer> defenderTotals,
            List<Integer> defenderAttack,
            List<Integer> defenderDefence,
            List<AssignedSlot> defenderSlots) {
        this.battleBody = Objects.requireNonNull(battleBody, "battleBody");
        this.playerAttack = playerAttack;

        var filteredAttackers = new ArrayList<AssignedSlot>();
        for (AssignedSlot slot : attackerSlots) {
            if (slot.count() > 0 && filteredAttackers.size() < GroundEncounterRoster.MAX_SLOTS) {
                filteredAttackers.add(slot);
            }
        }
        int defenderLimit = Math.min(GroundEncounterRoster.MAX_SLOTS, defenderSlots.size());
        List<AssignedSlot> limitedDefenders = defenderSlots.subList(0, defenderLimit);

        this.attackers = new TacticalBattleSide(
                true, attackerTotals, attackerAttack, attackerDefence, attackerPool, filteredAttackers);
        this.defenders = new TacticalBattleSide(
                false, defenderTotals, defenderAttack, defenderDefence, List.of(0, 0, 0, 0), limitedDefenders);

        grid.clear();
        attackers.deployFormation();
        defenders.deployFormation();
        defenders.assignInitialTargets(attackers);
        grid.placeBaseObstacles(playerAttack);
    }

    /** Creates and initialises a tactical simulator from {@code draft}, immediately stepping round 1. */
    public static GroundCombatSimulator enter(GroundAssignmentDraft draft, SemanticRandom random) {
        Objects.requireNonNull(draft, "draft");
        Objects.requireNonNull(random, "random");
        GroundEncounterRoster roster = draft.roster();
        var sim = new GroundCombatSimulator(
                roster.battleBody(),
                roster.playerAttack(),
                roster.attackerTotals(),
                roster.attackerAttack(),
                roster.attackerDefence(),
                draft.attackerPool(),
                draft.attackerSlots(),
                roster.defenderTotals(),
                roster.defenderAttack(),
                roster.defenderDefence(),
                roster.defenderSlots());
        sim.step(random);
        return sim;
    }

    /**
     * Executes one tactical round unless paused or already finished, returning whether the battle ended on this step.
     */
    public boolean step(SemanticRandom random) {
        Objects.requireNonNull(random, "random");
        if (paused || battleOver) {
            return battleOver;
        }
        int firstSide = random.nextWord(2);
        if (firstSide == 0) {
            GroundCombatRound.executeAttackPass(attackers, defenders, projectiles);
            GroundCombatRound.executeAttackPass(defenders, attackers, projectiles);
        } else {
            GroundCombatRound.executeAttackPass(defenders, attackers, projectiles);
            GroundCombatRound.executeAttackPass(attackers, defenders, projectiles);
        }
        GroundCombatRound.executeMovementPass(attackers, defenders, grid);
        projectiles.advanceAll(grid, attackers, defenders);
        grid.clearDeadCells(attackers, defenders);
        evaluateTermination();
        advanceEffects();
        return battleOver;
    }

    /** Captures the current surviving totals and victory/retreat flags as an immutable tactical outcome. */
    public GroundCombatOutcome outcome(boolean retreated) {
        boolean won = battleOver && playerWon && !retreated;
        return new GroundCombatOutcome(
                battleBody,
                playerAttack,
                won,
                retreated,
                attackers.totalsList(),
                defenders.totalsList(),
                attackers.survivorTotalsList(),
                defenders.survivorTotalsList());
    }

    /**
     * Selects a live combat unit or static base ({@link #BASE_SLOT}) for HUD readout, or clears selection when slot is
     * {@code 0}.
     */
    public boolean selectUnit(boolean ownSide, int oneBasedSlot) {
        if (oneBasedSlot == 0) {
            selectedSlot = 0;
            return true;
        }
        if (oneBasedSlot == BASE_SLOT) {
            selectedOwnSide = ownSide;
            selectedSlot = BASE_SLOT;
            return true;
        }
        TacticalBattleSide side = ownSide ? attackers : defenders;
        TacticalUnit unit = side.findCombatUnit(oneBasedSlot);
        if (unit == null || !unit.isAlive()) {
            return false;
        }
        selectedOwnSide = ownSide;
        selectedSlot = oneBasedSlot;
        return true;
    }

    /** Assigns a Move order to {@code oneBasedOwnSlot}, rejecting dead units, out-of-bounds, or occupied cells. */
    public OrderOutcome issueMoveOrder(int oneBasedOwnSlot, int targetX, int targetY) {
        if (battleOver) {
            return OrderOutcome.BATTLE_ALREADY_OVER;
        }
        if (oneBasedOwnSlot < 1 || oneBasedOwnSlot > attackers.slotCount()) {
            return OrderOutcome.INVALID_SLOT;
        }
        TacticalUnit unit = attackers.combatUnit(oneBasedOwnSlot);
        if (!unit.isAlive()) {
            return OrderOutcome.DEAD_UNIT;
        }
        if (!TacticalGrid.inBounds(targetX, targetY)) {
            return OrderOutcome.OUT_OF_BOUNDS;
        }
        if (!grid.isEmpty(targetX, targetY)) {
            return OrderOutcome.CELL_OCCUPIED;
        }
        unit.assignOrder(new UnitOrder.MoveTo(targetX, targetY));
        return OrderOutcome.APPLIED;
    }

    /** Assigns an Attack order targeting a live hostile combat unit slot. */
    public OrderOutcome issueAttackOrder(int oneBasedOwnSlot, int oneBasedEnemySlot) {
        if (battleOver) {
            return OrderOutcome.BATTLE_ALREADY_OVER;
        }
        if (oneBasedOwnSlot < 1 || oneBasedOwnSlot > attackers.slotCount()) {
            return OrderOutcome.INVALID_SLOT;
        }
        TacticalUnit unit = attackers.combatUnit(oneBasedOwnSlot);
        if (!unit.isAlive()) {
            return OrderOutcome.DEAD_UNIT;
        }
        TacticalUnit target = defenders.findCombatUnit(oneBasedEnemySlot);
        if (target == null || !target.isAlive()) {
            return OrderOutcome.INVALID_TARGET;
        }
        unit.assignOrder(new UnitOrder.AttackSlot(oneBasedEnemySlot));
        return OrderOutcome.APPLIED;
    }

    /** Pauses or resumes tactical stepping (paused rounds consume zero RNG draws). */
    public void setPaused(boolean paused) {
        this.paused = paused;
    }

    public boolean isPaused() {
        return paused;
    }

    public boolean isBattleOver() {
        return battleOver;
    }

    public boolean playerWon() {
        return playerWon;
    }

    public int selectedSlot() {
        return selectedSlot;
    }

    public boolean selectedOwnSide() {
        return selectedOwnSide;
    }

    public List<Integer> attackerPool() {
        return attackers.reservePoolList();
    }

    public int gridCell(int x, int y) {
        return grid.cellCode(x, y);
    }

    /** Returns an immutable snapshot of all active mobile combat unit slots on both sides. */
    public List<UnitSnapshot> unitSnapshots() {
        var out = new ArrayList<UnitSnapshot>(attackers.slotCount() + defenders.slotCount());
        attackers.appendSnapshots(out);
        defenders.appendSnapshots(out);
        return List.copyOf(out);
    }

    /** Returns immutable snapshots of the static attacker and defender base footprints in side order. */
    public List<BaseSnapshot> baseSnapshots() {
        return List.of(
                new BaseSnapshot(
                        true,
                        BASE_SLOT,
                        GroundUnitRules.baseOriginX(playerAttack, true),
                        GroundUnitRules.BASE_ORIGIN_Y,
                        GroundUnitRules.isTwoByTwoBase(playerAttack, true)),
                new BaseSnapshot(
                        false,
                        BASE_SLOT,
                        GroundUnitRules.baseOriginX(playerAttack, false),
                        GroundUnitRules.BASE_ORIGIN_Y,
                        GroundUnitRules.isTwoByTwoBase(playerAttack, false)));
    }

    /** Returns an immutable snapshot of all currently in-flight artillery projectiles in board-space coordinates. */
    public List<ProjectileSnapshot> projectileSnapshots() {
        return projectiles.snapshots();
    }

    private void evaluateTermination() {
        boolean attackersAlive = attackers.hasAnyLiveUnits();
        boolean defendersAlive = defenders.hasAnyLiveUnits();
        if (!attackersAlive || !defendersAlive) {
            battleOver = true;
            playerWon = !defendersAlive;
        }
        if (battleOver
                && (attackers.hasDrainingDeathEffects()
                        || defenders.hasDrainingDeathEffects()
                        || projectiles.hasActiveProjectiles())) {
            battleOver = false;
        }
    }

    private void advanceEffects() {
        advanceSideEffects(attackers);
        advanceSideEffects(defenders);
    }

    private void advanceSideEffects(TacticalBattleSide side) {
        boolean ownSide = side.isAttackerSide();
        for (int slot = 1; slot <= side.slotCount(); slot++) {
            TacticalUnit unit = side.combatUnit(slot);
            if (unit.isAlive() || unit.effect() != GroundCombatEffect.NONE) {
                unit.stepEffectTimer();
                if (selectedSlot == slot && selectedOwnSide == ownSide && !unit.isAlive()) {
                    selectedSlot = 0;
                }
            }
        }
    }
}
