package org.openreunion.forces;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.facilities.FacilityCategory;
import org.openreunion.definitions.facilities.FacilityEffect;
import org.openreunion.definitions.facilities.FacilityTypeDefinition;
import org.openreunion.definitions.facilities.Footprint;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.testing.CoreTestCatalogues;

class LocalForceCapacityTest {
    private static final DefinitionCatalogue BASE_CATALOGUE = CoreTestCatalogues.minimal();
    private static final SystemId AMNESTY = new SystemId("amnesty");
    private static final BodyRef NEW_EARTH = BodyRef.planet(AMNESTY, 5);
    private static final BodyRef MOON = BodyRef.moon(AMNESTY, 5, 1);

    @Test
    @DisplayName("Newly created and re-created local forces initialise capacity to zero until qualified balance")
    void initialisesNewAndRecreatedLocalForcesToZeroCapacity() {
        var emptyForces = Forces.builder()
                .localForces(List.of())
                .garrisons(List.of())
                .foreignForces(List.of())
                .localAllocator(0L)
                .foreignAllocators(Map.of(new FactionId("jaanosian"), 0L))
                .fleetAccess(false)
                .groupKindPermissions(List.of(true, false, false, false))
                .build();

        // Uncolonised player miner station without a local force uses the 10,000 t station capacity;
        // unowned or zero-station bodies with no local force report 0 capacity.
        assertThat(BodyCapacityResolver.resolveCapacityTonnes(MOON, emptyForces, true, false, false, 1, false))
                .isEqualTo(10_000L);
        assertThat(BodyCapacityResolver.resolveCapacityTonnes(MOON, emptyForces, false, false, false, 1, false))
                .isZero();
        assertThat(BodyCapacityResolver.resolveCapacityTonnes(MOON, emptyForces, true, false, false, 0, false))
                .isZero();

        // Creating a fresh local force initialises capacityThousands to zero without balancing.
        Forces withNewForce = emptyForces.ensureLocalForceForBody(MOON);
        assertThat(withNewForce.localForceAt(MOON))
                .get()
                .satisfies(lf -> assertThat(lf.capacityThousands()).isZero());
        assertThat(BodyCapacityResolver.resolveCapacityTonnes(MOON, withNewForce, true, true, false, 1, false))
                .isZero();

        // Removing an active force with retained capacity 7 and re-creating gives 0 (never reuses prior backing).
        Forces balancedSeven = withNewForce.updateLocalForceCapacity(MOON, 7);
        assertThat(BodyCapacityResolver.resolveCapacityTonnes(MOON, balancedSeven, true, true, false, 1, false))
                .isEqualTo(7_000L);
        Forces removed = balancedSeven.removeLocalForce(MOON);
        assertThat(removed.localForceAt(MOON)).isEmpty();
        Forces recreated = removed.ensureLocalForceForBody(MOON);
        assertThat(recreated.localForceAt(MOON)).get().satisfies(lf -> {
            assertThat(lf.capacityThousands()).isZero();
            assertThat(recreated.localAllocator()).isGreaterThan(balancedSeven.localAllocator());
        });
    }

    @Test
    @DisplayName(
            "Qualified balance updates capacity from finished OreStorage facilities while preserving retained pre-balance reads")
    void updatesCapacityAtQualifiedBalanceOnly() {
        var storageType = new FacilityTypeId("mineral-storage");
        var storageDef = FacilityTypeDefinition.builder()
                .id(storageType)
                .category(FacilityCategory.MINING)
                .footprint(new Footprint(2, 2))
                .workerDemand(10)
                .energyDemand(5)
                .cost(2500)
                .powerPriority(1)
                .constructionDrawBound(10)
                .effects(List.of(new FacilityEffect.OreStorage(20)))
                .build();
        var catalogue = DefinitionCatalogue.builder()
                .systems(BASE_CATALOGUE.systems())
                .bodies(BASE_CATALOGUE.bodies())
                .surfaceProfiles(BASE_CATALOGUE.surfaceProfiles())
                .terrainPolicies(BASE_CATALOGUE.terrainPolicies())
                .inventions(BASE_CATALOGUE.inventions())
                .recipes(BASE_CATALOGUE.recipes())
                .facilityTypes(List.of(BASE_CATALOGUE.facilityTypes().getFirst(), storageDef))
                .factions(BASE_CATALOGUE.factions())
                .spaceClasses(BASE_CATALOGUE.spaceClasses())
                .groundClasses(BASE_CATALOGUE.groundClasses())
                .semanticFingerprint(CoreTestCatalogues.SYNTHETIC_FINGERPRINT)
                .build();

        var unitsZero = Forces.UnitCounts.zero();
        var baseForces = Forces.builder()
                .localForces(List.of())
                .garrisons(List.of())
                .foreignForces(List.of())
                .localAllocator(0L)
                .foreignAllocators(Map.of(new FactionId("jaanosian"), 0L))
                .fleetAccess(false)
                .groupKindPermissions(List.of(true, false, false, false))
                .build()
                .ensureLocalForceForBody(NEW_EARTH)
                .updateLocalForceCapacity(NEW_EARTH, 7);

        // Retained capacity 7,000 is used even if buildings on the body differ prior to balance.
        assertThat(BodyCapacityResolver.resolveCapacityTonnes(NEW_EARTH, baseForces, true, true, false, 0, false))
                .isEqualTo(7_000L);

        var unfinishedStorage = new FacilityInstallation(
                storageType,
                new FacilityInstallation.Site(NEW_EARTH, 1, 1),
                new FacilityInstallation.Work(10, 100),
                new FacilityInstallation.Operation(false, 0, 0, 0));
        var finishedStorage = new FacilityInstallation(
                storageType,
                new FacilityInstallation.Site(NEW_EARTH, 5, 5),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 10, 0, 100));

