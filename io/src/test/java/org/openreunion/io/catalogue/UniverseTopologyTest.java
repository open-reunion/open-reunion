package org.openreunion.io.catalogue;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey;
import org.openreunion.definitions.universe.BodyDefinition;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.definitions.universe.MapBinding;
import org.openreunion.io.json.CanonicalJson;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.OreKind;

class UniverseTopologyTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();

    private static final String PINNED_CANONICAL_BODY_ORDER_SHA256 =
            "4e4987ba1c7f3a2068e1390bc5211db4d60b7f07777408f5605ef6da32098bde";

    private static final Map<String, List<Integer>> EXPECTED_SYSTEM_MOON_COUNTS = orderedTopology();

    record LocationDigestEntry(String system, int planet, Integer moon) {}

    record BodyDigestEntry(
            LocationDigestEntry location, String surfaceProfile, int mapVariant, Map<String, Integer> oreRichness) {}

    @Test
    @DisplayName(
            "Nested universe topology yields exact 8-system, 40-planet, 102-moon DFS order, round-trips all 142 canonical BodyRefs, and checks landmark definitions")
    void verifiesNestedTopologyMoonCountsDfsOrderAndLandmarks() {
        assertThat(CATALOGUE.systems()).hasSize(8);
        assertThat(CATALOGUE.bodies()).hasSize(142);

        for (var body : CATALOGUE.bodies()) {
            assertThat(BodyRef.parseTaggedKey(body.id().value())).isEqualTo(body.location());
        }

        long parentCount = CATALOGUE.bodies().stream()
                .filter(body -> !body.location().isMoon())
                .count();
        long moonCount = CATALOGUE.bodies().stream()
                .filter(body -> body.location().isMoon())
                .count();
        assertThat(parentCount).isEqualTo(40);
        assertThat(moonCount).isEqualTo(102);

        var expectedSystems = List.copyOf(EXPECTED_SYSTEM_MOON_COUNTS.keySet());
        assertThat(CATALOGUE.systems()).extracting(s -> s.id().value()).containsExactlyElementsOf(expectedSystems);

        var expectedDfsIds = new ArrayList<DefinitionKey.BodyId>(142);
        for (var sysEntry : EXPECTED_SYSTEM_MOON_COUNTS.entrySet()) {
            var sysId = new DefinitionKey.SystemId(sysEntry.getKey());
            var moonCounts = sysEntry.getValue();
            assertThat(CATALOGUE.system(sysId).planetCount()).isEqualTo(moonCounts.size());
            for (int p = 0; p < moonCounts.size(); p++) {
                int planetOrdinal = p + 1;
                expectedDfsIds.add(BodyRef.planet(sysId, planetOrdinal).toBodyId());
                for (int m = 1; m <= moonCounts.get(p); m++) {
                    expectedDfsIds.add(BodyRef.moon(sysId, planetOrdinal, m).toBodyId());
                }
            }
        }
        assertThat(CATALOGUE.bodies()).extracting(BodyDefinition::id).containsExactlyElementsOf(expectedDfsIds);

        var newEarth = CATALOGUE.bodyByTaggedKey("amnesty.p5");
        assertThat(newEarth.surfaceProfile()).isEqualTo(new DefinitionKey.SurfaceProfileId("earth-like"));
        assertThat(newEarth.mapBinding()).isEqualTo(MapBinding.ofSurface(1, 0));
        assertThat(newEarth.oreRichness()).isEqualTo(new OreAmounts(70, 30, 20, 30, 0, 0));

        var apollo = CATALOGUE.bodyByTaggedKey("amnesty.p5.m1");
        assertThat(apollo.parent()).contains(newEarth.id());
        assertThat(apollo.surfaceProfile()).isEqualTo(new DefinitionKey.SurfaceProfileId("desert"));
        assertThat(apollo.mapBinding()).isEqualTo(MapBinding.ofSurface(6, 0));
        assertThat(apollo.oreRichness()).isEqualTo(new OreAmounts(50, 10, 30, 10, 90, 0));

        var earth = CATALOGUE.bodyByTaggedKey("sun.p3");
        assertThat(earth.parent()).isEmpty();
        assertThat(earth.surfaceProfile()).isEqualTo(new DefinitionKey.SurfaceProfileId("earth-like"));
        assertThat(earth.mapBinding()).isEqualTo(MapBinding.ofSurface(1, 1));
        assertThat(earth.oreRichness()).isEqualTo(new OreAmounts(33, 27, 0, 0, 24, 29));

        var moon = CATALOGUE.bodyByTaggedKey("sun.p3.m1");
        assertThat(moon.parent()).contains(earth.id());
        assertThat(moon.surfaceProfile()).isEqualTo(new DefinitionKey.SurfaceProfileId("rocky"));
        assertThat(moon.mapBinding()).isEqualTo(MapBinding.ofSurface(8, 1));
        assertThat(moon.oreRichness()).isEqualTo(new OreAmounts(0, 0, 19, 0, 27, 0));
    }

    @Test
    @DisplayName("Ordered 142-body canonical projection matches pinned topology SHA-256 to catch same-shape swaps")
    void protectsAgainstSameShapeBodySwapsWithPinnedOrderDigest() {
        var orderedBodies = new ArrayList<BodyDigestEntry>(CATALOGUE.bodies().size());
        for (var body : CATALOGUE.bodies()) {
            var ores = new LinkedHashMap<String, Integer>(OreKind.values().length);
            for (var kind : OreKind.values()) {
                ores.put(kind.key(), body.oreRichness().get(kind));
            }
            Integer moonOrd = body.location().moonOrdinal().isPresent()
                    ? body.location().moonOrdinal().getAsInt()
                    : null;
            orderedBodies.add(new BodyDigestEntry(
                    new LocationDigestEntry(
                            body.location().system().value(), body.location().planetOrdinal(), moonOrd),
                    body.surfaceProfile().value(),
                    body.mapBinding().variant(),
                    ores));
        }

        String actualSha256 = CanonicalJson.sha256Hex(orderedBodies);
        assertThat(actualSha256)
                .withFailMessage(
                        "Ordered 142-body canonical SHA-256 drifted (%s != %s); check universe.json for reordered or mutated planets/moons",
                        actualSha256, PINNED_CANONICAL_BODY_ORDER_SHA256)
                .isEqualTo(PINNED_CANONICAL_BODY_ORDER_SHA256);
    }

    private static Map<String, List<Integer>> orderedTopology() {
        var map = new LinkedHashMap<String, List<Integer>>();
        map.put("amnesty", List.of(3, 2, 4, 5, 1, 2, 8));
        map.put("phoenix", List.of(0, 0, 2, 4, 1));
        map.put("mirach", List.of(0, 2, 2, 5, 4));
        map.put("antares", List.of(0, 3, 1));
        map.put("orionis", List.of(2, 5, 3));
        map.put("lyrae", List.of(0, 1, 4, 2, 6, 2, 1));
        map.put("rigel", List.of(0, 3));
        map.put("sun", List.of(0, 0, 1, 2, 8, 6, 5, 2));
        return Collections.unmodifiableMap(map);
    }
}
