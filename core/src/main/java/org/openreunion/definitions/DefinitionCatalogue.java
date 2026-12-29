package org.openreunion.definitions;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.openreunion.definitions.facilities.FacilityTypeDefinition;
import org.openreunion.definitions.forces.FactionDefinition;
import org.openreunion.definitions.manufacturing.ManufacturingRecipe;
import org.openreunion.definitions.technology.InventionDefinition;
import org.openreunion.definitions.universe.BodyDefinition;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.definitions.universe.SurfaceProfileDefinition;
import org.openreunion.definitions.universe.SystemDefinition;
import org.openreunion.definitions.universe.TerrainPolicy;
import org.openreunion.model.UnitClass;

/**
 * Immutable closed-world definition catalogue preserving canonical traversal orders and validated cross-references
 * across universe, surfaces, technology, manufacturing, facilities, and forces.
 *
 * <p>Identifies the standard catalogue assembly via {@link #catalogueSetId()} ({@code catalogue-set.standard}) paired
 * with a precomputed 64-character lowercase SHA-256 {@link #semanticFingerprint()}. Direct ID lookups throw
 * {@link IllegalArgumentException} if a requested key does not exist.
 */
public final class DefinitionCatalogue {
    public static final String CATALOGUE_SET_ID = "catalogue-set.standard";
    private static final Pattern SHA256_HEX_PATTERN = Pattern.compile("^[0-9a-f]{64}$");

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
    private final String semanticFingerprint;

    private final Map<DefinitionKey.SystemId, SystemDefinition> systemsById;
    private final Map<DefinitionKey.BodyId, BodyDefinition> bodiesById;
    private final Map<BodyRef, BodyDefinition> bodiesByRef;
    private final Map<DefinitionKey.SurfaceProfileId, SurfaceProfileDefinition> profilesById;
    private final Map<Integer, TerrainPolicy> terrainByBinding;
    private final Map<DefinitionKey.InventionId, InventionDefinition> inventionsById;
    private final Map<DefinitionKey.RecipeId, ManufacturingRecipe> recipesById;
    private final Map<DefinitionKey.InventionId, ManufacturingRecipe> recipesByInvention;
    private final Map<DefinitionKey.FacilityTypeId, FacilityTypeDefinition> facilitiesById;
    private final Map<DefinitionKey.InventionId, FacilityTypeDefinition> facilitiesByRequiredInvention;
    private final Map<DefinitionKey.FactionId, FactionDefinition> factionsById;
    private final Map<BodyRef.Planet, List<BodyRef>> moonsByPlanet;

    private DefinitionCatalogue(Builder builder) {
        this.systems = List.copyOf(builder.systems);
        this.bodies = List.copyOf(builder.bodies);
        this.surfaceProfiles = List.copyOf(builder.surfaceProfiles);
        this.terrainPolicies = List.copyOf(builder.terrainPolicies);
        this.inventions = List.copyOf(builder.inventions);
        this.recipes = List.copyOf(builder.recipes);
        this.facilityTypes = List.copyOf(builder.facilityTypes);
        this.factions = List.copyOf(builder.factions);
        this.spaceClasses = List.copyOf(builder.spaceClasses);
        this.groundClasses = List.copyOf(builder.groundClasses);
        this.semanticFingerprint = validateFingerprint(builder.semanticFingerprint);

        this.systemsById = indexBy(this.systems, SystemDefinition::id);
        this.bodiesById = indexBy(this.bodies, BodyDefinition::id);
        this.bodiesByRef = indexBy(this.bodies, BodyDefinition::location);
        this.profilesById = indexBy(this.surfaceProfiles, SurfaceProfileDefinition::id);
        this.terrainByBinding = indexBy(this.terrainPolicies, TerrainPolicy::binding);
        this.inventionsById = indexBy(this.inventions, InventionDefinition::id);
        this.recipesById = indexBy(this.recipes, ManufacturingRecipe::id);
        this.recipesByInvention = indexBy(this.recipes, ManufacturingRecipe::invention);
        this.facilitiesById = indexBy(this.facilityTypes, FacilityTypeDefinition::id);
        this.facilitiesByRequiredInvention = indexFacilitiesByInvention(this.facilityTypes);
        this.factionsById = indexBy(this.factions, FactionDefinition::id);
        this.moonsByPlanet = indexMoonsByPlanet(this.bodies);

        validateCrossReferences();
    }

    /** Creates a builder validating all definition collections, cross-references, and fingerprint before build. */
    public static Builder builder() {
        return new Builder();
    }

    /** Returns the stable assembly identifier for this standard catalogue set. */
    public String catalogueSetId() {
        return CATALOGUE_SET_ID;
    }

