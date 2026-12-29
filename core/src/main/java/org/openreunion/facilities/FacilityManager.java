package org.openreunion.facilities;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.StandardCampaignKeys.Facilities;
import org.openreunion.definitions.StandardCampaignKeys.Items;
import org.openreunion.definitions.facilities.FacilityCategory;
import org.openreunion.definitions.facilities.FacilityEffect;
import org.openreunion.definitions.facilities.FacilityTypeDefinition;
import org.openreunion.definitions.universe.BodyDefinition;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.definitions.universe.SurfaceProfileDefinition;
import org.openreunion.definitions.universe.TerrainPolicy;
import org.openreunion.entity.EntityId;
import org.openreunion.entity.EntityKind;
import org.openreunion.entity.OrderedEntityRegistry;
import org.openreunion.entity.OrderedEntityRegistry.Entry;
import org.openreunion.forces.BodyCapacityResolver;
import org.openreunion.forces.Forces;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.personnel.PersonnelCatalogue;
import org.openreunion.personnel.PersonnelState;
import org.openreunion.random.SemanticRandom;
import org.openreunion.stores.Stores;
import org.openreunion.treasury.Treasury;

/**
 * Authoritative registry and simulation owner for planetary facilities, surface placement, ordered construction, power
 * and workforce balancing, and demolition.
 */
public final class FacilityManager {
    public static final int STANDARD_LIMIT = 1_000;

    /**
     * Sentinel limit lifting the standard campaign facility cap in {@code FacilityManager} when extended buildings are
     * enabled. Persistence layers enforce their own bounded save-format resource budgets independently.
     */
    public static final int UNBOUNDED_LIMIT = Integer.MAX_VALUE;

    private static final int CONSTRUCTION_BASE_REMAINING = 100;
    private static final int CONSTRUCTION_RANDOM_REMAINING = 60;
    private static final int OUTPUT_FACTOR_MULTIPLIER = 40;
    private static final int OUTPUT_RANDOM_BOUND = 80;
    private static final int HOUSING_BASE_POP = 800;
    private static final int HOUSING_RANDOM_POP = 500;
    private static final int SOLAR_SATELLITE_POWER = 10_000;
    private static final int STARTER_FIRST_TIMER_BASE = 50;
    private static final int STARTER_FIRST_TIMER_RANDOM_BOUND = 10;
    private static final int STARTER_NEXT_TIMER_STEP_BASE = 5;
    private static final int STARTER_NEXT_TIMER_STEP_RANDOM_BOUND = 5;
    private static final long DEMOLITION_CREDIT_COST = 2_000L;

    private final OrderedEntityRegistry<FacilityInstallation> registry;
    private final Map<BodyRef, Integer> retainedConstructionPower;
    private final List<ColonySetupTask> starterTasks;
    private long indexedVersion = -1L;
    private Map<BodyRef, List<Entry<FacilityInstallation>>> entriesByBody = Map.of();
    private Map<BodyRef, Map<FacilityTypeId, int[]>> finishedCountsByBody = Map.of();

