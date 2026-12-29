package org.openreunion.colonies;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.SurfaceProfileId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.facilities.FacilityCategory;
import org.openreunion.definitions.facilities.FacilityTypeDefinition;
import org.openreunion.definitions.facilities.Footprint;
import org.openreunion.definitions.technology.InventionDefinition;
import org.openreunion.definitions.technology.ResearchRequirement;
import org.openreunion.definitions.universe.BodyDefinition;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.definitions.universe.MapBinding;
import org.openreunion.definitions.universe.SurfaceClassification;
import org.openreunion.definitions.universe.SurfaceProfileDefinition;
import org.openreunion.definitions.universe.SystemDefinition;
import org.openreunion.definitions.universe.TerrainPolicy;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.facilities.FacilityManager;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.DiscoveryRoute;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.random.DrawTapeEntry;
import org.openreunion.random.DrawTapeRandom;
import org.openreunion.random.Rational;
import org.openreunion.random.StochasticSampler;
import org.openreunion.technology.TechnologyIdeas;
import org.openreunion.testing.CoreTestCatalogues;
import org.openreunion.time.GameDate;

class DiscoveryEvaluatorTest {
    private static final SystemId AMNESTY = new SystemId("amnesty");
    private static final SystemId RIGEL = new SystemId("rigel");
    private static final BodyRef.Planet AMNESTY_P1 = BodyRef.planet(AMNESTY, 1);
    private static final BodyRef.Planet AMNESTY_HOME = BodyRef.planet(AMNESTY, 5);
    private static final BodyRef HOME_MOON = BodyRef.moon(AMNESTY, 5, 1);
    private static final BodyRef.Planet JADE = BodyRef.planet(AMNESTY, 7);
    private static final BodyRef.Planet RIGEL_P2 = BodyRef.planet(RIGEL, 2);

    private static final FacilityTypeId OBSERVATORY = new FacilityTypeId("observatory");
    private static final InventionId MENTAL_RADAR = new InventionId("mental-radar");