    /**
     * Returns the 64-character lowercase SHA-256 semantic compatibility fingerprint covering all admitted definitions
     * and behaviourally significant ordering.
     */
    public String semanticFingerprint() {
        return semanticFingerprint;
    }

    /** Returns all systems in canonical visit order. */
    public List<SystemDefinition> systems() {
        return systems;
    }

    /** Returns all celestial bodies in canonical DFS visit order. */
    public List<BodyDefinition> bodies() {
        return bodies;
    }

    /** Returns all surface profiles in canonical code order. */
    public List<SurfaceProfileDefinition> surfaceProfiles() {
        return surfaceProfiles;
    }

    /** Returns all terrain blocking policies in binding order. */
    public List<TerrainPolicy> terrainPolicies() {
        return terrainPolicies;
    }

    /** Returns all technology inventions in canonical research visit order. */
    public List<InventionDefinition> inventions() {
        return inventions;
    }

    /** Returns all producible manufacturing recipes in canonical invention order. */
    public List<ManufacturingRecipe> recipes() {
        return recipes;
    }

    /** Returns all facility types in canonical visit order. */
    public List<FacilityTypeDefinition> facilityTypes() {
        return facilityTypes;
    }

    /** Returns all foreign factions in canonical diplomacy visit order. */
    public List<FactionDefinition> factions() {
        return factions;
    }

    /** Returns the four canonical space military unit classes in visit order. */
    public List<UnitClass> spaceClasses() {
        return spaceClasses;
    }

    /** Returns the four canonical ground military unit classes in visit order. */
    public List<UnitClass> groundClasses() {
        return groundClasses;
    }

    public SystemDefinition system(DefinitionKey.SystemId id) {
        return requireFound(systemsById.get(Objects.requireNonNull(id, "id")), "Unknown system: " + id.value());
    }

    public BodyDefinition body(DefinitionKey.BodyId id) {
        return requireFound(bodiesById.get(Objects.requireNonNull(id, "id")), "Unknown body: " + id.value());
    }

    public BodyDefinition bodyByRef(BodyRef ref) {
        return requireFound(bodiesByRef.get(Objects.requireNonNull(ref, "ref")), "Unknown body coordinate: " + ref);
    }

    /** Parses a canonical derived tagged body key ({@code amnesty.p5} or {@code amnesty.p5.m1}) and resolves it. */
    public BodyDefinition bodyByTaggedKey(String taggedKey) {
        return bodyByRef(BodyRef.parseTaggedKey(taggedKey));
    }

    /** Returns the moons orbiting {@code planet} in canonical DFS catalogue order, or an empty list when none exist. */
    public List<BodyRef> moonsOf(BodyRef.Planet planet) {
        return moonsByPlanet.getOrDefault(Objects.requireNonNull(planet, "planet"), List.of());
    }

    public SurfaceProfileDefinition surfaceProfile(DefinitionKey.SurfaceProfileId id) {
        return requireFound(
                profilesById.get(Objects.requireNonNull(id, "id")), "Unknown surface profile: " + id.value());
    }

    public TerrainPolicy terrainPolicy(int binding) {
        return requireFound(terrainByBinding.get(binding), "Unknown terrain binding: " + binding);
    }

    /** Returns the output multiplier for placing {@code facilityType} on {@code surfaceProfile}, or {@code 0}. */
    public int surfaceOutputFactor(
            DefinitionKey.SurfaceProfileId surfaceProfile, DefinitionKey.FacilityTypeId facilityType) {
        facilityType(facilityType);
        return surfaceProfile(surfaceProfile).facilityOutputFactor(facilityType);
    }

    public InventionDefinition invention(DefinitionKey.InventionId id) {
        return requireFound(inventionsById.get(Objects.requireNonNull(id, "id")), "Unknown invention: " + id.value());
    }

    public ManufacturingRecipe recipe(DefinitionKey.RecipeId id) {
        return requireFound(recipesById.get(Objects.requireNonNull(id, "id")), "Unknown recipe: " + id.value());
    }

    /** Returns the manufacturing recipe associated with {@code inventionId}, or empty for knowledge-only inventions. */
    public Optional<ManufacturingRecipe> recipeForInvention(DefinitionKey.InventionId inventionId) {
        invention(inventionId);
        return Optional.ofNullable(recipesByInvention.get(inventionId));
    }

    public FacilityTypeDefinition facilityType(DefinitionKey.FacilityTypeId id) {
        return requireFound(
                facilitiesById.get(Objects.requireNonNull(id, "id")), "Unknown facility type: " + id.value());
    }

    /** Returns the facility type unlocked directly by {@code inventionId}, or empty when none is unlocked. */
    public Optional<FacilityTypeDefinition> facilityUnlockedBy(DefinitionKey.InventionId inventionId) {
        invention(inventionId);
        return Optional.ofNullable(facilitiesByRequiredInvention.get(inventionId));
    }

