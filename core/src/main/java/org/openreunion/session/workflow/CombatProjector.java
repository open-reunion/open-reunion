package org.openreunion.session.workflow;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.forces.ground.GroundAssignmentDraft;
import org.openreunion.forces.ground.GroundBattleResult;
import org.openreunion.forces.ground.GroundCombatSimulator;
import org.openreunion.forces.ground.GroundEncounterRoster.AssignedSlot;
import org.openreunion.forces.space.SpaceBattleResult;
import org.openreunion.forces.space.SpaceCombatShip;
import org.openreunion.forces.space.SpaceCombatSimulator;
import org.openreunion.forces.space.SpaceEncounterRoster.CollectedShipGroup;
import org.openreunion.forces.space.SpaceEncounterRoster.SourceRef;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextKey;
import org.openreunion.model.BattleSide;
import org.openreunion.session.projection.GroundCombatView;
import org.openreunion.session.projection.GroundCombatView.GroundBaseView;
import org.openreunion.session.projection.GroundCombatView.GroundCombatResultView;
import org.openreunion.session.projection.GroundCombatView.GroundProjectileView;
import org.openreunion.session.projection.GroundCombatView.GroundSlotView;
import org.openreunion.session.projection.GroundCombatView.GroundUnitView;
import org.openreunion.session.projection.GroundCombatView.PendingGroundAssignmentView;
import org.openreunion.session.projection.GroundCombatView.PendingGroundEncounterView;
import org.openreunion.session.projection.SpaceCombatView;
import org.openreunion.session.projection.SpaceCombatView.PendingSpaceEncounterView;
import org.openreunion.session.projection.SpaceCombatView.SpaceCombatResultView;
import org.openreunion.session.projection.SpaceCombatView.SpaceCombatShipView;
import org.openreunion.session.projection.SpaceCombatView.SpaceEncounterGroupView;
import org.openreunion.session.projection.SpaceCombatView.SpaceEncounterSourceKind;

/** Pure read-only projector for pending space/ground encounters, ground assignment, and settled combat results. */
final class CombatProjector {
    private CombatProjector() {}

    static SpaceCombatView projectSpaceCombat(
            PendingSpaceEncounter pendingSpaceEncounter,
            long activeSpaceBattleId,
            SpaceCombatSimulator activeSpaceSimulator,
            PendingSpaceEncounter settledSpaceEncounter,
            SpaceBattleResult activeSpaceResult,
            boolean settledGroundHandoff) {
        return new SpaceCombatView(
                projectSpaceEncounter(pendingSpaceEncounter, activeSpaceBattleId, activeSpaceSimulator),
                projectSpaceResult(settledSpaceEncounter, activeSpaceResult, settledGroundHandoff));
    }

    static GroundCombatView projectGroundCombat(
            DefinitionCatalogue catalogue,
            PendingGroundEncounter pendingGroundAssignment,
            long activeGroundAssignmentBattleId,
            GroundAssignmentDraft activeGroundDraft,
            PendingGroundEncounter pendingGroundBattle,
            long activeGroundBattleId,
            GroundCombatSimulator activeGroundSimulator,
            PendingGroundEncounter settledGroundEncounter,
            GroundBattleResult activeGroundResult) {
        return new GroundCombatView(
                projectGroundAssignment(pendingGroundAssignment, activeGroundAssignmentBattleId, activeGroundDraft),
                projectGroundEncounter(catalogue, pendingGroundBattle, activeGroundBattleId, activeGroundSimulator),
                projectGroundResult(settledGroundEncounter, activeGroundResult));
    }

