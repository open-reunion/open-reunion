package org.openreunion.session.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.colonies.ColonyState;
import org.openreunion.colonies.ReconnaissanceState;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.EntityId;
import org.openreunion.entity.EntityIdAllocator;
import org.openreunion.entity.EntityKind;
import org.openreunion.entity.OrderedEntityRegistry;
import org.openreunion.facilities.ColonySetupTask;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.facilities.FacilityManager;
import org.openreunion.facilities.SurfaceTerrain;
import org.openreunion.forces.FleetCargo;
import org.openreunion.forces.FleetComposition;
import org.openreunion.forces.FleetDestination;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.ForeignForce;
import org.openreunion.forces.Forces.Garrison;
import org.openreunion.forces.Forces.LocalForce;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.forces.PendingForeignLaunch;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.forces.TradeRoute;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.TradeRoutePhase;
import org.openreunion.model.UnitClass;
import org.openreunion.politics.Politics;
import org.openreunion.random.SemanticRandom;
import org.openreunion.stores.OreStock;
import org.openreunion.stores.StorageAlertState;
import org.openreunion.stores.Stores;
import org.openreunion.testing.CoreTestCatalogues;

class SystemAnnihilationServiceTest {
    private static final SystemId AMNESTY = new SystemId("amnesty");
    private static final SystemId ANTARES = new SystemId("antares");
    private static final BodyRef.Planet HOME = BodyRef.planet(AMNESTY, 5);
    private static final BodyRef.Planet JADE = BodyRef.planet(AMNESTY, 7);
    private static final BodyRef.Planet ANTARES_1 = BodyRef.planet(ANTARES, 1);
    private static final BodyRef.Planet ANTARES_2 = BodyRef.planet(ANTARES, 2);
    private static final FactionId JAANOSIAN = new FactionId("jaanosian");
    private static final FactionId MORGRUL = new FactionId("morgrul");
    private static final FactionId ERAN = new FactionId("eran");
    private static final FacilityTypeId COMMAND_CENTRE = new FacilityTypeId("command-centre");

    @Test
    @DisplayName(
            "clearBodyState clears garrison, ores, holding, colony lifetime, droids, and solar satellites while retaining facilities and local force")
    void clearBodyStatePreservesFacilitiesAndLocalForce() {
        var host = new FakeHost(testCatalogue());
        host.facilities.addSeeded(
                COMMAND_CENTRE,
                new FacilityInstallation.Site(JADE, 1, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 0, 0, 100));
        host.stores.setOresOn(JADE, new OreStock(100, 50, 0, 0, 0, 0));
        host.colonies.put(JADE, ColonyState.founded(4_000, 20, 3, 50.0, ColonyHazardState.NONE));
        host.bodyDroids.put(JADE, 7);
        host.bodySolarSats.put(JADE, 3);
        host.forces = host.forces.ensureLocalForceForBody(JADE, "Jade forces").replaceGarrison(JADE, UnitCounts.zero());
        host.politics = host.politics.claimBodyForPlayer(JADE, false);

        new SystemAnnihilationService().clearBodyState(JADE, host);

        assertThat(host.forces.garrisonAt(JADE)).isEmpty();
        assertThat(host.forces.localForces()).hasSize(1);
        assertThat(host.stores.oresOn(JADE)).isEqualTo(OreStock.ZERO);
        assertThat(host.politics.ownerOf(JADE)).isEmpty();
        assertThat(host.colonies.get(JADE).founded()).isFalse();
        assertThat(host.bodyDroids.get(JADE)).isZero();
        assertThat(host.bodySolarSats.get(JADE)).isZero();
        assertThat(host.facilities.entries()).hasSize(1);
    }

    @Test
    @DisplayName("destroyBodyHoldings removes facilities and local forces in addition to clearing body state")
    void destroyBodyHoldingsRemovesFacilitiesAndLocalForce() {
        var host = new FakeHost(testCatalogue());
        host.facilities.addSeeded(
                COMMAND_CENTRE,
                new FacilityInstallation.Site(JADE, 1, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 0, 0, 100));
        host.forces = host.forces.ensureLocalForceForBody(JADE, "Jade forces").replaceGarrison(JADE, UnitCounts.zero());
        host.politics = host.politics.claimBodyForPlayer(JADE, false);

        new SystemAnnihilationService().destroyBodyHoldings(JADE, host);

        assertThat(host.politics.ownerOf(JADE)).isEmpty();
        assertThat(host.forces.garrisonAt(JADE)).isEmpty();
        assertThat(host.forces.localForces()).isEmpty();
        assertThat(host.facilities.entries()).isEmpty();
    }

