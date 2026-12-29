package org.openreunion.io.catalogue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey;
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
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.json.StrictJsonException;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.UnitClass;

/**
 * Loads and validates the closed-schema definition catalogues from UTF-8 JSON documents.
 *
 * <p>Executes a two-stage pipeline across six domain-separated documents ({@code catalogue.universe},
 * {@code catalogue.surfaces}, {@code catalogue.technology}, {@code catalogue.manufacturing},
 * {@code catalogue.facilities}, and {@code catalogue.forces}) at {@code schemaVersion: 1}: strict bounded JSON decoding
 * into package-private wire DTOs followed by domain key typing, enum resolution, semantic, topological, and cross-file
 * validation.
 */
public final class DefinitionCatalogueLoader {
    private static final String RESOURCE_BASE = "/org/openreunion/catalogue/";
    private static final int EXPECTED_SCHEMA_VERSION = 1;
    private static final int EXPECTED_SURFACE_PROFILE_COUNT = 11;

    private DefinitionCatalogueLoader() {}

    /** Loads and validates the bundled default definition catalogues from classpath resources. */
    public static DefinitionCatalogue loadDefault() {
        return load(
                readClasspathResourceBytes("universe.json"),
                readClasspathResourceBytes("surfaces.json"),
                readClasspathResourceBytes("technology.json"),
                readClasspathResourceBytes("manufacturing.json"),
                readClasspathResourceBytes("facilities.json"),
                readClasspathResourceBytes("forces.json"));
    }

    /** Parses and validates a complete set of six closed-schema JSON catalogue documents from UTF-8 strings. */
    public static DefinitionCatalogue load(
            String universeJson,
            String surfacesJson,
            String technologyJson,
            String manufacturingJson,
            String facilitiesJson,
            String forcesJson) {
        Objects.requireNonNull(universeJson, "universeJson");
        Objects.requireNonNull(surfacesJson, "surfacesJson");
        Objects.requireNonNull(technologyJson, "technologyJson");
        Objects.requireNonNull(manufacturingJson, "manufacturingJson");
        Objects.requireNonNull(facilitiesJson, "facilitiesJson");
        Objects.requireNonNull(forcesJson, "forcesJson");

        return buildFromDocs(
                decodeDocument(technologyJson, "technology", "catalogue.technology", TechnologyDoc.class),
                decodeDocument(manufacturingJson, "manufacturing", "catalogue.manufacturing", ManufacturingDoc.class),
                decodeDocument(facilitiesJson, "facilities", "catalogue.facilities", FacilitiesDoc.class),
                decodeDocument(surfacesJson, "surfaces", "catalogue.surfaces", SurfacesDoc.class),
                decodeDocument(universeJson, "universe", "catalogue.universe", UniverseDoc.class),
                decodeDocument(forcesJson, "forces", "catalogue.forces", ForcesDoc.class));
    }

    /** Parses and validates a complete set of six closed-schema JSON catalogue documents from raw UTF-8 bytes. */
    public static DefinitionCatalogue load(
            byte[] universeJson,
            byte[] surfacesJson,
            byte[] technologyJson,
            byte[] manufacturingJson,
            byte[] facilitiesJson,
            byte[] forcesJson) {
        Objects.requireNonNull(universeJson, "universeJson");
        Objects.requireNonNull(surfacesJson, "surfacesJson");
        Objects.requireNonNull(technologyJson, "technologyJson");
        Objects.requireNonNull(manufacturingJson, "manufacturingJson");
        Objects.requireNonNull(facilitiesJson, "facilitiesJson");
        Objects.requireNonNull(forcesJson, "forcesJson");

        return buildFromDocs(
                decodeDocumentBytes(technologyJson, "technology", "catalogue.technology", TechnologyDoc.class),
                decodeDocumentBytes(
                        manufacturingJson, "manufacturing", "catalogue.manufacturing", ManufacturingDoc.class),
                decodeDocumentBytes(facilitiesJson, "facilities", "catalogue.facilities", FacilitiesDoc.class),
                decodeDocumentBytes(surfacesJson, "surfaces", "catalogue.surfaces", SurfacesDoc.class),
                decodeDocumentBytes(universeJson, "universe", "catalogue.universe", UniverseDoc.class),
                decodeDocumentBytes(forcesJson, "forces", "catalogue.forces", ForcesDoc.class));
    }

