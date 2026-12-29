package org.openreunion.testing;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.openreunion.collections.UnmodifiableEnumMap;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.ItemId;
import org.openreunion.definitions.DefinitionKey.RecipeId;
import org.openreunion.definitions.DefinitionKey.SurfaceProfileId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.facilities.BuildPrerequisites;
import org.openreunion.definitions.facilities.FacilityCategory;
import org.openreunion.definitions.facilities.FacilityEffect;
import org.openreunion.definitions.facilities.FacilityTypeDefinition;
import org.openreunion.definitions.facilities.Footprint;
import org.openreunion.definitions.forces.FactionDefinition;
import org.openreunion.definitions.manufacturing.BuildSite;
import org.openreunion.definitions.manufacturing.ManufacturingRecipe;
import org.openreunion.definitions.technology.InventionDefinition;
import org.openreunion.definitions.technology.ResearchRequirement;
import org.openreunion.definitions.universe.BodyDefinition;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.definitions.universe.MapBinding;
import org.openreunion.definitions.universe.SurfaceClassification;
import org.openreunion.definitions.universe.SurfaceProfileDefinition;
import org.openreunion.definitions.universe.SystemDefinition;
import org.openreunion.definitions.universe.TerrainPolicy;
import org.openreunion.forces.Forces;
import org.openreunion.initialisation.CampaignInitialiser;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.LocalActor;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.CampaignSnapshot.BodyKnowledge;
import org.openreunion.persistence.CampaignSnapshot.InventionEntry;
import org.openreunion.persistence.CampaignSnapshot.UniverseKnowledge;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.persistence.OpeningRecords.CandidateMemory;
import org.openreunion.persistence.OpeningRecords.Colony;
import org.openreunion.persistence.OpeningRecords.Deployment;
import org.openreunion.personnel.PersonnelCatalogue;
import org.openreunion.politics.Politics;
import org.openreunion.spacelocal.SpaceLocalState;
import org.openreunion.time.GameDate;

/**
 * Pure {@code :core} synthetic {@link DefinitionCatalogue} and {@link NewGameSeed} factories for unit tests outside
 * {@code :io}.
 *
 * <p>Provides a compact {@link #minimal()} catalogue, a multi-system {@link #standard()} catalogue spanning all
 * campaign star systems, and {@link #override(DefinitionCatalogue)} for concise per-test edge-case adjustments.
 */
public final class CoreTestCatalogues {
    public static final String SYNTHETIC_FINGERPRINT = "0".repeat(64);
    public static final GameDate OPENING_DATE = CampaignInitialiser.INITIAL_DATE;
    private static final String HOME_BODY_KEY = "amnesty.p5";
    private static final String MORALE_50_HEX = "4049000000000000";
    private static final String MORALE_ZERO_HEX = "0000000000000000";
    private static final InventionId NUCLEAR_GENERATOR = new InventionId("nuclear-generator");
    private static final InventionId MINER_DROID = new InventionId("miner-droid");
    private static final InventionId SATELLITE = new InventionId("satellite");

    private static final List<UnitClass> SPACE_CLASSES =
            List.of(UnitClass.HUNTER, UnitClass.STARFIGHTER, UnitClass.DESTROYER, UnitClass.CRUISER);
    private static final List<UnitClass> GROUND_CLASSES =
            List.of(UnitClass.TROOPER, UnitClass.BATTLE_TANK, UnitClass.AIRCRAFT, UnitClass.MISSILE_LAUNCHER);

    private CoreTestCatalogues() {}

    /** Builds a minimal catalogue with Amnesty (planets 1..5 and Apollo moon) and core satellite definitions. */
    public static DefinitionCatalogue minimal() {
        var amnesty = new SystemId("amnesty");
        var earthLikeId = new SurfaceProfileId("earth-like");
        var desertId = new SurfaceProfileId("desert");
        var commandCentreId = new FacilityTypeId("command-centre");
        var satelliteId = new InventionId("satellite");
        var jaanosianId = new FactionId("jaanosian");

        var planets = List.of(
                BodyRef.planet(amnesty, 1),
                BodyRef.planet(amnesty, 2),
                BodyRef.planet(amnesty, 3),
                BodyRef.planet(amnesty, 4),
                BodyRef.planet(amnesty, 5));
        var system = new SystemDefinition(amnesty, planets);
        var apollo = BodyRef.moon(amnesty, 5, 1);

        var commandCentre = FacilityTypeDefinition.builder()
                .id(commandCentreId)
                .category(FacilityCategory.COMMAND)
                .footprint(new Footprint(4, 4))
                .workerDemand(900)
                .energyDemand(0)
                .cost(100_000)
                .powerPriority(255)
                .constructionDrawBound(10)
                .effects(List.of(new FacilityEffect.PowerGeneration(600)))
                .build();

        var earthLike = new SurfaceProfileDefinition(
                earthLikeId, 1, SurfaceClassification.CLASSIFIED, true, 1, Map.of(commandCentreId, 1));
        var desert = new SurfaceProfileDefinition(
                desertId, 6, SurfaceClassification.CLASSIFIED, true, 3, Map.of(commandCentreId, 1));

        var terrainOne = new TerrainPolicy(1, new boolean[TerrainPolicy.TILE_COUNT]);
        var terrainThree = new TerrainPolicy(3, new boolean[TerrainPolicy.TILE_COUNT]);

        var satelliteInv =
                new InventionDefinition(satelliteId, new ResearchRequirement(140, new DisciplineLevels(1, 1, 1, 0)));
        var satelliteRecipe = new ManufacturingRecipe(
                new RecipeId("satellite"),
                new ItemId("satellite"),
                satelliteId,
                780,
                50,
                new OreAmounts(37, 31, 12, 5, 0, 0),
                BuildSite.HOME);

        var bodies = List.of(
                body(planets.get(0), earthLikeId, 1, 0, OreAmounts.ZERO),
                body(planets.get(1), earthLikeId, 1, 0, OreAmounts.ZERO),
                body(planets.get(2), earthLikeId, 1, 0, OreAmounts.ZERO),
                body(planets.get(3), earthLikeId, 1, 0, OreAmounts.ZERO),
                body(planets.get(4), earthLikeId, 1, 0, new OreAmounts(70, 30, 20, 30, 0, 0)),
                body(apollo, desertId, 6, 0, new OreAmounts(50, 10, 30, 10, 90, 0)));

        return DefinitionCatalogue.builder()
                .systems(List.of(system))
                .bodies(bodies)
                .surfaceProfiles(List.of(earthLike, desert))
                .terrainPolicies(List.of(terrainOne, terrainThree))
                .inventions(List.of(satelliteInv))
                .recipes(List.of(satelliteRecipe))
                .facilityTypes(List.of(commandCentre))
                .factions(List.of(new FactionDefinition(jaanosianId)))
                .spaceClasses(SPACE_CLASSES)
                .groundClasses(GROUND_CLASSES)
                .semanticFingerprint(SYNTHETIC_FINGERPRINT)
                .build();
    }