    @Test
    @DisplayName(
            "destroyBodyHoldings purges both placed and unplaced facilities so repeated colony loss cannot accumulate unplaced records")
    void destroyBodyHoldingsPurgesPlacedAndUnplacedFacilitiesAcrossRepeatedCycles() {
        var host = new FakeHost(testCatalogue());
        var annihilation = new SystemAnnihilationService();
        var random = new RecordingRandom();
        SurfaceTerrain openTerrain = SurfaceTerrain.openGrid(20, 20);

        for (int cycle = 1; cycle <= 3; cycle++) {
            host.politics = host.politics.claimBodyForPlayer(JADE, false);
            host.colonies.put(JADE, ColonyState.founded(2_000, 20, 3, 50.0, ColonyHazardState.NONE));
            host.forces =
                    host.forces.ensureLocalForceForBody(JADE, "Jade forces").replaceGarrison(JADE, UnitCounts.zero());

            EntityId placedId = host.facilities
                    .placeAutoFacility(
                            JADE,
                            COMMAND_CENTRE,
                            host.catalogue,
                            Optional.of(openTerrain),
                            FacilityManager.UNBOUNDED_LIMIT,
                            random)
                    .orElseThrow();
            EntityId unplacedId = host.facilities
                    .placeAutoFacility(
                            JADE,
                            COMMAND_CENTRE,
                            host.catalogue,
                            Optional.empty(),
                            FacilityManager.UNBOUNDED_LIMIT,
                            random)
                    .orElseThrow();

            FacilityInstallation placed = host.facilities.find(placedId).orElseThrow();
            FacilityInstallation unplaced = host.facilities.find(unplacedId).orElseThrow();
            assertThat(placed.site().column()).isNotEqualTo(SurfaceTerrain.UNPLACED_COORD);
            assertThat(placed.site().row()).isNotEqualTo(SurfaceTerrain.UNPLACED_COORD);
            assertThat(unplaced.site().column()).isEqualTo(SurfaceTerrain.UNPLACED_COORD);
            assertThat(unplaced.site().row()).isEqualTo(SurfaceTerrain.UNPLACED_COORD);
            assertThat(host.facilities.count())
                    .as("Cycle %d must hold exactly one placed and one unplaced facility before collapse", cycle)
                    .isEqualTo(2);

            annihilation.destroyBodyHoldings(JADE, host);

            assertThat(host.facilities.count())
                    .as("Cycle %d must purge both placed and unplaced facility records", cycle)
                    .isZero();
            assertThat(host.facilities.entries()).isEmpty();
            assertThat(host.politics.ownerOf(JADE)).isEmpty();
            assertThat(host.forces.garrisonAt(JADE)).isEmpty();
            assertThat(host.forces.localForces()).isEmpty();
        }
    }

