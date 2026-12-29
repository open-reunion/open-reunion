package org.openreunion.forces.space;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.ItemId;
import org.openreunion.definitions.DefinitionKey.RecipeId;
import org.openreunion.definitions.DefinitionKey.SurfaceProfileId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.facilities.FacilityCategory;
import org.openreunion.definitions.facilities.FacilityTypeDefinition;
import org.openreunion.definitions.facilities.Footprint;
import org.openreunion.definitions.forces.FactionDefinition;
import org.openreunion.definitions.manufacturing.BuildSite;
import org.openreunion.definitions.manufacturing.ManufacturingRecipe;
import org.openreunion.definitions.technology.InventionDefinition;
import org.openreunion.definitions.technology.ResearchRequirement;
import org.openreunion.definitions.universe.BodyDefinition;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.definitions.universe.MapBinding;
import org.openreunion.definitions.universe.SurfaceClassification;
import org.openreunion.definitions.universe.SurfaceProfileDefinition;
import org.openreunion.definitions.universe.SystemDefinition;
import org.openreunion.definitions.universe.TerrainPolicy;
import org.openreunion.entity.EntityId;
import org.openreunion.entity.EntityKind;
import org.openreunion.entity.OrderedEntityRegistry.Entry;
import org.openreunion.forces.FleetCargo;
import org.openreunion.forces.FleetComposition;
import org.openreunion.forces.FleetUnitSlot;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.ForeignForce;
import org.openreunion.forces.Forces.Garrison;
import org.openreunion.forces.Forces.LocalForce;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.forces.Forces.UnitWeapons;
import org.openreunion.forces.PendingForeignLaunch;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.forces.space.SpaceCombatOutcome.SurvivorKey;
import org.openreunion.forces.space.SpaceCombatShip.ManoeuvreState;
import org.openreunion.forces.space.SpaceEncounterRoster.CollectedShipGroup;
import org.openreunion.forces.space.SpaceEncounterRoster.SourceRef;
import org.openreunion.forces.space.SpaceShipClass.CraftType;
import org.openreunion.forces.space.TacticalFleetSide.TacticalShip;
import org.openreunion.model.BattleSide;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.SpaceUnitType;
import org.openreunion.model.UnitClass;
import org.openreunion.politics.Politics;
import org.openreunion.random.ReunionLcg32;
import org.openreunion.random.SemanticRandom;
import org.openreunion.testing.CoreTestCatalogues;

class SpaceCombatSimulatorTest {
    private static final BodyRef.Planet HOME = BodyRef.planet(new SystemId("amnesty"), 5);
    private static final BodyRef.Planet JADE = BodyRef.planet(new SystemId("amnesty"), 7);
    private static final BodyRef.Moon JADE_M1 = BodyRef.moon(new SystemId("amnesty"), 7, 1);
    private static final BodyRef.Planet PHOENIX_5 = BodyRef.planet(new SystemId("phoenix"), 5);
    private static final FactionId MORGRUL = new FactionId("morgrul");
    private static final FactionId KALL = new FactionId("kall");

    @Test
    @DisplayName(
            "SpaceCombatSimulator initialises ships with sequential IDs, enforces 1..4 stepNo cadence, uses armour and light-craft kill RNG, and waits for 4-frame explosions")
    void initialisesStepsArmourConditionalKillAndExplosionWait() {
        var fleetId = EntityId.of(EntityKind.PLAYER_FLEET, 1L);
        var enemyId = EntityId.scoped(EntityKind.FOREIGN_FORCE, "morgrul", 1L);
        var roster = new SpaceEncounterRoster(
                JADE,
                4,
                2,
                List.of(
                        new CollectedShipGroup(
                                BattleSide.ATTACKER,
                                new SourceRef.PlayerMobileFleet(fleetId),
                                UnitClass.HUNTER,
                                2,
                                900,
                                800,
                                false),
                        new CollectedShipGroup(
                                BattleSide.ATTACKER,
                                new SourceRef.PlayerMobileFleet(fleetId),
                                UnitClass.DESTROYER,
                                2,
                                600,
                                5000,
                                false),
                        new CollectedShipGroup(
                                BattleSide.DEFENDER,
                                new SourceRef.ForeignForceRef(enemyId, MORGRUL),
                                UnitClass.HUNTER,
                                2,
                                300,
                                800,
                                true)));

        var random = new ReunionLcg32(101L);
        SpaceCombatSimulator sim = SpaceCombatSimulator.create(roster, random);

        assertThat(sim.stepNo()).isZero();
        assertThat(sim.attackerStartCount()).isEqualTo(4);
        assertThat(sim.defenderStartCount()).isEqualTo(2);
        assertThat(sim.liveAttackerCount()).isEqualTo(4);
        assertThat(sim.liveDefenderCount()).isEqualTo(2);
        assertThat(sim.ships()).extracting(SpaceCombatShip::shipId).containsExactly(1, 2, 3, 4, 5, 6);
        assertThat(sim.ships()).allSatisfy(ship -> {
            assertThat(ship.manoeuvre().moveCooldown()).isEqualTo(1);
            assertThat(ship.manoeuvre().stepIndex()).isZero();
            assertThat(ship.x()).isBetween(0, 159);
            assertThat(ship.y()).isBetween(0, 150);
        });

        sim.step(random);
        assertThat(sim.stepNo()).isEqualTo(1);
        long drawsAfterStep1 = random.drawCount();
        List<SpaceCombatShip> shipsAfterStep1 = sim.ships();
        for (int hold = 2; hold <= 4; hold++) {
            sim.step(random);
            assertThat(sim.stepNo()).isEqualTo(hold);
            assertThat(random.drawCount()).isEqualTo(drawsAfterStep1);
            assertThat(sim.ships()).isEqualTo(shipsAfterStep1);
        }

        boolean sawExplodingShip = false;
        boolean sawZeroAfterKillWait = false;
        for (int t = 0; t < 2000 && !sim.isBattleOver(); t++) {
            sim.step(random);
            if (sim.isExploding()) {
                sawExplodingShip = true;
            }
            if ((sim.liveAttackerCount() == 0 || sim.liveDefenderCount() == 0) && sim.isExploding()) {
                sawZeroAfterKillWait = true;
                assertThat(sim.isBattleOver()).isFalse();
            }
        }
        assertThat(sawExplodingShip).isTrue();
        assertThat(sawZeroAfterKillWait).isTrue();
        assertThat(sim.isBattleOver()).isTrue();
    }

    @Test
    @DisplayName(
            "Armour divides light-vs-capital damage by 3 while light-vs-light instant-kill RNG operates only between light craft")
    void appliesArmourDivisionAndLightCraftInstantKillOnlyWhenEligible() {
        var fleetId = EntityId.of(EntityKind.PLAYER_FLEET, 1L);
        var enemyId = EntityId.scoped(EntityKind.FOREIGN_FORCE, "morgrul", 1L);
        var lightVsCapital = new SpaceEncounterRoster(
                JADE,
                1,
                1,
                List.of(
                        new CollectedShipGroup(
                                BattleSide.ATTACKER,
                                new SourceRef.PlayerMobileFleet(fleetId),
                                UnitClass.HUNTER,
                                1,
                                300,
                                800,
                                false),
                        new CollectedShipGroup(
                                BattleSide.DEFENDER,
                                new SourceRef.ForeignForceRef(enemyId, MORGRUL),
                                UnitClass.DESTROYER,
                                1,
                                0,
                                5000,
                                true)));

        SpaceCombatSimulator armourSim = SpaceCombatSimulator.create(lightVsCapital, new ReunionLcg32(17L));
        var armourRng = new ReunionLcg32(17L);
        boolean sawArmourHit = false;
        for (int i = 0; i < 400; i++) {
            armourSim.step(armourRng);
            int defHp = armourSim.ships().get(1).hitPoints();
            if (defHp < 5000) {
                assertThat(defHp).isEqualTo(4900);
                sawArmourHit = true;
                break;
            }
        }
        assertThat(sawArmourHit).isTrue();

        var lightVsLight = new SpaceEncounterRoster(
                JADE,
                1,
                1,
                List.of(
                        new CollectedShipGroup(
                                BattleSide.ATTACKER,
                                new SourceRef.PlayerMobileFleet(fleetId),
                                UnitClass.HUNTER,
                                1,
                                1,
                                800,
                                false),
                        new CollectedShipGroup(
                                BattleSide.DEFENDER,
                                new SourceRef.ForeignForceRef(enemyId, MORGRUL),
                                UnitClass.HUNTER,
                                1,
                                0,
                                800,
                                true)));
        SpaceCombatSimulator killSim = SpaceCombatSimulator.create(lightVsLight, new ReunionLcg32(55L));
        var killRng = new ReunionLcg32(55L);
        for (int t = 0; t < 20_000 && !killSim.isBattleOver(); t++) {
            killSim.step(killRng);
        }
        assertThat(killSim.isBattleOver()).isTrue();
        assertThat(killSim.liveDefenderCount()).isZero();
    }