    private static DefinitionCatalogue buildFromDocs(
            TechnologyDoc techDoc,
            ManufacturingDoc mfgDoc,
            FacilitiesDoc facDoc,
            SurfacesDoc surfDoc,
            UniverseDoc univDoc,
            ForcesDoc forcesDoc) {
        try {
            var inventions = validateInventions(techDoc);
            var inventionIds = collectInventionIds(inventions);
            var recipes = validateRecipes(mfgDoc, inventionIds);
            var facilityTypes = validateFacilities(facDoc, inventionIds);
            var facilityIds = collectFacilityIds(facilityTypes);
            var terrainPolicies = validateTerrainPolicies(surfDoc);
            var terrainBindings = collectTerrainBindings(terrainPolicies);
            var surfaceProfiles = validateSurfaceProfiles(surfDoc, terrainBindings, facilityIds);
            var profilesById = indexProfilesById(surfaceProfiles);
            var universe = validateUniverse(univDoc, profilesById);
            var factions = validateFactions(forcesDoc);
            var spaceClasses = validateUnitClasses(forcesDoc.spaceClasses(), UnitClass.Domain.SPACE, "spaceClasses");
            var groundClasses =
                    validateUnitClasses(forcesDoc.groundClasses(), UnitClass.Domain.GROUND, "groundClasses");
            String fingerprint = CatalogueFingerprint.compute(
                    universe.systems(),
                    universe.bodies(),
                    surfaceProfiles,
                    terrainPolicies,
                    inventions,
                    recipes,
                    facilityTypes,
                    factions,
                    spaceClasses,
                    groundClasses);

            return DefinitionCatalogue.builder()
                    .systems(universe.systems())
                    .bodies(universe.bodies())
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
        } catch (CatalogueValidationException ex) {
            throw ex;
        } catch (IllegalArgumentException | IllegalStateException ex) {
            throw new CatalogueValidationException(ex.getMessage(), ex);
        }
    }

    private static byte[] readClasspathResourceBytes(String name) {
        String resourcePath = RESOURCE_BASE + name;
        try (var stream = DefinitionCatalogueLoader.class.getResourceAsStream(resourcePath)) {
            if (stream == null) {
                throw new CatalogueValidationException("Missing catalogue resource: " + resourcePath);
            }
            return stream.readAllBytes();
        } catch (IOException ex) {
            throw new CatalogueValidationException("Failed to read catalogue resource: " + resourcePath, ex);
        }
    }

    private static <T extends CatalogueEnvelope> T decodeDocument(
            String json, String docName, String expectedId, Class<T> dtoType) {
        T doc;
        try {
            doc = StrictJson.readStrict(json, dtoType, JsonBudget.CATALOGUE, NullPolicy.FORBID_ALL);
        } catch (StrictJsonException ex) {
            throw new CatalogueValidationException("Malformed JSON in " + docName + ": " + ex.getMessage(), ex);
        }
        return validateEnvelope(doc, docName, expectedId);
    }

    private static <T extends CatalogueEnvelope> T decodeDocumentBytes(
            byte[] jsonBytes, String docName, String expectedId, Class<T> dtoType) {
        T doc;
        try {
            doc = StrictJson.readStrict(jsonBytes, dtoType, JsonBudget.CATALOGUE, NullPolicy.FORBID_ALL);
        } catch (StrictJsonException ex) {
            throw new CatalogueValidationException("Malformed JSON in " + docName + ": " + ex.getMessage(), ex);
        }
        return validateEnvelope(doc, docName, expectedId);
    }

    private static <T extends CatalogueEnvelope> T validateEnvelope(T doc, String docName, String expectedId) {
        if (doc.schemaVersion() == null) {
            throw new CatalogueValidationException(docName + " is missing required property 'schemaVersion'");
        }
        if (doc.schemaVersion() != EXPECTED_SCHEMA_VERSION) {
            throw new CatalogueValidationException(docName + " unsupported schemaVersion: " + doc.schemaVersion());
        }
        if (doc.id() == null) {
            throw new CatalogueValidationException(docName + " is missing required property 'id'");
        }
        if (!expectedId.equals(doc.id())) {
            throw new CatalogueValidationException(
                    docName + " unexpected id '" + doc.id() + "' (expected '" + expectedId + "')");
        }
        return doc;
    }