    private static PendingSpaceEncounterView projectSpaceEncounter(
            PendingSpaceEncounter encounter, long battleId, SpaceCombatSimulator simulator) {
        if (encounter == null) {
            return PendingSpaceEncounterView.inactive();
        }
        var groups = new ArrayList<SpaceEncounterGroupView>(
                encounter.roster().groups().size());
        for (CollectedShipGroup group : encounter.roster().groups()) {
            SpaceEncounterSourceKind sourceKind;
            String sourceId;
            switch (group.source()) {
                case SourceRef.PlayerMobileFleet pf -> {
                    sourceKind = SpaceEncounterSourceKind.PLAYER_MOBILE_FLEET;
                    sourceId = pf.fleetId().sequenceDecimal();
                }
                case SourceRef.PlayerLocalForce lf -> {
                    sourceKind = SpaceEncounterSourceKind.PLAYER_LOCAL_FORCE;
                    sourceId = lf.body().taggedKey();
                }
                case SourceRef.ForeignForceRef ff -> {
                    sourceKind = SpaceEncounterSourceKind.FOREIGN_FORCE;
                    sourceId =
                            ff.factionId().value() + "#" + ff.foreignForceId().sequenceDecimal();
                }
                case SourceRef.BodyGarrison bg -> {
                    sourceKind = SpaceEncounterSourceKind.BODY_GARRISON;
                    sourceId = bg.body().taggedKey();
                }
            }
            groups.add(new SpaceEncounterGroupView(
                    group.side(),
                    sourceKind,
                    sourceId,
                    group.unitClass(),
                    group.count(),
                    group.damagePerShip(),
                    group.hitPointsPerShip(),
                    group.mirroredStart()));
        }
        int stepNo = simulator != null ? simulator.stepNo() : 0;
        int liveAtt = simulator != null
                ? simulator.liveAttackerCount()
                : encounter.roster().attackerShipCount();
        int liveDef = simulator != null
                ? simulator.liveDefenderCount()
                : encounter.roster().defenderShipCount();
        var ships = new ArrayList<SpaceCombatShipView>();
        if (simulator != null) {
            for (SpaceCombatShip ship : simulator.ships()) {
                ships.add(new SpaceCombatShipView(
                        ship.shipId(),
                        ship.side(),
                        ship.unitType(),
                        ship.x(),
                        ship.y(),
                        ship.alive(),
                        ship.explosionFrame()));
            }
        }
        return new PendingSpaceEncounterView(
                true,
                battleId,
                stepNo,
                encounter.battlePlanet().taggedKey(),
                encounter.battleBody().taggedKey(),
                encounter.playerAttack()
                        ? "humans"
                        : encounter.attackerFaction().value(),
                encounter.playerAttack()
                        ? LocalisedText.of(TextKey.FACTION_PLAYER_LABEL)
                        : encounter.attackerDisplayName(),
                encounter.playerAttack() ? 0 : encounter.attackerForceNumber(),
                encounter.groundMode(),
                encounter.raceMissionHigh(),
                encounter.fighterGrade(),
                encounter.roster().attackerShipCount(),
                encounter.roster().defenderShipCount(),
                liveAtt,
                liveDef,
                groups,
                ships);
    }

    private static SpaceCombatResultView projectSpaceResult(
            PendingSpaceEncounter encounter, SpaceBattleResult result, boolean groundHandoff) {
        if (encounter == null || result == null) {
            return SpaceCombatResultView.inactive();
        }
        return new SpaceCombatResultView(
                true,
                result.battleId(),
                result.resultId(),
                result.playerWon(),
                result.retreated(),
                groundHandoff,
                encounter.battlePlanet().taggedKey(),
                encounter.battleBody().taggedKey(),
                encounter.playerAttack()
                        ? "humans"
                        : encounter.attackerFaction().value(),
                result.playerLosses(),
                result.hostileLosses());
    }

    private static PendingGroundAssignmentView projectGroundAssignment(
            PendingGroundEncounter encounter, long battleId, GroundAssignmentDraft draft) {
        if (encounter == null || draft == null) {
            return PendingGroundAssignmentView.inactive();
        }
        var attackerSlots = new ArrayList<GroundSlotView>(draft.attackerSlots().size());
        for (int i = 0; i < draft.attackerSlots().size(); i++) {
            AssignedSlot slot = draft.attackerSlots().get(i);
            attackerSlots.add(new GroundSlotView(i + 1, slot.type(), slot.count(), slot.displayStrength()));
        }
        List<AssignedSlot> defRaw = draft.roster().defenderSlots();
        var defenderSlots = new ArrayList<GroundSlotView>(defRaw.size());
        for (int i = 0; i < defRaw.size(); i++) {
            AssignedSlot slot = defRaw.get(i);
            defenderSlots.add(new GroundSlotView(i + 1, slot.type(), slot.count(), slot.displayStrength()));
        }
        return new PendingGroundAssignmentView(
                true,
                battleId,
                encounter.battlePlanet().taggedKey(),
                encounter.battleBody().taggedKey(),
                encounter.playerAttack()
                        ? "humans"
                        : encounter.attackerFaction().value(),
                encounter.playerAttack()
                        ? LocalisedText.of(TextKey.FACTION_PLAYER_LABEL)
                        : encounter.attackerDisplayName(),
                encounter.playerAttack(),
                attackerSlots,
                draft.attackerPool(),
                defenderSlots);
    }