    private FacilityManager(
            OrderedEntityRegistry<FacilityInstallation> registry,
            Map<BodyRef, Integer> retainedConstructionPower,
            List<ColonySetupTask> starterTasks) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.retainedConstructionPower = new LinkedHashMap<>(retainedConstructionPower);
        Objects.requireNonNull(starterTasks, "starterTasks");
        if (starterTasks.size() > ColonyStarterCatalogue.MAX_PENDING_SETUPS) {
            throw new IllegalArgumentException("starterTasks exceeds limit 10: " + starterTasks.size());
        }
        var bodies = new HashSet<BodyRef>(starterTasks.size());
        for (ColonySetupTask task : starterTasks) {
            Objects.requireNonNull(task, "starterTask");
            if (!bodies.add(task.body())) {
                throw new IllegalArgumentException("Duplicate starterTask for body: " + task.body());
            }
        }
        this.starterTasks = new ArrayList<>(starterTasks);
    }

    /** Creates an empty facility manager with no issued identities, build power, or starter tasks. */
    public static FacilityManager empty() {
        return new FacilityManager(OrderedEntityRegistry.create(EntityKind.FACILITY), Map.of(), List.of());
    }

    /**
     * Restores a facility manager from persisted facilities, allocator state, construction power, and starter tasks.
     */
    public static FacilityManager restore(
            long lastIssuedSequence,
            List<Entry<FacilityInstallation>> entries,
            Map<BodyRef, Integer> retainedConstructionPower,
            List<ColonySetupTask> starterTasks) {
        Objects.requireNonNull(retainedConstructionPower, "retainedConstructionPower");
        var restored = OrderedEntityRegistry.restore(EntityKind.FACILITY, "", lastIssuedSequence, entries);
        return new FacilityManager(restored, retainedConstructionPower, starterTasks);
    }

    /** Returns the ordered immutable snapshot of pending or active colony starter setup tasks. */
    public List<ColonySetupTask> starterTasks() {
        return List.copyOf(starterTasks);
    }

    /** Returns the number of live colony setup entries occupying the 10-slot starter queue. */
    public int starterTaskCount() {
        return starterTasks.size();
    }

    /** Registers a newly confirmed inactive starter setup package for {@code task.body()}. */
    public void addStarterTask(ColonySetupTask task) {
        Objects.requireNonNull(task, "task");
        if (starterTasks.size() >= ColonyStarterCatalogue.MAX_PENDING_SETUPS) {
            throw new IllegalStateException("Colony starter queue full (max 10)");
        }
        for (ColonySetupTask existing : starterTasks) {
            if (existing.body().equals(task.body())) {
                throw new IllegalStateException("Duplicate starterTask for body: " + task.body());
            }
        }
        starterTasks.add(task);
    }

    /** Removes every starter setup task registered for {@code body}; returns {@code true} if any was removed. */
    public boolean removeStarterTasksForBody(BodyRef body) {
        Objects.requireNonNull(body, "body");
        return starterTasks.removeIf(task -> task.body().equals(body));
    }

    /** Returns live facilities in monotonic creation/registry order. */
    public List<Entry<FacilityInstallation>> entries() {
        return registry.orderedEntries();
    }

    /** Returns the live facility entry matching {@code id}, if present. */
    public Optional<FacilityInstallation> find(EntityId id) {
        return registry.find(id);
    }

    /** Returns the count of currently live facilities across all bodies. */
    public int count() {
        return registry.size();
    }

    /** Returns the monotonic facility entity allocator's last issued sequence. */
    public long lastIssuedSequence() {
        return registry.lastIssuedSequence();
    }

    /** Returns retained Builder Plant construction output for {@code body}, defaulting to zero. */
    public int constructionPower(BodyRef body) {
        Objects.requireNonNull(body, "body");
        return retainedConstructionPower.getOrDefault(body, 0);
    }

    /** Sets retained construction power explicitly (for seed restoration or diagnostic setup). */
    public void setConstructionPower(BodyRef body, int power) {
        Objects.requireNonNull(body, "body");
        if (power == 0) {
            retainedConstructionPower.remove(body);
        } else {
            retainedConstructionPower.put(body, power);
        }
    }

    /** Returns an immutable snapshot of nonzero retained construction powers keyed by body. */
    public Map<BodyRef, Integer> retainedConstructionPowerMap() {
        return Map.copyOf(retainedConstructionPower);
    }

    /** Appends a pre-constructed facility record with a newly allocated entity identity (seed/test construction). */
    public EntityId addSeeded(
            FacilityTypeId type,
            FacilityInstallation.Site site,
            FacilityInstallation.Work work,
            FacilityInstallation.Operation operation) {
        return registry.create(_ -> new FacilityInstallation(type, site, work, operation))
                .id();
    }

    /** Counts finished facilities of {@code typeId} residing on {@code body}, optionally requiring {@code powered}. */
    public int countFinished(BodyRef body, FacilityTypeId typeId, boolean poweredOnly) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(typeId, "typeId");
        ensureBodyIndex();
        Map<FacilityTypeId, int[]> typeCounts = finishedCountsByBody.get(body);
        if (typeCounts == null) {
            return 0;
        }
        int[] counts = typeCounts.get(typeId);
        if (counts == null) {
            return 0;
        }
        return counts[poweredOnly ? 1 : 0];
    }

    /**
     * Validates prerequisites, the standard {@link #STANDARD_LIMIT} cap when extended buildings are disabled (before
     * payment), terrain fit, and affordability, then debits cost, registers the new facility, balances the body, draws
     * housing population when applicable, and computes Shift-repeat state. When {@code ctx.extendedBuildings()} is
     * {@code true}, {@code FacilityManager} imposes no facility-count ceiling.
     */
    public PlacementResult placeFacility(FacilityPlacementContext ctx, SemanticRandom random) {
        Objects.requireNonNull(ctx, "ctx");
        Objects.requireNonNull(random, "random");

        FacilityTypeDefinition def = ctx.catalogue().facilityType(ctx.typeId());
        if (Facilities.COMMAND_CENTRE.equals(def.id()) || Facilities.MINER_STATION.equals(def.id())) {
            return PlacementResult.refused(PlacementOutcome.NOT_MANUALLY_BUILDABLE, ctx.forces());
        }
        if (!ctx.ownedByPlayer() || !ctx.foundedColony()) {
            return PlacementResult.refused(PlacementOutcome.BODY_NOT_ELIGIBLE, ctx.forces());
        }

        if (!ctx.extendedBuildings() && registry.size() >= STANDARD_LIMIT) {
            return PlacementResult.refused(PlacementOutcome.BUILDING_LIMIT_REACHED, ctx.forces());
        }

        Optional<String> builderId = ctx.personnel().appointment(StaffRole.BUILDER);
        if (builderId.isEmpty() || ctx.personnel().experience(StaffRole.BUILDER) <= 0) {
            return PlacementResult.refused(PlacementOutcome.NO_BUILDER_HIRED, ctx.forces());
        }

        BodyDefinition bodyDef = ctx.catalogue().bodyByRef(ctx.body());
        SurfaceProfileDefinition surface = ctx.catalogue().surfaceProfile(bodyDef.surfaceProfile());
        int outputFactor = surface.facilityOutputFactor(def.id());
        if (outputFactor == 0) {
            return PlacementResult.refused(PlacementOutcome.PREREQUISITE_NOT_MET, ctx.forces());
        }
        if (!prerequisitesMet(
                ctx, def, PersonnelCatalogue.candidate(builderId.get()).grade())) {
            return PlacementResult.refused(PlacementOutcome.PREREQUISITE_NOT_MET, ctx.forces());
        }

        TerrainPolicy terrainPolicy = ctx.catalogue().terrainPolicy(surface.terrainBinding());
        SurfaceTerrain.FitResult fit = ctx.terrain()
                .evaluateFit(
                        terrainPolicy,
                        positionedFootprintsOn(ctx.body(), ctx.catalogue()),
                        def.footprint(),
                        ctx.column(),
                        ctx.row());
        if (fit == SurfaceTerrain.FitResult.BLOCKED) {
            return PlacementResult.refused(PlacementOutcome.TERRAIN_BLOCKED, ctx.forces());
        }
        if (fit == SurfaceTerrain.FitResult.OCCUPIED) {
            return PlacementResult.refused(PlacementOutcome.SITE_OCCUPIED, ctx.forces());
        }

        if (!ctx.treasury().spend(def.cost())) {
            return PlacementResult.refused(PlacementOutcome.INSUFFICIENT_FUNDS, ctx.forces());
        }

        EntityId id = registerNewFacility(ctx.body(), ctx.typeId(), ctx.column(), ctx.row(), outputFactor, random);
        Forces updatedForces =
                balanceBody(ctx.body(), ctx.catalogue(), ctx.forces(), ctx.population(), ctx.solarSatellites());

        int popBonus = 0;
        if (def.category() == FacilityCategory.HOUSING) {
            popBonus = random.nextWord(HOUSING_RANDOM_POP) + HOUSING_BASE_POP;
        }
        boolean withinFacilityLimit = ctx.extendedBuildings() || registry.size() < STANDARD_LIMIT;
        boolean continueRepeat = ctx.repeatBuildEnabled()
                && ctx.shiftHeld()
                && ctx.treasury().canAfford(def.cost())
                && withinFacilityLimit;
        return new PlacementResult(PlacementOutcome.PLACED, Optional.of(id), popBonus, updatedForces, continueRepeat);
    }

    /**
     * Automatically registers a facility (for colony founding or starter tasks), placing on a watched surface if a
     * build spot fits or retaining unplaced {@code (255, 255)} coordinates when full or unwatched. Pass
     * {@link #STANDARD_LIMIT} for standard rules or {@link #UNBOUNDED_LIMIT} when extended buildings are enabled.
     */
    public Optional<EntityId> placeAutoFacility(
            BodyRef body,
            FacilityTypeId typeId,
            DefinitionCatalogue catalogue,
            Optional<SurfaceTerrain> watchedTerrain,
            int limit,
            SemanticRandom random) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(typeId, "typeId");
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(watchedTerrain, "watchedTerrain");
        Objects.requireNonNull(random, "random");

        BodyDefinition bodyDef = catalogue.bodyByRef(body);
        SurfaceProfileDefinition surface = catalogue.surfaceProfile(bodyDef.surfaceProfile());
        int outputFactor = surface.facilityOutputFactor(typeId);
        if (outputFactor == 0 || registry.size() >= limit) {
            return Optional.empty();
        }
        int col = SurfaceTerrain.UNPLACED_COORD;
        int row = SurfaceTerrain.UNPLACED_COORD;
        if (watchedTerrain.isPresent()) {
            TerrainPolicy policy = catalogue.terrainPolicy(surface.terrainBinding());
            Optional<int[]> spot = watchedTerrain
                    .get()
                    .findBuildSpot(
                            policy,
                            positionedFootprintsOn(body, catalogue),
                            catalogue.facilityType(typeId).footprint());
            if (spot.isPresent()) {
                col = spot.get()[0];
                row = spot.get()[1];
            }
        }
        return Optional.of(registerNewFacility(body, typeId, col, row, outputFactor, random));
    }

    /** Places previously retained unplaced ({@code 255, 255}) facilities on {@code body} without cost or RNG. */
    public void placeUnplacedOnSurface(BodyRef body, DefinitionCatalogue catalogue, SurfaceTerrain terrain) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(terrain, "terrain");
        BodyDefinition bodyDef = catalogue.bodyByRef(body);
        TerrainPolicy policy = catalogue.terrainPolicy(
                catalogue.surfaceProfile(bodyDef.surfaceProfile()).terrainBinding());
        for (Entry<FacilityInstallation> entry : registry.orderedEntries()) {
            FacilityInstallation installation = entry.value();
            if (!installation.site().body().equals(body)) {
                continue;
            }
            if (installation.site().column() != SurfaceTerrain.UNPLACED_COORD
                    || installation.site().row() != SurfaceTerrain.UNPLACED_COORD) {
                continue;
            }
            FacilityTypeDefinition def = catalogue.facilityType(installation.type());
            Optional<int[]> spot =
                    terrain.findBuildSpot(policy, positionedFootprintsOn(body, catalogue), def.footprint());
            if (spot.isPresent()) {
                registry.replace(
                        entry.id(),
                        cur -> new FacilityInstallation(
                                cur.type(),
                                new FacilityInstallation.Site(body, spot.get()[0], spot.get()[1]),
                                cur.work(),
                                cur.operation()));
            }
        }
    }

    /**
     * Advances hourly construction progress across live facilities in registry order and balances on completion or
     * 40/80 crossings.
     */
    public ConstructionStepResult advanceConstructionHour(
            DefinitionCatalogue catalogue,
            PersonnelState personnel,
            Forces forces,
            ToIntFunction<BodyRef> bodyPopulation,
            ToIntFunction<BodyRef> bodySolarSatellites,
            SemanticRandom random) {
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(personnel, "personnel");
        Objects.requireNonNull(forces, "forces");
        Objects.requireNonNull(bodyPopulation, "bodyPopulation");
        Objects.requireNonNull(bodySolarSatellites, "bodySolarSatellites");
        Objects.requireNonNull(random, "random");

        int builderExp = personnel.experience(StaffRole.BUILDER);
        int builderGrade = personnel
                .appointment(StaffRole.BUILDER)
                .map(id -> PersonnelCatalogue.candidate(id).grade())
                .orElse(0);

        Forces currentForces = forces;
        var completed = new ArrayList<EntityId>();
        for (Entry<FacilityInstallation> snapshotEntry : registry.orderedEntries()) {
            FacilityInstallation current = registry.find(snapshotEntry.id()).orElse(null);
            if (current == null || current.work().remaining() <= 0) {
                continue;
            }
            BodyRef body = current.site().body();
            FacilityTypeDefinition def = catalogue.facilityType(current.type());
            int buildPower = retainedConstructionPower.getOrDefault(body, 0);
            int work = ((short) (buildPower + 4000) + ((builderExp * 100) & 0xFFFF)) / 1500;
            if (builderGrade == 1) {
                work /= 2;
            } else if (builderGrade == 3) {
                work *= 2;
            }

            int oldRemaining = current.work().remaining();
            int effectiveWork = Math.max(0, work);
            int nextRemaining = oldRemaining;
            if (random.nextWord(def.constructionDrawBound()) < 10) {
                nextRemaining = Math.max(0, oldRemaining - effectiveWork);
            }
            if (nextRemaining != oldRemaining) {
                int updatedRemaining = nextRemaining;
                registry.replace(
                        snapshotEntry.id(),
                        f -> new FacilityInstallation(
                                f.type(),
                                f.site(),
                                new FacilityInstallation.Work(
                                        updatedRemaining, f.work().output()),
                                f.operation()));
            }
            if (nextRemaining == 0) {
                completed.add(snapshotEntry.id());
            }
            if (nextRemaining == 0
                    || (nextRemaining < 40 && oldRemaining >= 40)
                    || (nextRemaining < 80 && oldRemaining >= 80)) {
                currentForces = balanceBody(
                        body,
                        catalogue,
                        currentForces,
                        bodyPopulation.applyAsInt(body),
                        bodySolarSatellites.applyAsInt(body));
            }
        }
        return new ConstructionStepResult(currentForces, completed);
    }

    /**
     * Rebalances power, workforce, efficiency, pre-shedding storage capacity, and narrowed Builder Plant construction
     * power across all finished facilities on {@code body}.
     */
    public Forces balanceBody(
            BodyRef body, DefinitionCatalogue catalogue, Forces forces, int population, int solarSatellites) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(forces, "forces");

        ensureBodyIndex();
        List<Entry<FacilityInstallation>> onBody = entriesByBody.getOrDefault(body, List.of());
        var bodyFacilities = new ArrayList<FacilityInstallation>(onBody.size());
        var finishedFacilities = new ArrayList<BalancedFacility>(onBody.size());
        for (Entry<FacilityInstallation> entry : onBody) {
            FacilityInstallation installation = entry.value();
            bodyFacilities.add(installation);
            if (installation.work().remaining() == 0) {
                finishedFacilities.add(
                        new BalancedFacility(entry.id(), catalogue.facilityType(installation.type()), installation));
            }
        }

        int storageThousands = BodyCapacityResolver.computeStorageThousands(body, bodyFacilities, catalogue);
        Forces updatedForces = forces.updateLocalForceCapacity(body, storageThousands);

        PowerGridTotals grid = resolvePowerGrid(finishedFacilities, population, solarSatellites);
        int retainedPower = 0;
        for (BalancedFacility candidate : finishedFacilities) {
            FacilityInstallation previous = candidate.installation;
            FacilityInstallation.Operation updatedOperation;
            if (!candidate.powered) {
                // Unpowered facilities preserve prior workers, energy, and working samples; only powered toggles false.
                updatedOperation = new FacilityInstallation.Operation(
                        false,
                        previous.operation().workers(),
                        previous.operation().energy(),
                        previous.operation().working());
            } else {
                int workers = (short)
                        ((candidate.definition.workerDemand() * grid.effectivePopulation()) / grid.workerDivisor());
                int allocatedEnergy =
                        (short) ((candidate.definition.energyDemand() * grid.effectiveSupply()) / grid.energyDivisor());
                int workingPercent = computeWorkingPercent(candidate.definition, grid);
                updatedOperation = new FacilityInstallation.Operation(true, workers, allocatedEnergy, workingPercent);
                retainedPower = accumulateConstructionPower(
                        retainedPower, candidate.definition, previous.work().output(), workingPercent);
            }
            if (!updatedOperation.equals(previous.operation())) {
                FacilityInstallation updatedInstallation =
                        new FacilityInstallation(previous.type(), previous.site(), previous.work(), updatedOperation);
                registry.replace(candidate.id, _ -> updatedInstallation);
            }
        }
        setConstructionPower(body, retainedPower);
        return updatedForces;
    }

    private PowerGridTotals resolvePowerGrid(
            List<BalancedFacility> finishedFacilities, int population, int solarSatellites) {
        int effectivePopulation = population == 0 ? 1 : population;
        while (true) {
            int totalWorkerDemand = 0;
            for (BalancedFacility candidate : finishedFacilities) {
                if (candidate.powered) {
                    totalWorkerDemand += candidate.definition.workerDemand();
                }
            }
            int workerDivisor = Math.max(totalWorkerDemand, effectivePopulation);

            int powerSupply = 0;
            int energyDemand = 0;
            for (BalancedFacility candidate : finishedFacilities) {
                if (!candidate.powered) {
                    continue;
                }
                if (isPowerProducer(candidate.definition)) {
                    // Preserve two-step integer truncation: staffed output first, then output-sample scaling.
                    int staffedGeneration =
                            (candidate.definition.powerGeneration() * effectivePopulation) / workerDivisor;
                    int scaledGeneration = (candidate.installation.work().output() * staffedGeneration) / 100;
                    powerSupply += scaledGeneration;
                }
                energyDemand += (candidate.definition.energyDemand() * effectivePopulation) / workerDivisor;
            }
            powerSupply += solarSatellites * SOLAR_SATELLITE_POWER;
            int effectiveSupply = powerSupply == 0 ? 1 : powerSupply;
            int energyDivisor = Math.max(energyDemand, effectiveSupply);
            if ((2 * effectiveSupply) >= energyDivisor) {
                return new PowerGridTotals(effectivePopulation, workerDivisor, effectiveSupply, energyDivisor);
            }
            BalancedFacility shedTarget = lowestPriorityPowered(finishedFacilities);
            if (shedTarget == null) {
                return new PowerGridTotals(effectivePopulation, workerDivisor, effectiveSupply, energyDivisor);
            }
            shedTarget.powered = false;
        }
    }

    private static boolean isPowerProducer(FacilityTypeDefinition definition) {
        return definition.category() == FacilityCategory.POWER || definition.category() == FacilityCategory.COMMAND;
    }

    private static int computeWorkingPercent(FacilityTypeDefinition definition, PowerGridTotals grid) {
        if (isPowerProducer(definition)) {
            return ((grid.effectivePopulation() * 100) / grid.workerDivisor()) & 0xFF;
        }
        // Preserve two-stage integer truncation: energy ratio first, then workforce ratio.
        int energyPercent = (grid.effectiveSupply() * 100) / grid.energyDivisor();
        return ((energyPercent * grid.effectivePopulation()) / grid.workerDivisor()) & 0xFF;
    }

    private static int accumulateConstructionPower(
            int currentPower, FacilityTypeDefinition definition, int outputSample, int workingPercent) {
        int totalPower = currentPower;
        for (FacilityEffect effect : definition.effects()) {
            if (effect instanceof FacilityEffect.ConstructionOutput(int baseOutput)) {
                // Preserve 16-bit signed narrowing at each intermediate calculation step.
                short outputScaled = (short) ((short) (outputSample * baseOutput) / 100);
                short contribution = (short) ((short) (outputScaled * workingPercent) / 100);
                totalPower = (short) (totalPower + contribution);
            }
        }
        return totalPower;
    }

    /**
     * Demolishes one finished non-Command Centre facility, returns an excess droid across remaining Mines and Miner
     * Stations unconditionally, rebalances the body, and applies the signed {@code -2,000} Credit debit.
     */
    public DemolitionResult demolish(
            EntityId facilityId,
            BodyRef body,
            DefinitionCatalogue catalogue,
            Treasury treasury,
            Stores stores,
            Forces forces,
            int population,
            int solarSatellites,
            int currentBodyDroids) {
        Objects.requireNonNull(facilityId, "facilityId");
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(treasury, "treasury");
        Objects.requireNonNull(stores, "stores");
        Objects.requireNonNull(forces, "forces");

        Optional<FacilityInstallation> existing = registry.find(facilityId);
        if (existing.isEmpty() || !existing.get().site().body().equals(body)) {
            return new DemolitionResult(DemolitionOutcome.FACILITY_NOT_FOUND, currentBodyDroids, false, forces);
        }
        FacilityInstallation target = existing.get();
        if (Facilities.COMMAND_CENTRE.equals(target.type())) {
            return new DemolitionResult(
                    DemolitionOutcome.CANNOT_DEMOLISH_COMMAND_CENTRE, currentBodyDroids, false, forces);
        }
        if (target.work().remaining() != 0) {
            return new DemolitionResult(DemolitionOutcome.FACILITY_UNFINISHED, currentBodyDroids, false, forces);
        }

        registry.remove(facilityId);

        int remainingDroidPlaces =
                countFinished(body, Facilities.MINE, false) + countFinished(body, Facilities.MINER_STATION, false);
        int nextBodyDroids = currentBodyDroids;
        boolean returnedToLocalForce = false;
        if (currentBodyDroids > remainingDroidPlaces) {
            nextBodyDroids--;
            if (body.equals(stores.homeBody())) {
                stores.addItems(Items.MINER_DROID, 1);
            } else if (forces.localForceAt(body).isPresent()) {
                returnedToLocalForce = true;
            }
        }

        Forces updatedForces = balanceBody(body, catalogue, forces, population, solarSatellites);
        treasury.adjustSigned(-DEMOLITION_CREDIT_COST);
        return new DemolitionResult(DemolitionOutcome.DEMOLISHED, nextBodyDroids, returnedToLocalForce, updatedForces);
    }

    /** Removes a single live facility without demolition fees (for civil disasters such as meteor hits). */
    public Optional<FacilityInstallation> removeWithoutFee(EntityId facilityId) {
        if (registry.find(facilityId).isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(registry.remove(facilityId));
    }

    /** Removes every facility on {@code body}, clears retained construction power, and purges starter setup tasks. */
    public void purgeBody(BodyRef body) {
        Objects.requireNonNull(body, "body");
        for (Entry<FacilityInstallation> entry : registry.orderedEntries()) {
            if (entry.value().site().body().equals(body)) {
                registry.remove(entry.id());
            }
        }
        retainedConstructionPower.remove(body);
        removeStarterTasksForBody(body);
    }

    /**
     * Activates retained starter setup packages for a newly due paid colony on {@code body}, sampling staggered starter
     * timers in canonical order and auto-placing its initial Command Centre.
     */
    public void activateStarterTasksForBody(
            BodyRef body,
            DefinitionCatalogue catalogue,
            Optional<SurfaceTerrain> watchedTerrain,
            int limit,
            SemanticRandom random) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(watchedTerrain, "watchedTerrain");
        Objects.requireNonNull(random, "random");

        for (int taskIndex = 0; taskIndex < starterTasks.size(); taskIndex++) {
            ColonySetupTask task = starterTasks.get(taskIndex);
            if (!task.body().equals(body) || task.active()) {
                continue;
            }
            List<Integer> activatedTimers = sampleActivatedStarterTimers(task, random);
            starterTasks.set(taskIndex, new ColonySetupTask(body, true, activatedTimers));
            placeAutoFacility(body, Facilities.COMMAND_CENTRE, catalogue, watchedTerrain, limit, random);
        }
    }

    private static List<Integer> sampleActivatedStarterTimers(ColonySetupTask task, SemanticRandom random) {
        // Draw the initial staggered start delay once even when no starter slots are selected.
        int nextTimerHours = STARTER_FIRST_TIMER_BASE + random.nextWord(STARTER_FIRST_TIMER_RANDOM_BOUND);
        var activatedTimers = new ArrayList<Integer>(ColonyStarterCatalogue.SLOT_COUNT);
        for (int slotIndex = 0; slotIndex < ColonyStarterCatalogue.SLOT_COUNT; slotIndex++) {
            if (task.timers().get(slotIndex) != 0) {
                activatedTimers.add(nextTimerHours);
                nextTimerHours += STARTER_NEXT_TIMER_STEP_BASE + random.nextWord(STARTER_NEXT_TIMER_STEP_RANDOM_BOUND);
            } else {
                activatedTimers.add(0);
            }
        }
        return activatedTimers;
    }

    /**
     * Advances active starter setup tasks by one hour after ordinary construction, placing matured starter buildings
     * and compacting finished tasks while re-visiting shifted slots in the same hour.
     */
    public void advanceStarterSetupHour(
            DefinitionCatalogue catalogue,
            Function<BodyRef, Optional<SurfaceTerrain>> watchedTerrainResolver,
            int limit,
            SemanticRandom random) {
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(watchedTerrainResolver, "watchedTerrainResolver");
        Objects.requireNonNull(random, "random");

        ListIterator<ColonySetupTask> iterator = starterTasks.listIterator();
        while (iterator.hasNext()) {
            ColonySetupTask task = iterator.next();
            if (!task.active()) {
                continue;
            }
            List<Integer> remainingTimers =
                    advanceStarterTaskTimers(task, catalogue, watchedTerrainResolver, limit, random);
            ColonySetupTask updatedTask = new ColonySetupTask(task.body(), true, remainingTimers);
            if (updatedTask.isCompleted()) {
                iterator.remove();
            } else {
                iterator.set(updatedTask);
            }
        }
    }

    private List<Integer> advanceStarterTaskTimers(
            ColonySetupTask task,
            DefinitionCatalogue catalogue,
            Function<BodyRef, Optional<SurfaceTerrain>> watchedTerrainResolver,
            int limit,
            SemanticRandom random) {
        var updatedHours = new ArrayList<Integer>(ColonyStarterCatalogue.SLOT_COUNT);
        for (int slotIndex = 0; slotIndex < ColonyStarterCatalogue.SLOT_COUNT; slotIndex++) {
            int remainingHours = task.timers().get(slotIndex);
            if (remainingHours == 0) {
                updatedHours.add(0);
                continue;
            }
            remainingHours--;
            if (remainingHours == 0) {
                placeAutoFacility(
                        task.body(),
                        ColonyStarterCatalogue.facilityTypeId(slotIndex + 1),
                        catalogue,
                        watchedTerrainResolver.apply(task.body()),
                        limit,
                        random);
            }
            updatedHours.add(remainingHours);
        }
        return updatedHours;
    }

    /** Immutable summary of a starter facility slot evaluated against target surface and tech/builder unlocks. */
    public record StarterSlotSpec(int slotIndex, FacilityTypeId facilityTypeId, int cost, boolean available) {
        public StarterSlotSpec {
            if (slotIndex < 1 || slotIndex > ColonyStarterCatalogue.SLOT_COUNT) {
                throw new IllegalArgumentException("Starter slot index out of range 1..6: " + slotIndex);
            }
            Objects.requireNonNull(facilityTypeId, "facilityTypeId");
            if (cost < 0) {
                throw new IllegalArgumentException("Starter slot cost must be non-negative: " + cost);
            }
        }
    }

    /** Returns {@code true} if the target body's surface profile allows colony founding. */
    public static boolean isColonisableSurface(DefinitionCatalogue catalogue, BodyRef body) {
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(body, "body");
        BodyDefinition bodyDef = catalogue.bodyByRef(body);
        SurfaceProfileDefinition surface = catalogue.surfaceProfile(bodyDef.surfaceProfile());
        return surface.colonisable();
    }

    /** Evaluates one Colonisation starter slot ({@code 1..6}) for {@code body}. */
    public static StarterSlotSpec starterSlotSpec(
            DefinitionCatalogue catalogue,
            BodyRef body,
            int slotIndex,
            Predicate<InventionId> inventionDone,
            int builderExperience) {
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(inventionDone, "inventionDone");
        ColonyStarterCatalogue.Entry entry = ColonyStarterCatalogue.slot(slotIndex);
        FacilityTypeDefinition def = catalogue.facilityType(entry.facilityTypeId());
        BodyDefinition bodyDef = catalogue.bodyByRef(body);
        SurfaceProfileDefinition surface = catalogue.surfaceProfile(bodyDef.surfaceProfile());
        boolean available = false;
        if (surface.facilityOutputFactor(def.id()) > 0) {
            Optional<InventionId> reqInv = def.buildPrerequisites().requiredInvention();
            if (reqInv.isPresent()) {
                available = inventionDone.test(reqInv.get());
            } else {
                available = builderExperience >= def.buildPrerequisites().requiredBuilderRank();
            }
        }
        return new StarterSlotSpec(entry.slotIndex(), def.id(), def.cost(), available);
    }

    /** Evaluates all six Colonisation starter slots ({@code 1..6}) for {@code body} in canonical order. */
    public static List<StarterSlotSpec> starterSlotSpecs(
            DefinitionCatalogue catalogue, BodyRef body, Predicate<InventionId> inventionDone, int builderExperience) {
        var result = new ArrayList<StarterSlotSpec>(ColonyStarterCatalogue.SLOT_COUNT);
        for (int slotIndex = 1; slotIndex <= ColonyStarterCatalogue.SLOT_COUNT; slotIndex++) {
            result.add(starterSlotSpec(catalogue, body, slotIndex, inventionDone, builderExperience));
        }
        return List.copyOf(result);
    }

    private EntityId registerNewFacility(
            BodyRef body, FacilityTypeId typeId, int column, int row, int outputFactor, SemanticRandom random) {
        int remaining = random.nextWord(CONSTRUCTION_RANDOM_REMAINING) + CONSTRUCTION_BASE_REMAINING;
        int output = ((outputFactor * OUTPUT_FACTOR_MULTIPLIER) + random.nextWord(OUTPUT_RANDOM_BOUND)) & 0xFF;
        var installation = new FacilityInstallation(
                typeId,
                new FacilityInstallation.Site(body, column, row),
                new FacilityInstallation.Work(remaining, output),
                new FacilityInstallation.Operation(false, 0, 0, 0));
        return registry.create(_ -> installation).id();
    }

    private boolean prerequisitesMet(FacilityPlacementContext ctx, FacilityTypeDefinition def, int builderGrade) {
        if (builderGrade < def.buildPrerequisites().requiredBuilderRank()) {
            return false;
        }
        Optional<InventionId> reqInv = def.buildPrerequisites().requiredInvention();
        if (reqInv.isPresent()
                && ctx.inventions().getOrDefault(reqInv.get(), ResearchKnowledge.UNKNOWN) != ResearchKnowledge.DONE) {
            return false;
        }
        for (FacilityTypeId reqFacility : def.buildPrerequisites().requiredFacilities()) {
            if (countFinished(ctx.body(), reqFacility, true) < 1) {
                return false;
            }
        }
        if (Facilities.MINE.equals(def.id()) && !ctx.mineable()) {
            return false;
        }
        if (Facilities.DERRICK.equals(def.id()) && (!ctx.mineable() || ctx.detoxinRichness() < 10)) {
            return false;
        }
        return true;
    }

    private void ensureBodyIndex() {
        long currentVersion = registry.mutationVersion();
        if (indexedVersion == currentVersion) {
            return;
        }
        var byBody = new LinkedHashMap<BodyRef, List<Entry<FacilityInstallation>>>();
        var countsByBody = new LinkedHashMap<BodyRef, Map<FacilityTypeId, int[]>>();
        for (Entry<FacilityInstallation> entry : registry.orderedEntries()) {
            FacilityInstallation f = entry.value();
            BodyRef body = f.site().body();
            byBody.computeIfAbsent(body, _ -> new ArrayList<>()).add(entry);
            if (f.work().remaining() == 0) {
                var typeCounts = countsByBody.computeIfAbsent(body, _ -> new LinkedHashMap<>());
                int[] counts = typeCounts.computeIfAbsent(f.type(), _ -> new int[2]);
                counts[0]++;
                if (f.operation().powered()) {
                    counts[1]++;
                }
            }
        }
        var immutableEntries = new LinkedHashMap<BodyRef, List<Entry<FacilityInstallation>>>(byBody.size());
        byBody.forEach((body, list) -> immutableEntries.put(body, List.copyOf(list)));
        this.entriesByBody = Map.copyOf(immutableEntries);
        this.finishedCountsByBody = countsByBody;
        this.indexedVersion = currentVersion;
    }

    private List<SurfaceTerrain.OccupiedFootprint> positionedFootprintsOn(BodyRef body, DefinitionCatalogue catalogue) {
        ensureBodyIndex();
        List<Entry<FacilityInstallation>> onBody = entriesByBody.getOrDefault(body, List.of());
        var result = new ArrayList<SurfaceTerrain.OccupiedFootprint>(onBody.size());
        for (Entry<FacilityInstallation> entry : onBody) {
            FacilityInstallation f = entry.value();
            result.add(new SurfaceTerrain.OccupiedFootprint(
                    f.site().column(),
                    f.site().row(),
                    catalogue.facilityType(f.type()).footprint()));
        }
        return result;
    }

    private static BalancedFacility lowestPriorityPowered(List<BalancedFacility> candidates) {
        BalancedFacility chosen = null;
        int bestPriority = 0;
        for (BalancedFacility candidate : candidates) {
            if (!candidate.powered) {
                continue;
            }
            int priority = candidate.definition.powerPriority();
            if (chosen == null || priority <= bestPriority) {
                bestPriority = priority;
                chosen = candidate;
            }
        }
        return chosen;
    }

    private record PowerGridTotals(
            int effectivePopulation, int workerDivisor, int effectiveSupply, int energyDivisor) {}

    private static final class BalancedFacility {
        final EntityId id;
        final FacilityTypeDefinition definition;
        final FacilityInstallation installation;
        boolean powered = true;

        BalancedFacility(EntityId id, FacilityTypeDefinition definition, FacilityInstallation installation) {
            this.id = id;
            this.definition = definition;
            this.installation = installation;
        }
    }
}