    private static List<InventionDefinition> validateInventions(TechnologyDoc doc) {
        var dtos = requireNonEmptyList(doc.inventions(), "technology.inventions");
        var inventions = new ArrayList<InventionDefinition>(dtos.size());
        var seenIds = new HashSet<DefinitionKey.InventionId>(dtos.size());
        for (int i = 0; i < dtos.size(); i++) {
            String context = "inventions[" + i + "]";
            var dto = dtos.get(i);
            var id = new DefinitionKey.InventionId(requireField(dto.id(), context + ".id"));
            if (!seenIds.add(id)) {
                throw new CatalogueValidationException("Duplicate invention id: " + id.value());
            }
            var research = requireField(dto.research(), context + ".research");
            int baseTime = requireField(research.baseTime(), context + ".research.baseTime");
            var skills = parseDisciplineLevels(research.requiredSkills(), context + ".research.requiredSkills");
            inventions.add(new InventionDefinition(id, new ResearchRequirement(baseTime, skills)));
        }
        return inventions;
    }

    private static Set<DefinitionKey.InventionId> collectInventionIds(List<InventionDefinition> inventions) {
        var ids = new HashSet<DefinitionKey.InventionId>(inventions.size());
        for (var inv : inventions) {
            ids.add(inv.id());
        }
        return ids;
    }

    private static List<ManufacturingRecipe> validateRecipes(
            ManufacturingDoc doc, Set<DefinitionKey.InventionId> validInventions) {
        var dtos = requireField(doc.recipes(), "manufacturing.recipes");
        var recipes = new ArrayList<ManufacturingRecipe>(dtos.size());
        var seenIds = new HashSet<DefinitionKey.RecipeId>(dtos.size());
        var seenItems = new HashSet<DefinitionKey.ItemId>(dtos.size());
        var seenInventions = new HashSet<DefinitionKey.InventionId>(dtos.size());
        for (int i = 0; i < dtos.size(); i++) {
            String context = "recipes[" + i + "]";
            var dto = dtos.get(i);
            var id = new DefinitionKey.RecipeId(requireField(dto.id(), context + ".id"));
            var item = new DefinitionKey.ItemId(requireField(dto.item(), context + ".item"));
            var invention = new DefinitionKey.InventionId(requireField(dto.invention(), context + ".invention"));
            if (!validInventions.contains(invention)) {
                throw new CatalogueValidationException(context + " references unknown invention: " + invention.value());
            }
            if (!seenIds.add(id)) {
                throw new CatalogueValidationException("Duplicate recipe id: " + id.value());
            }
            if (!seenItems.add(item)) {
                throw new CatalogueValidationException("Duplicate manufactured item id: " + item.value());
            }
            if (!seenInventions.add(invention)) {
                throw new CatalogueValidationException("Duplicate recipe for invention: " + invention.value());
            }
            int price = requireField(dto.price(), context + ".price");
            int workPerPiece = requireField(dto.workPerPiece(), context + ".workPerPiece");
            var rawOres = requireField(dto.ores(), context + ".ores");
            var ores = parseOreAmounts(rawOres, context + ".ores");
            String buildSiteKey = requireField(dto.buildSite(), context + ".buildSite");
            var buildSite = BuildSite.fromKey(buildSiteKey)
                    .orElseThrow(() -> new CatalogueValidationException("Invalid build site: '" + buildSiteKey + "'"));
            recipes.add(new ManufacturingRecipe(id, item, invention, price, workPerPiece, ores, buildSite));
        }
        return recipes;
    }

