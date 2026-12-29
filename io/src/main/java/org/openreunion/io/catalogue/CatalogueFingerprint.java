package org.openreunion.io.catalogue;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey;
import org.openreunion.definitions.facilities.FacilityEffect;
import org.openreunion.definitions.facilities.FacilityTypeDefinition;
import org.openreunion.definitions.forces.FactionDefinition;
import org.openreunion.definitions.manufacturing.ManufacturingRecipe;
import org.openreunion.definitions.technology.InventionDefinition;
import org.openreunion.definitions.universe.BodyDefinition;
import org.openreunion.definitions.universe.SurfaceProfileDefinition;
import org.openreunion.definitions.universe.SystemDefinition;
import org.openreunion.definitions.universe.TerrainPolicy;
import org.openreunion.io.json.CanonicalJson;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.OreKind;
import org.openreunion.model.ResearchDiscipline;
import org.openreunion.model.UnitClass;

/**
 * Computes the deterministic SHA-256 semantic compatibility fingerprint of a validated catalogue using plain Java
 * snapshot DTOs and {@link CanonicalJson}.
 */
final class CatalogueFingerprint {
    private CatalogueFingerprint() {}

    static String compute(
            List<SystemDefinition> systems,
            List<BodyDefinition> bodies,
            List<SurfaceProfileDefinition> surfaceProfiles,
            List<TerrainPolicy> terrainPolicies,
            List<InventionDefinition> inventions,
            List<ManufacturingRecipe> recipes,
            List<FacilityTypeDefinition> facilityTypes,
            List<FactionDefinition> factions,
            List<UnitClass> spaceClasses,
            List<UnitClass> groundClasses) {
        var systemSnapshots = systems.stream()
                .map(sys -> new SystemSnapshot(
                        sys.id().value(),
                        sys.planets().stream().map(p -> p.toBodyId().value()).toList()))
                .toList();

        var bodySnapshots = bodies.stream()
                .map(body -> new BodySnapshot(
                        new LocationSnapshot(
                                body.location().system().value(),
                                body.location().planetOrdinal(),
                                body.location().moonOrdinal().isPresent()
                                        ? body.location().moonOrdinal().getAsInt()
                                        : null),
                        body.surfaceProfile().value(),
                        new MapBindingSnapshot(
                                body.mapBinding().role(),
                                body.mapBinding().surfaceCode(),
                                body.mapBinding().variant()),
                        canonicalOres(body.oreRichness())))
                .toList();

        var profileSnapshots = surfaceProfiles.stream()
                .map(profile -> {
                    var factors = new LinkedHashMap<String, Integer>(
                            profile.facilityOutputFactors().size());
                    for (var entry : profile.facilityOutputFactors().entrySet()) {
                        factors.put(entry.getKey().value(), entry.getValue());
                    }
                    return new SurfaceProfileSnapshot(
                            profile.id().value(),
                            profile.surfaceCode(),
                            profile.classification().key(),
                            profile.colonisable(),
                            profile.terrainBinding(),
                            factors);
                })
                .toList();

        var terrainSnapshots = terrainPolicies.stream()
                .map(policy -> {
                    var tiles = new ArrayList<Boolean>(TerrainPolicy.TILE_COUNT);
                    for (boolean blocked : policy.blockedTable()) {
                        tiles.add(blocked);
                    }
                    return new TerrainPolicySnapshot(policy.binding(), tiles);
                })
                .toList();

        var inventionSnapshots = inventions.stream()
                .map(inv -> new InventionSnapshot(
                        inv.id().value(),
                        new ResearchSnapshot(
                                inv.research().baseTime(),
                                canonicalSkills(inv.research().requiredSkills()))))
                .toList();

        var recipeSnapshots = recipes.stream()
                .map(recipe -> new RecipeSnapshot(
                        recipe.id().value(),
                        recipe.item().value(),
                        recipe.invention().value(),
                        recipe.price(),
                        recipe.workPerPiece(),
                        canonicalOres(recipe.ores()),
                        recipe.buildSite().key()))
                .toList();

        var facilitySnapshots = facilityTypes.stream()
                .map(ft -> new FacilityTypeSnapshot(
                        ft.id().value(),
                        ft.category().key(),
                        new PrerequisitesSnapshot(
                                ft.buildPrerequisites()
                                        .requiredInvention()
                                        .map(DefinitionKey.InventionId::value)
                                        .orElse(null),
                                ft.buildPrerequisites().requiredBuilderRank(),
                                ft.buildPrerequisites().requiredFacilities().stream()
                                        .map(DefinitionKey.FacilityTypeId::value)
                                        .sorted()
                                        .toList()),
                        new FootprintSnapshot(
                                ft.footprint().columns(), ft.footprint().rows()),
                        ft.workerDemand(),
                        ft.energyDemand(),
                        ft.cost(),
                        ft.powerPriority(),
                        ft.constructionDrawBound(),
                        ft.effects().stream()
                                .sorted(Comparator.comparing(FacilityEffect::kind))
                                .map(CatalogueFingerprint::effectSnapshot)
                                .toList(),
                        ft.displayOutput().isPresent() ? ft.displayOutput().getAsInt() : null))
                .toList();

        var factionSnapshots =
                factions.stream().map(f -> new FactionSnapshot(f.id().value())).toList();
        var spaceKeys = spaceClasses.stream().map(UnitClass::key).toList();
        var groundKeys = groundClasses.stream().map(UnitClass::key).toList();

        var root = new CatalogueSnapshot(
                DefinitionCatalogue.CATALOGUE_SET_ID,
                systemSnapshots,
                bodySnapshots,
                profileSnapshots,
                terrainSnapshots,
                inventionSnapshots,
                recipeSnapshots,
                facilitySnapshots,
                factionSnapshots,
                spaceKeys,
                groundKeys);
        return CanonicalJson.sha256Hex(root);
    }

