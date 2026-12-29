package org.openreunion.session.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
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
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.technology.InventionDefinition;
import org.openreunion.definitions.universe.BodyDefinition;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.definitions.universe.SystemDefinition;
import org.openreunion.entity.EntityId;
import org.openreunion.entity.EntityKind;
import org.openreunion.entity.OrderedEntityRegistry;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.forces.FleetCargo;
import org.openreunion.forces.FleetComposition;
import org.openreunion.forces.FleetUnitSlot;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.ForeignForce;
import org.openreunion.forces.Forces.LocalForce;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.forces.Forces.UnitWeapons;
import org.openreunion.forces.PendingForeignLaunch;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.forces.TradeRoute;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextKey;
import org.openreunion.initialisation.CampaignInitialiser.InitialisedCampaign;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.DestinationPickerMode;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.HeroId;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.OreKind;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.TradeRoutePhase;
import org.openreunion.model.UnitClass;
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
import org.openreunion.persistence.SaveStorage;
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
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FleetRosterView.DestinationPickerView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.FleetRosterView.TradeRouteAssignment;
import org.openreunion.session.projection.KnownBodyView;
import org.openreunion.session.projection.MessageLogEntryView;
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
import org.openreunion.treasury.Treasury;

class TradeRoutesWorkflowTest {
    private static final int MAX_DRAIN_NOTICES = 64;
    private static final SystemId AMNESTY = new SystemId("amnesty");
    private static final SystemId PHOENIX = new SystemId("phoenix");
    private static final SystemId MIRACH = new SystemId("mirach");
    private static final SystemId ANTARES = new SystemId("antares");

    private static final BodyRef.Planet AM1 = BodyRef.planet(AMNESTY, 1);
    private static final BodyRef.Planet KLLATOO = BodyRef.planet(AMNESTY, 2);
    private static final BodyRef.Planet UNOWNED = BodyRef.planet(AMNESTY, 3);
    private static final BodyRef.Planet AM4 = BodyRef.planet(AMNESTY, 4);
    private static final BodyRef.Planet HOME = BodyRef.planet(AMNESTY, 5);
    private static final BodyRef APOLLO = BodyRef.moon(AMNESTY, 5, 1);
    private static final BodyRef.Planet GAS_PLANET = BodyRef.planet(AMNESTY, 6);
    private static final BodyRef.Planet PHOENIX_2 = BodyRef.planet(PHOENIX, 2);
    private static final BodyRef.Planet RUSSEL = BodyRef.planet(MIRACH, 1);
    private static final BodyRef.Planet ANTARES_2 = BodyRef.planet(ANTARES, 2);

    @Test
    @DisplayName(
            "TRADE_ROUTES OFF hides/freezes pre-existing routes, rejects route commands, and preserves manual freight & cargo")
    void tradeRoutesOffFreezesRoutesAndRejectsCommands() {
        var fleetId = EntityId.of(EntityKind.PLAYER_FLEET, 1L);
        var sloopFleet = dockedTradeFleet("Sloop Line", APOLLO, 1, 0, 0, FleetCargo.empty());
        var frozenRoute = new TradeRoute(fleetId, List.of(HOME, APOLLO), 1, 1, TradeRoutePhase.DOCKED, 1, true);

        TestRig rig = buildRig(
                ImprovementSelections.allOff(),
                "bruce-jordan",
                20,
                List.of(new OrderedEntityRegistry.Entry<>(fleetId, sloopFleet)),
                List.of(frozenRoute),
                Map.of(HOME, 10_000, APOLLO, 500),
                Map.of(APOLLO, new OreStock(200, 0, 0, 0, 0, 0)),
                List.of(HOME, APOLLO));

        PlayerFleetView view = fleetView(rig, fleetId.sequenceDecimal());
        assertThat(view.tradeRoute()).isEqualTo(new TradeRouteAssignment.None());

        assertApplied(rig, new GameCommand.OpenShipInfo());
        assertApplied(rig, new GameCommand.OpenGroupComposition(false));
        assertRejected(rig, new GameCommand.OpenTradeRouteBuilder(), RejectionReason.WRONG_PHASE);
        assertRejected(
                rig,
                new GameCommand.CreateTradeRoute(
                        fleetId.sequenceDecimal(), List.of(HOME.taggedKey(), APOLLO.taggedKey())),
                RejectionReason.WRONG_PHASE);
        assertRejected(rig, new GameCommand.DeleteTradeRoute(fleetId.sequenceDecimal()), RejectionReason.WRONG_PHASE);
        assertRejected(rig, new GameCommand.OpenTradeRouteInspector(), RejectionReason.WRONG_PHASE);

        // Advance an hour: frozen route at dwell=1 does not move ore or mutate route state
        advanceAndAckAll(rig);
        assertThat(bodyView(rig, APOLLO).ores().detoxin()).isEqualTo(200);
        assertThat(tradeRouteOf(rig, fleetId)).contains(frozenRoute);

        // Manual launch/dock and manual flight still work normally while pre-existing route remains frozen
        assertApplied(rig, new GameCommand.OpenCargoManifest());
        assertApplied(rig, new GameCommand.TransferCargoOre(fleetId.sequenceDecimal(), OreKind.DETOXIN, false, false));
        assertThat(fleetView(rig, fleetId.sequenceDecimal()).cargoOres().detoxin())
                .isEqualTo(200);
        assertThat(tradeRouteOf(rig, fleetId)).contains(frozenRoute);

        assertApplied(rig, new GameCommand.OpenFleetControl());
        assertApplied(rig, new GameCommand.ToggleFleetLaunchOrDock(fleetId.sequenceDecimal()));
        assertThat(tradeRouteOf(rig, fleetId)).contains(frozenRoute);
        assertApplied(rig, new GameCommand.OpenDestinationPicker());
        assertApplied(rig, new GameCommand.OrderFleetMove(fleetId.sequenceDecimal(), HOME.taggedKey()));
        assertThat(tradeRouteOf(rig, fleetId)).contains(frozenRoute);
        for (int i = 0; i < 6; i++) {
            advanceAndAckAll(rig);
        }
        assertThat(active(rig).economy().messages())
                .extracting(MessageLogEntryView::kind)
                .containsOnlyOnce("FLEET_ARRIVED")
                .doesNotContain("TRADE_ROUTE_ENDED");
    }

    @Test
    @DisplayName(
            "CreateTradeRoute validates 2..5 unique owned non-gaseous reachable stops, Invariant C, and launches immediately")
    void routeCreationValidationAndLaunch() {
        var fleet1 = EntityId.of(EntityKind.PLAYER_FLEET, 1L);
        var fleet2 = EntityId.of(EntityKind.PLAYER_FLEET, 2L);
        var armyId = EntityId.of(EntityKind.PLAYER_FLEET, 3L);

        var localTrade = dockedTradeFleet("Local Hauler", HOME, 1, 1, 0, FleetCargo.empty());
        var starGalleon = dockedTradeFleet("Galleon Express", HOME, 0, 0, 1, FleetCargo.empty());
        var armyFleet = new PlayerFleet(
                "Escort",
                FleetKind.ARMY,
                FleetStatus.DOCKED,
                HOME,
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(1, 0, 0, 0, 0)),
                FleetCargo.empty());

        TestRig rig = buildRig(
                ImprovementSelections.allOff().with(Improvement.TRADE_ROUTES, true),
                "jack-benson",
                20,
                List.of(
                        new OrderedEntityRegistry.Entry<>(fleet1, localTrade),
                        new OrderedEntityRegistry.Entry<>(fleet2, starGalleon),
                        new OrderedEntityRegistry.Entry<>(armyId, armyFleet)),
                List.of(),
                Map.of(HOME, 10_000, APOLLO, 10_000, PHOENIX_2, 10_000, ANTARES_2, 10_000),
                Map.of(),
                List.of(HOME, APOLLO, KLLATOO, AM4, PHOENIX_2, RUSSEL, ANTARES_2));

        assertApplied(rig, new GameCommand.OpenShipInfo());
        assertApplied(rig, new GameCommand.OpenGroupComposition(false));
        assertApplied(rig, new GameCommand.OpenTradeRouteBuilder());
        assertThat(screen(rig)).isEqualTo(NavigationScreen.DESTINATION_PICKER);
        assertThat(active(rig).economy().fleets().destinationPicker())
                .isEqualTo(new DestinationPickerView.Open(
                        fleet1.sequenceDecimal(),
                        NavigationScreen.GROUP_COMPOSITION,
                        DestinationPickerMode.TRADE_ROUTE));

        // Reject <2 stops, >5 stops, duplicate stops, unowned, gaseous, missing Galleon for cross-system
        assertRejected(rig, new GameCommand.CreateTradeRoute(fleet1.sequenceDecimal(), List.of(HOME.taggedKey())));
        assertRejected(
                rig,
                new GameCommand.CreateTradeRoute(
                        fleet1.sequenceDecimal(),
                        List.of(
                                HOME.taggedKey(),
                                APOLLO.taggedKey(),
                                KLLATOO.taggedKey(),
                                AM4.taggedKey(),
                                AM1.taggedKey(),
                                PHOENIX_2.taggedKey())));
        assertRejected(
                rig,
                new GameCommand.CreateTradeRoute(
                        fleet1.sequenceDecimal(), List.of(HOME.taggedKey(), HOME.taggedKey())));
        assertRejected(
                rig,
                new GameCommand.CreateTradeRoute(
                        fleet1.sequenceDecimal(), List.of(HOME.taggedKey(), UNOWNED.taggedKey())));
        assertRejected(
                rig,
                new GameCommand.CreateTradeRoute(
                        fleet1.sequenceDecimal(), List.of(HOME.taggedKey(), GAS_PLANET.taggedKey())));
        assertRejected(
                rig,
                new GameCommand.CreateTradeRoute(
                        fleet1.sequenceDecimal(), List.of(HOME.taggedKey(), PHOENIX_2.taggedKey())),
                RejectionReason.NO_HYPERDRIVE);

        // Local 2-stop route commits, returns to GROUP_COMPOSITION, and launches immediately to Stop 2 (APOLLO)
        assertApplied(
                rig,
                new GameCommand.CreateTradeRoute(
                        fleet1.sequenceDecimal(), List.of(HOME.taggedKey(), APOLLO.taggedKey())));
        assertThat(screen(rig)).isEqualTo(NavigationScreen.GROUP_COMPOSITION);
        PlayerFleetView f1 = fleetView(rig, fleet1.sequenceDecimal());
        assertThat(f1.status()).isEqualTo(FleetStatus.IN_TRANSIT); // IN_TRANSIT
        assertThat(f1.targetBodyId()).isEqualTo(APOLLO.taggedKey());
        assertThat(f1.tradeRoute())
                .isEqualTo(new TradeRouteAssignment.Active(
                        List.of(HOME.taggedKey(), APOLLO.taggedKey()), 1, 1, TradeRoutePhase.FLYING, 0, true));

        // Invariant C: cannot create a second route on fleet1
        assertRejected(rig, new GameCommand.OpenTradeRouteBuilder(), RejectionReason.WRONG_PHASE);
        assertRejected(
                rig,
                new GameCommand.CreateTradeRoute(
                        fleet1.sequenceDecimal(), List.of(HOME.taggedKey(), KLLATOO.taggedKey())),
                RejectionReason.WRONG_PHASE);

