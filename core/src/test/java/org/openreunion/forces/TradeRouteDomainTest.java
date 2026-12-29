package org.openreunion.forces;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.EntityId;
import org.openreunion.entity.EntityKind;
import org.openreunion.entity.OrderedEntityRegistry.Entry;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.OreKind;
import org.openreunion.model.TradeRoutePhase;
import org.openreunion.politics.Politics;
import org.openreunion.random.ReunionLcg32;
import org.openreunion.stores.OreStock;

class TradeRouteDomainTest {
    private static final SystemId AMNESTY = new SystemId("amnesty");
    private static final SystemId PHOENIX = new SystemId("phoenix");
    private static final SystemId MIRACH = new SystemId("mirach");
    private static final BodyRef NEW_EARTH = BodyRef.planet(AMNESTY, 5);
    private static final BodyRef APOLLO = BodyRef.moon(AMNESTY, 5, 1);
    private static final BodyRef PHOENIX_2 = BodyRef.planet(PHOENIX, 2);
    private static final BodyRef RUSSEL = BodyRef.planet(MIRACH, 1);
    private static final BodyRef MIRACH_3 = BodyRef.planet(MIRACH, 3);
    private static final BodyRef MIR = BodyRef.moon(MIRACH, 3, 1);

    @Test
    @DisplayName("TradeRoute enforces 2..5 distinct stops, fleet ID kind, dwell bounds, and pickup cursor helpers")
    void tradeRouteInvariantsAndHelpers() {
        EntityId fleetId = EntityId.of(EntityKind.PLAYER_FLEET, 1L);
        var route = new TradeRoute(
                fleetId,
                List.of(NEW_EARTH, APOLLO, PHOENIX_2, RUSSEL, MIRACH_3),
                1,
                1,
                TradeRoutePhase.FLYING,
                0,
                true);

        assertThat(route.hubBody()).isEqualTo(NEW_EARTH);
        assertThat(route.currentTarget()).isEqualTo(APOLLO);
        assertThat(route.isHeadingToHub()).isFalse();
        assertThat(route.nextPickupIndexAfter(1)).isEqualTo(2);
        assertThat(route.nextPickupIndexAfter(4)).isEqualTo(1);

        TradeRoute docked = route.withStartedDocking();
        assertThat(docked.phase()).isEqualTo(TradeRoutePhase.DOCKED);
        assertThat(docked.dwellHours()).isEqualTo(TradeRoute.DOCK_DWELL_HOURS);
        assertThat(docked.withDecrementedDwell().dwellHours()).isEqualTo(4);

        assertThatThrownBy(() -> new TradeRoute(
                        EntityId.of(EntityKind.LOCAL_FORCE, 1L),
                        List.of(NEW_EARTH, APOLLO),
                        0,
                        1,
                        TradeRoutePhase.FLYING,
                        0,
                        true))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TradeRoute(fleetId, List.of(NEW_EARTH), 0, 1, TradeRoutePhase.FLYING, 0, true))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TradeRoute(
                        fleetId,
                        List.of(NEW_EARTH, APOLLO, PHOENIX_2, RUSSEL, MIRACH_3, MIR),
                        0,
                        1,
                        TradeRoutePhase.FLYING,
                        0,
                        true))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
                        new TradeRoute(fleetId, List.of(NEW_EARTH, NEW_EARTH), 0, 1, TradeRoutePhase.FLYING, 0, true))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
                        new TradeRoute(fleetId, List.of(NEW_EARTH, APOLLO), 0, 0, TradeRoutePhase.FLYING, 0, true))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
                        new TradeRoute(fleetId, List.of(NEW_EARTH, APOLLO), 0, 1, TradeRoutePhase.FLYING, 2, true))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
                        new TradeRoute(fleetId, List.of(NEW_EARTH, APOLLO), 0, 1, TradeRoutePhase.DOCKED, 0, true))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Forces binds at most one TradeRoute per active TRADE fleet and drops it when disbanding")
    void forcesRouteOwnershipAndDisbandCompaction() {
        EntityId tradeId = EntityId.of(EntityKind.PLAYER_FLEET, 1L);
        EntityId armyId = EntityId.of(EntityKind.PLAYER_FLEET, 2L);
        PlayerFleet tradeFleet = new PlayerFleet(
                "Hauler",
                FleetKind.TRADE,
                FleetStatus.DOCKED,
                NEW_EARTH,
                0,
                0,
                0,
                FleetComposition.empty(),
                FleetCargo.empty());
        PlayerFleet armyFleet = new PlayerFleet(
                "Escort",
                FleetKind.ARMY,
                FleetStatus.DOCKED,
                NEW_EARTH,
                0,
                0,
                0,
                FleetComposition.empty(),
                FleetCargo.empty());

        var validRoute = new TradeRoute(tradeId, List.of(NEW_EARTH, APOLLO), 1, 1, TradeRoutePhase.FLYING, 0, true);
        var forces = new Forces(
                List.of(),
                List.of(),
                List.of(),
                List.of(new Entry<>(tradeId, tradeFleet), new Entry<>(armyId, armyFleet)),
                0L,
                Map.of(),
                2L,
                true,
                List.of(true, true, false, false),
                new PendingForeignLaunch.None(),
                List.of(validRoute));

        assertThat(forces.tradeRouteOf(tradeId)).contains(validRoute);
        assertThat(forces.tradeRouteOf(armyId)).isEmpty();
        assertThat(forces.disbandPlayerFleet(tradeId).tradeRoutes()).isEmpty();
        assertThat(forces.withoutTradeRoute(tradeId).tradeRoutes()).isEmpty();

        var armyRoute = new TradeRoute(armyId, List.of(NEW_EARTH, APOLLO), 1, 1, TradeRoutePhase.FLYING, 0, true);
        assertThatThrownBy(() -> forces.withTradeRoute(armyRoute)).isInstanceOf(IllegalArgumentException.class);

        EntityId missingId = EntityId.of(EntityKind.PLAYER_FLEET, 99L);
        var danglingRoute =
                new TradeRoute(missingId, List.of(NEW_EARTH, APOLLO), 1, 1, TradeRoutePhase.FLYING, 0, true);
        assertThatThrownBy(() -> new Forces(
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(new Entry<>(tradeId, tradeFleet)),
                        0L,
                        Map.of(),
                        100L,
                        true,
                        List.of(true, true, false, false),
                        new PendingForeignLaunch.None(),
                        List.of(danglingRoute)))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> new Forces(
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(new Entry<>(tradeId, tradeFleet)),
                        0L,
                        Map.of(),
                        2L,
                        true,
                        List.of(true, true, false, false),
                        new PendingForeignLaunch.None(),
                        List.of(validRoute, validRoute)))
                .isInstanceOf(IllegalArgumentException.class);

        // Non-home battle defeat deletes route when TRADE_ROUTES ON and freezes it when OFF
        PlayerFleet awayTrade = new PlayerFleet(
                "Away Hauler",
                FleetKind.TRADE,
                FleetStatus.DOCKED,
                PHOENIX_2,
                0,
                0,
                0,
                FleetComposition.empty(),
                FleetCargo.empty());
        var awayRoute = new TradeRoute(tradeId, List.of(NEW_EARTH, PHOENIX_2), 1, 1, TradeRoutePhase.DOCKED, 2, true);
        var awayForces = new Forces(
                List.of(),
                List.of(),
                List.of(),
                List.of(new Entry<>(tradeId, awayTrade)),
                0L,
                Map.of(),
                1L,
                true,
                List.of(true, true, false, false),
                new PendingForeignLaunch.None(),
                List.of(awayRoute));
        var politics = new Politics(List.of(), List.of());
        Forces afterFrozenLoss = awayForces.applySpaceBattleEndReactions(
                (BodyRef.Planet) PHOENIX_2, false, politics, new ReunionLcg32(7L), false);
        assertThat(afterFrozenLoss.tradeRouteOf(tradeId)).contains(awayRoute);
        Forces afterActiveLoss = awayForces.applySpaceBattleEndReactions(
                (BodyRef.Planet) PHOENIX_2, false, politics, new ReunionLcg32(7L), true);
        assertThat(afterActiveLoss.tradeRouteOf(tradeId)).isEmpty();
        assertThat(afterActiveLoss.playerFleet(tradeId).orElseThrow().value().status())
                .isEqualTo(FleetStatus.APPROACHING_JUMP);
    }

    @Test
    @DisplayName("Forces validates 32-route cardinality and provides atomic fleet+route and batch updates")
    void forcesAtomicAndBatchTradeRouteUpdates() {
        var fleet1Id = EntityId.of(EntityKind.PLAYER_FLEET, 1L);
        var fleet2Id = EntityId.of(EntityKind.PLAYER_FLEET, 2L);
        var fleet3Id = EntityId.of(EntityKind.PLAYER_FLEET, 3L);
        var armyId = EntityId.of(EntityKind.PLAYER_FLEET, 4L);

        PlayerFleet trade1 = new PlayerFleet(
                "Hauler 1",
                FleetKind.TRADE,
                FleetStatus.ORBITING,
                NEW_EARTH,
                0,
                0,
                0,
                FleetComposition.empty(),
                FleetCargo.empty());
        PlayerFleet trade2 = new PlayerFleet(
                "Hauler 2",
                FleetKind.TRADE,
                FleetStatus.ORBITING,
                APOLLO,
                0,
                0,
                0,
                FleetComposition.empty(),
                FleetCargo.empty());
        PlayerFleet trade3 = new PlayerFleet(
                "Hauler 3",
                FleetKind.TRADE,
                FleetStatus.ORBITING,
                PHOENIX_2,
                0,
                0,
                0,
                FleetComposition.empty(),
                FleetCargo.empty());
        PlayerFleet army = new PlayerFleet(
                "Escort",
                FleetKind.ARMY,
                FleetStatus.ORBITING,
                NEW_EARTH,
                0,
                0,
                0,
                FleetComposition.empty(),
                FleetCargo.empty());

        var route1 = new TradeRoute(fleet1Id, List.of(NEW_EARTH, APOLLO), 1, 1, TradeRoutePhase.FLYING, 0, true);
        var route2 = new TradeRoute(fleet2Id, List.of(NEW_EARTH, PHOENIX_2), 1, 1, TradeRoutePhase.FLYING, 0, true);
        var forces = new Forces(
                List.of(),
                List.of(),
                List.of(),
                List.of(
                        new Entry<>(fleet1Id, trade1),
                        new Entry<>(fleet2Id, trade2),
                        new Entry<>(fleet3Id, trade3),
                        new Entry<>(armyId, army)),
                0L,
                Map.of(),
                4L,
                true,
                List.of(true, true, false, false),
                new PendingForeignLaunch.None(),
                List.of(route1, route2));

        // Atomic update replacing an existing route preserves order of both playerFleets and tradeRoutes
        TradeRoute updatedRoute1 = route1.withStartedDocking();
        Forces docked1 = forces.updatePlayerFleetAndTradeRoute(
                fleet1Id,
                f -> new PlayerFleet(
                        f.name(), f.kind(), FleetStatus.DOCKED, APOLLO, 0, 0, 0, f.composition(), f.cargo()),
                updatedRoute1);
        assertThat(docked1.playerFleets()).extracting(Entry::id).containsExactly(fleet1Id, fleet2Id, fleet3Id, armyId);
        assertThat(docked1.playerFleet(fleet1Id).orElseThrow().value().status()).isEqualTo(FleetStatus.DOCKED);
        assertThat(docked1.tradeRoutes()).containsExactly(updatedRoute1, route2);

        // Atomic update adding a new route appends it while preserving prior order
        var route3 = new TradeRoute(fleet3Id, List.of(NEW_EARTH, RUSSEL), 1, 1, TradeRoutePhase.FLYING, 0, true);
        Forces withAdded = docked1.updatePlayerFleetAndTradeRoute(
                fleet3Id,
                f -> new PlayerFleet(
                        f.name(), f.kind(), FleetStatus.IN_TRANSIT, RUSSEL, 0, 0, 120, f.composition(), f.cargo()),
                route3);
        assertThat(withAdded.tradeRoutes()).containsExactly(updatedRoute1, route2, route3);

        // Atomic update validation guards
        assertThatThrownBy(() -> withAdded.updatePlayerFleetAndTradeRoute(fleet1Id, f -> f, route2))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> withAdded.updatePlayerFleetAndTradeRoute(
                        EntityId.of(EntityKind.PLAYER_FLEET, 99L),
                        f -> f,
                        new TradeRoute(
                                EntityId.of(EntityKind.PLAYER_FLEET, 99L),
                                List.of(NEW_EARTH, APOLLO),
                                1,
                                1,
                                TradeRoutePhase.FLYING,
                                0,
                                true)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> withAdded.updatePlayerFleetAndTradeRoute(
                        fleet1Id,
                        f -> new PlayerFleet(
                                f.name(),
                                FleetKind.ARMY,
                                f.status(),
                                f.target(),
                                f.leg1Work(),
                                f.jumpWork(),
                                f.leg2Work(),
                                f.composition(),
                                f.cargo()),
                        updatedRoute1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> withAdded.updatePlayerFleetAndTradeRoute(null, f -> f, updatedRoute1))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> withAdded.updatePlayerFleetAndTradeRoute(fleet1Id, null, updatedRoute1))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> withAdded.updatePlayerFleetAndTradeRoute(fleet1Id, f -> f, null))
                .isInstanceOf(NullPointerException.class);

        // Atomic update dropping an assigned route preserves surviving route order
        Forces dropped2 = withAdded.updatePlayerFleetWithoutTradeRoute(
                fleet2Id,
                f -> new PlayerFleet(
                        f.name(), f.kind(), FleetStatus.ORBITING, NEW_EARTH, 0, 0, 0, f.composition(), f.cargo()));
        assertThat(dropped2.playerFleet(fleet2Id).orElseThrow().value().targetBody())
                .contains(NEW_EARTH);
        assertThat(dropped2.tradeRoutes()).containsExactly(updatedRoute1, route3);

        // Atomic update without route leaves surviving routes untouched when fleet had no route
        Forces armyUpdated = dropped2.updatePlayerFleetWithoutTradeRoute(
                armyId,
                f -> new PlayerFleet(
                        f.name(), f.kind(), FleetStatus.DOCKED, NEW_EARTH, 0, 0, 0, f.composition(), f.cargo()));
        assertThat(armyUpdated.tradeRoutes()).containsExactly(updatedRoute1, route3);
        assertThatThrownBy(() -> armyUpdated.updatePlayerFleetWithoutTradeRoute(
                        EntityId.of(EntityKind.PLAYER_FLEET, 99L), f -> f))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> armyUpdated.updatePlayerFleetWithoutTradeRoute(null, f -> f))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> armyUpdated.updatePlayerFleetWithoutTradeRoute(armyId, null))
                .isInstanceOf(NullPointerException.class);

        // Batch replacement constructs Forces once and still enforces constructor invariants
        Forces batched = armyUpdated.withPlayerFleetsAndTradeRoutes(
                List.of(new Entry<>(fleet1Id, trade1), new Entry<>(fleet2Id, trade2), new Entry<>(armyId, army)),
                List.of(route2));
        assertThat(batched.playerFleets()).hasSize(3);
        assertThat(batched.tradeRoutes()).containsExactly(route2);
        assertThat(batched.fleetAccess()).isTrue();
        assertThatThrownBy(() -> batched.withPlayerFleetsAndTradeRoutes(batched.playerFleets(), List.of(route3)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> batched.withPlayerFleetsAndTradeRoutes(
                        batched.playerFleets(),
                        List.of(new TradeRoute(
                                armyId, List.of(NEW_EARTH, APOLLO), 1, 1, TradeRoutePhase.FLYING, 0, true))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(
                        () -> batched.withPlayerFleetsAndTradeRoutes(batched.playerFleets(), List.of(route2, route2)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> batched.withPlayerFleetsAndTradeRoutes(null, List.of(route2)))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> batched.withPlayerFleetsAndTradeRoutes(batched.playerFleets(), null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> batched.withPlayerFleetsAndTradeRoutes(
                        List.of(new Entry<>(fleet1Id, trade1), new Entry<>(fleet1Id, trade2)), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> batched.withPlayerFleetsAndTradeRoutes(
                        List.of(new Entry<>(EntityId.of(EntityKind.PLAYER_FLEET, 99L), trade1)), List.of()))
                .isInstanceOf(IllegalArgumentException.class);

        // Full 32-fleet / 32-route Forces construction succeeds and validates max cardinality
        var maxFleets = new ArrayList<Entry<PlayerFleet>>(PlayerFleet.MAX_PLAYER_FLEETS);
        var maxRoutes = new ArrayList<TradeRoute>(PlayerFleet.MAX_PLAYER_FLEETS);
        for (int i = 1; i <= PlayerFleet.MAX_PLAYER_FLEETS; i++) {
            EntityId fid = EntityId.of(EntityKind.PLAYER_FLEET, i);
            maxFleets.add(new Entry<>(
                    fid,
                    new PlayerFleet(
                            "Trader " + i,
                            FleetKind.TRADE,
                            FleetStatus.ORBITING,
                            NEW_EARTH,
                            0,
                            0,
                            0,
                            FleetComposition.empty(),
                            FleetCargo.empty())));
            maxRoutes.add(new TradeRoute(fid, List.of(NEW_EARTH, APOLLO), 1, 1, TradeRoutePhase.FLYING, 0, true));
        }
        var maxForces = new Forces(
                List.of(),
                List.of(),
                List.of(),
                maxFleets,
                0L,
                Map.of(),
                PlayerFleet.MAX_PLAYER_FLEETS,
                true,
                List.of(true, true, false, false),
                new PendingForeignLaunch.None(),
                maxRoutes);
        assertThat(maxForces.tradeRoutes()).hasSize(PlayerFleet.MAX_PLAYER_FLEETS);
        for (int i = 0; i < PlayerFleet.MAX_PLAYER_FLEETS; i++) {
            assertThat(maxForces.tradeRouteOf(maxFleets.get(i).id())).contains(maxRoutes.get(i));
        }
    }

    @Test
    @DisplayName(
            "TradeRouteTransfer performs deterministic water-filling equal-share loading and canonical tie-breaking")
    void uniformWaterFillingLoading() {
        // Total positive body ore = 10 + 100 + 0 + 100 + 5 + 100 = 315; room = 100
        // Equal water-filling: round 1 takes 100/4=25? Wait: 4 ores >=10:
        // Active positive = 5 ores (DETOXIN 10, ENERGON 100, LEPITIUM 100, RAENIUM 5, TEXON 100).
        // Pass 1: 100 / 5 = 20 -> DETOXIN takes 10, RAENIUM takes 5, E/L/T take 20 each (total 75, rem 25).
        // Pass 2: 3 active left (E/L/T), 25 / 3 = 8 -> each +8 (total +24, rem 1).
        // Remainder 1 goes to earliest canonical ore -> ENERGON +1 => (10, 29, 0, 28, 5, 28).
        OreStock bodyOres = new OreStock(10, 100, 0, 100, 5, 100);
        FleetCargo initialCargo = FleetCargo.empty();

        TradeRouteTransfer.LoadOutcome outcome = TradeRouteTransfer.loadUniformly(bodyOres, initialCargo, 100L);
        assertThat(outcome.movedTonnes()).isEqualTo(100L);
        assertThat(outcome.remainingShipRoom()).isZero();
        assertThat(outcome.bodyHasRemainingOre()).isTrue();
        assertThat(outcome.updatedCargo().ores()).isEqualTo(new OreStock(10, 29, 0, 28, 5, 28));
        assertThat(outcome.updatedBodyOres()).isEqualTo(new OreStock(0, 71, 0, 72, 0, 72));

        // When total body ore <= room, all positive ore is lifted and bodyHasRemainingOre is false
        TradeRouteTransfer.LoadOutcome drainOutcome =
                TradeRouteTransfer.loadUniformly(new OreStock(12, 0, 18, 0, 0, 5), initialCargo, 500L);
        assertThat(drainOutcome.movedTonnes()).isEqualTo(35L);
        assertThat(drainOutcome.remainingShipRoom()).isEqualTo(465L);
        assertThat(drainOutcome.bodyHasRemainingOre()).isFalse();
        assertThat(drainOutcome.updatedBodyOres()).isEqualTo(OreStock.ZERO);
        assertThat(drainOutcome.updatedCargo().ores()).isEqualTo(new OreStock(12, 0, 18, 0, 0, 5));

        // Zero room moves nothing while preserving remaining-ore signal
        TradeRouteTransfer.LoadOutcome fullShip =
                TradeRouteTransfer.loadUniformly(new OreStock(1, 2, 3, 4, 5, 6), initialCargo, 0L);
        assertThat(fullShip.movedTonnes()).isZero();
        assertThat(fullShip.bodyHasRemainingOre()).isTrue();
    }

    @Test
    @DisplayName("TradeRouteTransfer performs partial per-ore hub unloading without pulling back overfull stores")
    void partialPerOreHubUnloading() {
        var cargo = new FleetCargo(
                new OreAmounts(500, 300, 200, 0, 0, 400), List.of(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0));
        // Hub cap = 10,000: DETOXIN already overfull (10,200), ENERGON has 100 room, KREMIR empty (0), TEXON has 250
        // room
        OreStock hubOres = new OreStock(10_200, 9_900, 0, 5_000, 0, 9_750);

        TradeRouteTransfer.UnloadOutcome outcome =
                TradeRouteTransfer.unloadPartiallyToHub(hubOres, cargo, 10_000L, 600L);

        // Unloaded: 0 DETOXIN + 100 ENERGON + 200 KREMIR + 250 TEXON = 550 t
        assertThat(outcome.movedTonnes()).isEqualTo(550L);
        assertThat(outcome.remainingShipRoom()).isEqualTo(1_150L);
        assertThat(outcome.updatedHubOres()).isEqualTo(new OreStock(10_200, 10_000, 200, 5_000, 0, 10_000));
        assertThat(outcome.updatedCargo().ores()).isEqualTo(new OreStock(500, 200, 0, 0, 0, 150));

        assertThat(TradeRouteTransfer.totalUnloadableTonnes(outcome.updatedHubOres(), outcome.updatedCargo(), 10_000L))
                .isZero();
        assertThat(OreKind.DETOXIN.key()).isEqualTo("detoxin");
    }
}
