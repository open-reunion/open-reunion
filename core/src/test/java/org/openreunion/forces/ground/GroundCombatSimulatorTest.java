package org.openreunion.forces.ground;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.EntityId;
import org.openreunion.entity.EntityKind;
import org.openreunion.entity.OrderedEntityRegistry.Entry;
import org.openreunion.forces.FleetCargo;
import org.openreunion.forces.FleetComposition;
import org.openreunion.forces.FleetDestination;
import org.openreunion.forces.FleetUnitSlot;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.ForeignForce;
import org.openreunion.forces.Forces.Garrison;
import org.openreunion.forces.Forces.LocalForce;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.forces.Forces.UnitWeapons;
import org.openreunion.forces.PendingForeignLaunch;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.forces.ground.GroundCombatSimulator.OrderOutcome;
import org.openreunion.forces.ground.GroundCombatSimulator.ProjectileSnapshot;
import org.openreunion.forces.ground.GroundCombatSimulator.UnitSnapshot;
import org.openreunion.forces.ground.GroundEncounterRoster.AssignedSlot;
import org.openreunion.model.CardinalDirection;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.GroundCombatEffect;
import org.openreunion.model.GroundUnitMode;
import org.openreunion.model.GroundUnitType;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.ProjectileHeading;
import org.openreunion.model.UnitClass;
import org.openreunion.politics.Politics;
import org.openreunion.random.ReunionLcg32;
import org.openreunion.random.SemanticRandom;

class GroundCombatSimulatorTest {
    private static final BodyRef HOME = BodyRef.parseTaggedKey("amnesty.p5");
    private static final BodyRef HOME_MOON = BodyRef.parseTaggedKey("amnesty.p5.m1");
    private static final BodyRef MIRACH_3 = BodyRef.parseTaggedKey("mirach.p3");
    private static final FactionId MORGRUL = new FactionId("morgrul");
    private static final FactionId KALL = new FactionId("kall");
    private static final FactionId NEUTRAL = new FactionId("eran");

    @Test
    @DisplayName("GroundUnitRules exposes canonical base footprints, weapon weights, and rejects out-of-range codes")
    void groundUnitTypeBaseFootprintAndValidation() {
        assertThat(GroundUnitRules.isTwoByTwoBase(true, true)).isFalse();
        assertThat(GroundUnitRules.isTwoByTwoBase(true, false)).isTrue();
        assertThat(GroundUnitRules.baseOriginX(true, true)).isZero();
        assertThat(GroundUnitRules.baseOriginX(true, false)).isEqualTo(14);
        assertThat(GroundUnitRules.baseOccupiesTile(true, true, 0, 4)).isTrue();
        assertThat(GroundUnitRules.baseOccupiesTile(true, true, 1, 4)).isFalse();
        assertThat(GroundUnitRules.baseOccupiesTile(true, false, 14, 4)).isTrue();
        assertThat(GroundUnitRules.baseOccupiesTile(true, false, 15, 5)).isTrue();
        assertThat(GroundUnitRules.baseOccupiesTile(true, false, 13, 4)).isFalse();

        assertThat(GroundUnitRules.isTwoByTwoBase(false, true)).isTrue();
        assertThat(GroundUnitRules.isTwoByTwoBase(false, false)).isFalse();
        assertThat(GroundUnitRules.baseOriginX(false, true)).isZero();
        assertThat(GroundUnitRules.baseOriginX(false, false)).isEqualTo(15);
        assertThat(GroundUnitRules.baseOccupiesTile(false, true, 1, 5)).isTrue();
        assertThat(GroundUnitRules.baseOccupiesTile(false, true, 2, 5)).isFalse();
        assertThat(GroundUnitRules.baseOccupiesTile(false, false, 15, 4)).isTrue();
        assertThat(GroundUnitRules.baseOccupiesTile(false, false, 14, 4)).isFalse();

        assertThatIllegalArgumentException().isThrownBy(() -> GroundUnitRules.weaponWeight(3));
        assertThatIllegalArgumentException().isThrownBy(() -> GroundUnitRules.effectFrames(GroundCombatEffect.NONE));
        assertThatNullPointerException().isThrownBy(() -> GroundUnitRules.effectFrames(null));
    }

    @Test
    @DisplayName("BattlefieldGeometry projectileHeading16 matches the 16-sector reference across all deltas")
    void projectileHeadingMatchesReferenceFormula() {
        ProjectileHeading[] all = ProjectileHeading.values();
        for (int dx = -20; dx <= 20; dx++) {
            for (int dy = -20; dy <= 20; dy++) {
                CardinalDirection dir = BattlefieldGeometry.directionTowards(0, 0, dx, dy);
                int base = switch (dir) {
                    case WEST -> 0;
                    case NORTH -> 4;
                    case EAST -> 8;
                    case SOUTH -> 12;
                };
                int ax = Math.abs(dx);
                int ay = Math.abs(dy);
                int heading = base;
                if (base == 0 && ax != 0) {
                    heading = 4 - (dy * 4 + ax * 5) / (ax * 2);
                } else if (base == 4 && ay != 0) {
                    heading = (dx * 4 + ay * 5) / (ay * 2) + 4;
                } else if (base == 8 && ax != 0) {
                    heading = (dy * 4 + ax * 5) / (ax * 2) + 8;
                } else if (base == 12 && ay != 0) {
                    heading = 16 - (dx * 4 + ay * 5) / (ay * 2);
                }
                int rotated = heading + 2;
                ProjectileHeading expected = all[rotated > 15 ? heading - 14 : rotated];
                assertThat(BattlefieldGeometry.projectileHeading16(0, 0, dx, dy))
                        .as("dx=%d, dy=%d", dx, dy)
                        .isEqualTo(expected);
            }
        }
    }