    @Test
    @DisplayName(
            "eliminateFaction clears all owned bodies, marks the faction eliminated, and deletes its foreign forces")
    void eliminateFactionClearsHoldingsAndForces() {
        var host = new FakeHost(testCatalogue());
        var morgrulAlloc = EntityIdAllocator.createScoped(EntityKind.FOREIGN_FORCE, "morgrul");
        EntityId morgrulForceId = morgrulAlloc.allocate();
        host.forces = Forces.builder()
                .localForces(List.of())
                .garrisons(List.of(new Garrison(JADE, UnitCounts.zero())))
                .foreignForces(List.of(new OrderedEntityRegistry.Entry<>(
                        morgrulForceId,
                        new ForeignForce(
                                Optional.of(JADE),
                                ForeignForceMission.STATIONED,
                                ForeignForceActivity.STATIONED,
                                ForeignForceMission.NONE,
                                0,
                                0,
                                UnitCounts.zero()))))
                .playerFleets(List.of())
                .localAllocator(0L)
                .foreignAllocators(Map.of(MORGRUL, morgrulAlloc.lastIssuedSequence()))
                .playerFleetAllocator(0L)
                .fleetAccess(false)
                .groupKindPermissions(List.of(false, false, false, false))
                .pendingLaunch(new PendingForeignLaunch.None())
                .build();
        host.politics = new Politics(
                List.of(new Politics.Holding(JADE, new Politics.Foreign(MORGRUL), true)),
                List.of(faction(JAANOSIAN, Optional.empty()), faction(MORGRUL, Optional.of(JADE))));
        host.stores.setOresOn(JADE, new OreStock(55, 0, 0, 0, 0, 0));
        host.colonies.put(JADE, ColonyState.founded(5_000, 20, 3, 50.0, ColonyHazardState.NONE));
        host.bodyDroids.put(JADE, 4);

        new SystemAnnihilationService().eliminateFaction(MORGRUL, host);

        assertThat(host.politics.ownerOf(JADE)).isEmpty();
        assertThat(host.politics.faction(MORGRUL).orElseThrow().alive()).isFalse();
        assertThat(host.forces.garrisonAt(JADE)).isEmpty();
        assertThat(host.forces.foreignForces()).isEmpty();
        assertThat(host.stores.oresOn(JADE)).isEqualTo(OreStock.ZERO);
        assertThat(host.colonies.get(JADE).founded()).isFalse();
        assertThat(host.bodyDroids.get(JADE)).isZero();
    }

    @Test
    @DisplayName(
            "sampleMorgrulGarrison consumes 16 RNG draws before attack 2 completes and 8 draws afterwards with early- vs late-base counts")
    void sampleMorgrulGarrisonDrawCountsAndBases() {
        var earlyRandom = new RecordingRandom();
        UnitCounts early = SystemAnnihilationService.sampleMorgrulGarrison(earlyRandom, false);
        assertThat(earlyRandom.drawCount()).isEqualTo(16L);
        assertThat(earlyRandom.bounds).containsExactly(5, 3, 0, 0, 10, 5, 0, 0, 5, 3, 0, 0, 10, 5, 0, 0);
        assertThat(early.counts().get(UnitClass.HUNTER)).isEqualTo(10);
        assertThat(early.counts().get(UnitClass.STARFIGHTER)).isEqualTo(3);
        assertThat(early.counts().get(UnitClass.TROOPER)).isEqualTo(10);
        assertThat(early.counts().get(UnitClass.BATTLE_TANK)).isZero();

        var lateRandom = new RecordingRandom();
        UnitCounts late = SystemAnnihilationService.sampleMorgrulGarrison(lateRandom, true);
        assertThat(lateRandom.drawCount()).isEqualTo(8L);
        assertThat(lateRandom.bounds).containsExactly(5, 3, 0, 0, 10, 5, 0, 0);
        assertThat(late.counts().get(UnitClass.HUNTER)).isEqualTo(30);
        assertThat(late.counts().get(UnitClass.STARFIGHTER)).isEqualTo(10);
        assertThat(late.counts().get(UnitClass.TROOPER)).isEqualTo(20);
        assertThat(late.counts().get(UnitClass.BATTLE_TANK)).isEqualTo(15);
    }