    /**
     * Builds a synthetic multi-system catalogue covering common economy, fleet, diplomacy, war, League, Rigel, and Sol
     * campaign scenarios with flat all-buildable terrain masks.
     */
    public static DefinitionCatalogue standard() {
        var earthId = new SurfaceProfileId("earth-like");
        var desertId = new SurfaceProfileId("desert");
        var tooHotId = new SurfaceProfileId("too-hot");
        var gasId = new SurfaceProfileId("gaseous");

        var facilityDefs = List.of(
                facility(
                        "command-centre",
                        FacilityCategory.COMMAND,
                        4,
                        4,
                        900,
                        0,
                        100_000,
                        255,
                        List.of(new FacilityEffect.PowerGeneration(1_000))),
                facility("derrick", FacilityCategory.MINING, 2, 2, 0, 5, 1_500, 4, List.of()),
                facility("mine", FacilityCategory.MINING, 3, 3, 0, 10, 3_000, 4, List.of()),
                facility("storage-bay", FacilityCategory.CIVIC, 2, 2, 0, 20, 4_000, 5, List.of()),
                facility("housing", FacilityCategory.HOUSING, 2, 2, 0, 0, 2_000, 2, List.of()),
                facility("food-resources", FacilityCategory.INDUSTRY, 2, 2, 0, 0, 2_500, 2, List.of()),
                facility("hospital", FacilityCategory.CIVIC, 2, 2, 0, 0, 3_500, 3, List.of()),
                facility("university", FacilityCategory.CIVIC, 2, 2, 0, 0, 2_500, 2, List.of()),
                facility("observatory", FacilityCategory.CIVIC, 3, 3, 50, 750, 42_000, 3, List.of()),
                facility(
                        "nuclear-generator",
                        FacilityCategory.POWER,
                        3,
                        3,
                        0,
                        0,
                        10_000,
                        1,
                        List.of(new FacilityEffect.PowerGeneration(3_000))),
                facility(
                        "solar-plant",
                        FacilityCategory.POWER,
                        2,
                        2,
                        0,
                        0,
                        8_000,
                        1,
                        List.of(new FacilityEffect.PowerGeneration(1_200))),
                facility("miner-station", FacilityCategory.STATION, 4, 4, 0, 10, 12_000, 5, List.of()),
                facility("space-station", FacilityCategory.STATION, 4, 4, 0, 10, 20_000, 5, List.of()),
                facility("rocket-launcher", FacilityCategory.DEFENCE, 2, 2, 0, 10, 8_000, 6, List.of()),
                facility("laser-battery", FacilityCategory.DEFENCE, 2, 2, 0, 25, 14_000, 6, List.of()),
                facility("energy-shield", FacilityCategory.DEFENCE, 4, 4, 0, 3_000, 50_000, 6, List.of()));

        var earthFactors = new LinkedHashMap<FacilityTypeId, Integer>();
        var desertFactors = new LinkedHashMap<FacilityTypeId, Integer>();
        for (FacilityTypeDefinition def : facilityDefs) {
            earthFactors.put(def.id(), 1);
            desertFactors.put(def.id(), 1);
        }

        var earthSurface =
                new SurfaceProfileDefinition(earthId, 1, SurfaceClassification.CLASSIFIED, true, 1, earthFactors);
        var desertSurface =
                new SurfaceProfileDefinition(desertId, 6, SurfaceClassification.CLASSIFIED, true, 3, desertFactors);
        var tooHotSurface =
                new SurfaceProfileDefinition(tooHotId, 9, SurfaceClassification.CLASSIFIED, false, 1, Map.of());
        var gasSurface = new SurfaceProfileDefinition(gasId, 2, SurfaceClassification.CLASSIFIED, false, 1, Map.of());

        var amnesty = new SystemId("amnesty");
        var phoenix = new SystemId("phoenix");
        var mirach = new SystemId("mirach");
        var antares = new SystemId("antares");
        var orionis = new SystemId("orionis");
        var lyrae = new SystemId("lyrae");
        var rigel = new SystemId("rigel");
        var sun = new SystemId("sun");

        var systems = List.of(
                system(amnesty, 1, 2, 3, 4, 5, 6, 7),
                system(phoenix, 1, 2, 3, 4, 5),
                system(mirach, 1, 2, 3),
                system(antares, 1, 2, 3),
                system(orionis, 1, 2),
                system(lyrae, 1, 2),
                system(rigel, 1, 2, 3),
                system(sun, 1, 2, 3));

        var bodies = List.of(
                body(BodyRef.planet(amnesty, 1), earthId, 1, 0, OreAmounts.ZERO),
                body(BodyRef.planet(amnesty, 2), earthId, 1, 0, OreAmounts.ZERO),
                body(BodyRef.moon(amnesty, 2, 1), desertId, 6, 0, OreAmounts.ZERO),
                body(BodyRef.planet(amnesty, 3), earthId, 1, 0, OreAmounts.ZERO),
                body(BodyRef.planet(amnesty, 4), tooHotId, 9, 0, OreAmounts.ZERO),
                body(BodyRef.planet(amnesty, 5), earthId, 1, 0, new OreAmounts(70, 30, 20, 30, 0, 0)),
                body(BodyRef.moon(amnesty, 5, 1), desertId, 6, 0, new OreAmounts(50, 10, 30, 10, 90, 0)),
                body(BodyRef.planet(amnesty, 6), gasId, 2, 0, OreAmounts.ZERO),
                body(BodyRef.planet(amnesty, 7), earthId, 1, 0, OreAmounts.ZERO),
                body(BodyRef.moon(amnesty, 7, 1), desertId, 6, 0, OreAmounts.ZERO),
                body(BodyRef.planet(phoenix, 1), earthId, 1, 0, new OreAmounts(0, 255, 0, 0, 0, 0)),
                body(BodyRef.planet(phoenix, 2), earthId, 1, 0, OreAmounts.ZERO),
                body(BodyRef.planet(phoenix, 3), earthId, 1, 0, OreAmounts.ZERO),
                body(BodyRef.planet(phoenix, 4), earthId, 1, 0, OreAmounts.ZERO),
                body(BodyRef.planet(phoenix, 5), earthId, 1, 0, OreAmounts.ZERO),
                body(BodyRef.planet(mirach, 1), earthId, 1, 0, OreAmounts.ZERO),
                body(BodyRef.planet(mirach, 2), earthId, 1, 0, OreAmounts.ZERO),
                body(BodyRef.planet(mirach, 3), earthId, 1, 0, OreAmounts.ZERO),
                body(BodyRef.planet(antares, 1), earthId, 1, 0, OreAmounts.ZERO),
                body(BodyRef.moon(antares, 1, 1), desertId, 6, 0, OreAmounts.ZERO),
                body(BodyRef.planet(antares, 2), earthId, 1, 0, OreAmounts.ZERO),
                body(BodyRef.planet(antares, 3), earthId, 1, 0, OreAmounts.ZERO),
                body(BodyRef.planet(orionis, 1), earthId, 1, 0, OreAmounts.ZERO),
                body(BodyRef.planet(orionis, 2), earthId, 1, 0, OreAmounts.ZERO),
                body(BodyRef.planet(lyrae, 1), earthId, 1, 0, OreAmounts.ZERO),
                body(BodyRef.planet(lyrae, 2), earthId, 1, 0, OreAmounts.ZERO),
                body(BodyRef.planet(rigel, 1), earthId, 1, 0, OreAmounts.ZERO),
                body(BodyRef.planet(rigel, 2), earthId, 1, 0, OreAmounts.ZERO),
                body(BodyRef.planet(rigel, 3), earthId, 1, 0, OreAmounts.ZERO),
                body(BodyRef.planet(sun, 1), earthId, 1, 0, OreAmounts.ZERO),
                body(BodyRef.planet(sun, 2), earthId, 1, 0, OreAmounts.ZERO),
                body(BodyRef.planet(sun, 3), earthId, 1, 0, OreAmounts.ZERO));

        var req = new ResearchRequirement(100, new DisciplineLevels(0, 0, 0, 0));
        var inventions = List.of(
                        "satellite",
                        "spy-satellite",
                        "spy-ship",
                        "miner-station",
                        "space-station",
                        "transfer-ship",
                        "trade-ship",
                        "pirate-ship",
                        "galleon",
                        "hunter",
                        "starfighter",
                        "destroyer",
                        "cruiser",
                        "trooper",
                        "battle-tank",
                        "aircraft",
                        "missile-launcher",
                        "satellite-carrier",
                        "solar-plant",
                        "laser-cannon",
                        "twin-laser-gun",
                        "missile",
                        "plasma-gun",
                        "radiation-shield",
                        "meteor-disintegrator",
                        "mental-radar",
                        "ion-cannon",
                        "tractor-beam",
                        "hyper-engine",
                        "energy-shield")
                .stream()
                .map(id -> new InventionDefinition(new InventionId(id), req))
                .toList();

        var recipes = List.of(
                recipe("satellite", 780, 50, new OreAmounts(37, 31, 12, 5, 0, 0), BuildSite.HOME),
                recipe("hunter", 10, 0, OreAmounts.ZERO, BuildSite.ORBITAL_STATION),
                recipe("starfighter", 20, 0, OreAmounts.ZERO, BuildSite.ORBITAL_STATION),
                recipe("destroyer", 40, 0, OreAmounts.ZERO, BuildSite.ORBITAL_STATION),
                recipe("cruiser", 80, 0, OreAmounts.ZERO, BuildSite.ORBITAL_STATION),
                recipe("trooper", 5, 0, OreAmounts.ZERO, BuildSite.HOME),
                recipe("battle-tank", 15, 0, OreAmounts.ZERO, BuildSite.HOME),
                recipe("aircraft", 25, 0, OreAmounts.ZERO, BuildSite.HOME),
                recipe("missile-launcher", 30, 0, OreAmounts.ZERO, BuildSite.HOME));

        var factions = List.of(
                        "jaanosian",
                        "morgrul",
                        "kall",
                        "phelonian",
                        "syonian",
                        "eran",
                        "lisonian",
                        "undorling",
                        "hirachi",
                        "druedian",
                        "earthling")
                .stream()
                .map(id -> new FactionDefinition(new FactionId(id)))
                .toList();

        return DefinitionCatalogue.builder()
                .systems(systems)
                .bodies(bodies)
                .surfaceProfiles(List.of(earthSurface, desertSurface, tooHotSurface, gasSurface))
                .terrainPolicies(List.of(
                        new TerrainPolicy(1, new boolean[TerrainPolicy.TILE_COUNT]),
                        new TerrainPolicy(3, new boolean[TerrainPolicy.TILE_COUNT])))
                .inventions(inventions)
                .recipes(recipes)
                .facilityTypes(facilityDefs)
                .factions(factions)
                .spaceClasses(SPACE_CLASSES)
                .groundClasses(GROUND_CLASSES)
                .semanticFingerprint(SYNTHETIC_FINGERPRINT)
                .build();
    }

