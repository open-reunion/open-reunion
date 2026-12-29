package org.openreunion.session.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.colonies.ColonyState;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.technology.InventionDefinition;
import org.openreunion.definitions.universe.BodyDefinition;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.EntityKind;
import org.openreunion.entity.OrderedEntityRegistry;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.facilities.SurfaceTerrain;
import org.openreunion.forces.FleetCargo;
import org.openreunion.forces.FleetComposition;
import org.openreunion.forces.FleetUnitSlot;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.LocalForce;
import org.openreunion.forces.Forces.StartingForces;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.forces.Forces.UnitWeapons;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.initialisation.CampaignInitialiser.InitialisedCampaign;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.HeroId;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.OreKind;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.CampaignSnapshot.BodyKnowledge;
import org.openreunion.persistence.CampaignSnapshot.UniverseKnowledge;
import org.openreunion.persistence.ContinuationKind;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.RetainedEconomyState.PersonnelSnapshot;
import org.openreunion.persistence.RetainedEconomyState.SpaceLocalSnapshot;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.StrategicState;
import org.openreunion.politics.Politics;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.random.DrawTapeEntry;
import org.openreunion.random.DrawTapeRandom;
import org.openreunion.random.ReunionLcg32;
import org.openreunion.random.SemanticRandom;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FacilityView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.stores.OreStock;
import org.openreunion.technology.TechnologyIdeas;
import org.openreunion.testing.CoreTestCatalogues;
import org.openreunion.testing.SnapshotSaveStorage;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Context;
import org.openreunion.time.OpportunityGate.Phase;

class RemoteFreightCoreTest {
    private static final SystemId AMNESTY = new SystemId("amnesty");
    private static final BodyRef.Planet HOME = BodyRef.planet(AMNESTY, 5);
    private static final BodyRef APOLLO = BodyRef.moon(AMNESTY, 5, 1);
    private static final BodyRef.Planet KLLATOO = BodyRef.planet(AMNESTY, 2);
    private static final BodyRef.Planet UNSUITABLE = BodyRef.planet(AMNESTY, 3);
    private static final BodyRef.Planet GAS_PLANET = BodyRef.planet(AMNESTY, 6);