    @Test
    @DisplayName(
            "annihilateAntares purges system bodies, homes, starter tasks, satellites, spy ships, and logs trade route cancellation reasons")
    void annihilateAntaresPurgesSystemAndLogsTradeRoutes() {
        var host = new FakeHost(testCatalogue());
        var fleetAlloc = EntityIdAllocator.create(EntityKind.PLAYER_FLEET);
        EntityId strandedId = fleetAlloc.allocate();
        EntityId loopId = fleetAlloc.allocate();
        PlayerFleet stranded = new PlayerFleet(
                "Stranded",
                FleetKind.TRADE,
                FleetStatus.DOCKED,
                new FleetDestination.Body(ANTARES_1),
                0,
                0,
                0,
                FleetComposition.empty(),
                FleetCargo.empty());
        PlayerFleet loop = new PlayerFleet(
                "Outer Loop",
                FleetKind.TRADE,
                FleetStatus.IN_TRANSIT,
                new FleetDestination.Body(HOME),
                0,
                0,
                20,
                FleetComposition.empty(),
                FleetCargo.empty());
        TradeRoute strandedRoute =
                new TradeRoute(strandedId, List.of(HOME, JADE), 0, 1, TradeRoutePhase.DOCKED, 1, true);
        TradeRoute loopRoute = new TradeRoute(loopId, List.of(HOME, ANTARES_2), 0, 1, TradeRoutePhase.FLYING, 0, true);
        var localAlloc = EntityIdAllocator.create(EntityKind.LOCAL_FORCE);
        EntityId antaresLocalId = localAlloc.allocate();
        host.forces = new Forces(
                List.of(new OrderedEntityRegistry.Entry<>(
                        antaresLocalId, LocalForce.of(ANTARES_1, UnitCounts.zero(), 10))),
                List.of(new Garrison(ANTARES_1, UnitCounts.zero())),
                List.of(),
                List.of(
                        new OrderedEntityRegistry.Entry<>(strandedId, stranded),
                        new OrderedEntityRegistry.Entry<>(loopId, loop)),
                localAlloc.lastIssuedSequence(),
                Map.of(),
                fleetAlloc.lastIssuedSequence(),
                true,
                List.of(true, true, true, true),
                new PendingForeignLaunch.None(),
                List.of(strandedRoute, loopRoute));
        host.politics = new Politics(
                List.of(new Politics.Holding(ANTARES_1, new Politics.Foreign(ERAN), true)),
                List.of(faction(ERAN, Optional.of(ANTARES_1))));
        host.facilities.addSeeded(
                COMMAND_CENTRE,
                new FacilityInstallation.Site(ANTARES_1, 1, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 0, 0, 100));
        host.facilities.addStarterTask(
                ColonySetupTask.inactive(ANTARES_2, List.of(true, false, false, false, false, false)));
        host.stores.setOresOn(ANTARES_1, new OreStock(42, 0, 0, 0, 0, 0));
        host.colonies.put(ANTARES_1, ColonyState.founded(2_500, 20, 3, 50.0, ColonyHazardState.NONE));
        host.bodyDroids.put(ANTARES_1, 5);
        host.bodySolarSats.put(ANTARES_1, 2);
        host.bodySpyShips.put(ANTARES_1, 1);
        host.reconnaissance.setSatellite(ANTARES_1, SatelliteState.REGULAR);

        new SystemAnnihilationService().annihilateAntares(true, host, new RecordingRandom());

        assertThat(host.politics.faction(ERAN).orElseThrow().currentHome()).isEmpty();
        assertThat(host.politics.ownerOf(ANTARES_1)).isEmpty();
        assertThat(host.forces.garrisonAt(ANTARES_1)).isEmpty();
        assertThat(host.forces.localForces()).isEmpty();
        assertThat(host.forces.tradeRoutes()).isEmpty();
        assertThat(host.facilities.entries()).isEmpty();
        assertThat(host.facilities.starterTasks()).isEmpty();
        assertThat(host.stores.oresOn(ANTARES_1)).isEqualTo(OreStock.ZERO);
        assertThat(host.colonies.get(ANTARES_1).founded()).isFalse();
        assertThat(host.bodyDroids.get(ANTARES_1)).isZero();
        assertThat(host.bodySolarSats.get(ANTARES_1)).isZero();
        assertThat(host.bodySpyShips.get(ANTARES_1)).isZero();
        assertThat(host.reconnaissance.body(ANTARES_1).satellite()).isEqualTo(SatelliteState.NONE);
        assertThat(host.tradeLogs)
                .containsExactly(
                        "Stranded|amnesty.p5|"
                                + TextCatalogue.keyEcho().format(LocalisedText.of(TextKey.ROUTE_REASON_FLEET_LOST)),
                        "Outer Loop|antares.p2|"
                                + TextCatalogue.keyEcho()
                                        .format(LocalisedText.of(
                                                TextKey.ROUTE_REASON_WAYPOINT_UNAVAILABLE, Map.of("stop", 2))));
    }