    @Test
    @DisplayName("CardinalDirection and UnitOrder enforce closed GroundUnitMode values and grid edge detection")
    void cardinalDirectionAndUnitOrderContracts() {
        assertThat(BattlefieldGeometry.isAtGridEdge(CardinalDirection.WEST, 0, 4))
                .isTrue();
        assertThat(BattlefieldGeometry.isAtGridEdge(CardinalDirection.WEST, 1, 4))
                .isFalse();
        assertThat(BattlefieldGeometry.isAtGridEdge(CardinalDirection.NORTH, 5, 0))
                .isTrue();
        assertThat(BattlefieldGeometry.isAtGridEdge(CardinalDirection.EAST, GroundCombatSimulator.GRID_WIDTH - 1, 4))
                .isTrue();
        assertThat(BattlefieldGeometry.isAtGridEdge(CardinalDirection.SOUTH, 5, GroundCombatSimulator.GRID_HEIGHT - 1))
                .isTrue();

        assertThat(UnitOrder.Hold.INSTANCE.mode()).isEqualTo(GroundUnitMode.HOLD);
        assertThat(new UnitOrder.MoveTo(4, 5).mode()).isEqualTo(GroundUnitMode.MOVE);
        assertThat(new UnitOrder.AttackSlot(7).mode()).isEqualTo(GroundUnitMode.ATTACK);
    }

    @Test
    @DisplayName(
            "Collector matches exact body, includes local force weapons, truncates foreign products to 16 bits, omits allied store defence, and excludes ineligible participants")
    void collectionExactBody16BitWrapAlliedStoreAsymmetryAndParticipantExclusions() {
        var politics = new Politics(
                List.of(new Politics.Holding(HOME, new Politics.Foreign(KALL), true)),
                List.of(
                        new Politics.Faction(
                                KALL,
                                Optional.empty(),
                                true,
                                FactionRelation.ALLIED,
                                10,
                                Set.of(),
                                0,
                                IntelligenceReportLevel.NONE),
                        new Politics.Faction(
                                MORGRUL,
                                Optional.empty(),
                                true,
                                FactionRelation.HOSTILE,
                                10,
                                Set.of(),
                                0,
                                IntelligenceReportLevel.NONE),
                        new Politics.Faction(
                                NEUTRAL,
                                Optional.empty(),
                                true,
                                FactionRelation.NEUTRAL,
                                10,
                                Set.of(),
                                0,
                                IntelligenceReportLevel.NONE)));

        PlayerFleet exactArmy = new PlayerFleet(
                "Main Army",
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                new FleetDestination.Body(HOME),
                0,
                0,
                0,
                FleetComposition.empty()
                        .withSlot(1, 0, new FleetUnitSlot(633, 10, 5, 4, 99))
                        .withSlot(1, 3, new FleetUnitSlot(2, 1, 2, 3, 7)),
                FleetCargo.empty());
        PlayerFleet wrongMoonArmy = new PlayerFleet(
                "Moon Army",
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                new FleetDestination.Body(HOME_MOON),
                0,
                0,
                0,
                FleetComposition.empty().withSlot(1, 0, new FleetUnitSlot(50, 0, 0, 0, 0)),
                FleetCargo.empty());
        PlayerFleet pirateExcluded = new PlayerFleet(
                "Pirate",
                FleetKind.PIRATE,
                FleetStatus.ORBITING,
                new FleetDestination.Body(HOME),
                0,
                0,
                0,
                FleetComposition.empty().withSlot(1, 0, new FleetUnitSlot(40, 0, 0, 0, 0)),
                FleetCargo.empty());
        PlayerFleet transitExcluded = new PlayerFleet(
                "Transit",
                FleetKind.ARMY,
                FleetStatus.IN_TRANSIT,
                new FleetDestination.Body(HOME),
                0,
                0,
                3,
                FleetComposition.empty().withSlot(1, 0, new FleetUnitSlot(70, 0, 0, 0, 0)),
                FleetCargo.empty());

        var forces = Forces.builder()
                .localForces(List.of(
                        new Entry<>(
                                EntityId.of(EntityKind.LOCAL_FORCE, 1L),
                                LocalForce.builder(HOME, groundCounts(5, 0, 0, 0), 0)
                                        .name("Local")
                                        .weapons(trooperWeapons(3, 2, 1, 50))
                                        .build()),
                        new Entry<>(
                                EntityId.of(EntityKind.LOCAL_FORCE, 2L),
                                LocalForce.builder(HOME_MOON, groundCounts(99, 0, 0, 0), 0)
                                        .name("Moon Local")
                                        .weapons(UnitWeapons.zero())
                                        .build())))
                .garrisons(List.of(new Garrison(HOME, groundCounts(0, 0, 10_000, 0))))
                .foreignForces(List.of(
                        new Entry<>(
                                EntityId.scoped(EntityKind.FOREIGN_FORCE, "morgrul", 1L),
                                new ForeignForce(
                                        Optional.of(HOME),
                                        ForeignForceMission.ASSAULT,
                                        ForeignForceActivity.STATIONED,
                                        ForeignForceMission.NONE,
                                        0,
                                        0,
                                        groundCounts(600, 0, 41, 3000))),
                        new Entry<>(
                                EntityId.scoped(EntityKind.FOREIGN_FORCE, "morgrul", 2L),
                                new ForeignForce(
                                        Optional.of(HOME),
                                        ForeignForceMission.ASSAULT,
                                        ForeignForceActivity.DORMANT,
                                        ForeignForceMission.NONE,
                                        0,
                                        0,
                                        groundCounts(50, 0, 0, 0))),
                        new Entry<>(
                                EntityId.scoped(EntityKind.FOREIGN_FORCE, "eran", 1L),
                                new ForeignForce(
                                        Optional.of(HOME),
                                        ForeignForceMission.ASSAULT,
                                        ForeignForceActivity.STATIONED,
                                        ForeignForceMission.NONE,
                                        0,
                                        0,
                                        groundCounts(80, 0, 0, 0)))))
                .playerFleets(List.of(
                        new Entry<>(EntityId.of(EntityKind.PLAYER_FLEET, 1L), exactArmy),
                        new Entry<>(EntityId.of(EntityKind.PLAYER_FLEET, 2L), wrongMoonArmy),
                        new Entry<>(EntityId.of(EntityKind.PLAYER_FLEET, 3L), pirateExcluded),
                        new Entry<>(EntityId.of(EntityKind.PLAYER_FLEET, 4L), transitExcluded)))
                .localAllocator(2L)
                .foreignAllocators(Map.of(MORGRUL, 2L, KALL, 0L, NEUTRAL, 1L))
                .playerFleetAllocator(4L)
                .fleetAccess(true)
                .groupKindPermissions(List.of(true, true, true, true))
                .pendingLaunch(new PendingForeignLaunch.None())
                .build();

        GroundEncounterRoster roster = GroundEncounterCollector.collect(politics, forces, HOME, true);

        // Local force contributes 5 Troopers, attack = 3*2 + 2*7 = 20, defence = 1*9 = 9; moon local excluded.
        assertThat(roster.attackerTotals()).containsExactly(638, 0, 10_000, 2);
        assertThat(roster.attackerAttack()).containsExactly(75, 0, 280_000, 16);
        assertThat(roster.attackerDefence()).containsExactly(45, 0, 0, 27);
        // Inactive foreign force and neutral faction force excluded; missile defence wraps 3000 * 45 = 135000 mod
        // 65536.
        assertThat(roster.defenderTotals()).containsExactly(600, 0, 41, 3000);
        assertThat(roster.defenderAttack()).containsExactly(1200, 0, 41 * 28, 0);
        assertThat(roster.defenderDefence()).containsExactly(0, 0, 41 * 9, (3000 * 45) & 0xFFFF);
        assertThat(roster.attackerDefaultSlots()).hasSize(20);
        assertThat(roster.attackerPool()).containsExactly(38, 0, 10_000, 2);
        assertThat(roster.defenderSlots()).hasSize(20);

        // Neutral or player-owned body garrisons are excluded by GroundParticipantScope.
        var playerOwnedPolitics =
                new Politics(List.of(new Politics.Holding(HOME, new Politics.Player(), true)), List.of());
        var neutralOwnedPolitics = new Politics(
                List.of(new Politics.Holding(HOME, new Politics.Foreign(NEUTRAL), true)),
                List.of(new Politics.Faction(
                        NEUTRAL,
                        Optional.empty(),
                        true,
                        FactionRelation.NEUTRAL,
                        10,
                        Set.of(),
                        0,
                        IntelligenceReportLevel.NONE)));
        assertThat(GroundParticipantScope.bodyGarrison(playerOwnedPolitics, forces, HOME))
                .isEmpty();
        assertThat(GroundParticipantScope.bodyGarrison(neutralOwnedPolitics, forces, HOME))
                .isEmpty();
        assertThat(GroundParticipantScope.playerMobileArmies(forces, HOME))
                .extracting(entry -> entry.id().sequence())
                .containsExactly(1L);
        assertThat(GroundParticipantScope.playerLocalForces(forces, HOME))
                .extracting(entry -> entry.id().sequence())
                .containsExactly(1L);
        assertThat(GroundParticipantScope.foreignForces(politics, forces, HOME))
                .extracting(participant -> participant.entry().id().sequence())
                .containsExactly(1L);

        var draft = new GroundAssignmentDraft(roster);
        assertThat(draft.assignSlot(GroundUnitType.MISSILE_LAUNCHER)).isFalse();
        assertThat(draft.removeSlot(20)).isTrue();
        assertThat(draft.attackerSlots()).hasSize(19);
        assertThat(draft.attackerPool()).containsExactly(68, 0, 10_000, 2);
        assertThat(draft.assignSlot(GroundUnitType.MISSILE_LAUNCHER)).isTrue();
        assertThat(draft.attackerSlots().getLast()).isEqualTo(new AssignedSlot(GroundUnitType.MISSILE_LAUNCHER, 2));
        assertThat(draft.adjustSlot(20, -1)).isTrue();
        assertThat(draft.adjustSlot(20, -1)).isTrue();
        assertThat(draft.adjustSlot(20, -1)).isFalse();
        assertThat(draft.attackerSlots().getLast().count()).isZero();
    }