    private static List<FacilityTypeDefinition> validateFacilities(
            FacilitiesDoc doc, Set<DefinitionKey.InventionId> validInventions) {
        var dtos = requireNonEmptyList(doc.types(), "facilities.types");
        var declaredIds = new HashSet<DefinitionKey.FacilityTypeId>(dtos.size());
        for (int i = 0; i < dtos.size(); i++) {
            var id = new DefinitionKey.FacilityTypeId(requireField(dtos.get(i).id(), "types[" + i + "].id"));
            if (!declaredIds.add(id)) {
                throw new CatalogueValidationException("Duplicate facility type id: " + id.value());
            }
        }

        var facilities = new ArrayList<FacilityTypeDefinition>(dtos.size());
        var seenUnlockInventions = new HashSet<DefinitionKey.InventionId>();
        for (int i = 0; i < dtos.size(); i++) {
            String context = "types[" + i + "]";
            var dto = dtos.get(i);
            var id = new DefinitionKey.FacilityTypeId(dto.id());
            String categoryKey = requireField(dto.category(), context + ".category");
            var category = FacilityCategory.fromKey(categoryKey)
                    .orElseThrow(
                            () -> new CatalogueValidationException("Invalid facility category: '" + categoryKey + "'"));
            var prereqs = validatePrerequisites(
                    id, dto.buildPrerequisites(), validInventions, declaredIds, seenUnlockInventions, context);
            var footprintDto = requireField(dto.footprint(), context + ".footprint");
            int columns = requireField(footprintDto.columns(), context + ".footprint.columns");
            int rows = requireField(footprintDto.rows(), context + ".footprint.rows");
            var effects = parseEffects(dto.effects(), context + ".effects");

            var builder = FacilityTypeDefinition.builder()
                    .id(id)
                    .category(category)
                    .buildPrerequisites(prereqs)
                    .footprint(new Footprint(columns, rows))
                    .workerDemand(requireField(dto.workerDemand(), context + ".workerDemand"))
                    .energyDemand(requireField(dto.energyDemand(), context + ".energyDemand"))
                    .cost(requireField(dto.cost(), context + ".cost"))
                    .powerPriority(requireField(dto.powerPriority(), context + ".powerPriority"))
                    .constructionDrawBound(
                            requireField(dto.constructionDrawBound(), context + ".constructionDrawBound"))
                    .effects(effects);
            if (dto.displayOutput() != null) {
                builder.displayOutput(dto.displayOutput());
            }
            facilities.add(builder.build());
        }
        return facilities;
    }

    private static List<FacilityEffect> parseEffects(List<EffectDto> rawEffects, String context) {
        if (rawEffects == null || rawEffects.isEmpty()) {
            return List.of();
        }
        var effects = new ArrayList<FacilityEffect>(rawEffects.size());
        for (int i = 0; i < rawEffects.size(); i++) {
            var entry = rawEffects.get(i);
            String entryContext = context + "[" + i + "]";
            String kind = requireField(entry.kind(), entryContext + ".kind");
            switch (kind) {
                case FacilityEffect.PowerGeneration.KIND -> {
                    if (entry.output() == null || entry.capacityThousands() != null || entry.baseOutput() != null) {
                        throw new CatalogueValidationException(
                                "power-generation effect requires only 'kind' and 'output'");
                    }
                    effects.add(new FacilityEffect.PowerGeneration(entry.output()));
                }
                case FacilityEffect.OreStorage.KIND -> {
                    if (entry.capacityThousands() == null || entry.output() != null || entry.baseOutput() != null) {
                        throw new CatalogueValidationException(
                                "ore-storage effect requires only 'kind' and 'capacityThousands'");
                    }
                    effects.add(new FacilityEffect.OreStorage(entry.capacityThousands()));
                }
                case FacilityEffect.ConstructionOutput.KIND -> {
                    if (entry.baseOutput() == null || entry.output() != null || entry.capacityThousands() != null) {
                        throw new CatalogueValidationException(
                                "construction-output effect requires only 'kind' and 'baseOutput'");
                    }
                    effects.add(new FacilityEffect.ConstructionOutput(entry.baseOutput()));
                }
                default -> throw new CatalogueValidationException("Unknown facility effect kind: '" + kind + "'");
            }
        }
        return effects;
    }