    @Test
    @DisplayName(
            "formatLocalForceName replaces separators, strips invalid chars, truncates to max rename length, and falls back when blank")
    void formatLocalForceNameNormalisesAndTruncates() {
        assertThat(SystemAnnihilationService.formatLocalForceName("New-Jade_1!"))
                .isEqualTo("New Jade 1 forces");
        assertThat(SystemAnnihilationService.formatLocalForceName("VeryLongPlanetNameHere"))
                .hasSize(PlayerFleet.MAX_RENAME_LENGTH)
                .isEqualTo("VeryLongPlanetNam");
        assertThat(SystemAnnihilationService.formatLocalForceName("!!!---___")).isEqualTo("Planet forces");
    }

    private static Politics.Faction faction(FactionId id, Optional<BodyRef> home) {
        return new Politics.Faction(
                id, home, true, FactionRelation.HOSTILE, 10, Set.of(), 0, IntelligenceReportLevel.NONE);
    }

    private static DefinitionCatalogue testCatalogue() {
        return CoreTestCatalogues.standard();
    }

    private static final class FakeHost implements SystemAnnihilationService.Host {
        private final DefinitionCatalogue catalogue;
        private Politics politics;
        private Forces forces;
        private final Stores stores = new Stores(HOME, OreStock.ZERO, Map.of(), Map.of(), new StorageAlertState());
        private final FacilityManager facilities = FacilityManager.empty();
        private final Map<BodyRef, ColonyState> colonies = new HashMap<>();
        private final ReconnaissanceState reconnaissance;
        private final Map<BodyRef, Integer> bodyDroids = new HashMap<>();
        private final Map<BodyRef, Integer> bodySolarSats = new HashMap<>();
        private final Map<BodyRef, Integer> bodySpyShips = new HashMap<>();
        private final List<String> tradeLogs = new ArrayList<>();

        private FakeHost(DefinitionCatalogue catalogue) {
            this.catalogue = catalogue;
            this.politics = new Politics(List.of(), List.of());
            this.forces = Forces.builder()
                    .localForces(List.of())
                    .garrisons(List.of())
                    .foreignForces(List.of())
                    .playerFleets(List.of())
                    .localAllocator(0L)
                    .foreignAllocators(Map.of())
                    .playerFleetAllocator(0L)
                    .fleetAccess(false)
                    .groupKindPermissions(List.of(false, false, false, false))
                    .pendingLaunch(new PendingForeignLaunch.None())
                    .build();
            this.reconnaissance = ReconnaissanceState.initialise(catalogue, Map.of());
        }

        @Override
        public DefinitionCatalogue catalogue() {
            return catalogue;
        }

        @Override
        public Politics politics() {
            return politics;
        }

        @Override
        public void updatePolitics(Politics politics) {
            this.politics = politics;
        }

        @Override
        public Forces forces() {
            return forces;
        }

        @Override
        public void updateForces(Forces forces) {
            this.forces = forces;
        }

        @Override
        public Stores stores() {
            return stores;
        }

        @Override
        public FacilityManager facilities() {
            return facilities;
        }

        @Override
        public Map<BodyRef, ColonyState> colonies() {
            return colonies;
        }

        @Override
        public ReconnaissanceState reconnaissance() {
            return reconnaissance;
        }

        @Override
        public Map<BodyRef, Integer> bodyDroids() {
            return bodyDroids;
        }

        @Override
        public Map<BodyRef, Integer> bodySolarSats() {
            return bodySolarSats;
        }

        @Override
        public Map<BodyRef, Integer> bodySpyShips() {
            return bodySpyShips;
        }

        @Override
        public int totalSolarSats(BodyRef body) {
            return bodySolarSats.getOrDefault(body, 0);
        }

        @Override
        public String resolveBodyDisplayName(BodyRef body) {
            return body.taggedKey();
        }

        @Override
        public void appendTradeRouteEndedLog(String fleetName, BodyRef stop, LocalisedText reason) {
            tradeLogs.add(fleetName + "|" + stop.taggedKey() + "|"
                    + TextCatalogue.keyEcho().format(reason));
        }
    }

    private static final class RecordingRandom implements SemanticRandom {
        private final List<Integer> bounds = new ArrayList<>();
        private long draws;

        @Override
        public long stateUnsigned() {
            return 0L;
        }

        @Override
        public long drawCount() {
            return draws;
        }

        @Override
        public long nextUnsigned32() {
            draws++;
            return 0L;
        }

        @Override
        public int nextWord(int bound) {
            draws++;
            bounds.add(bound);
            return 0;
        }
    }
}