    @Test
    @DisplayName(
            "SpaceBattleBooker enforces 1/5 survivor recovery, weapon scaling, and independent garrison attribution (10/10/10 with 3/3/3 -> 4/4/4; 18 garrison losses, 22 hostile total)")
    void booksSurvivorsWeaponScalingAndIndependentGarrisonAttribution() {
        BodyRef.Moon jadeM2 = BodyRef.moon(new SystemId("amnesty"), 7, 2);
        DefinitionCatalogue twoMoonCatalogue = twoMoonJadeCatalogue();

        var fleet = new PlayerFleet(
                "Strike 1",
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                JADE,
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(10, 20, 10, 0, 0)),
                FleetCargo.empty());
        var localWeapons = new EnumMap<UnitClass, List<Integer>>(UnitClass.class);
        for (UnitClass uc : UnitClass.values()) {
            localWeapons.put(uc, uc == UnitClass.HUNTER ? List.of(10, 0, 0, 0) : List.of(0, 0, 0, 0));
        }
        var localForce = LocalForce.builder(JADE, unitCounts(UnitClass.HUNTER, 5), 10)
                .name("Jade forces")
                .weapons(new UnitWeapons(localWeapons))
                .build();

        Forces initialForces = Forces.builder()
                .localForces(List.of(new Entry<>(EntityId.of(EntityKind.LOCAL_FORCE, 1L), localForce)))
                .garrisons(List.of(
                        new Garrison(JADE, unitCounts(UnitClass.HUNTER, 10)),
                        new Garrison(JADE_M1, unitCounts(UnitClass.HUNTER, 10)),
                        new Garrison(jadeM2, unitCounts(UnitClass.HUNTER, 10))))
                .foreignForces(List.of(
                        new Entry<>(
                                EntityId.scoped(EntityKind.FOREIGN_FORCE, "morgrul", 1L),
                                new ForeignForce(
                                        Optional.of(JADE),
                                        ForeignForceMission.ASSAULT,
                                        ForeignForceActivity.STATIONED,
                                        ForeignForceMission.NONE,
                                        0,
                                        0,
                                        unitCounts(UnitClass.HUNTER, 5))),
                        new Entry<>(
                                EntityId.scoped(EntityKind.FOREIGN_FORCE, "kall", 1L),
                                new ForeignForce(
                                        Optional.of(JADE),
                                        ForeignForceMission.ASSAULT,
                                        ForeignForceActivity.STATIONED,
                                        ForeignForceMission.NONE,
                                        0,
                                        0,
                                        unitCounts(UnitClass.HUNTER, 5)))))
                .playerFleets(List.of(new Entry<>(EntityId.of(EntityKind.PLAYER_FLEET, 1L), fleet)))
                .localAllocator(1L)
                .foreignAllocators(Map.of(MORGRUL, 1L, KALL, 1L))
                .playerFleetAllocator(1L)
                .fleetAccess(true)
                .groupKindPermissions(List.of(true, true, true, true))
                .pendingLaunch(new PendingForeignLaunch.None())
                .build();

        var politics = new Politics(
                List.of(
                        new Politics.Holding(HOME, new Politics.Player(), true),
                        new Politics.Holding(JADE, new Politics.Foreign(MORGRUL), true),
                        new Politics.Holding(JADE_M1, new Politics.Foreign(MORGRUL), false),
                        new Politics.Holding(jadeM2, new Politics.Foreign(MORGRUL), false)),
                List.of(
                        new Politics.Faction(
                                MORGRUL,
                                Optional.of(PHOENIX_5),
                                true,
                                FactionRelation.HOSTILE,
                                50,
                                Set.of(),
                                0,
                                IntelligenceReportLevel.NONE),
                        new Politics.Faction(
                                KALL,
                                Optional.of(HOME),
                                true,
                                FactionRelation.ALLIED,
                                50,
                                Set.of(),
                                0,
                                IntelligenceReportLevel.NONE)));

        var outcome = new SpaceCombatOutcome(
                JADE,
                true,
                false,
                survivorMap(
                        new SourceRef.PlayerMobileFleet(EntityId.of(EntityKind.PLAYER_FLEET, 1L)),
                        UnitClass.HUNTER,
                        5,
                        new SourceRef.BodyGarrison(JADE, MORGRUL),
                        UnitClass.HUNTER,
                        3,
                        new SourceRef.BodyGarrison(JADE_M1, MORGRUL),
                        UnitClass.HUNTER,
                        3,
                        new SourceRef.BodyGarrison(jadeM2, MORGRUL),
                        UnitClass.HUNTER,
                        3));
        SpaceBattleResult result = SpaceBattleBooker.book(twoMoonCatalogue, politics, initialForces, outcome, 1L, 1L);

        PlayerFleet updatedFleet =
                result.updatedForces().playerFleets().getFirst().value();
        assertThat(updatedFleet.composition().slot(0, 0)).isEqualTo(new FleetUnitSlot(6, 12, 6, 0, 0));

        LocalForce updatedLocal = result.updatedForces().localForceAt(JADE).orElseThrow();
        assertThat(updatedLocal.units().counts().get(UnitClass.HUNTER)).isEqualTo(1);
        assertThat(updatedLocal.weapons().countsFor(UnitClass.HUNTER)).containsExactly(2, 0, 0, 0);

        assertThat(result.updatedForces()
                        .foreignForce(MORGRUL, 1)
                        .orElseThrow()
                        .units()
                        .counts()
                        .get(UnitClass.HUNTER))
                .isEqualTo(1);
        assertThat(result.updatedForces()
                        .foreignForce(KALL, 1)
                        .orElseThrow()
                        .units()
                        .counts()
                        .get(UnitClass.HUNTER))
                .isEqualTo(1);

        assertThat(result.updatedForces()
                        .garrisonAt(JADE)
                        .orElseThrow()
                        .units()
                        .counts()
                        .get(UnitClass.HUNTER))
                .isEqualTo(4);
        assertThat(result.updatedForces()
                        .garrisonAt(JADE_M1)
                        .orElseThrow()
                        .units()
                        .counts()
                        .get(UnitClass.HUNTER))
                .isEqualTo(4);
        assertThat(result.updatedForces()
                        .garrisonAt(jadeM2)
                        .orElseThrow()
                        .units()
                        .counts()
                        .get(UnitClass.HUNTER))
                .isEqualTo(4);