    @Test
    @DisplayName(
            "ADD MINER STATION honours moon-ignoring Trade AtLocation, splits Control Centre notice before auto-place, grants transient Info 60->70 normalised at midnight, and gates Control Centre on Physics 4")
    void deployMinerStationControlCentreAndMidnightNormalisation() {
        var catalogue = CoreTestCatalogues.remoteFreight();
        var tape = new DrawTapeRandom(List.of(
                // Control Centre idea schedule 20 + word(40) = 25
                new DrawTapeEntry.Word(40, 5),
                // Kind 25 auto-place after ACK: BuildLeft = 100 + word(60) = 112, Output = 40 + word(80) = 60
                new DrawTapeEntry.Word(60, 12),
                new DrawTapeEntry.Word(80, 20)));
        var fallback = new ReunionLcg32(99L);
        var rng = new SemanticRandom() {
            private int calls = 0;

            @Override
            public int nextWord(int bound) {
                calls++;
                return calls <= 3 ? tape.nextWord(bound) : fallback.nextWord(bound);
            }

            @Override
            public long nextUnsigned32() {
                calls++;
                return fallback.nextUnsigned32();
            }

            @Override
            public long stateUnsigned() {
                return fallback.stateUnsigned();
            }

            @Override
            public long drawCount() {
                return calls;
            }
        };
        var forces = startingForcesWithTradeGroup(HOME, 1, 2); // 1 Transfer ship, 2 Miner Stations
        var rig = buildRig(
                catalogue,
                forces,
                Map.of(HOME, ColonyState.founded(2_000, 20, 1, 50.0, ColonyHazardState.NONE)),
                Map.of(APOLLO, new BodyKnowledge(APOLLO, true, 60, true)),
                Map.of(
                        new InventionId("miner-station"), ResearchKnowledge.DONE,
                        new InventionId("transfer-ship"), ResearchKnowledge.DONE,
                        new InventionId("control-centre"), ResearchKnowledge.UNKNOWN),
                new DisciplineLevels(3, 3, 4, 2), // Thomas Physics 3 (< 4)
                200_000L,
                OreAmounts.ZERO,
                Map.of(),
                new GameDate(2927, 1, 1, 22),
                rng);

        // Trade group sits at HOME (amnesty.p5) while deploying on APOLLO (amnesty.p5.m1) — moon-ignoring (1,5) match.
        assertApplied(rig, new GameCommand.OpenColonyInfo());
        assertApplied(rig, new GameCommand.SelectBody(APOLLO.toBodyId().value()));
        assertApplied(rig, new GameCommand.DeployMinerStation(APOLLO.toBodyId().value()));

        // BEFORE ACK of blocking line 4: Owner=1, Droids=1, 1 station deducted, InfoLevel 60->70, NO Kind 25 yet, save
        // deferred!
        var beforeAck = active(rig);
        assertThat(beforeAck.pendingNotice())
                .isEqualTo(new PendingNoticeView.StoryMessageLine(
                        "notice#1", 4, APOLLO.toBodyId().value()));
        BodyEconomyView apolloBefore =
                beforeAck.economy().body(APOLLO.toBodyId().value()).orElseThrow();
        assertThat(apolloBefore.ownedByPlayer()).isTrue();
        assertThat(apolloBefore.deployedDroids()).isEqualTo(1);
        assertThat(apolloBefore.storageCapacityPerOre()).isEqualTo(10_000L);
        assertThat(beforeAck.knownBodies().stream()
                        .filter(b -> b.bodyId().equals(APOLLO.toBodyId().value()))
                        .findFirst()
                        .orElseThrow()
                        .infoLevel())
                .isEqualTo(70);
        assertThat(fleetById(rig, "1").slots().get(0).attachments().get(3)).isEqualTo(1);
        assertThat(beforeAck.economy().facilities().stream()
                        .filter(f -> f.bodyId().equals(APOLLO.toBodyId().value())))
                .isEmpty();

        // Manual save defers while line 4 blocking notice is pending.
        assertApplied(rig, new GameCommand.RequestSave(1, "req-station"));
        assertThat(rig.saves.snapshotOf(new SaveSlot.ManualSlot(1))).isEmpty();

        // ACK line 4 -> places unplaced Kind 25 (255,255 since not on COLONY_SURFACE), draws BuildLeft/Output, flushes
        // deferred save!
        assertApplied(rig, new GameCommand.AcknowledgeNotice("notice#1"));
        var afterAck = active(rig);
        assertThat(afterAck.pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(rig.saves.snapshotOf(new SaveSlot.ManualSlot(1))).isPresent();
        FacilityView stationFacility = afterAck.economy().facilities().stream()
                .filter(f -> f.bodyId().equals(APOLLO.toBodyId().value()))
                .findFirst()
                .orElseThrow();
        assertThat(stationFacility.typeId()).isEqualTo("miner-station");
        assertThat(stationFacility.column()).isEqualTo(SurfaceTerrain.UNPLACED_COORD);
        assertThat(stationFacility.row()).isEqualTo(SurfaceTerrain.UNPLACED_COORD);
        assertThat(stationFacility.remainingWork()).isEqualTo(112);

        // Hour 23 (non-midnight): transient Info 70 is preserved without normalisation.
        advanceAndAckAll(rig);
        assertThat(active(rig).date().hour()).isEqualTo(23);
        assertThat(bodyInfoLevel(rig, APOLLO)).isEqualTo(70);

        // Hour 0 (midnight): transient Info 70 normalises to 60 without recon draws.
        advanceAndAckAll(rig);
        assertThat(active(rig).date().hour()).isZero();
        assertThat(bodyInfoLevel(rig, APOLLO)).isEqualTo(60);

        // Deploying a second time on Apollo refuses (already owned / droids > 0).
        assertRejected(rig, new GameCommand.DeployMinerStation(APOLLO.toBodyId().value()));
    }

    @Test
    @DisplayName(
            "ADD MINER STATION skips Kind 25 facility creation on surface-factor-0 bodies while keeping outpost, and stalls Control Centre at 5000 when Physics < 4")
    void surfaceFactorZeroSkipsFacilityAndControlCentrePhysicsGate() {
        var catalogue = CoreTestCatalogues.remoteFreight();
        // UNSUITABLE has surface profile 'too-hot' (factor 0 for miner-station, colonisable=false)
        var rng = new ReunionLcg32(11L);
        var forces = startingForcesWithTradeGroup(UNSUITABLE, 1, 1);
        var rig = buildRig(
                catalogue,
                forces,
                Map.of(HOME, ColonyState.founded(2_000, 20, 1, 50.0, ColonyHazardState.NONE)),
                Map.of(
                        UNSUITABLE, new BodyKnowledge(UNSUITABLE, true, 20, true),
                        APOLLO, new BodyKnowledge(APOLLO, true, 60, true)),
                Map.of(
                        new InventionId("miner-station"), ResearchKnowledge.DONE,
                        new InventionId("transfer-ship"), ResearchKnowledge.DONE,
                        new InventionId("control-centre"), ResearchKnowledge.AVAILABLE),
                new DisciplineLevels(3, 3, 4, 2), // Physics 3 (< 4)
                300_000L,
                OreAmounts.ZERO,
                Map.of(),
                new GameDate(2927, 1, 1, 0),
                rng);

        // Factor 0 body: deploys outpost (Owner=1, Droids=1, no notice), creates NO facility, consumes 0 facility RNG
        // draws!
        long drawsBeforeDeploy = drawCount(rig);
        assertApplied(rig, new GameCommand.OpenColonyInfo());
        assertApplied(
                rig, new GameCommand.DeployMinerStation(UNSUITABLE.toBodyId().value()));
        assertThat(active(rig).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        BodyEconomyView unsuitableView =
                active(rig).economy().body(UNSUITABLE.toBodyId().value()).orElseThrow();
        assertThat(unsuitableView.ownedByPlayer()).isTrue();
        assertThat(unsuitableView.deployedDroids()).isEqualTo(1);
        assertThat(unsuitableView.storageCapacityPerOre()).isEqualTo(10_000L);
        assertThat(active(rig).economy().facilities()).isEmpty();
        assertThat(drawCount(rig)).isEqualTo(drawsBeforeDeploy);

        // Start Control Centre research with Thomas (Physics 3 < 4) -> stalls once rem <= 5000 (at 4924).
        assertApplied(rig, new GameCommand.OpenResearch());
        assertApplied(rig, new GameCommand.ToggleResearch("control-centre"));
        for (int h = 0; h < 60; h++) {
            advanceAndAckAll(rig);
        }
        var stalled = active(rig).economy().research().projects().stream()
                .filter(p -> p.inventionId().equals("control-centre"))
                .findFirst()
                .orElseThrow();
        assertThat(stalled.knowledge()).isEqualTo(ResearchKnowledge.DEVELOPING);
        assertThat(stalled.remainingWork()).isEqualTo(4_924);
        assertThat(stalled.completedPercent()).isEqualTo(50);
        // Advancing further hours with Physics 3 makes zero additional progress.
        for (int h = 0; h < 20; h++) {
            advanceAndAckAll(rig);
        }
        var stillStalled = active(rig).economy().research().projects().stream()
                .filter(p -> p.inventionId().equals("control-centre"))
                .findFirst()
                .orElseThrow();
        assertThat(stillStalled.remainingWork()).isEqualTo(4_924);

        // Replace with Physics-4+ developer -> completes Control Centre to DONE!
        assertApplied(rig, new GameCommand.OpenPersonnel());
        assertApplied(rig, new GameCommand.HireCandidate("klaatoo"));
        for (int h = 0; h < 30; h++) {
            advanceAndAckAll(rig);
            if (active(rig).economy().research().projects().stream()
                    .anyMatch(
                            p -> p.inventionId().equals("control-centre") && p.knowledge() == ResearchKnowledge.DONE)) {
                break;
            }
        }
        var completed = active(rig).economy().research().projects().stream()
                .filter(p -> p.inventionId().equals("control-centre"))
                .findFirst()
                .orElseThrow();
        assertThat(completed.knowledge()).isEqualTo(ResearchKnowledge.DONE);
        assertThat(completed.remainingWork()).isZero();
    }

    @Test
    @DisplayName(
            "Cargo ore and item transfers enforce docking, custody, Spaceport, pf==0 block, ship cargo capacity, signed overfull maths, and DISBAND cargo guard")
    void cargoAndItemTransferRulesAndDisbandGuard() {
        var catalogue = CoreTestCatalogues.remoteFreight();
        // KLLATOO is a founded remote colony WITH a finished unpowered Spaceport and NO local force (pf == 0)
        // initially.
        // APOLLO is an owned outpost with 1 station and mined ore stock.
        var rig = buildRig(
                catalogue,
                startingForcesWithTradeGroup(APOLLO, 1, 0),
                Map.of(
                        HOME, ColonyState.founded(2_000, 20, 1, 50.0, ColonyHazardState.NONE),
                        KLLATOO, ColonyState.founded(2_000, 10, 1, 50.0, ColonyHazardState.NONE)),
                Map.of(
                        APOLLO, new BodyKnowledge(APOLLO, true, 60, true),
                        KLLATOO, new BodyKnowledge(KLLATOO, true, 60, true)),
                Map.of(
                        new InventionId("miner-station"), ResearchKnowledge.DONE,
                        new InventionId("transfer-ship"), ResearchKnowledge.DONE,
                        new InventionId("miner-droid"), ResearchKnowledge.DONE,
                        new InventionId("hunter"), ResearchKnowledge.DONE),
                new DisciplineLevels(3, 3, 4, 2),
                200_000L,
                new OreAmounts(10_500, 0, 0, 0, 0, 0),
                Map.of("miner-droid", 3, "hunter", 1),
                new GameDate(2927, 1, 1, 0),
                new ReunionLcg32(7L));

        // Seed remote ore on APOLLO (1,500 Energon) and an unpowered finished Spaceport on HOME and KLLATOO.
        rig.lock.runLocked(() -> {
            rig.campaign.acceptTestStoresAndOutpost(APOLLO, new OreStock(0, 1_500, 0, 0, 0, 0), 1);
            rig.campaign.addTestSpaceport(HOME, false);
            rig.campaign.addTestSpaceport(KLLATOO, false);
        });

        String fleetId = "1";
        assertApplied(rig, new GameCommand.OpenFleetControl());
        assertApplied(rig, new GameCommand.OpenCargoManifest());

        // Fleet is ORBITING Apollo -> transfer refused until docked!
        assertRejected(rig, new GameCommand.TransferCargoOre(fleetId, OreKind.ENERGON, false, false));

        // Dock at Apollo -> held-left loads 100, then full load loads remaining 400 (1 Transfer ship = 500 t capacity).
        assertApplied(rig, new GameCommand.OpenFleetControl());
        assertApplied(rig, new GameCommand.ToggleFleetLaunchOrDock(fleetId));
        assertApplied(rig, new GameCommand.OpenCargoManifest());
        assertApplied(rig, new GameCommand.TransferCargoOre(fleetId, OreKind.ENERGON, false, true)); // +100
        assertThat(fleetById(rig, fleetId).cargoOres().energon()).isEqualTo(100L);
        assertApplied(rig, new GameCommand.TransferCargoOre(fleetId, OreKind.ENERGON, false, false)); // +400 (room=400)
        assertThat(fleetById(rig, fleetId).cargoOres().energon()).isEqualTo(500L);
        assertThat(bodyOres(rig, APOLLO).energon()).isEqualTo(1_000L);

        // Zero-move click when room is 0 -> Applied with no-op (no crash, unchanged amounts).
        CommandDispatchResult zeroMove =
                submit(rig, new GameCommand.TransferCargoOre(fleetId, OreKind.ENERGON, false, false));
        assertThat(zeroMove).isInstanceOf(CommandDispatchResult.Applied.class);
        assertThat(((CommandDispatchResult.Applied) zeroMove).changedIdentities())
                .isEmpty();

        // Item transfer on Apollo (outpost, not founded colony) -> rejected with SPACEPORT_REQUIRED.
        CommandDispatchResult noSpaceportOnOutpost = submit(rig, new GameCommand.TransferCargoItem(fleetId, 12, false));
        LocalisedText expectedSpaceport = LocalisedText.of(TextKey.REJECT_TRANSFER_SPACEPORT);
        assertThat(noSpaceportOnOutpost)
                .isEqualTo(new CommandDispatchResult.Rejected(
                        RejectionReason.SPACEPORT_REQUIRED,
                        TextCatalogue.keyEcho().format(expectedSpaceport),
                        expectedSpaceport));

        // Unload 500 on Apollo, then test cargo-capacity clamping vector:
        // fleet cargo=900 (2 Transfer ships => 1000 cap? Need room=1000 => 4 Transfer ships => 2000 cap, 1000 room),
        // planetCap=1000, available=500 -> loads 500 (cargo=1400 > planetCap)!
        assertApplied(rig, new GameCommand.TransferCargoOre(fleetId, OreKind.ENERGON, true, false));
        assertThat(fleetById(rig, fleetId).cargoOres().energon()).isZero();
        rig.lock.runLocked(() -> {
            rig.campaign.setTestFleetForCargoTest(fleetId, HOME, 4, new OreStock(900, 0, 0, 0, 0, 0));
            rig.campaign.setTestLocalCapacity(HOME, 1); // planetCap = 1,000 t
        });
        // Set HOME Detoxin to 500 so available=500, cargo=900, shipCap=2000 (room=1100), planetCap=1000 -> loads 500!
        rig.lock.runLocked(() -> rig.campaign.setTestHomeOre(OreKind.DETOXIN, 500));
        assertApplied(rig, new GameCommand.TransferCargoOre(fleetId, OreKind.DETOXIN, false, false));
        assertThat(fleetById(rig, fleetId).cargoOres().detoxin()).isEqualTo(1_400L);
        assertThat(active(rig).resources().detoxin()).isZero();

        // Overfull planet (store=1,200 > planetCap=1,000) on Ship->Planet unload -> negative transfer (-200) pulls 200
        // to ship!
        rig.lock.runLocked(() -> rig.campaign.setTestHomeOre(OreKind.DETOXIN, 1_200));
        assertApplied(rig, new GameCommand.TransferCargoOre(fleetId, OreKind.DETOXIN, true, false));
        assertThat(fleetById(rig, fleetId).cargoOres().detoxin()).isEqualTo(1_600L);
        assertThat(active(rig).resources().detoxin()).isEqualTo(1_000L);

        // Permissive hull removal on Descriptor 22 while cargo is loaded -> reduces shipCap below shipUsed (room < 0),
        // and DISBAND UNIT (37) remains blocked while cargo > 0!
        assertApplied(rig, new GameCommand.OpenGroupComposition(false));
        assertRejected(rig, new GameCommand.DisbandFleetGroup(fleetId));
        assertApplied(
                rig,
                new GameCommand.AdjustGroupUnit(
                        fleetId,
                        FleetEquipmentCategory.TRADE_SHIPS,
                        0,
                        -3)); // 4 -> 1 Transfer ship (cap=500, used=1600, room=-1100)
        assertThat(fleetById(rig, fleetId).cargoCapacityTonnes()).isEqualTo(500L);
        assertThat(fleetById(rig, fleetId).usedCargoSpaceTonnes()).isEqualTo(1_600L);

        // Overfull ship (room = -1100 < 0) on Planet->Ship load -> negative transfer (-1100) pushes 1100 onto planet!
        assertApplied(rig, new GameCommand.OpenCargoManifest());
        assertApplied(rig, new GameCommand.TransferCargoOre(fleetId, OreKind.DETOXIN, false, false));
        assertThat(fleetById(rig, fleetId).cargoOres().detoxin()).isEqualTo(500L);
        assertThat(active(rig).resources().detoxin()).isEqualTo(2_100L);

        // Reset HOME Detoxin below capacity so unloading frees all 500 ship room cleanly; finished unpowered Spaceport
        // IS valid for 1-piece item transfer at HOME, while DISBAND UNIT rejects loaded items too.
        rig.lock.runLocked(() -> rig.campaign.setTestHomeOre(OreKind.DETOXIN, 0));
        assertApplied(
                rig,
                new GameCommand.TransferCargoOre(fleetId, OreKind.DETOXIN, true, false)); // unload all 500 -> room=500
        assertApplied(rig, new GameCommand.TransferCargoItem(fleetId, 12, false)); // load 1 miner-droid (500 t)
        assertThat(fleetById(rig, fleetId).cargoItems().get(12)).isEqualTo(1);
        assertThat(active(rig).economy().homeItemStock().get("miner-droid")).isEqualTo(2);
        assertApplied(rig, new GameCommand.OpenGroupComposition(false));
        assertRejected(rig, new GameCommand.DisbandFleetGroup(fleetId));
        assertApplied(rig, new GameCommand.OpenCargoManifest());
        // Unloading 1 miner-droid returns to HOME stock, and DISBAND UNIT now succeeds once cargo & items are empty.
        assertApplied(rig, new GameCommand.TransferCargoItem(fleetId, 12, true));
        assertThat(fleetById(rig, fleetId).cargoItems().get(12)).isZero();
        assertThat(active(rig).economy().homeItemStock().get("miner-droid")).isEqualTo(3);

        // Remote colony KLLATOO with finished Spaceport and pf == 0 (no local force) blocks BOTH directions with
        // NO_REMOTE_LOCAL_FORCE!
        rig.lock.runLocked(() -> rig.campaign.setTestFleetForCargoTest(fleetId, KLLATOO, 1, OreStock.ZERO));
        assertThat(submit(rig, new GameCommand.TransferCargoItem(fleetId, 12, false)))
                .isInstanceOf(CommandDispatchResult.Rejected.class)
                .extracting(r -> ((CommandDispatchResult.Rejected) r).reason())
                .isEqualTo(RejectionReason.NO_REMOTE_LOCAL_FORCE);
        assertThat(submit(rig, new GameCommand.TransferCargoItem(fleetId, 12, true)))
                .isInstanceOf(CommandDispatchResult.Rejected.class)
                .extracting(r -> ((CommandDispatchResult.Rejected) r).reason())
                .isEqualTo(RejectionReason.NO_REMOTE_LOCAL_FORCE);
        rig.lock.runLocked(() -> rig.campaign.setTestFleetForCargoTest(fleetId, HOME, 1, OreStock.ZERO));
        assertApplied(rig, new GameCommand.OpenGroupComposition(false));
        assertApplied(rig, new GameCommand.AdjustGroupUnit(fleetId, FleetEquipmentCategory.TRADE_SHIPS, 0, -1));
        assertApplied(rig, new GameCommand.DisbandFleetGroup(fleetId));
        assertThat(active(rig).economy().fleets().playerFleets()).isEmpty();
        NavigationScreen afterDisband = rig.lock.supplyLocked(() -> rig.preState.activeScreen());
        assertThat(afterDisband).isEqualTo(NavigationScreen.SHIP_INFO);
    }

    @Test
    @DisplayName(
            "Off-home LocalForce warehouse backs remote DeployMinerDroid and military equip with zero home stock while rejecting home-only hulls")
    void offHomeLocalForceWarehouseSupportsRemoteDeployAndEquip() {
        var catalogue = CoreTestCatalogues.remoteFreight();
        var remoteItems = List.of(2, 0, 0, 0, 0, 0, 0, 0, 3, 0, 0, 0, 2);
        Forces base = new StartingForces(
                        List.of(
                                LocalForce.of(HOME, UnitCounts.zero(), 10),
                                new LocalForce(
                                        KLLATOO,
                                        "Planet forces",
                                        UnitCounts.zero(),
                                        UnitWeapons.zero(),
                                        10,
                                        remoteItems)),
                        List.of(),
                        List.of(),
                        true,
                        List.of(true, true, true, true))
                .instantiate(List.of(new FactionId("jaanosian")));
        var fighterCreate = base.createPlayerFleet("Strike 1", FleetKind.ARMY, KLLATOO);
        String fighterId = fighterCreate.created().id().sequenceDecimal();
        var tradeCreate = fighterCreate.forces().createPlayerFleet("Hauler 1", FleetKind.TRADE, KLLATOO);
        String tradeId = tradeCreate.created().id().sequenceDecimal();
        Forces forces = tradeCreate
                .forces()
                .updatePlayerFleet(
                        fighterCreate.created().id(),
                        f -> new PlayerFleet(
                                f.name(),
                                FleetKind.ARMY,
                                FleetStatus.DOCKED,
                                KLLATOO,
                                0,
                                0,
                                0,
                                FleetComposition.empty(),
                                FleetCargo.empty()))
                .updatePlayerFleet(
                        tradeCreate.created().id(),
                        f -> new PlayerFleet(
                                f.name(),
                                FleetKind.TRADE,
                                FleetStatus.DOCKED,
                                KLLATOO,
                                0,
                                0,
                                0,
                                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(1, 0, 0, 0, 0)),
                                FleetCargo.empty()));

        var seededFacilities = OrderedEntityRegistry.<FacilityInstallation>create(EntityKind.FACILITY);
        seededFacilities.create(_ -> new FacilityInstallation(
                new FacilityTypeId("miner-station"),
                new FacilityInstallation.Site(KLLATOO, 6, 6),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 0, 0, 100)));

        var rig = buildRig(
                catalogue,
                forces,
                Map.of(
                        HOME, ColonyState.founded(2_000, 20, 1, 50.0, ColonyHazardState.NONE),
                        KLLATOO, ColonyState.founded(2_000, 10, 1, 50.0, ColonyHazardState.NONE)),
                Map.of(KLLATOO, new BodyKnowledge(KLLATOO, true, 100, true)),
                Map.of(
                        new InventionId("miner-droid"), ResearchKnowledge.DONE,
                        new InventionId("hunter"), ResearchKnowledge.DONE,
                        new InventionId("laser-cannon"), ResearchKnowledge.DONE,
                        new InventionId("transfer-ship"), ResearchKnowledge.DONE,
                        new InventionId("miner-station"), ResearchKnowledge.DONE),
                new DisciplineLevels(3, 3, 4, 2),
                200_000L,
                OreAmounts.ZERO,
                Map.of(), // Zero home stock!
                new GameDate(2927, 1, 1, 0),
                new ReunionLcg32(19L),
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true),
                seededFacilities);
        rig.lock.runLocked(() -> {
            rig.campaign.addTestSpaceport(KLLATOO, false);
            rig.campaign.acceptTestStoresAndOutpost(KLLATOO, OreStock.ZERO, 0);
        });

