package org.openreunion.session.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.colonies.ColonyState;
import org.openreunion.colonies.ReconnaissanceState;
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.EntityKind;
import org.openreunion.entity.OrderedEntityRegistry;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.facilities.FacilityManager;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.LocalForce;
import org.openreunion.forces.Forces.StartingForces;
import org.openreunion.initialisation.CampaignInitialiser.InitialisedCampaign;
import org.openreunion.manufacturing.ManufacturingState;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.HeroId;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.persistence.CampaignSnapshot.BodyKnowledge;
import org.openreunion.persistence.CampaignSnapshot.UniverseKnowledge;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.persistence.StrategicState;
import org.openreunion.personnel.CourseSlot;
import org.openreunion.personnel.HireResult;
import org.openreunion.personnel.PersonnelCatalogue;
import org.openreunion.personnel.PersonnelState;
import org.openreunion.politics.Politics;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.random.DrawTapeEntry;
import org.openreunion.random.DrawTapeRandom;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.spacelocal.SpaceLocalState;
import org.openreunion.stores.OreStock;
import org.openreunion.stores.StorageAlertState;
import org.openreunion.stores.Stores;
import org.openreunion.technology.ResearchManager;
import org.openreunion.technology.TechnologyIdeas;
import org.openreunion.testing.CoreTestCatalogues;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.Context;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.treasury.Treasury;

class HourlySequenceTest {
    private static final SystemId AMNESTY = new SystemId("amnesty");
    private static final SystemId PHOENIX = new SystemId("phoenix");
    private static final BodyRef.Planet HOME = BodyRef.planet(AMNESTY, 5);
    private static final BodyRef APOLLO = BodyRef.moon(AMNESTY, 5, 1);
    private static final BodyRef.Planet PHOENIX_1 = BodyRef.planet(PHOENIX, 1);

    private static final FacilityTypeId COMMAND_CENTRE = new FacilityTypeId("command-centre");
    private static final FacilityTypeId DERRICK = new FacilityTypeId("derrick");
    private static final FacilityTypeId FOOD_RESOURCES = new FacilityTypeId("food-resources");
    private static final FacilityTypeId MINER_STATION = new FacilityTypeId("miner-station");

    @Test
    @DisplayName(
            "Mining phase credits only actual body stores after Treasury, runs Derrick <35 before droid <30/zero-yield draws, and honours signed wrapping + pre-increment cap")
    void miningAttributionWrappingAndAlerts() {
        var catalogue = CoreTestCatalogues.economy();
        var stores = new Stores(
                HOME,
                new OreStock(9_999, 0, 0, 0, 0, 0),
                Map.of(APOLLO, new OreStock(500, 9_999, 0, 0, 0, 0)),
                Map.of(),
                new StorageAlertState());
        var facilities = FacilityManager.empty();
        // Finished powered Derrick on APOLLO (detoxin deposit 90 -> 90/10 = 9) and HOME (deposit 90 -> 9).
        facilities.addSeeded(
                DERRICK,
                new FacilityInstallation.Site(HOME, 1, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 0, 0, 100));
        facilities.addSeeded(
                DERRICK,
                new FacilityInstallation.Site(APOLLO, 1, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 0, 0, 100));
        // Add finished Miner Station on PHOENIX_1 (station-only, no LocalForce -> 10,000 t) & APOLLO force with
        // capacityThousands=10.
        facilities.addSeeded(
                MINER_STATION,
                new FacilityInstallation.Site(PHOENIX_1, 1, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 0, 0, 100));

        var politics = new Politics(
                List.of(
                        new Politics.Holding(HOME, new Politics.Player(), true),
                        new Politics.Holding(APOLLO, new Politics.Player(), false),
                        new Politics.Holding(PHOENIX_1, new Politics.Player(), false)),
                List.of());
        var forces = new StartingForces(
                        List.of(
                                LocalForce.of(HOME, Forces.UnitCounts.zero(), 10),
                                LocalForce.of(APOLLO, Forces.UnitCounts.zero(), 10)),
                        List.of(),
                        List.of(),
                        false,
                        List.of(false, false, false, false))
                .instantiate(List.of());
        Map<BodyRef, ColonyState> colonies =
                Map.of(HOME, ColonyState.founded(10_000, 20, 3, 50.0, ColonyHazardState.NONE));
        // Set APOLLO colony founded = false (uses <30 chance + zero-yield draws!), PHOENIX_1 unfounded (255 deposit *
        // 255 droids -> -511/10 = -51).
        var droids = new LinkedHashMap<>(Map.of(HOME, 1, APOLLO, 9, PHOENIX_1, 255));

        // Selected/displayed body points elsewhere -> must NEVER divert HOME or APOLLO mining!
        // Draws order:
        // 1) Derrick on HOME (word(100) = 10 < 35 -> +9 detoxin: 9_999 + 9 = 10_008 > 10k cap!)
        // 2) Derrick on APOLLO (word(100) = 34 < 35 -> 500 + 9 = 509)
        // 3) Droid sweep system AMNESTY -> HOME (founded colony, bypasses <30 draws, adds ores 2..6 = deposit*1/10)
        // 4) Droid sweep APOLLO (unfounded non-colony, expansion OFF -> 5 word(100) draws for ores 2..6 even with zero
        // deposit on texon!): energon=9999 -> 9999 + (10*9)/10 = 10_008, kremir..texon consume draws!
        // 5) Droid sweep system PHOENIX -> PHOENIX_1 (unfounded -> 5 word(100) draws; energon deposit=255, droids=255
        // -> -511/10 = -51!).
        var tape = new DrawTapeRandom(List.of(
                new DrawTapeEntry.Word(100, 10), // Derrick HOME success (<35)
                new DrawTapeEntry.Word(100, 34), // Derrick APOLLO success (<35)
                new DrawTapeEntry.Word(100, 0), // APOLLO energon (<30 -> +9)
                new DrawTapeEntry.Word(100, 99), // APOLLO kremir miss
                new DrawTapeEntry.Word(100, 99), // APOLLO lepitium miss
                new DrawTapeEntry.Word(100, 99), // APOLLO raenium miss
                new DrawTapeEntry.Word(100, 0), // APOLLO texon zero-deposit still consumes draw!
                new DrawTapeEntry.Word(100, 29), // PHOENIX_1 energon (<30 -> 255*255=-511 -> -51!)
                new DrawTapeEntry.Word(100, 99), // PHOENIX_1 kremir miss
                new DrawTapeEntry.Word(100, 99), // PHOENIX_1 lepitium miss
                new DrawTapeEntry.Word(100, 99), // PHOENIX_1 raenium miss
                new DrawTapeEntry.Word(100, 99))); // PHOENIX_1 texon miss

        var result = MiningExecutor.executeMiningPhase(
                catalogue,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED, PHOENIX, SystemKnowledge.EXPLORED),
                politics,
                colonies,
                facilities,
                forces,
                stores,
                droids,
                false,
                true,
                tape);