    private static Map<String, Integer> canonicalOres(OreAmounts ores) {
        var map = new LinkedHashMap<String, Integer>(OreKind.values().length);
        for (var kind : OreKind.values()) {
            map.put(kind.key(), ores.get(kind));
        }
        return map;
    }

    private static Map<String, Integer> canonicalSkills(DisciplineLevels skills) {
        var map = new LinkedHashMap<String, Integer>(ResearchDiscipline.values().length);
        for (var discipline : ResearchDiscipline.values()) {
            map.put(discipline.key(), skills.get(discipline));
        }
        return map;
    }

    private static EffectSnapshot effectSnapshot(FacilityEffect effect) {
        return switch (effect) {
            case FacilityEffect.PowerGeneration(int output) -> new EffectSnapshot(effect.kind(), output, null, null);
            case FacilityEffect.OreStorage(int capacityThousands) ->
                new EffectSnapshot(effect.kind(), null, capacityThousands, null);
            case FacilityEffect.ConstructionOutput(int baseOutput) ->
                new EffectSnapshot(effect.kind(), null, null, baseOutput);
        };
    }

    record CatalogueSnapshot(
            String catalogueSetId,
            List<SystemSnapshot> systems,
            List<BodySnapshot> bodies,
            List<SurfaceProfileSnapshot> surfaceProfiles,
            List<TerrainPolicySnapshot> terrainPolicies,
            List<InventionSnapshot> inventions,
            List<RecipeSnapshot> recipes,
            List<FacilityTypeSnapshot> facilityTypes,
            List<FactionSnapshot> factions,
            List<String> spaceClasses,
            List<String> groundClasses) {}

    record SystemSnapshot(String id, List<String> planets) {}

    record BodySnapshot(
            LocationSnapshot location,
            String surfaceProfile,
            MapBindingSnapshot mapBinding,
            Map<String, Integer> oreRichness) {}

    record LocationSnapshot(String system, int planet, Integer moon) {}

    record MapBindingSnapshot(String role, int surfaceCode, int variant) {}

    record SurfaceProfileSnapshot(
            String id,
            int surfaceCode,
            String classification,
            boolean colonisable,
            int terrainBinding,
            Map<String, Integer> facilityOutputFactors) {}

    record TerrainPolicySnapshot(int binding, List<Boolean> blockedTiles) {}

    record InventionSnapshot(String id, ResearchSnapshot research) {}

    record ResearchSnapshot(int baseTime, Map<String, Integer> requiredSkills) {}

    record RecipeSnapshot(
            String id,
            String item,
            String invention,
            int price,
            int workPerPiece,
            Map<String, Integer> ores,
            String buildSite) {}

    record FacilityTypeSnapshot(
            String id,
            String category,
            PrerequisitesSnapshot buildPrerequisites,
            FootprintSnapshot footprint,
            int workerDemand,
            int energyDemand,
            int cost,
            int powerPriority,
            int constructionDrawBound,
            List<EffectSnapshot> effects,
            Integer displayOutput) {}

    record PrerequisitesSnapshot(String requiredInvention, int requiredBuilderRank, List<String> requiredFacilities) {}

    record FootprintSnapshot(int columns, int rows) {}

    record EffectSnapshot(String kind, Integer output, Integer capacityThousands, Integer baseOutput) {}

    record FactionSnapshot(String id) {}
}
