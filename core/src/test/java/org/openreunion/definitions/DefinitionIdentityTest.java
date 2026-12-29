package org.openreunion.definitions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.facilities.BuildPrerequisites;
import org.openreunion.definitions.facilities.FacilityCategory;
import org.openreunion.definitions.facilities.FacilityTypeDefinition;
import org.openreunion.definitions.facilities.Footprint;
import org.openreunion.definitions.manufacturing.BuildSite;
import org.openreunion.definitions.manufacturing.ManufacturingRecipe;
import org.openreunion.definitions.universe.BodyDefinition;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.definitions.universe.MapBinding;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.CampaignSnapshot.UniverseKnowledge;
import org.openreunion.politics.Politics;
import org.openreunion.testing.CoreTestCatalogues;

class DefinitionIdentityTest {
    @Test
    @DisplayName("Definition keys allow shared bare slugs across distinct kinds and reject prefixes or invalid slugs")
    void enforcesBareSlugGrammarAndKindSeparation() {
        var inv = new DefinitionKey.InventionId("satellite");
        var rec = new DefinitionKey.RecipeId("satellite");
        var item = new DefinitionKey.ItemId("satellite");
        assertThat(inv.kind()).isEqualTo(DefinitionKind.INVENTION);
        assertThat(rec.kind()).isEqualTo(DefinitionKind.RECIPE);
        assertThat(item.kind()).isEqualTo(DefinitionKind.ITEM);
        assertThat(inv).isNotEqualTo(rec);

        assertThat(DefinitionKey.parseTagged(DefinitionKind.FACILITY_TYPE, "facility", "command-centre"))
                .isEqualTo(new DefinitionKey.FacilityTypeId("command-centre"));
        assertThat(new DefinitionKey.BodyId("body.p1").value()).isEqualTo("body.p1");
        assertThatThrownBy(() -> DefinitionKey.parseTagged(DefinitionKind.FACILITY_TYPE, "invention", "command-centre"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
                        DefinitionKey.parseTagged(DefinitionKind.FACILITY_TYPE, "facility", "facility/command-centre"))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> new DefinitionKey.BodyId("system/amnesty"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DefinitionKey.BodyId("body/amnesty.p1"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DefinitionKey.BodyId("body:amnesty.p1"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DefinitionKey.SystemId("system/")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DefinitionKey.SystemId("system.amnesty"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DefinitionKey.InventionId("invention/satellite"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DefinitionKey.SurfaceProfileId("surface/1"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DefinitionKey.FacilityTypeId("CommandCentre"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DefinitionKey.FacilityTypeId("1bad")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DefinitionKey.FacilityTypeId("a--b")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DefinitionKey.FacilityTypeId("-a")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DefinitionKey.FacilityTypeId("a-")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DefinitionKey.FacilityTypeId("")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Renaming or marking a body principal preserves canonical BodyId and political ownership")
    void separatesBodyDisplayNameFromIdentityAndOwner() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.minimal();
        NewGameSeed seed = CoreTestCatalogues.standardSeed(catalogue);
        var homeId = new DefinitionKey.BodyId("amnesty.p5");
        var homeRef = BodyRef.planet(new DefinitionKey.SystemId("amnesty"), 5);
        var jaanosian = new DefinitionKey.FactionId("jaanosian");

        var names = new LinkedHashMap<>(seed.universe().names());
        names.put(homeRef, "Terra Nova");
        UniverseKnowledge renamed = seed.universe().toBuilder().names(names).build();
        var playerHolding = new Politics.Holding(homeRef, new Politics.Player(), true);
        var politics = new Politics(List.of(playerHolding), List.of());

        assertThat(renamed.names().get(homeRef)).isEqualTo("Terra Nova");
        assertThat(politics.ownership()).containsExactly(playerHolding);
        assertThat(playerHolding.owner()).isEqualTo(new Politics.Player());
        assertThat(playerHolding.principal()).isTrue();

        var secondaryPlayerHolding = new Politics.Holding(homeRef, new Politics.Player(), false);
        var updatedSecondary = new Politics(List.of(secondaryPlayerHolding), List.of());
        assertThat(updatedSecondary.ownership()).containsExactly(secondaryPlayerHolding);
        assertThat(renamed.names().get(homeRef)).isEqualTo("Terra Nova");

        var foreignHolding = new Politics.Holding(homeRef, new Politics.Foreign(jaanosian), true);
        var updatedForeign = new Politics(List.of(foreignHolding), List.of());
        assertThat(updatedForeign.ownership()).containsExactly(foreignHolding);
        assertThat(renamed.names().get(homeRef)).isEqualTo("Terra Nova");
        assertThat(catalogue.body(homeId).location()).isEqualTo(homeRef);
        assertThatThrownBy(() -> catalogue.body(new DefinitionKey.BodyId("amnesty.p99")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("BodyRef parser round-trips synthetic bodies and rejects legacy slash or leading-zero forms")
    void roundTripsAndValidatesCanonicalBodyKeys() {
        var catalogue = CoreTestCatalogues.minimal();
        for (var body : catalogue.bodies()) {
            assertThat(BodyRef.parseTaggedKey(body.id().value())).isEqualTo(body.location());
        }

        assertThatThrownBy(() -> BodyRef.parseTaggedKey("body/amnesty/p5"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> BodyRef.parseTaggedKey("amnesty.p05")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> BodyRef.parseTaggedKey("amnesty.p5.m0")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> BodyRef.parseTaggedKey("amnesty.p5.m01")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> BodyRef.parseTaggedKey("amnesty.p5.m1.extra"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> BodyRef.parseTaggedKey("amnesty.p999999999999"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("DefinitionCatalogue builder validates fingerprint hex, cross-references, and unit-class domains")
    void validatesBuilderInvariantsAndCrossReferences() {
        assertThatThrownBy(() -> DefinitionCatalogue.builder()
                        .semanticFingerprint("short")
                        .build())
                .isInstanceOf(IllegalArgumentException.class);

        var selfPrereqFacility = FacilityTypeDefinition.builder()
                .id(new DefinitionKey.FacilityTypeId("command-centre"))
                .category(FacilityCategory.COMMAND)
                .buildPrerequisites(
                        BuildPrerequisites.of(0, Set.of(new DefinitionKey.FacilityTypeId("command-centre"))))
                .footprint(new Footprint(4, 4))
                .workerDemand(900)
                .energyDemand(0)
                .cost(100000)
                .powerPriority(255)
                .constructionDrawBound(10)
                .build();
        assertThatThrownBy(() -> DefinitionCatalogue.builder()
                        .facilityTypes(List.of(selfPrereqFacility))
                        .semanticFingerprint(CoreTestCatalogues.SYNTHETIC_FINGERPRINT)
                        .build())
                .isInstanceOf(IllegalArgumentException.class);

        var danglingRecipe = new ManufacturingRecipe(
                new DefinitionKey.RecipeId("satellite"),
                new DefinitionKey.ItemId("satellite"),
                new DefinitionKey.InventionId("missing"),
                100,
                10,
                OreAmounts.ZERO,
                BuildSite.HOME);
        assertThatThrownBy(() -> DefinitionCatalogue.builder()
                        .recipes(List.of(danglingRecipe))
                        .semanticFingerprint(CoreTestCatalogues.SYNTHETIC_FINGERPRINT)
                        .build())
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> DefinitionCatalogue.builder()
                        .spaceClasses(List.of(UnitClass.TROOPER))
                        .semanticFingerprint(CoreTestCatalogues.SYNTHETIC_FINGERPRINT)
                        .build())
                .isInstanceOf(IllegalArgumentException.class);

        var minimal = CoreTestCatalogues.minimal();
        var orphanPlanet = BodyDefinition.builder()
                .location(BodyRef.planet(new DefinitionKey.SystemId("amnesty"), 6))
                .surfaceProfile(new DefinitionKey.SurfaceProfileId("earth-like"))
                .mapBinding(MapBinding.ofSurface(1, 0))
                .build();
        var bodiesWithOrphan = new ArrayList<BodyDefinition>(minimal.bodies());
        bodiesWithOrphan.add(orphanPlanet);
        assertThatThrownBy(() -> DefinitionCatalogue.builder()
                        .systems(minimal.systems())
                        .bodies(bodiesWithOrphan)
                        .surfaceProfiles(minimal.surfaceProfiles())
                        .terrainPolicies(minimal.terrainPolicies())
                        .inventions(minimal.inventions())
                        .recipes(minimal.recipes())
                        .facilityTypes(minimal.facilityTypes())
                        .factions(minimal.factions())
                        .spaceClasses(minimal.spaceClasses())
                        .groundClasses(minimal.groundClasses())
                        .semanticFingerprint(CoreTestCatalogues.SYNTHETIC_FINGERPRINT)
                        .build())
                .isInstanceOf(IllegalArgumentException.class);

        var gapMoon = BodyDefinition.builder()
                .location(BodyRef.moon(new DefinitionKey.SystemId("amnesty"), 5, 3))
                .surfaceProfile(new DefinitionKey.SurfaceProfileId("desert"))
                .mapBinding(MapBinding.ofSurface(6, 0))
                .build();
        var bodiesWithMoonGap = new ArrayList<BodyDefinition>(minimal.bodies());
        bodiesWithMoonGap.add(gapMoon);
        assertThatThrownBy(() -> DefinitionCatalogue.builder()
                        .systems(minimal.systems())
                        .bodies(bodiesWithMoonGap)
                        .surfaceProfiles(minimal.surfaceProfiles())
                        .terrainPolicies(minimal.terrainPolicies())
                        .inventions(minimal.inventions())
                        .recipes(minimal.recipes())
                        .facilityTypes(minimal.facilityTypes())
                        .factions(minimal.factions())
                        .spaceClasses(minimal.spaceClasses())
                        .groundClasses(minimal.groundClasses())
                        .semanticFingerprint(CoreTestCatalogues.SYNTHETIC_FINGERPRINT)
                        .build())
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Body tags preserve maximum ASCII ordinals and distinguish malformed keys from overflow")
    void taggedKeyBoundaries() {
        for (String key : List.of("a.p1", "a-b2.p2147483647.m2147483647", "body.p2.m1")) {
            var ref = BodyRef.parseTaggedKey(key);
            assertThat(ref.taggedKey()).isEqualTo(key);
            assertThat(ref.toBodyId().value()).isEqualTo(key);
        }
        for (String bad : List.of(
                "a-.p1",
                "a--b.p1",
                "a.p0",
                "a.p01",
                "a.p2.m00",
                "a.p2.m1.m2",
                "A.p1",
                "a.p１",
                "a.p1\n",
                "a.p2147483648.m-")) {
            assertThatThrownBy(() -> BodyRef.parseTaggedKey(bad)).hasMessage("Invalid tagged body key: '" + bad + "'");
            assertThatThrownBy(() -> new DefinitionKey.BodyId(bad))
                    .hasMessage("Invalid derived body key: '" + bad + "'");
        }
        for (String bad : List.of("a.p2147483648", "a.p2.m2147483648")) {
            assertThatThrownBy(() -> BodyRef.parseTaggedKey(bad))
                    .hasMessage("Ordinal overflow in tagged body key: '" + bad + "'")
                    .hasCauseInstanceOf(NumberFormatException.class);
            assertThatThrownBy(() -> new DefinitionKey.BodyId(bad))
                    .hasMessage("Ordinal overflow in body key: '" + bad + "'");
        }
        for (String bad : List.of("", "-a", "a-", "a--b", "9a", "aé", "a_", "a\n")) {
            assertThatThrownBy(() -> new DefinitionKey.SystemId(bad)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    @DisplayName("Body spelling checks identify a missing value before parsing")
    void rejectsNullBodySpelling() {
        assertThatThrownBy(() -> DefinitionKey.BodyId.hasCanonicalShape(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("value");
    }
}
