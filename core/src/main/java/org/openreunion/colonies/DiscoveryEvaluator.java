package org.openreunion.colonies;

import java.util.ArrayList;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.StandardCampaignKeys.Bodies;
import org.openreunion.definitions.StandardCampaignKeys.Facilities;
import org.openreunion.definitions.StandardCampaignKeys.Inventions;
import org.openreunion.definitions.StandardCampaignKeys.Systems;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.definitions.universe.SystemDefinition;
import org.openreunion.entity.OrderedEntityRegistry.Entry;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.facilities.FacilityManager;
import org.openreunion.model.DiscoveryRoute;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.random.Rational;
import org.openreunion.random.SemanticRandom;
import org.openreunion.random.StochasticSampler;
import org.openreunion.technology.TechnologyIdeas;
import org.openreunion.time.GameDate;

/** Campaign-wide planetary discovery evaluator with shared calendar-date guard and unconditional due Jade fallback. */
public final class DiscoveryEvaluator {
    public static final SystemId AMNESTY_SYSTEM = Systems.AMNESTY;
    public static final BodyRef.Planet JADE_BODY = Bodies.JADE;
    public static final int JADE_DEADLINE_YEAR = 2928;
    public static final int JADE_DEADLINE_MONTH = 4;
    public static final int JADE_DEADLINE_DAY = 1;

    private static final Rational FLEET_DAILY_PROBABILITY = Rational.of(1L, 5L);
    private static final Rational MENTAL_RADAR_DAILY_PROBABILITY = Rational.of(1L, 10L);

    private DiscoveryEvaluator() {}

    /** Outcome of evaluating global discovery once for the current campaign hour. */
    public record DiscoveryResult(
            boolean discovered,
            Optional<BodyRef.Planet> body,
            Optional<DiscoveryRoute> route,
            Optional<GameDate> updatedLastDiscoveryDate) {

        static DiscoveryResult none(Optional<GameDate> preservedLastDate) {
            return new DiscoveryResult(false, Optional.empty(), Optional.empty(), preservedLastDate);
        }
    }

    private record CandidateRoute(BodyRef.Planet planet, DiscoveryRoute route, Rational dailyProbability) {}

    /** Counts finished powered Observatories across all bodies inside {@code system}, regardless of owner. */
    public static int countPoweredSystemObservatories(SystemId system, FacilityManager facilities) {
        Objects.requireNonNull(system, "system");
        Objects.requireNonNull(facilities, "facilities");
        int count = 0;
        for (Entry<FacilityInstallation> entry : facilities.entries()) {
            FacilityInstallation f = entry.value();
            if (Facilities.OBSERVATORY.equals(f.type())
                    && f.site().body().system().equals(system)
                    && f.work().remaining() == 0
                    && f.operation().powered()) {
                count++;
            }
        }
        return count;
    }

    /** Returns exact daily-equivalent Observatory discovery probability for {@code observatoryCount}. */
    public static Rational observatoryDailyProbability(int observatoryCount) {
        if (observatoryCount <= 0) {
            return Rational.ZERO;
        }
        int capped = Math.min(5, observatoryCount);
        return Rational.of(20L + (45L * (capped - 1L)), 1_000L);
    }