    public FactionDefinition faction(DefinitionKey.FactionId id) {
        return requireFound(factionsById.get(Objects.requireNonNull(id, "id")), "Unknown faction: " + id.value());
    }

    private void validateCrossReferences() {
        for (var sys : systems) {
            for (var planet : sys.planets()) {
                if (!bodiesByRef.containsKey(planet)) {
                    throw new IllegalArgumentException(
                            "System " + sys.id().value() + " planet missing from bodies: " + planet.taggedKey());
                }
            }
        }
        for (var body : bodies) {
            if (!systemsById.containsKey(body.location().system())) {
                throw new IllegalArgumentException("Body " + body.id().value() + " references unknown system: "
                        + body.location().system().value());
            }
            if (!profilesById.containsKey(body.surfaceProfile())) {
                throw new IllegalArgumentException("Body " + body.id().value() + " references unknown surfaceProfile: "
                        + body.surfaceProfile().value());
            }
            body.parentRef().ifPresent(parentRef -> {
                if (!bodiesByRef.containsKey(parentRef)) {
                    throw new IllegalArgumentException(
                            "Moon " + body.id().value() + " missing parent planet " + parentRef.taggedKey());
                }
            });
            switch (body.location()) {
                case BodyRef.Planet planet -> {
                    if (!systemsById.get(planet.system()).planets().contains(planet)) {
                        throw new IllegalArgumentException("Planet " + body.id().value() + " is not declared in system "
                                + planet.system().value());
                    }
                }
                case BodyRef.Moon moon -> {
                    if (moon.moon() > 1) {
                        var predecessor = BodyRef.moon(moon.system(), moon.planetOrdinal(), moon.moon() - 1);
                        if (!bodiesByRef.containsKey(predecessor)) {
                            throw new IllegalArgumentException(
                                    "Moon " + body.id().value() + " has non-contiguous ordinal (missing "
                                            + predecessor.taggedKey() + ")");
                        }
                    }
                }
            }
        }
        for (var profile : surfaceProfiles) {
            if (!terrainByBinding.containsKey(profile.terrainBinding())) {
                throw new IllegalArgumentException("Surface profile "
                        + profile.id().value() + " references unknown terrainBinding " + profile.terrainBinding());
            }
            for (var facId : profile.facilityOutputFactors().keySet()) {
                if (!facilitiesById.containsKey(facId)) {
                    throw new IllegalArgumentException("Surface profile "
                            + profile.id().value() + " references unknown facilityType: " + facId.value());
                }
            }
        }
        for (var recipe : recipes) {
            if (!inventionsById.containsKey(recipe.invention())) {
                throw new IllegalArgumentException("Recipe " + recipe.id().value() + " references unknown invention: "
                        + recipe.invention().value());
            }
        }
        for (var facility : facilityTypes) {
            facility.buildPrerequisites().requiredInvention().ifPresent(reqInv -> {
                if (!inventionsById.containsKey(reqInv)) {
                    throw new IllegalArgumentException("Facility "
                            + facility.id().value() + " references unknown requiredInvention: " + reqInv.value());
                }
            });
            for (var reqFac : facility.buildPrerequisites().requiredFacilities()) {
                if (reqFac.equals(facility.id())) {
                    throw new IllegalArgumentException(
                            "Facility " + facility.id().value() + " cannot require itself");
                }
                if (!facilitiesById.containsKey(reqFac)) {
                    throw new IllegalArgumentException("Facility "
                            + facility.id().value() + " references unknown requiredFacility: " + reqFac.value());
                }
            }
        }
        validateUnitClassList(spaceClasses, UnitClass.Domain.SPACE, "spaceClasses");
        validateUnitClassList(groundClasses, UnitClass.Domain.GROUND, "groundClasses");
    }

    private static void validateUnitClassList(List<UnitClass> classes, UnitClass.Domain expectedDomain, String label) {
        var seen = EnumSet.noneOf(UnitClass.class);
        for (var unitClass : classes) {
            if (unitClass.domain() != expectedDomain) {
                throw new IllegalArgumentException(
                        label + " contains class outside " + expectedDomain + ": " + unitClass.key());
            }
            if (!seen.add(unitClass)) {
                throw new IllegalArgumentException(label + " contains duplicate class: " + unitClass.key());
            }
        }
    }

    private static String validateFingerprint(String fingerprint) {
        Objects.requireNonNull(fingerprint, "semanticFingerprint");
        if (!SHA256_HEX_PATTERN.matcher(fingerprint).matches()) {
            throw new IllegalArgumentException(
                    "semanticFingerprint must be 64 lowercase hexadecimal digits: '" + fingerprint + "'");
        }
        return fingerprint;
    }