    private static BuildPrerequisites validatePrerequisites(
            DefinitionKey.FacilityTypeId ownerId,
            PrerequisitesDto dto,
            Set<DefinitionKey.InventionId> validInventions,
            Set<DefinitionKey.FacilityTypeId> validFacilities,
            Set<DefinitionKey.InventionId> seenUnlockInventions,
            String context) {
        if (dto == null) {
            return BuildPrerequisites.NONE;
        }
        int rank = dto.requiredBuilderRank() != null ? dto.requiredBuilderRank() : 0;
        var reqFacilities = new LinkedHashSet<DefinitionKey.FacilityTypeId>();
        if (dto.requiredFacilities() != null) {
            for (String rawRequired : dto.requiredFacilities()) {
                var required = new DefinitionKey.FacilityTypeId(rawRequired);
                if (required.equals(ownerId)) {
                    throw new CatalogueValidationException(
                            context + " requiredFacilities cannot reference itself: " + required.value());
                }
                if (!validFacilities.contains(required)) {
                    throw new CatalogueValidationException(
                            context + " requiredFacilities references unknown facility: " + required.value());
                }
                if (!reqFacilities.add(required)) {
                    throw new CatalogueValidationException(
                            context + " requiredFacilities has duplicate facility: " + required.value());
                }
            }
        }
        if (dto.requiredInvention() != null) {
            var invId = new DefinitionKey.InventionId(dto.requiredInvention());
            if (!validInventions.contains(invId)) {
                throw new CatalogueValidationException(
                        context + " references unknown requiredInvention: " + invId.value());
            }
            if (!seenUnlockInventions.add(invId)) {
                throw new CatalogueValidationException(
                        "Multiple facilities require the same unlocking invention: " + invId.value());
            }
            return BuildPrerequisites.requiringInvention(invId, rank, reqFacilities);
        }
        return BuildPrerequisites.of(rank, reqFacilities);
    }

    private static Set<DefinitionKey.FacilityTypeId> collectFacilityIds(List<FacilityTypeDefinition> facilities) {
        var ids = new HashSet<DefinitionKey.FacilityTypeId>(facilities.size());
        for (var facility : facilities) {
            ids.add(facility.id());
        }
        return ids;
    }

    private static List<TerrainPolicy> validateTerrainPolicies(SurfacesDoc doc) {
        var dtos = requireNonEmptyList(doc.terrainPolicies(), "surfaces.terrainPolicies");
        var policies = new ArrayList<TerrainPolicy>(dtos.size());
        var seenBindings = new HashSet<Integer>(dtos.size());
        for (int i = 0; i < dtos.size(); i++) {
            String context = "terrainPolicies[" + i + "]";
            var dto = dtos.get(i);
            int binding = requireField(dto.binding(), context + ".binding");
            int expectedBinding = i + 1;
            if (binding != expectedBinding) {
                throw new CatalogueValidationException(
                        context + " binding must be contiguous " + expectedBinding + " but got " + binding);
            }
            if (!seenBindings.add(binding)) {
                throw new CatalogueValidationException("Duplicate terrain binding: " + binding);
            }
            var ranges = requireField(dto.blockedRanges(), context + ".blockedRanges");
            boolean[] blocked = new boolean[TerrainPolicy.TILE_COUNT];
            int previousEnd = -1;
            for (int r = 0; r < ranges.size(); r++) {
                var range = ranges.get(r);
                if (range == null || range.size() != 2) {
                    throw new CatalogueValidationException(
                            context + ".blockedRanges[" + r + "] must be a 2-element integer pair");
                }
                int start = range.get(0);
                int end = range.get(1);
                if (start < 0 || end >= TerrainPolicy.TILE_COUNT || start > end) {
                    throw new CatalogueValidationException(
                            context + ".blockedRanges[" + r + "] out of bounds 0..255: [" + start + "," + end + "]");
                }
                if (start <= previousEnd) {
                    throw new CatalogueValidationException(
                            context + ".blockedRanges[" + r + "] must be strictly ascending and non-overlapping");
                }
                for (int tile = start; tile <= end; tile++) {
                    blocked[tile] = true;
                }
                previousEnd = end;
            }
            policies.add(new TerrainPolicy(binding, blocked));
        }
        return policies;
    }

    private static Set<Integer> collectTerrainBindings(List<TerrainPolicy> policies) {
        var bindings = new HashSet<Integer>(policies.size());
        for (var policy : policies) {
            bindings.add(policy.binding());
        }
        return bindings;
    }