    /**
     * Evaluates global planetary discovery once after reconnaissance and before fleet travel, honouring the shared date
     * guard and due Jade fallback without extraneous draws.
     */
    public static DiscoveryResult evaluateGlobalDiscovery(
            GameDate currentDate,
            Optional<GameDate> lastDiscoveryDate,
            DefinitionCatalogue catalogue,
            FacilityManager facilities,
            Map<SystemId, SystemKnowledge> systemKnowledge,
            Map<BodyRef.Planet, PlanetKnowledge> planetKnowledge,
            Set<SystemId> movingFleetSystemsGt2,
            TechnologyIdeas technology,
            SemanticRandom random) {
        Objects.requireNonNull(currentDate, "currentDate");
        Objects.requireNonNull(lastDiscoveryDate, "lastDiscoveryDate");
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(facilities, "facilities");
        Objects.requireNonNull(systemKnowledge, "systemKnowledge");
        Objects.requireNonNull(planetKnowledge, "planetKnowledge");
        Objects.requireNonNull(movingFleetSystemsGt2, "movingFleetSystemsGt2");
        Objects.requireNonNull(technology, "technology");
        Objects.requireNonNull(random, "random");

        if (lastDiscoveryDate.isPresent() && sameCalendarDate(lastDiscoveryDate.get(), currentDate)) {
            return DiscoveryResult.none(lastDiscoveryDate);
        }

        if (isJadeDueAndEligible(currentDate, systemKnowledge, planetKnowledge)) {
            return new DiscoveryResult(
                    true, Optional.of(JADE_BODY), Optional.of(DiscoveryRoute.JADE_DEADLINE), Optional.of(currentDate));
        }

        boolean mentalRadarDone =
                catalogue.inventions().stream().anyMatch(inv -> inv.id().equals(Inventions.MENTAL_RADAR))
                        && technology.knowledge(Inventions.MENTAL_RADAR) == ResearchKnowledge.DONE;

        var candidates = new ArrayList<CandidateRoute>();
        for (SystemDefinition system : catalogue.systems()) {
            if (!systemKnowledge
                    .getOrDefault(system.id(), SystemKnowledge.HIDDEN)
                    .isOpen()) {
                continue;
            }
            int obsCount = countPoweredSystemObservatories(system.id(), facilities);
            Rational obsProb = observatoryDailyProbability(obsCount);
            boolean hasFleetGt2 = movingFleetSystemsGt2.contains(system.id());

            for (BodyRef.Planet planet : system.planets()) {
                PlanetKnowledge status = planetKnowledge.getOrDefault(planet, PlanetKnowledge.HIDDEN);
                if (status.isDiscoverableByObservatory() && !obsProb.isZero()) {
                    candidates.add(new CandidateRoute(planet, DiscoveryRoute.OBSERVATORY, obsProb));
                }
                if (status.isDiscoverableByFleet() && hasFleetGt2) {
                    candidates.add(new CandidateRoute(planet, DiscoveryRoute.FLEET, FLEET_DAILY_PROBABILITY));
                }
                if (status.isDiscoverableByMentalRadar() && mentalRadarDone) {
                    candidates.add(
                            new CandidateRoute(planet, DiscoveryRoute.MENTAL_RADAR, MENTAL_RADAR_DAILY_PROBABILITY));
                }
            }
        }

        if (candidates.isEmpty()) {
            return DiscoveryResult.none(lastDiscoveryDate);
        }

        var probabilities = new ArrayList<Rational>(candidates.size());
        Rational surviving = Rational.ONE;
        for (CandidateRoute candidate : candidates) {
            probabilities.add(candidate.dailyProbability());
            surviving = surviving.multiply(Rational.ONE.subtract(candidate.dailyProbability()));
        }
        Rational dailyEvent = Rational.ONE.subtract(surviving);
        if (!StochasticSampler.sampleHourlyFromDailyProbability(dailyEvent, random)) {
            return DiscoveryResult.none(lastDiscoveryDate);
        }
        int chosen = StochasticSampler.selectOrderedRoute(probabilities, random);
        CandidateRoute win = candidates.get(chosen);
        return new DiscoveryResult(true, Optional.of(win.planet()), Optional.of(win.route()), Optional.of(currentDate));
    }

    /** Returns {@code true} when {@code a} and {@code b} share the same calendar year, month, and day. */
    public static boolean sameCalendarDate(GameDate a, GameDate b) {
        return a.year() == b.year() && a.month() == b.month() && a.day() == b.day();
    }

    private static boolean isJadeDueAndEligible(
            GameDate date,
            Map<SystemId, SystemKnowledge> systemKnowledge,
            Map<BodyRef.Planet, PlanetKnowledge> planetKnowledge) {
        boolean onOrAfterDeadline = date.year() > JADE_DEADLINE_YEAR
                || (date.year() == JADE_DEADLINE_YEAR
                        && (date.month() > JADE_DEADLINE_MONTH
                                || (date.month() == JADE_DEADLINE_MONTH && date.day() >= JADE_DEADLINE_DAY)));
        if (!onOrAfterDeadline) {
            return false;
        }
        if (!systemKnowledge
                .getOrDefault(AMNESTY_SYSTEM, SystemKnowledge.HIDDEN)
                .isOpen()) {
            return false;
        }
        PlanetKnowledge jadeStatus = planetKnowledge.getOrDefault(JADE_BODY, PlanetKnowledge.HIDDEN);
        return jadeStatus.isDiscoverableByObservatory();
    }
}
