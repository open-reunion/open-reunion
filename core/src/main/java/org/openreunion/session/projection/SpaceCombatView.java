package org.openreunion.session.projection;

import java.util.List;
import java.util.Objects;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.model.BattleSide;
import org.openreunion.model.SpaceUnitType;
import org.openreunion.model.UnitClass;

/** Player-visible pending space encounter and settled space-combat result projections. */
public record SpaceCombatView(PendingSpaceEncounterView pendingEncounter, SpaceCombatResultView result) {

    public SpaceCombatView {
        Objects.requireNonNull(pendingEncounter, "pendingEncounter");
        Objects.requireNonNull(result, "result");
    }

    /** Returns an inactive space-combat projection with neither a pending encounter nor a settled result. */
    public static SpaceCombatView inactive() {
        return new SpaceCombatView(PendingSpaceEncounterView.inactive(), SpaceCombatResultView.inactive());
    }

    /** Strategic origin category for a ship group participating in a space encounter. */
    public enum SpaceEncounterSourceKind {
        PLAYER_MOBILE_FLEET,
        PLAYER_LOCAL_FORCE,
        FOREIGN_FORCE,
        BODY_GARRISON
    }

    /** Source-attributed tactical ship group projected for the staged space combat view. */
    public record SpaceEncounterGroupView(
            BattleSide side,
            SpaceEncounterSourceKind sourceKind,
            String sourceId,
            UnitClass unitClass,
            int count,
            int damagePerShip,
            int hitPointsPerShip,
            boolean mirroredStart) {
        public SpaceEncounterGroupView {
            Objects.requireNonNull(side, "side");
            Objects.requireNonNull(sourceKind, "sourceKind");
            Objects.requireNonNull(sourceId, "sourceId");
            Objects.requireNonNull(unitClass, "unitClass");
            if (unitClass.domain() != UnitClass.Domain.SPACE) {
                throw new IllegalArgumentException(
                        "SpaceEncounterGroupView requires SPACE unitClass, got " + unitClass);
            }
        }
    }

    /** Immutable tactical ship snapshot for rendering the circular radar wedge during space combat. */
    public record SpaceCombatShipView(
            int shipId, BattleSide side, SpaceUnitType unitType, int x, int y, boolean alive, int explosionFrame) {
        public SpaceCombatShipView {
            Objects.requireNonNull(side, "side");
            Objects.requireNonNull(unitType, "unitType");
        }
    }

    /** Pending space-combat state captured on {@code SPACE_COMBAT}. */
    public record PendingSpaceEncounterView(
            boolean active,
            long battleId,
            int stepNo,
            String battlePlanetId,
            String battleBodyId,
            String attackerFactionId,
            LocalisedText attackerDisplayName,
            int attackerForceNumber,
            boolean groundMode,
            boolean raceMissionHigh,
            int fighterGrade,
            int attackerShipCount,
            int defenderShipCount,
            int liveAttackerCount,
            int liveDefenderCount,
            List<SpaceEncounterGroupView> groups,
            List<SpaceCombatShipView> ships) {
        public PendingSpaceEncounterView {
            Objects.requireNonNull(battlePlanetId, "battlePlanetId");
            Objects.requireNonNull(battleBodyId, "battleBodyId");
            Objects.requireNonNull(attackerFactionId, "attackerFactionId");
            Objects.requireNonNull(attackerDisplayName, "attackerDisplayName");
            Objects.requireNonNull(groups, "groups");
            Objects.requireNonNull(ships, "ships");
            groups = List.copyOf(groups);
            ships = List.copyOf(ships);
        }

        public static PendingSpaceEncounterView inactive() {
            return new PendingSpaceEncounterView(
                    false, 0L, 0, "", "", "", LocalisedText.NONE, 0, false, false, 0, 0, 0, 0, 0, List.of(), List.of());
        }
    }

    /** Settled pre-END casualty summary captured on {@code SPACE_COMBAT_RESULT}. */
    public record SpaceCombatResultView(
            boolean active,
            long battleId,
            long resultId,
            boolean playerWon,
            boolean retreated,
            boolean groundHandoff,
            String battlePlanetId,
            String battleBodyId,
            String attackerFactionId,
            List<Integer> playerLosses,
            List<Integer> hostileLosses) {
        public SpaceCombatResultView {
            Objects.requireNonNull(battlePlanetId, "battlePlanetId");
            Objects.requireNonNull(battleBodyId, "battleBodyId");
            Objects.requireNonNull(attackerFactionId, "attackerFactionId");
            Objects.requireNonNull(playerLosses, "playerLosses");
            Objects.requireNonNull(hostileLosses, "hostileLosses");
            playerLosses = List.copyOf(playerLosses);
            hostileLosses = List.copyOf(hostileLosses);
        }

        public static SpaceCombatResultView inactive() {
            return new SpaceCombatResultView(
                    false, 0L, 0L, false, false, false, "", "", "", List.of(0, 0, 0, 0), List.of(0, 0, 0, 0));
        }
    }
}