    /**
     * Creates a minimal synthetic full-world opening {@link NewGameSeed} for arbitrary {@code :core} test catalogues.
     *
     * <p>Matches bundled {@code new-game/standard.json} on opening date, credits, home ores, production rate, story
     * grade, {@code localAvailability}, founded {@code amnesty.p5} colony/deployment, candidate memory, and initial
     * invention states, while intentionally simplifying universe discovery, non-home colonies, faction holdings/stats,
     * and starting items. Tests requiring exact opening-world parity should use {@code NewGameSeedLoader.loadStandard}
     * or {@code BundledCampaignFixtures.standardSeed()}.
     */
    public static NewGameSeed standardSeed(DefinitionCatalogue catalogue) {
        Objects.requireNonNull(catalogue, "catalogue");
        var systems = new LinkedHashMap<SystemId, SystemKnowledge>();
        var planets = new LinkedHashMap<BodyRef.Planet, PlanetKnowledge>();
        var bodies = new ArrayList<BodyKnowledge>(catalogue.bodies().size());
        var colonies = new ArrayList<Colony>(catalogue.bodies().size());
        boolean hasHome = false;
        BodyRef homeRef = BodyRef.parseTaggedKey(HOME_BODY_KEY);
        for (SystemDefinition sys : catalogue.systems()) {
            boolean isAmnesty = "amnesty".equals(sys.id().value());
            systems.put(sys.id(), isAmnesty ? SystemKnowledge.EXPLORED : SystemKnowledge.HIDDEN);
            for (BodyRef.Planet p : sys.planets()) {
                boolean known = isAmnesty && p.planetOrdinal() <= 5;
                planets.put(p, known ? PlanetKnowledge.EXPLORED : PlanetKnowledge.HIDDEN);
            }
        }
        for (BodyDefinition body : catalogue.bodies()) {
            String key = body.id().value();
            boolean isHome = HOME_BODY_KEY.equals(key);
            if (isHome) {
                hasHome = true;
            }
            bodies.add(new BodyKnowledge(body.location(), isHome, isHome ? 100 : 0, isHome));
            if (isHome) {
                colonies.add(new Colony(key, true, 30_000, 40, 3, MORALE_50_HEX, ColonyHazardState.NONE, 0));
            } else {
                colonies.add(new Colony(key, false, 0, 0, 0, MORALE_ZERO_HEX, ColonyHazardState.NONE, 0));
            }
        }
        var inventions = catalogue.inventions().stream()
                .map(inv -> new InventionEntry(inv.id(), initialKnowledgeFor(inv.id()), -1))
                .toList();
        var holdings = hasHome
                ? List.of(new Politics.Holding(homeRef, new Politics.Player(), true))
                : List.<Politics.Holding>of();
        var factions = catalogue.factions().stream()
                .map(def -> new Politics.Faction(
                        def.id(),
                        Optional.empty(),
                        true,
                        FactionRelation.UNCONTACTED,
                        10,
                        Set.of(),
                        0,
                        IntelligenceReportLevel.NONE))
                .toList();
        var deployments =
                hasHome ? List.of(new Deployment(HOME_BODY_KEY, 2, 0, SatelliteState.NONE, 0)) : List.<Deployment>of();
        var candidateMemory = PersonnelCatalogue.allCandidates().stream()
                .map(c -> new CandidateMemory(c.id(), c.startingExperience(), Map.of()))
                .toList();
        var avail = UnmodifiableEnumMap.copyOf(
                LocalActor.class, SpaceLocalState.initial().availabilityMap());
        var records = new OpeningRecords(
                colonies, deployments, Map.of(), candidateMemory, Map.of(), Map.of(), Map.of(), Map.of(), avail);
        var startingForces =
                new Forces.StartingForces(List.of(), List.of(), List.of(), false, List.of(false, false, false, false));
        return new NewGameSeed(
                catalogue.catalogueSetId(),
                catalogue.semanticFingerprint(),
                OPENING_DATE,
                (int) CampaignInitialiser.INITIAL_CREDITS,
                OreAmounts.ZERO,
                CampaignInitialiser.INITIAL_PRODUCTION_RATE,
                CampaignInitialiser.INITIAL_STORY_GRADE,
                new UniverseKnowledge(Map.of(), systems, planets, bodies),
                inventions,
                new Politics(holdings, factions),
                startingForces,
                records);
    }

    private static ResearchKnowledge initialKnowledgeFor(InventionId id) {
        if (NUCLEAR_GENERATOR.equals(id)) {
            return ResearchKnowledge.DONE;
        }
        if (MINER_DROID.equals(id)) {
            return ResearchKnowledge.FOR_ANALYSIS;
        }
        if (SATELLITE.equals(id)) {
            return ResearchKnowledge.AVAILABLE;
        }
        return ResearchKnowledge.UNKNOWN;
    }