        assertThat(tape.drawCount()).isEqualTo(12L);
        assertThat(stores.oresOn(HOME).detoxin())
                .isEqualTo(10_008); // Pre-increment cap allowed 9999+9 = 10008 without clamping
        assertThat(stores.oresOn(APOLLO).detoxin()).isEqualTo(509);
        assertThat(stores.oresOn(APOLLO).energon()).isEqualTo(10_008);
        assertThat(stores.oresOn(PHOENIX_1).energon()).isEqualTo(-51);

        // Next hour with HOME detoxin at 10_008 >= 10_000 cap: StorageAlert fires ONCE for HOME!
        var nextTape = new DrawTapeRandom(List.of(
                new DrawTapeEntry.Word(100, 0), // APOLLO derrick (HOME detoxin skipped 0 draws because 10008 >= 10000!)
                new DrawTapeEntry.Word(100, 99), // APOLLO kremir
                new DrawTapeEntry.Word(100, 99), // APOLLO lepitium
                new DrawTapeEntry.Word(100, 99), // APOLLO raenium
                new DrawTapeEntry.Word(100, 99), // APOLLO texon
                new DrawTapeEntry.Word(100, 99), // PHOENIX_1 energon
                new DrawTapeEntry.Word(100, 99), // PHOENIX_1 kremir
                new DrawTapeEntry.Word(100, 99), // PHOENIX_1 lepitium
                new DrawTapeEntry.Word(100, 99), // PHOENIX_1 raenium
                new DrawTapeEntry.Word(100, 99))); // PHOENIX_1 texon (APOLLO energon at 10008 skipped draw!)
        var secondResult = MiningExecutor.executeMiningPhase(
                catalogue,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED, PHOENIX, SystemKnowledge.EXPLORED),
                politics,
                colonies,
                facilities,
                forces,
                stores,
                droids,
                false,
                true,
                nextTape);
        assertThat(result.alertedBodies()).isEmpty();
        assertThat(secondResult.alertedBodies()).contains(HOME, APOLLO);
    }

    @Test
    @DisplayName(
            "Pooled Treasury credits +1 with carry +2 on two +13 shares, preserves signed -2+13=11/24 across suspension, and settles New Earth destruction before skipping tail")
    void pooledTreasuryInterruptionAndHomeDestructionShortcut() {
        // Test signed Treasury pooling arithmetic directly: two +13 shares -> +1 Credit, +2/24 carry;
        // two -13 shares -> -1 Credit, -2/24 carry; -2 carry + +13 share -> 0 Credit, +11/24 carry.
        var tPos = new Treasury(0L, 0);
        assertThat(tPos.accrueTwentyFourths(13L + 13L)).isEqualTo(1L);
        assertThat(tPos.credits()).isEqualTo(1L);
        assertThat(tPos.carry()).isEqualTo(2);

        var tNeg = new Treasury(500L, 0);
        assertThat(tNeg.accrueTwentyFourths(-13L + -13L)).isEqualTo(-1L);
        assertThat(tNeg.credits()).isEqualTo(499L);
        assertThat(tNeg.carry()).isEqualTo(-2);
        assertThat(tNeg.accrueTwentyFourths(13L)).isZero();
        assertThat(tNeg.credits()).isEqualTo(499L);
        assertThat(tNeg.carry()).isEqualTo(11);

        // Full dispatcher check with two founded colonies (HOME P=5000, T=1, D=60 -> morale=50 -> tax sample)
        // and HOME collapsing (< 1000) before remote colony & later phases:
        var catalogue = CoreTestCatalogues.economy();
        var treasury = new Treasury(1_000L, 2);
        var stores = new Stores(HOME, OreStock.ZERO, Map.of(), Map.of(), new StorageAlertState());
        var personnel = PersonnelState.initial();
        var facilities = FacilityManager.empty();
        // Add HOME facilities + Derrick on APOLLO (which MUST be skipped if HOME collapses in civil phase!).
        facilities.addSeeded(
                COMMAND_CENTRE,
                new FacilityInstallation.Site(HOME, 0, 0),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 900, 0, 100));
        facilities.addSeeded(
                FOOD_RESOURCES,
                new FacilityInstallation.Site(HOME, 4, 0),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 100, 0, 100));
        facilities.addSeeded(
                DERRICK,
                new FacilityInstallation.Site(APOLLO, 1, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 0, 0, 100));
        var politics = new Politics(
                List.of(
                        new Politics.Holding(HOME, new Politics.Player(), true),
                        new Politics.Holding(APOLLO, new Politics.Player(), false)),
                List.of());
        var forces = new StartingForces(
                        List.of(
                                LocalForce.of(HOME, Forces.UnitCounts.zero(), 10),
                                LocalForce.of(APOLLO, Forces.UnitCounts.zero(), 10)),
                        List.of(),
                        List.of(),
                        false,
                        List.of(false, false, false, false))
                .instantiate(List.of());
        var colonies = new LinkedHashMap<BodyRef, ColonyState>();
        // HOME P=999, T=4, D=60, morale=15.0 -> maxPop <= P/2 so P declines <1000; tax = 999*4*60*55/200000 = 65.934
        // -> 66 twenty-fourths (+66 + carry 2 = 68 -> +2 Credits, +20 carry!).
        // Even though HOME collapses (< 1000), its sampled 66 twenty-fourths ARE settled once on home collapse ACK!
        colonies.put(HOME, ColonyState.founded(999, 60, 4, 15.0, ColonyHazardState.NONE));
        colonies.put(APOLLO, ColonyState.founded(5_000, 60, 1, 10.0, ColonyHazardState.NONE));

        var tech = new TechnologyIdeas(
                List.of(new InventionId("satellite"), new InventionId("mental-radar")),
                Map.of(
                        new InventionId("satellite"),
                        ResearchKnowledge.AVAILABLE,
                        new InventionId("mental-radar"),
                        ResearchKnowledge.UNKNOWN));
        var spaceLocal = SpaceLocalState.initial();
        var tape = new DrawTapeRandom(List.of()); // ZERO personnel, ZERO discovery, ZERO mining draws!
        var systemStatus = new LinkedHashMap<>(Map.of(AMNESTY, SystemKnowledge.EXPLORED));
        var planetStatus = new LinkedHashMap<>(Map.of(HOME, PlanetKnowledge.EXPLORED));
        var droids = new LinkedHashMap<>(Map.of(HOME, 0, APOLLO, 0));

        var dispatcher = HourSequence.builder(new GameDate(2927, 8, 14, 0), 100, tech, catalogue)
                .treasury(treasury)
                .stores(stores)
                .personnel(personnel)
                .facilities(facilities)
                .forces(forces)
                .politics(politics)
                .colonies(colonies)
                .spaceLocal(spaceLocal)
                .systemKnowledge(systemStatus)
                .planetKnowledge(planetStatus)
                .bodyDroids(droids)
                .build();

        int advanced = dispatcher.opportunity(Phase.WAITING, Context.RUNNING, false, tape);
        assertThat(advanced).isEqualTo(1);
        // Should pause on HOME collapse notice BEFORE settling Treasury or visiting APOLLO!
        var collapseNotice = dispatcher.pendingNotification().orElseThrow();
        assertThat(treasury.credits()).isEqualTo(1_000L);
        assertThat(treasury.carry()).isEqualTo(2);

        // Acknowledge HOME collapse -> settles HOME earned 66 + 2 = 68 (+2 Credits, carry +20), marks
        // terminalHomeLoss=true, skips APOLLO & mining!
        assertThat(dispatcher.acknowledge(collapseNotice.id(), tape)).isTrue();
        assertThat(dispatcher.acknowledge(collapseNotice.id(), tape)).isFalse(); // Duplicate ACK rejected cleanly
        assertThat(dispatcher.terminalHomeLoss()).isTrue();
        assertThat(treasury.credits()).isEqualTo(1_002L);
        assertThat(treasury.carry()).isEqualTo(20);
        assertThat(colonies.get(APOLLO).population()).isEqualTo(5_000); // APOLLO never visited!
        assertThat(stores.oresOn(APOLLO).detoxin()).isZero(); // Derrick phase skipped!
        assertThat(tape.drawCount()).isZero();

        // Now test continuing hour: due Jade discovery naming pause keeps Treasury old balance/carry until naming
        // ACK,
        // and non-home APOLLO collapse (< 1000) preserves APOLLO's earned tax share and still reaches HOME Treasury &
        // Mining!
        var contTreasury = new Treasury(500L, 0);
        var contStores = new Stores(HOME, OreStock.ZERO, Map.of(), Map.of(), new StorageAlertState());
        var contPersonnel = PersonnelState.initial();
        var contFacilities = FacilityManager.empty();
        contFacilities.addSeeded(
                COMMAND_CENTRE,
                new FacilityInstallation.Site(HOME, 0, 0),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 900, 0, 100));
        contFacilities.addSeeded(
                FOOD_RESOURCES,
                new FacilityInstallation.Site(HOME, 4, 0),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 100, 0, 100));
        contFacilities.addSeeded(
                DERRICK,
                new FacilityInstallation.Site(HOME, 6, 0),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 0, 0, 100));
        var jade = BodyRef.planet(AMNESTY, 7);
        var contPolitics = new Politics(
                List.of(
                        new Politics.Holding(HOME, new Politics.Player(), true),
                        new Politics.Holding(APOLLO, new Politics.Player(), false)),
                List.of());
        var contForces = new StartingForces(
                        List.of(
                                LocalForce.of(HOME, Forces.UnitCounts.zero(), 10),
                                LocalForce.of(APOLLO, Forces.UnitCounts.zero(), 10)),
                        List.of(),
                        List.of(),
                        false,
                        List.of(false, false, false, false))
                .instantiate(List.of());
        var contColonies = new LinkedHashMap<BodyRef, ColonyState>();
        // HOME: 5000, T=1, D=60, morale=30 -> 5000*1*60*70/200000 = 105 twenty-fourths (+4 Credits, +9 carry).
        // APOLLO: 999, T=4, D=60, morale=15 -> 66 twenty-fourths, then APOLLO collapses (<1000)!
        // Combined = 171 -> +7 Credits, +3 carry!
        contColonies.put(HOME, ColonyState.founded(5_000, 60, 1, 30.0, ColonyHazardState.NONE));
        contColonies.put(APOLLO, ColonyState.founded(999, 60, 4, 15.0, ColonyHazardState.NONE));
        var contTech = new TechnologyIdeas(
                List.of(new InventionId("satellite"), new InventionId("mental-radar")),
                Map.of(
                        new InventionId("satellite"),
                        ResearchKnowledge.AVAILABLE,
                        new InventionId("mental-radar"),
                        ResearchKnowledge.UNKNOWN));
        var contPlanetStatus = new LinkedHashMap<BodyRef.Planet, PlanetKnowledge>();
        contPlanetStatus.put(HOME, PlanetKnowledge.EXPLORED);
        contPlanetStatus.put(jade, PlanetKnowledge.DISCOVERABLE_OBSERVATORY); // Due Jade on 2928-04-01!
        var contNames = new LinkedHashMap<BodyRef, String>();
        // Draws: 1) Derrick HOME ore-1 (word(100) = 5 < 35 -> +9 Detoxin).
        var contTape = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(100, 5)));
        var contDispatcher = HourSequence.builder(new GameDate(2928, 3, 30, 23), 100, contTech, catalogue)
                .treasury(contTreasury)
                .stores(contStores)
                .personnel(contPersonnel)
                .facilities(contFacilities)
                .forces(contForces)
                .politics(contPolitics)
                .colonies(contColonies)
                .spaceLocal(SpaceLocalState.initial())
                .systemKnowledge(new LinkedHashMap<>(Map.of(AMNESTY, SystemKnowledge.EXPLORED)))
                .planetKnowledge(contPlanetStatus)
                .bodyDroids(new LinkedHashMap<>(Map.of(HOME, 0, APOLLO, 0)))
                .build();
        contDispatcher.opportunity(Phase.WAITING, Context.RUNNING, false, contTape);
        // Step 1: pauses on APOLLO non-home collapse! Tax NOT settled yet, HOME NOT lost!
        var apolloCollapse = contDispatcher.pendingNotification().orElseThrow();
        assertThat(apolloCollapse).isInstanceOf(HourSequence.CivilNotification.class);
        assertThat(contTreasury.credits()).isEqualTo(500L);
        assertThat(contDispatcher.acknowledge(apolloCollapse.id(), contTape)).isTrue();
        // Step 2: pauses on Jade DiscoveryNaming BEFORE Treasury settlement!
        var discoveryNotice = contDispatcher.pendingNotification().orElseThrow();
        assertThat(discoveryNotice).isInstanceOf(HourSequence.DiscoveryNotification.class);
        assertThat(contTreasury.credits()).isEqualTo(500L);
        assertThat(contDispatcher.acknowledgeDiscoveryNaming(discoveryNotice.id(), "Jade Prime", contNames, contTape))
                .isTrue();
        assertThat(contDispatcher.pendingNotification()).isEmpty();
        assertThat(contDispatcher.terminalHomeLoss()).isFalse();
        assertThat(contNames.get(jade)).isEqualTo("Jade Prime");
        // Pooled Treasury now holds BOTH HOME (105) + lost APOLLO (66) = 171 -> +7 Credits, +3 carry!
        assertThat(contTreasury.credits()).isEqualTo(507L);
        assertThat(contTreasury.carry()).isEqualTo(3);
        assertThat(contStores.oresOn(HOME).detoxin()).isEqualTo(9);
        assertThat(contTape.drawCount()).isEqualTo(1L);
    }

    @Test
    @DisplayName(
            "DiscoveryPrompt resolves seeded universe display names such as Amnesty 2 and falls back to tagged body ID when missing")
    void discoveryPromptResolvesSeededDisplayNameWithBodyIdFallback() {
        var catalogue = CoreTestCatalogues.economy();
        var amnestyP3 = BodyRef.planet(AMNESTY, 3);
        var amnestyP6 = BodyRef.planet(AMNESTY, 6);
        var jade = BodyRef.planet(AMNESTY, 7);

        var universe = new UniverseKnowledge(
                Map.of(HOME, "New Earth", amnestyP3, "Amnesty 2", jade, "Jade"),
                Map.of(AMNESTY, SystemKnowledge.EXPLORED),
                Map.of(
                        HOME,
                        PlanetKnowledge.EXPLORED,
                        amnestyP3,
                        PlanetKnowledge.DISCOVERABLE_MENTAL_RADAR,
                        jade,
                        PlanetKnowledge.DISCOVERABLE_OBSERVATORY),
                List.of(
                        new BodyKnowledge(HOME, true, 100, true),
                        new BodyKnowledge(amnestyP3, false, 0, false),
                        new BodyKnowledge(jade, false, 0, false)));

        var registry = OrderedEntityRegistry.<FacilityInstallation>create(EntityKind.FACILITY);
        registry.create(_ -> new FacilityInstallation(
                COMMAND_CENTRE,
                new FacilityInstallation.Site(HOME, 0, 0),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 900, 0, 100)));
        registry.create(_ -> new FacilityInstallation(
                FOOD_RESOURCES,
                new FacilityInstallation.Site(HOME, 4, 0),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 100, 0, 100)));

        var tech = new TechnologyIdeas(
                List.of(new InventionId("satellite"), new InventionId("mental-radar")),
                Map.of(
                        new InventionId("satellite"),
                        ResearchKnowledge.AVAILABLE,
                        new InventionId("mental-radar"),
                        ResearchKnowledge.DONE));

        var politics = new Politics(List.of(new Politics.Holding(HOME, new Politics.Player(), true)), List.of());
        var forces = new StartingForces(
                        List.of(LocalForce.of(HOME, Forces.UnitCounts.zero(), 10)),
                        List.of(),
                        List.of(),
                        false,
                        List.of(false, false, false, false))
                .instantiate(List.of());
        String moraleHex = String.format("%016x", Double.doubleToRawLongBits(50.0));
        var records = new OpeningRecords(
                List.of(new OpeningRecords.Colony(
                        "amnesty.p5", true, 5_000, 60, 1, moraleHex, ColonyHazardState.NONE, 0)),
                List.of(),
                Map.of(),
                List.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of());
        var strategic = new StrategicState(politics, forces, records, RetainedEconomyState.empty());

        var tape = new DrawTapeRandom(List.of(new DrawTapeEntry.Unsigned32(0L)));
        var initialised = new InitialisedCampaign(
                UUID.randomUUID(),
                HeroId.HERO_ONE,
                ImprovementSelections.allOff(),
                tape,
                6000,
                new GameDate(2928, 3, 29, 23),
                100,
                1_000L,
                OreAmounts.ZERO,
                10,
                1,
                universe,
                registry,
                tech,
                strategic);

        var lock = new SessionLock();
        var storage = SaveStorage.unavailable();
        lock.runLocked(() -> {
            var state = new CampaignState(lock, initialised, catalogue);
            int advanced = state.advanceOpportunity(
                    Phase.WAITING, Context.RUNNING, catalogue, 1L, NavigationScreen.COMMAND_ROOM, storage);
            assertThat(advanced).isEqualTo(1);
            assertThat(tape.drawCount()).isEqualTo(1L);

            PendingNoticeView notice = state.toPublicView().pendingNotice();
            assertThat(notice).isInstanceOf(PendingNoticeView.DiscoveryPrompt.class);
            var prompt = (PendingNoticeView.DiscoveryPrompt) notice;
            assertThat(prompt.bodyId()).isEqualTo("amnesty.p3");
            assertThat(prompt.currentName()).isEqualTo("Amnesty 2");
            assertThat(prompt.currentName()).isNotEqualTo("amnesty.p3");

            var noticeId = CampaignState.parseNoticeId(prompt.noticeId()).orElseThrow();
            assertThat(state.acknowledgeDiscoveryNaming(noticeId, "", storage)).isTrue();
            assertThat(state.toPublicView().knownBodies())
                    .anyMatch(kb -> kb.bodyId().equals("amnesty.p3") && "Amnesty 2".equals(kb.displayName()));
        });

        // Missing or blank display names in the lookup fall back cleanly to the tagged body ID.
        var fallbackColonies = new LinkedHashMap<BodyRef, ColonyState>();
        fallbackColonies.put(HOME, ColonyState.founded(5_000, 60, 1, 50.0, ColonyHazardState.NONE));
        var fallbackFacilities = FacilityManager.empty();
        fallbackFacilities.addSeeded(
                COMMAND_CENTRE,
                new FacilityInstallation.Site(HOME, 0, 0),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 900, 0, 100));
        fallbackFacilities.addSeeded(
                FOOD_RESOURCES,
                new FacilityInstallation.Site(HOME, 4, 0),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 100, 0, 100));
        var fallbackPlanets = new LinkedHashMap<BodyRef.Planet, PlanetKnowledge>();
        fallbackPlanets.put(HOME, PlanetKnowledge.EXPLORED);
        fallbackPlanets.put(amnestyP6, PlanetKnowledge.DISCOVERABLE_MENTAL_RADAR);
        var fallbackNames = Map.of("amnesty.p3", "Amnesty 2");
        var fallbackTape = new DrawTapeRandom(List.of(new DrawTapeEntry.Unsigned32(0L)));
        var fallbackDispatcher = HourSequence.builder(new GameDate(2928, 3, 29, 23), 100, tech, catalogue)
                .treasury(new Treasury(1_000L, 0))
                .stores(new Stores(HOME, OreStock.ZERO, Map.of(), Map.of(), new StorageAlertState()))
                .personnel(PersonnelState.initial())
                .facilities(fallbackFacilities)
                .forces(forces)
                .politics(politics)
                .colonies(fallbackColonies)
                .spaceLocal(SpaceLocalState.initial())
                .systemKnowledge(new LinkedHashMap<>(Map.of(AMNESTY, SystemKnowledge.EXPLORED)))
                .planetKnowledge(fallbackPlanets)
                .bodyDroids(new LinkedHashMap<>(Map.of(HOME, 0)))
                .bodyNameLookup(fallbackNames::get)
                .build();

        assertThat(fallbackDispatcher.opportunity(Phase.WAITING, Context.RUNNING, false, fallbackTape))
                .isEqualTo(1);
        var fallbackNotice = fallbackDispatcher.pendingNotification().orElseThrow();
        assertThat(fallbackNotice).isInstanceOf(HourSequence.DiscoveryNotification.class);
        var dn = (HourSequence.DiscoveryNotification) fallbackNotice;
        assertThat(dn.body()).isEqualTo(amnestyP6);
        assertThat(dn.currentName()).isEqualTo("amnesty.p6");
    }

    @Test
    @DisplayName(
            "Concurrent university course returns expose each completion notice before ticking, drawing, or promoting later courses")
    void concurrentCourseReturnsExposeEachNoticeBeforeAdvancingLaterCourses() {
        var catalogue = CoreTestCatalogues.economy();
        var tech = new TechnologyIdeas(
                catalogue.inventions().stream().map(inv -> inv.id()).toList(),
                Map.of(
                        new InventionId("satellite"),
                        ResearchKnowledge.UNKNOWN,
                        new InventionId("mental-radar"),
                        ResearchKnowledge.UNKNOWN));

        var memories = PersonnelCatalogue.allCandidates().stream()
                .map(c -> new PersonnelState.CandidateMemory(c.id(), c.startingExperience(), c.startingSkills()))
                .toList();
        var personnel = new PersonnelState(
                memories,
                Map.of(
                        StaffRole.PILOT, "bruce-jordan",
                        StaffRole.BUILDER, "arwen-nielson",
                        StaffRole.DEVELOPER, "sapphire-fox"),
                Map.of(StaffRole.PILOT, 10, StaffRole.BUILDER, 10, StaffRole.DEVELOPER, 10),
                new DisciplineLevels(1, 2, 2, 1),
                Map.of(
                        StaffRole.DEVELOPER, new CourseSlot(StaffRole.DEVELOPER, 2, 4),
                        StaffRole.BUILDER, new CourseSlot(StaffRole.BUILDER, 1, 0),
                        StaffRole.PILOT, new CourseSlot(StaffRole.PILOT, 1, 0)),
                Optional.empty(),
                0);

        var colonies = new LinkedHashMap<BodyRef, ColonyState>();
        colonies.put(HOME, ColonyState.founded(5_000, 60, 1, 50.0, ColonyHazardState.NONE));
        var facilities = FacilityManager.empty();
        facilities.addSeeded(
                COMMAND_CENTRE,
                new FacilityInstallation.Site(HOME, 0, 0),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 900, 0, 100));
        facilities.addSeeded(
                FOOD_RESOURCES,
                new FacilityInstallation.Site(HOME, 4, 0),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 100, 0, 100));
        var politics = new Politics(List.of(new Politics.Holding(HOME, new Politics.Player(), true)), List.of());
        var forces = new StartingForces(
                        List.of(LocalForce.of(HOME, Forces.UnitCounts.zero(), 10)),
                        List.of(),
                        List.of(),
                        false,
                        List.of(false, false, false, false))
                .instantiate(List.of());
        var planetKnowledge = new LinkedHashMap<BodyRef.Planet, PlanetKnowledge>();
        planetKnowledge.put(HOME, PlanetKnowledge.EXPLORED);
        var dispatcher = HourSequence.builder(new GameDate(2927, 8, 14, 1), 100, tech, catalogue)
                .treasury(new Treasury(1_000L, 0))
                .stores(new Stores(HOME, OreStock.ZERO, Map.of(), Map.of(), new StorageAlertState()))
                .personnel(personnel)
                .facilities(facilities)
                .forces(forces)
                .politics(politics)
                .colonies(colonies)
                .spaceLocal(SpaceLocalState.initial())
                .systemKnowledge(new LinkedHashMap<>(Map.of(AMNESTY, SystemKnowledge.EXPLORED)))
                .planetKnowledge(planetKnowledge)
                .bodyDroids(new LinkedHashMap<>(Map.of(HOME, 0)))
                .stationExpansionEnabled(true)
                .build();

        var tape = new DrawTapeRandom(List.of(
                new DrawTapeEntry.Word(100, 50), // passive pilot
                new DrawTapeEntry.Word(100, 50), // passive builder
                new DrawTapeEntry.Word(100, 50), // passive developer
                new DrawTapeEntry.Word(4, 2), // pilot course reward
                new DrawTapeEntry.Word(4, 1), // builder course reward
                new DrawTapeEntry.Word(100, 50), // civil resistance on HOME
                new DrawTapeEntry.Word(5, 0), // recon HOME
                new DrawTapeEntry.Unsigned32(0xFFFF_FFFFL), // discovery miss
                new DrawTapeEntry.Word(100, 50), // droid HOME energon? (founded colony skips <30 draws)
                new DrawTapeEntry.Word(100, 50)));
        assertThat(dispatcher.opportunity(Phase.WAITING, Context.RUNNING, false, tape))
                .isEqualTo(1);

        // First notice: PILOT completes first (canonical StaffRole order despite reversed insertion);
        // BUILDER stays away with 1h left and XP 10; DEVELOPER stays at 2h until BUILDER settles.
        var first = (HourSequence.CourseNotification)
                dispatcher.pendingNotification().orElseThrow();
        assertThat(first.role()).isEqualTo(StaffRole.PILOT);
        assertThat(tape.drawCount()).isEqualTo(4L);
        assertThat(personnel.experience(StaffRole.PILOT)).isEqualTo(30);
        assertThat(personnel.isAvailable(StaffRole.PILOT)).isTrue();
        assertThat(personnel.isAway(StaffRole.BUILDER)).isTrue();
        assertThat(personnel.experience(StaffRole.BUILDER)).isEqualTo(10);
        assertThat(personnel.courses().keySet()).containsExactly(StaffRole.BUILDER, StaffRole.DEVELOPER);
        assertThat(personnel.course(StaffRole.BUILDER).orElseThrow().remainingHours())
                .isEqualTo(1);
        assertThat(personnel.course(StaffRole.DEVELOPER).orElseThrow().remainingHours())
                .isEqualTo(2);

        // Acknowledge PILOT -> second notice: BUILDER returns; DEVELOPER still has 2h (not decremented yet).
        assertThat(dispatcher.acknowledge(first.id(), tape)).isTrue();
        var second = (HourSequence.CourseNotification)
                dispatcher.pendingNotification().orElseThrow();
        assertThat(second.role()).isEqualTo(StaffRole.BUILDER);
        assertThat(tape.drawCount()).isEqualTo(5L);
        assertThat(personnel.experience(StaffRole.BUILDER)).isEqualTo(30);
        assertThat(personnel.isAvailable(StaffRole.BUILDER)).isTrue();
        assertThat(personnel.course(StaffRole.PILOT)).isEmpty();
        assertThat(personnel.course(StaffRole.BUILDER)).isEmpty();
        assertThat(personnel.course(StaffRole.DEVELOPER).orElseThrow().remainingHours())
                .isEqualTo(2);

        // Acknowledge BUILDER -> DEVELOPER ticks to 1h without double-ticking.
        assertThat(dispatcher.acknowledge(second.id(), tape)).isTrue();
        assertThat(dispatcher.pendingNotification()).isEmpty();
        assertThat(personnel.courses()).containsOnlyKeys(StaffRole.DEVELOPER);
        assertThat(personnel.course(StaffRole.DEVELOPER)).get().satisfies(slot -> {
            assertThat(slot.role()).isEqualTo(StaffRole.DEVELOPER);
            assertThat(slot.remainingHours()).isEqualTo(1);
        });
    }

    @Test
    @DisplayName(
            "Multiple active research projects stop at the first completion notice, clear active selection unconditionally, and delay later projects until ACK")
    void researchStepsOneInventionPerCompletionNoticeAndClearsActiveSelection() {
        var catalogue = CoreTestCatalogues.economy();
        var satId = new InventionId("satellite");
        var radarId = new InventionId("mental-radar");
        var tech = new TechnologyIdeas(
                List.of(satId, radarId),
                Map.of(satId, ResearchKnowledge.DEVELOPING, radarId, ResearchKnowledge.DEVELOPING));
        var research = ResearchManager.restoreActive(tech, Map.of(satId, 1_000, radarId, 1_000), radarId);

        var personnel = PersonnelState.initial();
        assertThat(personnel.hire("thomas-dempsey", new Treasury(50_000L, 0))).isEqualTo(HireResult.HIRED);

        var colonies = new LinkedHashMap<BodyRef, ColonyState>();
        colonies.put(HOME, ColonyState.founded(5_000, 60, 1, 50.0, ColonyHazardState.NONE));
        var facilities = FacilityManager.empty();
        facilities.addSeeded(
                COMMAND_CENTRE,
                new FacilityInstallation.Site(HOME, 0, 0),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 900, 0, 100));
        facilities.addSeeded(
                FOOD_RESOURCES,
                new FacilityInstallation.Site(HOME, 4, 0),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 100, 0, 100));
        var politics = new Politics(List.of(new Politics.Holding(HOME, new Politics.Player(), true)), List.of());
        var forces = new StartingForces(
                        List.of(LocalForce.of(HOME, Forces.UnitCounts.zero(), 10)),
                        List.of(),
                        List.of(),
                        false,
                        List.of(false, false, false, false))
                .instantiate(List.of());
        var planetKnowledge = new LinkedHashMap<BodyRef.Planet, PlanetKnowledge>();
        planetKnowledge.put(HOME, PlanetKnowledge.EXPLORED);

        var dispatcher = HourSequence.builder(new GameDate(2927, 8, 14, 1), 100, tech, catalogue)
                .treasury(new Treasury(1_000L, 0))
                .stores(new Stores(HOME, OreStock.ZERO, Map.of(), Map.of(), new StorageAlertState()))
                .personnel(personnel)
                .facilities(facilities)
                .forces(forces)
                .politics(politics)
                .colonies(colonies)
                .spaceLocal(SpaceLocalState.initial())
                .systemKnowledge(new LinkedHashMap<>(Map.of(AMNESTY, SystemKnowledge.EXPLORED)))
                .planetKnowledge(planetKnowledge)
                .bodyDroids(new LinkedHashMap<>(Map.of(HOME, 0)))
                .researchManager(research)
                .manufacturing(ManufacturingState.empty(catalogue, 10))
                .reconnaissance(ReconnaissanceState.initialise(catalogue, Map.of()))
                .build();

        var tape = new DrawTapeRandom(List.of(
                new DrawTapeEntry.Word(100, 50), // passive developer
                new DrawTapeEntry.Word(5, 0), // recon HOME (infoLevel 0 -> draws word(5))
                new DrawTapeEntry.Unsigned32(0xFFFF_FFFFL)));
        assertThat(dispatcher.opportunity(Phase.WAITING, Context.RUNNING, true, tape))
                .isEqualTo(1);

        // First completion notice is Satellite; activeResearch is unconditionally cleared and Mental Radar is
        // untouched!
        var first = (HourSequence.ResearchCompletedNotification)
                dispatcher.pendingNotification().orElseThrow();
        assertThat(first.invention()).isEqualTo(satId);
        assertThat(tech.knowledge(satId)).isEqualTo(ResearchKnowledge.DONE);
        assertThat(research.remainingWork(satId)).isZero();
        assertThat(research.activeResearch()).isEmpty();
        assertThat(tech.knowledge(radarId)).isEqualTo(ResearchKnowledge.DEVELOPING);
        assertThat(research.remainingWork(radarId)).isEqualTo(1_000);

        // Acknowledge Satellite -> Mental Radar advances and emits its own completion notice.
        assertThat(dispatcher.acknowledge(first.id(), tape)).isTrue();
        var second = (HourSequence.ResearchCompletedNotification)
                dispatcher.pendingNotification().orElseThrow();
        assertThat(second.invention()).isEqualTo(radarId);
        assertThat(tech.knowledge(radarId)).isEqualTo(ResearchKnowledge.DONE);
        assertThat(research.remainingWork(radarId)).isZero();

        assertThat(dispatcher.acknowledge(second.id(), tape)).isTrue();
        assertThat(dispatcher.pendingNotification()).isEmpty();
    }
}
