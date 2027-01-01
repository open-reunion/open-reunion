package org.openreunion.session.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.colonies.ColonyState;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.technology.InventionDefinition;
import org.openreunion.definitions.universe.BodyDefinition;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.EntityKind;
import org.openreunion.entity.OrderedEntityRegistry;
import org.openreunion.facilities.FacilityManager;
import org.openreunion.facilities.SurfaceTerrain;
import org.openreunion.forces.FleetCargo;
import org.openreunion.forces.FleetComposition;
import org.openreunion.forces.FleetEquipmentTables;
import org.openreunion.forces.FleetUnitSlot;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.ForeignForce;
import org.openreunion.forces.Forces.Garrison;
import org.openreunion.forces.Forces.LocalForce;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.forces.Forces.UnitWeapons;
import org.openreunion.forces.PendingForeignLaunch;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.forces.space.SpaceEncounterCollector;
import org.openreunion.forces.space.SpaceEncounterRoster;
import org.openreunion.forces.space.SpaceEncounterRoster.SourceRef;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextKey;
import org.openreunion.initialisation.CampaignInitialiser.InitialisedCampaign;
import org.openreunion.model.BattleSide;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.HeroId;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.MainComputerMode;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.CampaignSnapshot.BodyKnowledge;
import org.openreunion.persistence.CampaignSnapshot.UniverseKnowledge;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.RetainedEconomyState.ColonyDetail;
import org.openreunion.persistence.RetainedEconomyState.PersonnelSnapshot;
import org.openreunion.persistence.RetainedEconomyState.SpaceLocalSnapshot;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.persistence.SettledInteraction;
import org.openreunion.persistence.StoryClockState;
import org.openreunion.persistence.StrategicState;
import org.openreunion.personnel.PersonnelState;
import org.openreunion.politics.Politics;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.random.ReunionLcg32;
import org.openreunion.random.SemanticRandom;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.LocalForceView;
import org.openreunion.session.projection.MainComputerView.MainComputerRowView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.session.projection.SpaceCombatView.PendingSpaceEncounterView;
import org.openreunion.session.projection.SpaceCombatView.SpaceCombatResultView;
import org.openreunion.session.projection.SpaceCombatView.SpaceEncounterSourceKind;
import org.openreunion.spacelocal.SpaceLocalState;
import org.openreunion.stores.OreStock;
import org.openreunion.stores.StorageAlertState;
import org.openreunion.stores.Stores;
import org.openreunion.technology.TechnologyIdeas;
import org.openreunion.testing.CoreForceBuilders;
import org.openreunion.testing.CoreForceBuilders.IndexedForeignForce;
import org.openreunion.testing.CoreForceBuilders.IndexedLocalForce;
import org.openreunion.testing.CoreForceBuilders.IndexedPlayerFleet;
import org.openreunion.testing.CoreTestCatalogues;
import org.openreunion.testing.SnapshotSaveStorage;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.treasury.Treasury;

class WarPreparationCoreTest {
    private static final SystemId AMNESTY = new SystemId("amnesty");
    private static final SystemId PHOENIX = new SystemId("phoenix");
    private static final SystemId MIRACH = new SystemId("mirach");
    private static final SystemId ANTARES = new SystemId("antares");

    private static final BodyRef.Planet KLLATOO = BodyRef.planet(AMNESTY, 2);
    private static final BodyRef.Planet HOME = BodyRef.planet(AMNESTY, 5);
    private static final BodyRef.Moon APOLLO = BodyRef.moon(AMNESTY, 5, 1);
    private static final BodyRef.Planet JADE = BodyRef.planet(AMNESTY, 7);
    private static final BodyRef.Moon JADE_M1 = BodyRef.moon(AMNESTY, 7, 1);
    private static final BodyRef.Planet PHOENIX_1 = BodyRef.planet(PHOENIX, 1);
    private static final BodyRef.Planet PHOENIX_3 = BodyRef.planet(PHOENIX, 3);
    private static final BodyRef.Planet PHOENIX_5 = BodyRef.planet(PHOENIX, 5);
    private static final BodyRef.Planet MIRACH_3 = BodyRef.planet(MIRACH, 3);
    private static final BodyRef.Planet ANTARES_2 = BodyRef.planet(ANTARES, 2);

    private static final FactionId JAANOSIAN = new FactionId("jaanosian");
    private static final FactionId MORGRUL = new FactionId("morgrul");
    private static final FactionId KALL = new FactionId("kall");
    private static final FactionId PHELONIAN = new FactionId("phelonian");
    private static final FactionId LISONIAN = new FactionId("lisonian");