    /** Returns a mutable override builder pre-populated from {@code base}. */
    public static OverrideBuilder override(DefinitionCatalogue base) {
        return new OverrideBuilder(Objects.requireNonNull(base, "base"));
    }

    /** Builds a {@link NewGameSeed} matching {@code catalogue} from an initialised synthetic base snapshot. */
    public static NewGameSeed seedFromSnapshot(DefinitionCatalogue catalogue, CampaignSnapshot base) {
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(base, "base");
        return new NewGameSeed(
                catalogue.catalogueSetId(),
                catalogue.semanticFingerprint(),
                base.date(),
                (int) base.credits(),
                base.homeOres(),
                base.productionRate(),
                base.storyGrade(),
                base.universe(),
                base.inventions(),
                base.strategic().politics(),
                new Forces.StartingForces(List.of(), List.of(), List.of(), false, List.of(false, false, false, false)),
                base.strategic().records());
    }

    /**
     * Unified superset synthetic campaign catalogue replacing the stacked per-wave test fixture catalogues (War Prep,
     * Defence, Ground Defence, Paid Intelligence, Offensive Space Retry, Morgrul Conquest, Antares & League, League
     * Resolution, Rigel to Earth, and Profile Matrix).
     */
    public static DefinitionCatalogue campaign() {
        var earthId = new SurfaceProfileId("earth-like");
        var desertId = new SurfaceProfileId("desert");
        var rockyId = new SurfaceProfileId("rocky");
        var reqZero = new ResearchRequirement(100, new DisciplineLevels(0, 0, 0, 0));

        var ov = override(standard())
                .withSurfaceProfile(
                        new SurfaceProfileDefinition(rockyId, 8, SurfaceClassification.CLASSIFIED, true, 1, Map.of()))
                .withBody(body(BodyRef.moon(new SystemId("mirach"), 2, 1), earthId, 1, 0, OreAmounts.ZERO))
                .withBody(body(BodyRef.moon(new SystemId("mirach"), 3, 1), earthId, 1, 0, OreAmounts.ZERO))
                .withBody(body(BodyRef.moon(new SystemId("mirach"), 3, 2), desertId, 6, 0, OreAmounts.ZERO))
                .withBody(body(BodyRef.planet(new SystemId("antares"), 4), earthId, 1, 0, OreAmounts.ZERO))
                .withBody(body(BodyRef.planet(new SystemId("orionis"), 3), earthId, 1, 0, OreAmounts.ZERO))
                .withBody(body(BodyRef.planet(new SystemId("lyrae"), 3), earthId, 1, 0, OreAmounts.ZERO))
                .withBody(body(BodyRef.moon(new SystemId("lyrae"), 3, 1), earthId, 1, 0, OreAmounts.ZERO))
                .withBody(body(BodyRef.planet(new SystemId("lyrae"), 4), earthId, 1, 0, OreAmounts.ZERO))
                .withBody(body(BodyRef.planet(new SystemId("lyrae"), 5), earthId, 1, 0, OreAmounts.ZERO))
                .withBody(body(BodyRef.moon(new SystemId("lyrae"), 5, 1), earthId, 1, 0, OreAmounts.ZERO))
                .withBody(body(BodyRef.moon(new SystemId("lyrae"), 5, 2), earthId, 1, 0, OreAmounts.ZERO))
                .withBody(body(BodyRef.moon(new SystemId("lyrae"), 5, 3), earthId, 1, 0, OreAmounts.ZERO))
                .withBody(body(BodyRef.planet(new SystemId("lyrae"), 6), earthId, 1, 0, OreAmounts.ZERO))
                .withBody(body(BodyRef.planet(new SystemId("lyrae"), 7), earthId, 1, 0, OreAmounts.ZERO))
                .withBody(body(BodyRef.moon(new SystemId("rigel"), 2, 1), rockyId, 1, 0, OreAmounts.ZERO))
                .withBody(body(BodyRef.moon(new SystemId("rigel"), 2, 2), rockyId, 1, 0, OreAmounts.ZERO))
                .withBody(body(BodyRef.moon(new SystemId("rigel"), 2, 3), rockyId, 1, 0, OreAmounts.ZERO))
                .withBody(body(BodyRef.planet(new SystemId("sun"), 1), rockyId, 1, 0, OreAmounts.ZERO))
                .withBody(body(BodyRef.planet(new SystemId("sun"), 2), rockyId, 1, 0, OreAmounts.ZERO))
                .withBody(body(BodyRef.moon(new SystemId("sun"), 3, 1), rockyId, 1, 0, OreAmounts.ZERO))
                .withBody(body(BodyRef.planet(new SystemId("sun"), 4), rockyId, 1, 0, OreAmounts.ZERO))
                .withBody(body(BodyRef.planet(new SystemId("sun"), 5), rockyId, 1, 0, OreAmounts.ZERO))
                .withBody(body(BodyRef.planet(new SystemId("sun"), 6), rockyId, 1, 0, OreAmounts.ZERO))
                .withBody(body(BodyRef.planet(new SystemId("sun"), 7), rockyId, 1, 0, OreAmounts.ZERO))
                .withBody(body(BodyRef.planet(new SystemId("sun"), 8), rockyId, 1, 0, OreAmounts.ZERO))
                .withFacility(facility(
                        "nuclear-generator",
                        FacilityCategory.POWER,
                        3,
                        3,
                        0,
                        0,
                        30_000,
                        255,
                        List.of(new FacilityEffect.PowerGeneration(3_600))))
                .withFacility(facility(
                        "windtrap",
                        FacilityCategory.POWER,
                        2,
                        2,
                        15,
                        0,
                        10_000,
                        255,
                        List.of(new FacilityEffect.PowerGeneration(1_200))))
                .withFacility(facility("builder-plant", FacilityCategory.INDUSTRY, 4, 4, 0, 0, 5_000, 1, List.of()))
                .withFacility(facility("radar", FacilityCategory.RADAR, 3, 3, 0, 0, 5_000, 1, List.of()))
                .withFacility(facility("farm", FacilityCategory.INDUSTRY, 2, 2, 0, 0, 5_000, 1, List.of()))
                .withFacility(facility(
                        "storage-bay",
                        FacilityCategory.MINING,
                        2,
                        2,
                        10,
                        5,
                        2_500,
                        1,
                        List.of(new FacilityEffect.OreStorage(20))))
                .withFacility(facility(
                        "miner-station",
                        FacilityCategory.STATION,
                        4,
                        4,
                        0,
                        0,
                        14_500,
                        5,
                        List.of(new FacilityEffect.OreStorage(10))))
                .withFacility(facility(
                        "home-storage-10",
                        FacilityCategory.MINING,
                        2,
                        2,
                        0,
                        0,
                        1_500,
                        1,
                        List.of(new FacilityEffect.OreStorage(10))))
                .withFacility(facility(
                        "command-centre",
                        FacilityCategory.COMMAND,
                        2,
                        2,
                        0,
                        0,
                        5_000,
                        1,
                        List.of(new FacilityEffect.PowerGeneration(1_000))))
                .withFacility(facility("derrick", FacilityCategory.MINING, 2, 2, 0, 0, 1_500, 4, List.of()))
                .withFacility(facility("mine", FacilityCategory.MINING, 3, 3, 0, 0, 3_000, 4, List.of()))
                .withFacility(facility(
                        "ore-depot",
                        FacilityCategory.MINING,
                        2,
                        2,
                        0,
                        0,
                        5_000,
                        1,
                        List.of(new FacilityEffect.OreStorage(500))))
                .withFacility(FacilityTypeDefinition.builder()
                        .id(new FacilityTypeId("energy-shield"))
                        .category(FacilityCategory.DEFENCE)
                        .buildPrerequisites(
                                BuildPrerequisites.requiringInvention(new InventionId("energy-shield"), 3, Set.of()))
                        .footprint(new Footprint(4, 2))
                        .workerDemand(0)
                        .energyDemand(3_000)
                        .cost(170_000)
                        .powerPriority(6)
                        .constructionDrawBound(10)
                        .effects(List.of())
                        .build())
                .withFacilityFactor("earth-like", "windtrap", 4)
                .withFacilityFactor("desert", "windtrap", 4)
                .withFacilityFactor("earth-like", "miner-station", 4)
                .withFacilityFactor("desert", "miner-station", 4)
                .withFacilityFactor("earth-like", "storage-bay", 4)
                .withFacilityFactor("desert", "storage-bay", 4)
                .withFacilityFactor("earth-like", "home-storage-10", 4)
                .withFacilityFactor("desert", "home-storage-10", 4)
                .withFacilityFactorOnAllBuildable("builder-plant", 1)
                .withFacilityFactorOnAllBuildable("radar", 1)
                .withFacilityFactorOnAllBuildable("farm", 1)
                .withFacilityFactorOnAllBuildable("ore-depot", 1)
                .withFacilityFactorOnAllBuildable("energy-shield", 1)
                .withInvention(new InventionDefinition(new InventionId("miner-droid"), reqZero))
                .withInvention(new InventionDefinition(new InventionId("control-centre"), reqZero))
                .withInvention(new InventionDefinition(new InventionId("command-centre"), reqZero))
                .withInvention(new InventionDefinition(new InventionId("communicator"), reqZero))
                .withInvention(new InventionDefinition(new InventionId("hyperspace-drive"), reqZero))
                .withInvention(new InventionDefinition(new InventionId("radio"), reqZero))
                .withInvention(new InventionDefinition(
                        new InventionId("plasma-gun"),
                        new ResearchRequirement(6_600, new DisciplineLevels(3, 8, 4, 0))))
                .withInvention(new InventionDefinition(
                        new InventionId("missile-launcher"),
                        new ResearchRequirement(1_000, new DisciplineLevels(5, 6, 5, 7))))
                .withInvention(new InventionDefinition(
                        new InventionId("cruiser"), new ResearchRequirement(11_000, new DisciplineLevels(6, 8, 8, 3))))
                .withInvention(new InventionDefinition(
                        new InventionId("mental-radar"),
                        new ResearchRequirement(10_000, new DisciplineLevels(8, 5, 8, 9))))
                .withInvention(new InventionDefinition(
                        new InventionId("energy-shield"),
                        new ResearchRequirement(5_000, new DisciplineLevels(9, 9, 6, 1))))
                .withRecipe(recipe("hunter", 5_700, 200, new OreAmounts(450, 1_875, 406, 454, 78, 0), BuildSite.HOME))
                .withRecipe(recipe("laser-cannon", 1_550, 80, new OreAmounts(50, 35, 16, 15, 78, 0), BuildSite.HOME))
                .withRecipe(
                        recipe("twin-laser-gun", 2_650, 130, new OreAmounts(85, 75, 35, 25, 118, 0), BuildSite.HOME))
                .withRecipe(recipe("missile", 3_000, 100, new OreAmounts(40, 50, 60, 50, 80, 300), BuildSite.HOME))
                .withRecipe(
                        recipe("plasma-gun", 5_000, 220, new OreAmounts(290, 35, 156, 335, 599, 2_300), BuildSite.HOME))
                .withRecipe(recipe(
                        "destroyer",
                        38_000,
                        670,
                        new OreAmounts(7_500, 13_500, 2_056, 8_000, 2_000, 1_530),
                        BuildSite.ORBITAL_STATION))
                .withRecipe(recipe(
                        "space-station",
                        28_500,
                        900,
                        new OreAmounts(60_000, 48_000, 6_590, 2_585, 2_000, 3_270),
                        BuildSite.HOME))
                .withRecipe(recipe(
                        "starfighter", 8_400, 300, new OreAmounts(1_490, 1_730, 506, 490, 120, 515), BuildSite.HOME))
                .withRecipe(recipe(
                        "battle-tank", 6_000, 500, new OreAmounts(1_300, 1_215, 66, 95, 780, 150), BuildSite.HOME))
                .withRecipe(
                        recipe("trooper", 4_500, 350, new OreAmounts(1_000, 970, 60, 335, 130, 236), BuildSite.HOME))
                .withRecipe(recipe(
                        "galleon",
                        47_000,
                        600,
                        new OreAmounts(8_750, 12_670, 3_226, 11_000, 1_778, 1_936),
                        BuildSite.HOME))
                .withRecipe(recipe(
                        "pirate-ship", 7_000, 350, new OreAmounts(1_300, 1_550, 600, 505, 800, 50), BuildSite.HOME))
                .withRecipe(recipe(
                        "missile-launcher", 26_000, 500, new OreAmounts(630, 510, 345, 48, 90, 0), BuildSite.HOME))
                .withRecipe(recipe(
                        "cruiser",
                        340_000,
                        2_000,
                        new OreAmounts(10_000, 18_675, 12_377, 6_665, 1_200, 2_860),
                        BuildSite.ORBITAL_STATION));
        return ov.build();
    }