    private static List<SurfaceProfileDefinition> validateSurfaceProfiles(
            SurfacesDoc doc, Set<Integer> validBindings, Set<DefinitionKey.FacilityTypeId> validFacilities) {
        var dtos = requireField(doc.profiles(), "surfaces.profiles");
        if (dtos.size() != EXPECTED_SURFACE_PROFILE_COUNT) {
            throw new CatalogueValidationException(
                    "Expected " + EXPECTED_SURFACE_PROFILE_COUNT + " surface profiles, got " + dtos.size());
        }
        var profiles = new ArrayList<SurfaceProfileDefinition>(dtos.size());
        var seenIds = new HashSet<DefinitionKey.SurfaceProfileId>(dtos.size());
        for (int i = 0; i < dtos.size(); i++) {
            String context = "profiles[" + i + "]";
            var dto = dtos.get(i);
            var id = new DefinitionKey.SurfaceProfileId(requireField(dto.id(), context + ".id"));
            if (!seenIds.add(id)) {
                throw new CatalogueValidationException("Duplicate surface profile id: " + id.value());
            }
            int code = requireField(dto.surfaceCode(), context + ".surfaceCode");
            if (code != i + 1) {
                throw new CatalogueValidationException(
                        context + " surfaceCode must be contiguous " + (i + 1) + " but got " + code);
            }
            String classKey = requireField(dto.classification(), context + ".classification");
            var classification = SurfaceClassification.fromKey(classKey)
                    .orElseThrow(() ->
                            new CatalogueValidationException("Invalid surface classification: '" + classKey + "'"));
            boolean colonisable = requireField(dto.colonisable(), context + ".colonisable");
            int binding = requireField(dto.terrainBinding(), context + ".terrainBinding");
            if (!validBindings.contains(binding)) {
                throw new CatalogueValidationException(context + " references unknown terrainBinding " + binding);
            }
            var factors = new LinkedHashMap<DefinitionKey.FacilityTypeId, Integer>();
            if (dto.facilityOutputFactors() != null) {
                for (var entry : dto.facilityOutputFactors().entrySet()) {
                    var fid = new DefinitionKey.FacilityTypeId(entry.getKey());
                    if (!validFacilities.contains(fid)) {
                        throw new CatalogueValidationException(
                                context + ".facilityOutputFactors references unknown facility: " + fid.value());
                    }
                    int factor = requireField(entry.getValue(), context + ".facilityOutputFactors." + fid.value());
                    if (factor < 1) {
                        throw new CatalogueValidationException(context + ".facilityOutputFactors." + fid.value()
                                + " must be positive (omit forbidden entries): " + factor);
                    }
                    factors.put(fid, factor);
                }
            }
            profiles.add(new SurfaceProfileDefinition(id, code, classification, colonisable, binding, factors));
        }
        return profiles;
    }

    private static Map<DefinitionKey.SurfaceProfileId, SurfaceProfileDefinition> indexProfilesById(
            List<SurfaceProfileDefinition> profiles) {
        var map = new HashMap<DefinitionKey.SurfaceProfileId, SurfaceProfileDefinition>(profiles.size());
        for (var profile : profiles) {
            map.put(profile.id(), profile);
        }
        return map;
    }

    private record ValidatedUniverse(List<SystemDefinition> systems, List<BodyDefinition> bodies) {}

    private static ValidatedUniverse validateUniverse(
            UniverseDoc doc, Map<DefinitionKey.SurfaceProfileId, SurfaceProfileDefinition> profilesById) {
        var systemDtos = requireNonEmptyList(doc.systems(), "universe.systems");
        var systems = new ArrayList<SystemDefinition>(systemDtos.size());
        var bodies = new ArrayList<BodyDefinition>(142);
        var seenSystems = new HashSet<DefinitionKey.SystemId>(systemDtos.size());

        for (int s = 0; s < systemDtos.size(); s++) {
            String sysContext = "systems[" + s + "]";
            var sysDto = systemDtos.get(s);
            var systemId = new DefinitionKey.SystemId(requireField(sysDto.id(), sysContext + ".id"));
            if (!seenSystems.add(systemId)) {
                throw new CatalogueValidationException("Duplicate system id: " + systemId.value());
            }
            var planetDtos = requireNonEmptyList(sysDto.planets(), sysContext + ".planets");
            var planetRefs = new ArrayList<BodyRef.Planet>(planetDtos.size());
            for (int p = 0; p < planetDtos.size(); p++) {
                var planetRef = BodyRef.planet(systemId, p + 1);
                planetRefs.add(planetRef);
                var planetDto = planetDtos.get(p);
                String planetContext = sysContext + ".planets[" + p + "]";
                bodies.add(buildBody(
                        planetRef,
                        planetDto.surfaceProfile(),
                        planetDto.mapVariant(),
                        planetDto.oreRichness(),
                        profilesById,
                        planetContext));
                var moons = planetDto.moons();
                if (moons != null) {
                    for (int m = 0; m < moons.size(); m++) {
                        var moonDto = moons.get(m);
                        var moonRef = BodyRef.moon(systemId, p + 1, m + 1);
                        String moonContext = planetContext + ".moons[" + m + "]";
                        bodies.add(buildBody(
                                moonRef,
                                moonDto.surfaceProfile(),
                                moonDto.mapVariant(),
                                moonDto.oreRichness(),
                                profilesById,
                                moonContext));
                    }
                }
            }
            systems.add(new SystemDefinition(systemId, planetRefs));
        }
        return new ValidatedUniverse(systems, bodies);
    }

