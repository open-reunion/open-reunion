package org.openreunion.colonies;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.StandardCampaignKeys.Bodies;
import org.openreunion.definitions.StandardCampaignKeys.Facilities;
import org.openreunion.definitions.StandardCampaignKeys.Inventions;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.OrderedEntityRegistry.Entry;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.facilities.FacilityManager;
import org.openreunion.model.CivilCondition;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.random.Rational;
import org.openreunion.random.SemanticRandom;
import org.openreunion.random.StochasticSampler;
import org.openreunion.technology.TechnologyIdeas;

/**
 * Authoritative hourly civil simulation evaluator and status inspector for founded player colonies.
 *
 * <p>Implements housing/growth, morale/tax, shortage episodes, development, revolt, hazard events, and ordered
 * intra-body civil processing per colony, supporting single-shot evaluation and resumable yield/resume across notices.
 */
public final class ColonyCivilSimulator {
    public static final BodyRef HOME_BODY = Bodies.NEW_EARTH;
    public static final int MIN_SURVIVING_POPULATION = 1_000;
    public static final int STADIUM_THRESHOLD = 50_000;
    public static final int UNIVERSITY_THRESHOLD = 70_000;
    public static final double LOW_MORALE_THRESHOLD = 10.0;
    public static final int FIRST_REVOLT_HOUR = 120;
    public static final int REVOLT_INTERVAL_HOURS = 24;

    private static final Rational RADIATION_HOURLY_PROBABILITY = Rational.of(1L, 120L);
    private static final Rational METEOR_HOURLY_PROBABILITY = Rational.of(1L, 240L);
    private static final Rational REVOLT_DESTROY_PROBABILITY = Rational.of(1L, 3L);

    private static final BigDecimal TWO_HUNDRED = BigDecimal.valueOf(200L);
    private static final BigDecimal FORTY = BigDecimal.valueOf(40L);
    private static final BigDecimal TAX_DENOMINATOR = BigDecimal.valueOf(200_000L);

    private ColonyCivilSimulator() {}

    /**
     * Evaluates one complete eligible hour for a single founded player colony, collecting all emitted notices without
     * altering caller semantics.
     */
    public static CivilStepOutcome evaluateBody(
            BodyRef body,
            DefinitionCatalogue catalogue,
            FacilityManager facilities,
            ColonyState colony,
            TechnologyIdeas technology,
            int bodyDroids,
            boolean onSurfaceScreen,
            boolean ownedByPlayer,
            SemanticRandom random) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(facilities, "facilities");
        Objects.requireNonNull(colony, "colony");
        Objects.requireNonNull(technology, "technology");
        Objects.requireNonNull(random, "random");

        if (!ownedByPlayer || !colony.founded()) {
            return CivilStepOutcome.empty(bodyDroids, colony.population());
        }