    /** Multi-system economy catalogue matching colony/mining/discovery overflow scenarios (e.g. richness 255). */
    public static DefinitionCatalogue economy() {
        var earthId = new SurfaceProfileId("earth-like");
        var req = new ResearchRequirement(100, new DisciplineLevels(0, 0, 0, 0));
        var defs = List.of(
                facility(
                        "command-centre",
                        FacilityCategory.COMMAND,
                        2,
                        2,
                        0,
                        0,
                        5_000,
                        1,
                        List.of(new FacilityEffect.PowerGeneration(600))),
                facility(
                        "derrick",
                        FacilityCategory.MINING,
                        2,
                        2,
                        0,
                        0,
                        5_000,
                        1,
                        List.of(new FacilityEffect.OreStorage(5))),
                facility(
                        "mine",
                        FacilityCategory.MINING,
                        2,
                        2,
                        0,
                        0,
                        5_000,
                        1,
                        List.of(new FacilityEffect.OreStorage(10))),
                facility(
                        "storage-bay",
                        FacilityCategory.CIVIC,
                        2,
                        2,
                        0,
                        0,
                        5_000,
                        1,
                        List.of(new FacilityEffect.OreStorage(20))),
                facility("housing", FacilityCategory.HOUSING, 2, 2, 0, 0, 5_000, 1, List.of()),
                facility("food-resources", FacilityCategory.INDUSTRY, 2, 2, 0, 0, 5_000, 1, List.of()),
                facility("hospital", FacilityCategory.CIVIC, 2, 2, 0, 0, 5_000, 1, List.of()),
                facility(
                        "nuclear-generator",
                        FacilityCategory.POWER,
                        2,
                        2,
                        0,
                        0,
                        5_000,
                        1,
                        List.of(new FacilityEffect.PowerGeneration(3_000))),
                facility(
                        "miner-station",
                        FacilityCategory.STATION,
                        2,
                        2,
                        0,
                        0,
                        5_000,
                        1,
                        List.of(new FacilityEffect.OreStorage(10))));
        var factors = new LinkedHashMap<FacilityTypeId, Integer>();
        defs.forEach(d -> factors.put(d.id(), 1));
        var surface = new SurfaceProfileDefinition(earthId, 1, SurfaceClassification.CLASSIFIED, true, 1, factors);
        var terrain = new TerrainPolicy(1, new boolean[TerrainPolicy.TILE_COUNT]);
        var amnesty = new SystemId("amnesty");
        var phoenix = new SystemId("phoenix");
        var home = BodyRef.planet(amnesty, 5);
        var apollo = BodyRef.moon(amnesty, 5, 1);
        var jade = BodyRef.planet(amnesty, 7);
        var phoenix1 = BodyRef.planet(phoenix, 1);
        return DefinitionCatalogue.builder()
                .systems(List.of(system(amnesty, 1, 2, 3, 4, 5, 6, 7), system(phoenix, 1)))
                .bodies(List.of(
                        body(BodyRef.planet(amnesty, 1), earthId, 1, 0, OreAmounts.ZERO),
                        body(BodyRef.planet(amnesty, 2), earthId, 1, 0, OreAmounts.ZERO),
                        body(BodyRef.planet(amnesty, 3), earthId, 1, 0, OreAmounts.ZERO),
                        body(BodyRef.planet(amnesty, 4), earthId, 1, 0, OreAmounts.ZERO),
                        body(home, earthId, 1, 0, new OreAmounts(90, 0, 0, 0, 0, 0)),
                        body(apollo, earthId, 1, 0, new OreAmounts(90, 10, 0, 0, 0, 0)),
                        body(BodyRef.planet(amnesty, 6), earthId, 1, 0, OreAmounts.ZERO),
                        body(jade, earthId, 1, 0, OreAmounts.ZERO),
                        body(phoenix1, earthId, 1, 0, new OreAmounts(0, 255, 0, 0, 0, 0))))
                .surfaceProfiles(List.of(surface))
                .terrainPolicies(List.of(terrain))
                .inventions(List.of(
                        new InventionDefinition(new InventionId("satellite"), req),
                        new InventionDefinition(new InventionId("mental-radar"), req)))
                .recipes(List.of())
                .facilityTypes(defs)
                .factions(List.of(new FactionDefinition(new FactionId("jaanosian"))))
                .spaceClasses(SPACE_CLASSES)
                .groundClasses(GROUND_CLASSES)
                .semanticFingerprint(SYNTHETIC_FINGERPRINT)
                .build();
    }