    @Test
    @DisplayName(
            "Observatory daily discovery rates scale 0%, 2%, 6.5%, 11%, 15.5%, 20% across 0..5 powered system observatories regardless of owner")
    void observatoryDailyProbabilityScaleAndPowerFiltering() {
        assertThat(DiscoveryEvaluator.observatoryDailyProbability(0)).isEqualTo(Rational.ZERO);
        assertThat(DiscoveryEvaluator.observatoryDailyProbability(1)).isEqualTo(Rational.of(20L, 1_000L));
        assertThat(DiscoveryEvaluator.observatoryDailyProbability(2)).isEqualTo(Rational.of(65L, 1_000L));
        assertThat(DiscoveryEvaluator.observatoryDailyProbability(3)).isEqualTo(Rational.of(110L, 1_000L));
        assertThat(DiscoveryEvaluator.observatoryDailyProbability(4)).isEqualTo(Rational.of(155L, 1_000L));
        assertThat(DiscoveryEvaluator.observatoryDailyProbability(5)).isEqualTo(Rational.of(200L, 1_000L));
        assertThat(DiscoveryEvaluator.observatoryDailyProbability(9)).isEqualTo(Rational.of(200L, 1_000L));

        var facilities = FacilityManager.empty();
        // Unpowered or unfinished observatories must NOT count towards powered system observatories.
        facilities.addSeeded(
                OBSERVATORY,
                new FacilityInstallation.Site(AMNESTY_HOME, 1, 1),
                new FacilityInstallation.Work(10, 100),
                new FacilityInstallation.Operation(true, 50, 750, 100));
        facilities.addSeeded(
                OBSERVATORY,
                new FacilityInstallation.Site(HOME_MOON, 1, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(false, 50, 750, 100));
        assertThat(DiscoveryEvaluator.countPoweredSystemObservatories(AMNESTY, facilities))
                .isZero();

        // Add two finished powered observatories on different bodies (planet + moon, regardless of owner).
        facilities.addSeeded(
                OBSERVATORY,
                new FacilityInstallation.Site(AMNESTY_HOME, 5, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 50, 750, 100));
        facilities.addSeeded(
                OBSERVATORY,
                new FacilityInstallation.Site(HOME_MOON, 5, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 50, 750, 100));
        assertThat(DiscoveryEvaluator.countPoweredSystemObservatories(AMNESTY, facilities))
                .isEqualTo(2);
    }

    @Test
    @DisplayName(
            "Due Jade fallback from 2928-04-01 overrides competing routes with zero discovery draws and respects date guard, closed system, and -4 status")
    void dueJadeFallbackPriorityAndDateGuards() {
        var catalogue = discoveryCatalogue();
        var facilities = FacilityManager.empty();
        facilities.addSeeded(
                OBSERVATORY,
                new FacilityInstallation.Site(AMNESTY_HOME, 1, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 50, 750, 100));
        var tech = techWithRadar(ResearchKnowledge.DONE);
        var zeroRng = new DrawTapeRandom(List.of());

        // Competing route exists (AMNESTY_P1 at -2 with fleet status > 2 and observatory + RIGEL_P2 at -4),
        // yet due Jade from 2928-04-01 at -3 takes priority with ZERO draws and no Observatory needed!
        var systemStatus =
                new LinkedHashMap<>(Map.of(AMNESTY, SystemKnowledge.EXPLORED, RIGEL, SystemKnowledge.EXPLORED));
        var planetStatus = new LinkedHashMap<>(Map.of(
                AMNESTY_P1, PlanetKnowledge.DISCOVERABLE_OBSERVATORY_OR_FLEET,
                AMNESTY_HOME, PlanetKnowledge.EXPLORED,
                JADE, PlanetKnowledge.DISCOVERABLE_OBSERVATORY,
                RIGEL_P2, PlanetKnowledge.DISCOVERABLE_MENTAL_RADAR));
        var noObsFacilities = FacilityManager.empty();

        var dueJade = DiscoveryEvaluator.evaluateGlobalDiscovery(
                new GameDate(2928, 4, 1, 0),
                Optional.empty(),
                catalogue,
                noObsFacilities,
                systemStatus,
                planetStatus,
                Set.of(AMNESTY),
                tech,
                zeroRng);
        assertThat(dueJade.discovered()).isTrue();
        assertThat(dueJade.body()).contains(JADE);
        assertThat(dueJade.route()).contains(DiscoveryRoute.JADE_DEADLINE);
        assertThat(dueJade.updatedLastDiscoveryDate()).contains(new GameDate(2928, 4, 1, 0));
        assertThat(zeroRng.drawCount()).isZero();

        // Same-date prior success skips Jade & all ordinary discovery routes with zero draws.
        var skippedSameDate = DiscoveryEvaluator.evaluateGlobalDiscovery(
                new GameDate(2928, 4, 1, 5),
                Optional.of(new GameDate(2928, 4, 1, 0)),
                catalogue,
                facilities,
                systemStatus,
                new LinkedHashMap<>(Map.of(
                        AMNESTY_P1, PlanetKnowledge.DISCOVERABLE_OBSERVATORY_OR_FLEET,
                        AMNESTY_HOME, PlanetKnowledge.EXPLORED,
                        JADE, PlanetKnowledge.DISCOVERABLE_OBSERVATORY,
                        RIGEL_P2, PlanetKnowledge.DISCOVERABLE_MENTAL_RADAR)),
                Set.of(AMNESTY),
                tech,
                zeroRng);
        assertThat(skippedSameDate.discovered()).isFalse();
        assertThat(zeroRng.drawCount()).isZero();

        // Pre-deadline (2928-03-30, last day of month 3 in 30-day calendar) consumes 0 draws and does NOT discover
        // Jade.
        var preDeadline = DiscoveryEvaluator.evaluateGlobalDiscovery(
                new GameDate(2928, 3, 30, 23),
                Optional.empty(),
                catalogue,
                noObsFacilities,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED, RIGEL, SystemKnowledge.HIDDEN),
                new LinkedHashMap<>(Map.of(
                        AMNESTY_P1, PlanetKnowledge.DISCOVERED,
                        AMNESTY_HOME, PlanetKnowledge.EXPLORED,
                        JADE, PlanetKnowledge.DISCOVERABLE_OBSERVATORY,
                        RIGEL_P2, PlanetKnowledge.DISCOVERABLE_MENTAL_RADAR)),
                Set.of(),
                techWithRadar(ResearchKnowledge.UNKNOWN),
                zeroRng);
        assertThat(preDeadline.discovered()).isFalse();
        assertThat(zeroRng.drawCount()).isZero();

        // Closed home system does NOT trigger Jade deadline.
        var closedHome = DiscoveryEvaluator.evaluateGlobalDiscovery(
                new GameDate(2928, 4, 1, 0),
                Optional.empty(),
                catalogue,
                noObsFacilities,
                Map.of(AMNESTY, SystemKnowledge.DISCOVERED, RIGEL, SystemKnowledge.HIDDEN),
                Map.of(
                        AMNESTY_P1, PlanetKnowledge.DISCOVERED,
                        AMNESTY_HOME, PlanetKnowledge.EXPLORED,
                        JADE, PlanetKnowledge.DISCOVERABLE_OBSERVATORY,
                        RIGEL_P2, PlanetKnowledge.DISCOVERABLE_MENTAL_RADAR),
                Set.of(),
                tech,
                zeroRng);
        assertThat(closedHome.discovered()).isFalse();

        // Status -4 on Jade NEVER triggers due fallback (falls through to ordinary Mental Radar route).
        long radarThreshold = StochasticSampler.quantiseHourlyThresholdFromDaily(Rational.of(1, 10));
        var radarMissTape = new DrawTapeRandom(List.of(new DrawTapeEntry.Unsigned32(radarThreshold)));
        var jadeStatusMinus4 = DiscoveryEvaluator.evaluateGlobalDiscovery(
                new GameDate(2928, 4, 2, 0),
                Optional.empty(),
                catalogue,
                noObsFacilities,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED, RIGEL, SystemKnowledge.HIDDEN),
                Map.of(
                        AMNESTY_P1, PlanetKnowledge.DISCOVERED,
                        AMNESTY_HOME, PlanetKnowledge.EXPLORED,
                        JADE, PlanetKnowledge.DISCOVERABLE_MENTAL_RADAR,
                        RIGEL_P2, PlanetKnowledge.DISCOVERABLE_MENTAL_RADAR),
                Set.of(),
                tech,
                radarMissTape);
        assertThat(jadeStatusMinus4.discovered()).isFalse();
        assertThat(radarMissTape.drawCount()).isEqualTo(1L);
    }

    @Test
    @DisplayName(
            "Ordinary discovery quantises cumulative boundaries with ties-to-even, skips selector on 1 route, and selects exact 5/7 boundary for 1/5 + 1/10")
    void ordinaryWeightedDiscoveryAndExactGridBoundaries() {
        // Check exact 32-bit grid rounding at 1/(2G) and 3/(2G).
        long g = StochasticSampler.GRID_SIZE;
        assertThat(StochasticSampler.quantiseProbability32(Rational.of(1L, 2L * g)))
                .isZero();
        assertThat(StochasticSampler.quantiseProbability32(Rational.of(3L, 2L * g)))
                .isEqualTo(2L);

        // Single positive route (fleet 1/5 on AMNESTY_P1): 1 trial draw, 0 selector draws!
        var catalogue = discoveryCatalogue();
        var facilities = FacilityManager.empty();
        var tech = techWithRadar(ResearchKnowledge.UNKNOWN);
        long fleetHourThreshold = StochasticSampler.quantiseHourlyThresholdFromDaily(Rational.of(1, 5));
        var singleSuccessTape = new DrawTapeRandom(List.of(new DrawTapeEntry.Unsigned32(fleetHourThreshold - 1)));
        var singleRes = DiscoveryEvaluator.evaluateGlobalDiscovery(
                new GameDate(2927, 9, 1, 0),
                Optional.empty(),
                catalogue,
                facilities,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED, RIGEL, SystemKnowledge.EXPLORED),
                Map.of(
                        AMNESTY_P1, PlanetKnowledge.DISCOVERABLE_OBSERVATORY_OR_FLEET,
                        AMNESTY_HOME, PlanetKnowledge.EXPLORED,
                        JADE, PlanetKnowledge.DISCOVERABLE_OBSERVATORY,
                        RIGEL_P2, PlanetKnowledge.DISCOVERABLE_MENTAL_RADAR),
                Set.of(AMNESTY),
                tech,
                singleSuccessTape);
        assertThat(singleRes.discovered()).isTrue();
        assertThat(singleRes.body()).contains(AMNESTY_P1);
        assertThat(singleRes.route()).contains(DiscoveryRoute.FLEET);
        assertThat(singleSuccessTape.drawCount()).isEqualTo(1L);

        // Two positive routes: AMNESTY_P1 fleet (1/5) + RIGEL_P2 Mental Radar (1/10):
        // P_day = 1 - (4/5)*(9/10) = 7/25. Ordered weights = [1/5, 2/25].
        // Cumulative boundary[0] = (1/5)/(7/25) = 5/7 -> quantise(5/7).
        long twoRouteThreshold = StochasticSampler.quantiseHourlyThresholdFromDaily(Rational.of(7, 25));
        long boundaryZero = StochasticSampler.quantiseProbability32(Rational.of(5, 7));

        // Selector draw = boundaryZero - 1 -> hits first route (AMNESTY_P1).
        var firstWinnerTape = new DrawTapeRandom(List.of(
                new DrawTapeEntry.Unsigned32(twoRouteThreshold - 1), new DrawTapeEntry.Unsigned32(boundaryZero - 1)));
        var selectFirst = DiscoveryEvaluator.evaluateGlobalDiscovery(
                new GameDate(2927, 9, 2, 0),
                Optional.empty(),
                catalogue,
                facilities,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED, RIGEL, SystemKnowledge.EXPLORED),
                Map.of(
                        AMNESTY_P1, PlanetKnowledge.DISCOVERABLE_OBSERVATORY_OR_FLEET,
                        AMNESTY_HOME, PlanetKnowledge.EXPLORED,
                        JADE, PlanetKnowledge.DISCOVERABLE_OBSERVATORY,
                        RIGEL_P2, PlanetKnowledge.DISCOVERABLE_MENTAL_RADAR),
                Set.of(AMNESTY),
                techWithRadar(ResearchKnowledge.DONE),
                firstWinnerTape);
        assertThat(selectFirst.body()).contains(AMNESTY_P1);
        assertThat(selectFirst.route()).contains(DiscoveryRoute.FLEET);
        assertThat(firstWinnerTape.drawCount()).isEqualTo(2L);

        // Selector draw = boundaryZero (not strictly < boundary) -> selects second route (RIGEL_P2 / MENTAL_RADAR)!
        var secondWinnerTape = new DrawTapeRandom(List.of(
                new DrawTapeEntry.Unsigned32(twoRouteThreshold - 1), new DrawTapeEntry.Unsigned32(boundaryZero)));
        var selectSecond = DiscoveryEvaluator.evaluateGlobalDiscovery(
                new GameDate(2927, 9, 2, 0),
                Optional.empty(),
                catalogue,
                facilities,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED, RIGEL, SystemKnowledge.EXPLORED),
                Map.of(
                        AMNESTY_P1, PlanetKnowledge.DISCOVERABLE_OBSERVATORY_OR_FLEET,
                        AMNESTY_HOME, PlanetKnowledge.EXPLORED,
                        JADE, PlanetKnowledge.DISCOVERABLE_OBSERVATORY,
                        RIGEL_P2, PlanetKnowledge.DISCOVERABLE_MENTAL_RADAR),
                Set.of(AMNESTY),
                techWithRadar(ResearchKnowledge.DONE),
                secondWinnerTape);
        assertThat(selectSecond.body()).contains(RIGEL_P2);
        assertThat(selectSecond.route()).contains(DiscoveryRoute.MENTAL_RADAR);
        assertThat(secondWinnerTape.drawCount()).isEqualTo(2L);

        // Failed trial consumes 1 trial draw and ZERO selector draws even with two positive routes.
        var failTape = new DrawTapeRandom(List.of(new DrawTapeEntry.Unsigned32(twoRouteThreshold)));
        var failedRes = DiscoveryEvaluator.evaluateGlobalDiscovery(
                new GameDate(2927, 9, 2, 0),
                Optional.empty(),
                catalogue,
                facilities,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED, RIGEL, SystemKnowledge.EXPLORED),
                Map.of(
                        AMNESTY_P1, PlanetKnowledge.DISCOVERABLE_OBSERVATORY_OR_FLEET,
                        AMNESTY_HOME, PlanetKnowledge.EXPLORED,
                        JADE, PlanetKnowledge.DISCOVERABLE_OBSERVATORY,
                        RIGEL_P2, PlanetKnowledge.DISCOVERABLE_MENTAL_RADAR),
                Set.of(AMNESTY),
                techWithRadar(ResearchKnowledge.DONE),
                failTape);
        assertThat(failedRes.discovered()).isFalse();
        assertThat(failTape.drawCount()).isEqualTo(1L);

        // Interior probability that rounds to grid endpoint 0 (1 / 2^40) STILL consumes 1 draw (misses cleanly),
        // while exact 0 and 1 consume ZERO draws.
        var tinyInterior = Rational.of(1L, 1L << 40);
        assertThat(StochasticSampler.quantiseHourlyThresholdFromDaily(tinyInterior))
                .isZero();
        var interiorTape = new DrawTapeRandom(List.of(new DrawTapeEntry.Unsigned32(0L)));
        assertThat(StochasticSampler.sampleHourlyFromDailyProbability(tinyInterior, interiorTape))
                .isFalse();
        assertThat(interiorTape.drawCount()).isEqualTo(1L);
        var endpointZeroTape = new DrawTapeRandom(List.of());
        assertThat(StochasticSampler.sampleHourlyFromDailyProbability(Rational.ZERO, endpointZeroTape))
                .isFalse();
        assertThat(StochasticSampler.sampleHourlyFromDailyProbability(Rational.ONE, endpointZeroTape))
                .isTrue();
        assertThat(endpointZeroTape.drawCount()).isZero();
    }

    @Test
    @DisplayName(
            "Mental Radar discovery gates strictly on open Rigel, DONE knowledge, -4 status, same-date suppression, and 1/10 hourly threshold")
    void mentalRadarDiscoveryGatingAndExactThreshold() {
        var catalogue = discoveryCatalogue();
        var facilities = FacilityManager.empty();
        var zeroRng = new DrawTapeRandom(List.of());
        var date = new GameDate(2929, 3, 10, 4);

        // Known-only Rigel (0) never admits Mental Radar discovery and consumes 0 draws.
        var knownOnlyRigel = DiscoveryEvaluator.evaluateGlobalDiscovery(
                date,
                Optional.empty(),
                catalogue,
                facilities,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED, RIGEL, SystemKnowledge.DISCOVERED),
                Map.of(
                        AMNESTY_P1, PlanetKnowledge.DISCOVERED,
                        AMNESTY_HOME, PlanetKnowledge.EXPLORED,
                        JADE, PlanetKnowledge.DISCOVERED,
                        RIGEL_P2, PlanetKnowledge.DISCOVERABLE_MENTAL_RADAR),
                Set.of(),
                techWithRadar(ResearchKnowledge.DONE),
                zeroRng);
        assertThat(knownOnlyRigel.discovered()).isFalse();
        assertThat(zeroRng.drawCount()).isZero();

        // Open Rigel (1) with non-DONE Mental Radar states never admits discovery and consumes 0 draws.
        for (ResearchKnowledge state : List.of(
                ResearchKnowledge.UNKNOWN,
                ResearchKnowledge.FOR_ANALYSIS,
                ResearchKnowledge.AVAILABLE,
                ResearchKnowledge.DEVELOPING,
                ResearchKnowledge.ANALYSING)) {
            var incompleteRadar = DiscoveryEvaluator.evaluateGlobalDiscovery(
                    date,
                    Optional.empty(),
                    catalogue,
                    facilities,
                    Map.of(AMNESTY, SystemKnowledge.EXPLORED, RIGEL, SystemKnowledge.EXPLORED),
                    Map.of(
                            AMNESTY_P1, PlanetKnowledge.DISCOVERED,
                            AMNESTY_HOME, PlanetKnowledge.EXPLORED,
                            JADE, PlanetKnowledge.DISCOVERED,
                            RIGEL_P2, PlanetKnowledge.DISCOVERABLE_MENTAL_RADAR),
                    Set.of(),
                    techWithRadar(state),
                    zeroRng);
            assertThat(incompleteRadar.discovered())
                    .as("Mental Radar knowledge %s must not discover rigel.p2", state)
                    .isFalse();
            assertThat(zeroRng.drawCount()).isZero();
        }

        // Same-date prior discovery suppresses Mental Radar discovery with 0 draws.
        var sameDateSuppressed = DiscoveryEvaluator.evaluateGlobalDiscovery(
                date,
                Optional.of(new GameDate(2929, 3, 10, 1)),
                catalogue,
                facilities,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED, RIGEL, SystemKnowledge.EXPLORED),
                Map.of(
                        AMNESTY_P1, PlanetKnowledge.DISCOVERED,
                        AMNESTY_HOME, PlanetKnowledge.EXPLORED,
                        JADE, PlanetKnowledge.DISCOVERED,
                        RIGEL_P2, PlanetKnowledge.DISCOVERABLE_MENTAL_RADAR),
                Set.of(),
                techWithRadar(ResearchKnowledge.DONE),
                zeroRng);
        assertThat(sameDateSuppressed.discovered()).isFalse();
        assertThat(zeroRng.drawCount()).isZero();

        // Exact daily-equivalent 1/10 hourly quantised threshold: threshold - 1 hits (1 draw, 0 selector draws),
        // threshold misses (1 draw).
        long radarThreshold = StochasticSampler.quantiseHourlyThresholdFromDaily(Rational.of(1L, 10L));
        var missTape = new DrawTapeRandom(List.of(new DrawTapeEntry.Unsigned32(radarThreshold)));
        var missed = DiscoveryEvaluator.evaluateGlobalDiscovery(
                date,
                Optional.empty(),
                catalogue,
                facilities,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED, RIGEL, SystemKnowledge.EXPLORED),
                Map.of(
                        AMNESTY_P1, PlanetKnowledge.DISCOVERED,
                        AMNESTY_HOME, PlanetKnowledge.EXPLORED,
                        JADE, PlanetKnowledge.DISCOVERED,
                        RIGEL_P2, PlanetKnowledge.DISCOVERABLE_MENTAL_RADAR),
                Set.of(),
                techWithRadar(ResearchKnowledge.DONE),
                missTape);
        assertThat(missed.discovered()).isFalse();
        assertThat(missTape.drawCount()).isEqualTo(1L);

        var hitTape = new DrawTapeRandom(List.of(new DrawTapeEntry.Unsigned32(radarThreshold - 1L)));
        var hit = DiscoveryEvaluator.evaluateGlobalDiscovery(
                date,
                Optional.empty(),
                catalogue,
                facilities,
                Map.of(AMNESTY, SystemKnowledge.EXPLORED, RIGEL, SystemKnowledge.EXPLORED),
                Map.of(
                        AMNESTY_P1, PlanetKnowledge.DISCOVERED,
                        AMNESTY_HOME, PlanetKnowledge.EXPLORED,
                        JADE, PlanetKnowledge.DISCOVERED,
                        RIGEL_P2, PlanetKnowledge.DISCOVERABLE_MENTAL_RADAR),
                Set.of(),
                techWithRadar(ResearchKnowledge.DONE),
                hitTape);
        assertThat(hit.discovered()).isTrue();
        assertThat(hit.body()).contains(RIGEL_P2);
        assertThat(hit.route()).contains(DiscoveryRoute.MENTAL_RADAR);
        assertThat(hit.updatedLastDiscoveryDate()).contains(date);
        assertThat(hitTape.drawCount()).isEqualTo(1L);
    }

    @Test
    @DisplayName(
            "Competing Observatory and Mental Radar routes consume 1 event draw and 1 full-width selector draw in catalogue order while ignoring hidden moons")
    void competingObservatoryAndMentalRadarDrawsOneEventAndFullSelectorWhileIgnoringHiddenMoon() {
        var catalogue = discoveryCatalogue();
        var facilities = FacilityManager.empty();
        facilities.addSeeded(
                OBSERVATORY,
                new FacilityInstallation.Site(AMNESTY_HOME, 1, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 50, 750, 100));
        var date = new GameDate(2927, 9, 5, 0);
        var systems = Map.of(AMNESTY, SystemKnowledge.EXPLORED, RIGEL, SystemKnowledge.EXPLORED);
        var bodies = Map.of(
                AMNESTY_P1, PlanetKnowledge.DISCOVERABLE_OBSERVATORY_OR_FLEET,
                AMNESTY_HOME, PlanetKnowledge.EXPLORED,
                JADE, PlanetKnowledge.DISCOVERED,
                RIGEL_P2, PlanetKnowledge.DISCOVERABLE_MENTAL_RADAR);
        var tech = techWithRadar(ResearchKnowledge.DONE);

        // Route 0 (source order): AMNESTY_P1 via OBSERVATORY (1/50); Route 1: RIGEL_P2 via MENTAL_RADAR (1/10).
        // Combined daily probability = 1 - (49/50)*(9/10) = 59/500. Residual selector boundary[0] = (1/50)/(59/500) =
        // 10/59.
        long combinedThreshold = StochasticSampler.quantiseHourlyThresholdFromDaily(Rational.of(59L, 500L));
        long selectorBoundary = StochasticSampler.quantiseProbability32(Rational.of(10L, 59L));

        var missTape = new DrawTapeRandom(List.of(new DrawTapeEntry.Unsigned32(combinedThreshold)));
        var miss = DiscoveryEvaluator.evaluateGlobalDiscovery(
                date, Optional.empty(), catalogue, facilities, systems, bodies, Set.of(), tech, missTape);
        assertThat(miss.discovered()).isFalse();
        assertThat(missTape.drawCount()).isEqualTo(1L);

        var obsWinTape = new DrawTapeRandom(List.of(
                new DrawTapeEntry.Unsigned32(combinedThreshold - 1L),
                new DrawTapeEntry.Unsigned32(selectorBoundary - 1L)));
        var obsWin = DiscoveryEvaluator.evaluateGlobalDiscovery(
                date, Optional.empty(), catalogue, facilities, systems, bodies, Set.of(), tech, obsWinTape);
        assertThat(obsWin.discovered()).isTrue();
        assertThat(obsWin.body()).contains(AMNESTY_P1);
        assertThat(obsWin.route()).contains(DiscoveryRoute.OBSERVATORY);
        assertThat(obsWinTape.drawCount()).isEqualTo(2L);

        var radarWinTape = new DrawTapeRandom(List.of(
                new DrawTapeEntry.Unsigned32(combinedThreshold - 1L), new DrawTapeEntry.Unsigned32(selectorBoundary)));
        var radarWin = DiscoveryEvaluator.evaluateGlobalDiscovery(
                date, Optional.empty(), catalogue, facilities, systems, bodies, Set.of(), tech, radarWinTape);
        assertThat(radarWin.discovered()).isTrue();
        assertThat(radarWin.body()).contains(RIGEL_P2);
        assertThat(radarWin.route()).contains(DiscoveryRoute.MENTAL_RADAR);
        assertThat(radarWinTape.drawCount()).isEqualTo(2L);

        // Hidden moon (HOME_MOON in catalogue) must never be eligible for Mental Radar or Observatory discovery.
        assertThat(catalogue.bodies().stream().anyMatch(b -> HOME_MOON.equals(b.location())))
                .isTrue();
        var zeroTape = new DrawTapeRandom(List.of());
        var hiddenMoonOnly = DiscoveryEvaluator.evaluateGlobalDiscovery(
                date,
                Optional.empty(),
                catalogue,
                facilities,
                systems,
                Map.of(
                        AMNESTY_P1, PlanetKnowledge.DISCOVERED,
                        AMNESTY_HOME, PlanetKnowledge.EXPLORED,
                        JADE, PlanetKnowledge.DISCOVERED,
                        RIGEL_P2, PlanetKnowledge.DISCOVERED),
                Set.of(),
                tech,
                zeroTape);
        assertThat(hiddenMoonOnly.discovered()).isFalse();
        assertThat(zeroTape.drawCount()).isZero();
    }

    private static TechnologyIdeas techWithRadar(ResearchKnowledge knowledge) {
        return new TechnologyIdeas(List.of(MENTAL_RADAR), Map.of(MENTAL_RADAR, knowledge));
    }

    private static DefinitionCatalogue discoveryCatalogue() {
        var profileId = new SurfaceProfileId("earth-like");
        var obsDef = FacilityTypeDefinition.builder()
                .id(OBSERVATORY)
                .category(FacilityCategory.CIVIC)
                .footprint(new Footprint(3, 3))
                .workerDemand(50)
                .energyDemand(750)
                .cost(42_000)
                .powerPriority(3)
                .constructionDrawBound(10)
                .build();
        var surface = new SurfaceProfileDefinition(
                profileId, 1, SurfaceClassification.CLASSIFIED, true, 1, Map.of(OBSERVATORY, 1));
        var terrain = new TerrainPolicy(1, new boolean[TerrainPolicy.TILE_COUNT]);
        var sAmnesty = new SystemDefinition(
                AMNESTY,
                List.of(
                        AMNESTY_P1,
                        BodyRef.planet(AMNESTY, 2),
                        BodyRef.planet(AMNESTY, 3),
                        BodyRef.planet(AMNESTY, 4),
                        AMNESTY_HOME,
                        BodyRef.planet(AMNESTY, 6),
                        JADE));
        var rigelP1 = BodyRef.planet(RIGEL, 1);
        var sRigel = new SystemDefinition(RIGEL, List.of(rigelP1, RIGEL_P2));
        return DefinitionCatalogue.builder()
                .systems(List.of(sAmnesty, sRigel))
                .bodies(List.of(
                        body(AMNESTY_P1, profileId),
                        body(BodyRef.planet(AMNESTY, 2), profileId),
                        body(BodyRef.planet(AMNESTY, 3), profileId),
                        body(BodyRef.planet(AMNESTY, 4), profileId),
                        body(AMNESTY_HOME, profileId),
                        body(HOME_MOON, profileId),
                        body(BodyRef.planet(AMNESTY, 6), profileId),
                        body(JADE, profileId),
                        body(rigelP1, profileId),
                        body(RIGEL_P2, profileId)))
                .surfaceProfiles(List.of(surface))
                .terrainPolicies(List.of(terrain))
                .inventions(List.of(new InventionDefinition(
                        MENTAL_RADAR, new ResearchRequirement(100, new DisciplineLevels(0, 0, 0, 0)))))
                .recipes(List.of())
                .facilityTypes(List.of(obsDef))
                .factions(List.of())
                .spaceClasses(List.of())
                .groundClasses(List.of())
                .semanticFingerprint(CoreTestCatalogues.SYNTHETIC_FINGERPRINT)
                .build();
    }

    private static BodyDefinition body(BodyRef ref, SurfaceProfileId profile) {
        return BodyDefinition.builder()
                .location(ref)
                .surfaceProfile(profile)
                .mapBinding(MapBinding.ofSurface(1, 0))
                .oreRichness(OreAmounts.ZERO)
                .build();
    }
}