        // Deploy a miner droid on KLLATOO from remote LocalForce.items[12] with zero home stock.
        assertApplied(rig, new GameCommand.SelectBody(KLLATOO.toBodyId().value()));
        assertApplied(rig, new GameCommand.OpenColonySurface());
        assertApplied(rig, new GameCommand.DeployMinerDroid(KLLATOO.toBodyId().value()));
        var kllatooView = active(rig).economy().body(KLLATOO.toBodyId().value()).orElseThrow();
        assertThat(kllatooView.deployedDroids()).isEqualTo(1);
        int droidsLeft = active(rig).localForces().stream()
                .filter(lf -> lf.bodyId().equals(KLLATOO.toBodyId().value()))
                .findFirst()
                .orElseThrow()
                .items()
                .get(12);
        assertThat(droidsLeft).isEqualTo(1);

        // Equip Hunter (items[0]) and Laser Cannon (items[8]) off-home with zero home stock;
        // home-only units/attachments (Transfer ship & Miner station, remoteStockIndex == 0) must reject.
        assertApplied(rig, new GameCommand.OpenShipInfo());
        assertApplied(rig, new GameCommand.OpenGroupComposition(false));
        assertApplied(rig, new GameCommand.AdjustGroupUnit(fighterId, FleetEquipmentCategory.SPACE_SHIPS, 0, 1));
        assertApplied(
                rig, new GameCommand.AdjustGroupAttachment(fighterId, FleetEquipmentCategory.SPACE_SHIPS, 0, 0, 1));
        assertThat(fleetById(rig, fighterId).slots().stream()
                        .filter(s -> s.row() == 0 && s.slotIndex() == 0)
                        .findFirst()
                        .orElseThrow())
                .satisfies(s -> {
                    assertThat(s.count()).isEqualTo(1);
                    assertThat(s.attachments().get(0)).isEqualTo(1);
                });
        var kllatooForce = active(rig).localForces().stream()
                .filter(lf -> lf.bodyId().equals(KLLATOO.toBodyId().value()))
                .findFirst()
                .orElseThrow();
        assertThat(kllatooForce.items().get(0)).isEqualTo(1);
        assertThat(kllatooForce.items().get(8)).isEqualTo(2);

