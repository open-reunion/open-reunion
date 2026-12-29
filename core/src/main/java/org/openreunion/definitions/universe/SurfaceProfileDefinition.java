package org.openreunion.definitions.universe;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.openreunion.definitions.DefinitionKey;

/**
 * Immutable planetary surface-profile definition pairing qualified physical classification key, colonisability, terrain
 * binding, and sparse facility output multipliers.
 *
 * <p>Enforces the ten qualified physical profile keys ({@code earth-like}..{@code no-atmosphere}) plus explicit
 * {@code unclassified} for source code {@code 11} ({@link SurfaceClassification#UNCLASSIFIED}). Omitted facility
 * entries denote forbidden placement (factor {@code 0}).
 */
public record SurfaceProfileDefinition(
        DefinitionKey.SurfaceProfileId id,
        int surfaceCode,
        SurfaceClassification classification,
        boolean colonisable,
        int terrainBinding,
        Map<DefinitionKey.FacilityTypeId, Integer> facilityOutputFactors) {

    public SurfaceProfileDefinition {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(classification, "classification");
        Objects.requireNonNull(facilityOutputFactors, "facilityOutputFactors");
        if (terrainBinding < 1) {
            throw new IllegalArgumentException("terrainBinding must be positive: " + terrainBinding);
        }
        String expectedSlug = expectedSlugForCode(surfaceCode);
        if (!id.value().equals(expectedSlug)) {
            throw new IllegalArgumentException("Surface profile id '" + id.value() + "' does not match surfaceCode "
                    + surfaceCode + " (expected '" + expectedSlug + "')");
        }
        SurfaceClassification expectedClassification =
                surfaceCode == 11 ? SurfaceClassification.UNCLASSIFIED : SurfaceClassification.CLASSIFIED;
        if (classification != expectedClassification) {
            throw new IllegalArgumentException("Surface profile " + surfaceCode + " (" + id.value()
                    + ") requires classification " + expectedClassification + " but got " + classification);
        }
        var copy = new LinkedHashMap<DefinitionKey.FacilityTypeId, Integer>(facilityOutputFactors.size());
        for (var entry : facilityOutputFactors.entrySet()) {
            DefinitionKey.FacilityTypeId key = Objects.requireNonNull(entry.getKey(), "facility key");
            Integer factor = Objects.requireNonNull(entry.getValue(), "facility factor");
            if (factor < 1) {
                throw new IllegalArgumentException("Sparse surface facility factor for " + key.value()
                        + " must be positive (omit forbidden entries): " + factor);
            }
            copy.put(key, factor);
        }
        facilityOutputFactors = Collections.unmodifiableMap(copy);
    }

    /** Returns the qualified semantic primary key for source surface code {@code 1..11}. */
    public static String expectedSlugForCode(int surfaceCode) {
        return switch (surfaceCode) {
            case 1 -> "earth-like";
            case 2 -> "gaseous";
            case 3 -> "icy";
            case 4 -> "watery";
            case 5 -> "tropical";
            case 6 -> "desert";
            case 7 -> "swampy";
            case 8 -> "rocky";
            case 9 -> "too-hot";
            case 10 -> "no-atmosphere";
            case 11 -> "unclassified";
            default -> throw new IllegalArgumentException("Surface code must be in 1..11: " + surfaceCode);
        };
    }

    /** Returns the positive output multiplier for {@code facilityType}, or {@code 0} when placement is forbidden. */
    public int facilityOutputFactor(DefinitionKey.FacilityTypeId facilityType) {
        Objects.requireNonNull(facilityType, "facilityType");
        return facilityOutputFactors.getOrDefault(facilityType, 0);
    }
}