    /** Multi-system catalogue covering Jade's 8 moons, Communicator, and Transfer Ship manufacturing. */
    public static DefinitionCatalogue jadeEncounter() {
        var earthId = new SurfaceProfileId("earth-like");
        var req = new ResearchRequirement(100, new DisciplineLevels(0, 0, 0, 0));
        var ov = override(standard())
                .withInvention(new InventionDefinition(new InventionId("communicator"), req))
                .withInvention(new InventionDefinition(new InventionId("transfer-ship"), req))
                .withRecipe(recipe("transfer-ship", 10, 0, OreAmounts.ZERO, BuildSite.ORBITAL_STATION));
        var amnesty = new SystemId("amnesty");
        for (int m = 2; m <= 8; m++) {
            ov.withBody(body(BodyRef.moon(amnesty, 7, m), earthId, 1, 0, OreAmounts.ZERO));
        }
        return ov.build();
    }

    /** Multi-system catalogue covering paid colonisation, starter facilities, and Station Expansion. */
    public static DefinitionCatalogue paidColony() {
        var earthId = new SurfaceProfileId("earth-like");
        var desertId = new SurfaceProfileId("desert");
        var tooHotId = new SurfaceProfileId("too-hot");
        var req = new ResearchRequirement(100, new DisciplineLevels(0, 0, 0, 0));
        var nuc = FacilityTypeDefinition.builder()
                .id(new FacilityTypeId("nuclear-generator"))
                .category(FacilityCategory.POWER)
                .buildPrerequisites(
                        BuildPrerequisites.requiringInvention(new InventionId("nuclear-generator"), 0, Set.of()))
                .footprint(new Footprint(4, 4))
                .workerDemand(0)
                .energyDemand(0)
                .cost(35_000)
                .powerPriority(1)
                .constructionDrawBound(10)
                .effects(List.of(new FacilityEffect.PowerGeneration(3_000)))
                .build();
        var station = FacilityTypeDefinition.builder()
                .id(new FacilityTypeId("miner-station"))
                .category(FacilityCategory.STATION)
                .buildPrerequisites(
                        BuildPrerequisites.requiringInvention(new InventionId("miner-station"), 0, Set.of()))
                .footprint(new Footprint(4, 4))
                .workerDemand(0)
                .energyDemand(0)
                .cost(14_500)
                .powerPriority(1)
                .constructionDrawBound(10)
                .effects(List.of(new FacilityEffect.OreStorage(10)))
                .build();
        var wind = facility(
                "windtrap",
                FacilityCategory.POWER,
                2,
                2,
                0,
                0,
                10_000,
                1,
                List.of(new FacilityEffect.PowerGeneration(1_200)));
        var bld = facility(
                "builder-plant",
                FacilityCategory.INDUSTRY,
                4,
                3,
                0,
                0,
                21_000,
                1,
                List.of(new FacilityEffect.ConstructionOutput(780)));
        var radar = facility("radar", FacilityCategory.RADAR, 3, 3, 0, 0, 15_000, 1, List.of());
        var mine = facility("mine", FacilityCategory.MINING, 3, 3, 0, 0, 6_000, 1, List.of());
        var housing = facility("housing", FacilityCategory.HOUSING, 2, 2, 0, 0, 5_000, 1, List.of());
        var solar = facility(
                "solar-plant",
                FacilityCategory.POWER,
                1,
                1,
                0,
                0,
                1_000,
                1,
                List.of(new FacilityEffect.PowerGeneration(1_000)));
        return override(standard())
                .withBodySurfaceProfile("amnesty.p1", tooHotId, 9)
                .withBodyOreRichness("amnesty.p2", new OreAmounts(10, 20, 30, 40, 50, 60))
                .withBodySurfaceProfile("amnesty.p3", desertId, 6)
                .withBodyOreRichness("amnesty.p3", new OreAmounts(0, 0, 50, 0, 0, 0))
                .withBodySurfaceProfile("amnesty.p4", earthId, 1)
                .withBodySurfaceProfile("amnesty.p6", tooHotId, 9)
                .withBodySurfaceProfile("amnesty.p7", earthId, 1)
                .withFacility(nuc)
                .withFacility(station)
                .withFacility(wind)
                .withFacility(bld)
                .withFacility(radar)
                .withFacility(mine)
                .withFacility(housing)
                .withFacility(solar)
                .withFacilityFactor("desert", "windtrap", 2)
                .withFacilityFactorOnAllBuildable("builder-plant", 1)
                .withFacilityFactorOnAllBuildable("radar", 1)
                .withInvention(new InventionDefinition(new InventionId("nuclear-generator"), req))
                .withInvention(new InventionDefinition(new InventionId("control-centre"), req))
                .withInvention(new InventionDefinition(new InventionId("communicator"), req))
                .withRecipe(recipe("trade-ship", 10, 0, OreAmounts.ZERO, BuildSite.ORBITAL_STATION))
                .build();
    }

    /** Multi-system catalogue tailored for automated trade routes with small 1,000 t storage bays. */
    public static DefinitionCatalogue tradeRoutes() {
        var earthId = new SurfaceProfileId("earth-like");
        return override(standard())
                .withBody(body(BodyRef.moon(new SystemId("mirach"), 3, 1), earthId, 1, 0, OreAmounts.ZERO))
                .withFacility(facility(
                        "command-centre",
                        FacilityCategory.COMMAND,
                        2,
                        2,
                        0,
                        0,
                        5_000,
                        1,
                        List.of(new FacilityEffect.PowerGeneration(10_000))))
                .withFacility(facility(
                        "storage-bay",
                        FacilityCategory.INDUSTRY,
                        2,
                        2,
                        0,
                        0,
                        1_000,
                        3,
                        List.of(new FacilityEffect.OreStorage(1))))
                .withFacility(facility("radiation-shield", FacilityCategory.DEFENCE, 2, 2, 0, 0, 1_000, 2, List.of()))
                .withFacilityFactorOnAllBuildable("radiation-shield", 1)
                .build();
    }

