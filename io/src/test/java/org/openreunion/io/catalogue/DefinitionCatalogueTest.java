package org.openreunion.io.catalogue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey;
import org.openreunion.definitions.facilities.BuildPrerequisites;
import org.openreunion.definitions.facilities.FacilityCategory;
import org.openreunion.definitions.facilities.FacilityEffect;
import org.openreunion.definitions.facilities.FacilityTypeDefinition;
import org.openreunion.definitions.facilities.Footprint;
import org.openreunion.definitions.manufacturing.BuildSite;
import org.openreunion.definitions.manufacturing.ManufacturingRecipe;
import org.openreunion.definitions.technology.ResearchRequirement;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.definitions.universe.MapBinding;
import org.openreunion.definitions.universe.SurfaceClassification;
import org.openreunion.definitions.universe.SurfaceProfileDefinition;
import org.openreunion.definitions.universe.SystemDefinition;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.UnitClass;

class DefinitionCatalogueTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();

    @Test
    @DisplayName(
            "Default closed-world catalogue loads exact system, body, surface, technology, manufacturing, facility, and force counts in order")
    void loadsCanonicalCountsAndOrder() {
        assertThat(CATALOGUE.catalogueSetId()).isEqualTo("catalogue-set.standard");
        assertThat(CATALOGUE.semanticFingerprint()).matches("[0-9a-f]{64}");
        assertThat(CATALOGUE.systems()).hasSize(8);
        assertThat(CATALOGUE.systems())
                .extracting(SystemDefinition::planetCount)
                .containsExactly(7, 5, 5, 3, 3, 7, 2, 8);
        assertThat(CATALOGUE.systems())
                .extracting(s -> s.id().value())
                .containsExactly("amnesty", "phoenix", "mirach", "antares", "orionis", "lyrae", "rigel", "sun");

        assertThat(CATALOGUE.bodies()).hasSize(142);
        assertThat(CATALOGUE.surfaceProfiles()).hasSize(11);
        assertThat(CATALOGUE.terrainPolicies()).hasSize(11);
        assertThat(CATALOGUE.inventions()).hasSize(35);
        assertThat(CATALOGUE.recipes()).hasSize(24);
        assertThat(CATALOGUE.recipes())
                .filteredOn(ManufacturingRecipe::isHomeManufacturable)
                .hasSize(22);
        assertThat(CATALOGUE.recipes())
                .filteredOn(ManufacturingRecipe::requiresSpaceStation)
                .extracting(r -> r.id().value())
                .containsExactly("destroyer", "cruiser");
        assertThat(CATALOGUE.facilityTypes()).hasSize(25);
        assertThat(CATALOGUE.factions()).hasSize(11);
        assertThat(CATALOGUE.factions().getFirst().id()).isEqualTo(new DefinitionKey.FactionId("jaanosian"));
        assertThat(CATALOGUE.factions().getLast().id()).isEqualTo(new DefinitionKey.FactionId("earthling"));
        assertThat(CATALOGUE.spaceClasses())
                .containsExactly(UnitClass.HUNTER, UnitClass.STARFIGHTER, UnitClass.DESTROYER, UnitClass.CRUISER);
        assertThat(CATALOGUE.groundClasses())
                .containsExactly(
                        UnitClass.TROOPER, UnitClass.BATTLE_TANK, UnitClass.AIRCRAFT, UnitClass.MISSILE_LAUNCHER);
    }

    @Test
    @DisplayName(
            "Surface profile 11 remains unclassified, 11 canonical surface slugs hold, tail predicates 240..255 hold, and surface policies own sparse output factors")
    void preservesSurfaceProfileElevenAndSurfaceOwnedOutputFactors() {
        assertThat(CATALOGUE.surfaceProfiles())
                .extracting(p -> p.id().value())
                .containsExactly(
                        "earth-like",
                        "gaseous",
                        "icy",
                        "watery",
                        "tropical",
                        "desert",
                        "swampy",
                        "rocky",
                        "too-hot",
                        "no-atmosphere",
                        "unclassified");
        var bindings = CATALOGUE.surfaceProfiles().stream()
                .map(SurfaceProfileDefinition::terrainBinding)
                .toList();
        assertThat(bindings).containsExactly(1, 8, 2, 7, 10, 3, 9, 5, 4, 6, 11);

        var colonisable = CATALOGUE.surfaceProfiles().stream()
                .filter(SurfaceProfileDefinition::colonisable)
                .map(SurfaceProfileDefinition::surfaceCode)
                .toList();
        assertThat(colonisable).containsExactly(1, 3, 5, 6, 8);

        var profileEleven = CATALOGUE.surfaceProfile(new DefinitionKey.SurfaceProfileId("unclassified"));
        assertThat(profileEleven.classification()).isEqualTo(SurfaceClassification.UNCLASSIFIED);
        assertThat(profileEleven.colonisable()).isFalse();
        assertThat(profileEleven.facilityOutputFactors()).isEmpty();

        var windtrapId = new DefinitionKey.FacilityTypeId("windtrap");
        assertThat(CATALOGUE.surfaceOutputFactor(new DefinitionKey.SurfaceProfileId("earth-like"), windtrapId))
                .isZero();
        assertThat(CATALOGUE.surfaceOutputFactor(new DefinitionKey.SurfaceProfileId("icy"), windtrapId))
                .isEqualTo(1);
        assertThat(CATALOGUE.surfaceOutputFactor(new DefinitionKey.SurfaceProfileId("desert"), windtrapId))
                .isEqualTo(2);

        var bindingOne = CATALOGUE.terrainPolicy(1);
        assertThat(bindingOne.isBlocked(240)).isFalse();
        assertThat(bindingOne.isBlocked(241)).isFalse();
        assertThat(bindingOne.isBlocked(242)).isTrue();
        assertThat(bindingOne.isBlocked(255)).isTrue();

        var bindingEleven = CATALOGUE.terrainPolicy(11);
        assertThat(bindingEleven.isBlocked(240)).isTrue();
        assertThat(bindingEleven.isBlocked(241)).isFalse();
        assertThat(bindingEleven.isBlocked(254)).isTrue();
        assertThat(bindingEleven.isBlocked(255)).isFalse();
    }

    @Test
    @DisplayName(
            "Catalogue derives reverse invention links, models typed facility prerequisites and sealed effects, and separates displayOutput")
    void bindsDomainSeparatedCatalogueFacts() {
        var newEarth = CATALOGUE.body(new DefinitionKey.BodyId("amnesty.p5"));
        assertThat(CATALOGUE.bodyByTaggedKey("amnesty.p5")).isEqualTo(newEarth);
        assertThat(newEarth.mapBinding()).isEqualTo(MapBinding.ofSurface(1, 0));
        assertThat(newEarth.surfaceProfile()).isEqualTo(new DefinitionKey.SurfaceProfileId("earth-like"));
        assertThat(newEarth.parent()).isEmpty();
        assertThat(newEarth.location().isMoon()).isFalse();
        assertThat(newEarth.location().moonOrdinal()).isEmpty();
        assertThat(newEarth.oreRichness()).isEqualTo(new OreAmounts(70, 30, 20, 30, 0, 0));

        var apollo = CATALOGUE.bodyByRef(BodyRef.moon(new DefinitionKey.SystemId("amnesty"), 5, 1));
        assertThat(apollo.id()).isEqualTo(new DefinitionKey.BodyId("amnesty.p5.m1"));
        assertThat(CATALOGUE.bodyByTaggedKey("amnesty.p5.m1")).isEqualTo(apollo);
        assertThat(apollo.parent()).contains(newEarth.id());
        assertThat(apollo.location().moonOrdinal()).hasValue(1);

        var satelliteInv = CATALOGUE.invention(new DefinitionKey.InventionId("satellite"));
        assertThat(satelliteInv.research()).isEqualTo(new ResearchRequirement(140, new DisciplineLevels(1, 1, 1, 0)));
        assertThat(CATALOGUE.facilityUnlockedBy(satelliteInv.id())).isEmpty();

        var satelliteRecipe = CATALOGUE.recipeForInvention(satelliteInv.id()).orElseThrow();
        assertThat(satelliteRecipe.id()).isEqualTo(new DefinitionKey.RecipeId("satellite"));
        assertThat(satelliteRecipe.item()).isEqualTo(new DefinitionKey.ItemId("satellite"));
        assertThat(satelliteRecipe.price()).isEqualTo(780);
        assertThat(satelliteRecipe.workPerPiece()).isEqualTo(50);
        assertThat(satelliteRecipe.ores()).isEqualTo(new OreAmounts(37, 31, 12, 5, 0, 0));
        assertThat(satelliteRecipe.buildSite()).isEqualTo(BuildSite.HOME);
        assertThat(satelliteRecipe.isHomeManufacturable()).isTrue();
        assertThat(satelliteRecipe.requiresSpaceStation()).isFalse();

        var nuclearInv = CATALOGUE.invention(new DefinitionKey.InventionId("nuclear-generator"));
        assertThat(CATALOGUE.recipeForInvention(nuclearInv.id())).isEmpty();
        assertThat(CATALOGUE.facilityUnlockedBy(nuclearInv.id()))
                .get()
                .extracting(FacilityTypeDefinition::id)
                .isEqualTo(new DefinitionKey.FacilityTypeId("nuclear-generator"));

        var commandCentre = CATALOGUE.facilityType(new DefinitionKey.FacilityTypeId("command-centre"));
        assertThat(commandCentre.category()).isEqualTo(FacilityCategory.COMMAND);
        assertThat(commandCentre.footprint()).isEqualTo(new Footprint(4, 4));
        assertThat(commandCentre.workerDemand()).isEqualTo(900);
        assertThat(commandCentre.cost()).isEqualTo(100000);
        assertThat(commandCentre.buildPrerequisites()).isEqualTo(BuildPrerequisites.NONE);
        assertThat(commandCentre.effects()).containsExactly(new FacilityEffect.PowerGeneration(600));
        assertThat(commandCentre.powerGeneration()).isEqualTo(600);
        assertThat(commandCentre.storageCapacityThousands()).isZero();
        assertThat(commandCentre.constructionOutputBase()).isZero();
        assertThat(commandCentre.displayOutput()).isEmpty();

        var mine = CATALOGUE.facilityType(new DefinitionKey.FacilityTypeId("mine"));
        assertThat(mine.effects()).containsExactly(new FacilityEffect.OreStorage(10));
        assertThat(mine.storageCapacityThousands()).isEqualTo(10);
        assertThat(mine.displayOutput()).hasValue(1300);

        var builderPlant = CATALOGUE.facilityType(new DefinitionKey.FacilityTypeId("builder-plant"));
        assertThat(builderPlant.effects()).containsExactly(new FacilityEffect.ConstructionOutput(780));
        assertThat(builderPlant.constructionOutputBase()).isEqualTo(780);
        assertThat(builderPlant.displayOutput()).isEmpty();

        var stadium = CATALOGUE.facilityType(new DefinitionKey.FacilityTypeId("stadium"));
        assertThat(stadium.buildPrerequisites().requiredBuilderRank()).isEqualTo(2);
        assertThat(stadium.buildPrerequisites().requiredFacilities())
                .containsExactlyInAnyOrder(
                        new DefinitionKey.FacilityTypeId("builder-plant"),
                        new DefinitionKey.FacilityTypeId("vehicle-plant"));

        var minerStation = CATALOGUE.facilityType(new DefinitionKey.FacilityTypeId("miner-station"));
        assertThat(minerStation.category()).isEqualTo(FacilityCategory.STATION);
        assertThat(minerStation.buildPrerequisites().requiredInvention())
                .contains(new DefinitionKey.InventionId("miner-station"));
        assertThat(minerStation.effects()).containsExactly(new FacilityEffect.OreStorage(10));
        assertThat(CATALOGUE.recipeForInvention(new DefinitionKey.InventionId("miner-station")))
                .isPresent();
        assertThat(CATALOGUE.facilityUnlockedBy(new DefinitionKey.InventionId("miner-station")))
                .contains(minerStation);

        var destroyerRecipe = CATALOGUE.recipe(new DefinitionKey.RecipeId("destroyer"));
        assertThat(destroyerRecipe.buildSite()).isEqualTo(BuildSite.ORBITAL_STATION);
        assertThat(destroyerRecipe.isHomeManufacturable()).isFalse();
        assertThat(destroyerRecipe.requiresSpaceStation()).isTrue();
    }

    @Test
    @DisplayName(
            "Semantic fingerprint is deterministic across key order, formatting, and omitted vs explicit empty default blocks while reacting to semantic mutations")
    void computesDeterministicAndSensitiveSemanticFingerprint() throws IOException {
        String universe = readResource("universe.json");
        String surfaces = readResource("surfaces.json");
        String technology = readResource("technology.json");
        String manufacturing = readResource("manufacturing.json");
        String facilities = readResource("facilities.json");
        String forces = readResource("forces.json");

        String reformattedForces = forces.replace("\"id\": \"jaanosian\"", "\"id\":   \"jaanosian\"\n");
        DefinitionCatalogue reorderedCatalogue = DefinitionCatalogueLoader.load(
                universe, surfaces, technology, manufacturing, facilities, reformattedForces);
        assertThat(reorderedCatalogue.semanticFingerprint()).isEqualTo(CATALOGUE.semanticFingerprint());

        String reorderedFactorsSurfaces = surfaces.replace(
                "\"command-centre\": 1,\n        \"nuclear-generator\": 1,",
                "\"nuclear-generator\": 1,\n        \"command-centre\": 1,");
        assertThat(reorderedFactorsSurfaces).isNotEqualTo(surfaces);
        DefinitionCatalogue reorderedFactorCatalogue = DefinitionCatalogueLoader.load(
                universe, reorderedFactorsSurfaces, technology, manufacturing, facilities, forces);
        assertThat(reorderedFactorCatalogue.semanticFingerprint()).isEqualTo(CATALOGUE.semanticFingerprint());

        String explicitEmptyTech = technology.replace("""
                "id": "nuclear-generator",
                      "research": {
                        "baseTime": 0
                      }""", """
                "id": "nuclear-generator",
                      "research": {
                        "baseTime": 0,
                        "requiredSkills": {}
                      }""");
        String explicitEmptySurfaces = surfaces.replace("""
                "id": "gaseous",
                      "surfaceCode": 2,
                      "classification": "classified",
                      "colonisable": false,
                      "terrainBinding": 8""", """
                "id": "gaseous",
                      "surfaceCode": 2,
                      "classification": "classified",
                      "colonisable": false,
                      "terrainBinding": 8,
                      "facilityOutputFactors": {}""");
        String explicitEmptyFacilities = facilities.replace("""
                "id": "observatory",
                      "category": "civic",\
                """, """
                "id": "observatory",
                      "category": "civic",
                      "buildPrerequisites": {},
                      "effects": [],\
                """);
        String explicitEmptyUniverse = universe.replaceFirst(Pattern.quote("""
                        "surfaceProfile": "no-atmosphere",
                                      "mapVariant": 0"""), Matcher.quoteReplacement("""
                        "surfaceProfile": "no-atmosphere",
                                      "mapVariant": 0,
                                      "oreRichness": {}"""))
                .replace("""
                        "id": "phoenix",
                              "planets": [
                                {
                                  "surfaceProfile": "rocky",
                                  "mapVariant": 0,""", """
                        "id": "phoenix",
                              "planets": [
                                {
                                  "moons": [],
                                  "surfaceProfile": "rocky",
                                  "mapVariant": 0,""");
        assertThat(explicitEmptyTech).isNotEqualTo(technology);
        assertThat(explicitEmptySurfaces).isNotEqualTo(surfaces);
        assertThat(explicitEmptyFacilities).isNotEqualTo(facilities);
        assertThat(explicitEmptyUniverse).isNotEqualTo(universe);

        DefinitionCatalogue explicitDefaultsCatalogue = DefinitionCatalogueLoader.load(
                explicitEmptyUniverse,
                explicitEmptySurfaces,
                explicitEmptyTech,
                manufacturing,
                explicitEmptyFacilities,
                forces);
        assertThat(explicitDefaultsCatalogue.semanticFingerprint()).isEqualTo(CATALOGUE.semanticFingerprint());

        String swappedPrereqFacilities = facilities.replace("""
                "requiredFacilities": [
                          "builder-plant",
                          "vehicle-plant"
                        ]""", """
                "requiredFacilities": [
                          "vehicle-plant",
                          "builder-plant"
                        ]""");
        assertThat(swappedPrereqFacilities).isNotEqualTo(facilities);
        DefinitionCatalogue swappedPrereqCatalogue = DefinitionCatalogueLoader.load(
                universe, surfaces, technology, manufacturing, swappedPrereqFacilities, forces);
        assertThat(swappedPrereqCatalogue.semanticFingerprint()).isEqualTo(CATALOGUE.semanticFingerprint());

        String mutatedTech = technology.replace("\"baseTime\": 140", "\"baseTime\": 141");
        assertThat(DefinitionCatalogueLoader.load(universe, surfaces, mutatedTech, manufacturing, facilities, forces)
                        .semanticFingerprint())
                .isNotEqualTo(CATALOGUE.semanticFingerprint());

        String reorderedClasses =
                forces.replace("\"hunter\",\n    \"starfighter\",", "\"starfighter\",\n    \"hunter\",");
        assertThat(DefinitionCatalogueLoader.load(
                                universe, surfaces, technology, manufacturing, facilities, reorderedClasses)
                        .semanticFingerprint())
                .isNotEqualTo(CATALOGUE.semanticFingerprint());

        String mutatedCostFacilities = facilities.replace("\"cost\": 100000,", "\"cost\": 100001,");
        assertThat(DefinitionCatalogueLoader.load(
                                universe, surfaces, technology, manufacturing, mutatedCostFacilities, forces)
                        .semanticFingerprint())
                .isNotEqualTo(CATALOGUE.semanticFingerprint());

        String mutatedTerrainSurfaces = surfaces.replace(
                "[\n          242,\n          255\n        ]", "[\n          243,\n          255\n        ]");
        assertThat(DefinitionCatalogueLoader.load(
                                universe, mutatedTerrainSurfaces, technology, manufacturing, facilities, forces)
                        .semanticFingerprint())
                .isNotEqualTo(CATALOGUE.semanticFingerprint());

        String mutatedMapVariantUniverse = universe.replaceFirst("\"mapVariant\": 0", "\"mapVariant\": 1");
        assertThat(DefinitionCatalogueLoader.load(
                                mutatedMapVariantUniverse, surfaces, technology, manufacturing, facilities, forces)
                        .semanticFingerprint())
                .isNotEqualTo(CATALOGUE.semanticFingerprint());

        String mutatedBuildSite =
                manufacturing.replaceFirst("\"buildSite\": \"home\"", "\"buildSite\": \"orbital-station\"");
        assertThat(DefinitionCatalogueLoader.load(universe, surfaces, technology, mutatedBuildSite, facilities, forces)
                        .semanticFingerprint())
                .isNotEqualTo(CATALOGUE.semanticFingerprint());
    }

    @Test
    @DisplayName(
            "Closed-schema loader rejects unknown legacy fields, duplicate or Unicode-escaped keys, strict scalar violations, BOM/invalid UTF-8, uppercase enums, and broken references")
    void rejectsMalformedAndInconsistentCatalogues() throws IOException {
        String universe = readResource("universe.json");
        String surfaces = readResource("surfaces.json");
        String technology = readResource("technology.json");
        String manufacturing = readResource("manufacturing.json");
        String facilities = readResource("facilities.json");
        String forces = readResource("forces.json");

        assertRejectedUniverse(universe.replace("\"id\": \"amnesty\",", "\"id\": \"amnesty\", \"visitOrder\": 1,"));
        assertRejectedUniverse(universe.replace("\"id\": \"amnesty\",", "\"id\": \"amnesty\", \"planetCount\": 7,"));
        assertRejectedUniverse(universe.replace(
                "\"mapVariant\": 0", "\"mapBinding\": {\"role\":\"map.surface\",\"surfaceCode\":9,\"variant\":0}"));
        assertRejectedTech(
                technology.replace("\"id\": \"satellite\",", "\"id\": \"satellite\", \"recipe\": \"satellite\","));
        assertRejectedTech(technology.replace(
                "\"id\": \"nuclear-generator\",",
                "\"id\": \"nuclear-generator\", \"relatedFacility\": \"nuclear-generator\","));
        assertRejectedMfg(manufacturing.replace(
                "\"buildSite\": \"home\"", "\"manufacturableAtHome\": true, \"requiresSpaceStation\": false"));
        assertRejectedFacilities(
                facilities.replace("\"id\": \"command-centre\",", "\"id\": \"command-centre\", \"visitOrder\": 1,"));
        assertRejectedFacilities(facilities.replace(
                "\"requiredFacilities\": [", "\"requiresBuilderPlant\": true, \"requiredFacilities\": ["));
        assertRejectedForces(
                forces.replace("\"id\": \"jaanosian\"", "\"id\": \"jaanosian\", \"initialCredits\": 400000"));

        assertRejectedSurfaces(
                surfaces.replace("\"colonisable\": true,", "\"colonisable\": true, \"colonisable\": false,"));
        assertRejectedSurfaces(
                surfaces.replace("\"colonisable\": true,", "\"colonisable\": true, \"\\u0063olonisable\": false,"));
        assertRejectedUniverse(universe.replaceFirst("\"mapVariant\": 0", "\"mapVariant\": -0"));
        assertRejectedTech(technology.replace("\"baseTime\": 140", "\"baseTime\": 140.0"));
        assertRejectedFacilities(facilities.replace("\"cost\": 100000,", "\"cost\": \"100000\","));
        assertRejectedUniverse(universe.replaceFirst("\"mapVariant\": 0", "\"mapVariant\": 0, \"oreRichness\": null"));

        assertRejectedTech(
                technology.replace("\"id\": \"catalogue.technology\"", "\"id\": \"open-reunion-technology/1\""));
        assertRejectedSurfaces(surfaces.replace("\"id\": \"earth-like\"", "\"id\": \"surface/1\""));
        assertRejectedSurfaces(
                surfaces.replaceFirst("\"classification\": \"classified\"", "\"classification\": \"CLASSIFIED\""));
        assertRejectedSurfaces(
                surfaces.replace("\"classification\": \"unclassified\"", "\"classification\": \"classified\""));
        assertRejectedFacilities(facilities.replace("\"category\": \"command\"", "\"category\": \"COMMAND\""));
        assertRejectedMfg(manufacturing.replaceFirst("\"buildSite\": \"home\"", "\"buildSite\": \"space\""));
        assertRejectedForces(forces.replace("\"battle-tank\"", "\"battleTank\""));

        assertRejectedFacilities(facilities.replace(
                "\"requiredInvention\": \"nuclear-generator\"", "\"requiredInvention\": \"command-centre\""));
        assertRejectedFacilities(facilities.replace(
                "\"requiredInvention\": \"ion-cannon\"", "\"requiredInvention\": \"nuclear-generator\""));
        assertRejectedFacilities(facilities.replace(
                "\"requiredFacilities\": [\n          \"builder-plant\",\n          \"vehicle-plant\"\n        ]",
                "\"requiredFacilities\": [\"unknown-facility\"]"));
        assertRejectedFacilities(facilities.replace(
                "\"requiredFacilities\": [\n          \"builder-plant\",\n          \"vehicle-plant\"\n        ]",
                "\"requiredFacilities\": [\"builder-plant\", \"builder-plant\"]"));
        assertRejectedFacilities(facilities.replace(
                "\"requiredFacilities\": [\n          \"builder-plant\",\n          \"vehicle-plant\"\n        ]",
                "\"requiredFacilities\": [\"stadium\"]"));
        String commandPowerEffect = """
                {
                          "kind": "power-generation",
                          "output": 600
                        }""";
        assertRejectedFacilities(facilities.replace(
                commandPowerEffect, commandPowerEffect + ", {\"kind\": \"power-generation\", \"output\": 10}"));
        assertRejectedFacilities(
                facilities.replace(commandPowerEffect, "{\"kind\": \"unknown-effect\", \"output\": 600}"));
        assertRejectedFacilities(facilities.replace(
                commandPowerEffect, "{\"kind\": \"power-generation\", \"output\": 600, \"extra\": 1}"));
        assertRejectedFacilities(facilities.replace(
                commandPowerEffect, "{\"kind\": \"power-generation\", \"output\": 600, \"baseOutput\": 10}"));
        assertRejectedFacilities(
                facilities.replace(commandPowerEffect, "{\"kind\": \"power-generation\", \"output\": 0}"));
        assertRejectedSurfaces(surfaces.replace("\"command-centre\": 1,", "\"command-centre\": 0,"));
        assertRejectedSurfaces(surfaces.replace("[\n          242,\n          255\n        ]", "[242]"));
        assertRejectedSurfaces(surfaces.replace("[\n          242,\n          255\n        ]", "[242, 256]"));
        assertRejectedUniverse(universe.replaceFirst("\"mapVariant\": 0", "\"mapVariant\": -1"));
        assertRejectedUniverse(universe.replace("\"systems\": [", "\"systems\": [] , \"ignore\": ["));
        assertRejectedFacilities(facilities.replace("\"columns\": 4,", "\"columns\": -1,"));
        assertRejectedTech(technology.replace("\"baseTime\": 140", "\"baseTime\": -1"));
        assertRejectedTech(technology.replace("\"mathematics\": 1,", "\"unknownSkill\": 1, \"mathematics\": 1,"));
        assertRejectedMfg(manufacturing.replaceFirst("\"invention\": \"miner-droid\"", "\"invention\": \"satellite\""));
        assertRejectedMfg(manufacturing.replaceFirst("\"detoxin\": 10,", "\"unknownOre\": 10, \"detoxin\": 10,"));

        byte[] universeBytes = readResourceBytes("universe.json");
        byte[] bomUniverse = new byte[universeBytes.length + 3];
        bomUniverse[0] = (byte) 0xEF;
        bomUniverse[1] = (byte) 0xBB;
        bomUniverse[2] = (byte) 0xBF;
        System.arraycopy(universeBytes, 0, bomUniverse, 3, universeBytes.length);
        assertThatThrownBy(() -> DefinitionCatalogueLoader.load(
                        bomUniverse,
                        readResourceBytes("surfaces.json"),
                        readResourceBytes("technology.json"),
                        readResourceBytes("manufacturing.json"),
                        readResourceBytes("facilities.json"),
                        readResourceBytes("forces.json")))
                .isInstanceOf(CatalogueValidationException.class);
        assertThatThrownBy(() -> DefinitionCatalogueLoader.load(
                        new byte[] {'{', (byte) 0xFF, '}'},
                        readResourceBytes("surfaces.json"),
                        readResourceBytes("technology.json"),
                        readResourceBytes("manufacturing.json"),
                        readResourceBytes("facilities.json"),
                        readResourceBytes("forces.json")))
                .isInstanceOf(CatalogueValidationException.class);
    }

    private static void assertRejectedUniverse(String badUniverse) throws IOException {
        assertThat(badUniverse).isNotEqualTo(readResource("universe.json"));
        assertThatThrownBy(() -> DefinitionCatalogueLoader.load(
                        badUniverse,
                        readResource("surfaces.json"),
                        readResource("technology.json"),
                        readResource("manufacturing.json"),
                        readResource("facilities.json"),
                        readResource("forces.json")))
                .isInstanceOf(CatalogueValidationException.class);
    }

    private static void assertRejectedSurfaces(String badSurfaces) throws IOException {
        assertThat(badSurfaces).isNotEqualTo(readResource("surfaces.json"));
        assertThatThrownBy(() -> DefinitionCatalogueLoader.load(
                        readResource("universe.json"),
                        badSurfaces,
                        readResource("technology.json"),
                        readResource("manufacturing.json"),
                        readResource("facilities.json"),
                        readResource("forces.json")))
                .isInstanceOf(CatalogueValidationException.class);
    }

    private static void assertRejectedTech(String badTech) throws IOException {
        assertThat(badTech).isNotEqualTo(readResource("technology.json"));
        assertThatThrownBy(() -> DefinitionCatalogueLoader.load(
                        readResource("universe.json"),
                        readResource("surfaces.json"),
                        badTech,
                        readResource("manufacturing.json"),
                        readResource("facilities.json"),
                        readResource("forces.json")))
                .isInstanceOf(CatalogueValidationException.class);
    }

    private static void assertRejectedMfg(String badMfg) throws IOException {
        assertThat(badMfg).isNotEqualTo(readResource("manufacturing.json"));
        assertThatThrownBy(() -> DefinitionCatalogueLoader.load(
                        readResource("universe.json"),
                        readResource("surfaces.json"),
                        readResource("technology.json"),
                        badMfg,
                        readResource("facilities.json"),
                        readResource("forces.json")))
                .isInstanceOf(CatalogueValidationException.class);
    }

    private static void assertRejectedFacilities(String badFacilities) throws IOException {
        assertThat(badFacilities).isNotEqualTo(readResource("facilities.json"));
        assertThatThrownBy(() -> DefinitionCatalogueLoader.load(
                        readResource("universe.json"),
                        readResource("surfaces.json"),
                        readResource("technology.json"),
                        readResource("manufacturing.json"),
                        badFacilities,
                        readResource("forces.json")))
                .isInstanceOf(CatalogueValidationException.class);
    }

    private static void assertRejectedForces(String badForces) throws IOException {
        assertThat(badForces).isNotEqualTo(readResource("forces.json"));
        assertThatThrownBy(() -> DefinitionCatalogueLoader.load(
                        readResource("universe.json"),
                        readResource("surfaces.json"),
                        readResource("technology.json"),
                        readResource("manufacturing.json"),
                        readResource("facilities.json"),
                        badForces))
                .isInstanceOf(CatalogueValidationException.class);
    }

    private static String readResource(String fileName) throws IOException {
        return new String(readResourceBytes(fileName), StandardCharsets.UTF_8);
    }

    private static byte[] readResourceBytes(String fileName) throws IOException {
        try (var stream =
                DefinitionCatalogueLoader.class.getResourceAsStream("/org/openreunion/catalogue/" + fileName)) {
            if (stream == null) {
                throw new IOException("Missing test resource: " + fileName);
            }
            return stream.readAllBytes();
        }
    }
}