    @Test
    @DisplayName(
            "GridPathfinder enforces LIFO expansion, W-E-N-S probe order, strict closest-approach fallback, and axis-major traceback")
    void gridPathfinderTieBreakingAndClosestApproach() {
        var grid = new TacticalGrid();
        assertThat(GridPathfinder.nextStep(grid, 1, 1, 1, 0)).isEqualTo(CardinalDirection.NORTH);
        assertThat(GridPathfinder.nextStep(grid, 0, 0, 1, 1)).isEqualTo(CardinalDirection.EAST);
        assertThat(GridPathfinder.nextStep(grid, 1, 1, 2, 3)).isEqualTo(CardinalDirection.SOUTH);
        assertThat(GridPathfinder.nextStep(grid, 3, 3, 3, 3)).isNull();

        grid.occupy(3, 2, false, 1);
        assertThat(GridPathfinder.nextStep(grid, 3, 3, 3, 2)).isNull();
        assertThat(GridPathfinder.nextStep(grid, 3, 3, 3, 1)).isIn(CardinalDirection.WEST, CardinalDirection.EAST);

        grid.clear();
        grid.occupy(9, 4, false, 1);
        grid.occupy(11, 4, false, 2);
        grid.occupy(10, 3, false, 3);
        grid.occupy(10, 5, false, 4);
        grid.occupy(10, 4, false, 5);
        assertThat(GridPathfinder.nextStep(grid, 7, 4, 10, 4)).isEqualTo(CardinalDirection.EAST);

        grid.clear();
        assertThat(GridPathfinder.nextStep(grid, 4, 4, 6, 6)).isEqualTo(CardinalDirection.EAST);
        assertThat(GridPathfinder.nextStep(grid, 4, 4, 6, 7)).isEqualTo(CardinalDirection.SOUTH);
    }