    static PendingGroundEncounterView projectGroundEncounter(
            DefinitionCatalogue catalogue,
            PendingGroundEncounter encounter,
            long battleId,
            GroundCombatSimulator simulator) {
        if (encounter == null || simulator == null) {
            return PendingGroundEncounterView.inactive();
        }
        List<GroundCombatSimulator.UnitSnapshot> snapshots = simulator.unitSnapshots();
        var units = new ArrayList<GroundUnitView>(snapshots.size());
        for (GroundCombatSimulator.UnitSnapshot u : snapshots) {
            if (u.attackerSide()) {
                units.add(projectGroundUnitView(u));
            }
        }
        for (GroundCombatSimulator.UnitSnapshot u : snapshots) {
            if (!u.attackerSide()) {
                units.add(projectGroundUnitView(u));
            }
        }
        var bases = new ArrayList<GroundBaseView>(simulator.baseSnapshots().size());
        for (GroundCombatSimulator.BaseSnapshot b : simulator.baseSnapshots()) {
            bases.add(new GroundBaseView(
                    b.attackerSide() ? BattleSide.ATTACKER : BattleSide.DEFENDER,
                    b.slotIndex(),
                    b.x(),
                    b.y(),
                    b.twoByTwo()));
        }
        var projectiles = new ArrayList<GroundProjectileView>(
                simulator.projectileSnapshots().size());
        for (GroundCombatSimulator.ProjectileSnapshot p : simulator.projectileSnapshots()) {
            projectiles.add(new GroundProjectileView(
                    p.attackerSide() ? BattleSide.ATTACKER : BattleSide.DEFENDER,
                    p.x0(),
                    p.y0(),
                    p.x1(),
                    p.y1(),
                    p.step(),
                    p.totalSteps(),
                    p.sprite(),
                    p.damage()));
        }
        return new PendingGroundEncounterView(
                true,
                battleId,
                encounter.battlePlanet().taggedKey(),
                encounter.battleBody().taggedKey(),
                encounter.playerAttack()
                        ? "humans"
                        : encounter.attackerFaction().value(),
                encounter.playerAttack()
                        ? LocalisedText.of(TextKey.FACTION_PLAYER_LABEL)
                        : encounter.attackerDisplayName(),
                encounter.playerAttack(),
                simulator.isPaused(),
                resolveGroundSurfaceIndex(catalogue, encounter.battleBody()),
                simulator.selectedSlot(),
                simulator.selectedOwnSide(),
                units,
                bases,
                projectiles,
                simulator.attackerPool());
    }

    private static GroundUnitView projectGroundUnitView(GroundCombatSimulator.UnitSnapshot u) {
        return new GroundUnitView(
                u.attackerSide() ? BattleSide.ATTACKER : BattleSide.DEFENDER,
                u.slotIndex(),
                u.type(),
                u.count(),
                u.hitPoints(),
                u.x(),
                u.y(),
                u.direction(),
                u.step(),
                u.mode(),
                u.targetX(),
                u.targetY(),
                u.targetSlot(),
                u.moveDelay(),
                u.cooldown(),
                u.effect(),
                u.effectTimer(),
                u.effectDelay(),
                u.moving(),
                u.displayStrength());
    }

    private static int resolveGroundSurfaceIndex(DefinitionCatalogue catalogue, BodyRef battleBody) {
        Objects.requireNonNull(catalogue, "catalogue");
        if (catalogue.bodies().isEmpty()) {
            return 1;
        }
        int code = catalogue
                .surfaceProfile(catalogue.bodyByRef(battleBody).surfaceProfile())
                .surfaceCode();
        return (code == 1 || (code >= 3 && code <= 8)) ? code : 1;
    }

    private static GroundCombatResultView projectGroundResult(
            PendingGroundEncounter encounter, GroundBattleResult result) {
        if (encounter == null || result == null) {
            return GroundCombatResultView.inactive();
        }
        return new GroundCombatResultView(
                true,
                result.battleId(),
                result.resultId(),
                result.playerAttack(),
                result.playerWon(),
                result.retreated(),
                encounter.battlePlanet().taggedKey(),
                encounter.battleBody().taggedKey(),
                encounter.playerAttack()
                        ? "humans"
                        : encounter.attackerFaction().value(),
                result.attackerLosses(),
                result.defenderLosses());
    }
}