        // Pilot 2 (jack-benson) cannot reach System 4 (Antares) even with a Galleon
        assertApplied(rig, new GameCommand.SelectFleetGroup(fleet2.sequenceDecimal()));
        assertApplied(rig, new GameCommand.OpenTradeRouteBuilder());
        assertRejected(
                rig,
                new GameCommand.CreateTradeRoute(
                        fleet2.sequenceDecimal(), List.of(HOME.taggedKey(), ANTARES_2.taggedKey())),
                RejectionReason.PILOT_OUT_OF_RANGE);
        // Up to 5 stops works for System 1..3 with Pilot 2 + Galleon
        assertApplied(
                rig,
                new GameCommand.CreateTradeRoute(
                        fleet2.sequenceDecimal(),
                        List.of(
                                HOME.taggedKey(),
                                PHOENIX_2.taggedKey(),
                                RUSSEL.taggedKey(),
                                APOLLO.taggedKey(),
                                KLLATOO.taggedKey())));
        assertThat(fleetView(rig, fleet2.sequenceDecimal()).status())
                .isEqualTo(FleetStatus.APPROACHING_JUMP); // APPROACHING_JUMP

        // Non-TRADE fleet rejected
        assertApplied(rig, new GameCommand.SelectFleetGroup(armyId.sequenceDecimal()));
        assertRejected(rig, new GameCommand.OpenTradeRouteBuilder(), RejectionReason.WRONG_PHASE);
    }

    @Test
    @DisplayName(
            "5-hour docked dwell withholds transfer for 4 hours, evaluates live ore and room on hour 5 using uniform loading, and survives reload at hour 4")
    void fiveHourLiveDwellAndReloadDifferential() {
        var fleet1 = EntityId.of(EntityKind.PLAYER_FLEET, 1L);
        var tradeFleet = dockedTradeFleet("Trade 1", HOME, 0, 1, 0, FleetCargo.empty());

        TestRig rig = buildRig(
                ImprovementSelections.allOff().with(Improvement.TRADE_ROUTES, true),
                "bruce-jordan",
                20,
                List.of(new OrderedEntityRegistry.Entry<>(fleet1, tradeFleet)),
                List.of(),
                Map.of(HOME, 10_000, APOLLO, 10_000),
                Map.of(APOLLO, new OreStock(500, 1_000, 1_000, 1_000, 0, 0)),
                List.of(HOME, APOLLO));

        assertApplied(rig, new GameCommand.OpenShipInfo());
        assertApplied(rig, new GameCommand.OpenGroupComposition(false));
        assertApplied(
                rig,
                new GameCommand.CreateTradeRoute(
                        fleet1.sequenceDecimal(), List.of(HOME.taggedKey(), APOLLO.taggedKey())));

        advanceUntilDocked(rig, fleet1, 30);
        assertThat(active(rig).economy().messages())
                .extracting(MessageLogEntryView::kind)
                .doesNotContain("FLEET_ARRIVED");
        TradeRoute atArrival = tradeRouteOf(rig, fleet1).orElseThrow();
        assertThat(atArrival.phase()).isEqualTo(TradeRoutePhase.DOCKED);
        assertThat(atArrival.dwellHours()).isEqualTo(5);
        assertThat(fleetView(rig, fleet1.sequenceDecimal()).status()).isEqualTo(FleetStatus.DOCKED);
        assertThat(knownBodyView(rig, APOLLO).infoLevel()).isGreaterThanOrEqualTo(6);

        // Next 4 hours decrement 5 -> 4 -> 3 -> 2 -> 1 with zero ore moved
        for (int expectedHours : List.of(4, 3, 2, 1)) {
            advanceAndAckAll(rig);
            TradeRoute r = tradeRouteOf(rig, fleet1).orElseThrow();
            assertThat(r.phase()).isEqualTo(TradeRoutePhase.DOCKED);
            assertThat(r.dwellHours()).isEqualTo(expectedHours);
            assertThat(fleetView(rig, fleet1.sequenceDecimal()).usedCargoSpaceTonnes())
                    .isZero();
        }

        // Mutate live ore on Apollo AND live cargo aboard ship after hour 4
        rig.lock.runLocked(() -> {
            rig.campaign.storesForTesting().addOreWrapped(APOLLO, OreKind.KREMIR, -800); // 1000 -> 200
            rig.campaign.storesForTesting().addOreWrapped(APOLLO, OreKind.RAENIUM, 2_000);
            rig.campaign.setFleetCargoForTesting(
                    fleet1,
                    new FleetCargo(
                            new OreStock(0, 0, 0, 0, 0, 200), Collections.nCopies(FleetCargo.ITEM_SLOT_COUNT, 0)));
        });

        var saveSlot = new SaveSlot.ManualSlot(1);
        CampaignSnapshot snapAtHour4 = rig.lock.supplyLocked(() -> rig.campaign.toSnapshot(
                rig.revision,
                rig.catalogue,
                screen(rig),
                ContinuationKind.AWAITING_INPUT,
                Phase.WAITING,
                Context.RUNNING));
        rig.saves.write(saveSlot, SaveKind.MANUAL, snapAtHour4);
        TestRig reloaded = restoreRig(rig.catalogue, rig.saves, saveSlot);

        // 5th hour runs on both live and reloaded:
        // APOLLO live ores = (500, 1000, 200, 1000, 2000, 0), room = 1,800 -> (400, 400, 200, 400, 400, 0) loaded
        advanceAndAckAll(rig);
        advanceAndAckAll(reloaded);

        PlayerFleetView liveFleet = fleetView(rig, fleet1.sequenceDecimal());
        PlayerFleetView relFleet = fleetView(reloaded, fleet1.sequenceDecimal());
        assertThat(liveFleet.cargoOres()).isEqualTo(relFleet.cargoOres());
        assertThat(liveFleet.cargoOres().detoxin()).isEqualTo(400);
        assertThat(liveFleet.cargoOres().energon()).isEqualTo(400);
        assertThat(liveFleet.cargoOres().kremir()).isEqualTo(200);
        assertThat(liveFleet.cargoOres().lepitium()).isEqualTo(400);
        assertThat(liveFleet.cargoOres().raenium()).isEqualTo(400);
        assertThat(liveFleet.cargoOres().texon()).isEqualTo(200);
        assertThat(liveFleet.targetBodyId()).isEqualTo(HOME.taggedKey());
        assertThat(liveFleet.tradeRoute()).isEqualTo(relFleet.tradeRoute());
    }

    @Test
    @DisplayName(
            "Invariant D heads straight to Stop 1 when full, returning to Stop k if ore remained or advancing to Stop k+1 if emptied")
    void invariantDFullHoldReturnAndResumeCursor() {
        var fleet1 = EntityId.of(EntityKind.PLAYER_FLEET, 1L);
        // 1 Sloop = 500 t capacity, starts docked at APOLLO so Stop 2 starts immediately
        var sloop = dockedTradeFleet("Runner", APOLLO, 1, 0, 0, FleetCargo.empty());

        TestRig rig = buildRig(
                ImprovementSelections.allOff().with(Improvement.TRADE_ROUTES, true),
                "julie-anne-roxford",
                40,
                List.of(new OrderedEntityRegistry.Entry<>(fleet1, sloop)),
                List.of(),
                Map.of(HOME, 10_000, APOLLO, 10_000, KLLATOO, 10_000, AM4, 10_000),
                Map.of(
                        APOLLO, new OreStock(800, 0, 0, 0, 0, 0),
                        KLLATOO, new OreStock(0, 500, 0, 0, 0, 0),
                        AM4, new OreStock(0, 0, 100, 0, 0, 0)),
                List.of(HOME, APOLLO, KLLATOO, AM4));

        assertApplied(rig, new GameCommand.OpenShipInfo());
        assertApplied(rig, new GameCommand.OpenGroupComposition(false));
        assertApplied(
                rig,
                new GameCommand.CreateTradeRoute(
                        fleet1.sequenceDecimal(),
                        List.of(HOME.taggedKey(), APOLLO.taggedKey(), KLLATOO.taggedKey(), AM4.taggedKey())));

        // Already at APOLLO -> starts 5h dwell immediately, loads 500 t leaving 300 t -> heads to HOME (Stop 1)
        // with resumePickupIndex = 1 (Stop 2 = APOLLO because APOLLO still had 300 t!)
        for (int i = 0; i < 5; i++) {
            advanceAndAckAll(rig);
        }
        TradeRoute returningFromApollo = tradeRouteOf(rig, fleet1).orElseThrow();
        assertThat(returningFromApollo.currentStopIndex()).isZero();
        assertThat(returningFromApollo.resumePickupIndex()).isEqualTo(1);
        assertThat(fleetView(rig, fleet1.sequenceDecimal()).cargoOres().detoxin())
                .isEqualTo(500);

        // Reach HOME, dwell 5 hours, unload -> heads back to Stop 2 (APOLLO, index 1)
        advanceUntilStopAndDepart(rig, fleet1, 0, 40);
        assertThat(bodyView(rig, HOME).ores().detoxin()).isEqualTo(500);
        assertThat(tradeRouteOf(rig, fleet1).orElseThrow().currentStopIndex()).isEqualTo(1);

        // At APOLLO, lifts remaining 300 t (body emptied!) -> room 200 t still left, so heads to Stop 3 (KLLATOO, index
        // 2)
        advanceUntilStopAndDepart(rig, fleet1, 1, 40);
        assertThat(bodyView(rig, APOLLO).ores().detoxin()).isZero();
        assertThat(tradeRouteOf(rig, fleet1).orElseThrow().currentStopIndex()).isEqualTo(2);

        // At KLLATOO (500 t Energon, room 200 t -> takes 200 t leaving 300 t -> full!) -> heads to HOME with
        // resumePickupIndex = 2
        advanceUntilStopAndDepart(rig, fleet1, 2, 40);
        TradeRoute fullAtKllatoo = tradeRouteOf(rig, fleet1).orElseThrow();
        assertThat(fullAtKllatoo.currentStopIndex()).isZero();
        assertThat(fullAtKllatoo.resumePickupIndex()).isEqualTo(2);

        // Unload at HOME -> returns to KLLATOO, lifts exact remaining 300 t (now KLLATOO is emptied and hold is
        // 300/500) -> advances to AM4
        // Wait: give KLLATOO exactly 500 t initial so after 200 t, 300 t remains; wait, if hold was 300/500 before
        // KLLATOO?
        // Actually after HOME unload, hold is 0/500, KLLATOO has 300 t -> lifts 300 t (emptied), advances to AM4 (index
        // 3)!
        advanceUntilStopAndDepart(rig, fleet1, 0, 40);
        assertThat(tradeRouteOf(rig, fleet1).orElseThrow().currentStopIndex()).isEqualTo(2);
        advanceUntilStopAndDepart(rig, fleet1, 2, 40);
        assertThat(bodyView(rig, KLLATOO).ores().energon()).isZero();
        assertThat(tradeRouteOf(rig, fleet1).orElseThrow().currentStopIndex()).isEqualTo(3);

        // Now fill hold to 500 t total by adding 200 t Kremir to AM4 so AM4 is emptied ON the exact tonne that fills
        // the ship!
        rig.lock.runLocked(
                () -> rig.campaign.storesForTesting().addOreWrapped(AM4, OreKind.KREMIR, 100)); // 100 -> 200 t
        advanceUntilStopAndDepart(rig, fleet1, 3, 40);
        TradeRoute fullAndEmptiedAtLastStop = tradeRouteOf(rig, fleet1).orElseThrow();
        assertThat(bodyView(rig, AM4).ores().kremir()).isZero();
        assertThat(fleetView(rig, fleet1.sequenceDecimal()).usedCargoSpaceTonnes())
                .isEqualTo(500L);
        assertThat(fullAndEmptiedAtLastStop.currentStopIndex()).isZero();
        // Because AM4 (last stop) was emptied, resumePickupIndex advances straight to Stop 2 (index 1, wrapping)!
        assertThat(fullAndEmptiedAtLastStop.resumePickupIndex()).isEqualTo(1);
    }

    @Test
    @DisplayName(
            "Invariant E unloads partial per-ore room, alerts once when 0 tonnes fit at Stop 1 while circling without recursion, and re-arms alert after later unload")
    void invariantEPartialUnloadOneShotAlertAndSafeCircling() {
        var fleet1 = EntityId.of(EntityKind.PLAYER_FLEET, 1L);
        // 1 Sloop = 500 t carrying 300 DETOXIN + 200 ENERGON (full = 500/500 t) -> CreateTradeRoute heads to Stop 1
        // (HOME)!
        var fullCargo =
                new FleetCargo(new OreStock(300, 200, 0, 0, 0, 0), Collections.nCopies(FleetCargo.ITEM_SLOT_COUNT, 0));
        var sloop = dockedTradeFleet("Cycler", APOLLO, 1, 0, 0, fullCargo);

        TestRig rig = buildRig(
                ImprovementSelections.allOff().with(Improvement.TRADE_ROUTES, true),
                "julie-anne-roxford",
                40,
                List.of(new OrderedEntityRegistry.Entry<>(fleet1, sloop)),
                List.of(),
                Map.of(HOME, 10_000, APOLLO, 10_000),
                Map.of(HOME, new OreStock(10_000, 9_850, 0, 0, 0, 0), APOLLO, new OreStock(400, 400, 0, 0, 0, 0)),
                List.of(HOME, APOLLO));

        assertApplied(rig, new GameCommand.OpenShipInfo());
        assertApplied(rig, new GameCommand.OpenGroupComposition(false));
        assertApplied(
                rig,
                new GameCommand.CreateTradeRoute(
                        fleet1.sequenceDecimal(), List.of(HOME.taggedKey(), APOLLO.taggedKey())));

        // Hold is full -> immediately targets Stop 1 (HOME)
        assertThat(tradeRouteOf(rig, fleet1).orElseThrow().currentStopIndex()).isZero();

        // Arrives at HOME: DETOXIN is full (10,000), ENERGON has 150 room -> partial unload 150 ENERGON, leaves 300 D +
        // 50 E aboard!
        advanceUntilStopAndDepart(rig, fleet1, 0, 30);
        assertThat(bodyView(rig, HOME).ores().detoxin()).isEqualTo(10_000);
        assertThat(bodyView(rig, HOME).ores().energon()).isEqualTo(10_000);
        assertThat(fleetView(rig, fleet1.sequenceDecimal()).cargoOres().detoxin())
                .isEqualTo(300);
        assertThat(fleetView(rig, fleet1.sequenceDecimal()).cargoOres().energon())
                .isEqualTo(50);
        // No blocked alert emitted because partial unload succeeded
        assertThat(active(rig).economy().messages().stream().filter(m -> "TRADE_ROUTE_HUB_FULL".equals(m.kind())))
                .isEmpty();

        // Now HOME is 100% full for both DETOXIN & ENERGON! Fleet loads 150 t at APOLLO (back to 500/500), returns to
        // HOME
        advanceUntilStopAndDepart(rig, fleet1, 1, 30);
        assertThat(fleetView(rig, fleet1.sequenceDecimal()).usedCargoSpaceTonnes())
                .isEqualTo(500L);
        assertThat(tradeRouteOf(rig, fleet1).orElseThrow().currentStopIndex()).isZero();

        // Arrives at full HOME -> 0 t unloadable -> skips dwell, emits ONE alert, circles back to APOLLO without
        // same-hour loop
        advanceUntilTargetIndex(rig, fleet1, 1, 30);
        assertThat(active(rig).economy().messages().stream().filter(m -> "TRADE_ROUTE_HUB_FULL".equals(m.kind())))
                .hasSize(1);
        assertThat(tradeRouteOf(rig, fleet1).orElseThrow().hubFullAlertArmed()).isFalse();

        // Circle a second full trip back to full HOME and past it -> still only 1 alert (one-shot!)
        advanceUntilTargetIndex(rig, fleet1, 0, 30);
        advanceUntilTargetIndex(rig, fleet1, 1, 30);
        assertThat(active(rig).economy().messages().stream().filter(m -> "TRADE_ROUTE_HUB_FULL".equals(m.kind())))
                .hasSize(1);

        // Drain 200 DETOXIN at HOME -> next return unloads 200 t and re-arms hubFullAlertArmed!
        rig.lock.runLocked(() -> rig.campaign.storesForTesting().addOreWrapped(HOME, OreKind.DETOXIN, -200));
        advanceUntilStopAndDepart(rig, fleet1, 0, 30);
        assertThat(tradeRouteOf(rig, fleet1).orElseThrow().hubFullAlertArmed()).isTrue();
    }

    @Test
    @DisplayName(
            "Concurrent trade routes evaluate hour 5 in fleet-list order, and manual overrides from Cockpit 17 or Star Map 7 delete routes immediately")
    void concurrentOrderAndManualOverrides() {
        var fleet1 = EntityId.of(EntityKind.PLAYER_FLEET, 1L);
        var fleet2 = EntityId.of(EntityKind.PLAYER_FLEET, 2L);
        var f1 = dockedTradeFleet("Alpha", APOLLO, 1, 0, 0, FleetCargo.empty());
        var f2 = dockedTradeFleet("Beta", APOLLO, 1, 0, 0, FleetCargo.empty());
        var r1 = new TradeRoute(fleet1, List.of(HOME, APOLLO), 1, 1, TradeRoutePhase.DOCKED, 1, true);
        var r2 = new TradeRoute(fleet2, List.of(HOME, APOLLO), 1, 1, TradeRoutePhase.DOCKED, 1, true);

        TestRig rig = buildRig(
                ImprovementSelections.allOff().with(Improvement.TRADE_ROUTES, true),
                "bruce-jordan",
                20,
                List.of(new OrderedEntityRegistry.Entry<>(fleet1, f1), new OrderedEntityRegistry.Entry<>(fleet2, f2)),
                List.of(r1, r2),
                Map.of(HOME, 10_000, APOLLO, 10_000),
                Map.of(APOLLO, new OreStock(400, 0, 0, 0, 0, 0)),
                List.of(HOME, APOLLO));

        // On hour 5, Alpha visits first and lifts all 400 t; Beta visits second and sees 0 t left
        advanceAndAckAll(rig);
        assertThat(fleetView(rig, fleet1.sequenceDecimal()).cargoOres().detoxin())
                .isEqualTo(400);
        assertThat(fleetView(rig, fleet2.sequenceDecimal()).cargoOres().detoxin())
                .isZero();
        assertThat(bodyView(rig, APOLLO).ores().detoxin()).isZero();

        // Manual override 1: ToggleFleetLaunchOrDock from Cockpit 17 deletes route immediately
        assertApplied(rig, new GameCommand.OpenFleetControl());
        assertApplied(rig, new GameCommand.SelectFleetGroup(fleet1.sequenceDecimal()));
        // Fleet1 is in transit to HOME; wait until orbiting/docked or test fleet2 after it lands, OR test
        // OrderFleetMove from Cockpit 17 while in transit!
        assertApplied(rig, new GameCommand.OpenDestinationPicker());
        assertApplied(rig, new GameCommand.OrderFleetMove(fleet1.sequenceDecimal(), KLLATOO.taggedKey()));
        assertThat(tradeRouteOf(rig, fleet1)).isEmpty();
        assertThat(fleetView(rig, fleet1.sequenceDecimal()).targetBodyId()).isEqualTo(KLLATOO.taggedKey());

        // Manual override 2: Launch/Dock in Cockpit 17 on docked/orbiting fleet2
        rig.lock.runLocked(() -> rig.campaign.storesForTesting().addOreWrapped(APOLLO, OreKind.DETOXIN, 100));
        advanceUntilDocked(rig, fleet2, 30);
        assertApplied(rig, new GameCommand.SelectFleetGroup(fleet2.sequenceDecimal()));
        assertApplied(rig, new GameCommand.OpenFleetControl());
        assertApplied(rig, new GameCommand.ToggleFleetLaunchOrDock(fleet2.sequenceDecimal()));
        assertThat(active(rig).economy().messages())
                .filteredOn(m -> "TRADE_ROUTE_ENDED".equals(m.kind()))
                .extracting(MessageLogEntryView::detail)
                .containsExactly(
                        LocalisedText.of(
                                TextKey.ROUTE_CANCELLED,
                                Map.of("fleet", "Alpha", "reason", LocalisedText.of(TextKey.ROUTE_REASON_REASSIGNED))),
                        LocalisedText.of(
                                TextKey.ROUTE_CANCELLED,
                                Map.of("fleet", "Beta", "reason", LocalisedText.of(TextKey.ROUTE_REASON_REASSIGNED))));
        assertThat(tradeRouteOf(rig, fleet2)).isEmpty();

        // Manual override 3: Star Map Move Units on newly created route deletes route immediately
        assertApplied(rig, new GameCommand.OpenShipInfo());
        assertApplied(rig, new GameCommand.OpenGroupComposition(false));
        assertApplied(
                rig,
                new GameCommand.CreateTradeRoute(
                        fleet2.sequenceDecimal(), List.of(HOME.taggedKey(), APOLLO.taggedKey())));
        advanceUntilDocked(rig, fleet2, 30);
        // Fleet2 is docked at APOLLO; launch manually or re-create while orbiting -> let's test from STAR_MAP while
        // orbiting!
        // Create route -> fleet2 is IN_TRANSIT; wait until arrival (ORBITING at HOME? wait: route docks immediately
        // unless empty/blocked,
        // wait: if fleet2 lands on APOLLO and stays at hour 5 with 0 ore, wait until it arrives at HOME with 0 cargo ->
        // skips dock -> ORBITING -> wait: skips dock and launches IN_TRANSIT!).
        // Even better: when fleet1 arrives at KLLATOO (not on a route), it becomes ORBITING; create route while in
        // transit, wait — can Star Map select in-transit? No, Star Map Move Units requires ORBITING!
        // And how can an active-route fleet be ORBITING? On CreateTradeRoute if we test Star Map? Wait: Star Map Move
        // Units requires Status == ORBITING, which a docked/flying route only enters on arrival if not docked, or let's
        // test direct Star Map Move if status==ORBITING!
        // Actually, right after hour 5 empty pass-through when target becomes same body? Never same body. What about
        // starting a route on an ORBITING fleet whose route is flying -> let's verify Cockpit Launch/Dock + Cockpit
        // Move already tested; let's also verify Star Map Move on a fleet with active route if forced ORBITING!
        rig.lock.runLocked(() -> rig.campaign.setFleetOrbitingForTesting(fleet2, APOLLO));
        assertApplied(rig, new GameCommand.OpenStarMap());
        assertApplied(rig, new GameCommand.SelectBody(APOLLO.taggedKey()));
        assertApplied(rig, new GameCommand.OpenDestinationPicker());
        assertApplied(rig, new GameCommand.OrderFleetMove(fleet2.sequenceDecimal(), HOME.taggedKey()));
        assertThat(tradeRouteOf(rig, fleet2)).isEmpty();
    }

    @Test
    @DisplayName(
            "Hourly invalidation checks all stop ownership before reachability, deletes routes on battle loss or disband, and logs once")
    void ownershipBeforeReachInvalidationAndInspectorNavigation() {
        var fleet1 = EntityId.of(EntityKind.PLAYER_FLEET, 1L);
        var tradeFleet = dockedTradeFleet("Long Haul", APOLLO, 0, 0, 1, FleetCargo.empty());
        // Stop 1 = HOME (owned), Stop 2 = APOLLO (owned), Stop 3 = ANTARES_2 (Antares -> Pilot 1 beyond range AND lose
        // ownership!)
        var route = new TradeRoute(fleet1, List.of(HOME, APOLLO, ANTARES_2), 1, 1, TradeRoutePhase.DOCKED, 2, true);

        TestRig rig = buildRig(
                ImprovementSelections.allOff().with(Improvement.TRADE_ROUTES, true),
                "bruce-jordan",
                20,
                List.of(new OrderedEntityRegistry.Entry<>(fleet1, tradeFleet)),
                List.of(route),
                Map.of(HOME, 10_000, APOLLO, 10_000, ANTARES_2, 10_000),
                Map.of(APOLLO, new OreStock(500, 0, 0, 0, 0, 0)),
                List.of(HOME, APOLLO, ANTARES_2));

        // Open Trade Route Inspector and navigate to Group Composition / back
        assertApplied(rig, new GameCommand.OpenShipInfo());
        assertApplied(rig, new GameCommand.OpenTradeRouteInspector());
        assertThat(screen(rig)).isEqualTo(NavigationScreen.TRADE_ROUTE_INSPECTOR);
        assertApplied(rig, new GameCommand.OpenShipInfo());
        assertApplied(rig, new GameCommand.OpenGroupComposition(false));
        assertThat(screen(rig)).isEqualTo(NavigationScreen.GROUP_COMPOSITION);
        assertApplied(rig, new GameCommand.OpenTradeRouteInspector());
        assertThat(screen(rig)).isEqualTo(NavigationScreen.TRADE_ROUTE_INSPECTOR);

        // Lose ownership of Stop 3 while Stop 3 is ALSO out of Pilot 1 reach -> ownership wins ("waypoint 3
        // unavailable") before dwell decrement!
        rig.lock.runLocked(() -> rig.campaign.setBodyOwnerForTesting(ANTARES_2, new FactionId("morgrul")));
        advanceAndAckAll(rig);
        assertThat(tradeRouteOf(rig, fleet1)).isEmpty();
        assertThat(active(rig).economy().messages())
                .anySatisfy(m -> assertThat(m.detail())
                        .isEqualTo(LocalisedText.of(
                                TextKey.ROUTE_CANCELLED,
                                Map.of(
                                        "fleet",
                                        "Long Haul",
                                        "reason",
                                        LocalisedText.of(
                                                TextKey.ROUTE_REASON_WAYPOINT_UNAVAILABLE, Map.of("stop", 3))))));

        // Now recreate a route with Pilot 3, then fire pilot -> reach failure logs "beyond range"
        rig.lock.runLocked(() -> rig.campaign.setBodyOwnerForTesting(PHOENIX_2, null));
        // Actually test reachability by removing the Galleon from fleet1 while route includes PHOENIX_2!
        rig.lock.runLocked(() -> rig.campaign.hirePilotForTesting("julie-anne-roxford"));
        assertApplied(rig, new GameCommand.OpenShipInfo());
        assertApplied(rig, new GameCommand.OpenGroupComposition(false));
        assertApplied(
                rig,
                new GameCommand.CreateTradeRoute(
                        fleet1.sequenceDecimal(), List.of(HOME.taggedKey(), PHOENIX_2.taggedKey())));
        // Empty Galleon -> reachability check fails ("beyond range")
        rig.lock.runLocked(() -> rig.campaign.setFleetOrbitingForTesting(fleet1, HOME));
        rig.lock.runLocked(() -> rig.campaign.clearFleetCompositionForTesting(fleet1));
        advanceAndAckAll(rig);
        assertThat(tradeRouteOf(rig, fleet1)).isEmpty();
        assertThat(active(rig).economy().messages())
                .anySatisfy(m -> assertThat(m.detail())
                        .isEqualTo(LocalisedText.of(
                                TextKey.ROUTE_CANCELLED,
                                Map.of(
                                        "fleet",
                                        "Long Haul",
                                        "reason",
                                        LocalisedText.of(TextKey.ROUTE_REASON_WAYPOINT_RANGE, Map.of("stop", 1))))));

        // DeleteTradeRoute from GROUP_COMPOSITION & DisbandFleetGroup remove route cleanly
        rig.lock.runLocked(() -> rig.campaign.restoreGalleonForTesting(fleet1));
        assertApplied(
                rig,
                new GameCommand.CreateTradeRoute(
                        fleet1.sequenceDecimal(), List.of(HOME.taggedKey(), APOLLO.taggedKey())));
        var beforeDeletion = active(rig).economy().messages();
        assertApplied(rig, new GameCommand.DeleteTradeRoute(fleet1.sequenceDecimal()));
        assertThat(active(rig).economy().messages()).isEqualTo(beforeDeletion);
        assertThat(tradeRouteOf(rig, fleet1)).isEmpty();
        assertRejected(rig, new GameCommand.DeleteTradeRoute(fleet1.sequenceDecimal()), RejectionReason.WRONG_PHASE);

        // DisbandFleetGroup on an empty docked routed TRADE fleet removes route & fleet and returns to SHIP_INFO
        assertApplied(
                rig,
                new GameCommand.CreateTradeRoute(
                        fleet1.sequenceDecimal(), List.of(HOME.taggedKey(), APOLLO.taggedKey())));
        advanceUntilDocked(rig, fleet1, 25);
        rig.lock.runLocked(() -> rig.campaign.clearFleetCompositionForTesting(fleet1));
        assertThat(fleetView(rig, fleet1.sequenceDecimal()).manuallyDisbandable())
                .isTrue();
        assertApplied(rig, new GameCommand.OpenGroupComposition(false));
        assertApplied(rig, new GameCommand.DisbandFleetGroup(fleet1.sequenceDecimal()));
        assertThat(active(rig).economy().messages())
                .extracting(MessageLogEntryView::detail)
                .containsOnlyOnce(LocalisedText.of(
                        TextKey.ROUTE_CANCELLED,
                        Map.of("fleet", "Long Haul", "reason", LocalisedText.of(TextKey.ROUTE_REASON_DISBANDED))));
        assertThat(tradeRouteOf(rig, fleet1)).isEmpty();
        assertThat(screen(rig)).isEqualTo(NavigationScreen.SHIP_INFO);
    }

    @Test
    @DisplayName(
            "Builder/inspector upfront gates, interstellar rejection route preservation, item-full rejection/shutdown, and lost space battle route cleanup")
    void upfrontGatesInterstellarRejectionItemLockoutAndLostBattleCleanup() {
        var tradeId = EntityId.of(EntityKind.PLAYER_FLEET, 1L);
        var armyId = EntityId.of(EntityKind.PLAYER_FLEET, 2L);
        var galleon = dockedTradeFleet("Galleon", HOME, 0, 0, 1, FleetCargo.empty());
        var army = new PlayerFleet(
                "Escort",
                FleetKind.ARMY,
                FleetStatus.DOCKED,
                HOME,
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(2, 0, 0, 0, 0)),
                FleetCargo.empty());

        // 1. ARMY-only fleet list -> OpenTradeRouteInspector rejects upfront
        TestRig armyOnlyRig = buildRig(
                ImprovementSelections.allOff().with(Improvement.TRADE_ROUTES, true),
                "",
                0,
                List.of(new OrderedEntityRegistry.Entry<>(armyId, army)),
                List.of(),
                Map.of(HOME, 10_000, APOLLO, 10_000),
                Map.of(),
                List.of(HOME, APOLLO),
                List.of(),
                "",
                0);
        assertApplied(armyOnlyRig, new GameCommand.OpenShipInfo());
        assertRejected(armyOnlyRig, new GameCommand.OpenTradeRouteInspector(), RejectionReason.WRONG_PHASE);

        // 2. Trade fleet with 0 pilots -> OpenTradeRouteBuilder rejects upfront; hire pilot, empty hulls -> rejects;
        //    item-full hold with 0 ore -> rejects OpenTradeRouteBuilder & CreateTradeRoute
        TestRig noPilotRig = buildRig(
                ImprovementSelections.allOff().with(Improvement.TRADE_ROUTES, true),
                "",
                0,
                List.of(new OrderedEntityRegistry.Entry<>(tradeId, galleon)),
                List.of(),
                Map.of(HOME, 10_000, APOLLO, 10_000),
                Map.of(APOLLO, new OreStock(100, 0, 0, 0, 0, 0)),
                List.of(HOME, APOLLO),
                List.of(),
                "",
                0);
        assertApplied(noPilotRig, new GameCommand.OpenShipInfo());
        assertApplied(noPilotRig, new GameCommand.OpenGroupComposition(false));
        assertRejected(noPilotRig, new GameCommand.OpenTradeRouteBuilder(), RejectionReason.WRONG_PHASE);

        noPilotRig.lock.runLocked(() -> noPilotRig.campaign.hirePilotForTesting("jack-benson"));
        noPilotRig.lock.runLocked(() -> noPilotRig.campaign.clearFleetCompositionForTesting(tradeId));
        assertRejected(noPilotRig, new GameCommand.OpenTradeRouteBuilder(), RejectionReason.WRONG_PHASE);

        // Fill 8,000t Galleon completely with 160 miner-droid items (slot 12 = 50t each) -> room=0, ore=0
        noPilotRig.lock.runLocked(() -> {
            noPilotRig.campaign.restoreGalleonForTesting(tradeId);
            noPilotRig.campaign.setFleetCargoForTesting(
                    tradeId, new FleetCargo(OreStock.ZERO, List.of(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 160)));
        });
        assertRejected(noPilotRig, new GameCommand.OpenTradeRouteBuilder(), RejectionReason.WRONG_PHASE);
        assertRejected(
                noPilotRig,
                new GameCommand.CreateTradeRoute(
                        tradeId.sequenceDecimal(), List.of(HOME.taggedKey(), APOLLO.taggedKey())),
                RejectionReason.WRONG_PHASE);

        // 3. Valid route + SelectFleetGroup on TRADE_ROUTE_INSPECTOR rejects ARMY; rejected OrderFleetInterstellarMove
        //    (Antares >=4 with Pilot 2) preserves active route; APPROACHING_JUMP blocks creating a new route;
        //    runtime item-full lockout (room==0, ore==0) ends route cleanly; battle defeat deletes route and logs.
        TestRig combatRig = buildRig(
                ImprovementSelections.allOff().with(Improvement.TRADE_ROUTES, true),
                "jack-benson",
                20,
                List.of(
                        new OrderedEntityRegistry.Entry<>(tradeId, galleon),
                        new OrderedEntityRegistry.Entry<>(armyId, army)),
                List.of(),
                Map.of(HOME, 10_000, APOLLO, 10_000, PHOENIX_2, 10_000),
                Map.of(APOLLO, new OreStock(500, 0, 0, 0, 0, 0)),
                List.of(HOME, APOLLO, PHOENIX_2, ANTARES_2),
                List.of(new OrderedEntityRegistry.Entry<>(
                        EntityId.scoped(EntityKind.FOREIGN_FORCE, "morgrul", 1L),
                        new ForeignForce(
                                Optional.of(PHOENIX_2),
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                unitCounts(UnitClass.HUNTER, 5)))),
                "mach",
                40);
        assertApplied(combatRig, new GameCommand.OpenShipInfo());
        assertApplied(combatRig, new GameCommand.OpenTradeRouteInspector());
        assertRejected(
                combatRig, new GameCommand.SelectFleetGroup(armyId.sequenceDecimal()), RejectionReason.INVALID_TARGET);

        assertApplied(combatRig, new GameCommand.SelectFleetGroup(tradeId.sequenceDecimal()));
        assertApplied(combatRig, new GameCommand.OpenGroupComposition(false));
        assertApplied(
                combatRig,
                new GameCommand.CreateTradeRoute(
                        tradeId.sequenceDecimal(), List.of(HOME.taggedKey(), PHOENIX_2.taggedKey())));
        assertThat(fleetView(combatRig, tradeId.sequenceDecimal()).status())
                .isEqualTo(FleetStatus.APPROACHING_JUMP); // APPROACHING_JUMP

        // Rejected interstellar move to Antares (pilot range) must NOT destroy the active route
        assertApplied(combatRig, new GameCommand.OpenFleetControl());
        assertApplied(combatRig, new GameCommand.OpenDestinationPicker());
        assertRejected(
                combatRig,
                new GameCommand.OrderFleetInterstellarMove(tradeId.sequenceDecimal(), ANTARES.value()),
                RejectionReason.PILOT_OUT_OF_RANGE);
        assertThat(tradeRouteOf(combatRig, tradeId)).isPresent();
        assertThat(active(combatRig).economy().messages())
                .extracting(MessageLogEntryView::kind)
                .doesNotContain("TRADE_ROUTE_ENDED");
        assertApplied(combatRig, new GameCommand.CancelDestinationPicker());

        // Cannot open route builder while fleet is APPROACHING_JUMP
        assertApplied(combatRig, new GameCommand.OpenGroupComposition(false));
        assertApplied(combatRig, new GameCommand.DeleteTradeRoute(tradeId.sequenceDecimal()));
        assertRejected(combatRig, new GameCommand.OpenTradeRouteBuilder(), RejectionReason.WRONG_PHASE);

        // If an active route becomes item-full with 0 t ore, hourly pass ends it cleanly instead of infinite ping-pong
        combatRig.lock.runLocked(() -> {
            combatRig.campaign.setFleetOrbitingForTesting(tradeId, APOLLO);
            combatRig.campaign.setFleetCargoForTesting(tradeId, FleetCargo.empty());
        });
        assertApplied(
                combatRig,
                new GameCommand.CreateTradeRoute(
                        tradeId.sequenceDecimal(), List.of(HOME.taggedKey(), APOLLO.taggedKey())));
        combatRig.lock.runLocked(() -> combatRig.campaign.setFleetCargoForTesting(
                tradeId, new FleetCargo(OreStock.ZERO, List.of(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 160))));
        advanceAndAckAll(combatRig);
        assertThat(tradeRouteOf(combatRig, tradeId)).isEmpty();
        assertThat(active(combatRig).economy().messages())
                .anySatisfy(m -> assertThat(m.detail())
                        .isEqualTo(LocalisedText.of(
                                TextKey.ROUTE_CANCELLED,
                                Map.of(
                                        "fleet",
                                        "Galleon",
                                        "reason",
                                        LocalisedText.of(TextKey.ROUTE_REASON_NO_CARGO)))));

        // 4. Non-home Space Battle defeat at PHOENIX_2 clears docked routed fleet's route, sends it home, and logs
        combatRig.lock.runLocked(() -> {
            combatRig.campaign.setFleetCargoForTesting(tradeId, FleetCargo.empty());
            combatRig.campaign.setFleetOrbitingForTesting(tradeId, PHOENIX_2);
            combatRig.campaign.setFleetOrbitingForTesting(armyId, PHOENIX_2);
            combatRig.campaign.storesForTesting().addOreWrapped(PHOENIX_2, OreKind.DETOXIN, 100);
        });
        assertApplied(
                combatRig,
                new GameCommand.CreateTradeRoute(
                        tradeId.sequenceDecimal(), List.of(HOME.taggedKey(), PHOENIX_2.taggedKey())));
        assertThat(tradeRouteOf(combatRig, tradeId).orElseThrow().phase()).isEqualTo(TradeRoutePhase.DOCKED);
        assertApplied(combatRig, new GameCommand.OpenStarMap());
        assertApplied(combatRig, new GameCommand.InitiateSpaceAttack(PHOENIX_2.taggedKey(), "morgrul", 1));
        assertApplied(combatRig, new GameCommand.RetreatFromSpaceCombat());
        var spResult = active(combatRig).economy().spaceCombat().result();
        assertApplied(combatRig, new GameCommand.EndSpaceBattle(spResult.battleId(), spResult.resultId()));
        assertThat(tradeRouteOf(combatRig, tradeId)).isEmpty();
        assertThat(fleetView(combatRig, tradeId.sequenceDecimal()).targetBodyId())
                .isEqualTo(HOME.taggedKey());
        assertThat(active(combatRig).economy().messages())
                .anySatisfy(m -> assertThat(m.detail())
                        .isEqualTo(LocalisedText.of(
                                TextKey.ROUTE_CANCELLED,
                                Map.of(
                                        "fleet",
                                        "Galleon",
                                        "reason",
                                        LocalisedText.of(TextKey.ROUTE_REASON_LOST_COMBAT)))));
    }

    @Test
    @DisplayName(
            "Batched hourly trade-route pass preserves non-roster route order, shared-stop visibility, message order, and seeded RNG")
    void batchedHourlyTradeRoutesPassPreservesOrderStoresRngAndMessages() {
        var f1 = EntityId.of(EntityKind.PLAYER_FLEET, 1L);
        var f2 = EntityId.of(EntityKind.PLAYER_FLEET, 2L);
        var f3 = EntityId.of(EntityKind.PLAYER_FLEET, 3L);
        var f4 = EntityId.of(EntityKind.PLAYER_FLEET, 4L);
        var f5 = EntityId.of(EntityKind.PLAYER_FLEET, 5L);
        var f6 = EntityId.of(EntityKind.PLAYER_FLEET, 6L);
        var f7 = EntityId.of(EntityKind.PLAYER_FLEET, 7L);
        var f8 = EntityId.of(EntityKind.PLAYER_FLEET, 8L);

        List<Integer> zeroItems = Collections.nCopies(FleetCargo.ITEM_SLOT_COUNT, 0);
        FleetCargo detoxin300 = new FleetCargo(new OreAmounts(300, 0, 0, 0, 0, 0), zeroItems);

        PlayerFleet fleet1 = dockedTradeFleet("Trader 1", HOME, 1, 0, 0, detoxin300);
        PlayerFleet fleet2 = dockedTradeFleet("Trader 2", HOME, 1, 0, 0, detoxin300);
        PlayerFleet fleet3 = dockedTradeFleet("Trader 3", APOLLO, 1, 0, 0, FleetCargo.empty());
        PlayerFleet fleet4 = new PlayerFleet(
                "Trader 4",
                FleetKind.TRADE,
                FleetStatus.ORBITING,
                APOLLO,
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(1, 0, 0, 0, 0)),
                FleetCargo.empty());
        PlayerFleet fleet5 = dockedTradeFleet("Trader 5", AM4, 1, 0, 0, FleetCargo.empty());
        PlayerFleet fleet6 = dockedTradeFleet("Trader 6", AM1, 1, 0, 0, FleetCargo.empty());
        PlayerFleet fleet7 = new PlayerFleet(
                "Trader 7",
                FleetKind.TRADE,
                FleetStatus.IN_TRANSIT,
                KLLATOO,
                0,
                0,
                25,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(1, 0, 0, 0, 0)),
                FleetCargo.empty());
        PlayerFleet fleet8 = new PlayerFleet(
                "Trader 8",
                FleetKind.TRADE,
                FleetStatus.ORBITING,
                HOME,
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 3, new FleetUnitSlot(1, 0, 0, 0, 0)),
                FleetCargo.empty());

        var route1 = new TradeRoute(f1, List.of(HOME, APOLLO), 0, 1, TradeRoutePhase.DOCKED, 1, true);
        var route2 = new TradeRoute(f2, List.of(HOME, KLLATOO), 0, 1, TradeRoutePhase.DOCKED, 1, true);
        var route3 = new TradeRoute(f3, List.of(HOME, APOLLO), 1, 1, TradeRoutePhase.DOCKED, 1, true);
        var route4 = new TradeRoute(f4, List.of(HOME, APOLLO, AM4), 1, 1, TradeRoutePhase.FLYING, 0, true);
        var route5 = new TradeRoute(f5, List.of(HOME, AM4), 1, 1, TradeRoutePhase.DOCKED, 3, true);
        var route6 = new TradeRoute(f6, List.of(HOME, AM1), 1, 1, TradeRoutePhase.DOCKED, 2, true);
        var route7 = new TradeRoute(f7, List.of(HOME, KLLATOO), 1, 1, TradeRoutePhase.FLYING, 0, true);
        var route8 = new TradeRoute(f8, List.of(HOME, PHOENIX_2), 1, 1, TradeRoutePhase.FLYING, 0, true);

        List<OrderedEntityRegistry.Entry<PlayerFleet>> rosterOrder = List.of(
                new OrderedEntityRegistry.Entry<>(f1, fleet1),
                new OrderedEntityRegistry.Entry<>(f2, fleet2),
                new OrderedEntityRegistry.Entry<>(f3, fleet3),
                new OrderedEntityRegistry.Entry<>(f4, fleet4),
                new OrderedEntityRegistry.Entry<>(f5, fleet5),
                new OrderedEntityRegistry.Entry<>(f6, fleet6),
                new OrderedEntityRegistry.Entry<>(f7, fleet7),
                new OrderedEntityRegistry.Entry<>(f8, fleet8));
        // Deliberately store routes in non-roster order to discriminate roster execution from route-list compaction
        List<TradeRoute> scrambledRoutes = List.of(route7, route5, route3, route6, route2, route4, route8, route1);

        TestRig rigA = buildBatchedScenarioRig(rosterOrder, scrambledRoutes);
        TestRig rigB = buildBatchedScenarioRig(rosterOrder, scrambledRoutes);
        TestRig rigRosterOrder = buildBatchedScenarioRig(
                rosterOrder, List.of(route1, route2, route3, route4, route5, route6, route7, route8));

        for (TestRig rig : List.of(rigA, rigB, rigRosterOrder)) {
            rig.lock.runLocked(() -> rig.campaign.setBodyOwnerForTesting(AM1, new FactionId("morgrul")));
            advanceAndAckAll(rig);
        }

        // Hub cap = 1000 t, starting Detoxin = 800 t -> Trader 1 fills 200 t (100 left aboard), Trader 2 sees full hub
        assertThat(bodyView(rigA, HOME).ores().detoxin()).isEqualTo(1_000);
        PlayerFleetView f1After = fleetView(rigA, f1.sequenceDecimal());
        assertThat(f1After.cargoOres().detoxin()).isEqualTo(100);
        assertThat(f1After.targetBodyId()).isEqualTo(APOLLO.taggedKey());
        assertThat(f1After.leg2Work()).isBetween(80, 99);
        assertThat(tradeRouteOf(rigA, f1).orElseThrow().hubFullAlertArmed()).isTrue();

        PlayerFleetView f2After = fleetView(rigA, f2.sequenceDecimal());
        assertThat(f2After.cargoOres().detoxin()).isEqualTo(300);
        assertThat(f2After.targetBodyId()).isEqualTo(KLLATOO.taggedKey());
        assertThat(f2After.leg2Work()).isBetween(150, 199);
        assertThat(tradeRouteOf(rigA, f2).orElseThrow().hubFullAlertArmed()).isFalse();

        // Trader 3 drains Apollo's 200 t Detoxin -> Trader 4 sees 0 t in the same hour and skips docking for AM4
        assertThat(bodyView(rigA, APOLLO).ores().detoxin()).isZero();
        PlayerFleetView f3After = fleetView(rigA, f3.sequenceDecimal());
        assertThat(f3After.cargoOres().detoxin()).isEqualTo(200);
        assertThat(f3After.targetBodyId()).isEqualTo(HOME.taggedKey());
        assertThat(f3After.leg2Work()).isBetween(80, 99);

        TradeRoute r4After = tradeRouteOf(rigA, f4).orElseThrow();
        assertThat(r4After.phase()).isEqualTo(TradeRoutePhase.FLYING);
        assertThat(r4After.currentStopIndex()).isEqualTo(2);
        PlayerFleetView f4After = fleetView(rigA, f4.sequenceDecimal());
        assertThat(f4After.targetBodyId()).isEqualTo(AM4.taggedKey());
        assertThat(f4After.status()).isEqualTo(FleetStatus.IN_TRANSIT); // IN_TRANSIT
        assertThat(f4After.leg2Work()).isBetween(150, 199);

        // Trader 5 decremented dwell 3 -> 2; Trader 6 ended; Trader 7 stayed flying (25 - 21 = 4 work left)
        assertThat(tradeRouteOf(rigA, f5).orElseThrow().dwellHours()).isEqualTo(2);
        assertThat(tradeRouteOf(rigA, f6)).isEmpty();
        TradeRoute r7After = tradeRouteOf(rigA, f7).orElseThrow();
        assertThat(r7After.phase()).isEqualTo(TradeRoutePhase.FLYING);
        assertThat(r7After.currentStopIndex()).isEqualTo(1);
        assertThat(fleetView(rigA, f7.sequenceDecimal()).leg2Work()).isEqualTo(4);

        // Trader 8 launched cross-system towards PHOENIX_2 via 2-draw jump leg
        PlayerFleetView f8After = fleetView(rigA, f8.sequenceDecimal());
        assertThat(f8After.status()).isEqualTo(FleetStatus.APPROACHING_JUMP); // APPROACHING_JUMP
        assertThat(f8After.targetBodyId()).isEqualTo(PHOENIX_2.taggedKey());
        assertThat(f8After.leg1Work()).isBetween(200, 249);
        assertThat(f8After.jumpWork()).isEqualTo(1);
        assertThat(f8After.leg2Work()).isBetween(200, 249);

        // Surviving route order preserves scrambledRoutes relative order while execution followed playerFleets order
        List<EntityId> survivingRouteFleets = rigA.lock.supplyLocked(() -> rigA.campaign.forces().tradeRoutes().stream()
                .map(TradeRoute::fleetId)
                .toList());
        assertThat(survivingRouteFleets).containsExactly(f7, f5, f3, f2, f4, f8, f1);
        List<EntityId> rosterRouteFleets =
                rigRosterOrder.lock.supplyLocked(() -> rigRosterOrder.campaign.forces().tradeRoutes().stream()
                        .map(TradeRoute::fleetId)
                        .toList());
        assertThat(rosterRouteFleets).containsExactly(f1, f2, f3, f4, f5, f7, f8);

        List<MessageLogEntryView> routeMessages = active(rigA).economy().messages().stream()
                .filter(m -> m.kind().startsWith("TRADE_ROUTE_"))
                .toList();
        assertThat(routeMessages)
                .extracting(MessageLogEntryView::kind)
                .containsExactly("TRADE_ROUTE_HUB_FULL", "TRADE_ROUTE_ENDED");
        assertThat(routeMessages.get(0).subjectId()).isEqualTo("Trader 2");
        assertThat(routeMessages.get(1).subjectId()).isEqualTo("Trader 6");

        // Non-roster route storage order yields identical playerFleets (including RNG-drawn travel), stores, and
        // messages
        assertThat(rigA.lock.supplyLocked(() -> rigA.campaign.forces().playerFleets()))
                .isEqualTo(rigRosterOrder.lock.supplyLocked(
                        () -> rigRosterOrder.campaign.forces().playerFleets()));
        assertThat(active(rigA).economy().messages())
                .isEqualTo(active(rigRosterOrder).economy().messages());

        // Repeatable RNG-sampled travel legs and identical Forces across identically seeded runs
        assertThat(rigA.lock.supplyLocked(() -> rigA.campaign.forces()))
                .isEqualTo(rigB.lock.supplyLocked(() -> rigB.campaign.forces()));
        assertThat(active(rigA).economy().messages())
                .isEqualTo(active(rigB).economy().messages());
    }

    @Test
    @DisplayName(
            "HourSequence batched pass covers no-op, fleet-only relaunch, and route-only dwell update combinations")
    void batchedPassHandlesNoOpFleetOnlyAndRouteOnlyHours() {
        var f1 = EntityId.of(EntityKind.PLAYER_FLEET, 1L);
        var fleet1 = new PlayerFleet(
                "Trader 1",
                FleetKind.TRADE,
                FleetStatus.ORBITING,
                HOME,
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(1, 0, 0, 0, 0)),
                FleetCargo.empty());
        // Stationary at HOME while route targets APOLLO -> (fleetsChanged=true, routesChanged=false)
        var route1 = new TradeRoute(f1, List.of(HOME, APOLLO), 1, 1, TradeRoutePhase.FLYING, 0, true);
        TestRig rig = buildBatchedScenarioRig(List.of(new OrderedEntityRegistry.Entry<>(f1, fleet1)), List.of(route1));

        advanceAndAckAll(rig);
        PlayerFleetView launchedView = fleetView(rig, f1.sequenceDecimal());
        assertThat(launchedView.status()).isEqualTo(FleetStatus.IN_TRANSIT);
        assertThat(launchedView.targetBodyId()).isEqualTo(APOLLO.taggedKey());
        assertThat(tradeRouteOf(rig, f1)).contains(route1);

        // Running advanceTradeRoutesPass while fleet is mid-transit -> (fleetsChanged=false, routesChanged=false)
        Forces beforeNoOp = rig.lock.supplyLocked(
                () -> rig.campaign.hourSequenceForTesting().forces());
        Forces afterNoOp = rig.lock.supplyLocked(() -> {
            HourSequence hs = rig.campaign.hourSequenceForTesting();
            hs.advanceTradeRoutesPass(rig.random);
            return hs.forces();
        });
        assertThat(afterNoOp).isSameAs(beforeNoOp);

        // Dwell decrement only -> (fleetsChanged=false, routesChanged=true), preserving PlayerFleet Entry instance
        var dockedFleet = dockedTradeFleet("Trader 2", APOLLO, 1, 0, 0, FleetCargo.empty());
        var dwellingRoute = new TradeRoute(f1, List.of(HOME, APOLLO), 1, 1, TradeRoutePhase.DOCKED, 3, true);
        TestRig dwellRig = buildBatchedScenarioRig(
                List.of(new OrderedEntityRegistry.Entry<>(f1, dockedFleet)), List.of(dwellingRoute));
        OrderedEntityRegistry.Entry<PlayerFleet> beforeEntry = dwellRig.lock.supplyLocked(
                () -> dwellRig.campaign.forces().playerFleets().getFirst());
        advanceAndAckAll(dwellRig);
        OrderedEntityRegistry.Entry<PlayerFleet> afterEntry = dwellRig.lock.supplyLocked(
                () -> dwellRig.campaign.forces().playerFleets().getFirst());
        assertThat(afterEntry).isSameAs(beforeEntry);
        assertThat(tradeRouteOf(dwellRig, f1).orElseThrow().dwellHours()).isEqualTo(2);
    }

    @Test
    @DisplayName(
            "HourSequence.firstReachFailureStopIndex checks pilot availability, ship flight/Galleon capability, and first failing stop for intra-system and cross-system routes")
    void firstReachFailureStopIndexChecksPilotShipAndSystemReachability() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.tradeRoutes();
        PlayerFleet sloop = dockedTradeFleet("Sloop", HOME, 1, 0, 0, FleetCargo.empty());
        PlayerFleet galleon = dockedTradeFleet("Galleon", HOME, 0, 0, 1, FleetCargo.empty());
        PlayerFleet emptyFleet = dockedTradeFleet("Empty", HOME, 0, 0, 0, FleetCargo.empty());
        PlayerFleet antaresGalleon = dockedTradeFleet("Antares Galleon", ANTARES_2, 0, 0, 1, FleetCargo.empty());

        PersonnelState noPilot = PersonnelState.initial();
        PersonnelState grade1 = PersonnelState.initial();
        grade1.hire("bruce-jordan", new Treasury(1_000_000L, 0));
        PersonnelState grade2 = PersonnelState.initial();
        grade2.hire("jack-benson", new Treasury(1_000_000L, 0));
        PersonnelState grade3 = PersonnelState.initial();
        grade3.hire("julie-anne-roxford", new Treasury(1_000_000L, 0));

        assertThat(HourSequence.firstReachFailureStopIndex(sloop, List.of(HOME, APOLLO), noPilot, catalogue))
                .isZero();
        assertThat(HourSequence.firstReachFailureStopIndex(emptyFleet, List.of(HOME, APOLLO), grade3, catalogue))
                .isZero();
        assertThat(HourSequence.firstReachFailureStopIndex(sloop, List.of(HOME, APOLLO, KLLATOO), grade1, catalogue))
                .isEqualTo(-1);
        assertThat(HourSequence.firstReachFailureStopIndex(sloop, List.of(HOME, APOLLO, PHOENIX_2), grade3, catalogue))
                .isEqualTo(2);
        assertThat(HourSequence.firstReachFailureStopIndex(galleon, List.of(HOME, PHOENIX_2), grade1, catalogue))
                .isEqualTo(1);
        assertThat(HourSequence.firstReachFailureStopIndex(
                        galleon, List.of(HOME, PHOENIX_2, ANTARES_2), grade2, catalogue))
                .isEqualTo(2);
        assertThat(HourSequence.firstReachFailureStopIndex(antaresGalleon, List.of(HOME, APOLLO), grade2, catalogue))
                .isZero();
        assertThat(HourSequence.firstReachFailureStopIndex(
                        antaresGalleon, List.of(HOME, PHOENIX_2, ANTARES_2), grade3, catalogue))
                .isEqualTo(-1);
    }

    @Test
    @DisplayName(
            "FleetRosterView projection reuses shared TradeRouteAssignment.NONE sentinel and maps active routes cleanly")
    void projectionReusesSharedNoneSentinelAndMapsMixedRoutes() {
        var f1 = EntityId.of(EntityKind.PLAYER_FLEET, 1L);
        var f2 = EntityId.of(EntityKind.PLAYER_FLEET, 2L);
        var f3 = EntityId.of(EntityKind.PLAYER_FLEET, 3L);
        PlayerFleet fleet1 = dockedTradeFleet("Trader 1", HOME, 1, 0, 0, FleetCargo.empty());
        PlayerFleet fleet2 = dockedTradeFleet("Trader 2", HOME, 1, 0, 0, FleetCargo.empty());
        PlayerFleet fleet3 = dockedTradeFleet("Trader 3", HOME, 1, 0, 0, FleetCargo.empty());
        var route1 = new TradeRoute(f1, List.of(HOME, APOLLO), 1, 1, TradeRoutePhase.FLYING, 0, true);

        TestRig onRig = buildRig(
                ImprovementSelections.allOff().with(Improvement.TRADE_ROUTES, true),
                "bruce-jordan",
                20,
                List.of(
                        new OrderedEntityRegistry.Entry<>(f1, fleet1),
                        new OrderedEntityRegistry.Entry<>(f2, fleet2),
                        new OrderedEntityRegistry.Entry<>(f3, fleet3)),
                List.of(route1),
                Map.of(HOME, 10_000, APOLLO, 10_000),
                Map.of(),
                List.of(HOME, APOLLO));

        CampaignView.Active snap = active(onRig);
        PlayerFleetView f1View = snap.economy().fleets().playerFleets().stream()
                .filter(pf -> pf.id().equals(f1.sequenceDecimal()))
                .findFirst()
                .orElseThrow();
        assertThat(f1View.tradeRoute())
                .isEqualTo(new TradeRouteAssignment.Active(
                        List.of(HOME.taggedKey(), APOLLO.taggedKey()), 1, 1, TradeRoutePhase.FLYING, 0, true));
        var activeRoute = (TradeRouteAssignment.Active) f1View.tradeRoute();
        assertThat(activeRoute.stopBodyIds().get(0))
                .isSameAs(snap.economy().body(HOME.taggedKey()).orElseThrow().bodyId());
        assertThat(activeRoute.stopBodyIds().get(1))
                .isSameAs(snap.economy().body(APOLLO.taggedKey()).orElseThrow().bodyId());
        assertThat(f1View.targetBodyId())
                .isSameAs(snap.economy().body(HOME.taggedKey()).orElseThrow().bodyId());
        assertThat(fleetView(onRig, f2.sequenceDecimal()).tradeRoute()).isSameAs(TradeRouteAssignment.NONE);
        assertThat(fleetView(onRig, f3.sequenceDecimal()).tradeRoute()).isSameAs(TradeRouteAssignment.NONE);

        TestRig offRig = buildRig(
                ImprovementSelections.allOff(),
                "bruce-jordan",
                20,
                List.of(new OrderedEntityRegistry.Entry<>(f1, fleet1), new OrderedEntityRegistry.Entry<>(f2, fleet2)),
                List.of(route1),
                Map.of(HOME, 10_000, APOLLO, 10_000),
                Map.of(),
                List.of(HOME, APOLLO));
        assertThat(fleetView(offRig, f1.sequenceDecimal()).tradeRoute()).isSameAs(TradeRouteAssignment.NONE);
        assertThat(fleetView(offRig, f2.sequenceDecimal()).tradeRoute()).isSameAs(TradeRouteAssignment.NONE);

        var zeroOres = new CampaignResources(0, 0, 0, 0, 0, 0, 0, 0);
        var legacy19 = PlayerFleetView.builder("1", "Legacy 19", FleetKind.TRADE, FleetStatus.DOCKED, zeroOres)
                .targetBodyId(HOME.taggedKey())
                .targetSystemId(AMNESTY.value())
                .systemStarTarget(false)
                .justPerformedHyperspaceJump(false)
                .leg1Work(0)
                .jumpWork(0)
                .leg2Work(0)
                .estimatedRemainingHours(0)
                .slots(List.of())
                .cargoItems(List.of())
                .cargoCapacityTonnes(500L)
                .usedCargoSpaceTonnes(0L)
                .hasFlightCapableShip(true)
                .manuallyDisbandable(false)
                .build();
        var legacy16 = PlayerFleetView.builder("2", "Legacy 16", FleetKind.TRADE, FleetStatus.DOCKED, zeroOres)
                .targetBodyId(HOME.taggedKey())
                .leg1Work(0)
                .jumpWork(0)
                .leg2Work(0)
                .estimatedRemainingHours(0)
                .slots(List.of())
                .cargoItems(List.of())
                .cargoCapacityTonnes(500L)
                .usedCargoSpaceTonnes(0L)
                .hasFlightCapableShip(true)
                .manuallyDisbandable(false)
                .build();
        assertThat(legacy19.tradeRoute()).isSameAs(TradeRouteAssignment.NONE);
        assertThat(legacy16.tradeRoute()).isSameAs(TradeRouteAssignment.NONE);
    }

    private static TestRig buildBatchedScenarioRig(
            List<OrderedEntityRegistry.Entry<PlayerFleet>> fleetEntries, List<TradeRoute> routes) {
        return buildRig(
                ImprovementSelections.allOff().with(Improvement.TRADE_ROUTES, true),
                "jack-benson",
                20,
                fleetEntries,
                routes,
                Map.of(HOME, 1_000, APOLLO, 10_000, KLLATOO, 10_000, AM4, 10_000, AM1, 10_000, PHOENIX_2, 10_000),
                Map.of(HOME, new OreStock(800, 0, 0, 0, 0, 0), APOLLO, new OreStock(200, 0, 0, 0, 0, 0)),
                List.of(HOME, APOLLO, KLLATOO, AM4, AM1, PHOENIX_2));
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static Forces.UnitCounts unitCounts(UnitClass unitClass, int count) {
        var map = new java.util.EnumMap<UnitClass, Integer>(UnitClass.class);
        for (UnitClass uc : UnitClass.values()) {
            map.put(uc, uc == unitClass ? count : 0);
        }
        return new Forces.UnitCounts(map);
    }

    private static PlayerFleet dockedTradeFleet(
            String name, BodyRef body, int sloops, int trades, int galleons, FleetCargo cargo) {
        FleetComposition comp = FleetComposition.empty()
                .withSlot(0, 0, new FleetUnitSlot(sloops, 0, 0, 0, 0))
                .withSlot(0, 1, new FleetUnitSlot(trades, 0, 0, 0, 0))
                .withSlot(0, 3, new FleetUnitSlot(galleons, 0, 0, 0, 0));
        return new PlayerFleet(name, FleetKind.TRADE, FleetStatus.DOCKED, body, 0, 0, 0, comp, cargo);
    }

    private static TestRig buildRig(
            ImprovementSelections improvements,
            String pilotId,
            int pilotExp,
            List<OrderedEntityRegistry.Entry<PlayerFleet>> fleetEntries,
            List<TradeRoute> routes,
            Map<BodyRef, Integer> capacitiesThousandsByBody,
            Map<BodyRef, OreStock> bodyStores,
            List<BodyRef> ownedBodies) {
        return buildRig(
                improvements,
                pilotId,
                pilotExp,
                fleetEntries,
                routes,
                capacitiesThousandsByBody,
                bodyStores,
                ownedBodies,
                List.of(),
                "",
                0);
    }

    private static TestRig buildRig(
            ImprovementSelections improvements,
            String pilotId,
            int pilotExp,
            List<OrderedEntityRegistry.Entry<PlayerFleet>> fleetEntries,
            List<TradeRoute> routes,
            Map<BodyRef, Integer> capacitiesThousandsByBody,
            Map<BodyRef, OreStock> bodyStores,
            List<BodyRef> ownedBodies,
            List<OrderedEntityRegistry.Entry<ForeignForce>> foreignForces,
            String fighterId,
            int fighterExp) {
        DefinitionCatalogue catalogue = CoreTestCatalogues.tradeRoutes();
        var universeNames = new LinkedHashMap<BodyRef, String>();
        var systems = new LinkedHashMap<SystemId, SystemKnowledge>();
        var planets = new LinkedHashMap<BodyRef.Planet, PlanetKnowledge>();
        var bodyKnowledge = new ArrayList<BodyKnowledge>();
        for (SystemDefinition sys : catalogue.systems()) {
            systems.put(sys.id(), SystemKnowledge.EXPLORED);
        }
        for (BodyDefinition def : catalogue.bodies()) {
            BodyRef ref = def.location();
            universeNames.put(ref, ref.taggedKey());
            if (ref instanceof BodyRef.Planet planet) {
                planets.put(planet, PlanetKnowledge.EXPLORED);
            }
            bodyKnowledge.add(new BodyKnowledge(ref, true, 10, true));
        }
        var universe = new UniverseKnowledge(universeNames, systems, planets, bodyKnowledge);

        var holdings = new ArrayList<Politics.Holding>();
        for (BodyRef owned : ownedBodies) {
            holdings.add(new Politics.Holding(owned, new Politics.Player(), HOME.equals(owned)));
        }
        var politics = new Politics(
                holdings,
                List.of(new Politics.Faction(
                        new FactionId("morgrul"),
                        Optional.empty(),
                        true,
                        FactionRelation.HOSTILE,
                        1,
                        Set.of(),
                        0,
                        IntelligenceReportLevel.NONE)));

        var localEntries = new ArrayList<OrderedEntityRegistry.Entry<LocalForce>>();
        var colonies = new LinkedHashMap<BodyRef, ColonyState>();
        var facilityRegistry = OrderedEntityRegistry.<FacilityInstallation>create(EntityKind.FACILITY);
        var activeWork = new FacilityInstallation.Work(0, 100);
        var activeOp = new FacilityInstallation.Operation(true, 0, 0, 100);
        long localSeq = 0L;
        for (BodyRef owned : ownedBodies) {
            localSeq++;
            int capThousands = capacitiesThousandsByBody.getOrDefault(owned, 10_000) / 1000;
            if (capThousands == 0 && capacitiesThousandsByBody.getOrDefault(owned, 0) > 0) {
                capThousands = 1;
            }
            localEntries.add(new OrderedEntityRegistry.Entry<>(
                    EntityId.of(EntityKind.LOCAL_FORCE, localSeq),
                    new LocalForce(
                            owned,
                            "Force " + localSeq,
                            UnitCounts.zero(),
                            UnitWeapons.zero(),
                            capThousands,
                            LocalForce.ZERO_ITEMS)));
            colonies.put(owned, ColonyState.founded(10_000, 0, 0, 60.0, ColonyHazardState.NONE));
            facilityRegistry.create(_ -> new FacilityInstallation(
                    new FacilityTypeId("command-centre"),
                    new FacilityInstallation.Site(owned, 0, 0),
                    activeWork,
                    activeOp));
            facilityRegistry.create(_ -> new FacilityInstallation(
                    new FacilityTypeId("housing"), new FacilityInstallation.Site(owned, 2, 0), activeWork, activeOp));
            facilityRegistry.create(_ -> new FacilityInstallation(
                    new FacilityTypeId("food-resources"),
                    new FacilityInstallation.Site(owned, 4, 0),
                    activeWork,
                    activeOp));
            facilityRegistry.create(_ -> new FacilityInstallation(
                    new FacilityTypeId("hospital"), new FacilityInstallation.Site(owned, 6, 0), activeWork, activeOp));
            facilityRegistry.create(_ -> new FacilityInstallation(
                    new FacilityTypeId("radiation-shield"),
                    new FacilityInstallation.Site(owned, 8, 0),
                    activeWork,
                    activeOp));
            for (int sb = 0; sb < capThousands; sb++) {
                final int col = sb * 2;
                facilityRegistry.create(_ -> new FacilityInstallation(
                        new FacilityTypeId("storage-bay"),
                        new FacilityInstallation.Site(owned, col, 4),
                        activeWork,
                        activeOp));
            }
        }

        long fleetSeq =
                fleetEntries.stream().mapToLong(e -> e.id().sequence()).max().orElse(0L);
        var forces = new Forces(
                localEntries,
                List.of(),
                foreignForces,
                fleetEntries,
                localSeq,
                foreignForces.isEmpty() ? Map.of() : Map.of(new FactionId("morgrul"), (long) foreignForces.size()),
                fleetSeq,
                true,
                List.of(true, true, true, true),
                new PendingForeignLaunch.None(),
                routes);

        var techOrder =
                catalogue.inventions().stream().map(InventionDefinition::id).toList();
        var techStates = new LinkedHashMap<InventionId, ResearchKnowledge>();
        var researchWork = new LinkedHashMap<String, Integer>();
        for (InventionId id : techOrder) {
            techStates.put(id, ResearchKnowledge.DONE);
            researchWork.put(id.value(), 0);
        }
        var tech = new TechnologyIdeas(techOrder, techStates);

        var retainedColonyEntries = new ArrayList<OpeningRecords.Colony>();
        var colonyDetails = new ArrayList<RetainedEconomyState.ColonyDetail>();
        RetainedEconomyState.exportColonies(colonies, retainedColonyEntries, colonyDetails);

        var appointments = new LinkedHashMap<StaffRole, String>();
        if (!pilotId.isEmpty()) {
            appointments.put(StaffRole.PILOT, pilotId);
        }
        if (!fighterId.isEmpty()) {
            appointments.put(StaffRole.FIGHTER, fighterId);
        }
        var exp = new LinkedHashMap<StaffRole, Integer>();
        for (StaffRole role : StaffRole.values()) {
            int val = switch (role) {
                case PILOT -> pilotExp;
                case FIGHTER -> fighterExp;
                default -> 0;
            };
            exp.put(role, val);
        }
        var personnelSnap = new PersonnelSnapshot(
                appointments, exp, new DisciplineLevels(4, 4, 4, 4), List.of(), Optional.empty(), 0);

        var remoteOres = new LinkedHashMap<BodyRef, OreStock>();
        bodyStores.forEach((body, stock) -> {
            if (!HOME.equals(body) && !OreStock.ZERO.equals(stock)) {
                remoteOres.put(body, stock);
            }
        });
        OreStock homeOres = bodyStores.getOrDefault(HOME, OreStock.ZERO);

        var economy = new RetainedEconomyState(
                0,
                remoteOres,
                List.of(),
                colonyDetails,
                personnelSnap,
                SpaceLocalSnapshot.empty(),
                Optional.empty(),
                HOME,
                "",
                false,
                0,
                List.of(),
                List.of(),
                FleetListMode.MOBILE,
                fleetEntries.isEmpty() ? "" : fleetEntries.getFirst().id().sequenceDecimal(),
                "",
                org.openreunion.persistence.StoryClockState.empty(),
                new org.openreunion.persistence.SettledInteraction.None(),
                AMNESTY.value(),
                List.of());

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
        var strategic = new StrategicState(politics, forces, records, economy);
        var init = new InitialisedCampaign(
                UUID.nameUUIDFromBytes("trade-routes-test".getBytes()),
                HeroId.HERO_ONE,
                improvements,
                new ReunionLcg32(42L),
                6_000,
                new GameDate(2927, 6, 1, 0),
                0,
                200_000L,
                homeOres.toOreAmounts(),
                100,
                1,
                universe,
                facilityRegistry,
                tech,
                strategic);

        var lock = new SessionLock();
        var preState = SessionWorkflowState.initialise(
                lock,
                SessionWorkflowState.SYNTHETIC_TEST_RECIPE,
                ApplicationPreferences.defaults().withDefaultImprovements(improvements),
                true,
                CoreTestCatalogues.standardSeed(catalogue));
        var campaign = new CampaignState(lock, init, catalogue);
        var saves = new SnapshotSaveStorage();
        var rig = new TestRig(lock, catalogue, preState, campaign, saves, new ReunionLcg32(42L));
        lock.runLocked(() -> {
            preState.installCampaign(campaign);
            preState.activeScreen(NavigationScreen.COMMAND_ROOM);
        });
        return rig;
    }

    private static TestRig restoreRig(DefinitionCatalogue catalogue, SaveStorage saves, SaveSlot slot) {
        var lock = new SessionLock();
        var loaded = ((SaveStorage.LoadResult.Loaded) saves.read(slot, catalogue)).snapshot();
        var preState = SessionWorkflowState.initialise(
                lock,
                SessionWorkflowState.SYNTHETIC_TEST_RECIPE,
                ApplicationPreferences.defaults().withDefaultImprovements(loaded.improvements()),
                true,
                CoreTestCatalogues.standardSeed(catalogue));
        var rng = new ReunionLcg32(777L);
        var campaign = CampaignState.restore(lock, loaded, catalogue, rng);
        var rig = new TestRig(lock, catalogue, preState, campaign, (SnapshotSaveStorage) saves, rng);
        lock.runLocked(() -> {
            preState.installCampaign(campaign);
            preState.activeScreen(NavigationScreen.valueOf(loaded.activeScreen()));
        });
        return rig;
    }

    private static Optional<TradeRoute> tradeRouteOf(TestRig rig, EntityId fleetId) {
        return rig.lock.supplyLocked(() -> rig.campaign.forces().tradeRouteOf(fleetId));
    }

    private static void advanceUntilDocked(TestRig rig, EntityId fleetId, int maxHours) {
        int left = maxHours;
        while (left-- > 0) {
            TradeRoute route = tradeRouteOf(rig, fleetId).orElseThrow();
            if (route.phase() == TradeRoutePhase.DOCKED) {
                return;
            }
            advanceAndAckAll(rig);
        }
        throw new AssertionError(
                "Fleet " + fleetId + " did not enter DOCKED route phase within " + maxHours + " hours");
    }

    private static void advanceUntilTargetIndex(TestRig rig, EntityId fleetId, int stopIndex, int maxHours) {
        int left = maxHours;
        while (left-- > 0) {
            TradeRoute route = tradeRouteOf(rig, fleetId).orElseThrow();
            if (route.currentStopIndex() == stopIndex) {
                return;
            }
            advanceAndAckAll(rig);
        }
        throw new AssertionError(
                "Fleet " + fleetId + " did not retarget stop " + stopIndex + " within " + maxHours + " hours");
    }

    private static void advanceUntilStopAndDepart(TestRig rig, EntityId fleetId, int stopIndex, int maxHours) {
        int left = maxHours;
        boolean sawDockAtTarget = false;
        while (left-- > 0) {
            TradeRoute route = tradeRouteOf(rig, fleetId).orElseThrow();
            if (route.currentStopIndex() == stopIndex && route.phase() == TradeRoutePhase.DOCKED) {
                sawDockAtTarget = true;
            } else if (sawDockAtTarget && route.currentStopIndex() != stopIndex) {
                return;
            }
            advanceAndAckAll(rig);
        }
        throw new AssertionError(
                "Fleet " + fleetId + " did not dock and depart stop " + stopIndex + " within " + maxHours + " hours");
    }

    private static PlayerFleetView fleetView(TestRig rig, String fleetId) {
        return active(rig).economy().fleets().playerFleets().stream()
                .filter(pf -> pf.id().equals(fleetId))
                .findFirst()
                .orElseThrow();
    }

    private static BodyEconomyView bodyView(TestRig rig, BodyRef body) {
        return active(rig).economy().bodies().stream()
                .filter(b -> b.bodyId().equals(body.taggedKey()))
                .findFirst()
                .orElseThrow();
    }

    private static KnownBodyView knownBodyView(TestRig rig, BodyRef body) {
        return active(rig).knownBodies().stream()
                .filter(kb -> kb.bodyId().equals(body.taggedKey()))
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

    private static void advanceOneHour(TestRig rig) {
        assertApplied(rig, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        assertApplied(rig, new GameCommand.AdvanceOpportunity(Phase.WAITING));
    }

    private static void advanceAndAckAll(TestRig rig) {
        advanceOneHour(rig);
        String previousNoticeId = null;
        for (int drained = 0; drained <= MAX_DRAIN_NOTICES; drained++) {
            PendingNoticeView pn = active(rig).pendingNotice();
            if (pn instanceof PendingNoticeView.None) {
                return;
            }
            if (drained == MAX_DRAIN_NOTICES) {
                throw new AssertionError(
                        "Exceeded " + MAX_DRAIN_NOTICES + " notice acknowledgements; last pending notice: " + pn);
            }
            String id = noticeIdOf(pn);
            assertThat(id)
                    .as("AcknowledgeNotice did not clear or advance notice %s", pn)
                    .isNotEqualTo(previousNoticeId);
            previousNoticeId = id;
            assertApplied(rig, new GameCommand.AcknowledgeNotice(id));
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

    private static void assertRejected(TestRig rig, GameCommand cmd, RejectionReason reason) {
        CommandDispatchResult res = submit(rig, cmd);
        assertThat(res).as("Command %s result %s", cmd, res).isInstanceOf(CommandDispatchResult.Rejected.class);
        assertThat(((CommandDispatchResult.Rejected) res).reason()).isEqualTo(reason);
    }

    private static CampaignView.Active active(TestRig rig) {
        return rig.lock.supplyLocked(() -> (CampaignView.Active) rig.preState.publicCampaignView());
    }

    private static NavigationScreen screen(TestRig rig) {
        return rig.lock.supplyLocked(() -> rig.preState.activeScreen());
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
