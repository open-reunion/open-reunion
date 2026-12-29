package org.openreunion.session.projection;

import java.util.List;
import java.util.Objects;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.model.BattleSide;
import org.openreunion.model.CardinalDirection;
import org.openreunion.model.GroundCombatEffect;
import org.openreunion.model.GroundUnitMode;
import org.openreunion.model.GroundUnitType;
import org.openreunion.model.ProjectileHeading;

/** Player-visible ground unit assignment, active tactical ground encounter, and settled result projections. */
public record GroundCombatView(
        PendingGroundAssignmentView pendingAssignment,
        PendingGroundEncounterView pendingEncounter,
        GroundCombatResultView result) {

    public GroundCombatView {
        Objects.requireNonNull(pendingAssignment, "pendingAssignment");
        Objects.requireNonNull(pendingEncounter, "pendingEncounter");
        Objects.requireNonNull(result, "result");
    }

    /** Returns an inactive ground-combat projection with no assignment, active battle, or settled result. */
    public static GroundCombatView inactive() {
        return new GroundCombatView(
                PendingGroundAssignmentView.inactive(),
                PendingGroundEncounterView.inactive(),
                GroundCombatResultView.inactive());
    }

    /** Pre-battle or post-deployment ground unit assignment slot summary. */
    public record GroundSlotView(int slotIndex, GroundUnitType unitType, int count, int displayStrength) {
        public GroundSlotView {
            if (slotIndex < 1) {
                throw new IllegalArgumentException("slotIndex must be positive: " + slotIndex);
            }
            Objects.requireNonNull(unitType, "unitType");
            if (count < 0) {
                throw new IllegalArgumentException("count cannot be negative: " + count);
            }
            if (displayStrength < 0) {
                throw new IllegalArgumentException("displayStrength cannot be negative: " + displayStrength);
            }
        }
    }

    /** Player-visible snapshot of a static ground base footprint on the tactical grid. */
    public record GroundBaseView(BattleSide side, int slotIndex, int x, int y, boolean twoByTwo) {
        /** Canonical slot index assigned to static attacker and defender bases. */
        public static final int BASE_SLOT = 21;

        public GroundBaseView {
            Objects.requireNonNull(side, "side");
            if (slotIndex <= 0) {
                throw new IllegalArgumentException("slotIndex must be positive: " + slotIndex);
            }
            if (x < 0 || y < 0) {
                throw new IllegalArgumentException("base coordinates must be non-negative: (" + x + ", " + y + ")");
            }
        }

        /** Returns whether tile {@code (tileX, tileY)} falls inside this base's tactical footprint. */
        public boolean occupiesTile(int tileX, int tileY) {
            if (twoByTwo) {
                return (tileX == x || tileX == x + 1) && (tileY == y || tileY == y + 1);
            }
            return tileX == x && tileY == y;
        }
    }

    /** Player-visible snapshot of a mobile ground combat unit slot during active ground combat. */
    public record GroundUnitView(
            BattleSide side,
            int slotIndex,
            GroundUnitType unitKind,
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
        public GroundUnitView {
            Objects.requireNonNull(side, "side");
            if (slotIndex <= 0) {
                throw new IllegalArgumentException("slotIndex must be positive: " + slotIndex);
            }
            Objects.requireNonNull(unitKind, "unitKind");
            Objects.requireNonNull(direction, "direction");
            Objects.requireNonNull(mode, "mode");
            Objects.requireNonNull(effect, "effect");
            if (displayStrength < 0) {
                throw new IllegalArgumentException("displayStrength cannot be negative: " + displayStrength);
            }
        }
    }

    /** Player-visible snapshot of an in-flight ground artillery projectile. */
    public record GroundProjectileView(
            BattleSide side,
            int x0,
            int y0,
            int x1,
            int y1,
            int step,
            int totalSteps,
            ProjectileHeading sprite,
            int damage) {
        public GroundProjectileView {
            Objects.requireNonNull(side, "side");
            Objects.requireNonNull(sprite, "sprite");
        }
    }

    /** Pre-battle ground unit assignment screen view ({@code GRBEOSZT.PIC}). */
    public record PendingGroundAssignmentView(
            boolean active,
            long battleId,
            String battlePlanetId,
            String battleBodyId,
            String attackerFactionId,
            LocalisedText attackerDisplayName,
            boolean playerAttack,
            List<GroundSlotView> attackerSlots,
            List<Integer> attackerPool,
            List<GroundSlotView> defenderSlots) {
        public PendingGroundAssignmentView {
            Objects.requireNonNull(battlePlanetId, "battlePlanetId");
            Objects.requireNonNull(battleBodyId, "battleBodyId");
            Objects.requireNonNull(attackerFactionId, "attackerFactionId");
            Objects.requireNonNull(attackerDisplayName, "attackerDisplayName");
            Objects.requireNonNull(attackerSlots, "attackerSlots");
            Objects.requireNonNull(attackerPool, "attackerPool");
            Objects.requireNonNull(defenderSlots, "defenderSlots");
            attackerSlots = List.copyOf(attackerSlots);
            attackerPool = List.copyOf(attackerPool);
            defenderSlots = List.copyOf(defenderSlots);
        }

        public static PendingGroundAssignmentView inactive() {
            return new PendingGroundAssignmentView(
                    false, 0L, "", "", "", LocalisedText.NONE, false, List.of(), List.of(0, 0, 0, 0), List.of());
        }
    }

    /** Active tactical ground combat screen view ({@code GRWAR.PIC}). */
    public record PendingGroundEncounterView(
            boolean active,
            long battleId,
            String battlePlanetId,
            String battleBodyId,
            String attackerFactionId,
            LocalisedText attackerDisplayName,
            boolean playerAttack,
            boolean paused,
            int surfaceIndex,
            int selectedSlot,
            boolean selectedOwnSide,
            List<GroundUnitView> units,
            List<GroundBaseView> bases,
            List<GroundProjectileView> projectiles,
            List<Integer> attackerPool) {
        public PendingGroundEncounterView {
            Objects.requireNonNull(battlePlanetId, "battlePlanetId");
            Objects.requireNonNull(battleBodyId, "battleBodyId");
            Objects.requireNonNull(attackerFactionId, "attackerFactionId");
            Objects.requireNonNull(attackerDisplayName, "attackerDisplayName");
            Objects.requireNonNull(units, "units");
            Objects.requireNonNull(bases, "bases");
            Objects.requireNonNull(projectiles, "projectiles");
            Objects.requireNonNull(attackerPool, "attackerPool");
            units = List.copyOf(units);
            bases = List.copyOf(bases);
            projectiles = List.copyOf(projectiles);
            attackerPool = List.copyOf(attackerPool);
        }

        public static PendingGroundEncounterView inactive() {
            return new PendingGroundEncounterView(
                    false,
                    0L,
                    "",
                    "",
                    "",
                    LocalisedText.NONE,
                    false,
                    false,
                    1,
                    0,
                    true,
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(0, 0, 0, 0));
        }
    }

    /** Settled pre-END ground casualty summary captured on {@code GROUND_COMBAT_RESULT}. */
    public record GroundCombatResultView(
            boolean active,
            long battleId,
            long resultId,
            boolean playerAttack,
            boolean playerWon,
            boolean retreated,
            String battlePlanetId,
            String battleBodyId,
            String attackerFactionId,
            List<Integer> playerLosses,
            List<Integer> hostileLosses) {
        public GroundCombatResultView {
            Objects.requireNonNull(battlePlanetId, "battlePlanetId");
            Objects.requireNonNull(battleBodyId, "battleBodyId");
            Objects.requireNonNull(attackerFactionId, "attackerFactionId");
            Objects.requireNonNull(playerLosses, "playerLosses");
            Objects.requireNonNull(hostileLosses, "hostileLosses");
            playerLosses = List.copyOf(playerLosses);
            hostileLosses = List.copyOf(hostileLosses);
        }

        public static GroundCombatResultView inactive() {
            return new GroundCombatResultView(
                    false, 0L, 0L, false, false, false, "", "", "", List.of(0, 0, 0, 0), List.of(0, 0, 0, 0));
        }
    }
}