    @Test
    @DisplayName(
            "TacticalGrid places static base obstacles, protects them from clears/overwrites, and GroundCombatSimulator validates selection, Move, and Attack")
    void tacticalGridFootprintsAndSimulatorOrders() {
        var grid = new TacticalGrid();
        grid.placeBaseObstacles(true);
        assertThat(grid.cellCode(0, 4)).isEqualTo(GroundCombatSimulator.BASE_SLOT);
        assertThat(grid.isEmpty(1, 4)).isTrue();
        assertThat(grid.cellCode(14, 4)).isEqualTo(121);
        assertThat(grid.cellCode(15, 5)).isEqualTo(121);
        assertThat(grid.isFreeOrOwnedBy(0, 4, true, GroundCombatSimulator.BASE_SLOT))
                .isFalse();
        assertThat(grid.isFreeOrOwnedBy(14, 4, false, GroundCombatSimulator.BASE_SLOT))
                .isFalse();
        assertThatIllegalStateException().isThrownBy(() -> grid.occupy(0, 4, true, 1));
        assertThatIllegalStateException().isThrownBy(() -> grid.occupy(14, 4, false, 1));

        // Base obstacles survive clearCell and clearDeadCells alongside a dead combat unit.
        var emptyAttackers = new TacticalBattleSide(
                true, List.of(0, 0, 0, 0), List.of(0, 0, 0, 0), List.of(0, 0, 0, 0), List.of(0, 0, 0, 0), List.of());
        var deadDefenders = new TacticalBattleSide(
                false,
                List.of(1, 0, 0, 0),
                List.of(2, 0, 0, 0),
                List.of(0, 0, 0, 0),
                List.of(0, 0, 0, 0),
                List.of(new AssignedSlot(GroundUnitType.TROOPER, 0)));
        grid.occupy(5, 4, false, 1);
        grid.clearCell(0, 4);
        grid.clearCell(14, 4);
        grid.clearDeadCells(emptyAttackers, deadDefenders);
        assertThat(grid.isEmpty(5, 4)).isTrue();
        assertThat(grid.cellCode(0, 4)).isEqualTo(GroundCombatSimulator.BASE_SLOT);
        assertThat(grid.cellCode(14, 4)).isEqualTo(121);

        // Full defensive footprint (playerAttack = false): attacker 2x2 at (0..1, 4..5), defender 1x1 at (15, 4).
        grid.clear();
        grid.placeBaseObstacles(false);
        assertThat(grid.cellCode(0, 4)).isEqualTo(GroundCombatSimulator.BASE_SLOT);
        assertThat(grid.cellCode(0, 5)).isEqualTo(GroundCombatSimulator.BASE_SLOT);
        assertThat(grid.cellCode(1, 4)).isEqualTo(GroundCombatSimulator.BASE_SLOT);
        assertThat(grid.cellCode(1, 5)).isEqualTo(GroundCombatSimulator.BASE_SLOT);
        assertThat(grid.cellCode(15, 4)).isEqualTo(121);
        assertThat(grid.isEmpty(14, 4)).isTrue();
        assertThatIllegalArgumentException().isThrownBy(() -> grid.cellCode(16, 4));

        var sim = enterWithFixedInitiative(
                MIRACH_3,
                true,
                0,
                List.of(new AssignedSlot(GroundUnitType.TROOPER, 5)),
                List.of(new AssignedSlot(GroundUnitType.TROOPER, 5)));
        assertThat(sim.issueMoveOrder(1, 16, 4)).isEqualTo(OrderOutcome.OUT_OF_BOUNDS);
        assertThat(sim.issueMoveOrder(1, 14, 4)).isEqualTo(OrderOutcome.CELL_OCCUPIED);
        assertThat(sim.issueMoveOrder(1, 5, 5)).isEqualTo(OrderOutcome.APPLIED);

        assertThat(sim.issueAttackOrder(0, 1)).isEqualTo(OrderOutcome.INVALID_SLOT);
        assertThat(sim.issueAttackOrder(1, 99)).isEqualTo(OrderOutcome.INVALID_TARGET);
        assertThat(sim.issueAttackOrder(1, GroundCombatSimulator.BASE_SLOT)).isEqualTo(OrderOutcome.INVALID_TARGET);
        assertThat(sim.issueAttackOrder(1, 1)).isEqualTo(OrderOutcome.APPLIED);

        assertThat(sim.unitSnapshots()).hasSize(2);
        UnitSnapshot attackerSnap = sim.unitSnapshots().getFirst();
        assertThat(attackerSnap.type()).isEqualTo(GroundUnitType.TROOPER);
        assertThat(attackerSnap.mode()).isEqualTo(GroundUnitMode.ATTACK);
        assertThat(attackerSnap.targetX()).isZero();
        assertThat(attackerSnap.targetY()).isEqualTo(5);
        assertThat(attackerSnap.targetSlot()).isEqualTo(1);

        assertThat(sim.selectUnit(true, 1)).isTrue();
        assertThat(sim.selectedSlot()).isEqualTo(1);
        assertThat(sim.selectedOwnSide()).isTrue();
        assertThat(sim.selectUnit(true, GroundCombatSimulator.BASE_SLOT)).isTrue();
        assertThat(sim.selectedSlot()).isEqualTo(GroundCombatSimulator.BASE_SLOT);
        assertThat(sim.selectedOwnSide()).isTrue();
        assertThat(sim.selectUnit(false, GroundCombatSimulator.BASE_SLOT)).isTrue();
        assertThat(sim.selectedSlot()).isEqualTo(GroundCombatSimulator.BASE_SLOT);
        assertThat(sim.selectedOwnSide()).isFalse();
        assertThat(sim.selectUnit(false, 99)).isFalse();
        assertThat(sim.selectUnit(true, 0)).isTrue();
        assertThat(sim.selectedSlot()).isZero();
    }