        int expectedThousands = BodyCapacityResolver.computeStorageThousands(
                NEW_EARTH, List.of(unfinishedStorage, finishedStorage), catalogue);
        assertThat(expectedThousands).isEqualTo(20);

        Forces refreshed = baseForces.updateLocalForceCapacity(NEW_EARTH, expectedThousands);
        assertThat(BodyCapacityResolver.resolveCapacityTonnes(NEW_EARTH, refreshed, true, true, false, 0, false))
                .isEqualTo(20_000L);
        assertThat(unitsZero.counts()).hasSize(8);
    }

    @Test
    @DisplayName(
            "Station-expansion Improvement gives 10,000 t per droid on uncolonised or pending colony bodies while preserving ordinary zero backing")
    void stationExpansionCapacityPrecedence() {
        var baseForces = Forces.builder()
                .localForces(List.of())
                .garrisons(List.of())
                .foreignForces(List.of())
                .localAllocator(0L)
                .foreignAllocators(Map.of(new FactionId("jaanosian"), 0L))
                .fleetAccess(false)
                .groupKindPermissions(List.of(true, false, false, false))
                .build();

        // Uncolonised player station without local force uses 10,000 * droids when expansion is enabled; 0 when no
        // droids.
        assertThat(BodyCapacityResolver.resolveCapacityTonnes(MOON, baseForces, true, false, false, 2, true))
                .isEqualTo(20_000L);
        assertThat(BodyCapacityResolver.resolveCapacityTonnes(MOON, baseForces, true, false, false, 0, true))
                .isZero();

        // Pending colony (already created ordinary local force with capacity 0) still uses 10,000 * droids with
        // expansion on,
        // while ordinary force capacity remains 0 with expansion off.
        Forces pending = baseForces.ensureLocalForceForBody(MOON);
        assertThat(BodyCapacityResolver.resolveCapacityTonnes(MOON, pending, true, false, true, 2, true))
                .isEqualTo(20_000L);
        assertThat(BodyCapacityResolver.resolveCapacityTonnes(MOON, pending, true, false, true, 2, false))
                .isZero();
    }

    @Test
    @DisplayName(
            "Pending founding body with zero deployed droids grants 10,000 t station capacity when expansion is enabled and 0 t when disabled")
    void pendingFoundingWithZeroDroidsUsesMinimumOneDroidFloorOnlyWhenEnabled() {
        var baseForces = Forces.builder()
                .localForces(List.of())
                .garrisons(List.of())
                .foreignForces(List.of())
                .localAllocator(0L)
                .foreignAllocators(Map.of(new FactionId("jaanosian"), 0L))
                .fleetAccess(false)
                .groupKindPermissions(List.of(true, false, false, false))
                .build();
        Forces pending = baseForces.ensureLocalForceForBody(MOON);

        assertThat(BodyCapacityResolver.resolveCapacityTonnes(MOON, pending, true, false, true, 0, true))
                .isEqualTo(10_000L);
        assertThat(BodyCapacityResolver.resolveCapacityTonnes(MOON, pending, true, false, true, 0, false))
                .isZero();
    }
}