        assertThat(result.playerWon()).isTrue();
        assertThat(result.playerLosses()).containsExactly(12, 0, 0, 0);
        assertThat(result.hostileLosses()).containsExactly(22, 0, 0, 0);
    }

    @Test
    @DisplayName(
            "Forces.applySpaceBattleEndReactions disbands home fleets or sends away fleets home on defeat and lands/returns active forces cleanly")
    void appliesWinAndLossEndReactionsToFleetsAndForeignForces() {
        var homeFleet = new PlayerFleet(
                "Home Guard",
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                HOME,
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(2, 0, 0, 0, 0)),
                FleetCargo.empty());
        var awayFleet = new PlayerFleet(
                "Away Strike",
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                JADE,
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(3, 0, 0, 0, 0)),
                FleetCargo.empty());
        var homeLocal = LocalForce.builder(HOME, UnitCounts.zero(), 10)
                .name("Earth forces")
                .weapons(UnitWeapons.zero())
                .build();

        Forces base = Forces.builder()
                .localForces(List.of(new Entry<>(EntityId.of(EntityKind.LOCAL_FORCE, 1L), homeLocal)))
                .garrisons(List.of())
                .foreignForces(List.of(
                        new Entry<>(
                                EntityId.scoped(EntityKind.FOREIGN_FORCE, "morgrul", 1L),
                                new ForeignForce(
                                        Optional.of(JADE),
                                        ForeignForceMission.ASSAULT,
                                        ForeignForceActivity.STATIONED,
                                        ForeignForceMission.NONE,
                                        0,
                                        0,
                                        unitCounts(UnitClass.HUNTER, 4))),
                        new Entry<>(
                                EntityId.scoped(EntityKind.FOREIGN_FORCE, "morgrul", 2L),
                                new ForeignForce(
                                        Optional.of(PHOENIX_5),
                                        ForeignForceMission.ASSAULT,
                                        ForeignForceActivity.STATIONED,
                                        ForeignForceMission.NONE,
                                        0,
                                        0,
                                        unitCounts(UnitClass.HUNTER, 4)))))
                .playerFleets(List.of(
                        new Entry<>(EntityId.of(EntityKind.PLAYER_FLEET, 1L), homeFleet),
                        new Entry<>(EntityId.of(EntityKind.PLAYER_FLEET, 2L), awayFleet)))
                .localAllocator(1L)
                .foreignAllocators(Map.of(MORGRUL, 2L))
                .playerFleetAllocator(2L)
                .fleetAccess(true)
                .groupKindPermissions(List.of(true, true, true, true))
                .pendingLaunch(new PendingForeignLaunch.None())
                .build();

        var politics = new Politics(
                List.of(
                        new Politics.Holding(HOME, new Politics.Player(), true),
                        new Politics.Holding(PHOENIX_5, new Politics.Foreign(MORGRUL), true)),
                List.of(new Politics.Faction(
                        MORGRUL,
                        Optional.of(PHOENIX_5),
                        true,
                        FactionRelation.HOSTILE,
                        50,
                        Set.of(),
                        0,
                        IntelligenceReportLevel.NONE)));

        Forces afterWinAtJade = base.applySpaceBattleEndReactions(JADE, true, politics, new ReunionLcg32(11L));
        ForeignForce retreatedMorgrul = afterWinAtJade.foreignForce(MORGRUL, 1).orElseThrow();
        assertThat(retreatedMorgrul.activity()).isEqualTo(ForeignForceActivity.IN_TRANSIT);
        assertThat(retreatedMorgrul.location()).contains(PHOENIX_5);

        Forces afterWinAtPhoenix5 = base.applySpaceBattleEndReactions(PHOENIX_5, true, politics, new ReunionLcg32(12L));
        assertThat(afterWinAtPhoenix5.foreignForce(MORGRUL, 2).orElseThrow().activity())
                .isEqualTo(ForeignForceActivity.DORMANT);
        assertThat(afterWinAtPhoenix5
                        .garrisonAt(PHOENIX_5)
                        .orElseThrow()
                        .units()
                        .counts()
                        .get(UnitClass.HUNTER))
                .isEqualTo(4);

        Forces afterLossAtHome = base.applySpaceBattleEndReactions(HOME, false, politics, new ReunionLcg32(13L));
        assertThat(afterLossAtHome.playerFleets()).hasSize(1);
        assertThat(afterLossAtHome
                        .localForceAt(HOME)
                        .orElseThrow()
                        .units()
                        .counts()
                        .get(UnitClass.HUNTER))
                .isEqualTo(2);

        Forces afterLossAtJade = base.applySpaceBattleEndReactions(JADE, false, politics, new ReunionLcg32(14L));
        PlayerFleet sentHome = afterLossAtJade
                .playerFleet(EntityId.of(EntityKind.PLAYER_FLEET, 2L))
                .orElseThrow()
                .value();
        assertThat(sentHome.status()).isEqualTo(FleetStatus.IN_TRANSIT);
        assertThat(sentHome.targetBody()).contains(HOME);
    }

    @Test
    @DisplayName(
            "Ships start at stepIndex 0 and first movement reads preceding step code 0 without route replacement draws")
    void startsAtStepIndexZeroAndFirstMovementUsesPrecedingDirectionWithoutRouteDraws() {
        var fleetId = EntityId.of(EntityKind.PLAYER_FLEET, 1L);
        var enemyId = EntityId.scoped(EntityKind.FOREIGN_FORCE, "morgrul", 1L);
        var roster = new SpaceEncounterRoster(
                JADE,
                1,
                1,
                List.of(
                        new CollectedShipGroup(
                                BattleSide.ATTACKER,
                                new SourceRef.PlayerMobileFleet(fleetId),
                                UnitClass.DESTROYER,
                                1,
                                0,
                                5000,
                                false),
                        new CollectedShipGroup(
                                BattleSide.DEFENDER,
                                new SourceRef.ForeignForceRef(enemyId, MORGRUL),
                                UnitClass.DESTROYER,
                                1,
                                0,
                                5000,
                                true)));

        var rng = new ScriptedRandom(0, 0, 0, 0, 0, 0, 0, 1, 0, 50, 0, 50, 0, 0, 50, 0, 0, 50);
        SpaceCombatSimulator sim = SpaceCombatSimulator.create(roster, rng);

        assertThat(sim.ships()).hasSize(2);
        SpaceCombatShip att0 = sim.ships().get(0);
        SpaceCombatShip def0 = sim.ships().get(1);
        assertThat(att0.manoeuvre().stepIndex()).isZero();
        assertThat(att0.manoeuvre().moveCooldown()).isEqualTo(1);
        assertThat(att0.manoeuvre().flightProfile()).isEqualTo(1);
        assertThat(att0.manoeuvre().routeLength()).isEqualTo(2);
        assertThat(att0.x()).isEqualTo(30);
        assertThat(att0.y()).isEqualTo(40);
        assertThat(def0.manoeuvre().stepIndex()).isZero();
        assertThat(def0.manoeuvre().flightProfile()).isEqualTo(2);
        assertThat(def0.x()).isEqualTo(130);
        assertThat(def0.y()).isEqualTo(40);

        long drawsAfterInit = rng.drawCount();
        sim.step(rng);
        assertThat(rng.drawCount() - drawsAfterInit).isEqualTo(4);
        assertThat(sim.ships().get(0).manoeuvre().stepIndex()).isZero();
        assertThat(sim.ships().get(0).manoeuvre().moveCooldown()).isZero();
        assertThat(sim.ships().get(0).y()).isEqualTo(40);

        for (int hold = 0; hold < 3; hold++) {
            sim.step(rng);
        }

        long drawsBeforeMove = rng.drawCount();
        sim.step(rng);
        assertThat(rng.drawCount() - drawsBeforeMove).isEqualTo(6);
        SpaceCombatShip attMoved = sim.ships().get(0);
        SpaceCombatShip defMoved = sim.ships().get(1);
        assertThat(attMoved.manoeuvre().stepIndex()).isEqualTo(1);
        assertThat(attMoved.x()).isEqualTo(30);
        assertThat(attMoved.y()).isEqualTo(39);
        assertThat(defMoved.manoeuvre().stepIndex()).isEqualTo(1);
        assertThat(defMoved.x()).isEqualTo(130);
        assertThat(defMoved.y()).isEqualTo(40);
    }

    @Test
    @DisplayName("Damage subtraction wraps target hit points as signed 16-bit before testing survival or kill")
    void wrapsHitPointsAsSigned16BitBeforeKillCheck() {
        var fleetId = EntityId.of(EntityKind.PLAYER_FLEET, 1L);
        var enemyId = EntityId.scoped(EntityKind.FOREIGN_FORCE, "morgrul", 1L);
        var wrapSurviveRoster = new SpaceEncounterRoster(
                JADE,
                1,
                1,
                List.of(
                        new CollectedShipGroup(
                                BattleSide.ATTACKER,
                                new SourceRef.PlayerMobileFleet(fleetId),
                                UnitClass.CRUISER,
                                1,
                                65500,
                                12000,
                                false),
                        new CollectedShipGroup(
                                BattleSide.DEFENDER,
                                new SourceRef.ForeignForceRef(enemyId, MORGRUL),
                                UnitClass.CRUISER,
                                1,
                                0,
                                100,
                                true)));
        var rng = new ScriptedRandom(0, 0, 0, 0, 0, 0, 0, 0, 0, 5, 0, 99);
        SpaceCombatSimulator sim = SpaceCombatSimulator.create(wrapSurviveRoster, rng);
        sim.step(rng);
        assertThat(sim.liveDefenderCount()).isEqualTo(1);
        assertThat(sim.ships().get(1).hitPoints()).isEqualTo(136);
        assertThat(sim.isBattleOver()).isFalse();
    }

    @Test
    @DisplayName("Killed ships step through explosion frames 1 to 4 across active ticks before battle ends on the 5th")
    void killedShipRendersExplosionFramesOneThroughFourBeforeFinishingOnFifthActiveTick() {
        var fleetId = EntityId.of(EntityKind.PLAYER_FLEET, 1L);
        var enemyId = EntityId.scoped(EntityKind.FOREIGN_FORCE, "morgrul", 1L);
        var roster = new SpaceEncounterRoster(
                JADE,
                1,
                1,
                List.of(
                        new CollectedShipGroup(
                                BattleSide.ATTACKER,
                                new SourceRef.PlayerMobileFleet(fleetId),
                                UnitClass.DESTROYER,
                                1,
                                1000,
                                5000,
                                false),
                        new CollectedShipGroup(
                                BattleSide.DEFENDER,
                                new SourceRef.ForeignForceRef(enemyId, MORGRUL),
                                UnitClass.DESTROYER,
                                1,
                                0,
                                500,
                                true)));
        var rng = new ScriptedRandom(0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        SpaceCombatSimulator sim = SpaceCombatSimulator.create(roster, rng);

        sim.step(rng);
        assertThat(sim.liveDefenderCount()).isZero();
        assertThat(sim.isExploding()).isTrue();
        assertThat(sim.isBattleOver()).isFalse();
        assertThat(sim.ships().get(1).explosionFrame()).isEqualTo(1);

        for (int expectedFrame = 2; expectedFrame <= 4; expectedFrame++) {
            for (int hold = 0; hold < 3; hold++) {
                sim.step(rng);
                assertThat(sim.ships().get(1).explosionFrame()).isEqualTo(expectedFrame - 1);
                assertThat(sim.isBattleOver()).isFalse();
            }
            sim.step(rng);
            assertThat(sim.ships().get(1).explosionFrame()).isEqualTo(expectedFrame);
            assertThat(sim.isExploding()).isTrue();
            assertThat(sim.isBattleOver()).isFalse();
        }

        for (int hold = 0; hold < 3; hold++) {
            sim.step(rng);
            assertThat(sim.isBattleOver()).isFalse();
        }
        sim.step(rng);
        assertThat(sim.ships().get(1).explosionFrame()).isEqualTo(5);
        assertThat(sim.isExploding()).isFalse();
        assertThat(sim.isBattleOver()).isTrue();
    }

    @Test
    @DisplayName(
            "Casualty booking preserves full 32-bit foreign force and garrison counts at 32768 while collection narrows to signed 16-bit")
    void booksCasualtiesWithoutSigned16TruncationForForeignForceAndGarrison() {
        DefinitionCatalogue catalogue = twoMoonJadeCatalogue();
        var fleet = new PlayerFleet(
                "Strike 1",
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                JADE,
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(1, 0, 0, 0, 0)),
                FleetCargo.empty());
        Forces forces = Forces.builder()
                .localForces(List.of())
                .garrisons(List.of(new Garrison(JADE, unitCounts(UnitClass.HUNTER, 32_768))))
                .foreignForces(List.of(new Entry<>(
                        EntityId.scoped(EntityKind.FOREIGN_FORCE, "morgrul", 1L),
                        new ForeignForce(
                                Optional.of(JADE),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                unitCounts(UnitClass.HUNTER, 32_768)))))
                .playerFleets(List.of(new Entry<>(EntityId.of(EntityKind.PLAYER_FLEET, 1L), fleet)))
                .localAllocator(1L)
                .foreignAllocators(Map.of(MORGRUL, 1L))
                .playerFleetAllocator(1L)
                .fleetAccess(true)
                .groupKindPermissions(List.of(true, true, true, true))
                .pendingLaunch(new PendingForeignLaunch.None())
                .build();
        var politics = new Politics(
                List.of(
                        new Politics.Holding(HOME, new Politics.Player(), true),
                        new Politics.Holding(JADE, new Politics.Foreign(MORGRUL), true)),
                List.of(new Politics.Faction(
                        MORGRUL,
                        Optional.of(PHOENIX_5),
                        true,
                        FactionRelation.HOSTILE,
                        50,
                        Set.of(),
                        0,
                        IntelligenceReportLevel.NONE)));

        SpaceEncounterRoster roster = SpaceEncounterCollector.collect(catalogue, politics, forces, JADE, 0);
        assertThat(roster.defenderShipCount()).isZero();

        var outcome = new SpaceCombatOutcome(
                JADE,
                true,
                false,
                survivorMap(
                        new SourceRef.PlayerMobileFleet(EntityId.of(EntityKind.PLAYER_FLEET, 1L)),
                        UnitClass.HUNTER,
                        1));
        SpaceBattleResult result = SpaceBattleBooker.book(catalogue, politics, forces, outcome, 1L, 1L);
        assertThat(result.updatedForces()
                        .foreignForce(MORGRUL, 1)
                        .orElseThrow()
                        .units()
                        .counts()
                        .get(UnitClass.HUNTER))
                .isEqualTo(6_553);
        assertThat(result.updatedForces()
                        .garrisonAt(JADE)
                        .orElseThrow()
                        .units()
                        .counts()
                        .get(UnitClass.HUNTER))
                .isEqualTo(6_553);
        assertThat(result.hostileLosses()).containsExactly(52_430, 0, 0, 0);
    }

    @Test
    @DisplayName("SpaceCombatShip and ManoeuvreState reject out-of-range invariants and null components")
    void validatesSpaceCombatShipInvariants() {
        var fleetId = EntityId.of(EntityKind.PLAYER_FLEET, 1L);
        var source = new SourceRef.PlayerMobileFleet(fleetId);
        var validManoeuvre = new ManoeuvreState(1, 3, 1, 1);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SpaceCombatShip(
                        0,
                        BattleSide.ATTACKER,
                        source,
                        UnitClass.HUNTER,
                        SpaceUnitType.HUNTER,
                        10,
                        800,
                        50,
                        50,
                        validManoeuvre,
                        0));
        assertThatNullPointerException()
                .isThrownBy(() -> new SpaceCombatShip(
                        1, BattleSide.ATTACKER, source, UnitClass.HUNTER, null, 10, 800, 50, 50, validManoeuvre, 0));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SpaceCombatShip(
                        1,
                        BattleSide.ATTACKER,
                        source,
                        UnitClass.HUNTER,
                        SpaceUnitType.HUNTER,
                        -1,
                        800,
                        50,
                        50,
                        validManoeuvre,
                        0));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SpaceCombatShip(
                        1,
                        BattleSide.ATTACKER,
                        source,
                        UnitClass.HUNTER,
                        SpaceUnitType.HUNTER,
                        10,
                        -1,
                        50,
                        50,
                        validManoeuvre,
                        0));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SpaceCombatShip(
                        1,
                        BattleSide.ATTACKER,
                        source,
                        UnitClass.HUNTER,
                        SpaceUnitType.HUNTER,
                        10,
                        800,
                        50,
                        50,
                        validManoeuvre,
                        6));
        assertThatNullPointerException()
                .isThrownBy(() -> new SpaceCombatShip(
                        1, null, source, UnitClass.HUNTER, SpaceUnitType.HUNTER, 10, 800, 50, 50, validManoeuvre, 0));
        assertThatNullPointerException()
                .isThrownBy(() -> new SpaceCombatShip(
                        1,
                        BattleSide.ATTACKER,
                        null,
                        UnitClass.HUNTER,
                        SpaceUnitType.HUNTER,
                        10,
                        800,
                        50,
                        50,
                        validManoeuvre,
                        0));
        assertThatNullPointerException()
                .isThrownBy(() -> new SpaceCombatShip(
                        1,
                        BattleSide.ATTACKER,
                        source,
                        null,
                        SpaceUnitType.HUNTER,
                        10,
                        800,
                        50,
                        50,
                        validManoeuvre,
                        0));
        assertThatNullPointerException()
                .isThrownBy(() -> new SpaceCombatShip(
                        1,
                        BattleSide.ATTACKER,
                        source,
                        UnitClass.HUNTER,
                        SpaceUnitType.HUNTER,
                        10,
                        800,
                        50,
                        50,
                        null,
                        0));

        assertThatIllegalArgumentException().isThrownBy(() -> new ManoeuvreState(0, 3, 1, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> new ManoeuvreState(9, 3, 1, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> new ManoeuvreState(1, 1, 1, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> new ManoeuvreState(1, 8, 1, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> new ManoeuvreState(1, 3, -1, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> new ManoeuvreState(1, 3, 21, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> new ManoeuvreState(1, 3, 1, -1));
    }

    @Test
    @DisplayName("SpaceCombatOutcome rejects contradictory retreat-win state and negative counts and returns copies")
    void validatesSpaceCombatOutcomeInvariants() {
        var key = new SurvivorKey(
                new SourceRef.PlayerMobileFleet(EntityId.of(EntityKind.PLAYER_FLEET, 1L)), UnitClass.HUNTER);
        assertThatIllegalArgumentException().isThrownBy(() -> new SpaceCombatOutcome(JADE, true, true, Map.of()));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SpaceCombatOutcome(JADE, false, false, Map.of(key, -1)));

        var mutable = new LinkedHashMap<SurvivorKey, Integer>();
        mutable.put(key, 3);
        var outcome = new SpaceCombatOutcome(JADE, true, false, mutable);
        mutable.put(key, 99);
        assertThat(outcome.survivingCount(key.source(), UnitClass.HUNTER)).isEqualTo(3);
        assertThat(outcome.survivingCount(key.source(), UnitClass.CRUISER)).isZero();
    }

    @Test
    @DisplayName(
            "SpaceShipClass maps stats, light-vs-capital armour division, instant-kill thresholds, and spawn bounds")
    void verifiesSpaceShipClassRulesAndStats() {
        assertThat(SpaceShipClass.fromUnitClass(UnitClass.HUNTER)).isEqualTo(SpaceShipClass.HUNTER);
        assertThat(SpaceShipClass.fromUnitClass(UnitClass.CRUISER)).isEqualTo(SpaceShipClass.CRUISER);
        assertThat(SpaceShipClass.HUNTER.craftType()).isEqualTo(CraftType.LIGHT);
        assertThat(SpaceShipClass.STARFIGHTER.craftType()).isEqualTo(CraftType.LIGHT);
        assertThat(SpaceShipClass.DESTROYER.craftType()).isEqualTo(CraftType.CAPITAL);
        assertThat(SpaceShipClass.CRUISER.craftType()).isEqualTo(CraftType.CAPITAL);
        assertThatIllegalArgumentException().isThrownBy(() -> SpaceShipClass.fromUnitClass(UnitClass.TROOPER));

        assertThat(SpaceShipClass.HUNTER.adjustedDamageAgainst(SpaceShipClass.DESTROYER, 91))
                .isEqualTo(30);
        assertThat(SpaceShipClass.STARFIGHTER.adjustedDamageAgainst(SpaceShipClass.CRUISER, 90))
                .isEqualTo(30);
        assertThat(SpaceShipClass.DESTROYER.adjustedDamageAgainst(SpaceShipClass.CRUISER, 91))
                .isEqualTo(91);
        assertThat(SpaceShipClass.HUNTER.adjustedDamageAgainst(SpaceShipClass.STARFIGHTER, 91))
                .isEqualTo(91);

        assertThat(SpaceShipClass.HUNTER.instantKillThresholdPercent(SpaceShipClass.HUNTER))
                .isEqualTo(3);
        assertThat(SpaceShipClass.HUNTER.instantKillThresholdPercent(SpaceShipClass.STARFIGHTER))
                .isEqualTo(1);
        assertThat(SpaceShipClass.STARFIGHTER.instantKillThresholdPercent(SpaceShipClass.HUNTER))
                .isEqualTo(6);
        assertThat(SpaceShipClass.STARFIGHTER.instantKillThresholdPercent(SpaceShipClass.STARFIGHTER))
                .isEqualTo(3);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> SpaceShipClass.HUNTER.instantKillThresholdPercent(SpaceShipClass.DESTROYER));

        assertThat(SpaceShipClass.HUNTER.rollSpawnX(false, new ScriptedRandom(5)))
                .isEqualTo(65);
        assertThat(SpaceShipClass.HUNTER.rollSpawnX(true, new ScriptedRandom(5)))
                .isEqualTo(95);
        assertThat(SpaceShipClass.CRUISER.rollMoveCooldown(new ScriptedRandom(0)))
                .isEqualTo(44);
    }

    @Test
    @DisplayName(
            "SpaceFlightPaths resolves decimal radar boundaries, defender column mirroring, initial profile zone, and facing deltas")
    void verifiesSpaceFlightPathsZonesAndFacingDeltas() {
        assertThat(SpaceFlightPaths.radarColumn(49, 1)).isZero();
        assertThat(SpaceFlightPaths.radarColumn(50, 1)).isEqualTo(1);
        assertThat(SpaceFlightPaths.radarColumn(110, 1)).isEqualTo(1);
        assertThat(SpaceFlightPaths.radarColumn(111, 1)).isEqualTo(2);
        assertThat(SpaceFlightPaths.radarColumn(49, -1)).isEqualTo(2);
        assertThat(SpaceFlightPaths.radarColumn(50, -1)).isEqualTo(1);
        assertThat(SpaceFlightPaths.radarColumn(111, -1)).isZero();

        assertThat(SpaceFlightPaths.radarRow(39)).isZero();
        assertThat(SpaceFlightPaths.radarRow(40)).isEqualTo(1);
        assertThat(SpaceFlightPaths.radarRow(110)).isEqualTo(1);
        assertThat(SpaceFlightPaths.radarRow(111)).isEqualTo(2);

        // Initial spawn zone reuses west zone (index 3: 1,2,3,4,5,2,3,4) rather than centre zone (1..8).
        assertThat(SpaceFlightPaths.pickInitialProfile(new ScriptedRandom(5))).isEqualTo(2);
        assertThat(SpaceFlightPaths.pickZoneProfile(70, 70, 1, new ScriptedRandom(5)))
                .isEqualTo(6);
        assertThat(SpaceFlightPaths.pickZoneProfile(49, 70, 1, new ScriptedRandom(5)))
                .isEqualTo(2);
        assertThat(SpaceFlightPaths.pickZoneProfile(111, 70, -1, new ScriptedRandom(5)))
                .isEqualTo(2);

        assertThat(SpaceFlightPaths.headingForCode(1, 0)).isEqualTo(1);
        assertThat(SpaceFlightPaths.headingForCode(2, 0)).isEqualTo(9);
        assertThat(SpaceFlightPaths.deltaX(2, 1)).isEqualTo(1);
        assertThat(SpaceFlightPaths.deltaX(2, -1)).isEqualTo(-1);
        assertThat(SpaceFlightPaths.deltaY(2)).isEqualTo(-1);
    }

    @Test
    @DisplayName("TacticalFleetSide partitions destroyed ships to the tail and tracks explosion progression")
    void verifiesTacticalFleetSideSwapPartitionAndExplosions() {
        var source = new SourceRef.PlayerMobileFleet(EntityId.of(EntityKind.PLAYER_FLEET, 1L));
        var s1 = new TacticalShip(1, BattleSide.ATTACKER, source, SpaceShipClass.HUNTER, 10, 800, 50, 50, 2, 1);
        var s2 = new TacticalShip(2, BattleSide.ATTACKER, source, SpaceShipClass.HUNTER, 10, 800, 60, 60, 2, 1);
        var s3 = new TacticalShip(3, BattleSide.ATTACKER, source, SpaceShipClass.HUNTER, 10, 800, 70, 70, 2, 1);
        var side = new TacticalFleetSide(BattleSide.ATTACKER, new TacticalShip[] {s1, s2, s3});

        assertThat(side.horizontalFacing()).isEqualTo(1);
        side.destroyAt(0);
        assertThat(side.liveCount()).isEqualTo(2);
        assertThat(side.shipAt(0).shipId).isEqualTo(3);
        assertThat(side.shipAt(1).shipId).isEqualTo(2);
        assertThat(side.shipAt(2).shipId).isEqualTo(1);

        var survivors = new LinkedHashMap<SurvivorKey, Integer>();
        side.accumulateSurvivors(survivors);
        assertThat(survivors).containsEntry(new SurvivorKey(source, UnitClass.HUNTER), 2);

        for (int frame = 1; frame <= 4; frame++) {
            assertThat(side.advanceExplosions()).isTrue();
            assertThat(side.shipAt(2).explosionFrame).isEqualTo(frame);
        }
        assertThat(side.advanceExplosions()).isFalse();
        assertThat(side.shipAt(2).explosionFrame).isEqualTo(5);
    }

    @Test
    @DisplayName(
            "SpaceParticipantScope matches collector and booker inclusion rules across fleets, foreign forces, and moon garrisons")
    void verifiesSharedSpaceParticipantScopeRules() {
        DefinitionCatalogue catalogue = twoMoonJadeCatalogue();
        var mobileActive = new PlayerFleet(
                "Active",
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                JADE_M1,
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(2, 0, 0, 0, 0)),
                FleetCargo.empty());
        var mobileTravelling = new PlayerFleet(
                "Transit",
                FleetKind.ARMY,
                FleetStatus.IN_TRANSIT,
                JADE,
                0,
                0,
                1,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(2, 0, 0, 0, 0)),
                FleetCargo.empty());
        var tradeFleet = new PlayerFleet(
                "Trade",
                FleetKind.TRADE,
                FleetStatus.ORBITING,
                JADE,
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(2, 0, 0, 0, 0)),
                FleetCargo.empty());
        var forces = Forces.builder()
                .localForces(List.of(new Entry<>(
                        EntityId.of(EntityKind.LOCAL_FORCE, 1L),
                        LocalForce.builder(JADE_M1, unitCounts(UnitClass.HUNTER, 1), 1)
                                .name("Moon local")
                                .weapons(UnitWeapons.zero())
                                .build())))
                .garrisons(List.of(
                        new Garrison(JADE, unitCounts(UnitClass.HUNTER, 2)),
                        new Garrison(JADE_M1, unitCounts(UnitClass.HUNTER, 3))))
                .foreignForces(List.of(
                        new Entry<>(
                                EntityId.scoped(EntityKind.FOREIGN_FORCE, "morgrul", 1L),
                                new ForeignForce(
                                        Optional.of(JADE_M1),
                                        ForeignForceMission.ASSAULT,
                                        ForeignForceActivity.STATIONED,
                                        ForeignForceMission.NONE,
                                        0,
                                        0,
                                        unitCounts(UnitClass.HUNTER, 1))),
                        new Entry<>(
                                EntityId.scoped(EntityKind.FOREIGN_FORCE, "morgrul", 2L),
                                new ForeignForce(
                                        Optional.of(JADE),
                                        ForeignForceMission.ASSAULT,
                                        ForeignForceActivity.IN_TRANSIT,
                                        ForeignForceMission.NONE,
                                        0,
                                        0,
                                        unitCounts(UnitClass.HUNTER, 1)))))
                .playerFleets(List.of(
                        new Entry<>(EntityId.of(EntityKind.PLAYER_FLEET, 1L), mobileActive),
                        new Entry<>(EntityId.of(EntityKind.PLAYER_FLEET, 2L), mobileTravelling),
                        new Entry<>(EntityId.of(EntityKind.PLAYER_FLEET, 3L), tradeFleet)))
                .localAllocator(1L)
                .foreignAllocators(Map.of(MORGRUL, 2L))
                .playerFleetAllocator(3L)
                .fleetAccess(true)
                .groupKindPermissions(List.of(true, true, true, true))
                .pendingLaunch(new PendingForeignLaunch.None())
                .build();
        var politics = new Politics(
                List.of(
                        new Politics.Holding(JADE, new Politics.Foreign(MORGRUL), true),
                        new Politics.Holding(JADE_M1, new Politics.Foreign(MORGRUL), false)),
                List.of(new Politics.Faction(
                        MORGRUL,
                        Optional.of(PHOENIX_5),
                        true,
                        FactionRelation.HOSTILE,
                        50,
                        Set.of(),
                        0,
                        IntelligenceReportLevel.NONE)));

        assertThat(SpaceParticipantScope.parentPlanetOf(JADE_M1)).isEqualTo(JADE);
        var mobileFleets = SpaceParticipantScope.playerMobileFleets(forces, JADE);
        var localForces = SpaceParticipantScope.playerLocalForces(forces, JADE);
        var foreignForces = SpaceParticipantScope.foreignForces(politics, forces, JADE);
        var garrisons = SpaceParticipantScope.garrisons(catalogue, politics, forces, JADE);
        assertThat(mobileFleets).extracting(Entry::id).containsExactly(EntityId.of(EntityKind.PLAYER_FLEET, 1L));
        assertThat(localForces).extracting(Entry::id).containsExactly(EntityId.of(EntityKind.LOCAL_FORCE, 1L));
        assertThat(foreignForces)
                .extracting(p -> p.entry().id())
                .containsExactly(EntityId.scoped(EntityKind.FOREIGN_FORCE, "morgrul", 1L));
        assertThat(garrisons)
                .extracting(SpaceParticipantScope.GarrisonParticipant::body)
                .containsExactly(JADE, JADE_M1);
    }

    @Test
    @DisplayName(
            "SpaceBattleBooker scales weapons cleanly, clears empty weapon slots, and handles allied defeat outcome")
    void verifiesBookerZeroSlotClearingAndRetreatOutcome() {
        DefinitionCatalogue catalogue = twoMoonJadeCatalogue();
        var fleet = new PlayerFleet(
                "Mixed",
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                JADE,
                0,
                0,
                0,
                FleetComposition.empty()
                        .withSlot(0, 0, new FleetUnitSlot(0, 5, 3, 2, 1))
                        .withSlot(0, 1, new FleetUnitSlot(5, 10, 5, 0, 0)),
                FleetCargo.empty());
        var forces = Forces.builder()
                .localForces(List.of())
                .garrisons(List.of())
                .foreignForces(List.of())
                .playerFleets(List.of(new Entry<>(EntityId.of(EntityKind.PLAYER_FLEET, 1L), fleet)))
                .localAllocator(0L)
                .foreignAllocators(Map.of())
                .playerFleetAllocator(1L)
                .fleetAccess(true)
                .groupKindPermissions(List.of(true, true, true, true))
                .pendingLaunch(new PendingForeignLaunch.None())
                .build();
        var politics = new Politics(List.of(new Politics.Holding(HOME, new Politics.Player(), true)), List.of());

        var outcome = new SpaceCombatOutcome(
                JADE,
                false,
                true,
                survivorMap(
                        new SourceRef.PlayerMobileFleet(EntityId.of(EntityKind.PLAYER_FLEET, 1L)),
                        UnitClass.STARFIGHTER,
                        0));
        SpaceBattleResult result = SpaceBattleBooker.book(catalogue, politics, forces, outcome, 3L, 7L);

        PlayerFleet updated = result.updatedForces().playerFleets().getFirst().value();
        assertThat(updated.composition().slot(0, 0)).isEqualTo(FleetUnitSlot.ZERO);
        assertThat(updated.composition().slot(0, 1)).isEqualTo(new FleetUnitSlot(1, 2, 1, 0, 0));
        assertThat(result.playerWon()).isFalse();
        assertThat(result.retreated()).isTrue();
        assertThat(result.playerLosses()).containsExactly(0, 4, 0, 0);
        assertThat(result.hostileLosses()).containsExactly(0, 0, 0, 0);
    }

    @Test
    @DisplayName(
            "computePlayerPerShipDamage handles zero experience, non-zero experience, shipCount < 1, 16-bit masking, and invalid weapons lists")
    void verifiesComputePlayerPerShipDamageEdgesAndValidation() {
        assertThat(SpaceEncounterCollector.computePlayerPerShipDamage(0, List.of(10, 0, 0, 0), 0))
                .isZero();
        assertThat(SpaceEncounterCollector.computePlayerPerShipDamage(2, List.of(3, 1, 0, 0), 0))
                .isEqualTo(4); // weaponSum = 6 + 7 = 13; (13 * 2) / 3 = 8; 8 / 2 = 4.
        assertThat(SpaceEncounterCollector.computePlayerPerShipDamage(1, List.of(0, 0, 0, 1), 20))
                .isEqualTo(200); // ((220) * 200) / 220 = 200.
        assertThat(SpaceEncounterCollector.computePlayerPerShipDamage(1, List.of(0, 0, 0, 400), 20))
                .isEqualTo(14_464); // 80000 & 0xFFFF = 14464.
        assertThat(SpaceEncounterCollector.computePlayerPerShipDamage(1, List.of(0, 0, 0, 1), 65_336))
                .isZero(); // (65336 + 200) & 0xFFFF = 0.
        assertThatNullPointerException()
                .isThrownBy(() -> SpaceEncounterCollector.computePlayerPerShipDamage(1, null, 0));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> SpaceEncounterCollector.computePlayerPerShipDamage(1, List.of(1, 2, 3), 0));
    }

    @Test
    @DisplayName(
            "SpaceCombatSimulator.outcome distinguishes live victory, retreat defeat, and wiped attackers, and advances simultaneous explosions on both sides")
    void verifiesOutcomeFlagsAndSimultaneousExplosions() {
        var fleetId = EntityId.of(EntityKind.PLAYER_FLEET, 1L);
        var enemyId = EntityId.scoped(EntityKind.FOREIGN_FORCE, "morgrul", 1L);
        var roster = new SpaceEncounterRoster(
                JADE,
                1,
                2,
                List.of(
                        new CollectedShipGroup(
                                BattleSide.ATTACKER,
                                new SourceRef.PlayerMobileFleet(fleetId),
                                UnitClass.DESTROYER,
                                1,
                                1000,
                                500,
                                false),
                        new CollectedShipGroup(
                                BattleSide.DEFENDER,
                                new SourceRef.ForeignForceRef(enemyId, MORGRUL),
                                UnitClass.DESTROYER,
                                2,
                                1000,
                                500,
                                true)));
        // Init: 1 attacker + 2 defenders = 12 zero draws.
        // Tick 1: attacker destroys defender #0 (targetIdx=0, hitRoll=0), leaving defender #1 alive to return fire
        // and destroy attacker #0 (targetIdx=0, hitRoll=0). Both sides must advance explosions without
        // short-circuiting.
        var rng = new ScriptedRandom(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        SpaceCombatSimulator sim = SpaceCombatSimulator.create(roster, rng);
        assertThat(sim.outcome(false).playerWon()).isTrue();
        assertThat(sim.outcome(true).playerWon()).isFalse();
        assertThat(sim.outcome(true).retreated()).isTrue();

        sim.step(rng);
        assertThat(sim.liveAttackerCount()).isZero();
        assertThat(sim.liveDefenderCount()).isEqualTo(1);
        // Slot 0: destroyed attacker #0; slot 1: live defender #1; slot 2: destroyed defender #0.
        assertThat(sim.ships().get(0).explosionFrame()).isEqualTo(1);
        assertThat(sim.ships().get(1).alive()).isTrue();
        assertThat(sim.ships().get(2).explosionFrame()).isEqualTo(1);
        assertThat(sim.isExploding()).isTrue();
        assertThat(sim.isBattleOver()).isFalse();
        assertThat(sim.outcome(false).playerWon()).isFalse();
        assertThat(sim.outcome(false).survivingCounts())
                .containsExactly(Map.entry(
                        new SurvivorKey(new SourceRef.ForeignForceRef(enemyId, MORGRUL), UnitClass.DESTROYER), 1));
    }

    @Test
    @DisplayName(
            "SpaceCombatSimulator replaces completed routes via zone lookup after cooldown expires, and SpaceFlightPaths distinguishes sweeping and direct step codes")
    void verifiesRouteReplacementAndStepCodes() {
        assertThat(SpaceFlightPaths.stepCode(1, 2, 0)).isZero();
        assertThat(SpaceFlightPaths.stepCode(1, 2, 1)).isEqualTo(3);
        assertThat(SpaceFlightPaths.stepCode(1, 2, 2)).isZero();
        assertThat(SpaceFlightPaths.stepCode(2, 2, 1)).isEqualTo(1);
        assertThat(SpaceFlightPaths.stepCode(2, 2, 7)).isEqualTo(3);
        assertThat(SpaceFlightPaths.stepCode(2, 2, 8)).isZero();

        var fleetId = EntityId.of(EntityKind.PLAYER_FLEET, 1L);
        var enemyId = EntityId.scoped(EntityKind.FOREIGN_FORCE, "morgrul", 1L);
        var roster = new SpaceEncounterRoster(
                JADE,
                1,
                1,
                List.of(
                        new CollectedShipGroup(
                                BattleSide.ATTACKER,
                                new SourceRef.PlayerMobileFleet(fleetId),
                                UnitClass.DESTROYER,
                                1,
                                0,
                                5000,
                                false),
                        new CollectedShipGroup(
                                BattleSide.DEFENDER,
                                new SourceRef.ForeignForceRef(enemyId, MORGRUL),
                                UnitClass.DESTROYER,
                                1,
                                0,
                                5000,
                                true)));
        // Init att: x=30, y=40, routeLen=2 (idx 0), profile=1 (idx 0).
        // Init def: x=130, y=40, routeLen=2 (idx 0), profile=1 (idx 0).
        // Tick 1: cool 1->0, fire misses (0,50,0,50).
        // Tick 5: stepIndex 0->1 -> code 0 -> heading 1 -> y=39, stepCode(1,2,1)=3; cool = 2 + 0 = 2; misses.
        // Ticks 9 & 13: cool 2->1->0; misses.
        // Tick 17: stepIndex 1->2 -> code 3 -> heading 1 -> y=38, stepCode(1,2,2)=0 -> triggers route replacement!
        //   replacement draws: routeLenIdx=2 (len=4), zoneIdx=2 (NW zone profile 5), cooldown=0.
        var rng = new ScriptedRandom(
                0,
                0,
                0,
                0,
                0,
                0,
                0,
                0,
                // Tick 1
                0,
                50,
                0,
                50,
                // Tick 5
                0,
                0,
                50,
                0,
                0,
                50,
                // Tick 9
                0,
                50,
                0,
                50,
                // Tick 13
                0,
                50,
                0,
                50,
                // Tick 17 (att route replacement then miss, def route replacement then miss)
                2,
                2,
                0,
                0,
                50,
                2,
                2,
                0,
                0,
                50);
        SpaceCombatSimulator sim = SpaceCombatSimulator.create(roster, rng);
        for (int t = 0; t < 17; t++) {
            sim.step(rng);
        }
        SpaceCombatShip att = sim.ships().get(0);
        assertThat(att.y()).isEqualTo(38);
        assertThat(att.manoeuvre().routeLength()).isEqualTo(4);
        assertThat(att.manoeuvre().flightProfile()).isEqualTo(5);
        assertThat(att.manoeuvre().stepIndex()).isEqualTo(1);
    }

    @Test
    @DisplayName(
            "SpaceBattleBooker rejects non-positive battle/result IDs and clears stray LocalForce weapons on empty classes")
    void verifiesBookerIdValidationAndLocalForceWeaponClearing() {
        DefinitionCatalogue catalogue = twoMoonJadeCatalogue();
        var strayWeapons = new EnumMap<UnitClass, List<Integer>>(UnitClass.class);
        for (UnitClass uc : UnitClass.values()) {
            strayWeapons.put(uc, uc == UnitClass.HUNTER ? List.of(4, 3, 2, 1) : List.of(0, 0, 0, 0));
        }
        var local = LocalForce.builder(JADE, UnitCounts.zero(), 1)
                .name("Empty Guard")
                .weapons(new UnitWeapons(strayWeapons))
                .build();
        var forces = Forces.builder()
                .localForces(List.of(new Entry<>(EntityId.of(EntityKind.LOCAL_FORCE, 1L), local)))
                .garrisons(List.of())
                .foreignForces(List.of())
                .playerFleets(List.of())
                .localAllocator(1L)
                .foreignAllocators(Map.of())
                .playerFleetAllocator(0L)
                .fleetAccess(true)
                .groupKindPermissions(List.of(true, true, true, true))
                .pendingLaunch(new PendingForeignLaunch.None())
                .build();
        var politics = new Politics(List.of(new Politics.Holding(HOME, new Politics.Player(), true)), List.of());
        var outcome = new SpaceCombatOutcome(JADE, false, false, Map.of());

        assertThatIllegalArgumentException()
                .isThrownBy(() -> SpaceBattleBooker.book(catalogue, politics, forces, outcome, 0L, 1L));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> SpaceBattleBooker.book(catalogue, politics, forces, outcome, 1L, 0L));

        SpaceBattleResult result = SpaceBattleBooker.book(catalogue, politics, forces, outcome, 1L, 1L);
        assertThat(result.updatedForces()
                        .localForceAt(JADE)
                        .orElseThrow()
                        .weapons()
                        .countsFor(UnitClass.HUNTER))
                .containsExactly(0, 0, 0, 0);
    }

    private static DefinitionCatalogue twoMoonJadeCatalogue() {
        var earthId = new SurfaceProfileId("earth-like");
        var desertId = new SurfaceProfileId("desert");
        var cmd = FacilityTypeDefinition.builder()
                .id(new FacilityTypeId("command-centre"))
                .category(FacilityCategory.COMMAND)
                .footprint(new Footprint(2, 2))
                .workerDemand(0)
                .energyDemand(0)
                .cost(5_000)
                .powerPriority(1)
                .constructionDrawBound(10)
                .effects(List.of())
                .build();
        var earthSurface = new SurfaceProfileDefinition(
                earthId, 1, SurfaceClassification.CLASSIFIED, true, 1, Map.of(cmd.id(), 1));
        var desertSurface = new SurfaceProfileDefinition(
                desertId, 6, SurfaceClassification.CLASSIFIED, true, 1, Map.of(cmd.id(), 1));
        var terrain = new TerrainPolicy(1, new boolean[TerrainPolicy.TILE_COUNT]);
        var reqZero = new ResearchRequirement(100, new DisciplineLevels(0, 0, 0, 0));
        var hunterInv = new InventionDefinition(new InventionId("hunter"), reqZero);
        var hunterRecipe = new ManufacturingRecipe(
                new RecipeId("hunter"),
                new ItemId("hunter"),
                hunterInv.id(),
                10,
                0,
                OreAmounts.ZERO,
                BuildSite.ORBITAL_STATION);
        var amnestyId = new SystemId("amnesty");
        var phoenixId = new SystemId("phoenix");
        var p1 = BodyRef.planet(amnestyId, 1);
        var p2 = BodyRef.planet(amnestyId, 2);
        var p3 = BodyRef.planet(amnestyId, 3);
        var p4 = BodyRef.planet(amnestyId, 4);
        var p6 = BodyRef.planet(amnestyId, 6);
        var phx1 = BodyRef.planet(phoenixId, 1);
        var phx2 = BodyRef.planet(phoenixId, 2);
        var phx3 = BodyRef.planet(phoenixId, 3);
        var phx4 = BodyRef.planet(phoenixId, 4);
        var jadeM2 = BodyRef.moon(amnestyId, 7, 2);
        return DefinitionCatalogue.builder()
                .systems(List.of(
                        new SystemDefinition(amnestyId, List.of(p1, p2, p3, p4, HOME, p6, JADE)),
                        new SystemDefinition(phoenixId, List.of(phx1, phx2, phx3, phx4, PHOENIX_5))))
                .bodies(List.of(
                        body(p1, desertId),
                        body(p2, desertId),
                        body(p3, desertId),
                        body(p4, desertId),
                        body(HOME, earthId),
                        body(p6, desertId),
                        body(JADE, earthId),
                        body(JADE_M1, desertId),
                        body(jadeM2, desertId),
                        body(phx1, desertId),
                        body(phx2, desertId),
                        body(phx3, desertId),
                        body(phx4, desertId),
                        body(PHOENIX_5, earthId)))
                .surfaceProfiles(List.of(earthSurface, desertSurface))
                .terrainPolicies(List.of(terrain))
                .inventions(List.of(hunterInv))
                .recipes(List.of(hunterRecipe))
                .facilityTypes(List.of(cmd))
                .factions(List.of(new FactionDefinition(MORGRUL), new FactionDefinition(KALL)))
                .spaceClasses(List.of(UnitClass.HUNTER, UnitClass.STARFIGHTER, UnitClass.DESTROYER, UnitClass.CRUISER))
                .groundClasses(List.of(
                        UnitClass.TROOPER, UnitClass.BATTLE_TANK, UnitClass.AIRCRAFT, UnitClass.MISSILE_LAUNCHER))
                .semanticFingerprint(CoreTestCatalogues.SYNTHETIC_FINGERPRINT)
                .build();
    }

    private static BodyDefinition body(BodyRef ref, SurfaceProfileId profile) {
        return BodyDefinition.builder()
                .location(ref)
                .surfaceProfile(profile)
                .mapBinding(MapBinding.ofSurface(1, 0))
                .oreRichness(new OreAmounts(50, 50, 50, 50, 50, 50))
                .build();
    }

    private static UnitCounts unitCounts(UnitClass unitClass, int count) {
        var counts = new EnumMap<UnitClass, Integer>(UnitClass.class);
        for (UnitClass uc : UnitClass.values()) {
            counts.put(uc, uc == unitClass ? count : 0);
        }
        return new UnitCounts(counts);
    }

    private static Map<SurvivorKey, Integer> survivorMap(Object... tuples) {
        var map = new LinkedHashMap<SurvivorKey, Integer>();
        for (int i = 0; i < tuples.length; i += 3) {
            map.put(new SurvivorKey((SourceRef) tuples[i], (UnitClass) tuples[i + 1]), (Integer) tuples[i + 2]);
        }
        return map;
    }

    private static final class ScriptedRandom implements SemanticRandom {
        private final int[] values;
        private int cursor;
        private long draws;

        ScriptedRandom(int... values) {
            this.values = values;
        }

        @Override
        public long stateUnsigned() {
            return draws;
        }

        @Override
        public long drawCount() {
            return draws;
        }

        @Override
        public long nextUnsigned32() {
            return nextWord(65535);
        }

        @Override
        public int nextWord(int bound) {
            draws++;
            int raw = cursor < values.length ? values[cursor++] : 0;
            return bound <= 1 ? 0 : Math.floorMod(raw, bound);
        }
    }
}