    private static BodyDefinition buildBody(
            BodyRef location,
            String rawSurfaceProfile,
            Integer mapVariant,
            Map<String, Integer> rawOreRichness,
            Map<DefinitionKey.SurfaceProfileId, SurfaceProfileDefinition> profilesById,
            String context) {
        var profileId =
                new DefinitionKey.SurfaceProfileId(requireField(rawSurfaceProfile, context + ".surfaceProfile"));
        var profile = profilesById.get(profileId);
        if (profile == null) {
            throw new CatalogueValidationException(
                    context + " references unknown surfaceProfile: " + profileId.value());
        }
        int variant = requireField(mapVariant, context + ".mapVariant");
        var ores = parseOreAmounts(rawOreRichness, context + ".oreRichness");
        var mapBinding = MapBinding.ofSurface(profile.surfaceCode(), variant);
        return BodyDefinition.builder()
                .location(location)
                .surfaceProfile(profileId)
                .mapBinding(mapBinding)
                .oreRichness(ores)
                .build();
    }

    private static List<FactionDefinition> validateFactions(ForcesDoc doc) {
        var dtos = requireNonEmptyList(doc.factions(), "forces.factions");
        var factions = new ArrayList<FactionDefinition>(dtos.size());
        var seenIds = new HashSet<DefinitionKey.FactionId>(dtos.size());
        for (int i = 0; i < dtos.size(); i++) {
            var id = new DefinitionKey.FactionId(requireField(dtos.get(i).id(), "factions[" + i + "].id"));
            if (!seenIds.add(id)) {
                throw new CatalogueValidationException("Duplicate faction id: " + id.value());
            }
            factions.add(new FactionDefinition(id));
        }
        return factions;
    }

    private static List<UnitClass> validateUnitClasses(
            List<String> rawKeys, UnitClass.Domain expectedDomain, String context) {
        var keys = requireField(rawKeys, "forces." + context);
        var classes = new ArrayList<UnitClass>(keys.size());
        var seen = EnumSet.noneOf(UnitClass.class);
        for (int i = 0; i < keys.size(); i++) {
            String key = keys.get(i);
            var unitClass = UnitClass.fromKey(key)
                    .orElseThrow(() -> new CatalogueValidationException("Invalid unit class: '" + key + "'"));
            if (unitClass.domain() != expectedDomain) {
                throw new CatalogueValidationException(context + "[" + i + "] unit class " + unitClass.key()
                        + " does not belong to " + expectedDomain);
            }
            if (!seen.add(unitClass)) {
                throw new CatalogueValidationException(context + " contains duplicate unit class: " + unitClass.key());
            }
            classes.add(unitClass);
        }
        int expectedCount = 0;
        for (var value : UnitClass.values()) {
            if (value.domain() == expectedDomain) {
                expectedCount++;
            }
        }
        if (classes.size() != expectedCount) {
            throw new CatalogueValidationException(
                    context + " must list all " + expectedCount + " " + expectedDomain + " classes");
        }
        return classes;
    }

    private static OreAmounts parseOreAmounts(Map<String, Integer> raw, String context) {
        if (raw == null || raw.isEmpty()) {
            return OreAmounts.ZERO;
        }
        int detoxin = 0;
        int energon = 0;
        int kremir = 0;
        int lepitium = 0;
        int raenium = 0;
        int texon = 0;
        for (var entry : raw.entrySet()) {
            int amount = requireNonNegative(entry.getValue(), context + "." + entry.getKey());
            switch (entry.getKey()) {
                case "detoxin" -> detoxin = amount;
                case "energon" -> energon = amount;
                case "kremir" -> kremir = amount;
                case "lepitium" -> lepitium = amount;
                case "raenium" -> raenium = amount;
                case "texon" -> texon = amount;
                default ->
                    throw new CatalogueValidationException(context + " has unknown property '" + entry.getKey() + "'");
            }
        }
        return new OreAmounts(detoxin, energon, kremir, lepitium, raenium, texon);
    }