    @Test
    @DisplayName(
            "BattlefieldGeometry enforces artillery band boundaries, all four weapon ranges, cardinal directions, and exact 16-way heading wrap")
    void battlefieldGeometryDistancesBandsRangesAndHeadings() {
        var left = new TacticalUnit(GroundUnitType.MISSILE_LAUNCHER, 5, CardinalDirection.EAST);
        var right = new TacticalUnit(GroundUnitType.BATTLE_TANK, 10, CardinalDirection.WEST);
        left.setPosition(2, 4);
        right.setPosition(5, 4);

        assertThat(BattlefieldGeometry.boardX(left)).isEqualTo(32);
        assertThat(BattlefieldGeometry.boardY(left)).isEqualTo(64);
        assertThat(BattlefieldGeometry.chebyshevTileDistance(left, right)).isEqualTo(3);
        assertThat(BattlefieldGeometry.manhattanTileDistance(left, right)).isEqualTo(3);
        assertThat(BattlefieldGeometry.squaredTileDistance(left, right)).isEqualTo(9);
        assertThat(BattlefieldGeometry.isAdjacent(left, right)).isFalse();
        assertThat(BattlefieldGeometry.isInArtilleryBand(left, right)).isTrue();
        assertThat(BattlefieldGeometry.projectileTotalSteps(left, right)).isEqualTo(24);

        // Artillery squared-distance band boundaries: 3 (false), 4 (true), 16 (true), 17 (false).
        left.setPosition(0, 0);
        right.setPosition(0, 0);
        left.setDirection(CardinalDirection.EAST);
        left.setStep(0);
        right.setDirection(CardinalDirection.EAST);
        right.setStep(27);
        assertThat(BattlefieldGeometry.squaredTileDistance(left, right)).isEqualTo(3);
        assertThat(BattlefieldGeometry.isInArtilleryBand(left, right)).isFalse();
        right.setStep(28);
        assertThat(BattlefieldGeometry.squaredTileDistance(left, right)).isEqualTo(4);
        assertThat(BattlefieldGeometry.isInArtilleryBand(left, right)).isTrue();
        right.setStep(64);
        assertThat(BattlefieldGeometry.squaredTileDistance(left, right)).isEqualTo(16);
        assertThat(BattlefieldGeometry.isInArtilleryBand(left, right)).isTrue();
        right.setStep(65);
        assertThat(BattlefieldGeometry.squaredTileDistance(left, right)).isEqualTo(17);
        assertThat(BattlefieldGeometry.isInArtilleryBand(left, right)).isFalse();

        // Weapon range checks for all 4 unit types.
        left.setPosition(2, 4);
        left.setStep(0);
        right.setStep(0);
        right.setPosition(3, 4);
        assertThat(BattlefieldGeometry.inWeaponRange(GroundUnitType.TROOPER, left, right))
                .isTrue();
        assertThat(BattlefieldGeometry.inWeaponRange(GroundUnitType.MISSILE_LAUNCHER, left, right))
                .isTrue();
        right.setPosition(4, 4);
        assertThat(BattlefieldGeometry.inWeaponRange(GroundUnitType.TROOPER, left, right))
                .isFalse();
        assertThat(BattlefieldGeometry.inWeaponRange(GroundUnitType.BATTLE_TANK, left, right))
                .isTrue();
        assertThat(BattlefieldGeometry.inWeaponRange(GroundUnitType.AIRCRAFT, left, right))
                .isTrue();
        assertThat(BattlefieldGeometry.inWeaponRange(GroundUnitType.MISSILE_LAUNCHER, left, right))
                .isTrue();
        right.setPosition(4, 5);
        assertThat(BattlefieldGeometry.inWeaponRange(GroundUnitType.BATTLE_TANK, left, right))
                .isFalse();
        assertThat(BattlefieldGeometry.inWeaponRange(GroundUnitType.AIRCRAFT, left, right))
                .isTrue();
        right.setPosition(7, 4);
        assertThat(BattlefieldGeometry.inWeaponRange(GroundUnitType.MISSILE_LAUNCHER, left, right))
                .isFalse();

        // Exact directions and 16-way headings including SOUTH wrap (rotated = 16 -> 0).
        assertThat(BattlefieldGeometry.directionTowards(2, 4, 5, 4)).isEqualTo(CardinalDirection.EAST);
        assertThat(BattlefieldGeometry.directionTowards(5, 4, 2, 4)).isEqualTo(CardinalDirection.WEST);
        assertThat(BattlefieldGeometry.directionTowards(5, 4, 5, 1)).isEqualTo(CardinalDirection.NORTH);
        assertThat(BattlefieldGeometry.directionTowards(5, 1, 5, 4)).isEqualTo(CardinalDirection.SOUTH);
        assertThat(BattlefieldGeometry.projectileHeading16(2, 4, 5, 4)).isEqualTo(ProjectileHeading.EAST);
        assertThat(BattlefieldGeometry.projectileHeading16(5, 4, 5, 1)).isEqualTo(ProjectileHeading.NORTH);
        assertThat(BattlefieldGeometry.projectileHeading16(5, 1, 5, 4)).isEqualTo(ProjectileHeading.SOUTH);
        assertThat(BattlefieldGeometry.projectileHeading16(5, 4, 2, 4)).isEqualTo(ProjectileHeading.WEST);
    }

    @Test
    @DisplayName(
            "GroundProjectileEngine emits board-space coordinates, hits occupied destination, misses vacated tile, and compacts removed shots safely")
    void projectileEngineImpactMissAndCompaction() {
        var grid = new TacticalGrid();
        var attackers = new TacticalBattleSide(
                true,
                List.of(0, 0, 0, 5),
                List.of(0, 0, 0, 0),
                List.of(0, 0, 0, 225),
                List.of(0, 0, 0, 0),
                List.of(new AssignedSlot(GroundUnitType.MISSILE_LAUNCHER, 5)));
        var defenders = new TacticalBattleSide(
                false,
                List.of(0, 30, 0, 0),
                List.of(0, 390, 0, 0),
                List.of(0, 0, 0, 0),
                List.of(0, 0, 0, 0),
                List.of(new AssignedSlot(GroundUnitType.BATTLE_TANK, 30)));
        attackers.deployFormation();
        defenders.deployFormation();

        TacticalUnit shooter = attackers.combatUnit(1);
        TacticalUnit target = defenders.combatUnit(1);
        shooter.setPosition(2, 1);
        target.setPosition(5, 1);
        grid.occupy(2, 1, true, 1);
        grid.occupy(5, 1, false, 1);

        var engine = new GroundProjectileEngine();
        engine.launch(true, shooter, target, 45);
        engine.launch(true, shooter, target, 45);
        ProjectileSnapshot initial = engine.snapshots().getFirst();
        assertThat(initial.x0()).isEqualTo(32);
        assertThat(initial.y0()).isEqualTo(16);
        assertThat(initial.x1()).isEqualTo(80);
        assertThat(initial.y1()).isEqualTo(16);
        assertThat(initial.totalSteps()).isEqualTo(24);
        assertThat(initial.damage()).isEqualTo(45);

        for (int i = 0; i < 24; i++) {
            engine.advanceAll(grid, attackers, defenders);
        }
        assertThat(engine.hasActiveProjectiles()).isFalse();
        assertThat(target.count()).isEqualTo(20);

        engine.launch(true, shooter, target, 45);
        grid.clearCell(5, 1);
        grid.occupy(6, 1, false, 1);
        target.setPosition(6, 1);
        for (int i = 0; i < 24; i++) {
            engine.advanceAll(grid, attackers, defenders);
        }
        assertThat(target.count()).isEqualTo(20);

        // Projectile targeting a static BaseObstacle cell is safely ignored and leaves the obstacle intact.
        grid.placeBaseObstacles(false);
        var baseTarget = new TacticalUnit(GroundUnitType.TROOPER, 1, CardinalDirection.WEST);
        baseTarget.setPosition(15, 4);
        shooter.setPosition(12, 4);
        engine.launch(true, shooter, baseTarget, 45);
        for (int i = 0; i < 24; i++) {
            engine.advanceAll(grid, attackers, defenders);
        }
        assertThat(engine.hasActiveProjectiles()).isFalse();
        assertThat(target.count()).isEqualTo(20);
        assertThat(grid.cellCode(15, 4)).isEqualTo(121);
    }

