package org.openreunion.headless;

import static org.openreunion.headless.HeadlessProjectionSupport.echo;

import java.util.List;
import org.openreunion.model.BattleSide;
import org.openreunion.model.CardinalDirection;
import org.openreunion.model.GroundCombatEffect;
import org.openreunion.model.GroundUnitMode;
import org.openreunion.model.GroundUnitType;
import org.openreunion.model.ProjectileHeading;
import org.openreunion.model.SpaceUnitType;
import org.openreunion.session.projection.GroundCombatView.PendingGroundAssignmentView;
import org.openreunion.session.projection.GroundCombatView.PendingGroundEncounterView;
import org.openreunion.session.projection.SpaceCombatView.PendingSpaceEncounterView;

/** Serialises space and ground combat projections into headless JSONL DTOs preserving legacy numeric wire codes. */
final class HeadlessCombatSerialiser {
    private HeadlessCombatSerialiser() {}

    static PendingSpaceEncounterDto toPendingSpaceEncounterDto(PendingSpaceEncounterView encounter) {
        var groups = encounter.groups().stream()
                .map(g -> new SpaceEncounterGroupDto(
                        g.side().name(),
                        g.sourceKind().name(),
                        g.sourceId(),
                        g.unitClass().key(),
                        g.count(),
                        g.damagePerShip(),
                        g.hitPointsPerShip(),
                        g.mirroredStart()))
                .toList();
        var ships = encounter.ships().stream()
                .map(s -> new SpaceCombatShipDto(
                        s.shipId(),
                        s.side().name(),
                        spaceUnitClassOrdinal(s.unitType()),
                        s.x(),
                        s.y(),
                        s.alive(),
                        s.explosionFrame()))
                .toList();
        return new PendingSpaceEncounterDto(
                encounter.active(),
                encounter.battleId(),
                encounter.stepNo(),
                encounter.battlePlanetId(),
                encounter.battleBodyId(),
                encounter.attackerFactionId(),
                echo(encounter.attackerDisplayName()),
                encounter.attackerForceNumber(),
                encounter.groundMode(),
                encounter.raceMissionHigh(),
                encounter.fighterGrade(),
                encounter.attackerShipCount(),
                encounter.defenderShipCount(),
                encounter.liveAttackerCount(),
                encounter.liveDefenderCount(),
                groups,
                ships);
    }

    static PendingGroundAssignmentDto toPendingGroundAssignmentDto(PendingGroundAssignmentView assign) {
        var attackerSlots = assign.attackerSlots().stream()
                .map(s -> new GroundSlotDto(s.slotIndex(), groundUnitTypeIndex(s.unitType()), s.count()))
                .toList();
        var defenderSlots = assign.defenderSlots().stream()
                .map(s -> new GroundSlotDto(s.slotIndex(), groundUnitTypeIndex(s.unitType()), s.count()))
                .toList();
        return new PendingGroundAssignmentDto(
                assign.active(),
                assign.battleId(),
                assign.battlePlanetId(),
                assign.battleBodyId(),
                assign.attackerFactionId(),
                echo(assign.attackerDisplayName()),
                assign.playerAttack(),
                attackerSlots,
                assign.attackerPool(),
                defenderSlots);
    }

    static PendingGroundEncounterDto toPendingGroundEncounterDto(PendingGroundEncounterView encounter) {
        var units = encounter.units().stream()
                .map(u -> new GroundUnitDto(
                        u.side() == BattleSide.ATTACKER,
                        u.slotIndex(),
                        u.unitKind(),
                        u.count(),
                        u.hitPoints(),
                        u.x(),
                        u.y(),
                        cardinalDirectionCode(u.direction()),
                        u.step(),
                        u.mode(),
                        u.targetX(),
                        u.targetY(),
                        u.targetSlot(),
                        u.moveDelay(),
                        u.cooldown(),
                        groundCombatEffectCode(u.effect()),
                        u.effectTimer(),
                        u.effectDelay(),
                        u.moving()))
                .toList();
        var bases = encounter.bases().stream()
                .map(b -> new GroundBaseDto(b.side() == BattleSide.ATTACKER, b.slotIndex(), b.x(), b.y(), b.twoByTwo()))
                .toList();
        var projectiles = encounter.projectiles().stream()
                .map(p -> new GroundProjectileDto(
                        p.side() == BattleSide.ATTACKER,
                        p.x0(),
                        p.y0(),
                        p.x1(),
                        p.y1(),
                        p.step(),
                        p.totalSteps(),
                        projectileHeadingCode(p.sprite()),
                        p.damage()))
                .toList();
        return new PendingGroundEncounterDto(
                encounter.active(),
                encounter.battleId(),
                encounter.battlePlanetId(),
                encounter.battleBodyId(),
                encounter.attackerFactionId(),
                echo(encounter.attackerDisplayName()),
                encounter.playerAttack(),
                encounter.paused(),
                encounter.surfaceIndex(),
                encounter.selectedSlot(),
                encounter.selectedOwnSide(),
                units,
                bases,
                projectiles,
                encounter.attackerPool());
    }