        assertRejected(rig, new GameCommand.AdjustGroupUnit(tradeId, FleetEquipmentCategory.TRADE_SHIPS, 0, 1));
        assertRejected(
                rig, new GameCommand.AdjustGroupAttachment(tradeId, FleetEquipmentCategory.TRADE_SHIPS, 0, 3, 1));
    }

    @Test
    @DisplayName(
            "DeployMinerStation enforces screen whitelist and matched watched surface, and without STATION_EXPANSION keeps 10,000 t and 1-station limit")
    void deployMinerStationScreenWatchGuardAndDeferredExpansion() {
        var catalogue = CoreTestCatalogues.remoteFreight();
        var rig = buildRig(
                catalogue,
                startingForcesWithTradeGroup(HOME, 1, 2),
                Map.of(HOME, ColonyState.founded(2_000, 20, 1, 50.0, ColonyHazardState.NONE)),
                Map.of(APOLLO, new BodyKnowledge(APOLLO, true, 60, true)),
                Map.of(
                        new InventionId("miner-station"), ResearchKnowledge.DONE,
                        new InventionId("transfer-ship"), ResearchKnowledge.DONE),
                new DisciplineLevels(3, 3, 4, 2),
                200_000L,
                OreAmounts.ZERO,
                Map.of(),
                new GameDate(2927, 1, 1, 10),
                new ReunionLcg32(23L),
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true));

        // With STATION_EXPANSION disabled, capacity stays 10,000 t and limit stays 1 station.

        // STAR_MAP rejects DeployMinerStation (requires COLONY_INFO, COLONY_SURFACE, or FLEET_CONTROL).
        assertApplied(rig, new GameCommand.OpenStarMap());
        assertRejected(rig, new GameCommand.DeployMinerStation(APOLLO.toBodyId().value()));

        // On COLONY_SURFACE with APOLLO selected, onWatchedSurface is true -> places in-bounds (not UNPLACED_COORD).
        assertApplied(rig, new GameCommand.SelectBody(APOLLO.toBodyId().value()));
        assertApplied(rig, new GameCommand.OpenColonySurface());
        assertApplied(rig, new GameCommand.DeployMinerStation(APOLLO.toBodyId().value()));
        assertApplied(
                rig, new GameCommand.AcknowledgeNotice(noticeIdOf(active(rig).pendingNotice())));

        FacilityView placed = active(rig).economy().facilities().stream()
                .filter(f -> f.bodyId().equals(APOLLO.toBodyId().value()))
                .findFirst()
                .orElseThrow();
        assertThat(placed.column()).isNotEqualTo(SurfaceTerrain.UNPLACED_COORD);
        assertThat(placed.row()).isNotEqualTo(SurfaceTerrain.UNPLACED_COORD);
        BodyEconomyView apollo =
                active(rig).economy().body(APOLLO.toBodyId().value()).orElseThrow();
        assertThat(apollo.storageCapacityPerOre()).isEqualTo(10_000L);
        assertRejected(rig, new GameCommand.DeployMinerStation(APOLLO.toBodyId().value()));
    }

    @Test
    @DisplayName(
            "Clock owed-hour containment blocks paused CAMPAIGN_DISK advancement, fleet/station commands enforce active modal/notice/rename/overlay guards, ARMY/CARRIER cargo rejects, >65535 bounds hold, and group rename defers saves")
    void clockContainmentOverlayGuardsCargoBoundsFleetKindsAndRenameSaveDeferral() {
        var catalogue = CoreTestCatalogues.remoteFreight();
        var base = new StartingForces(
                        List.of(LocalForce.of(HOME, UnitCounts.zero(), 100)),
                        List.of(),
                        List.of(),
                        true,
                        List.of(true, true, true, true))
                .instantiate(List.of(new FactionId("jaanosian")));
        var armyCreated = base.createPlayerFleet("Army 1", FleetKind.ARMY, HOME);
        var carrierCreated = armyCreated.forces().createPlayerFleet("Carrier 1", FleetKind.CARRIER, HOME);
        var tradeCreated = carrierCreated.forces().createPlayerFleet("Trade 1", FleetKind.TRADE, HOME);
        var cappedCreated = tradeCreated.forces().createPlayerFleet("Trade Cap", FleetKind.TRADE, HOME);
        String armyId = armyCreated.created().id().sequenceDecimal();
        String carrierId = carrierCreated.created().id().sequenceDecimal();
        String tradeId = tradeCreated.created().id().sequenceDecimal();
        String cappedId = cappedCreated.created().id().sequenceDecimal();
        var maxSlotCargoItems = List.of(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, FleetUnitSlot.MAX_WORD_VALUE);
        Forces forces = cappedCreated
                .forces()
                .updatePlayerFleet(
                        tradeCreated.created().id(),
                        f -> new PlayerFleet(
                                f.name(),
                                FleetKind.TRADE,
                                FleetStatus.DOCKED,
                                HOME,
                                0,
                                0,
                                0,
                                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(140, 0, 0, 0, 1)),
                                FleetCargo.empty()))
                .updatePlayerFleet(
                        cappedCreated.created().id(),
                        f -> new PlayerFleet(
                                f.name(),
                                FleetKind.TRADE,
                                FleetStatus.DOCKED,
                                HOME,
                                0,
                                0,
                                0,
                                FleetComposition.empty()
                                        .withSlot(0, 0, new FleetUnitSlot(65_535, 0, 0, 0, 0))
                                        .withSlot(0, 1, new FleetUnitSlot(1, 0, 0, 0, 0)),
                                new FleetCargo(OreStock.ZERO, maxSlotCargoItems)));

        var rig = buildRig(
                catalogue,
                forces,
                Map.of(HOME, ColonyState.founded(2_000, 20, 1, 50.0, ColonyHazardState.NONE)),
                Map.of(APOLLO, new BodyKnowledge(APOLLO, true, 60, true)),
                Map.of(
                        new InventionId("miner-station"), ResearchKnowledge.DONE,
                        new InventionId("transfer-ship"), ResearchKnowledge.DONE,
                        new InventionId("miner-droid"), ResearchKnowledge.DONE,
                        new InventionId("satellite"), ResearchKnowledge.DONE),
                new DisciplineLevels(3, 3, 4, 2),
                200_000L,
                new OreAmounts(70_000, 0, 0, 0, 0, 0),
                Map.of("miner-droid", FleetUnitSlot.MAX_WORD_VALUE),
                new GameDate(2927, 1, 1, 5),
                new ReunionLcg32(29L));
        rig.lock.runLocked(() -> {
            rig.campaign.addTestSpaceport(HOME, false);
            rig.campaign.setTestFleetForCargoTest(tradeId, HOME, 140, OreStock.ZERO);
        });

        // ARMY and CARRIER fleets reject Cargo Manifest & direct ore/item cargo commands.
        assertApplied(rig, new GameCommand.OpenShipInfo());
        assertApplied(rig, new GameCommand.SelectFleetGroup(armyId));
        assertRejected(rig, new GameCommand.OpenCargoManifest());
        assertRejected(rig, new GameCommand.TransferCargoOre(armyId, OreKind.DETOXIN, false, false));
        assertRejected(rig, new GameCommand.TransferCargoItem(armyId, 12, false));
        assertApplied(rig, new GameCommand.SelectFleetGroup(carrierId));
        assertRejected(rig, new GameCommand.OpenCargoManifest());
        assertRejected(rig, new GameCommand.TransferCargoOre(carrierId, OreKind.DETOXIN, false, false));
        assertRejected(rig, new GameCommand.TransferCargoItem(carrierId, 12, false));

        // 32-bit ore transfer > 65,535 t works, while item slot count >= 65,535 and ship slot count > 65,535 reject.
        assertApplied(rig, new GameCommand.SelectFleetGroup(tradeId));
        assertApplied(rig, new GameCommand.OpenCargoManifest());
        assertApplied(rig, new GameCommand.TransferCargoOre(tradeId, OreKind.DETOXIN, false, false));
        assertThat(fleetById(rig, tradeId).cargoOres().detoxin()).isEqualTo(70_000L);
        assertApplied(rig, new GameCommand.OpenShipInfo());
        assertApplied(rig, new GameCommand.SelectFleetGroup(cappedId));
        assertApplied(rig, new GameCommand.OpenCargoManifest());
        assertRejected(rig, new GameCommand.TransferCargoItem(cappedId, 12, false));
        assertApplied(rig, new GameCommand.OpenGroupComposition(false));
        assertRejected(rig, new GameCommand.AdjustGroupUnit(cappedId, FleetEquipmentCategory.TRADE_SHIPS, 0, 1));
        assertApplied(rig, new GameCommand.SelectFleetGroup(tradeId));

        // Active group rename blocks OpenFleetControl, DeployMinerStation, and OpenCampaignDisk, and defers saves
        // until RenameFleetGroup commits (and EndGroupRename also ends an uncommitted rename and flushes saves).
        assertApplied(rig, new GameCommand.OpenGroupComposition(false));
        assertApplied(rig, new GameCommand.BeginGroupRename());
        assertRejected(rig, new GameCommand.OpenFleetControl());
        assertRejected(rig, new GameCommand.DeployMinerStation(APOLLO.toBodyId().value()));
        assertRejected(rig, new GameCommand.OpenCampaignDisk());
        assertApplied(rig, new GameCommand.RequestSave(1, "while-renaming"));
        assertThat(rig.saves.snapshotOf(new SaveSlot.ManualSlot(1))).isEmpty();
        assertApplied(rig, new GameCommand.RenameFleetGroup(tradeId, "Freight Prime"));
        assertThat(rig.saves.snapshotOf(new SaveSlot.ManualSlot(1))).isPresent();
        assertApplied(rig, new GameCommand.BeginGroupRename());
        assertApplied(rig, new GameCommand.RequestSave(3, "while-ending-rename"));
        assertThat(rig.saves.snapshotOf(new SaveSlot.ManualSlot(3))).isEmpty();
        assertApplied(rig, new GameCommand.EndGroupRename());
        assertThat(rig.saves.snapshotOf(new SaveSlot.ManualSlot(3))).isPresent();

        // While CAMPAIGN_DISK is open, OpenFleetControl & DeployMinerStation reject cleanly.
        assertApplied(rig, new GameCommand.OpenCampaignDisk());
        assertRejected(rig, new GameCommand.OpenFleetControl());
        assertRejected(rig, new GameCommand.DeployMinerStation(APOLLO.toBodyId().value()));

        // Suspended HOUR_READY / owedHourPending saved snapshot blocks advance in Context.DISK (paused CAMPAIGN_DISK),
        // blocks OpenCampaignDisk on live screen until owed hour advances, and then advances cleanly in
        // Context.RUNNING.
        assertApplied(rig, new GameCommand.ReturnToCommandRoom());
        CampaignSnapshot baseSnap = rig.lock.supplyLocked(() -> rig.campaign.toSnapshot(
                rig.revision,
                rig.catalogue,
                NavigationScreen.COMMAND_ROOM,
                ContinuationKind.AWAITING_INPUT,
                Phase.WAITING,
                Context.RUNNING));
        CampaignSnapshot diskPausedSnap = new CampaignSnapshot(
                baseSnap.campaignId(),
                baseSnap.capturedRevision(),
                baseSnap.heroId(),
                baseSnap.improvements(),
                baseSnap.ruleSetId(),
                baseSnap.ruleSetRevision(),
                baseSnap.catalogueSetId(),
                baseSnap.catalogueFingerprint(),
                baseSnap.date(),
                101,
                ContinuationKind.HOUR_READY,
                Phase.WAITING,
                Context.DISK,
                NavigationScreen.CAMPAIGN_DISK.name(),
                baseSnap.credits(),
                baseSnap.homeOres(),
                baseSnap.productionRate(),
                baseSnap.storyGrade(),
                baseSnap.sampledDeadline(),
                baseSnap.elapsedHours(),
                baseSnap.universe(),
                baseSnap.facilities(),
                baseSnap.facilityAllocatorLastSequence(),
                baseSnap.inventions(),
                baseSnap.noticeAllocatorLastSequence(),
                baseSnap.strategic());
        assertApplied(rig, new GameCommand.OpenCampaignDisk());
        rig.saves.write(new SaveSlot.ManualSlot(2), SaveKind.MANUAL, diskPausedSnap);
        assertApplied(rig, new GameCommand.LoadSave(new SaveSlot.ManualSlot(2)));
        int hoursBeforeDiskStep = active(rig).elapsedHours();
        assertThat(active(rig).owedHourPending()).isTrue();
        assertRejected(rig, new GameCommand.OpenCampaignDisk());
        int diskElapsed = rig.lock.supplyLocked(() -> rig.campaign.advanceOpportunity(
                Phase.WAITING, Context.DISK, rig.catalogue, rig.revision, NavigationScreen.CAMPAIGN_DISK, rig.saves));
        assertThat(diskElapsed).isZero();
        assertThat(active(rig).elapsedHours()).isEqualTo(hoursBeforeDiskStep);
        assertThat(active(rig).owedHourPending()).isTrue();
        assertApplied(rig, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        assertThat(active(rig).elapsedHours()).isEqualTo(hoursBeforeDiskStep + 1);
        assertThat(active(rig).owedHourPending()).isFalse();
    }

    private static Forces startingForcesWithTradeGroup(BodyRef location, int transferShips, int minerStations) {
        Forces base = new StartingForces(
                        List.of(LocalForce.of(HOME, UnitCounts.zero(), 10)),
                        List.of(),
                        List.of(),
                        true,
                        List.of(true, true, true, false))
                .instantiate(List.of(new FactionId("jaanosian")));
        var created = base.createPlayerFleet("Freight 1", FleetKind.TRADE, HOME);
        return created.forces()
                .updatePlayerFleet(
                        created.created().id(),
                        f -> new PlayerFleet(
                                f.name(),
                                FleetKind.TRADE,
                                location.equals(HOME) ? FleetStatus.DOCKED : FleetStatus.ORBITING,
                                location,
                                0,
                                0,
                                0,
                                FleetComposition.empty()
                                        .withSlot(0, 0, new FleetUnitSlot(transferShips, 0, 0, 0, minerStations)),
                                FleetCargo.empty()));
    }

    private static TestRig buildRig(
            DefinitionCatalogue catalogue,
            Forces forces,
            Map<BodyRef, ColonyState> colonies,
            Map<BodyRef, BodyKnowledge> extraKnowledge,
            Map<InventionId, ResearchKnowledge> techStates,
            DisciplineLevels devSkills,
            long credits,
            OreAmounts homeOres,
            Map<String, Integer> itemStocks,
            GameDate startDate,
            SemanticRandom random) {
        return buildRig(
                catalogue,
                forces,
                colonies,
                extraKnowledge,
                techStates,
                devSkills,
                credits,
                homeOres,
                itemStocks,
                startDate,
                random,
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true));
    }

    private static TestRig buildRig(
            DefinitionCatalogue catalogue,
            Forces forces,
            Map<BodyRef, ColonyState> colonies,
            Map<BodyRef, BodyKnowledge> extraKnowledge,
            Map<InventionId, ResearchKnowledge> techStates,
            DisciplineLevels devSkills,
            long credits,
            OreAmounts homeOres,
            Map<String, Integer> itemStocks,
            GameDate startDate,
            SemanticRandom random,
            ImprovementSelections improvements) {
        return buildRig(
                catalogue,
                forces,
                colonies,
                extraKnowledge,
                techStates,
                devSkills,
                credits,
                homeOres,
                itemStocks,
                startDate,
                random,
                improvements,
                OrderedEntityRegistry.create(EntityKind.FACILITY));
    }

    private static TestRig buildRig(
            DefinitionCatalogue catalogue,
            Forces forces,
            Map<BodyRef, ColonyState> colonies,
            Map<BodyRef, BodyKnowledge> extraKnowledge,
            Map<InventionId, ResearchKnowledge> techStates,
            DisciplineLevels devSkills,
            long credits,
            OreAmounts homeOres,
            Map<String, Integer> itemStocks,
            GameDate startDate,
            SemanticRandom random,
            ImprovementSelections improvements,
            OrderedEntityRegistry<FacilityInstallation> facilities) {
        var holdings = new ArrayList<Politics.Holding>();
        for (BodyRef body : colonies.keySet()) {
            holdings.add(new Politics.Holding(body, new Politics.Player(), HOME.equals(body)));
        }
        var politics = new Politics(holdings, List.of());

        var bodyKnown = new ArrayList<BodyKnowledge>();
        var names = new LinkedHashMap<BodyRef, String>();
        for (BodyDefinition b : catalogue.bodies()) {
            BodyRef ref = b.location();
            boolean founded = colonies.containsKey(ref);
            BodyKnowledge override = extraKnowledge.get(ref);
            bodyKnown.add(override != null ? override : new BodyKnowledge(ref, founded, founded ? 100 : 0, false));
            names.put(ref, ref.toBodyId().value());
        }
        var pk = Map.of(
                HOME, PlanetKnowledge.EXPLORED,
                KLLATOO, PlanetKnowledge.EXPLORED,
                UNSUITABLE, PlanetKnowledge.EXPLORED,
                GAS_PLANET, PlanetKnowledge.DISCOVERED);
        var universe = new UniverseKnowledge(names, Map.of(AMNESTY, SystemKnowledge.EXPLORED), pk, bodyKnown);

        var expMap = new EnumMap<StaffRole, Integer>(StaffRole.class);
        for (StaffRole r : StaffRole.values()) {
            expMap.put(r, 0);
        }
        expMap.put(StaffRole.PILOT, 10);
        expMap.put(StaffRole.DEVELOPER, 20);
        var appointments = new EnumMap<StaffRole, String>(StaffRole.class);
        appointments.put(StaffRole.PILOT, "bruce-jordan");
        appointments.put(StaffRole.DEVELOPER, "thomas-dempsey");
        var personnelSnap = new PersonnelSnapshot(appointments, expMap, devSkills, List.of(), Optional.empty(), 0);

        var fullTechStates = new LinkedHashMap<InventionId, ResearchKnowledge>();
        var researchWork = new LinkedHashMap<String, Integer>();
        for (InventionDefinition def : catalogue.inventions()) {
            ResearchKnowledge st = techStates.getOrDefault(def.id(), ResearchKnowledge.UNKNOWN);
            fullTechStates.put(def.id(), st);
            researchWork.put(def.id().value(), st == ResearchKnowledge.DONE ? 0 : 10_000);
        }
        var tech = new TechnologyIdeas(
                catalogue.inventions().stream().map(InventionDefinition::id).toList(), fullTechStates);

        var retainedColonyEntries = new ArrayList<OpeningRecords.Colony>();
        var colonyDetails = new ArrayList<RetainedEconomyState.ColonyDetail>();
        RetainedEconomyState.exportColonies(colonies, retainedColonyEntries, colonyDetails);

        var records = new OpeningRecords(
                retainedColonyEntries,
                List.of(),
                Map.of(),
                List.of(),
                researchWork,
                Map.of(),
                Map.of(),
                itemStocks,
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
                .build();
        var init = new InitialisedCampaign(
                UUID.nameUUIDFromBytes("remote-freight-test".getBytes()),
                HeroId.HERO_ONE,
                improvements,
                random,
                6_000,
                startDate,
                0,
                credits,
                homeOres,
                100,
                1,
                universe,
                facilities,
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
        });
        return rig;
    }

    private static int bodyInfoLevel(TestRig rig, BodyRef body) {
        return active(rig).knownBodies().stream()
                .filter(b -> b.bodyId().equals(body.toBodyId().value()))
                .findFirst()
                .orElseThrow()
                .infoLevel();
    }

    private static CampaignResources bodyOres(TestRig rig, BodyRef body) {
        return active(rig).economy().body(body.toBodyId().value()).orElseThrow().ores();
    }

    private static PlayerFleetView fleetById(TestRig rig, String id) {
        return active(rig).economy().fleets().playerFleets().stream()
                .filter(f -> f.id().equals(id))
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

    private static void advanceAndAckAll(TestRig rig) {
        assertApplied(rig, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        assertApplied(rig, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        PendingNoticeView pn = active(rig).pendingNotice();
        while (!(pn instanceof PendingNoticeView.None)) {
            assertApplied(rig, new GameCommand.AcknowledgeNotice(noticeIdOf(pn)));
            pn = active(rig).pendingNotice();
        }
    }

    private static void assertApplied(TestRig rig, GameCommand cmd) {
        CommandDispatchResult res = submit(rig, cmd);
        assertThat(res).as("Command %s result %s", cmd, res).isInstanceOf(CommandDispatchResult.Applied.class);
    }

    private static void assertRejected(TestRig rig, GameCommand cmd) {
        CommandDispatchResult res = submit(rig, cmd);
        assertThat(res).as("Command %s result %s", cmd, res).isInstanceOf(CommandDispatchResult.Rejected.class);
    }

    private static CampaignView.Active active(TestRig rig) {
        return rig.lock.supplyLocked(() -> (CampaignView.Active) rig.preState.publicCampaignView());
    }

    private static long drawCount(TestRig rig) {
        return rig.lock.supplyLocked(() -> rig.campaign.drawCount());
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
}