    @Test
    @DisplayName("GroundCombatRound discriminates step - 1 arrival range check from step at sub-tile boundary 19 vs 18")
    void combatRoundArrivalRangeCheckDiscriminatesStepMinusOne() {
        // Out-of-range under step - 1 (dx = 65 - 46 = 19 -> chebyshev 2) even though step = 16 gives dx = 18 (1).
        assertThat(runArrivalStepCheck(14)).isTrue();
        // Control: one sub-tile closer (dx = 65 - 47 = 18 -> chebyshev 1) stops movement.
        assertThat(runArrivalStepCheck(15)).isFalse();
    }

    @Test
    @DisplayName(
            "Simulator holds surviving defenders stationary across 22-round death-effect drain and respects initiative order")
    void simulatorDeathEffectDrainTargetlessSettlingAndInitiativeOrder() {
        // Use a single Trooper (attacker) vs 30 Aircraft (defender) — defender kills Trooper on first hit.
        var simDefFirst = enterWithFixedInitiative(
                MIRACH_3,
                true,
                1,
                List.of(new AssignedSlot(GroundUnitType.TROOPER, 1)),
                List.of(new AssignedSlot(GroundUnitType.AIRCRAFT, 30)));

        // Step until the defender reaches adjacency and kills the attacker Trooper.
        for (int r = 0; r < 1500 && simDefFirst.unitSnapshots().getFirst().count() > 0; r++) {
            simDefFirst.step(new FixedWordRandom(1));
        }
        assertThat(simDefFirst.unitSnapshots().getFirst().count()).isZero();
        assertThat(simDefFirst.isBattleOver()).isFalse();

        // Track when the defender settles after finishing any in-progress substep; once stopped it holds (x, y).
        Integer settledX = null;
        Integer settledY = null;
        int drainRounds = 0;
        while (!simDefFirst.isBattleOver() && drainRounds < 40) {
            simDefFirst.step(new FixedWordRandom(0));
            UnitSnapshot cur = simDefFirst.unitSnapshots().stream()
                    .filter(u -> !u.attackerSide() && u.slotIndex() == 1)
                    .findFirst()
                    .orElseThrow();
            assertThat(cur.mode()).isEqualTo(GroundUnitMode.HOLD);
            assertThat(cur.targetSlot()).isZero();
            if (!cur.moving()) {
                if (settledX == null) {
                    settledX = cur.x();
                    settledY = cur.y();
                } else {
                    assertThat(cur.x()).isEqualTo(settledX);
                    assertThat(cur.y()).isEqualTo(settledY);
                }
            }
            drainRounds++;
        }
        assertThat(simDefFirst.isBattleOver()).isTrue();
        assertThat(simDefFirst.playerWon()).isFalse();
        assertThat(settledX).isNotNull();
        assertThat(drainRounds).isGreaterThan(0);

        // Finished simulator rejects new Move/Attack orders cleanly.
        assertThat(simDefFirst.issueMoveOrder(1, 5, 5)).isEqualTo(OrderOutcome.BATTLE_ALREADY_OVER);
        assertThat(simDefFirst.issueAttackOrder(1, 1)).isEqualTo(OrderOutcome.BATTLE_ALREADY_OVER);

        // Verify initiative difference with symmetric-range Troopers (1 attacker vs 30 defenders):
        // With initiative 0, attacker hits first and chips defender to 29 before dying;
        // with initiative 1, defender kills attacker before it can fire, staying at 30.
        var trAttFirst = enterWithFixedInitiative(
                MIRACH_3,
                true,
                0,
                List.of(new AssignedSlot(GroundUnitType.TROOPER, 1)),
                List.of(new AssignedSlot(GroundUnitType.TROOPER, 30)));
        var trDefFirst = enterWithFixedInitiative(
                MIRACH_3,
                true,
                1,
                List.of(new AssignedSlot(GroundUnitType.TROOPER, 1)),
                List.of(new AssignedSlot(GroundUnitType.TROOPER, 30)));
        for (int r = 0; r < 1500; r++) {
            trAttFirst.step(new FixedWordRandom(0));
            UnitSnapshot defSnap = trAttFirst.unitSnapshots().stream()
                    .filter(u -> !u.attackerSide() && u.slotIndex() == 1)
                    .findFirst()
                    .orElseThrow();
            if (defSnap.count() < 30 || trAttFirst.unitSnapshots().getFirst().count() == 0) {
                assertThat(defSnap.count()).isEqualTo(29);
                break;
            }
        }
        for (int r = 0; r < 1500; r++) {
            trDefFirst.step(new FixedWordRandom(1));
            UnitSnapshot defSnap = trDefFirst.unitSnapshots().stream()
                    .filter(u -> !u.attackerSide() && u.slotIndex() == 1)
                    .findFirst()
                    .orElseThrow();
            if (defSnap.count() < 30 || trDefFirst.unitSnapshots().getFirst().count() == 0) {
                assertThat(defSnap.count()).isEqualTo(30);
                break;
            }
        }
    }