    private static int spaceUnitClassOrdinal(SpaceUnitType unitType) {
        return switch (unitType) {
            case HUNTER -> 1;
            case STARFIGHTER -> 2;
            case DESTROYER -> 3;
            case CRUISER -> 4;
        };
    }

    private static int groundUnitTypeIndex(GroundUnitType unitType) {
        return switch (unitType) {
            case TROOPER -> 0;
            case BATTLE_TANK -> 1;
            case AIRCRAFT -> 2;
            case MISSILE_LAUNCHER -> 3;
        };
    }

    private static int cardinalDirectionCode(CardinalDirection direction) {
        return switch (direction) {
            case WEST -> 1;
            case NORTH -> 2;
            case EAST -> 3;
            case SOUTH -> 4;
        };
    }

    private static int groundCombatEffectCode(GroundCombatEffect effect) {
        return switch (effect) {
            case NONE -> 0;
            case TROOPER_FIRE -> 1;
            case BATTLE_TANK_FIRE -> 2;
            case AIRCRAFT_FIRE -> 3;
            case MISSILE_LAUNCHER_FIRE -> 4;
            case ARTILLERY_LAUNCH -> 5;
            case DEFENDER_ARTILLERY_LAUNCH -> 6;
            case DESTROYED -> 7;
            case HIT -> 8;
        };
    }

    private static int projectileHeadingCode(ProjectileHeading heading) {
        return switch (heading) {
            case SOUTH -> 0;
            case SOUTH_SOUTHWEST -> 1;
            case SOUTHWEST -> 2;
            case WEST_SOUTHWEST -> 3;
            case WEST -> 4;
            case WEST_NORTHWEST -> 5;
            case NORTHWEST -> 6;
            case NORTH_NORTHWEST -> 7;
            case NORTH -> 8;
            case NORTH_NORTHEAST -> 9;
            case NORTHEAST -> 10;
            case EAST_NORTHEAST -> 11;
            case EAST -> 12;
            case EAST_SOUTHEAST -> 13;
            case SOUTHEAST -> 14;
            case SOUTH_SOUTHEAST -> 15;
        };
    }

    record SpaceEncounterGroupDto(
            String side,
            String sourceKind,
            String sourceId,
            String unitClassId,
            int count,
            int damagePerShip,
            int hitPointsPerShip,
            boolean mirroredStart) {}

    record SpaceCombatShipDto(
            int shipId, String side, int spaceClassOrdinal, int x, int y, boolean alive, int explosionFrame) {}

    record PendingSpaceEncounterDto(
            boolean active,
            long battleId,
            int stepNo,
            String battlePlanetId,
            String battleBodyId,
            String attackerFactionId,
            String attackerDisplayName,
            int attackerForceNumber,
            boolean groundMode,
            boolean raceMissionHigh,
            int fighterGrade,
            int attackerShipCount,
            int defenderShipCount,
            int liveAttackerCount,
            int liveDefenderCount,
            List<SpaceEncounterGroupDto> groups,
            List<SpaceCombatShipDto> ships) {}

    record GroundSlotDto(int slotIndex, int unitType, int count) {}

    record PendingGroundAssignmentDto(
            boolean active,
            long battleId,
            String battlePlanetId,
            String battleBodyId,
            String attackerFactionId,
            String attackerDisplayName,
            boolean playerAttack,
            List<GroundSlotDto> attackerSlots,
            List<Integer> attackerPool,
            List<GroundSlotDto> defenderSlots) {}

    record GroundUnitDto(
            boolean attackerSide,
            int slotIndex,
            GroundUnitType unitKind,
            int count,
            int hitPoints,
            int x,
            int y,
            int direction,
            int step,
            GroundUnitMode mode,
            int targetX,
            int targetY,
            int targetSlot,
            int moveDelay,
            int cooldown,
            int effect,
            int effectTimer,
            int effectDelay,
            boolean moving) {}

    record GroundBaseDto(boolean attackerSide, int slotIndex, int x, int y, boolean twoByTwo) {}

    record GroundProjectileDto(
            boolean attackerSide, int x0, int y0, int x1, int y1, int step, int totalSteps, int sprite, int damage) {}

    record PendingGroundEncounterDto(
            boolean active,
            long battleId,
            String battlePlanetId,
            String battleBodyId,
            String attackerFactionId,
            String attackerDisplayName,
            boolean playerAttack,
            boolean paused,
            int surfaceIndex,
            int selectedSlot,
            boolean selectedOwnSide,
            List<GroundUnitDto> units,
            List<GroundBaseDto> bases,
            List<GroundProjectileDto> projectiles,
            List<Integer> attackerPool) {}
}