    private static Map<BodyRef.Planet, List<BodyRef>> indexMoonsByPlanet(List<BodyDefinition> bodies) {
        var grouped = new LinkedHashMap<BodyRef.Planet, List<BodyRef>>();
        for (BodyDefinition body : bodies) {
            if (body.location() instanceof BodyRef.Moon moon) {
                var planet = BodyRef.planet(moon.system(), moon.planetOrdinal());
                grouped.computeIfAbsent(planet, _ -> new ArrayList<>()).add(moon);
            }
        }
        var immutable = new LinkedHashMap<BodyRef.Planet, List<BodyRef>>(grouped.size());
        grouped.forEach((planet, moons) -> immutable.put(planet, List.copyOf(moons)));
        return Map.copyOf(immutable);
    }

    private static Map<DefinitionKey.InventionId, FacilityTypeDefinition> indexFacilitiesByInvention(
            List<FacilityTypeDefinition> facilities) {
        var map = new LinkedHashMap<DefinitionKey.InventionId, FacilityTypeDefinition>();
        for (var facility : facilities) {
            facility.buildPrerequisites().requiredInvention().ifPresent(invId -> {
                if (map.putIfAbsent(invId, facility) != null) {
                    throw new IllegalArgumentException("Duplicate facility unlocked by invention: " + invId.value());
                }
            });
        }
        return Collections.unmodifiableMap(map);
    }

    private static <K, V> Map<K, V> indexBy(List<V> items, Function<V, K> keyFn) {
        var map = new LinkedHashMap<K, V>(items.size());
        for (var item : items) {
            K key = keyFn.apply(item);
            if (map.putIfAbsent(key, item) != null) {
                throw new IllegalArgumentException("Duplicate key in catalogue: " + key);
            }
        }
        return Collections.unmodifiableMap(map);
    }

    private static <T> T requireFound(T value, String errorMessage) {
        if (value == null) {
            throw new IllegalArgumentException(errorMessage);
        }
        return value;
    }

    /** Builder validating closed-world definition lists, cross-references, and fingerprint before construction. */
    public static final class Builder {
        private List<SystemDefinition> systems = List.of();
        private List<BodyDefinition> bodies = List.of();
        private List<SurfaceProfileDefinition> surfaceProfiles = List.of();
        private List<TerrainPolicy> terrainPolicies = List.of();
        private List<InventionDefinition> inventions = List.of();
        private List<ManufacturingRecipe> recipes = List.of();
        private List<FacilityTypeDefinition> facilityTypes = List.of();
        private List<FactionDefinition> factions = List.of();
        private List<UnitClass> spaceClasses = List.of();
        private List<UnitClass> groundClasses = List.of();
        private String semanticFingerprint;

        public Builder systems(List<SystemDefinition> systems) {
            this.systems = Objects.requireNonNull(systems, "systems");
            return this;
        }

        public Builder bodies(List<BodyDefinition> bodies) {
            this.bodies = Objects.requireNonNull(bodies, "bodies");
            return this;
        }

        public Builder surfaceProfiles(List<SurfaceProfileDefinition> surfaceProfiles) {
            this.surfaceProfiles = Objects.requireNonNull(surfaceProfiles, "surfaceProfiles");
            return this;
        }

        public Builder terrainPolicies(List<TerrainPolicy> terrainPolicies) {
            this.terrainPolicies = Objects.requireNonNull(terrainPolicies, "terrainPolicies");
            return this;
        }

        public Builder inventions(List<InventionDefinition> inventions) {
            this.inventions = Objects.requireNonNull(inventions, "inventions");
            return this;
        }

        public Builder recipes(List<ManufacturingRecipe> recipes) {
            this.recipes = Objects.requireNonNull(recipes, "recipes");
            return this;
        }

        public Builder facilityTypes(List<FacilityTypeDefinition> facilityTypes) {
            this.facilityTypes = Objects.requireNonNull(facilityTypes, "facilityTypes");
            return this;
        }

        public Builder factions(List<FactionDefinition> factions) {
            this.factions = Objects.requireNonNull(factions, "factions");
            return this;
        }

        public Builder spaceClasses(List<UnitClass> spaceClasses) {
            this.spaceClasses = Objects.requireNonNull(spaceClasses, "spaceClasses");
            return this;
        }

        public Builder groundClasses(List<UnitClass> groundClasses) {
            this.groundClasses = Objects.requireNonNull(groundClasses, "groundClasses");
            return this;
        }

        public Builder semanticFingerprint(String semanticFingerprint) {
            this.semanticFingerprint = Objects.requireNonNull(semanticFingerprint, "semanticFingerprint");
            return this;
        }

        /** Validates invariants and builds an immutable {@link DefinitionCatalogue}. */
        public DefinitionCatalogue build() {
            return new DefinitionCatalogue(this);
        }
    }
}