    @Test
    @DisplayName(
            "Both-empty battle terminates immediately as win with 1 initiative draw, paused ticks consume zero RNG, and outcome() is pure")
    void bothEmptyImmediateWinPausedZeroDrawAndOutcomePurity() {
        var rng = new ReunionLcg32(12345L);
        var emptyForces = Forces.builder()
                .localForces(List.of())
                .garrisons(List.of())
                .foreignForces(List.of())
                .playerFleets(List.of())
                .localAllocator(0L)
                .foreignAllocators(Map.of())
                .playerFleetAllocator(0L)
                .fleetAccess(true)
                .groupKindPermissions(List.of(true, true, true, true))
                .pendingLaunch(new PendingForeignLaunch.None())
                .build();
        var draft = new GroundAssignmentDraft(
                GroundEncounterCollector.collect(new Politics(List.of(), List.of()), emptyForces, HOME, false));
        GroundCombatSimulator emptySim = GroundCombatSimulator.enter(draft, rng);
        assertThat(emptySim.isBattleOver()).isTrue();
        assertThat(emptySim.playerWon()).isTrue();
        assertThat(rng.drawCount()).isEqualTo(1L);

        GroundCombatOutcome retreatOutcome = emptySim.outcome(true);
        GroundCombatOutcome winOutcome = emptySim.outcome(false);
        assertThat(retreatOutcome.playerWon()).isFalse();
        assertThat(retreatOutcome.retreated()).isTrue();
        assertThat(winOutcome.playerWon()).isTrue();
        assertThat(winOutcome.retreated()).isFalse();
        // Repeated outcome(true) calls never mutate simulator state.
        assertThat(emptySim.isBattleOver()).isTrue();
        assertThat(emptySim.playerWon()).isTrue();

        assertThat(emptySim.unitSnapshots()).isEmpty();
        assertThat(emptySim.selectUnit(true, GroundCombatSimulator.BASE_SLOT)).isTrue();
        assertThat(emptySim.selectedSlot()).isEqualTo(GroundCombatSimulator.BASE_SLOT);
        assertThat(emptySim.selectUnit(false, GroundCombatSimulator.BASE_SLOT)).isTrue();
        assertThat(emptySim.selectedOwnSide()).isFalse();
        assertThat(emptySim.gridCell(0, 4)).isEqualTo(GroundCombatSimulator.BASE_SLOT);
        assertThat(emptySim.gridCell(1, 5)).isEqualTo(GroundCombatSimulator.BASE_SLOT);
        assertThat(emptySim.gridCell(15, 4)).isEqualTo(121);

        var nonEmptySim = enterWithFixedInitiative(
                MIRACH_3,
                true,
                0,
                List.of(new AssignedSlot(GroundUnitType.TROOPER, 10)),
                List.of(new AssignedSlot(GroundUnitType.TROOPER, 10)));
        nonEmptySim.setPaused(true);
        long drawsBefore = rng.drawCount();
        nonEmptySim.step(rng);
        assertThat(rng.drawCount()).isEqualTo(drawsBefore);
    }

