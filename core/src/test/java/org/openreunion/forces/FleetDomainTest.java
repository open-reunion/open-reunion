package org.openreunion.forces;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.colonies.ColonyState;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.EntityId;
import org.openreunion.entity.EntityKind;
import org.openreunion.entity.OrderedEntityRegistry.Entry;
import org.openreunion.forces.Forces.ForeignForce;
import org.openreunion.forces.Forces.Garrison;
import org.openreunion.forces.Forces.LocalForce;
import org.openreunion.forces.Forces.StartingForces;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.forces.Forces.UnitWeapons;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.TradeRoutePhase;
import org.openreunion.model.UnitClass;
import org.openreunion.politics.Politics;
import org.openreunion.random.DrawTapeEntry;
import org.openreunion.random.DrawTapeRandom;
import org.openreunion.stores.OreStock;

class FleetDomainTest {
    private static final SystemId AMNESTY = new SystemId("amnesty");
    private static final BodyRef.Planet HOME = BodyRef.planet(AMNESTY, 5);
    private static final BodyRef MOON = BodyRef.moon(AMNESTY, 5, 1);
    private static final BodyRef.Planet COLONY_2 = BodyRef.planet(AMNESTY, 2);

    @Test
    @DisplayName("FleetKind exposes distinct kind numbers, zero-based permission indices, and category traversal order")
    void fleetKindContract() {
        assertThat(FleetKind.ARMY.kindNumber()).isEqualTo(1);
        assertThat(FleetKind.ARMY.permissionIndex()).isZero();
        assertThat(FleetKind.ARMY.categories())
                .containsExactly(FleetEquipmentCategory.SPACE_SHIPS, FleetEquipmentCategory.GROUND_UNITS);
        assertThat(FleetKind.ARMY.firstCategory()).isEqualTo(FleetEquipmentCategory.SPACE_SHIPS);
        assertThat(FleetKind.ARMY.nextCategory(FleetEquipmentCategory.SPACE_SHIPS))
                .isEqualTo(FleetEquipmentCategory.GROUND_UNITS);
        assertThat(FleetKind.ARMY.previousCategory(FleetEquipmentCategory.GROUND_UNITS))
                .isEqualTo(FleetEquipmentCategory.SPACE_SHIPS);

        assertThat(FleetKind.TRADE.kindNumber()).isEqualTo(2);
        assertThat(FleetKind.TRADE.permissionIndex()).isEqualTo(1);
        assertThat(FleetKind.TRADE.categories()).containsExactly(FleetEquipmentCategory.TRADE_SHIPS);

        assertThat(FleetKind.PIRATE.kindNumber()).isEqualTo(3);
        assertThat(FleetKind.PIRATE.permissionIndex()).isEqualTo(2);
        assertThat(FleetKind.PIRATE.categories())
                .containsExactly(FleetEquipmentCategory.SPACE_SHIPS, FleetEquipmentCategory.TRADE_SHIPS);

        assertThat(FleetKind.CARRIER.kindNumber()).isEqualTo(4);
        assertThat(FleetKind.CARRIER.permissionIndex()).isEqualTo(3);
        assertThat(FleetKind.CARRIER.categories()).containsExactly(FleetEquipmentCategory.SATELLITE_CARRIER);
    }

    @Test
    @DisplayName("FleetComposition stores 8 slots across 2 rows and tracks per-row emptiness")
    void fleetCompositionStoresEightSlotsAndTracksRowEmptiness() {
        FleetComposition empty = FleetComposition.empty();
        assertThat(empty.rowCountsEmpty(0)).isTrue();
        assertThat(empty.rowCountsEmpty(1)).isTrue();

        var loaded =
                empty.withSlot(0, 1, new FleetUnitSlot(4, 2, 1, 0, 0)).withSlot(1, 2, new FleetUnitSlot(7, 0, 3, 1, 0));
        assertThat(loaded.slots()).hasSize(FleetComposition.TOTAL_SLOTS);
        assertThat(loaded.slot(0, 1)).isEqualTo(new FleetUnitSlot(4, 2, 1, 0, 0));
        assertThat(loaded.slot(1, 2)).isEqualTo(new FleetUnitSlot(7, 0, 3, 1, 0));
        assertThat(loaded.rowCountsEmpty(0)).isFalse();
        assertThat(loaded.rowCountsEmpty(1)).isFalse();
    }