    /** Multi-system fleet catalogue with Transfer Ship cost 500 and gaseous Amnesty 6. */
    public static DefinitionCatalogue fleet() {
        var reqHigh = new ResearchRequirement(500, new DisciplineLevels(0, 0, 0, 0));
        return override(standard())
                .withInvention(new InventionDefinition(new InventionId("transfer-ship"), reqHigh))
                .build();
    }

    /** Catalogue tailored for remote-freight, mining-station deployment, and cargo transfer tests. */
    public static DefinitionCatalogue remoteFreight() {
        var gasId = new SurfaceProfileId("gaseous");
        var tooHotId = new SurfaceProfileId("too-hot");
        var reqZero = new ResearchRequirement(100, new DisciplineLevels(0, 0, 0, 0));
        var reqControl = new ResearchRequirement(1_550, new DisciplineLevels(0, 4, 2, 0));
        var ov = override(standard())
                .withBodySurfaceProfile("amnesty.p1", gasId, 2)
                .withBodySurfaceProfile("amnesty.p3", tooHotId, 9)
                .withBodySurfaceProfile("amnesty.p4", gasId, 2)
                .withBodySurfaceProfile("amnesty.p6", gasId, 2)
                .withFacility(facility(
                        "miner-station",
                        FacilityCategory.STATION,
                        4,
                        4,
                        0,
                        0,
                        14_500,
                        5,
                        List.of(new FacilityEffect.OreStorage(10))))
                .withFacility(facility("spaceport", FacilityCategory.COMMAND, 3, 3, 10, 100, 10_000, 3, List.of()))
                .withFacilityFactorOnAllBuildable("spaceport", 1)
                .withInvention(new InventionDefinition(new InventionId("miner-droid"), reqZero))
                .withInvention(new InventionDefinition(new InventionId("control-centre"), reqControl))
                .withInvention(new InventionDefinition(new InventionId("communicator"), reqZero))
                .withInvention(new InventionDefinition(new InventionId("hyperspace-drive"), reqZero))
                .withRecipe(recipe("miner-droid", 10, 0, OreAmounts.ZERO, BuildSite.HOME));
        var uniform50 = new OreAmounts(50, 50, 50, 50, 50, 50);
        for (BodyDefinition b : standard().bodies()) {
            ov.withBodyOreRichness(b.location().taggedKey(), uniform50);
        }
        return ov.build();
    }

    /** Multi-system diplomacy, university, research, and hyperspace catalogue including Jade. */
    public static DefinitionCatalogue diplomacy() {
        var gasId = new SurfaceProfileId("gaseous");
        var reqZero = new ResearchRequirement(100, new DisciplineLevels(0, 0, 0, 0));
        var ov = override(standard())
                .withBodySurfaceProfile("amnesty.p1", gasId, 2)
                .withBodySurfaceProfile("amnesty.p4", gasId, 2)
                .withBodySurfaceProfile("amnesty.p6", gasId, 2)
                .withInvention(new InventionDefinition(new InventionId("miner-droid"), reqZero))
                .withInvention(new InventionDefinition(new InventionId("control-centre"), reqZero))
                .withInvention(new InventionDefinition(
                        new InventionId("trade-ship"),
                        new ResearchRequirement(1_900, new DisciplineLevels(3, 4, 3, 0))))
                .withInvention(new InventionDefinition(
                        new InventionId("galleon"), new ResearchRequirement(4_600, new DisciplineLevels(5, 5, 4, 0))))
                .withInvention(new InventionDefinition(
                        new InventionId("communicator"),
                        new ResearchRequirement(1_100, new DisciplineLevels(1, 0, 1, 2))))
                .withInvention(new InventionDefinition(
                        new InventionId("hyperspace-drive"),
                        new ResearchRequirement(6_500, new DisciplineLevels(5, 5, 3, 0))))
                .withInvention(new InventionDefinition(
                        new InventionId("mental-radar"),
                        new ResearchRequirement(10_000, new DisciplineLevels(8, 5, 8, 9))));
        var uniform50 = new OreAmounts(50, 50, 50, 50, 50, 50);
        for (BodyDefinition b : standard().bodies()) {
            ov.withBodyOreRichness(b.location().taggedKey(), uniform50);
        }
        return ov.build();
    }

    /** Fluent override builder for per-test synthetic {@link DefinitionCatalogue} adjustments. */
    public static final class OverrideBuilder {
        private final List<SystemDefinition> systems;
        private final List<BodyDefinition> bodies;
        private final List<SurfaceProfileDefinition> surfaceProfiles;
        private final List<TerrainPolicy> terrainPolicies;
        private final List<InventionDefinition> inventions;
        private final List<ManufacturingRecipe> recipes;
        private final List<FacilityTypeDefinition> facilityTypes;
        private final List<FactionDefinition> factions;
        private final List<UnitClass> spaceClasses;
        private final List<UnitClass> groundClasses;
        private String fingerprint;

        private OverrideBuilder(DefinitionCatalogue base) {
            this.systems = new ArrayList<>(base.systems());
            this.bodies = new ArrayList<>(base.bodies());
            this.surfaceProfiles = new ArrayList<>(base.surfaceProfiles());
            this.terrainPolicies = new ArrayList<>(base.terrainPolicies());
            this.inventions = new ArrayList<>(base.inventions());
            this.recipes = new ArrayList<>(base.recipes());
            this.facilityTypes = new ArrayList<>(base.facilityTypes());
            this.factions = new ArrayList<>(base.factions());
            this.spaceClasses = new ArrayList<>(base.spaceClasses());
            this.groundClasses = new ArrayList<>(base.groundClasses());
            this.fingerprint = base.semanticFingerprint();
        }

        public OverrideBuilder withSurfaceProfile(SurfaceProfileDefinition profile) {
            Objects.requireNonNull(profile, "profile");
            surfaceProfiles.removeIf(p -> p.id().equals(profile.id()));
            surfaceProfiles.add(profile);
            return this;
        }

        public OverrideBuilder withBody(BodyDefinition body) {
            Objects.requireNonNull(body, "body");
            bodies.removeIf(b -> b.location().equals(body.location()));
            bodies.add(body);
            if (body.location() instanceof BodyRef.Planet planet) {
                boolean sysFound = false;
                for (int i = 0; i < systems.size(); i++) {
                    SystemDefinition sys = systems.get(i);
                    if (sys.id().equals(planet.system())) {
                        if (!sys.planets().contains(planet)) {
                            var planets = new ArrayList<>(sys.planets());
                            planets.add(planet);
                            systems.set(i, new SystemDefinition(sys.id(), planets));
                        }
                        sysFound = true;
                        break;
                    }
                }
                if (!sysFound) {
                    systems.add(new SystemDefinition(planet.system(), List.of(planet)));
                }
            }
            return this;
        }