    @Test
    @DisplayName(
            "GroundCombatOutcome and GroundBattleBooker preserve weapon word 3, scale garrison and unsigned foreign counts, handle total=0, and reject invalid IDs")
    void groundBattleBookerSettlementRules() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new GroundCombatOutcome(
                        MIRACH_3,
                        true,
                        true,
                        true,
                        List.of(0, 0, 0, 0),
                        List.of(0, 0, 0, 0),
                        List.of(0, 0, 0, 0),
                        List.of(0, 0, 0, 0)));

        var politics = new Politics(
                List.of(new Politics.Holding(MIRACH_3, new Politics.Foreign(MORGRUL), true)),
                List.of(new Politics.Faction(
                        MORGRUL,
                        Optional.empty(),
                        true,
                        FactionRelation.HOSTILE,
                        10,
                        Set.of(),
                        0,
                        IntelligenceReportLevel.NONE)));
        var smallFleet = new PlayerFleet(
                "Small",
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                new FleetDestination.Body(MIRACH_3),
                0,
                0,
                0,
                FleetComposition.empty().withSlot(1, 0, new FleetUnitSlot(30, 100, 100, 100, 101)),
                FleetCargo.empty());
        var forces = Forces.builder()
                .localForces(List.of(new Entry<>(
                        EntityId.of(EntityKind.LOCAL_FORCE, 1L),
                        LocalForce.builder(MIRACH_3, groundCounts(30, 0, 0, 0), 0)
                                .name("Local")
                                .weapons(trooperWeapons(60, 60, 60, 77))
                                .build())))
                .garrisons(List.of(new Garrison(MIRACH_3, groundCounts(0, 0, 30, 0))))
                .foreignForces(List.of(new Entry<>(
                        EntityId.scoped(EntityKind.FOREIGN_FORCE, "morgrul", 1L),
                        new ForeignForce(
                                Optional.of(MIRACH_3),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                groundCounts(0, 0, 60_000, 0)))))
                .playerFleets(List.of(new Entry<>(EntityId.of(EntityKind.PLAYER_FLEET, 1L), smallFleet)))
                .localAllocator(1L)
                .foreignAllocators(Map.of(MORGRUL, 1L))
                .playerFleetAllocator(1L)
                .fleetAccess(true)
                .groupKindPermissions(List.of(true, true, true, true))
                .pendingLaunch(new PendingForeignLaunch.None())
                .build();

        var outcome = new GroundCombatOutcome(
                MIRACH_3,
                true,
                false,
                true,
                List.of(60, 0, 0, 0),
                List.of(0, 0, 60_030, 0),
                List.of(30, 0, 0, 0),
                List.of(0, 0, 30_015, 0));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> GroundBattleBooker.book(politics, forces, outcome, 0L, 1L));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> GroundBattleBooker.book(politics, forces, outcome, 1L, 0L));

        GroundBattleResult result = GroundBattleBooker.book(politics, forces, outcome, 2L, 3L);
        assertThat(result.playerWon()).isFalse();
        assertThat(result.retreated()).isTrue();
        assertThat(result.attackerLosses()).containsExactly(30, 0, 0, 0);
        assertThat(result.defenderLosses()).containsExactly(0, 0, 30_015, 0);

        FleetUnitSlot fleetSlot = result.updatedForces()
                .playerFleets()
                .getFirst()
                .value()
                .composition()
                .slot(1, 0);
        assertThat(fleetSlot.count()).isEqualTo(15);
        assertThat(fleetSlot.attachment0()).isEqualTo(50);
        assertThat(fleetSlot.attachment1()).isEqualTo(50);
        assertThat(fleetSlot.attachment2()).isEqualTo(50);
        assertThat(fleetSlot.attachment3()).isEqualTo(101);

        LocalForce localAfter = result.updatedForces().localForces().getFirst().value();
        assertThat(localAfter.units().counts().get(UnitClass.TROOPER)).isEqualTo(15);
        assertThat(localAfter.weapons().countsFor(UnitClass.TROOPER)).containsExactly(30, 30, 30, 77);

        // Garrison scales cleanly alongside foreign force: 30 * 30_015 / 60_030 = 15.
        assertThat(result.updatedForces().garrisonAt(MIRACH_3))
                .get()
                .extracting(g -> g.units().counts().get(UnitClass.AIRCRAFT))
                .isEqualTo(15);

        // Foreign force unsigned count 60_000 (> Short.MAX_VALUE) scales without signed 16-bit corruption.
        ForeignForce foreignAfter =
                result.updatedForces().foreignForces().getFirst().value();
        assertThat(foreignAfter.units().counts().get(UnitClass.AIRCRAFT)).isEqualTo(30_000);

        // Non-retreat winning outcome preserves playerWon == true and retreated == false.
        var winOutcome = new GroundCombatOutcome(
                MIRACH_3,
                true,
                true,
                false,
                List.of(60, 0, 0, 0),
                List.of(0, 0, 60_030, 0),
                List.of(60, 0, 0, 0),
                List.of(0, 0, 0, 0));
        GroundBattleResult winResult = GroundBattleBooker.book(politics, forces, winOutcome, 4L, 5L);
        assertThat(winResult.playerWon()).isTrue();
        assertThat(winResult.retreated()).isFalse();
        assertThat(winResult.defenderLosses()).containsExactly(0, 0, 60_030, 0);

        // Original forces remained unchanged.
        assertThat(forces.playerFleets()
                        .getFirst()
                        .value()
                        .composition()
                        .slot(1, 0)
                        .count())
                .isEqualTo(30);
    }

    private static boolean runArrivalStepCheck(int foeEastStep) {
        var grid = new TacticalGrid();
        var movingSide = new TacticalBattleSide(
                true,
                List.of(10, 0, 0, 0),
                List.of(20, 0, 0, 0),
                List.of(0, 0, 0, 0),
                List.of(0, 0, 0, 0),
                List.of(new AssignedSlot(GroundUnitType.TROOPER, 10)));
        var staticEnemy = new TacticalBattleSide(
                false,
                List.of(10, 0, 0, 0),
                List.of(20, 0, 0, 0),
                List.of(0, 0, 0, 0),
                List.of(0, 0, 0, 0),
                List.of(new AssignedSlot(GroundUnitType.TROOPER, 10)));
        movingSide.deployFormation();
        staticEnemy.deployFormation();
        TacticalUnit mover = movingSide.combatUnit(1);
        TacticalUnit foe = staticEnemy.combatUnit(1);
        mover.setPosition(6, 4);
        mover.setDirection(CardinalDirection.WEST);
        mover.setMoving(true);
        mover.setStep(15);
        mover.setMoveDelay(0);
        mover.assignOrder(new UnitOrder.AttackSlot(1));
        foe.setPosition(2, 4);
        foe.setDirection(CardinalDirection.EAST);
        foe.setStep(foeEastStep);
        grid.occupy(6, 4, true, 1);
        grid.occupy(5, 4, true, 1);
        grid.occupy(2, 4, false, 1);

        GroundCombatRound.executeMovementPass(movingSide, staticEnemy, grid);
        assertThat(mover.x()).isEqualTo(5);
        assertThat(mover.step()).isZero();
        return mover.isMoving();
    }

    private static GroundCombatSimulator enterWithFixedInitiative(
            BodyRef battleBody,
            boolean playerAttack,
            int initiativeWord,
            List<AssignedSlot> attackers,
            List<AssignedSlot> defenders) {
        var aTot = GroundUnitRules.zeroedCounts();
        var aAtk = GroundUnitRules.zeroedCounts();
        var aDef = GroundUnitRules.zeroedCounts();
        for (AssignedSlot slot : attackers) {
            GroundUnitType type = slot.type();
            aTot.merge(type, slot.count(), Integer::sum);
            aAtk.merge(type, slot.count() * 2, Integer::sum);
            aDef.merge(type, slot.count() * GroundUnitRules.weaponWeight(2), Integer::sum);
        }
        var dTot = GroundUnitRules.zeroedCounts();
        var dAtk = GroundUnitRules.zeroedCounts();
        var dDef = GroundUnitRules.zeroedCounts();
        for (AssignedSlot slot : defenders) {
            GroundUnitType type = slot.type();
            dTot.merge(type, slot.count(), Integer::sum);
            dAtk.merge(type, slot.count() * GroundUnitRules.alienAttack(type), Integer::sum);
            dDef.merge(type, slot.count() * GroundUnitRules.alienDefence(type), Integer::sum);
        }
        var roster = new GroundEncounterRoster(
                battleBody,
                playerAttack,
                GroundUnitRules.countsToList(aTot),
                GroundUnitRules.countsToList(aAtk),
                GroundUnitRules.countsToList(aDef),
                GroundUnitRules.countsToList(dTot),
                GroundUnitRules.countsToList(dAtk),
                GroundUnitRules.countsToList(dDef),
                attackers,
                List.of(0, 0, 0, 0),
                defenders);
        return GroundCombatSimulator.enter(new GroundAssignmentDraft(roster), new FixedWordRandom(initiativeWord));
    }

    private static List<Integer> box(int[] values) {
        return List.of(values[0], values[1], values[2], values[3]);
    }

    private static UnitWeapons trooperWeapons(int w0, int w1, int w2, int w3) {
        var map = new EnumMap<UnitClass, List<Integer>>(UnitClass.class);
        for (UnitClass unitClass : UnitClass.values()) {
            map.put(unitClass, List.of(0, 0, 0, 0));
        }
        map.put(UnitClass.TROOPER, List.of(w0, w1, w2, w3));
        return new UnitWeapons(map);
    }

    private static UnitCounts groundCounts(int tr, int tn, int ac, int ml) {
        var map = new EnumMap<UnitClass, Integer>(UnitClass.class);
        for (UnitClass unitClass : UnitClass.values()) {
            map.put(unitClass, 0);
        }
        map.put(UnitClass.TROOPER, tr);
        map.put(UnitClass.BATTLE_TANK, tn);
        map.put(UnitClass.AIRCRAFT, ac);
        map.put(UnitClass.MISSILE_LAUNCHER, ml);
        return new UnitCounts(map);
    }

    private static final class FixedWordRandom implements SemanticRandom {
        private final int value;

        private FixedWordRandom(int value) {
            this.value = value;
        }

        @Override
        public int nextWord(int bound) {
            return value;
        }

        @Override
        public long nextUnsigned32() {
            return Integer.toUnsignedLong(value);
        }

        @Override
        public long stateUnsigned() {
            return 1L;
        }

        @Override
        public long drawCount() {
            return 0L;
        }
    }
}