    @Test
    @DisplayName("FleetEquipmentTables distinguishes flight-capable ships, ground-only army groups, and cargo weights")
    void equipmentTablesAndFlightChecks() {
        PlayerFleet armyGroundOnly = new PlayerFleet(
                "Ground Only",
                FleetKind.ARMY,
                FleetStatus.DOCKED,
                HOME,
                0,
                0,
                0,
                FleetComposition.empty().withSlot(1, 0, new FleetUnitSlot(12, 0, 0, 0, 0)),
                FleetCargo.empty());
        assertThat(FleetEquipmentTables.hasFlightCapableShip(armyGroundOnly)).isFalse();
        assertThat(FleetEquipmentTables.hasEmptyUnitHulls(armyGroundOnly)).isFalse();

        PlayerFleet pirateGroundAndTradeRow = new PlayerFleet(
                "Pirate",
                FleetKind.PIRATE,
                FleetStatus.DOCKED,
                HOME,
                0,
                0,
                0,
                FleetComposition.empty().withSlot(1, 2, new FleetUnitSlot(2, 0, 0, 0, 0)),
                FleetCargo.empty());
        assertThat(FleetEquipmentTables.hasFlightCapableShip(pirateGroundAndTradeRow))
                .isTrue();

        PlayerFleet tradeWithCargo = new PlayerFleet(
                "Trader",
                FleetKind.TRADE,
                FleetStatus.DOCKED,
                HOME,
                0,
                0,
                0,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(4, 0, 0, 0, 0)),
                new FleetCargo(new OreAmounts(100, 0, 0, 0, 0, 0), List.of(1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 2)));
        assertThat(FleetEquipmentTables.shipCargoCapacityTonnes(tradeWithCargo)).isEqualTo(2_000L);
        assertThat(FleetEquipmentTables.usedCargoSpaceTonnes(tradeWithCargo)).isEqualTo(100L + 18_000L + (2L * 500L));
    }

    @Test
    @DisplayName("PlayerFleet validates allowed group characters, lengths, and travel time estimates")
    void playerFleetNamingAndEstimates() {
        PlayerFleet.validateFleetName("1st Army Grp 9", PlayerFleet.MAX_CREATE_NAME_LENGTH);
        PlayerFleet.validateFleetName("Extended Group 17", PlayerFleet.MAX_RENAME_LENGTH);
        assertThat(PlayerFleet.isAllowedNameChar(' ')).isTrue();
        assertThat(PlayerFleet.isAllowedNameChar('-')).isFalse();
        assertThatThrownBy(() -> PlayerFleet.validateFleetName("TooLongGroupNameX", PlayerFleet.MAX_CREATE_NAME_LENGTH))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PlayerFleet.validateFleetName("Bad_Name", PlayerFleet.MAX_RENAME_LENGTH))
                .isInstanceOf(IllegalArgumentException.class);

        PlayerFleet travelling = new PlayerFleet(
                "Scout",
                FleetKind.ARMY,
                FleetStatus.IN_TRANSIT,
                MOON,
                0,
                0,
                85,
                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(1, 0, 0, 0, 0)),
                FleetCargo.empty());
        assertThat(travelling.estimatedRemainingHours(0)).isEqualTo(85);
        assertThat(travelling.estimatedRemainingHours(19)).isEqualTo(5);
    }

    @Test
    @DisplayName(
            "Manual disband guard checks empty hulls, attachments, ores, items, and founded colony; disband compacts IDs and returns military units only")
    void manualDisbandAndMilitaryReturn() {
        Forces forces = new StartingForces(
                        List.of(LocalForce.of(HOME, UnitCounts.zero(), 10)),
                        List.of(),
                        List.of(),
                        true,
                        List.of(true, true, true, false))
                .instantiate(List.of(new FactionId("jaanosian")));

        var armyRes = forces.createPlayerFleet("First", FleetKind.ARMY, HOME);
        forces = armyRes.forces();
        EntityId armyId = armyRes.created().id();

        var pirateRes = forces.createPlayerFleet("Second", FleetKind.PIRATE, HOME);
        forces = pirateRes.forces();
        EntityId pirateId = pirateRes.created().id();

        var tradeRes = forces.createPlayerFleet("Third", FleetKind.TRADE, HOME);
        forces = tradeRes.forces();
        EntityId tradeId = tradeRes.created().id();

        var politics = new Politics(List.of(new Politics.Holding(HOME, new Politics.Player(), true)), List.of());
        Map<BodyRef, ColonyState> colonies =
                Map.of(HOME, ColonyState.founded(1_000, 20, 1, 50.0, ColonyHazardState.NONE));

        assertThat(forces.canManuallyDisband(armyId, politics, colonies)).isTrue();

        // Adding cargo ores or items blocks manual disbanding even with zero ship hulls.
        Forces withOres = forces.updatePlayerFleet(
                tradeId,
                f -> new PlayerFleet(
                        f.name(),
                        f.kind(),
                        f.status(),
                        f.target(),
                        0,
                        0,
                        0,
                        FleetComposition.empty(),
                        new FleetCargo(
                                new OreAmounts(1, 0, 0, 0, 0, 0),
                                FleetCargo.empty().items())));
        assertThat(withOres.canManuallyDisband(tradeId, politics, colonies)).isFalse();

        // Populate Army (space+ground) and Pirate (space+trade) and Trade at COLONY_2 (no LocalForce) to check disband
        // return.
        Forces loaded = forces.updatePlayerFleet(
                        armyId,
                        f -> new PlayerFleet(
                                f.name(),
                                f.kind(),
                                FleetStatus.DOCKED,
                                HOME,
                                0,
                                0,
                                0,
                                FleetComposition.empty()
                                        .withSlot(0, 0, new FleetUnitSlot(3, 4, 1, 0, 0))
                                        .withSlot(1, 1, new FleetUnitSlot(2, 5, 0, 0, 0)),
                                FleetCargo.empty()))
                .updatePlayerFleet(
                        pirateId,
                        f -> new PlayerFleet(
                                f.name(),
                                f.kind(),
                                FleetStatus.DOCKED,
                                HOME,
                                0,
                                0,
                                0,
                                FleetComposition.empty()
                                        .withSlot(0, 1, new FleetUnitSlot(2, 0, 3, 0, 0))
                                        .withSlot(1, 0, new FleetUnitSlot(5, 2, 0, 0, 0)),
                                FleetCargo.empty()))
                .updatePlayerFleet(
                        tradeId,
                        f -> new PlayerFleet(
                                f.name(),
                                f.kind(),
                                FleetStatus.DOCKED,
                                COLONY_2,
                                0,
                                0,
                                0,
                                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(1, 0, 0, 0, 0)),
                                FleetCargo.empty()));

        // Disband Army and Pirate -> merges Army space+ground and Pirate space-only into HOME LocalForce; preserves
        // remaining IDs.
        Forces afterDisbands = loaded.disbandPlayerFleet(armyId).disbandPlayerFleet(pirateId);
        assertThat(afterDisbands.playerFleets()).extracting(Entry::id).containsExactly(tradeId);
        LocalForce homeForce = afterDisbands.localForceAt(HOME).orElseThrow();
        assertThat(homeForce.units().counts().get(UnitClass.HUNTER)).isEqualTo(3);
        assertThat(homeForce.units().counts().get(UnitClass.STARFIGHTER)).isEqualTo(2);
        assertThat(homeForce.units().counts().get(UnitClass.BATTLE_TANK)).isEqualTo(2);
        assertThat(homeForce.weapons().countsFor(UnitClass.HUNTER)).containsExactly(4, 1, 0, 0);
        assertThat(homeForce.weapons().countsFor(UnitClass.BATTLE_TANK)).containsExactly(5, 0, 0, 0);
        assertThat(homeForce.weapons().countsFor(UnitClass.STARFIGHTER)).containsExactly(0, 3, 0, 0);

        // Disbanding Trade at COLONY_2 does NOT create a new LocalForce when none exists.
        Forces afterTradeDisband = afterDisbands.disbandPlayerFleet(tradeId);
        assertThat(afterTradeDisband.localForceAt(COLONY_2)).isEmpty();
        assertThat(afterTradeDisband.playerFleets()).isEmpty();

        // Subsequent creation must never reuse sequences 1..3.
        EntityId fourthId = afterTradeDisband
                .createPlayerFleet("Fourth", FleetKind.ARMY, HOME)
                .created()
                .id();
        assertThat(fourthId.sequence()).isEqualTo(4L);
    }

    @Test
    @DisplayName("Forces createPlayerFleet enforces unlocked access, unlocked kinds, and the 32-fleet ceiling")
    void createFleetLimitsAndPermissions() {
        Forces locked = new StartingForces(
                        List.of(LocalForce.of(HOME, UnitCounts.zero(), 10)),
                        List.of(),
                        List.of(),
                        false,
                        List.of(true, false, true, false))
                .instantiate(List.of(new FactionId("jaanosian")));
        assertThatThrownBy(() -> locked.createPlayerFleet("Test", FleetKind.ARMY, HOME))
                .isInstanceOf(IllegalStateException.class);

        Forces forces = locked.unlockGroupAccess(true, List.of(1));
        assertThatThrownBy(() -> forces.createPlayerFleet("Blocked Carrier", FleetKind.CARRIER, HOME))
                .isInstanceOf(IllegalArgumentException.class);

        Forces current = forces;
        for (int i = 0; i < PlayerFleet.MAX_PLAYER_FLEETS; i++) {
            current = current.createPlayerFleet("Group " + i, FleetKind.TRADE, HOME)
                    .forces();
        }
        Forces full = current;
        assertThat(full.playerFleets()).hasSize(PlayerFleet.MAX_PLAYER_FLEETS);
        assertThatThrownBy(() -> full.createPlayerFleet("Overflow", FleetKind.TRADE, HOME))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("UnitWeapons validates exact 4-slot arrays for all 8 shared classes")
    void unitWeaponsValidation() {
        UnitWeapons zero = UnitWeapons.zero();
        for (UnitClass cls : UnitClass.values()) {
            assertThat(zero.countsFor(cls)).containsExactly(0, 0, 0, 0);
        }
        var incomplete = new EnumMap<UnitClass, List<Integer>>(UnitClass.class);
        incomplete.put(UnitClass.HUNTER, List.of(1, 0, 0, 0));
        assertThatThrownBy(() -> new UnitWeapons(incomplete)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName(
            "annihilateSystem clears foreign forces in place, drops Antares stationary groups and routes, retargets inbound fleets with cargo intact, and preserves outbound fleets")
    void annihilatesSystemAndPreservesSlotIndexingAndInboundCargo() {
        var antares = new SystemId("antares");
        var orionis = new SystemId("orionis");
        var antares2 = BodyRef.planet(antares, 2);
        var antares3 = BodyRef.planet(antares, 3);
        var orionis3 = BodyRef.planet(orionis, 3);
        var lisonian = new FactionId("lisonian");
        var eran = new FactionId("eran");

        var oneHunter = new EnumMap<UnitClass, Integer>(UnitClass.class);
        for (UnitClass uc : UnitClass.values()) {
            oneHunter.put(uc, uc == UnitClass.HUNTER ? 5 : 0);
        }
        var activeUnits = new UnitCounts(oneHunter);

        var dockedAntaresFleet = new Entry<>(
                EntityId.of(EntityKind.PLAYER_FLEET, 1L),
                new PlayerFleet(
                        "Antares Docked",
                        FleetKind.TRADE,
                        FleetStatus.DOCKED,
                        antares3,
                        0,
                        0,
                        0,
                        FleetComposition.empty(),
                        FleetCargo.empty()));
        var orbitingAntaresFleet = new Entry<>(
                EntityId.of(EntityKind.PLAYER_FLEET, 2L),
                new PlayerFleet(
                        "Antares Orbit",
                        FleetKind.ARMY,
                        FleetStatus.ORBITING,
                        antares2,
                        0,
                        0,
                        0,
                        FleetComposition.empty(),
                        FleetCargo.empty()));
        var inboundFleetCargo =
                new FleetCargo(new OreStock(300, 0, 0, 0, 0, 0), List.of(47, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0));
        var inboundFleet = new Entry<>(
                EntityId.of(EntityKind.PLAYER_FLEET, 3L),
                new PlayerFleet(
                        "Inbound Antares",
                        FleetKind.TRADE,
                        FleetStatus.IN_TRANSIT,
                        antares2,
                        0,
                        0,
                        12,
                        FleetComposition.empty().withSlot(0, 3, new FleetUnitSlot(2, 0, 0, 0, 0)),
                        inboundFleetCargo));
        var outboundFleet = new Entry<>(
                EntityId.of(EntityKind.PLAYER_FLEET, 4L),
                new PlayerFleet(
                        "Outbound Orionis",
                        FleetKind.TRADE,
                        FleetStatus.IN_TRANSIT,
                        orionis3,
                        0,
                        0,
                        20,
                        FleetComposition.empty(),
                        new FleetCargo(
                                new OreStock(0, 400, 0, 0, 0, 0), List.of(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0))));

        var dockedRoute =
                new TradeRoute(dockedAntaresFleet.id(), List.of(HOME, antares3), 1, 1, TradeRoutePhase.DOCKED, 3, true);
        var outboundRoute =
                new TradeRoute(outboundFleet.id(), List.of(HOME, orionis3), 1, 1, TradeRoutePhase.FLYING, 0, true);

        var forces = new Forces(
                List.of(
                        new Entry<>(
                                EntityId.of(EntityKind.LOCAL_FORCE, 1L), LocalForce.of(HOME, UnitCounts.zero(), 10)),
                        new Entry<>(
                                EntityId.of(EntityKind.LOCAL_FORCE, 2L),
                                LocalForce.of(antares3, UnitCounts.zero(), 10))),
                List.of(new Garrison(antares2, activeUnits), new Garrison(orionis3, activeUnits)),
                List.of(
                        new Entry<>(
                                EntityId.scoped(EntityKind.FOREIGN_FORCE, "eran", 1L),
                                new ForeignForce(
                                        Optional.of(antares2),
                                        ForeignForceMission.ASSAULT,
                                        ForeignForceActivity.STATIONED,
                                        ForeignForceMission.NONE,
                                        0,
                                        0,
                                        activeUnits)),
                        new Entry<>(
                                EntityId.scoped(EntityKind.FOREIGN_FORCE, "lisonian", 1L),
                                new ForeignForce(
                                        Optional.of(antares3),
                                        ForeignForceMission.ASSAULT,
                                        ForeignForceActivity.IN_TRANSIT,
                                        ForeignForceMission.ASSAULT,
                                        15,
                                        0,
                                        activeUnits)),
                        new Entry<>(
                                EntityId.scoped(EntityKind.FOREIGN_FORCE, "lisonian", 2L),
                                new ForeignForce(
                                        Optional.of(orionis3),
                                        ForeignForceMission.ASSAULT,
                                        ForeignForceActivity.STATIONED,
                                        ForeignForceMission.NONE,
                                        0,
                                        0,
                                        activeUnits))),
                List.of(dockedAntaresFleet, orbitingAntaresFleet, inboundFleet, outboundFleet),
                2L,
                Map.of(eran, 1L, lisonian, 2L),
                4L,
                true,
                List.of(true, true, true, true),
                new PendingForeignLaunch.None(),
                List.of(dockedRoute, outboundRoute));

        var tape = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(50, 17), new DrawTapeEntry.Word(50, 29)));
        Forces annihilated = forces.annihilateSystem(antares, HOME, tape);

        assertThat(annihilated.localForceAt(HOME)).isPresent();
        assertThat(annihilated.localForceAt(antares3)).isEmpty();
        assertThat(annihilated.garrisonAt(antares2)).isEmpty();
        assertThat(annihilated.garrisonAt(orionis3)).isPresent();

        // Foreign force slots keep their exact 1-based indices (Lisonian slot 1 cleared dormant, slot 2 untouched!).
        ForeignForce clearedLisonian1 = annihilated.foreignForce(lisonian, 1).orElseThrow();
        assertThat(clearedLisonian1.location()).isEmpty();
        assertThat(clearedLisonian1.activity()).isEqualTo(ForeignForceActivity.DORMANT);
        assertThat(clearedLisonian1.units()).isEqualTo(UnitCounts.zero());
        assertThat(annihilated.foreignForce(lisonian, 2).orElseThrow().location())
                .contains(orionis3);
        assertThat(annihilated.foreignForce(eran, 1).orElseThrow().location()).isEmpty();

        // Stationary Antares groups and their routes removed; inbound retargeted home keeping cargo; outbound kept.
        assertThat(annihilated.playerFleet(dockedAntaresFleet.id())).isEmpty();
        assertThat(annihilated.playerFleet(orbitingAntaresFleet.id())).isEmpty();
        PlayerFleet retargeted =
                annihilated.playerFleet(inboundFleet.id()).orElseThrow().value();
        assertThat(retargeted.status()).isEqualTo(FleetStatus.APPROACHING_JUMP);
        assertThat(retargeted.targetBody()).contains(HOME);
        assertThat(retargeted.leg1Work()).isEqualTo(217);
        assertThat(retargeted.jumpWork()).isEqualTo(1);
        assertThat(retargeted.leg2Work()).isEqualTo(229);
        assertThat(retargeted.cargo()).isEqualTo(inboundFleetCargo);
        assertThat(annihilated.playerFleet(outboundFleet.id()).orElseThrow().value())
                .isEqualTo(outboundFleet.value());
        assertThat(annihilated.tradeRoutes()).containsExactly(outboundRoute);
    }

    @Test
    @DisplayName(
            "tickPendingForeignLaunch skips hostile-only dispatch when allied or eliminated while still chaining the next League slot")
    void ticksLeagueLaunchChainWithHostileGuardAndUnconditionalChaining() {
        var lisonian = new FactionId("lisonian");
        var undorling = new FactionId("undorling");
        var lyrae = new SystemId("lyrae");
        var lyrae3 = BodyRef.planet(lyrae, 3);
        var lyrae7 = BodyRef.planet(lyrae, 7);

        var forces = new Forces(
                List.of(),
                List.of(),
                List.of(
                        new Entry<>(
                                EntityId.scoped(EntityKind.FOREIGN_FORCE, "undorling", 1L),
                                new ForeignForce(
                                        Optional.of(lyrae3),
                                        ForeignForceMission.ASSAULT,
                                        ForeignForceActivity.STATIONED,
                                        ForeignForceMission.NONE,
                                        0,
                                        0,
                                        UnitCounts.zero())),
                        new Entry<>(
                                EntityId.scoped(EntityKind.FOREIGN_FORCE, "lisonian", 5L),
                                new ForeignForce(
                                        Optional.of(lyrae7),
                                        ForeignForceMission.ASSAULT,
                                        ForeignForceActivity.STATIONED,
                                        ForeignForceMission.NONE,
                                        0,
                                        0,
                                        UnitCounts.zero()))),
                List.of(),
                0L,
                Map.of(undorling, 1L, lisonian, 5L),
                0L,
                true,
                List.of(true, true, true, true),
                new PendingForeignLaunch.Scheduled(undorling, 1, 1, ForeignForceMission.ASSAULT),
                List.of());

        var politics = new Politics(
                List.of(),
                List.of(
                        new Politics.Faction(
                                undorling,
                                Optional.of(lyrae3),
                                true,
                                FactionRelation.ALLIED,
                                60,
                                Set.of(),
                                400_000,
                                IntelligenceReportLevel.NONE),
                        new Politics.Faction(
                                lisonian,
                                Optional.of(lyrae7),
                                true,
                                FactionRelation.HOSTILE,
                                70,
                                Set.of(),
                                400_000,
                                IntelligenceReportLevel.NONE)));

        var tape = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(500, 123)));
        Forces after = forces.tickPendingForeignLaunch(politics, tape);

        // Undorling 1 was allied (relation 6 != 2), so it is NOT dispatched; yet Lisonian 5 IS chained!
        assertThat(after.foreignForce(undorling, 1).orElseThrow().location()).contains(lyrae3);
        assertThat(after.foreignForce(undorling, 1).orElseThrow().activity()).isEqualTo(ForeignForceActivity.STATIONED);
        assertThat(after.pendingLaunch())
                .isEqualTo(new PendingForeignLaunch.Scheduled(lisonian, 5, 1123, ForeignForceMission.ASSAULT));
    }
}