    private static DisciplineLevels parseDisciplineLevels(Map<String, Integer> raw, String context) {
        if (raw == null || raw.isEmpty()) {
            return DisciplineLevels.ZERO;
        }
        int mathematics = 0;
        int physics = 0;
        int electronics = 0;
        int ai = 0;
        for (var entry : raw.entrySet()) {
            int level = requireNonNegative(entry.getValue(), context + "." + entry.getKey());
            switch (entry.getKey()) {
                case "mathematics" -> mathematics = level;
                case "physics" -> physics = level;
                case "electronics" -> electronics = level;
                case "artificialIntelligence" -> ai = level;
                default ->
                    throw new CatalogueValidationException(context + " has unknown property '" + entry.getKey() + "'");
            }
        }
        return new DisciplineLevels(mathematics, physics, electronics, ai);
    }

    private static int requireNonNegative(Integer value, String fieldName) {
        int val = requireField(value, fieldName);
        if (val < 0) {
            throw new CatalogueValidationException(fieldName + " must be non-negative: " + val);
        }
        return val;
    }

    private static <T> T requireField(T value, String fieldName) {
        if (value == null) {
            throw new CatalogueValidationException("Missing required property '" + fieldName + "'");
        }
        return value;
    }

    private static <T> List<T> requireNonEmptyList(List<T> list, String fieldName) {
        if (list == null || list.isEmpty()) {
            throw new CatalogueValidationException(fieldName + " must be a non-empty array");
        }
        return list;
    }

    private sealed interface CatalogueEnvelope
            permits UniverseDoc, SurfacesDoc, TechnologyDoc, ManufacturingDoc, FacilitiesDoc, ForcesDoc {
        Integer schemaVersion();

        String id();
    }

    record UniverseDoc(Integer schemaVersion, String id, List<SystemDto> systems) implements CatalogueEnvelope {}

    record SystemDto(String id, List<PlanetDto> planets) {}

    record PlanetDto(
            String surfaceProfile, Integer mapVariant, Map<String, Integer> oreRichness, List<MoonDto> moons) {}

    record MoonDto(String surfaceProfile, Integer mapVariant, Map<String, Integer> oreRichness) {}

    record SurfacesDoc(
            Integer schemaVersion, String id, List<SurfaceProfileDto> profiles, List<TerrainPolicyDto> terrainPolicies)
            implements CatalogueEnvelope {}

    record SurfaceProfileDto(
            String id,
            Integer surfaceCode,
            String classification,
            Boolean colonisable,
            Integer terrainBinding,
            Map<String, Integer> facilityOutputFactors) {}

    record TerrainPolicyDto(Integer binding, List<List<Integer>> blockedRanges) {}

    record TechnologyDoc(Integer schemaVersion, String id, List<InventionDto> inventions)
            implements CatalogueEnvelope {}

    record InventionDto(String id, ResearchDto research) {}

    record ResearchDto(Integer baseTime, Map<String, Integer> requiredSkills) {}

    record ManufacturingDoc(Integer schemaVersion, String id, List<RecipeDto> recipes) implements CatalogueEnvelope {}

    record RecipeDto(
            String id,
            String item,
            String invention,
            Integer price,
            Integer workPerPiece,
            Map<String, Integer> ores,
            String buildSite) {}

    record FacilitiesDoc(Integer schemaVersion, String id, List<FacilityDto> types) implements CatalogueEnvelope {}

    record FacilityDto(
            String id,
            String category,
            PrerequisitesDto buildPrerequisites,
            FootprintDto footprint,
            Integer workerDemand,
            Integer energyDemand,
            Integer cost,
            Integer powerPriority,
            Integer constructionDrawBound,
            List<EffectDto> effects,
            Integer displayOutput) {}

    record PrerequisitesDto(String requiredInvention, Integer requiredBuilderRank, List<String> requiredFacilities) {}

    record FootprintDto(Integer columns, Integer rows) {}

    record EffectDto(String kind, Integer output, Integer capacityThousands, Integer baseOutput) {}

    record ForcesDoc(
            Integer schemaVersion,
            String id,
            List<FactionDto> factions,
            List<String> spaceClasses,
            List<String> groundClasses)
            implements CatalogueEnvelope {}

    record FactionDto(String id) {}
}