        CivilBodySession session =
                startBodyEvaluation(body, catalogue, facilities, colony, technology, bodyDroids, onSurfaceScreen);
        var notices = new ArrayList<CivilNoticeEvent>();
        while (true) {
            Optional<CivilNoticeEvent> notice = session.advanceUntilNoticeOrDone(random);
            if (notice.isEmpty()) {
                return session.outcome(notices);
            }
            notices.add(notice.get());
        }
    }

    /** Creates a resumable single-body civil evaluation session positioned at entry facility sampling. */
    public static CivilBodySession startBodyEvaluation(
            BodyRef body,
            DefinitionCatalogue catalogue,
            FacilityManager facilities,
            ColonyState colony,
            TechnologyIdeas technology,
            int bodyDroids,
            boolean onSurfaceScreen) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(facilities, "facilities");
        Objects.requireNonNull(colony, "colony");
        Objects.requireNonNull(technology, "technology");
        catalogue.bodyByRef(body);

        return new CivilBodySession(body, facilities, colony, technology, bodyDroids, onSurfaceScreen);
    }

    /**
     * Evaluates terminal collapse ({@code < 1,000}) strictly before revolt exposure and trials using current settled
     * colony population and {@code [0, 69]} morale.
     */
    public static CivilStepOutcome evaluateCollapseAndRevolt(
            BodyRef body, boolean ownedByPlayer, ColonyState colony, SemanticRandom random) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(colony, "colony");
        Objects.requireNonNull(random, "random");
        if (!ownedByPlayer || !colony.founded()) {
            return CivilStepOutcome.empty(0, colony.population());
        }
        var notices = new ArrayList<CivilNoticeEvent>();
        if (colony.population() < MIN_SURVIVING_POPULATION) {
            boolean isHome = HOME_BODY.equals(body);
            colony.destroyColonyLifetime();
            notices.add(new CivilNoticeEvent.ColonyCollapsed(body, isHome));
            return new CivilStepOutcome(0L, true, isHome, 0, 0, notices);
        }
        double morale = colony.morale();
        if (morale < LOW_MORALE_THRESHOLD) {
            int lowHours = colony.incrementLowMoraleHours();
            boolean trialDue =
                    lowHours >= FIRST_REVOLT_HOUR && ((lowHours - FIRST_REVOLT_HOUR) % REVOLT_INTERVAL_HOURS == 0);
            if (trialDue && StochasticSampler.sampleEvent(REVOLT_DESTROY_PROBABILITY, random)) {
                boolean isHome = HOME_BODY.equals(body);
                colony.destroyColonyLifetime();
                notices.add(new CivilNoticeEvent.ColonyRevolted(body, isHome));
                return new CivilStepOutcome(0L, true, isHome, 0, 0, notices);
            }
            int tier = trialDue ? 2 : 1;
            if (colony.recordEpisodeTriggered(CivilCondition.LOW_MORALE, tier)) {
                notices.add(new CivilNoticeEvent.ConditionTriggered(body, CivilCondition.LOW_MORALE, tier));
            }
        } else {
            colony.resetLowMoraleHours();
            colony.recordEpisodeClearEvaluation(CivilCondition.LOW_MORALE);
        }
        return new CivilStepOutcome(0L, false, false, 0, colony.population(), notices);
    }

    /** Computes a read-only civil status report without mutating state or consuming random draws. */
    public static ColonyStatusReport inspectStatus(
            BodyRef body, DefinitionCatalogue catalogue, FacilityManager facilities, ColonyState colony) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(facilities, "facilities");
        Objects.requireNonNull(colony, "colony");
        catalogue.bodyByRef(body);

        if (!colony.founded()) {
            return new ColonyStatusReport(
                    body, false, 0, 0, 0, 0, 0, 0.0, 0, 0, 0, 0, false, false, false, false, false, false, false, 0,
                    List.of());
        }
        ServiceSnapshot services = ServiceSnapshot.capture(body, facilities);
        int population = colony.population();
        boolean diseaseActive = colony.isDiseaseActive();
        int sick = diseaseActive ? 2 : 1;
        boolean medicineShort = diseaseActive && !services.hasMedicinePlant;
        boolean hospitalShort = (sick * population) > services.hospital;
        boolean stadiumShort = population > STADIUM_THRESHOLD && services.stadiumCount == 0;
        boolean universityShort = population > UNIVERSITY_THRESHOLD && services.universityCount == 0;
        boolean foodShort = population > services.food;
        boolean housingShort = population > services.living;

        int target = (ColonyState.MAX_TAX_RATE - colony.taxRate()) * 10;
        if (medicineShort) {
            target = Math.min(target - 10, 25);
        }
        if (hospitalShort) {
            target = Math.min(target - 10, 25);
        }
        target = applyPopulationThresholdAdjustments(target, population, services);
        if (body.planetOrdinal() < 3 && !services.hasRadiationShield) {
            target -= 40;
        }
        target = evaluateTargetAfterScarcity(target, population, services.food, services.living);

        return new ColonyStatusReport(
                body,
                true,
                population,
                colony.growthRemainder(),
                colony.hospitalRemainder(),
                colony.development(),
                colony.taxRate(),
                colony.morale(),
                target,
                services.living,
                services.food,
                services.hospital,
                diseaseActive,
                foodShort,
                housingShort,
                hospitalShort,
                medicineShort,
                stadiumShort,
                universityShort,
                colony.lowMoraleHours(),
                List.copyOf(colony.episodes().values()));
    }

    /**
     * Computes the housing capacity component {@code trunc_zero((A + 200) * L)}, keeping low signed 32 bits before
     * dividing by 230 towards zero.
     */
    public static int computeHousingCapacityLimit(double morale, int livingCapacity) {
        if (!Double.isFinite(morale)) {
            throw new IllegalArgumentException("morale must be finite: " + morale);
        }
        BigDecimal sum = new BigDecimal(morale).add(TWO_HUNDRED);
        BigDecimal product = sum.multiply(BigDecimal.valueOf(livingCapacity));
        int wrapped32 = product.toBigInteger().intValue();
        return wrapped32 / 230;
    }

    /** Computes body-local target population cap {@code M} from sampled service counts and interim morale. */
    public static int computePopulationTarget(
            double morale,
            int population,
            int livingCapacity,
            int foodCapacity,
            int hospitalCapacity,
            int sickMultiplier,
            int universityCount) {
        int maxPop = computeHousingCapacityLimit(morale, livingCapacity);
        if (population > foodCapacity) {
            maxPop = Math.min(maxPop, foodCapacity + 5_000);
        }
        maxPop = Math.min(maxPop, (hospitalCapacity / sickMultiplier) + 5_000);
        maxPop = Math.min(maxPop, 200_000);
        if (morale < 30.0) {
            maxPop = maxPop / 2;
        }
        if (morale < 20.0) {
            maxPop = Math.min(maxPop, population / 2);
        }
        if (morale < 10.0) {
            maxPop = 500;
        }
        if (universityCount == 0) {
            maxPop = Math.min(maxPop, 80_000);
        }
        return maxPop;
    }

    /** Computes integer daily-equivalent population delta {@code G} using signed 32-bit wrapping products. */
    public static int computeDailyPopulationGrowth(int population, int maxPop) {
        if (maxPop > population) {
            int inner = (population * 1_000) / maxPop;
            return ((maxPop - population) * inner) / maxPop;
        }
        if (population == 0) {
            return 0;
        }
        return ((maxPop - population) * 1_000) / population;
    }

    /** Samples rounded daily-equivalent tax in twenty-fourths per hour using exact binary64 half-away rounding. */
    public static long sampleDailyEquivalentTax(int population, int taxRate, int development, double morale) {
        if (!Double.isFinite(morale)) {
            throw new IllegalArgumentException("morale must be finite: " + morale);
        }
        BigDecimal numerator = BigDecimal.valueOf(population)
                .multiply(BigDecimal.valueOf(taxRate))
                .multiply(BigDecimal.valueOf(development))
                .multiply(new BigDecimal(morale).add(FORTY));
        return roundSignedTaxNumerator(numerator);
    }

    /** Rounds an already formed signed tax numerator {@code P * T * D * (A + 40)} by 200,000 half away from zero. */
    public static long roundSignedTaxNumerator(BigDecimal signedNumerator) {
        Objects.requireNonNull(signedNumerator, "signedNumerator");
        return signedNumerator.divide(TAX_DENOMINATOR, 0, RoundingMode.HALF_UP).longValueExact();
    }

    /** Computes gap-limited hourly morale response {@code h(A, Q)} excluding separate shortage penalties. */
    public static double computeTargetResponse(double morale, int targetMorale) {
        if (!Double.isFinite(morale)) {
            throw new IllegalArgumentException("morale must be finite: " + morale);
        }
        double target = targetMorale;
        if (morale < target) {
            double gap = target - morale;
            double delta = (0.75 + (0.1 * gap)) / 24.0;
            return Math.min(delta, gap);
        }
        if (morale > target) {
            double gap = morale - target;
            double delta = -((2.75 + (0.1 * gap)) / 24.0);
            return Math.max(delta, target - morale);
        }
        return 0.0;
    }

    /** Clamps settled morale to {@code [0.0, 69.0]} and validates finiteness. */
    public static double clampMorale(double morale) {
        if (!Double.isFinite(morale)) {
            throw new IllegalArgumentException("morale must be finite: " + morale);
        }
        return Math.max(0.0, Math.min(ColonyState.MAX_MORALE, morale));
    }

    /** Converts a radiation casualty word draw via {@code (word + 500) & 0xFFFF}. */
    public static int wrapRadiationLoss(int wordResult) {
        return (wordResult + 500) & 0xFFFF;
    }

    private static int applyPopulationThresholdAdjustments(int target, int population, ServiceSnapshot services) {
        int next = target;
        if (population > 30_000) {
            next -= 10;
        }
        if (population > 60_000) {
            next -= 10;
        }
        if (population > 100_000) {
            next -= 20;
        }
        if (population > 150_000) {
            next -= 20;
        }
        if (services.leisureCount > 0) {
            next += 10;
        }
        if (services.stadiumCount > 0) {
            next += 10;
        }
        if (services.churchCount > 0) {
            next += 10;
        }
        if (services.parkCount > 0) {
            next += 10;
        }
        if (population > STADIUM_THRESHOLD && services.stadiumCount == 0) {
            next -= 20;
        }
        if (population > UNIVERSITY_THRESHOLD && services.universityCount == 0) {
            next -= 20;
        }
        return next;
    }

    private static int evaluateTargetAfterScarcity(int startTarget, int populationForScarcity, int food, int living) {
        int t = startTarget;
        if (populationForScarcity > food) {
            t = Math.min(t - 15, 25);
        }
        if (populationForScarcity > living) {
            t = Math.min(t - 10, 25);
        }
        return Math.max(0, t);
    }

    private static void stepDevelopment(ColonyState colony, SemanticRandom random) {
        int dev = colony.development();
        if (dev >= ColonyState.MAX_DEVELOPMENT || colony.developmentGainedInWindow()) {
            colony.recordDevelopmentCheck(false);
            return;
        }
        if (dev <= 10) {
            boolean succeeded = (colony.developmentHourInWindow() + 1) == ColonyState.CARRY_DENOMINATOR;
            colony.recordDevelopmentCheck(succeeded);
            return;
        }
        int k = colony.developmentHourInWindow() + 1;
        Rational p = Rational.of(100L, (long) dev * (long) dev);
        Rational denominator =
                Rational.of(24L, 1L).subtract(Rational.of(k - 1L, 1L).multiply(p));
        Rational hourlyChance = p.divide(denominator);
        boolean gained = StochasticSampler.sampleEvent(hourlyChance, random);
        colony.recordDevelopmentCheck(gained);
    }

    private record ServiceSnapshot(
            int living,
            int food,
            int hospital,
            boolean hasMedicinePlant,
            int leisureCount,
            int stadiumCount,
            int churchCount,
            int parkCount,
            int universityCount,
            boolean hasRadiationShield) {

        static ServiceSnapshot capture(BodyRef body, FacilityManager facilities) {
            int housingCount = facilities.countFinished(body, Facilities.HOUSING, true);
            int foodResourceCount = facilities.countFinished(body, Facilities.FOOD_RESOURCES, true);
            int farmCount = facilities.countFinished(body, Facilities.FARM, true);
            int hospitalCount = facilities.countFinished(body, Facilities.HOSPITAL, true);

            int living = (housingCount * 7_000) + 10_000;
            int food = (foodResourceCount * 20_000) + (farmCount * 8_000) + 20_000;
            int hospital = (hospitalCount * 20_000) + 20_000;

            boolean hasMed = facilities.countFinished(body, Facilities.MEDICINE_PLANT, true) > 0;
            int leisure = (short) facilities.countFinished(body, Facilities.LEISURE_CENTRE, true);
            int stadium = (short) facilities.countFinished(body, Facilities.STADIUM, true);
            int church = (short) facilities.countFinished(body, Facilities.CHURCH, true);
            int park = (short) facilities.countFinished(body, Facilities.PARK, true);
            int university = (short) facilities.countFinished(body, Facilities.UNIVERSITY, true);
            boolean shield = facilities.countFinished(body, Facilities.RADIATION_SHIELD, true) > 0;

            return new ServiceSnapshot(
                    living, food, hospital, hasMed, leisure, stadium, church, park, university, shield);
        }
    }

    /**
     * Stateful single-body civil evaluation session that yields cleanly on each notice and resumes the exact remaining
     * intra-body steps after player acknowledgement.
     */
    public static final class CivilBodySession {
        private enum Phase {
            MEDICINE,
            HOSPITAL,
            THRESHOLDS_AND_STADIUM,
            UNIVERSITY,
            RADIATION,
            METEOR,
            FOOD,
            HOUSING,
            ECON_MORALE_COLLAPSE_REVOLT,
            DONE
        }

        private final BodyRef body;
        private final FacilityManager facilities;
        private final ColonyState colony;
        private final TechnologyIdeas technology;
        private final boolean onSurfaceScreen;
        private final ServiceSnapshot services;

        private Phase phase = Phase.MEDICINE;
        private int target;
        private int targetBeforeMeteor;
        private int preImpactPopulation;
        private int sickMultiplier = 1;
        private boolean diseaseActiveOnEntry;
        private boolean destructiveMeteor;
        private boolean harmlessMeteor;
        private boolean foodShortage;
        private boolean housingShortage;
        private int updatedDroids;
        private long taxTwentyFourths;
        private boolean colonyLost;
        private boolean homeLost;

        private CivilBodySession(
                BodyRef body,
                FacilityManager facilities,
                ColonyState colony,
                TechnologyIdeas technology,
                int bodyDroids,
                boolean onSurfaceScreen) {
            this.body = body;
            this.facilities = facilities;
            this.colony = colony;
            this.technology = technology;
            this.updatedDroids = bodyDroids;
            this.onSurfaceScreen = onSurfaceScreen;
            this.services = ServiceSnapshot.capture(body, facilities);
            this.target = (ColonyState.MAX_TAX_RATE - colony.taxRate()) * 10;
            this.diseaseActiveOnEntry = colony.isDiseaseActive();
            this.sickMultiplier = this.diseaseActiveOnEntry ? 2 : 1;
        }

        /** Advances until the next blocking civil notice is emitted or the body's civil evaluation completes. */
        public Optional<CivilNoticeEvent> advanceUntilNoticeOrDone(SemanticRandom random) {
            Objects.requireNonNull(random, "random");
            while (phase != Phase.DONE) {
                switch (phase) {
                    case MEDICINE -> {
                        phase = Phase.HOSPITAL;
                        if (diseaseActiveOnEntry && !services.hasMedicinePlant) {
                            target = Math.min(target - 10, 25);
                            if (colony.recordEpisodeTriggered(CivilCondition.MEDICINE, 1)) {
                                return Optional.of(
                                        new CivilNoticeEvent.ConditionTriggered(body, CivilCondition.MEDICINE, 1));
                            }
                        } else {
                            colony.recordEpisodeClearEvaluation(CivilCondition.MEDICINE);
                        }
                    }
                    case HOSPITAL -> {
                        phase = Phase.THRESHOLDS_AND_STADIUM;
                        int pop = colony.population();
                        boolean hospitalPressure = (sickMultiplier * pop) > services.hospital;
                        colony.advanceDiseaseIncubationHour();
                        if (hospitalPressure) {
                            target = Math.min(target - 10, 25);
                            colony.applyHospitalPressureMortality();
                            if (colony.recordEpisodeTriggered(CivilCondition.HOSPITAL, 1)) {
                                return Optional.of(
                                        new CivilNoticeEvent.ConditionTriggered(body, CivilCondition.HOSPITAL, 1));
                            }
                        } else {
                            colony.recordEpisodeClearEvaluation(CivilCondition.HOSPITAL);
                        }
                    }
                    case THRESHOLDS_AND_STADIUM -> {
                        phase = Phase.UNIVERSITY;
                        int pop = colony.population();
                        if (pop > 30_000) {
                            target -= 10;
                        }
                        if (pop > 60_000) {
                            target -= 10;
                        }
                        if (pop > 100_000) {
                            target -= 20;
                        }
                        if (pop > 150_000) {
                            target -= 20;
                        }
                        if (services.leisureCount > 0) {
                            target += 10;
                        }
                        if (services.stadiumCount > 0) {
                            target += 10;
                        }
                        if (services.churchCount > 0) {
                            target += 10;
                        }
                        if (services.parkCount > 0) {
                            target += 10;
                        }
                        if (pop > STADIUM_THRESHOLD && services.stadiumCount == 0) {
                            target -= 20;
                            if (colony.recordEpisodeTriggered(CivilCondition.STADIUM, 1)) {
                                return Optional.of(
                                        new CivilNoticeEvent.ConditionTriggered(body, CivilCondition.STADIUM, 1));
                            }
                        } else {
                            colony.recordEpisodeClearEvaluation(CivilCondition.STADIUM);
                        }
                    }
                    case UNIVERSITY -> {
                        phase = Phase.RADIATION;
                        int pop = colony.population();
                        if (pop > UNIVERSITY_THRESHOLD && services.universityCount == 0) {
                            target -= 20;
                            if (colony.recordEpisodeTriggered(CivilCondition.UNIVERSITY, 1)) {
                                return Optional.of(
                                        new CivilNoticeEvent.ConditionTriggered(body, CivilCondition.UNIVERSITY, 1));
                            }
                        } else {
                            colony.recordEpisodeClearEvaluation(CivilCondition.UNIVERSITY);
                        }
                    }
                    case RADIATION -> {
                        phase = Phase.METEOR;
                        if (body.planetOrdinal() < 3 && !services.hasRadiationShield) {
                            target -= 40;
                            if (StochasticSampler.sampleEvent(RADIATION_HOURLY_PROBABILITY, random)) {
                                int bound = (colony.population() / 4) & 0xFFFF;
                                int word = random.nextWord(bound);
                                int loss = wrapRadiationLoss(word);
                                colony.setPopulation(colony.population() - loss);
                                technology.schedule(Inventions.RADIATION_SHIELD, 50, 25, random);
                                return Optional.of(new CivilNoticeEvent.RadiationHit(body, loss));
                            }
                        }
                    }
                    case METEOR -> {
                        phase = Phase.FOOD;
                        targetBeforeMeteor = target;
                        preImpactPopulation = colony.population();
                        boolean eligibleMeteor = colony.isMeteorCapable()
                                && technology.knowledge(Inventions.METEOR_DISINTEGRATOR) != ResearchKnowledge.DONE
                                && !onSurfaceScreen;
                        if (eligibleMeteor && StochasticSampler.sampleEvent(METEOR_HOURLY_PROBABILITY, random)) {
                            Entry<FacilityInstallation> hitEntry = null;
                            for (Entry<FacilityInstallation> entry : facilities.entries()) {
                                FacilityInstallation f = entry.value();
                                if (f.site().body().equals(body)
                                        && f.work().remaining() == 0
                                        && !Facilities.COMMAND_CENTRE.equals(f.type())
                                        && random.nextWord(10) == 0) {
                                    hitEntry = entry;
                                }
                            }
                            target -= 30;
                            if (hitEntry == null) {
                                harmlessMeteor = true;
                                return Optional.of(new CivilNoticeEvent.MeteorHarmless(body));
                            }
                            destructiveMeteor = true;
                            FacilityTypeId deletedType = hitEntry.value().type();
                            facilities.removeWithoutFee(hitEntry.id());
                            int remainingPlaces = facilities.countFinished(body, Facilities.MINE, false)
                                    + facilities.countFinished(body, Facilities.MINER_STATION, false);
                            boolean droidLost = false;
                            if (updatedDroids > remainingPlaces) {
                                updatedDroids--;
                                droidLost = true;
                            }
                            int bound = (colony.population() / 20) & 0xFFFF;
                            int casualties = random.nextWord(bound);
                            colony.setPopulation(colony.population() - casualties);
                            technology.schedule(Inventions.METEOR_DISINTEGRATOR, 250, 100, random);
                            colony.setMorale(colony.morale() - 10.0);
                            return Optional.of(
                                    new CivilNoticeEvent.MeteorDestructive(body, deletedType, casualties, droidLost));
                        }
                    }
                    case FOOD -> {
                        phase = Phase.HOUSING;
                        if (colony.population() > services.food) {
                            foodShortage = true;
                            target = Math.min(target - 15, 25);
                            if (colony.recordEpisodeTriggered(CivilCondition.FOOD, 1)) {
                                return Optional.of(
                                        new CivilNoticeEvent.ConditionTriggered(body, CivilCondition.FOOD, 1));
                            }
                        } else {
                            colony.recordEpisodeClearEvaluation(CivilCondition.FOOD);
                        }
                    }
                    case HOUSING -> {
                        phase = Phase.ECON_MORALE_COLLAPSE_REVOLT;
                        if (colony.population() > services.living) {
                            housingShortage = true;
                            target = Math.min(target - 10, 25);
                            if (colony.recordEpisodeTriggered(CivilCondition.HOUSING, 1)) {
                                return Optional.of(
                                        new CivilNoticeEvent.ConditionTriggered(body, CivilCondition.HOUSING, 1));
                            }
                        } else {
                            colony.recordEpisodeClearEvaluation(CivilCondition.HOUSING);
                        }
                    }
                    case ECON_MORALE_COLLAPSE_REVOLT -> {
                        phase = Phase.DONE;
                        int targetEvent = Math.max(0, target);
                        int targetAmbient = destructiveMeteor
                                ? evaluateTargetAfterScarcity(
                                        targetBeforeMeteor, preImpactPopulation, services.food, services.living)
                                : targetEvent;
                        int targetOrdinary = (destructiveMeteor && !harmlessMeteor)
                                ? evaluateTargetAfterScarcity(
                                        targetBeforeMeteor, colony.population(), services.food, services.living)
                                : targetEvent;

                        double sampledMorale = colony.morale();
                        int preGrowthPop = colony.population();
                        int maxPop = computePopulationTarget(
                                sampledMorale,
                                preGrowthPop,
                                services.living,
                                services.food,
                                services.hospital,
                                sickMultiplier,
                                services.universityCount);

                        taxTwentyFourths = sampleDailyEquivalentTax(
                                preGrowthPop, colony.taxRate(), colony.development(), sampledMorale);

                        stepDevelopment(colony, random);

                        int dailyGrowth = computeDailyPopulationGrowth(preGrowthPop, maxPop);
                        colony.applyGrowthFromDailyEquivalent(dailyGrowth);

                        double moraleBeforeOrdinary = sampledMorale;
                        if (destructiveMeteor) {
                            double impulse = 24.0
                                    * (computeTargetResponse(sampledMorale, targetEvent)
                                            - computeTargetResponse(sampledMorale, targetAmbient));
                            moraleBeforeOrdinary = sampledMorale + impulse;
                        }
                        double response = computeTargetResponse(moraleBeforeOrdinary, targetOrdinary);
                        double scarcity =
                                (foodShortage ? (-2.0 / 24.0) : 0.0) + (housingShortage ? (-2.0 / 24.0) : 0.0);
                        colony.setMorale(clampMorale(moraleBeforeOrdinary + response + scarcity));

                        CivilStepOutcome lossOrRevolt = evaluateCollapseAndRevolt(body, true, colony, random);
                        if (lossOrRevolt.colonyLost()) {
                            colonyLost = true;
                            homeLost = lossOrRevolt.homeLost();
                            updatedDroids = 0;
                            facilities.purgeBody(body);
                            return Optional.of(lossOrRevolt.notices().getFirst());
                        }
                        if (!lossOrRevolt.notices().isEmpty()) {
                            return Optional.of(lossOrRevolt.notices().getFirst());
                        }
                    }
                    case DONE -> {}
                }
            }
            return Optional.empty();
        }

        /** Returns the tax share accrued by this body visit (retained even if the colony collapsed afterwards). */
        public long taxTwentyFourths() {
            return taxTwentyFourths;
        }

        /** Returns updated active droids count after meteor impacts or colony destruction. */
        public int updatedDroids() {
            return updatedDroids;
        }

        /** Returns whether this body lost its colony during collapse or revolt. */
        public boolean colonyLost() {
            return colonyLost;
        }

        private CivilStepOutcome outcome(List<CivilNoticeEvent> notices) {
            return new CivilStepOutcome(
                    taxTwentyFourths, colonyLost, homeLost, updatedDroids, colony.population(), notices);
        }
    }
}