    @Test
    @DisplayName(
            "Interstellar move enforces hyperdrive and pilot range gates per fleet kind, advances jump legs, reveals first-jump alien scene, and explores target system")
    void interstellarJumpMatrixFirstJumpSceneAndSystemExploration() {
        DefinitionCatalogue catalogue = warCatalogue();
        PlayerFleet armyNoDrive = new PlayerFleet(
                "Army NoDrive",
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                HOME,
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(4, 0, 0, 0, 0)),
                FleetCargo.empty());
        PlayerFleet armyDestroyer = new PlayerFleet(
                "Army Warp",
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                HOME,
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 2, new FleetUnitSlot(2, 0, 0, 0, 0)),
                FleetCargo.empty());
        PlayerFleet tradeNoMiner = new PlayerFleet(
                "Trade Plain",
                FleetKind.TRADE,
                FleetStatus.ORBITING,
                HOME,
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 1, new FleetUnitSlot(1, 0, 0, 0, 0)),
                FleetCargo.empty());
        PlayerFleet tradeWithMiner = new PlayerFleet(
                "Trade Miner",
                FleetKind.TRADE,
                FleetStatus.ORBITING,
                HOME,
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 3, new FleetUnitSlot(1, 0, 0, 0, 0)),
                FleetCargo.empty());
        PlayerFleet carrier = new PlayerFleet(
                "Carrier One",
                FleetKind.CARRIER,
                FleetStatus.ORBITING,
                HOME,
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(1, 0, 0, 0, 0)),
                FleetCargo.empty());

        // 1. Missing hyperdrive rejections across Army, Trade, and unresearched Carrier; Carrier allowed once galleon
        // is DONE without a pilot.
        TestRig gateRig = buildRig(
                catalogue,
                Map.of(
                        AMNESTY,
                        SystemKnowledge.EXPLORED,
                        PHOENIX,
                        SystemKnowledge.DISCOVERED,
                        MIRACH,
                        SystemKnowledge.DISCOVERED,
                        ANTARES,
                        SystemKnowledge.DISCOVERED),
                "julie-anne-roxford",
                null,
                Map.of(new InventionId("galleon"), ResearchKnowledge.DONE),
                List.of(
                        new IndexedPlayerFleet(1L, armyNoDrive),
                        new IndexedPlayerFleet(2L, tradeNoMiner),
                        new IndexedPlayerFleet(3L, tradeWithMiner),
                        new IndexedPlayerFleet(4L, carrier)),
                List.of(),
                List.of(),
                List.of(),
                defaultFactions(0, 2, 0, 4),
                StoryClockState.empty(),
                Map.of(),
                0L,
                new ReunionLcg32(101L));

        assertApplied(gateRig, new GameCommand.OpenFleetControl());
        assertRejectedMove(gateRig, "1", "phoenix", RejectionReason.NO_HYPERDRIVE);
        assertRejectedMove(gateRig, "2", "phoenix", RejectionReason.NO_HYPERDRIVE);
        assertAppliedMove(gateRig, "3", "phoenix");
        assertAppliedMove(gateRig, "4", "phoenix");

        // Carrier without galleon or hyperspace-drive is rejected for NO_HYPERDRIVE even without a pilot; Army without
        // a pilot is rejected opening Destination Picker.
        TestRig carrierLockedRig = buildRig(
                catalogue,
                Map.of(
                        AMNESTY,
                        SystemKnowledge.EXPLORED,
                        PHOENIX,
                        SystemKnowledge.DISCOVERED,
                        MIRACH,
                        SystemKnowledge.DISCOVERED,
                        ANTARES,
                        SystemKnowledge.DISCOVERED),
                null,
                null,
                Map.of(),
                List.of(new IndexedPlayerFleet(1L, carrier), new IndexedPlayerFleet(2L, armyDestroyer)),
                List.of(),
                List.of(),
                List.of(),
                defaultFactions(0, 2, 0, 4),
                StoryClockState.empty(),
                Map.of(),
                0L,
                new ReunionLcg32(102L));
        assertApplied(carrierLockedRig, new GameCommand.OpenFleetControl());
        assertRejectedMove(carrierLockedRig, "1", "phoenix", RejectionReason.NO_HYPERDRIVE);
        assertApplied(carrierLockedRig, new GameCommand.SelectFleetGroup("2"));
        assertRejected(carrierLockedRig, new GameCommand.OpenDestinationPicker());

        // 2. Pilot grade range matrix: Grade 1 rejected for interstellar jump; Grade 2 reaches Mirach (ord 3) but not
        // Antares (ord 4); Grade 3 reaches Antares.
        TestRig pilot1Rig = buildRig(
                catalogue,
                Map.of(
                        AMNESTY,
                        SystemKnowledge.EXPLORED,
                        PHOENIX,
                        SystemKnowledge.DISCOVERED,
                        MIRACH,
                        SystemKnowledge.DISCOVERED,
                        ANTARES,
                        SystemKnowledge.DISCOVERED),
                "bruce-jordan",
                null,
                Map.of(),
                List.of(new IndexedPlayerFleet(1L, armyDestroyer)),
                List.of(),
                List.of(),
                List.of(),
                defaultFactions(0, 2, 0, 4),
                StoryClockState.empty(),
                Map.of(),
                0L,
                new ReunionLcg32(103L));
        assertApplied(pilot1Rig, new GameCommand.OpenFleetControl());
        assertRejectedMove(pilot1Rig, "1", "phoenix", RejectionReason.PILOT_OUT_OF_RANGE);

        TestRig pilot2Rig = buildRig(
                catalogue,
                Map.of(
                        AMNESTY,
                        SystemKnowledge.EXPLORED,
                        PHOENIX,
                        SystemKnowledge.DISCOVERED,
                        MIRACH,
                        SystemKnowledge.DISCOVERED,
                        ANTARES,
                        SystemKnowledge.DISCOVERED),
                "jack-benson",
                null,
                Map.of(),
                List.of(new IndexedPlayerFleet(1L, armyDestroyer)),
                List.of(),
                List.of(),
                List.of(),
                defaultFactions(0, 2, 0, 4),
                StoryClockState.empty(),
                Map.of(),
                0L,
                new ReunionLcg32(104L));
        assertApplied(pilot2Rig, new GameCommand.OpenFleetControl());
        assertRejectedMove(pilot2Rig, "1", "antares", RejectionReason.PILOT_OUT_OF_RANGE);
        assertAppliedMove(pilot2Rig, "1", "mirach");

        TestRig pilot3Rig = buildRig(
                catalogue,
                Map.of(
                        AMNESTY,
                        SystemKnowledge.EXPLORED,
                        PHOENIX,
                        SystemKnowledge.DISCOVERED,
                        MIRACH,
                        SystemKnowledge.DISCOVERED,
                        ANTARES,
                        SystemKnowledge.HIDDEN),
                "julie-anne-roxford",
                null,
                Map.of(),
                List.of(new IndexedPlayerFleet(1L, armyDestroyer)),
                List.of(),
                List.of(),
                List.of(),
                defaultFactions(0, 2, 0, 4),
                StoryClockState.empty(),
                Map.of(),
                0L,
                new ReunionLcg32(105L));
        assertApplied(pilot3Rig, new GameCommand.OpenFleetControl());
        // Unknown system (SystemKnowledge.HIDDEN) is rejected as invalid destination.
        assertRejectedMove(pilot3Rig, "1", "antares", RejectionReason.INVALID_TARGET);

        // 3. Complete travel lifecycle on Phoenix jump: APPROACHING_JUMP -> line 34 + AlienScene(2) -> SYSTEM_EXPLORED
        // + systemKnowledge promotion + planet discovery.
        assertAppliedMove(pilot3Rig, "1", "phoenix");
        PlayerFleetView launched =
                active(pilot3Rig).economy().fleets().playerFleets().getFirst();
        assertThat(launched.status()).isEqualTo(FleetStatus.APPROACHING_JUMP);
        assertThat(launched.systemStarTarget()).isTrue();
        assertThat(launched.targetSystemId()).isEqualTo("phoenix");

        boolean sawLine34 = false;
        boolean sawAlienScene2 = false;
        boolean sawSystemExplored = false;
        boolean sawPhoenixDiscovery = false;
        for (int h = 0; h < 30 && (!sawPhoenixDiscovery); h++) {
            advanceHourWaitNoAck(pilot3Rig);
            for (int guard = 0; guard < 12; guard++) {
                PendingNoticeView pn = active(pilot3Rig).pendingNotice();
                if (pn instanceof PendingNoticeView.None) {
                    break;
                }
                if (pn instanceof PendingNoticeView.StoryMessageLine line && line.lineNumber() == 34) {
                    sawLine34 = true;
                } else if (pn instanceof PendingNoticeView.CampaignAlert alert
                        && "SYSTEM_EXPLORED".equals(alert.kind())) {
                    assertThat(alert.targetId()).isEqualTo("phoenix");
                    sawSystemExplored = true;
                } else if (pn instanceof PendingNoticeView.DiscoveryPrompt dp
                        && dp.bodyId().startsWith("phoenix.")) {
                    sawPhoenixDiscovery = true;
                }
                assertApplied(pilot3Rig, new GameCommand.AcknowledgeNotice(noticeIdOf(pn)));
                if (active(pilot3Rig).economy().diplomacy().activeAlienScene() == 2) {
                    sawAlienScene2 = true;
                    assertApplied(pilot3Rig, new GameCommand.DismissAlienScene());
                }
            }
        }
        assertThat(sawLine34).isTrue();
        assertThat(sawAlienScene2).isTrue();
        assertThat(sawSystemExplored).isTrue();
        assertThat(sawPhoenixDiscovery).isTrue();
        assertThat(active(pilot3Rig).economy().starMap().systemKnowledge())
                .containsEntry("phoenix", SystemKnowledge.EXPLORED);
        PlayerFleetView arrived =
                active(pilot3Rig).economy().fleets().playerFleets().getFirst();
        assertThat(arrived.status()).isEqualTo(FleetStatus.ORBITING);
        assertThat(arrived.systemStarTarget()).isFalse();
        assertThat(arrived.targetBodyId()).startsWith("phoenix.");
    }

    @Test
    @DisplayName("Phoenix S.O.S. arms drifting ship at phoenix.p1 and player arrival offers pirate-ship with line 18")
    void phoenixSosAndDriftingShipOfferPirateShip() {
        DefinitionCatalogue catalogue = warCatalogue();
        PlayerFleet arrivingArmy = new PlayerFleet(
                "Scout 1",
                FleetKind.ARMY,
                FleetStatus.IN_TRANSIT,
                PHOENIX_1,
                0,
                0,
                1,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(2, 0, 0, 0, 0)),
                FleetCargo.empty());
        StoryClockState clocks = StoryClockState.builder()
                .driftingShipTimer(1)
                .driftingShipDone(false)
                .driftingShipArmed(false)
                .build();
        TestRig rig = buildRig(
                catalogue,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED, PHOENIX, SystemKnowledge.EXPLORED),
                "jack-benson",
                null,
                Map.of(new InventionId("radio"), ResearchKnowledge.DONE),
                List.of(new IndexedPlayerFleet(1L, arrivingArmy)),
                List.of(),
                List.of(),
                List.of(),
                defaultFactions(0, 2, 0, 4),
                clocks,
                Map.of(PHOENIX_1, 30),
                0L,
                new ReunionLcg32(202L));

        // Ensure Phoenix 1 is already known so arrival focuses directly on the S.O.S. and drifting wreck check.
        advanceHourWaitNoAck(rig);
        boolean sawLine17 = false;
        boolean sawLine18 = false;
        for (int guard = 0; guard < 10; guard++) {
            PendingNoticeView pn = active(rig).pendingNotice();
            if (pn instanceof PendingNoticeView.None) {
                break;
            }
            if (pn instanceof PendingNoticeView.StoryMessageLine line && line.lineNumber() == 17) {
                assertThat(line.subjectId()).isEqualTo("phoenix.p1");
                sawLine17 = true;
            } else if (pn instanceof PendingNoticeView.StoryMessageLine line && line.lineNumber() == 18) {
                assertThat(line.subjectId()).isEqualTo("pirate-ship");
                sawLine18 = true;
            }
            assertApplied(rig, new GameCommand.AcknowledgeNotice(noticeIdOf(pn)));
        }
        assertThat(sawLine17).isTrue();
        assertThat(sawLine18).isTrue();
        assertThat(projectById(rig, "pirate-ship").knowledge()).isEqualTo(ResearchKnowledge.FOR_ANALYSIS);
        StoryClockState afterClocks = rig.lock.supplyLocked(rig.campaign::storyClocks);
        assertThat(afterClocks.driftingShipDone()).isTrue();
        assertThat(afterClocks.driftingShipArmed()).isFalse();
    }

    @Test
    @DisplayName(
            "Body lifecycle clears/purges local facilities and holdings, seeds Morgrul/Lisonian garrisons, claims player bodies, and eliminates factions")
    void bodyLifecycleHelpersAndGarrisonSeeding() {
        DefinitionCatalogue catalogue = warCatalogue();
        var random = new ReunionLcg32(303L);
        var technology = createFullTech(catalogue, Map.of());
        var treasury = new Treasury(100_000L, 0);
        var stores = new Stores(
                HOME,
                OreStock.ZERO,
                Map.of(KLLATOO, new OreStock(50, 0, 0, 0, 0, 0)),
                Map.of(),
                new StorageAlertState());
        var personnel = PersonnelState.initial();
        var facilities = FacilityManager.empty();
        var spaceLocal = SpaceLocalState.initial();
        Map<BodyRef, ColonyState> colonies = new LinkedHashMap<>();
        colonies.put(HOME, ColonyState.founded(30_000, 20, 3, 50.0, ColonyHazardState.NONE));
        colonies.put(KLLATOO, ColonyState.founded(5_000, 20, 3, 50.0, new ColonyHazardState.ActiveDisease(20)));
        var droids = new LinkedHashMap<BodyRef, Integer>();
        droids.put(KLLATOO, 4);

        var forces = CoreForceBuilders.forces(
                List.of(),
                List.of(
                        new IndexedLocalForce(1L, LocalForce.of(HOME, UnitCounts.zero(), 10)),
                        new IndexedLocalForce(
                                2L,
                                LocalForce.builder(KLLATOO, UnitCounts.zero(), 10)
                                        .name("Kllatoo forces")
                                        .weapons(UnitWeapons.zero())
                                        .build())),
                List.of(new Garrison(JADE, unitCounts(UnitClass.HUNTER, 10))),
                List.of(new IndexedForeignForce(
                        "phelonian",
                        1L,
                        new ForeignForce(
                                Optional.of(JADE),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                UnitCounts.zero()))),
                2L,
                Map.of("phelonian", 1L),
                0L,
                true,
                List.of(true, false, false, false),
                new PendingForeignLaunch.None());
        var politics = new Politics(
                List.of(
                        new Politics.Holding(HOME, new Politics.Player(), true),
                        new Politics.Holding(KLLATOO, new Politics.Player(), false),
                        new Politics.Holding(JADE, new Politics.Foreign(PHELONIAN), true),
                        new Politics.Holding(MIRACH_3, new Politics.Foreign(MORGRUL), true)),
                defaultFactions(0, 2, 0, 4));
        var sysKnowledge = new LinkedHashMap<SystemId, SystemKnowledge>(Map.of(
                AMNESTY,
                SystemKnowledge.EXPLORED,
                PHOENIX,
                SystemKnowledge.EXPLORED,
                MIRACH,
                SystemKnowledge.EXPLORED));
        var pk = new LinkedHashMap<BodyRef.Planet, PlanetKnowledge>();
        pk.put(HOME, PlanetKnowledge.EXPLORED);
        pk.put(KLLATOO, PlanetKnowledge.EXPLORED);
        pk.put(JADE, PlanetKnowledge.EXPLORED);

        var hourSequence = HourSequence.builder(new GameDate(2927, 1, 1, 1), 0, technology, catalogue)
                .treasury(treasury)
                .stores(stores)
                .personnel(personnel)
                .facilities(facilities)
                .forces(forces)
                .politics(politics)
                .colonies(colonies)
                .spaceLocal(spaceLocal)
                .systemKnowledge(sysKnowledge)
                .planetKnowledge(pk)
                .bodyDroids(droids)
                .build();
        // 1. clearBodyState cleans garrison, ores, holding, colony, droids; destroyBodyHoldings also removes
        // LocalForce.
        hourSequence.clearBodyState(KLLATOO);
        assertThat(hourSequence.politics().ownerOf(KLLATOO)).isEmpty();
        assertThat(stores.remoteOres().get(KLLATOO)).isNull();
        assertThat(colonies.get(KLLATOO).founded()).isFalse();
        assertThat(droids.get(KLLATOO)).isZero();

        hourSequence.destroyBodyHoldings(KLLATOO);
        assertThat(hourSequence.forces().localForceAt(KLLATOO)).isEmpty();

        // 2. claimBodyForForeign seeds Morgrul early garrison and Lisonian garrison stores.
        hourSequence.claimBodyForForeign(MORGRUL, KLLATOO, random);
        Garrison morgrulGarrison = hourSequence.forces().garrisonAt(KLLATOO).orElseThrow();
        assertThat(hourSequence.politics().ownerOf(KLLATOO)).contains(new Politics.Foreign(MORGRUL));
        assertThat(colonies.get(KLLATOO).founded()).isTrue();
        assertThat(morgrulGarrison.units().counts().get(UnitClass.CRUISER)).isZero();

        hourSequence.claimBodyForForeign(LISONIAN, MIRACH_3, random);
        Garrison lisonianGarrison = hourSequence.forces().garrisonAt(MIRACH_3).orElseThrow();
        assertThat(lisonianGarrison.units().counts().get(UnitClass.DESTROYER)).isEqualTo(1);
        assertThat(lisonianGarrison.units().counts().get(UnitClass.HUNTER)).isGreaterThanOrEqualTo(20);

        // 3. claimBodyForPlayer creates player holding, founded colony, auto Command Centre, and LocalForce.
        hourSequence.claimBodyForPlayer(PHOENIX_3, Optional.<SurfaceTerrain>empty(), 4, random);
        assertThat(hourSequence.politics().isOwnedByPlayer(PHOENIX_3)).isTrue();
        assertThat(colonies.get(PHOENIX_3).founded()).isTrue();
        assertThat(hourSequence.forces().localForceAt(PHOENIX_3)).isPresent();
        assertThat(facilities.entries()).anySatisfy(entry -> {
            assertThat(entry.value().site().body()).isEqualTo(PHOENIX_3);
            assertThat(entry.value().type().value()).isEqualTo("command-centre");
        });

        // 4. eliminateFaction clears held bodies and foreign forces for the faction.
        hourSequence.eliminateFaction(PHELONIAN);
        assertThat(hourSequence.politics().faction(PHELONIAN).orElseThrow().alive())
                .isFalse();
        assertThat(hourSequence.politics().ownerOf(JADE)).isEmpty();
        assertThat(hourSequence.forces().garrisonAt(JADE)).isEmpty();
        assertThat(hourSequence.forces().foreignForce(PHELONIAN, 1)).isEmpty();
    }

    @Test
    @DisplayName(
            "Ground category enforces 3 weapon columns and Status 7 edits units and weapons on founded player colonies")
    void groundCategory3ColumnRuleAndPlanetForceSlotFitting() {
        assertThat(FleetEquipmentTables.attachmentSlots(FleetKind.ARMY, FleetEquipmentCategory.GROUND_UNITS))
                .extracting(spec -> spec.productId().value())
                .containsExactly("laser-cannon", "twin-laser-gun", "missile");
        assertThat(FleetEquipmentTables.planetForceAttachmentSlots(FleetEquipmentCategory.GROUND_UNITS))
                .extracting(spec -> spec.productId().value())
                .containsExactly("laser-cannon", "twin-laser-gun", "missile");

        DefinitionCatalogue catalogue = warCatalogue();
        LocalForce phoenixForce = new LocalForce(
                PHOENIX_3,
                "Phoenix 3 forces",
                UnitCounts.zero(),
                UnitWeapons.zero(),
                10,
                List.of(4, 0, 0, 0, 6, 2, 0, 0, 8, 1, 1, 0, 0));
        TestRig rig = buildRig(
                catalogue,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED, PHOENIX, SystemKnowledge.EXPLORED),
                null,
                null,
                Map.of(
                        new InventionId("trooper"), ResearchKnowledge.DONE,
                        new InventionId("laser-cannon"), ResearchKnowledge.DONE),
                List.of(),
                List.of(new IndexedLocalForce(2L, phoenixForce)),
                List.of(new Politics.Holding(PHOENIX_3, new Politics.Player(), false)),
                List.of(PHOENIX_3),
                defaultFactions(0, 2, 0, 4),
                StoryClockState.empty(),
                Map.of(PHOENIX_3, 40),
                0L,
                new ReunionLcg32(404L));

        assertApplied(rig, new GameCommand.OpenStarMap());
        assertApplied(rig, new GameCommand.SelectBody("phoenix.p3"));
        assertApplied(rig, new GameCommand.OpenColonySurface());
        assertApplied(rig, new GameCommand.OpenPlanetForces());
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.GROUP_COMPOSITION);
        assertThat(active(rig).economy().fleets().activeListMode()).isEqualTo(FleetListMode.LOCAL);
        String forceId = active(rig).economy().fleets().selectedPlanetForceId();
        assertThat(forceId).isEqualTo("2");

        // Add 2 Troopers (category 3 slot 0) and 2 Laser Cannons (category 3 weapon 0).
        assertApplied(rig, new GameCommand.AdjustGroupUnit(forceId, FleetEquipmentCategory.GROUND_UNITS, 0, 2));
        assertApplied(
                rig, new GameCommand.AdjustGroupAttachment(forceId, FleetEquipmentCategory.GROUND_UNITS, 0, 0, 2));

        LocalForceView viewAfterAdd = active(rig).localForces().stream()
                .filter(lf -> lf.id().equals(forceId))
                .findFirst()
                .orElseThrow();
        assertThat(viewAfterAdd.units().get(UnitClass.TROOPER)).isEqualTo(2);
        assertThat(viewAfterAdd.weapons().get(UnitClass.TROOPER)).containsExactly(2, 0, 0, 0);
        assertThat(viewAfterAdd.items().get(4)).isEqualTo(4);
        assertThat(viewAfterAdd.items().get(8)).isEqualTo(6);

        // Removing both Troopers automatically returns clamped attachments to remote planet stock.
        assertApplied(rig, new GameCommand.AdjustGroupUnit(forceId, FleetEquipmentCategory.GROUND_UNITS, 0, -2));
        LocalForceView viewAfterRemove = active(rig).localForces().stream()
                .filter(lf -> lf.id().equals(forceId))
                .findFirst()
                .orElseThrow();
        assertThat(viewAfterRemove.units().get(UnitClass.TROOPER)).isZero();
        assertThat(viewAfterRemove.weapons().get(UnitClass.TROOPER)).containsExactly(0, 0, 0, 0);
        assertThat(viewAfterRemove.items().get(4)).isEqualTo(6);
        assertThat(viewAfterRemove.items().get(8)).isEqualTo(8);

        // Unfounded player holding cannot open Status 7 planet forces.
        assertApplied(rig, new GameCommand.OpenStarMap());
        assertApplied(rig, new GameCommand.SelectBody("amnesty.p2"));
        assertApplied(rig, new GameCommand.OpenColonySurface());
        assertRejected(rig, new GameCommand.OpenPlanetForces());
    }

    @Test
    @DisplayName(
            "Main Computer filters visited systems, orders owned/useful/alien categories, and emits two-row moon entries")
    void mainComputerModesFilteringAndMoonRows() {
        DefinitionCatalogue catalogue = warCatalogue();
        // Known systems: amnesty=1, phoenix=1; unknown system: mirach=0 (must stay omitted from Main Computer!).
        TestRig rig = buildRig(
                catalogue,
                Map.of(
                        AMNESTY,
                        SystemKnowledge.EXPLORED,
                        PHOENIX,
                        SystemKnowledge.EXPLORED,
                        MIRACH,
                        SystemKnowledge.DISCOVERED),
                null,
                null,
                Map.of(),
                List.of(),
                List.of(),
                List.of(
                        new Politics.Holding(JADE, new Politics.Foreign(MORGRUL), true),
                        new Politics.Holding(JADE_M1, new Politics.Foreign(KALL), false),
                        new Politics.Holding(PHOENIX_3, new Politics.Foreign(LISONIAN), true),
                        new Politics.Holding(MIRACH_3, new Politics.Foreign(MORGRUL), true)),
                List.of(),
                List.of(
                        new Politics.Faction(
                                MORGRUL,
                                Optional.of(JADE),
                                true,
                                FactionRelation.HOSTILE,
                                20,
                                Set.of(UnitClass.HUNTER),
                                100_000,
                                IntelligenceReportLevel.NONE),
                        new Politics.Faction(
                                KALL,
                                Optional.of(JADE_M1),
                                true,
                                FactionRelation.ALLIED,
                                20,
                                Set.of(UnitClass.HUNTER),
                                100_000,
                                IntelligenceReportLevel.NONE),
                        new Politics.Faction(
                                LISONIAN,
                                Optional.of(PHOENIX_3),
                                true,
                                FactionRelation.UNCONTACTED,
                                20,
                                Set.of(UnitClass.HUNTER),
                                100_000,
                                IntelligenceReportLevel.NONE)),
                StoryClockState.empty(),
                Map.of(KLLATOO, 40, APOLLO, 15, PHOENIX_1, 20, JADE, 40, PHOENIX_3, 35, MIRACH_3, 50),
                0L,
                new ReunionLcg32(505L),
                List.of(),
                Set.of(KLLATOO, JADE, PHOENIX_3, MIRACH_3),
                Set.of(APOLLO));

        assertApplied(rig, new GameCommand.OpenMainComputer());
        assertThat(active(rig).economy().mainComputer().mode()).isEqualTo(MainComputerMode.OWNED);
        assertThat(active(rig).economy().mainComputer().rows())
                .extracting(MainComputerRowView::bodyId)
                .contains("amnesty.p5")
                .doesNotContain("mirach.p3");

        assertApplied(rig, new GameCommand.SelectMainComputerMode(MainComputerMode.USEFUL));
        List<MainComputerRowView> usefulRows =
                active(rig).economy().mainComputer().rows();
        assertThat(usefulRows)
                .filteredOn(r -> r.bodyId().equals("amnesty.p5.m1"))
                .hasSize(2)
                .extracting(MainComputerRowView::moon)
                .containsExactly(false, true);
        assertThat(usefulRows)
                .filteredOn(r -> r.bodyId().equals("amnesty.p2"))
                .extracting(MainComputerRowView::prefix)
                .containsExactly(LocalisedText.of(TextKey.MAIN_COMPUTER_USEFUL_COLONISABLE));

        assertApplied(rig, new GameCommand.SelectMainComputerMode(MainComputerMode.ALIEN));
        List<MainComputerRowView> alienRows =
                active(rig).economy().mainComputer().rows();
        // Mirach 3 must stay hidden (SystemKnowledge.DISCOVERED); Jade (Enemy), Jade M1 (Friendly 2-row), Phoenix 3
        // (Aliens)
        // appear.
        assertThat(alienRows).noneMatch(r -> r.bodyId().equals("mirach.p3"));
        assertThat(alienRows)
                .filteredOn(r -> r.bodyId().equals("amnesty.p7.m1"))
                .hasSize(2)
                .extracting(MainComputerRowView::prefix, MainComputerRowView::moon)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(
                                LocalisedText.of(TextKey.MAIN_COMPUTER_ALIEN_FRIENDLY), false),
                        org.assertj.core.groups.Tuple.tuple(
                                LocalisedText.of(TextKey.MAIN_COMPUTER_ALIEN_FRIENDLY), true));
        assertThat(alienRows)
                .filteredOn(r -> r.bodyId().equals("amnesty.p7"))
                .extracting(MainComputerRowView::prefix)
                .containsExactly(LocalisedText.of(TextKey.MAIN_COMPUTER_ALIEN_ENEMY));
        assertThat(alienRows)
                .filteredOn(r -> r.bodyId().equals("phoenix.p3"))
                .extracting(MainComputerRowView::prefix)
                .containsExactly(LocalisedText.of(TextKey.MAIN_COMPUTER_ALIEN_PRESENCE));

        assertThatNullPointerException().isThrownBy(() -> new GameCommand.SelectMainComputerMode(null));
    }

    @Test
    @DisplayName(
            "Kall contact triggers line 15 and Talk 5 gift/turn/joint-attack progression, while PendingForeignLaunch overwrites cleanly")
    void kallDiplomacyClocksTalk5GiftAndPendingForeignLaunch() {
        DefinitionCatalogue catalogue = warCatalogue();
        PlayerFleet explorerAtKall = new PlayerFleet(
                "Contact 1",
                FleetKind.ARMY,
                FleetStatus.IN_TRANSIT,
                PHOENIX_3,
                0,
                0,
                1,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(2, 0, 0, 0, 0)),
                FleetCargo.empty());
        List<IndexedForeignForce> foreignForces = List.of(
                new IndexedForeignForce(
                        "kall",
                        1L,
                        new ForeignForce(
                                Optional.of(PHOENIX_3),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                UnitCounts.zero())),
                new IndexedForeignForce(
                        "kall",
                        2L,
                        new ForeignForce(
                                Optional.of(PHOENIX_3),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                UnitCounts.zero())),
                new IndexedForeignForce(
                        "morgrul",
                        1L,
                        new ForeignForce(
                                Optional.of(MIRACH_3),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                UnitCounts.zero())),
                new IndexedForeignForce(
                        "morgrul",
                        2L,
                        new ForeignForce(
                                Optional.of(MIRACH_3),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                UnitCounts.zero())),
                new IndexedForeignForce(
                        "morgrul",
                        3L,
                        new ForeignForce(
                                Optional.of(MIRACH_3),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                UnitCounts.zero())),
                new IndexedForeignForce(
                        "morgrul",
                        4L,
                        new ForeignForce(
                                Optional.of(MIRACH_3),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                UnitCounts.zero())),
                new IndexedForeignForce(
                        "phelonian",
                        1L,
                        new ForeignForce(
                                Optional.of(PHOENIX_5),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                UnitCounts.zero())));

        TestRig rig = buildRig(
                catalogue,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED, PHOENIX, SystemKnowledge.EXPLORED),
                "jack-benson",
                null,
                Map.of(new InventionId("communicator"), ResearchKnowledge.DONE),
                List.of(new IndexedPlayerFleet(1L, explorerAtKall)),
                List.of(),
                List.of(
                        new Politics.Holding(PHOENIX_3, new Politics.Foreign(KALL), true),
                        new Politics.Holding(PHOENIX_5, new Politics.Foreign(PHELONIAN), true),
                        new Politics.Holding(MIRACH_3, new Politics.Foreign(MORGRUL), true)),
                List.of(),
                defaultFactions(0, 2, 0, 4),
                StoryClockState.empty(),
                Map.of(PHOENIX_3, 40),
                0L,
                new ReunionLcg32(606L),
                foreignForces);

        // Hour 1: first contact with Kall -> line 15 -> ACK -> arms kallFirstClockTimer and enters Talk 5!
        advanceHourWaitNoAck(rig);
        PendingNoticeView fcNotice = active(rig).pendingNotice();
        assertThat(fcNotice).isInstanceOf(PendingNoticeView.FirstContact.class);
        assertApplied(rig, new GameCommand.AcknowledgeNotice(noticeIdOf(fcNotice)));

        PendingNoticeView line15 = active(rig).pendingNotice();
        assertThat(line15)
                .isInstanceOfSatisfying(
                        PendingNoticeView.StoryMessageLine.class,
                        msg -> assertThat(msg.lineNumber()).isEqualTo(15));
        assertApplied(rig, new GameCommand.AcknowledgeNotice(noticeIdOf(line15)));

        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.ALIEN_TALK);
        assertThat(active(rig).economy().diplomacy().interaction())
                .isInstanceOfSatisfying(ActiveInteractionView.AlienTalk.class, talk -> {
                    assertThat(talk.talkId()).isEqualTo(5);
                    assertThat(talk.menuNumber()).isEqualTo(1);
                });
        StoryClockState armedKallClocks = rig.lock.supplyLocked(rig.campaign::storyClocks);
        assertThat(armedKallClocks.kallFirstClockTimer()).isBetween(1500, 1999);

        // Drive Talk 5 gift path (q1 -> q2 -> q4 grants Starfighter & 10 starfighter items).
        assertApplied(rig, new GameCommand.AnswerAlienTalk(1));
        assertApplied(rig, new GameCommand.AcknowledgeAlienTalkReply());
        assertApplied(rig, new GameCommand.AnswerAlienTalk(2));
        assertApplied(rig, new GameCommand.AcknowledgeAlienTalkReply());
        assertApplied(rig, new GameCommand.AnswerAlienTalk(4));
        assertApplied(rig, new GameCommand.AcknowledgeAlienTalkReply());

        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(projectById(rig, "starfighter").knowledge()).isEqualTo(ResearchKnowledge.FOR_ANALYSIS);
        assertThat(active(rig).economy().homeItemStock().getOrDefault("starfighter", 0))
                .isGreaterThanOrEqualTo(10);

        // Fast-forward kallFirstClockTimer = 1 -> sets kallFirstClockDone, kallReinforcementSent, kallTurnTimer,
        // retargets Kall
        // F2 to phoenix.p5.
        rig.lock.runLocked(() -> rig.campaign.setTestStoryClocks(
                rig.campaign.storyClocks().toBuilder().kallFirstClockTimer(1).build()));
        advanceAndAckAll(rig);
        StoryClockState afterFirstKallClock = rig.lock.supplyLocked(rig.campaign::storyClocks);
        assertThat(afterFirstKallClock.kallFirstClockDone()).isTrue();
        assertThat(afterFirstKallClock.kallReinforcementSent()).isTrue();
        assertThat(afterFirstKallClock.kallTurnTimer()).isBetween(4000, 4049);
        assertThat(rig.lock.supplyLocked(() -> rig.campaign
                        .forces()
                        .foreignForce(KALL, 2)
                        .orElseThrow()
                        .travel()))
                .isPositive();

        // Fast-forward kallTurnTimer = 1 -> line 24 -> ACK drops Kall relation to 2, eliminates Phelonian, arms
        // kallJointAttackTimer.
        rig.lock.runLocked(() -> rig.campaign.setTestStoryClocks(
                rig.campaign.storyClocks().toBuilder().kallTurnTimer(1).build()));
        advanceHourWaitNoAck(rig);
        PendingNoticeView line24 = active(rig).pendingNotice();
        assertThat(line24)
                .isInstanceOfSatisfying(
                        PendingNoticeView.StoryMessageLine.class,
                        msg -> assertThat(msg.lineNumber()).isEqualTo(24));
        assertApplied(rig, new GameCommand.AcknowledgeNotice(noticeIdOf(line24)));

        StoryClockState afterKallTurn = rig.lock.supplyLocked(rig.campaign::storyClocks);
        assertThat(afterKallTurn.kallTurnDone()).isTrue();
        assertThat(afterKallTurn.kallReinforcementSent()).isFalse();
        assertThat(afterKallTurn.kallJointAttackTimer()).isBetween(300, 349);
        assertThat(active(rig).economy().diplomacy().contactedFactions()).anySatisfy(cf -> {
            if (cf.factionId().equals("kall")) {
                assertThat(cf.relation()).isEqualTo(FactionRelation.HOSTILE);
            }
        });
        assertThat(active(rig).economy().diplomacy().contactedFactions())
                .noneMatch(cf -> cf.factionId().equals("phelonian"));

        // Fast-forward kallJointAttackTimer = 1 -> launches Morgrul F4 & Kall F2 towards Earth (amnesty.p5).
        rig.lock.runLocked(() -> rig.campaign.setTestStoryClocks(
                rig.campaign.storyClocks().toBuilder().kallJointAttackTimer(1).build()));
        advanceAndAckAll(rig);
        Forces forcesAfterJoint = rig.lock.supplyLocked(() -> rig.campaign.forces());
        assertThat(forcesAfterJoint.foreignForce(MORGRUL, 4).orElseThrow().location())
                .contains(HOME);
        assertThat(forcesAfterJoint.foreignForce(KALL, 2).orElseThrow().location())
                .contains(HOME);

        // Replaceable PendingForeignLaunch countdown + overwrite semantics.
        Forces f0 = forcesAfterJoint.scheduleForeignLaunch(MORGRUL, 4, 3, ForeignForceMission.ASSAULT);
        Forces overwritten = f0.scheduleForeignLaunch(KALL, 1, 2, ForeignForceMission.HIGH_ASSAULT);
        assertThat(overwritten.pendingLaunch())
                .isEqualTo(new PendingForeignLaunch.Scheduled(KALL, 1, 2, ForeignForceMission.HIGH_ASSAULT));
    }

    @Test
    @DisplayName(
            "Kall gifted FOR_ANALYSIS units assign to docked Army and local forces while early Turn cancel is overwritten by first clock")
    void forAnalysisGiftAssignsAndEarlyCancelIsOverwrittenByFirstClock() {
        DefinitionCatalogue catalogue = warCatalogue();
        PlayerFleet explorerAtKall = new PlayerFleet(
                "Contact 1",
                FleetKind.ARMY,
                FleetStatus.IN_TRANSIT,
                PHOENIX_3,
                0,
                0,
                1,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(2, 0, 0, 0, 0)),
                FleetCargo.empty());
        PlayerFleet dockedHome = new PlayerFleet(
                "Home Strike",
                FleetKind.ARMY,
                FleetStatus.DOCKED,
                HOME,
                0,
                0,
                0,
                FleetComposition.empty(),
                FleetCargo.empty());
        List<IndexedForeignForce> foreignForces = List.of(
                new IndexedForeignForce(
                        "kall",
                        1L,
                        new ForeignForce(
                                Optional.of(PHOENIX_3),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                UnitCounts.zero())),
                new IndexedForeignForce(
                        "kall",
                        2L,
                        new ForeignForce(
                                Optional.of(PHOENIX_3),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                UnitCounts.zero())),
                new IndexedForeignForce(
                        "phelonian",
                        1L,
                        new ForeignForce(
                                Optional.of(PHOENIX_5),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                UnitCounts.zero())));

        TestRig rig = buildRig(
                catalogue,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED, PHOENIX, SystemKnowledge.EXPLORED),
                "jack-benson",
                null,
                Map.of(new InventionId("communicator"), ResearchKnowledge.DONE),
                List.of(new IndexedPlayerFleet(1L, explorerAtKall), new IndexedPlayerFleet(2L, dockedHome)),
                List.of(),
                List.of(
                        new Politics.Holding(PHOENIX_3, new Politics.Foreign(KALL), true),
                        new Politics.Holding(PHOENIX_5, new Politics.Foreign(PHELONIAN), true)),
                List.of(),
                defaultFactions(0, 2, 0, 4),
                StoryClockState.empty(),
                Map.of(PHOENIX_3, 40),
                0L,
                new ReunionLcg32(616L),
                foreignForces);

        advanceHourWaitNoAck(rig);
        assertApplied(
                rig, new GameCommand.AcknowledgeNotice(noticeIdOf(active(rig).pendingNotice())));
        assertApplied(
                rig, new GameCommand.AcknowledgeNotice(noticeIdOf(active(rig).pendingNotice())));
        assertApplied(rig, new GameCommand.AnswerAlienTalk(1));
        assertApplied(rig, new GameCommand.AcknowledgeAlienTalkReply());
        assertApplied(rig, new GameCommand.AnswerAlienTalk(2));
        assertApplied(rig, new GameCommand.AcknowledgeAlienTalkReply());
        assertApplied(rig, new GameCommand.AnswerAlienTalk(4));
        assertApplied(rig, new GameCommand.AcknowledgeAlienTalkReply());

        // Starfighter is in FOR_ANALYSIS (not DONE) with 10 stock; mobile and home local assignments must succeed!
        assertThat(projectById(rig, "starfighter").knowledge()).isEqualTo(ResearchKnowledge.FOR_ANALYSIS);
        assertApplied(rig, new GameCommand.OpenShipInfo());
        assertApplied(rig, new GameCommand.OpenFleetControl());
        assertApplied(rig, new GameCommand.SelectFleetGroup("2"));
        assertApplied(rig, new GameCommand.OpenGroupComposition(false));
        assertApplied(rig, new GameCommand.AdjustGroupUnit("2", FleetEquipmentCategory.SPACE_SHIPS, 1, 2));
        assertThat(submit(rig, new GameCommand.AdjustGroupUnit("2", FleetEquipmentCategory.SPACE_SHIPS, 0, 1)))
                .isInstanceOfSatisfying(
                        CommandDispatchResult.Rejected.class,
                        rej -> assertThat(rej.reason()).isEqualTo(RejectionReason.WRONG_PHASE));
        assertApplied(rig, new GameCommand.ReturnToCommandRoom());
        assertApplied(rig, new GameCommand.OpenColonySurface());
        assertApplied(rig, new GameCommand.OpenPlanetForces());
        String localId = active(rig).economy().fleets().selectedPlanetForceId();
        assertApplied(rig, new GameCommand.AdjustGroupUnit(localId, FleetEquipmentCategory.SPACE_SHIPS, 1, 1));
        assertThat(active(rig).economy().homeItemStock().getOrDefault("starfighter", 0))
                .isEqualTo(7);

        // Early q2 cancellation before kallFirstClock expires is overwritten by kallFirstClockTimer == 0!
        assertApplied(rig, new GameCommand.ReturnToCommandRoom());
        rig.lock.runLocked(() -> rig.campaign.setTestStoryClocks(rig.campaign.storyClocks().toBuilder()
                .kallTurnCancelled(true)
                .kallFirstClockTimer(1)
                .build()));
        advanceAndAckAll(rig);
        StoryClockState afterFirstClock = rig.lock.supplyLocked(rig.campaign::storyClocks);
        assertThat(afterFirstClock.kallFirstClockDone()).isTrue();
        assertThat(afterFirstClock.kallTurnTimer()).isBetween(4000, 4049);

        rig.lock.runLocked(() -> rig.campaign.setTestStoryClocks(
                afterFirstClock.toBuilder().kallTurnTimer(1).build()));
        advanceHourWaitNoAck(rig);
        assertThat(active(rig).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.StoryMessageLine.class,
                        msg -> assertThat(msg.lineNumber()).isEqualTo(24));
        assertApplied(
                rig, new GameCommand.AcknowledgeNotice(noticeIdOf(active(rig).pendingNotice())));
        assertThat(rig.lock.supplyLocked(rig.campaign::storyClocks).kallTurnDone())
                .isTrue();
    }

    @Test
    @DisplayName("SPACE_COMBAT entry via manual attack or foreign alert writes the rolling AUTOSAVE candidate slot")
    void spaceCombatEntryWritesRollingAutosaveCandidate() {
        DefinitionCatalogue catalogue = warCatalogue();
        PlayerFleet armyAtJade = new PlayerFleet(
                "Strike 1",
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                JADE,
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(4, 0, 0, 0, 0)),
                FleetCargo.empty());
        List<IndexedForeignForce> foreign = List.of(new IndexedForeignForce(
                "morgrul",
                1L,
                new ForeignForce(
                        Optional.of(JADE),
                        ForeignForceMission.ASSAULT,
                        ForeignForceActivity.STATIONED,
                        ForeignForceMission.ASSAULT,
                        0,
                        1,
                        unitCounts(UnitClass.HUNTER, 4))));

        TestRig manualRig = buildRig(
                catalogue,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED),
                null,
                "kyle-douglas",
                Map.of(),
                List.of(new IndexedPlayerFleet(1L, armyAtJade)),
                List.of(),
                List.of(new Politics.Holding(JADE, new Politics.Foreign(MORGRUL), true)),
                List.of(),
                defaultFactions(0, 2, 6, 4),
                StoryClockState.empty(),
                Map.of(JADE, 45),
                0L,
                new ReunionLcg32(901L),
                foreign);
        assertThat(manualRig.saves.read(new SaveSlot.RollingSlot(), catalogue))
                .isInstanceOf(SaveStorage.LoadResult.Failed.class);
        assertApplied(manualRig, new GameCommand.OpenStarMap());
        assertApplied(manualRig, new GameCommand.InitiateSpaceAttack("amnesty.p7", "morgrul", 1));
        assertThat(manualRig.saves.read(new SaveSlot.RollingSlot(), catalogue))
                .isInstanceOf(SaveStorage.LoadResult.Loaded.class);

        List<IndexedForeignForce> incoming = List.of(new IndexedForeignForce(
                "morgrul",
                1L,
                new ForeignForce(
                        Optional.of(JADE),
                        ForeignForceMission.ASSAULT,
                        ForeignForceActivity.IN_TRANSIT,
                        ForeignForceMission.ASSAULT,
                        1,
                        1,
                        unitCounts(UnitClass.HUNTER, 4))));
        TestRig defensiveRig = buildRig(
                catalogue,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED),
                null,
                "kyle-douglas",
                Map.of(),
                List.of(new IndexedPlayerFleet(1L, armyAtJade)),
                List.of(),
                List.of(new Politics.Holding(JADE, new Politics.Foreign(MORGRUL), true)),
                List.of(),
                defaultFactions(0, 2, 6, 4),
                StoryClockState.empty(),
                Map.of(JADE, 45),
                0L,
                new ReunionLcg32(902L),
                incoming);
        advanceHourWaitNoAck(defensiveRig);
        assertThat(defensiveRig.saves.read(new SaveSlot.RollingSlot(), catalogue))
                .isInstanceOf(SaveStorage.LoadResult.Failed.class);
        assertApplied(
                defensiveRig,
                new GameCommand.AcknowledgeNotice(
                        noticeIdOf(active(defensiveRig).pendingNotice())));
        assertApplied(
                defensiveRig,
                new GameCommand.AcknowledgeNotice(
                        noticeIdOf(active(defensiveRig).pendingNotice())));
        assertThat(screenOf(defensiveRig)).isEqualTo(NavigationScreen.SPACE_COMBAT);
        assertThat(defensiveRig.saves.read(new SaveSlot.RollingSlot(), catalogue))
                .isInstanceOf(SaveStorage.LoadResult.Loaded.class);
    }

    @Test
    @DisplayName(
            "PendingSpaceEncounter preserves exact moon battleBodyId and raceMissionHigh across ground assault and foreign raids")
    void spaceCombatPreservesExactMoonBodyAndRaceMissionHigh() {
        DefinitionCatalogue catalogue = warCatalogue();
        PlayerFleet armyAtJadeMoon = new PlayerFleet(
                "Moon Strike",
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                JADE_M1,
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(4, 0, 0, 0, 0)),
                FleetCargo.empty());
        TestRig offensiveMoonRig = buildRig(
                catalogue,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED),
                null,
                "kyle-douglas",
                Map.of(),
                List.of(new IndexedPlayerFleet(1L, armyAtJadeMoon)),
                List.of(),
                List.of(
                        new Politics.Holding(JADE, new Politics.Foreign(MORGRUL), true),
                        new Politics.Holding(JADE_M1, new Politics.Foreign(MORGRUL), false)),
                List.of(),
                defaultFactions(0, 2, 6, 4),
                StoryClockState.empty(),
                Map.of(JADE, 45, JADE_M1, 45),
                0L,
                new ReunionLcg32(903L),
                List.of(new IndexedForeignForce(
                        "morgrul",
                        1L,
                        new ForeignForce(
                                Optional.of(JADE),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                unitCounts(UnitClass.HUNTER, 2)))));
        assertApplied(offensiveMoonRig, new GameCommand.OpenStarMap());
        assertApplied(offensiveMoonRig, new GameCommand.InitiateGroundAssault("1", "amnesty.p7.m1"));
        var offView = active(offensiveMoonRig).economy().spaceCombat().pendingEncounter();
        assertThat(offView.battlePlanetId()).isEqualTo("amnesty.p7");
        assertThat(offView.battleBodyId()).isEqualTo("amnesty.p7.m1");
        assertThat(offView.groundMode()).isTrue();
        assertThat(offView.raceMissionHigh()).isFalse();

        // Arriving Morgrul raid (nextMission=3) against player-owned moon Apollo preserves battleBodyId and
        // raceMissionHigh=true.
        PlayerFleet armyAtHome = new PlayerFleet(
                "Home Guard",
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                HOME,
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(3, 0, 0, 0, 0)),
                FleetCargo.empty());
        TestRig raidRig = buildRig(
                catalogue,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED),
                null,
                "kyle-douglas",
                Map.of(),
                List.of(new IndexedPlayerFleet(1L, armyAtHome)),
                List.of(),
                List.of(new Politics.Holding(APOLLO, new Politics.Player(), false)),
                List.of(APOLLO),
                defaultFactions(0, 2, 6, 4),
                StoryClockState.empty(),
                Map.of(APOLLO, 45),
                0L,
                new ReunionLcg32(904L),
                List.of(new IndexedForeignForce(
                        "morgrul",
                        1L,
                        new ForeignForce(
                                Optional.of(APOLLO),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.IN_TRANSIT,
                                ForeignForceMission.HIGH_SPACE_ATTACK,
                                1,
                                1,
                                unitCounts(UnitClass.HUNTER, 5)))));
        advanceHourWaitNoAck(raidRig);
        assertThat(active(raidRig).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.CampaignAlert.class,
                        a -> assertThat(a.kind()).isEqualTo("FOREIGN_ATTACK"));
        assertApplied(
                raidRig,
                new GameCommand.AcknowledgeNotice(noticeIdOf(active(raidRig).pendingNotice())));
        assertThat(screenOf(raidRig)).isEqualTo(NavigationScreen.SPACE_COMBAT);
        var raidView = active(raidRig).economy().spaceCombat().pendingEncounter();
        assertThat(raidView.battlePlanetId()).isEqualTo("amnesty.p5");
        assertThat(raidView.battleBodyId()).isEqualTo("amnesty.p5.m1");
        assertThat(raidView.groundMode()).isFalse();
        assertThat(raidView.raceMissionHigh()).isTrue();
    }

    @Test
    @DisplayName(
            "Jade colonisation defers Radio offer, debit, and local force creation until line 13 ACK, and Morgrul wave 2/3 clocks chain morgrulWave3FollowUp")
    void jadeRadioDeferredAckAndLateMorgrulWaves() {
        DefinitionCatalogue catalogue = warCatalogue();
        List<IndexedForeignForce> morgrulF3 = List.of(new IndexedForeignForce(
                "morgrul",
                3L,
                new ForeignForce(
                        Optional.of(MIRACH_3),
                        ForeignForceMission.ASSAULT,
                        ForeignForceActivity.STATIONED,
                        ForeignForceMission.NONE,
                        0,
                        0,
                        UnitCounts.zero())));
        StoryClockState initialClocks =
                StoryClockState.builder().morgrulAttack2Timer(1).build();
        TestRig rig = buildRig(
                catalogue,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED, PHOENIX, SystemKnowledge.EXPLORED),
                null,
                null,
                Map.of(new InventionId("control-centre"), ResearchKnowledge.DONE),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                defaultFactions(0, 2, 0, 4),
                initialClocks,
                Map.of(JADE, 40),
                500_000L,
                new ReunionLcg32(707L),
                morgrulF3,
                Set.of(JADE),
                Set.of());

        assertApplied(rig, new GameCommand.OpenStarMap());
        assertApplied(rig, new GameCommand.SelectBody("amnesty.p7"));
        assertApplied(rig, new GameCommand.OpenColonisation("amnesty.p7"));
        long creditsBefore = active(rig).resources().credits();
        assertApplied(rig, new GameCommand.ConfirmColonisation());

        PendingNoticeView line13 = active(rig).pendingNotice();
        assertThat(line13)
                .isInstanceOfSatisfying(
                        PendingNoticeView.StoryMessageLine.class,
                        msg -> assertThat(msg.lineNumber()).isEqualTo(13));
        // Before acknowledging line 13: credits untouched, radio still UNKNOWN, Jade local force absent.
        assertThat(active(rig).resources().credits()).isEqualTo(creditsBefore);
        assertThat(projectById(rig, "radio").knowledge()).isEqualTo(ResearchKnowledge.UNKNOWN);
        assertThat(active(rig).localForces()).noneMatch(lf -> lf.bodyId().equals("amnesty.p7"));

        assertApplied(rig, new GameCommand.AcknowledgeNotice(noticeIdOf(line13)));
        assertThat(active(rig).resources().credits()).isLessThan(creditsBefore);
        assertThat(projectById(rig, "radio").knowledge()).isEqualTo(ResearchKnowledge.FOR_ANALYSIS);
        assertThat(active(rig).localForces()).anyMatch(lf -> lf.bodyId().equals("amnesty.p7"));

        // Morgrul wave 2 expiry opens morgrulAttack2Open and arms morgrulAttack3Timer + driftingShipTimer.
        advanceAndAckAll(rig);
        StoryClockState afterWave2 = rig.lock.supplyLocked(rig.campaign::storyClocks);
        assertThat(afterWave2.morgrulAttack2Open()).isTrue();
        assertThat(afterWave2.morgrulAttack3Timer()).isBetween(1100, 1149);
        assertThat(afterWave2.driftingShipTimer()).isBetween(100, 119);

        // Fast-forward morgrulAttack3Timer -> opens morgrulAttack3Open and arms morgrulWave3FollowUpTimer.
        rig.lock.runLocked(() -> rig.campaign.setTestStoryClocks(
                rig.campaign.storyClocks().toBuilder().morgrulAttack3Timer(1).build()));
        advanceAndAckAll(rig);
        StoryClockState afterWave3 = rig.lock.supplyLocked(rig.campaign::storyClocks);
        assertThat(afterWave3.morgrulAttack3Done()).isTrue();
        assertThat(afterWave3.morgrulAttack3Open()).isTrue();
        assertThat(afterWave3.morgrulWave3FollowUpTimer()).isBetween(50, 99);

        // Fast-forward morgrulWave3FollowUpTimer = 1 -> emits line 20.
        rig.lock.runLocked(() -> rig.campaign.setTestStoryClocks(rig.campaign.storyClocks().toBuilder()
                .morgrulWave3FollowUpTimer(1)
                .build()));
        advanceHourWaitNoAck(rig);
        assertThat(active(rig).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.StoryMessageLine.class,
                        msg -> assertThat(msg.lineNumber()).isEqualTo(20));
    }

    @Test
    @DisplayName(
            "InitiateSpaceAttack, InitiateGroundAssault, and foreign attack arrival enforce fresh guards and stage SPACE_COMBAT")
    void attackValidationGuardsAndForeignAttackStaging() {
        DefinitionCatalogue catalogue = warCatalogue();
        PlayerFleet armyAtJade = new PlayerFleet(
                "Strike 1",
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                JADE,
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(5, 0, 0, 0, 0)),
                FleetCargo.empty());
        List<IndexedForeignForce> foreignForces = List.of(
                new IndexedForeignForce(
                        "kall",
                        1L,
                        new ForeignForce(
                                Optional.of(JADE),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                UnitCounts.zero())),
                new IndexedForeignForce(
                        "morgrul",
                        1L,
                        new ForeignForce(
                                Optional.of(JADE),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.ASSAULT,
                                0,
                                1,
                                unitCounts(UnitClass.HUNTER, 6))));

        // Ground Assault rejects infoLevel < 40 (fresh check!) and Fighter Grade < 2.
        TestRig weakRig = buildRig(
                catalogue,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED, PHOENIX, SystemKnowledge.EXPLORED),
                null,
                "michael-james",
                Map.of(),
                List.of(new IndexedPlayerFleet(1L, armyAtJade)),
                List.of(),
                List.of(new Politics.Holding(JADE, new Politics.Foreign(MORGRUL), true)),
                List.of(),
                defaultFactions(0, 4, 6, 4),
                StoryClockState.empty(),
                Map.of(JADE, 39),
                0L,
                new ReunionLcg32(808L),
                foreignForces);
        assertApplied(weakRig, new GameCommand.OpenStarMap());
        assertThat(submit(weakRig, new GameCommand.InitiateSpaceAttack("amnesty.p7", "kall", 1)))
                .isInstanceOfSatisfying(
                        CommandDispatchResult.Rejected.class,
                        rej -> assertThat(rej.reason()).isEqualTo(RejectionReason.ASSAULT_NOT_AUTHORISED));
        assertThat(submit(weakRig, new GameCommand.InitiateGroundAssault("1", "amnesty.p7")))
                .isInstanceOfSatisfying(
                        CommandDispatchResult.Rejected.class,
                        rej -> assertThat(rej.reason()).isEqualTo(RejectionReason.ASSAULT_NOT_AUTHORISED));

        TestRig grade1Rig = buildRig(
                catalogue,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED, PHOENIX, SystemKnowledge.EXPLORED),
                null,
                "michael-james",
                Map.of(),
                List.of(new IndexedPlayerFleet(1L, armyAtJade)),
                List.of(),
                List.of(new Politics.Holding(JADE, new Politics.Foreign(MORGRUL), true)),
                List.of(),
                defaultFactions(0, 4, 6, 4),
                StoryClockState.empty(),
                Map.of(JADE, 45),
                0L,
                new ReunionLcg32(808L),
                foreignForces);
        assertApplied(grade1Rig, new GameCommand.OpenStarMap());
        assertThat(submit(grade1Rig, new GameCommand.InitiateGroundAssault("1", "amnesty.p7")))
                .isInstanceOfSatisfying(
                        CommandDispatchResult.Rejected.class,
                        rej -> assertThat(rej.reason()).isEqualTo(RejectionReason.FIGHTER_UNSKILLED_FOR_GROUND));

        // Grade 2 fighter + infoLevel 45 permits Ground Assault and sets faction hostile relation 2.
        TestRig strongRig = buildRig(
                catalogue,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED, PHOENIX, SystemKnowledge.EXPLORED),
                null,
                "kyle-douglas",
                Map.of(),
                List.of(new IndexedPlayerFleet(1L, armyAtJade)),
                List.of(),
                List.of(new Politics.Holding(JADE, new Politics.Foreign(MORGRUL), true)),
                List.of(),
                defaultFactions(0, 4, 6, 4),
                StoryClockState.empty(),
                Map.of(JADE, 45),
                0L,
                new ReunionLcg32(809L),
                foreignForces);
        assertApplied(strongRig, new GameCommand.OpenStarMap());
        assertApplied(strongRig, new GameCommand.InitiateGroundAssault("1", "amnesty.p7"));
        assertThat(screenOf(strongRig)).isEqualTo(NavigationScreen.SPACE_COMBAT);
        assertThat(active(strongRig).economy().spaceCombat().pendingEncounter().groundMode())
                .isTrue();
        assertThat(active(strongRig).economy().spaceCombat().pendingEncounter().attackerFactionId())
                .isEqualTo("humans");

        // Foreign attack arrival emits ENEMY_APPROACHING (when relation=2) & FOREIGN_ATTACK -> ACK enters SPACE_COMBAT!
        List<IndexedForeignForce> arrivingForce = List.of(new IndexedForeignForce(
                "morgrul",
                1L,
                new ForeignForce(
                        Optional.of(JADE),
                        ForeignForceMission.ASSAULT,
                        ForeignForceActivity.IN_TRANSIT,
                        ForeignForceMission.ASSAULT,
                        1,
                        1,
                        unitCounts(UnitClass.HUNTER, 6))));
        TestRig incomingRig = buildRig(
                catalogue,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED, PHOENIX, SystemKnowledge.EXPLORED),
                null,
                "kyle-douglas",
                Map.of(),
                List.of(new IndexedPlayerFleet(1L, armyAtJade)),
                List.of(),
                List.of(new Politics.Holding(JADE, new Politics.Foreign(MORGRUL), true)),
                List.of(),
                defaultFactions(0, 2, 6, 4),
                StoryClockState.empty(),
                Map.of(JADE, 45),
                0L,
                new ReunionLcg32(810L),
                arrivingForce);
        advanceHourWaitNoAck(incomingRig);
        PendingNoticeView firstAlert = active(incomingRig).pendingNotice();
        assertThat(firstAlert)
                .isInstanceOfSatisfying(
                        PendingNoticeView.CampaignAlert.class,
                        a -> assertThat(a.kind()).isEqualTo("ENEMY_APPROACHING"));
        assertApplied(incomingRig, new GameCommand.AcknowledgeNotice(noticeIdOf(firstAlert)));

        PendingNoticeView attackAlert = active(incomingRig).pendingNotice();
        assertThat(attackAlert)
                .isInstanceOfSatisfying(
                        PendingNoticeView.CampaignAlert.class,
                        a -> assertThat(a.kind()).isEqualTo("FOREIGN_ATTACK"));
        assertApplied(incomingRig, new GameCommand.AcknowledgeNotice(noticeIdOf(attackAlert)));
        assertThat(screenOf(incomingRig)).isEqualTo(NavigationScreen.SPACE_COMBAT);
        assertThat(active(incomingRig)
                        .economy()
                        .spaceCombat()
                        .pendingEncounter()
                        .attackerFactionId())
                .isEqualTo("morgrul");
    }

    @Test
    @DisplayName(
            "In-transit player Army fleet targeting a non-colony body does not trigger an empty FOREIGN_ATTACK defence battle")
    void inTransitPlayerArmyDoesNotTriggerEmptyDefenceEncounter() {
        DefinitionCatalogue catalogue = warCatalogue();
        PlayerFleet inTransitArmy = new PlayerFleet(
                "Inbound Strike",
                FleetKind.ARMY,
                FleetStatus.IN_TRANSIT,
                JADE,
                0,
                0,
                20,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(5, 0, 0, 0, 0)),
                FleetCargo.empty());
        List<IndexedForeignForce> arrivingForce = List.of(new IndexedForeignForce(
                "morgrul",
                1L,
                new ForeignForce(
                        Optional.of(JADE),
                        ForeignForceMission.ASSAULT,
                        ForeignForceActivity.IN_TRANSIT,
                        ForeignForceMission.ASSAULT,
                        1,
                        1,
                        unitCounts(UnitClass.HUNTER, 6))));
        TestRig rig = buildRig(
                catalogue,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED, PHOENIX, SystemKnowledge.EXPLORED),
                null,
                "kyle-douglas",
                Map.of(),
                List.of(new IndexedPlayerFleet(1L, inTransitArmy)),
                List.of(),
                List.of(new Politics.Holding(JADE, new Politics.Foreign(MORGRUL), true)),
                List.of(),
                defaultFactions(0, 2, 6, 4),
                StoryClockState.empty(),
                Map.of(JADE, 45),
                0L,
                new ReunionLcg32(811L),
                arrivingForce);
        advanceHourWaitNoAck(rig);
        if (active(rig).pendingNotice() instanceof PendingNoticeView.CampaignAlert alert
                && "ENEMY_APPROACHING".equals(alert.kind())) {
            assertApplied(rig, new GameCommand.AcknowledgeNotice(alert.noticeId()));
        }
        assertThat(active(rig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(screenOf(rig)).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(active(rig).economy().spaceCombat().pendingEncounter().active())
                .isFalse();
    }

    @Test
    @DisplayName(
            "SpaceEncounterCollector attributes player mobile/local forces, allied/hostile foreign forces, independent planet/moon garrisons, and MAX_SHIPS_PER_SIDE cap")
    void spaceEncounterCollectorAttributionAndMoonGarrisons() {
        DefinitionCatalogue catalogue = warCatalogue();
        PlayerFleet mobile = new PlayerFleet(
                "Mobile",
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                JADE,
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(4, 2, 0, 0, 0)),
                FleetCargo.empty());
        LocalForce local = new LocalForce(
                JADE,
                "Jade forces",
                unitCounts(UnitClass.STARFIGHTER, 3),
                unitWeapons(UnitClass.STARFIGHTER, List.of(3, 0, 0, 0)),
                10,
                List.of(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0));
        Forces forces = CoreForceBuilders.forces(
                List.of(new IndexedPlayerFleet(1L, mobile)),
                List.of(new IndexedLocalForce(1L, local)),
                List.of(
                        new Garrison(JADE, unitCounts(UnitClass.HUNTER, 5)),
                        new Garrison(JADE_M1, unitCounts(UnitClass.CRUISER, 505))),
                List.of(
                        new IndexedForeignForce(
                                "kall",
                                1L,
                                new ForeignForce(
                                        Optional.of(JADE),
                                        ForeignForceMission.ASSAULT,
                                        ForeignForceActivity.STATIONED,
                                        ForeignForceMission.NONE,
                                        0,
                                        0,
                                        unitCounts(UnitClass.DESTROYER, 2))),
                        new IndexedForeignForce(
                                "morgrul",
                                1L,
                                new ForeignForce(
                                        Optional.of(JADE),
                                        ForeignForceMission.ASSAULT,
                                        ForeignForceActivity.STATIONED,
                                        ForeignForceMission.NONE,
                                        0,
                                        0,
                                        unitCounts(UnitClass.HUNTER, 4)))),
                1L,
                Map.of("kall", 1L, "morgrul", 1L),
                1L,
                true,
                List.of(true, true, true, true),
                new PendingForeignLaunch.None());
        Politics politics = new Politics(
                List.of(
                        new Politics.Holding(JADE, new Politics.Foreign(MORGRUL), true),
                        new Politics.Holding(JADE_M1, new Politics.Foreign(MORGRUL), false)),
                defaultFactions(0, 2, 6, 4));

        SpaceEncounterRoster roster = SpaceEncounterCollector.collect(catalogue, politics, forces, JADE, 100);
        assertThat(roster.battlePlanet()).isEqualTo(JADE);
        // Attackers = 4 mobile + 3 local + 2 allied Kall = 9.
        assertThat(roster.attackerShipCount()).isEqualTo(9);
        // Defenders capped cleanly at MAX_SHIPS_PER_SIDE (500): 4 Morgrul force + 5 planet garrison + 491 moon garrison
        // = 500!
        assertThat(roster.defenderShipCount()).isEqualTo(SpaceEncounterRoster.MAX_SHIPS_PER_SIDE);
        assertThat(roster.groups())
                .anyMatch(g -> g.side() == BattleSide.ATTACKER && g.source() instanceof SourceRef.PlayerMobileFleet)
                .anyMatch(g -> g.side() == BattleSide.ATTACKER && g.source() instanceof SourceRef.PlayerLocalForce)
                .anyMatch(g -> g.side() == BattleSide.ATTACKER
                        && g.source() instanceof SourceRef.ForeignForceRef(var _, var fid)
                        && KALL.equals(fid))
                .anyMatch(g -> g.side() == BattleSide.DEFENDER
                        && g.source() instanceof SourceRef.BodyGarrison(var body, var _)
                        && JADE.equals(body)
                        && g.count() == 5)
                .anyMatch(g -> g.side() == BattleSide.DEFENDER
                        && g.source() instanceof SourceRef.BodyGarrison(var body, var _)
                        && JADE_M1.equals(body)
                        && g.count() == 491);
    }

    @Test
    @DisplayName(
            "Defensive space encounter collects same-hour arriving hostile force on combat entry without phantom losses")
    void defensiveSpaceEncounterCollectsSameHourArrivingHostileForceOnScreenEntry() {
        DefinitionCatalogue catalogue = warCatalogue();

        // Armed battle sub-case: morgrul#4 triggers a defensive attack while kall#2 arrives at HOME in the same hour.
        PlayerFleet armedHomeGuard = new PlayerFleet(
                "Home Guard",
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                HOME,
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(40, 0, 0, 40, 0)),
                FleetCargo.empty());
        TestRig armedRig = buildSameHourArrivalRig(catalogue, armedHomeGuard, new ReunionLcg32(1201L));

        advanceHourWaitNoAck(armedRig);
        PendingNoticeView morgrulAlert = active(armedRig).pendingNotice();
        assertThat(morgrulAlert).isInstanceOfSatisfying(PendingNoticeView.CampaignAlert.class, alert -> {
            assertThat(alert.kind()).isEqualTo("FOREIGN_ATTACK");
            assertThat(alert.factionId()).isEqualTo("morgrul");
        });
        assertApplied(armedRig, new GameCommand.AcknowledgeNotice(noticeIdOf(morgrulAlert)));

        PendingNoticeView kallAlert = active(armedRig).pendingNotice();
        assertThat(kallAlert).isInstanceOfSatisfying(PendingNoticeView.CampaignAlert.class, alert -> {
            assertThat(alert.kind()).isEqualTo("ENEMY_APPROACHING");
            assertThat(alert.factionId()).isEqualTo("kall");
        });
        assertApplied(armedRig, new GameCommand.AcknowledgeNotice(noticeIdOf(kallAlert)));

        assertThat(screenOf(armedRig)).isEqualTo(NavigationScreen.SPACE_COMBAT);
        PendingSpaceEncounterView armedEncounter =
                active(armedRig).economy().spaceCombat().pendingEncounter();
        assertThat(armedEncounter.battlePlanetId()).isEqualTo("amnesty.p5");
        assertThat(armedEncounter.attackerFactionId()).isEqualTo("morgrul");
        assertThat(armedEncounter.fighterGrade()).isEqualTo(2);
        assertThat(armedEncounter.defenderShipCount()).isEqualTo(65);
        assertThat(armedEncounter.groups())
                .anyMatch(g -> g.side() == BattleSide.DEFENDER
                        && g.sourceKind() == SpaceEncounterSourceKind.FOREIGN_FORCE
                        && g.sourceId().equals("morgrul#4")
                        && g.unitClass() == UnitClass.HUNTER
                        && g.count() == 40)
                .anyMatch(g -> g.side() == BattleSide.DEFENDER
                        && g.sourceKind() == SpaceEncounterSourceKind.FOREIGN_FORCE
                        && g.sourceId().equals("kall#2")
                        && g.unitClass() == UnitClass.HUNTER
                        && g.count() == 25);

        int steps = 0;
        while (screenOf(armedRig) == NavigationScreen.SPACE_COMBAT && steps < 5000) {
            assertApplied(armedRig, new GameCommand.StepSpaceCombat(4));
            steps++;
        }
        assertThat(screenOf(armedRig)).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);

        SpaceCombatResultView armedResult =
                active(armedRig).economy().spaceCombat().result();
        int armedHostileLoss =
                armedResult.hostileLosses().stream().mapToInt(Integer::intValue).sum();
        assertThat(armedHostileLoss).isGreaterThan(0).isLessThanOrEqualTo(65);

        Forces armedPostBattleForces = armedRig.lock.supplyLocked(armedRig.campaign::forces);
        int morgrulAfter = foreignHunterCount(armedPostBattleForces, MORGRUL, 1);
        int kallAfter = foreignHunterCount(armedPostBattleForces, KALL, 1);
        assertThat(morgrulAfter).isBetween(0, 40);
        assertThat(kallAfter).isBetween(0, 25);
        assertThat(morgrulAfter + kallAfter + armedHostileLoss).isEqualTo(65);

        assertApplied(armedRig, new GameCommand.EndSpaceBattle(armedResult.battleId(), armedResult.resultId()));
        assertThat(screenOf(armedRig)).isEqualTo(NavigationScreen.COMMAND_ROOM);

        // Retreat sub-case: unarmed defenders deal zero damage, so retreating must book zero phantom losses on kall#2.
        PlayerFleet unarmedHomeGuard = new PlayerFleet(
                "Unarmed Guard",
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                HOME,
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(40, 0, 0, 0, 0)),
                FleetCargo.empty());
        TestRig retreatRig = buildSameHourArrivalRig(catalogue, unarmedHomeGuard, new ReunionLcg32(1202L));

        advanceHourWaitNoAck(retreatRig);
        PendingNoticeView firstAlert = active(retreatRig).pendingNotice();
        assertThat(firstAlert).isInstanceOfSatisfying(PendingNoticeView.CampaignAlert.class, alert -> {
            assertThat(alert.kind()).isEqualTo("FOREIGN_ATTACK");
            assertThat(alert.factionId()).isEqualTo("morgrul");
        });
        assertApplied(retreatRig, new GameCommand.AcknowledgeNotice(noticeIdOf(firstAlert)));

        PendingNoticeView secondAlert = active(retreatRig).pendingNotice();
        assertThat(secondAlert).isInstanceOfSatisfying(PendingNoticeView.CampaignAlert.class, alert -> {
            assertThat(alert.kind()).isEqualTo("ENEMY_APPROACHING");
            assertThat(alert.factionId()).isEqualTo("kall");
        });
        assertApplied(retreatRig, new GameCommand.AcknowledgeNotice(noticeIdOf(secondAlert)));

        assertThat(screenOf(retreatRig)).isEqualTo(NavigationScreen.SPACE_COMBAT);
        PendingSpaceEncounterView retreatEncounter =
                active(retreatRig).economy().spaceCombat().pendingEncounter();
        assertThat(retreatEncounter.defenderShipCount()).isEqualTo(65);
        assertApplied(retreatRig, new GameCommand.RetreatFromSpaceCombat());
        assertThat(screenOf(retreatRig)).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);

        SpaceCombatResultView retreatResult =
                active(retreatRig).economy().spaceCombat().result();
        assertThat(retreatResult.retreated()).isTrue();
        int retreatHostileLoss = retreatResult.hostileLosses().stream()
                .mapToInt(Integer::intValue)
                .sum();
        assertThat(retreatHostileLoss).isZero();

        Forces retreatPostBattleForces = retreatRig.lock.supplyLocked(retreatRig.campaign::forces);
        assertThat(foreignHunterCount(retreatPostBattleForces, MORGRUL, 1)).isEqualTo(40);
        assertThat(foreignHunterCount(retreatPostBattleForces, KALL, 1)).isEqualTo(25);

        assertApplied(retreatRig, new GameCommand.EndSpaceBattle(retreatResult.battleId(), retreatResult.resultId()));
        assertThat(screenOf(retreatRig)).isEqualTo(NavigationScreen.COMMAND_ROOM);
    }

    @Test
    @DisplayName(
            "Back-to-back same-hour defensive attacks re-collect live post-battle forces while ordinary defensive and offensive entries preserve behaviour")
    void backToBackSameHourDefensiveAttacksAndOffensiveEntriesUseLiveForces() {
        DefinitionCatalogue catalogue = warCatalogue();

        // Sub-case A: two stationed hostile forces trigger defensive attacks in the same hour at HOME.
        PlayerFleet strongHomeGuard = new PlayerFleet(
                "Strong Home Guard",
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                HOME,
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(40, 0, 0, 40, 0)),
                FleetCargo.empty());
        TestRig backToBackRig = buildRig(
                catalogue,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED),
                null,
                "kyle-douglas",
                Map.of(),
                List.of(new IndexedPlayerFleet(1L, strongHomeGuard)),
                List.of(),
                List.of(),
                List.of(),
                defaultFactions(0, 2, 2, 4),
                StoryClockState.empty(),
                Map.of(),
                0L,
                new ReunionLcg32(1301L),
                List.of(
                        new IndexedForeignForce(
                                "morgrul",
                                1L,
                                new ForeignForce(
                                        Optional.of(HOME),
                                        ForeignForceMission.ASSAULT,
                                        ForeignForceActivity.STATIONED,
                                        ForeignForceMission.HIGH_SPACE_ATTACK,
                                        0,
                                        1,
                                        unitCounts(UnitClass.HUNTER, 15))),
                        new IndexedForeignForce(
                                "kall",
                                1L,
                                new ForeignForce(
                                        Optional.of(HOME),
                                        ForeignForceMission.ASSAULT,
                                        ForeignForceActivity.STATIONED,
                                        ForeignForceMission.HIGH_SPACE_ATTACK,
                                        0,
                                        1,
                                        unitCounts(UnitClass.HUNTER, 10)))));

        advanceHourWaitNoAck(backToBackRig);
        PendingNoticeView firstAttack = active(backToBackRig).pendingNotice();
        assertThat(firstAttack).isInstanceOfSatisfying(PendingNoticeView.CampaignAlert.class, alert -> {
            assertThat(alert.kind()).isEqualTo("FOREIGN_ATTACK");
            assertThat(alert.factionId()).isEqualTo("morgrul");
        });
        assertApplied(backToBackRig, new GameCommand.AcknowledgeNotice(noticeIdOf(firstAttack)));

        PendingNoticeView secondAttack = active(backToBackRig).pendingNotice();
        assertThat(secondAttack).isInstanceOfSatisfying(PendingNoticeView.CampaignAlert.class, alert -> {
            assertThat(alert.kind()).isEqualTo("FOREIGN_ATTACK");
            assertThat(alert.factionId()).isEqualTo("kall");
        });
        assertApplied(backToBackRig, new GameCommand.AcknowledgeNotice(noticeIdOf(secondAttack)));

        assertThat(screenOf(backToBackRig)).isEqualTo(NavigationScreen.SPACE_COMBAT);
        PendingSpaceEncounterView battle1View =
                active(backToBackRig).economy().spaceCombat().pendingEncounter();
        assertThat(battle1View.attackerFactionId()).isEqualTo("morgrul");
        assertThat(battle1View.defenderShipCount()).isEqualTo(25);

        int steps1 = 0;
        while (screenOf(backToBackRig) == NavigationScreen.SPACE_COMBAT && steps1 < 5000) {
            assertApplied(backToBackRig, new GameCommand.StepSpaceCombat(4));
            steps1++;
        }
        assertThat(screenOf(backToBackRig)).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);
        SpaceCombatResultView result1 =
                active(backToBackRig).economy().spaceCombat().result();
        int loss1 = result1.hostileLosses().stream().mapToInt(Integer::intValue).sum();
        assertThat(loss1).isGreaterThan(0).isLessThanOrEqualTo(25);

        Forces forcesAfterBattle1 = backToBackRig.lock.supplyLocked(backToBackRig.campaign::forces);
        int morgrulAfterBattle1 = foreignHunterCount(forcesAfterBattle1, MORGRUL, 1);
        int kallAfterBattle1 = foreignHunterCount(forcesAfterBattle1, KALL, 1);
        int liveAfterBattle1 = morgrulAfterBattle1 + kallAfterBattle1;
        assertThat(liveAfterBattle1 + loss1).isEqualTo(25);

        assertApplied(backToBackRig, new GameCommand.EndSpaceBattle(result1.battleId(), result1.resultId()));

        // Battle 2 enters immediately and re-collects only live post-battle-1 forces (not the stale pre-battle-1 25).
        assertThat(screenOf(backToBackRig)).isIn(NavigationScreen.SPACE_COMBAT, NavigationScreen.SPACE_COMBAT_RESULT);
        if (screenOf(backToBackRig) == NavigationScreen.SPACE_COMBAT) {
            PendingSpaceEncounterView battle2View =
                    active(backToBackRig).economy().spaceCombat().pendingEncounter();
            assertThat(battle2View.attackerFactionId()).isEqualTo("kall");
            assertThat(battle2View.defenderShipCount()).isEqualTo(liveAfterBattle1);
            int steps2 = 0;
            while (screenOf(backToBackRig) == NavigationScreen.SPACE_COMBAT && steps2 < 5000) {
                assertApplied(backToBackRig, new GameCommand.StepSpaceCombat(4));
                steps2++;
            }
        }
        assertThat(screenOf(backToBackRig)).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);
        SpaceCombatResultView result2 =
                active(backToBackRig).economy().spaceCombat().result();
        int loss2 = result2.hostileLosses().stream().mapToInt(Integer::intValue).sum();
        assertThat(loss2).isBetween(0, liveAfterBattle1);

        Forces forcesAfterBattle2 = backToBackRig.lock.supplyLocked(backToBackRig.campaign::forces);
        int morgrulAfterBattle2 = foreignHunterCount(forcesAfterBattle2, MORGRUL, 1);
        int kallAfterBattle2 = foreignHunterCount(forcesAfterBattle2, KALL, 1);
        assertThat(morgrulAfterBattle2 + kallAfterBattle2 + loss2).isEqualTo(liveAfterBattle1);

        assertApplied(backToBackRig, new GameCommand.EndSpaceBattle(result2.battleId(), result2.resultId()));
        assertThat(screenOf(backToBackRig)).isEqualTo(NavigationScreen.COMMAND_ROOM);

        // Sub-case B: ordinary single-force defensive attack preserves exact count and conservation.
        PlayerFleet singleDefGuard = new PlayerFleet(
                "Single Guard",
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                HOME,
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(20, 0, 0, 20, 0)),
                FleetCargo.empty());
        TestRig singleDefRig = buildRig(
                catalogue,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED),
                null,
                "kyle-douglas",
                Map.of(),
                List.of(new IndexedPlayerFleet(1L, singleDefGuard)),
                List.of(),
                List.of(),
                List.of(),
                defaultFactions(0, 2, 4, 4),
                StoryClockState.empty(),
                Map.of(),
                0L,
                new ReunionLcg32(1302L),
                List.of(new IndexedForeignForce(
                        "morgrul",
                        1L,
                        new ForeignForce(
                                Optional.of(HOME),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.HIGH_SPACE_ATTACK,
                                0,
                                1,
                                unitCounts(UnitClass.HUNTER, 12)))));
        advanceHourWaitNoAck(singleDefRig);
        PendingNoticeView singleAlert = active(singleDefRig).pendingNotice();
        assertApplied(singleDefRig, new GameCommand.AcknowledgeNotice(noticeIdOf(singleAlert)));
        assertThat(screenOf(singleDefRig)).isEqualTo(NavigationScreen.SPACE_COMBAT);
        PendingSpaceEncounterView singleView =
                active(singleDefRig).economy().spaceCombat().pendingEncounter();
        assertThat(singleView.fighterGrade()).isEqualTo(2);
        assertThat(singleView.defenderShipCount()).isEqualTo(12);
        int singleSteps = 0;
        while (screenOf(singleDefRig) == NavigationScreen.SPACE_COMBAT && singleSteps < 5000) {
            assertApplied(singleDefRig, new GameCommand.StepSpaceCombat(4));
            singleSteps++;
        }
        SpaceCombatResultView singleResult =
                active(singleDefRig).economy().spaceCombat().result();
        int singleLoss = singleResult.hostileLosses().stream()
                .mapToInt(Integer::intValue)
                .sum();
        int singleAfter = foreignHunterCount(singleRigForces(singleDefRig), MORGRUL, 1);
        assertThat(singleAfter + singleLoss).isEqualTo(12);
        assertApplied(singleDefRig, new GameCommand.EndSpaceBattle(singleResult.battleId(), singleResult.resultId()));
        assertThat(screenOf(singleDefRig)).isEqualTo(NavigationScreen.COMMAND_ROOM);

        // Sub-case C: offensive InitiateSpaceAttack collects live forces immediately and conserves losses.
        PlayerFleet strikeFleet = new PlayerFleet(
                "Jade Strike",
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                JADE,
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(20, 0, 0, 20, 0)),
                FleetCargo.empty());
        TestRig offensiveRig = buildRig(
                catalogue,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED),
                null,
                "kyle-douglas",
                Map.of(),
                List.of(new IndexedPlayerFleet(1L, strikeFleet)),
                List.of(),
                List.of(new Politics.Holding(JADE, new Politics.Foreign(MORGRUL), true)),
                List.of(),
                defaultFactions(0, 2, 4, 4),
                StoryClockState.empty(),
                Map.of(JADE, 45),
                0L,
                new ReunionLcg32(1303L),
                List.of(new IndexedForeignForce(
                        "morgrul",
                        1L,
                        new ForeignForce(
                                Optional.of(JADE),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                unitCounts(UnitClass.HUNTER, 14)))));
        assertApplied(offensiveRig, new GameCommand.OpenStarMap());
        assertApplied(offensiveRig, new GameCommand.InitiateSpaceAttack("amnesty.p7", "morgrul", 1));
        assertThat(screenOf(offensiveRig)).isEqualTo(NavigationScreen.SPACE_COMBAT);
        PendingSpaceEncounterView offView =
                active(offensiveRig).economy().spaceCombat().pendingEncounter();
        assertThat(offView.defenderShipCount()).isEqualTo(14);
        int offSteps = 0;
        while (screenOf(offensiveRig) == NavigationScreen.SPACE_COMBAT && offSteps < 5000) {
            assertApplied(offensiveRig, new GameCommand.StepSpaceCombat(4));
            offSteps++;
        }
        SpaceCombatResultView offResult =
                active(offensiveRig).economy().spaceCombat().result();
        int offLoss =
                offResult.hostileLosses().stream().mapToInt(Integer::intValue).sum();
        int offAfter = foreignHunterCount(singleRigForces(offensiveRig), MORGRUL, 1);
        assertThat(offAfter + offLoss).isEqualTo(14);
        assertApplied(offensiveRig, new GameCommand.EndSpaceBattle(offResult.battleId(), offResult.resultId()));
        assertThat(screenOf(offensiveRig)).isEqualTo(NavigationScreen.COMMAND_ROOM);
    }

    private static TestRig buildSameHourArrivalRig(
            DefinitionCatalogue catalogue, PlayerFleet homeGuard, SemanticRandom random) {
        return buildRig(
                catalogue,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED),
                null,
                "kyle-douglas",
                Map.of(),
                List.of(new IndexedPlayerFleet(1L, homeGuard)),
                List.of(),
                List.of(),
                List.of(),
                defaultFactions(0, 2, 2, 4),
                StoryClockState.empty(),
                Map.of(),
                0L,
                random,
                List.of(
                        new IndexedForeignForce(
                                "morgrul",
                                4L,
                                new ForeignForce(
                                        Optional.of(HOME),
                                        ForeignForceMission.ASSAULT,
                                        ForeignForceActivity.STATIONED,
                                        ForeignForceMission.HIGH_SPACE_ATTACK,
                                        0,
                                        1,
                                        unitCounts(UnitClass.HUNTER, 40))),
                        new IndexedForeignForce(
                                "kall",
                                2L,
                                new ForeignForce(
                                        Optional.of(HOME),
                                        ForeignForceMission.ASSAULT,
                                        ForeignForceActivity.IN_TRANSIT,
                                        ForeignForceMission.NONE,
                                        1,
                                        0,
                                        unitCounts(UnitClass.HUNTER, 25)))));
    }

    private static Forces singleRigForces(TestRig rig) {
        return rig.lock.supplyLocked(rig.campaign::forces);
    }

    private static int foreignHunterCount(Forces forces, FactionId factionId, int forceNumber) {
        return forces.foreignForceEntry(factionId, forceNumber)
                .map(entry -> entry.value().units().counts().getOrDefault(UnitClass.HUNTER, 0))
                .orElse(0);
    }

    private static DefinitionCatalogue warCatalogue() {
        return CoreTestCatalogues.campaign();
    }

    private static List<Politics.Faction> defaultFactions(
            int jaanosianRel, int morgrulRel, int kallRel, int phelonianRel) {
        return List.of(
                new Politics.Faction(
                        JAANOSIAN,
                        Optional.of(JADE),
                        jaanosianRel >= 0,
                        jaanosianRel < 0 ? FactionRelation.UNCONTACTED : toRelation(jaanosianRel),
                        20,
                        Set.of(UnitClass.HUNTER),
                        100_000,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        MORGRUL,
                        Optional.of(MIRACH_3),
                        true,
                        toRelation(morgrulRel),
                        20,
                        Set.of(UnitClass.HUNTER, UnitClass.STARFIGHTER, UnitClass.DESTROYER),
                        100_000,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        KALL,
                        Optional.of(PHOENIX_3),
                        true,
                        toRelation(kallRel),
                        20,
                        Set.of(UnitClass.HUNTER, UnitClass.DESTROYER),
                        100_000,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        PHELONIAN,
                        Optional.of(PHOENIX_5),
                        true,
                        toRelation(phelonianRel),
                        20,
                        Set.of(UnitClass.HUNTER),
                        100_000,
                        IntelligenceReportLevel.NONE),
                new Politics.Faction(
                        LISONIAN,
                        Optional.of(ANTARES_2),
                        true,
                        FactionRelation.UNCONTACTED,
                        20,
                        Set.of(UnitClass.HUNTER, UnitClass.STARFIGHTER, UnitClass.DESTROYER),
                        100_000,
                        IntelligenceReportLevel.NONE));
    }

    private static TechnologyIdeas createFullTech(
            DefinitionCatalogue catalogue, Map<InventionId, ResearchKnowledge> overrides) {
        var states = new LinkedHashMap<InventionId, ResearchKnowledge>();
        for (InventionDefinition def : catalogue.inventions()) {
            states.put(def.id(), overrides.getOrDefault(def.id(), ResearchKnowledge.UNKNOWN));
        }
        return new TechnologyIdeas(
                catalogue.inventions().stream().map(InventionDefinition::id).toList(), states);
    }

    private static TestRig buildRig(
            DefinitionCatalogue catalogue,
            Map<SystemId, SystemKnowledge> systemKnowledge,
            String pilotCandidate,
            String fighterCandidate,
            Map<InventionId, ResearchKnowledge> techStates,
            List<IndexedPlayerFleet> mobileFleets,
            List<IndexedLocalForce> extraLocals,
            List<Politics.Holding> extraHoldings,
            List<BodyRef> extraFoundedColonies,
            List<Politics.Faction> factions,
            StoryClockState storyClocks,
            Map<BodyRef, Integer> bodyInfoOverrides,
            long credits,
            SemanticRandom random) {
        return buildRig(
                catalogue,
                systemKnowledge,
                pilotCandidate,
                fighterCandidate,
                techStates,
                mobileFleets,
                extraLocals,
                extraHoldings,
                extraFoundedColonies,
                factions,
                storyClocks,
                bodyInfoOverrides,
                credits,
                random,
                List.of(),
                Set.of(),
                Set.of());
    }

    private static TestRig buildRig(
            DefinitionCatalogue catalogue,
            Map<SystemId, SystemKnowledge> systemKnowledge,
            String pilotCandidate,
            String fighterCandidate,
            Map<InventionId, ResearchKnowledge> techStates,
            List<IndexedPlayerFleet> mobileFleets,
            List<IndexedLocalForce> extraLocals,
            List<Politics.Holding> extraHoldings,
            List<BodyRef> extraFoundedColonies,
            List<Politics.Faction> factions,
            StoryClockState storyClocks,
            Map<BodyRef, Integer> bodyInfoOverrides,
            long credits,
            SemanticRandom random,
            List<IndexedForeignForce> foreignForces) {
        return buildRig(
                catalogue,
                systemKnowledge,
                pilotCandidate,
                fighterCandidate,
                techStates,
                mobileFleets,
                extraLocals,
                extraHoldings,
                extraFoundedColonies,
                factions,
                storyClocks,
                bodyInfoOverrides,
                credits,
                random,
                foreignForces,
                Set.of(),
                Set.of());
    }

    private static TestRig buildRig(
            DefinitionCatalogue catalogue,
            Map<SystemId, SystemKnowledge> systemKnowledge,
            String pilotCandidate,
            String fighterCandidate,
            Map<InventionId, ResearchKnowledge> techStates,
            List<IndexedPlayerFleet> mobileFleets,
            List<IndexedLocalForce> extraLocals,
            List<Politics.Holding> extraHoldings,
            List<BodyRef> extraFoundedColonies,
            List<Politics.Faction> factions,
            StoryClockState storyClocks,
            Map<BodyRef, Integer> bodyInfoOverrides,
            long credits,
            SemanticRandom random,
            List<IndexedForeignForce> foreignForces,
            Set<BodyRef> surveyedBodies,
            Set<BodyRef> miningReadyBodies) {
        var holdings = new ArrayList<Politics.Holding>();
        holdings.add(new Politics.Holding(HOME, new Politics.Player(), true));
        holdings.addAll(extraHoldings);
        var politics = new Politics(holdings, factions);

        var locals = new ArrayList<IndexedLocalForce>();
        locals.add(new IndexedLocalForce(1L, LocalForce.of(HOME, UnitCounts.zero(), 10)));
        locals.addAll(extraLocals);
        long maxLocalSeq =
                locals.stream().mapToLong(IndexedLocalForce::sequence).max().orElse(1L);
        long maxFleetSeq = mobileFleets.stream()
                .mapToLong(IndexedPlayerFleet::sequence)
                .max()
                .orElse(0L);
        var forces = CoreForceBuilders.forces(
                mobileFleets,
                locals,
                List.of(),
                foreignForces,
                maxLocalSeq,
                Map.of("morgrul", 10L, "kall", 10L, "phelonian", 10L),
                maxFleetSeq,
                true,
                List.of(true, true, true, true),
                new PendingForeignLaunch.None());

        var bodyKnown = new ArrayList<BodyKnowledge>();
        var names = new LinkedHashMap<BodyRef, String>();
        var pk = new LinkedHashMap<BodyRef.Planet, PlanetKnowledge>();
        for (BodyDefinition b : catalogue.bodies()) {
            BodyRef ref = b.location();
            int info = bodyInfoOverrides.getOrDefault(ref, HOME.equals(ref) ? 100 : 0);
            boolean surveyed = HOME.equals(ref) || surveyedBodies.contains(ref);
            boolean miningReady = HOME.equals(ref) || miningReadyBodies.contains(ref);
            bodyKnown.add(new BodyKnowledge(ref, surveyed, info, miningReady));
            names.put(ref, ref.toBodyId().value());
            if (ref instanceof BodyRef.Planet p && !pk.containsKey(p)) {
                PlanetKnowledge pKnowledge = (HOME.equals(p)
                                || systemKnowledge
                                        .getOrDefault(p.system(), SystemKnowledge.HIDDEN)
                                        .isOpen())
                        ? PlanetKnowledge.EXPLORED
                        : PlanetKnowledge.HIDDEN;
                pk.put(p, pKnowledge);
            }
        }
        var universe = new UniverseKnowledge(names, systemKnowledge, pk, bodyKnown);

        var expMap = new EnumMap<StaffRole, Integer>(StaffRole.class);
        for (StaffRole r : StaffRole.values()) {
            expMap.put(r, 0);
        }
        var appointments = new EnumMap<StaffRole, String>(StaffRole.class);
        if (pilotCandidate != null) {
            appointments.put(StaffRole.PILOT, pilotCandidate);
            expMap.put(StaffRole.PILOT, 20);
        }
        if (fighterCandidate != null) {
            appointments.put(StaffRole.FIGHTER, fighterCandidate);
            expMap.put(StaffRole.FIGHTER, 40);
        }
        if (techStates.get(new InventionId("control-centre")) == ResearchKnowledge.DONE) {
            appointments.put(StaffRole.BUILDER, "william-forbs");
            expMap.put(StaffRole.BUILDER, 40);
        }
        var personnelSnap = new PersonnelSnapshot(
                appointments, expMap, new DisciplineLevels(4, 4, 4, 2), List.of(), Optional.empty(), 0);

        var fullTechStates = new LinkedHashMap<InventionId, ResearchKnowledge>();
        var researchWork = new LinkedHashMap<String, Integer>();
        for (InventionDefinition def : catalogue.inventions()) {
            ResearchKnowledge st = techStates.getOrDefault(def.id(), ResearchKnowledge.UNKNOWN);
            fullTechStates.put(def.id(), st);
            researchWork.put(def.id().value(), st == ResearchKnowledge.DONE ? 0 : 10_000);
        }
        var tech = new TechnologyIdeas(
                catalogue.inventions().stream().map(InventionDefinition::id).toList(), fullTechStates);

        var coloniesMap = new LinkedHashMap<BodyRef, ColonyState>();
        coloniesMap.put(HOME, ColonyState.founded(2_000, 20, 1, 50.0, ColonyHazardState.NONE));
        for (BodyRef founded : extraFoundedColonies) {
            coloniesMap.put(founded, ColonyState.founded(5_000, 20, 1, 50.0, ColonyHazardState.NONE));
        }
        var retainedColonyEntries = new ArrayList<OpeningRecords.Colony>();
        var colonyDetails = new ArrayList<ColonyDetail>();
        RetainedEconomyState.exportColonies(coloniesMap, retainedColonyEntries, colonyDetails);

        var records = new OpeningRecords(
                retainedColonyEntries,
                List.of(),
                Map.of(),
                List.of(),
                researchWork,
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of());
        var economy = RetainedEconomyState.builder()
                .treasuryCarry(0)
                .remoteOres(Map.of())
                .storageAlertState(List.of())
                .colonyDetails(colonyDetails)
                .personnel(personnelSnap)
                .spaceLocal(SpaceLocalSnapshot.empty())
                .selectedBody(HOME)
                .activeResearchId("")
                .satelliteTheftDone(false)
                .satelliteTheftTimer(0)
                .reconDetails(List.of())
                .messages(List.of())
                .activeFleetListMode(FleetListMode.MOBILE)
                .selectedMobileFleetId("")
                .selectedPlanetForceId("")
                .storyClocks(storyClocks)
                .interaction(new SettledInteraction.None())
                .selectedStarMapSystemId("amnesty")
                .build();
        var init = new InitialisedCampaign(
                UUID.nameUUIDFromBytes("war-prep-core-test".getBytes()),
                HeroId.HERO_ONE,
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true),
                random,
                6_000,
                new GameDate(2927, 1, 1, 23),
                0,
                credits,
                OreAmounts.ZERO,
                100,
                1,
                universe,
                OrderedEntityRegistry.create(EntityKind.FACILITY),
                tech,
                new StrategicState(politics, forces, records, economy));

        var lock = new SessionLock();
        var preState = SessionWorkflowState.initialise(
                lock,
                SessionWorkflowState.SYNTHETIC_TEST_RECIPE,
                ApplicationPreferences.defaults(),
                true,
                CoreTestCatalogues.standardSeed(catalogue));
        var campaign = new CampaignState(lock, init, catalogue);
        var saves = new SnapshotSaveStorage();
        var rig = new TestRig(lock, catalogue, preState, campaign, saves, random);
        lock.runLocked(() -> {
            preState.installCampaign(campaign);
            preState.activeScreen(NavigationScreen.COMMAND_ROOM);
            campaign.initialiseRollingCandidate(0L, catalogue, NavigationScreen.COMMAND_ROOM);
        });
        return rig;
    }

    private static void assertAppliedMove(TestRig rig, String fleetId, String systemId) {
        assertApplied(rig, new GameCommand.SelectFleetGroup(fleetId));
        assertApplied(rig, new GameCommand.OpenDestinationPicker());
        assertApplied(rig, new GameCommand.OrderFleetInterstellarMove(fleetId, systemId));
    }

    private static void assertRejectedMove(TestRig rig, String fleetId, String systemId, RejectionReason expected) {
        assertApplied(rig, new GameCommand.SelectFleetGroup(fleetId));
        assertApplied(rig, new GameCommand.OpenDestinationPicker());
        CommandDispatchResult res = submit(rig, new GameCommand.OrderFleetInterstellarMove(fleetId, systemId));
        assertThat(res)
                .isInstanceOfSatisfying(
                        CommandDispatchResult.Rejected.class,
                        rej -> assertThat(rej.reason()).isEqualTo(expected));
        assertApplied(rig, new GameCommand.CancelDestinationPicker());
    }

    private static void advanceHourWaitNoAck(TestRig rig) {
        assertApplied(rig, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        assertApplied(rig, new GameCommand.AdvanceOpportunity(Phase.WAITING));
    }

    private static void advanceAndAckAll(TestRig rig) {
        advanceHourWaitNoAck(rig);
        PendingNoticeView pn = active(rig).pendingNotice();
        while (!(pn instanceof PendingNoticeView.None)) {
            assertApplied(rig, new GameCommand.AcknowledgeNotice(noticeIdOf(pn)));
            pn = active(rig).pendingNotice();
        }
    }

    private static ResearchProjectView projectById(TestRig rig, String id) {
        return active(rig).economy().research().projects().stream()
                .filter(p -> p.inventionId().equals(id))
                .findFirst()
                .orElseThrow();
    }

    private static CommandDispatchResult submit(TestRig rig, GameCommand cmd) {
        return rig.lock.supplyLocked(() -> {
            long rev = rig.revision++;
            return SessionCommandHandler.handle(
                    rig.preState, rig.catalogue, () -> rig.random, () -> 123L, rev, false, rig.saves, cmd);
        });
    }

    private static void assertApplied(TestRig rig, GameCommand cmd) {
        CommandDispatchResult res = submit(rig, cmd);
        assertThat(res).as("Command %s result %s", cmd, res).isInstanceOf(CommandDispatchResult.Applied.class);
    }

    private static void assertRejected(TestRig rig, GameCommand cmd) {
        CommandDispatchResult res = submit(rig, cmd);
        assertThat(res).as("Command %s result %s", cmd, res).isInstanceOf(CommandDispatchResult.Rejected.class);
    }

    private static UnitCounts unitCounts(UnitClass cls, int count) {
        var counts = new EnumMap<UnitClass, Integer>(UnitClass.class);
        for (UnitClass uc : UnitClass.values()) {
            counts.put(uc, uc == cls ? count : 0);
        }
        return new UnitCounts(counts);
    }

    private static UnitWeapons unitWeapons(UnitClass cls, List<Integer> slots) {
        var weapons = new EnumMap<UnitClass, List<Integer>>(UnitClass.class);
        List<Integer> zero = List.of(0, 0, 0, 0);
        for (UnitClass uc : UnitClass.values()) {
            weapons.put(uc, uc == cls ? slots : zero);
        }
        return new UnitWeapons(weapons);
    }

    private static NavigationScreen screenOf(TestRig rig) {
        return rig.lock.supplyLocked(() -> rig.preState.activeScreen());
    }

    private static CampaignView.Active active(TestRig rig) {
        return rig.lock.supplyLocked(() -> (CampaignView.Active) rig.preState.publicCampaignView());
    }

    private static String noticeIdOf(PendingNoticeView pn) {
        return switch (pn) {
            case PendingNoticeView.IdeaReady n -> n.noticeId();
            case PendingNoticeView.CourseCompleted n -> n.noticeId();
            case PendingNoticeView.CivilNotice n -> n.noticeId();
            case PendingNoticeView.DiscoveryPrompt n -> n.noticeId();
            case PendingNoticeView.LocalJobReturned n -> n.noticeId();
            case PendingNoticeView.ResearchCompleted n -> n.noticeId();
            case PendingNoticeView.ResearchAdvisory n -> n.noticeId();
            case PendingNoticeView.MoonExploration n -> n.noticeId();
            case PendingNoticeView.ReconNotice n -> n.noticeId();
            case PendingNoticeView.SatelliteTheft n -> n.noticeId();
            case PendingNoticeView.FirstContact n -> n.noticeId();
            case PendingNoticeView.StoryMessageLine n -> n.noticeId();
            case PendingNoticeView.ColonyFounded n -> n.noticeId();
            case PendingNoticeView.CampaignAlert n -> n.noticeId();
            case PendingNoticeView.None _ -> "";
        };
    }

    private static final class TestRig {
        final SessionLock lock;
        final DefinitionCatalogue catalogue;
        final SessionWorkflowState preState;
        final CampaignState campaign;
        final SnapshotSaveStorage saves;
        final SemanticRandom random;
        long revision = 1L;

        TestRig(
                SessionLock lock,
                DefinitionCatalogue catalogue,
                SessionWorkflowState preState,
                CampaignState campaign,
                SnapshotSaveStorage saves,
                SemanticRandom random) {
            this.lock = lock;
            this.catalogue = catalogue;
            this.preState = preState;
            this.campaign = campaign;
            this.saves = saves;
            this.random = random;
        }
    }

    private static FactionRelation toRelation(int code) {
        return switch (code) {
            case -1 -> FactionRelation.ELIMINATED;
            case 0 -> FactionRelation.UNCONTACTED;
            case 1, 2 -> FactionRelation.HOSTILE;
            case 3, 4 -> FactionRelation.NEUTRAL;
            case 6 -> FactionRelation.ALLIED;
            default -> throw new IllegalArgumentException("Unexpected relation code: " + code);
        };
    }
}