        public OverrideBuilder withBodySurfaceProfile(String bodyKey, SurfaceProfileId profileId, int mapPicture) {
            BodyRef target = BodyRef.parseTaggedKey(bodyKey);
            Objects.requireNonNull(profileId, "profileId");
            for (int i = 0; i < bodies.size(); i++) {
                BodyDefinition existing = bodies.get(i);
                if (existing.location().equals(target)) {
                    bodies.set(
                            i,
                            BodyDefinition.builder()
                                    .location(existing.location())
                                    .surfaceProfile(profileId)
                                    .mapBinding(MapBinding.ofSurface(mapPicture, 0))
                                    .oreRichness(existing.oreRichness())
                                    .build());
                    return this;
                }
            }
            throw new IllegalArgumentException("Body not found in catalogue: " + bodyKey);
        }

        public OverrideBuilder withFacilityFactor(String profileId, String facilityId, int factor) {
            var pid = new SurfaceProfileId(profileId);
            var fid = new FacilityTypeId(facilityId);
            for (int i = 0; i < surfaceProfiles.size(); i++) {
                SurfaceProfileDefinition sp = surfaceProfiles.get(i);
                if (sp.id().equals(pid)) {
                    var factors = new LinkedHashMap<>(sp.facilityOutputFactors());
                    factors.put(fid, factor);
                    surfaceProfiles.set(
                            i,
                            new SurfaceProfileDefinition(
                                    sp.id(),
                                    sp.surfaceCode(),
                                    sp.classification(),
                                    sp.colonisable(),
                                    sp.terrainBinding(),
                                    factors));
                    return this;
                }
            }
            throw new IllegalArgumentException("Surface profile not found: " + profileId);
        }

        public OverrideBuilder withFacilityFactorOnAllBuildable(String facilityId, int factor) {
            var fid = new FacilityTypeId(facilityId);
            for (int i = 0; i < surfaceProfiles.size(); i++) {
                SurfaceProfileDefinition sp = surfaceProfiles.get(i);
                if (sp.colonisable()) {
                    var factors = new LinkedHashMap<>(sp.facilityOutputFactors());
                    factors.put(fid, factor);
                    surfaceProfiles.set(
                            i,
                            new SurfaceProfileDefinition(
                                    sp.id(),
                                    sp.surfaceCode(),
                                    sp.classification(),
                                    sp.colonisable(),
                                    sp.terrainBinding(),
                                    factors));
                }
            }
            return this;
        }

        public OverrideBuilder withBodyOreRichness(String bodyKey, OreAmounts oreRichness) {
            BodyRef target = BodyRef.parseTaggedKey(bodyKey);
            Objects.requireNonNull(oreRichness, "oreRichness");
            for (int i = 0; i < bodies.size(); i++) {
                BodyDefinition existing = bodies.get(i);
                if (existing.location().equals(target)) {
                    bodies.set(
                            i,
                            BodyDefinition.builder()
                                    .location(existing.location())
                                    .surfaceProfile(existing.surfaceProfile())
                                    .mapBinding(existing.mapBinding())
                                    .oreRichness(oreRichness)
                                    .build());
                    return this;
                }
            }
            throw new IllegalArgumentException("Body not found in catalogue: " + bodyKey);
        }

        public OverrideBuilder withFacility(FacilityTypeDefinition definition) {
            Objects.requireNonNull(definition, "definition");
            facilityTypes.removeIf(f -> f.id().equals(definition.id()));
            facilityTypes.add(definition);
            return this;
        }

        public OverrideBuilder withFacilityEnergyDemand(String facilityId, int energyDemand) {
            var id = new FacilityTypeId(facilityId);
            for (int i = 0; i < facilityTypes.size(); i++) {
                FacilityTypeDefinition f = facilityTypes.get(i);
                if (f.id().equals(id)) {
                    facilityTypes.set(
                            i,
                            FacilityTypeDefinition.builder()
                                    .id(f.id())
                                    .category(f.category())
                                    .buildPrerequisites(f.buildPrerequisites())
                                    .footprint(f.footprint())
                                    .workerDemand(f.workerDemand())
                                    .energyDemand(energyDemand)
                                    .cost(f.cost())
                                    .powerPriority(f.powerPriority())
                                    .constructionDrawBound(f.constructionDrawBound())
                                    .effects(f.effects())
                                    .build());
                    return this;
                }
            }
            throw new IllegalArgumentException("Facility not found in catalogue: " + facilityId);
        }

        public OverrideBuilder withInvention(InventionDefinition invention) {
            Objects.requireNonNull(invention, "invention");
            inventions.removeIf(i -> i.id().equals(invention.id()));
            inventions.add(invention);
            return this;
        }

        public OverrideBuilder withRecipe(ManufacturingRecipe recipe) {
            Objects.requireNonNull(recipe, "recipe");
            recipes.removeIf(r -> r.id().equals(recipe.id()));
            recipes.add(recipe);
            return this;
        }

        public OverrideBuilder withFaction(String factionId) {
            var id = new FactionId(factionId);
            if (factions.stream().noneMatch(f -> f.id().equals(id))) {
                factions.add(new FactionDefinition(id));
            }
            return this;
        }

        public OverrideBuilder withFingerprint(String hex64) {
            this.fingerprint = Objects.requireNonNull(hex64, "hex64");
            return this;
        }

        /** Builds the validated immutable {@link DefinitionCatalogue}. */
        public DefinitionCatalogue build() {
            return DefinitionCatalogue.builder()
                    .systems(systems)
                    .bodies(bodies)
                    .surfaceProfiles(surfaceProfiles)
                    .terrainPolicies(terrainPolicies)
                    .inventions(inventions)
                    .recipes(recipes)
                    .facilityTypes(facilityTypes)
                    .factions(factions)
                    .spaceClasses(spaceClasses)
                    .groundClasses(groundClasses)
                    .semanticFingerprint(fingerprint)
                    .build();
        }
    }

    private static SystemDefinition system(SystemId id, int... planetNumbers) {
        var planets = new ArrayList<BodyRef.Planet>(planetNumbers.length);
        for (int n : planetNumbers) {
            planets.add(BodyRef.planet(id, n));
        }
        return new SystemDefinition(id, planets);
    }

    private static BodyDefinition body(
            BodyRef ref, SurfaceProfileId surfaceProfile, int mapPicture, int mapVariant, OreAmounts oreRichness) {
        return BodyDefinition.builder()
                .location(ref)
                .surfaceProfile(surfaceProfile)
                .mapBinding(MapBinding.ofSurface(mapPicture, mapVariant))
                .oreRichness(oreRichness)
                .build();
    }

    private static FacilityTypeDefinition facility(
            String id,
            FacilityCategory category,
            int w,
            int h,
            int workers,
            int energy,
            int cost,
            int priority,
            List<FacilityEffect> effects) {
        return FacilityTypeDefinition.builder()
                .id(new FacilityTypeId(id))
                .category(category)
                .footprint(new Footprint(w, h))
                .workerDemand(workers)
                .energyDemand(energy)
                .cost(cost)
                .powerPriority(priority)
                .constructionDrawBound(10)
                .effects(effects)
                .build();
    }

    /** Returns a copy of {@code base} with zero-requirement inventions registered for {@code ids}. */
    public static DefinitionCatalogue withZeroReqInventions(DefinitionCatalogue base, List<InventionId> ids) {
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(ids, "ids");
        var reqZero = new ResearchRequirement(100, new DisciplineLevels(0, 0, 0, 0));
        var ov = override(base);
        for (InventionId id : ids) {
            ov.withInvention(new InventionDefinition(Objects.requireNonNull(id, "id"), reqZero));
        }
        return ov.build();
    }

    private static ManufacturingRecipe recipe(String id, int cost, int work, OreAmounts ores, BuildSite site) {
        return new ManufacturingRecipe(new RecipeId(id), new ItemId(id), new InventionId(id), cost, work, ores, site);
    }
}
