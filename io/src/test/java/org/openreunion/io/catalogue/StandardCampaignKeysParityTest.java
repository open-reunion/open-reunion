package org.openreunion.io.catalogue;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey;
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.StandardCampaignKeys;
import org.openreunion.definitions.StandardCampaignKeys.Bodies;
import org.openreunion.definitions.StandardCampaignKeys.Facilities;
import org.openreunion.definitions.StandardCampaignKeys.Factions;
import org.openreunion.definitions.StandardCampaignKeys.Inventions;
import org.openreunion.definitions.StandardCampaignKeys.Items;
import org.openreunion.definitions.StandardCampaignKeys.Recipes;
import org.openreunion.definitions.StandardCampaignKeys.Surfaces;
import org.openreunion.definitions.StandardCampaignKeys.Systems;
import org.openreunion.definitions.facilities.FacilityTypeDefinition;
import org.openreunion.definitions.forces.FactionDefinition;
import org.openreunion.definitions.manufacturing.ManufacturingRecipe;
import org.openreunion.definitions.technology.InventionDefinition;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.definitions.universe.SurfaceProfileDefinition;
import org.openreunion.definitions.universe.SystemDefinition;

/** Verifies exact parity between {@code StandardCampaignKeys} and the bundled default JSON catalogues. */
class StandardCampaignKeysParityTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();

    @Test
    @DisplayName("All complete StandardCampaignKeys families match the bundled default JSON catalogues in exact order")
    void completeFamiliesMatchBundledDefaultCatalogue() {
        assertThat(Systems.ALL)
                .containsExactlyElementsOf(
                        CATALOGUE.systems().stream().map(SystemDefinition::id).toList());
        assertThat(Surfaces.ALL)
                .containsExactlyElementsOf(CATALOGUE.surfaceProfiles().stream()
                        .map(SurfaceProfileDefinition::id)
                        .toList());
        assertThat(Inventions.ALL)
                .containsExactlyElementsOf(CATALOGUE.inventions().stream()
                        .map(InventionDefinition::id)
                        .toList());
        assertThat(Recipes.ALL)
                .containsExactlyElementsOf(CATALOGUE.recipes().stream()
                        .map(ManufacturingRecipe::id)
                        .toList());
        assertThat(Items.ALL)
                .containsExactlyElementsOf(CATALOGUE.recipes().stream()
                        .map(ManufacturingRecipe::item)
                        .toList());
        assertThat(Facilities.ALL)
                .containsExactlyElementsOf(CATALOGUE.facilityTypes().stream()
                        .map(FacilityTypeDefinition::id)
                        .toList());
        assertThat(Factions.ALL)
                .containsExactlyElementsOf(
                        CATALOGUE.factions().stream().map(FactionDefinition::id).toList());
    }

    @Test
    @DisplayName(
            "Landmark BodyRef constants are distinct, match individual canonical tagged keys, and resolve in default catalogue")
    void landmarkBodiesResolveInBundledDefaultCatalogue() {
        assertThat(Bodies.NEW_EARTH.taggedKey()).isEqualTo("amnesty.p5");
        assertThat(Bodies.JADE.taggedKey()).isEqualTo("amnesty.p7");
        assertThat(Bodies.PHOENIX_1.taggedKey()).isEqualTo("phoenix.p1");
        assertThat(Bodies.PHOENIX_5.taggedKey()).isEqualTo("phoenix.p5");
        assertThat(Bodies.MIRACH_2_MOON_1.taggedKey()).isEqualTo("mirach.p2.m1");
        assertThat(Bodies.MIRACH_3.taggedKey()).isEqualTo("mirach.p3");
        assertThat(Bodies.RIGEL_1.taggedKey()).isEqualTo("rigel.p1");
        assertThat(Bodies.EARTH.taggedKey()).isEqualTo("sun.p3");
        assertThat(Bodies.LANDMARKS)
                .doesNotHaveDuplicates()
                .containsExactly(
                        Bodies.NEW_EARTH,
                        Bodies.JADE,
                        Bodies.PHOENIX_1,
                        Bodies.PHOENIX_5,
                        Bodies.MIRACH_2_MOON_1,
                        Bodies.MIRACH_3,
                        Bodies.RIGEL_1,
                        Bodies.EARTH);
        for (BodyRef landmark : Bodies.LANDMARKS) {
            assertThat(CATALOGUE.bodyByRef(landmark).location()).isEqualTo(landmark);
        }
    }

    @Test
    @DisplayName(
            "Every nested holder and declared static final StandardCampaignKeys constant is included in its parity-checked list")
    void everyDeclaredConstantAppearsInParityList() throws IllegalAccessException {
        assertThat(StandardCampaignKeys.class.getDeclaredClasses())
                .containsExactlyInAnyOrder(
                        Systems.class,
                        Bodies.class,
                        Surfaces.class,
                        Inventions.class,
                        Recipes.class,
                        Items.class,
                        Facilities.class,
                        Factions.class);
        assertAllConstantsListed(Systems.class, DefinitionKey.class, Systems.ALL);
        assertAllConstantsListed(Bodies.class, BodyRef.class, Bodies.LANDMARKS);
        assertAllConstantsListed(Surfaces.class, DefinitionKey.class, Surfaces.ALL);
        assertAllConstantsListed(Inventions.class, DefinitionKey.class, Inventions.ALL);
        assertAllConstantsListed(Recipes.class, DefinitionKey.class, Recipes.ALL);
        assertAllConstantsListed(Items.class, DefinitionKey.class, Items.ALL);
        assertAllConstantsListed(Facilities.class, DefinitionKey.class, Facilities.ALL);
        assertAllConstantsListed(Factions.class, DefinitionKey.class, Factions.ALL);
    }

    @Test
    @DisplayName("DefinitionKey and BodyRef remain open for synthetic and custom catalogue identifiers")
    void definitionKeyAndBodyRefRemainOpenForSyntheticIdentifiers() {
        var syntheticInvention = new InventionId("device-1");
        var syntheticFacility = new FacilityTypeId("home-storage-10");
        var syntheticSystem = new SystemId("custom-star");
        var syntheticMoon = BodyRef.parseTaggedKey("custom-star.p1.m2");

        assertThat(syntheticInvention.value()).isEqualTo("device-1");
        assertThat(syntheticFacility.value()).isEqualTo("home-storage-10");
        assertThat(syntheticSystem.value()).isEqualTo("custom-star");
        assertThat(syntheticMoon).isEqualTo(BodyRef.moon(syntheticSystem, 1, 2));
        assertThat(syntheticMoon.toBodyId().value()).isEqualTo("custom-star.p1.m2");
    }

    private static void assertAllConstantsListed(Class<?> holder, Class<?> valueType, List<?> listed)
            throws IllegalAccessException {
        var declared = new ArrayList<>();
        for (Field field : holder.getDeclaredFields()) {
            int modifiers = field.getModifiers();
            if (Modifier.isStatic(modifiers)
                    && Modifier.isFinal(modifiers)
                    && valueType.isAssignableFrom(field.getType())) {
                field.setAccessible(true);
                declared.add(field.get(null));
            }
        }
        assertThat(declared)
                .as("%s declared constants must match its list exactly", holder.getSimpleName())
                .containsExactlyInAnyOrderElementsOf(listed);
    }
}
