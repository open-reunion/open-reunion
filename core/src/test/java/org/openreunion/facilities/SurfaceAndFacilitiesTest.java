package org.openreunion.facilities;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.ItemId;
import org.openreunion.definitions.DefinitionKey.SurfaceProfileId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.facilities.BuildPrerequisites;
import org.openreunion.definitions.facilities.FacilityCategory;
import org.openreunion.definitions.facilities.FacilityEffect;
import org.openreunion.definitions.facilities.FacilityTypeDefinition;
import org.openreunion.definitions.facilities.Footprint;
import org.openreunion.definitions.universe.BodyDefinition;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.definitions.universe.MapBinding;
import org.openreunion.definitions.universe.SurfaceClassification;
import org.openreunion.definitions.universe.SurfaceProfileDefinition;
import org.openreunion.definitions.universe.SystemDefinition;
import org.openreunion.definitions.universe.TerrainPolicy;
import org.openreunion.entity.EntityId;
import org.openreunion.forces.Forces;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.personnel.PersonnelCatalogue;
import org.openreunion.personnel.PersonnelState;
import org.openreunion.random.DrawTapeEntry;
import org.openreunion.random.DrawTapeRandom;
import org.openreunion.stores.OreStock;
import org.openreunion.stores.StorageAlertState;
import org.openreunion.stores.Stores;
import org.openreunion.testing.CoreTestCatalogues;
import org.openreunion.treasury.Treasury;

class SurfaceAndFacilitiesTest {
    private static final SystemId AMNESTY = new SystemId("amnesty");
    private static final BodyRef.Planet HOME = BodyRef.planet(AMNESTY, 5);
    private static final BodyRef MOON = BodyRef.moon(AMNESTY, 5, 1);

    private static final FacilityTypeId COMMAND_CENTRE = new FacilityTypeId("command-centre");
    private static final FacilityTypeId WINDTRAP = new FacilityTypeId("windtrap");
    private static final FacilityTypeId BUILDER_PLANT = new FacilityTypeId("builder-plant");
    private static final FacilityTypeId HOSPITAL = new FacilityTypeId("hospital");
    private static final FacilityTypeId HOUSING = new FacilityTypeId("housing");
    private static final FacilityTypeId MINE = new FacilityTypeId("mine");
    private static final FacilityTypeId DERRICK = new FacilityTypeId("derrick");
    private static final FacilityTypeId STORAGE_BAY = new FacilityTypeId("storage-bay");
    private static final FacilityTypeId ION_CANNON = new FacilityTypeId("ion-cannon");
    private static final FacilityTypeId MINER_STATION = new FacilityTypeId("miner-station");

    @Test
    @DisplayName(
            "SurfaceCoordinates wraps registration cells to zero at map boundary while keeping validation cells 1-based")
    void distinguishesValidationFromRegistrationCoordinates() {
        assertThat(SurfaceCoordinates.deltaX(93)).isZero();
        assertThat(SurfaceCoordinates.deltaY(53)).isZero();
        assertThat(SurfaceCoordinates.deltaX(77)).isEqualTo(-16);
        assertThat(SurfaceCoordinates.deltaY(37)).isEqualTo(-16);
        assertThat(SurfaceCoordinates.validationCell(181, 53, 0, 9)).isEqualTo(9);
        assertThat(SurfaceCoordinates.registrationCell(181, 53, 0, 9)).isZero();
        assertThat(SurfaceCoordinates.validationCell(93, 93, 2, 10)).isEqualTo(3);
        assertThat(SurfaceCoordinates.registrationCell(93, 93, 2, 10)).isEqualTo(3);
        assertThat(SurfaceCoordinates.validationColumn(93, 0, 16)).isEqualTo(1);
        assertThat(SurfaceCoordinates.validationColumn(109, 2, 16)).isEqualTo(4);
        assertThat(SurfaceCoordinates.validationRow(53, 0, 16)).isEqualTo(1);
        assertThat(SurfaceCoordinates.validationRow(69, 3, 16)).isEqualTo(5);
        assertThat(SurfaceCoordinates.validationCell(77, 93, 0, 16)).isZero();
        assertThat(SurfaceCoordinates.registrationCell(77, 93, 0, 16)).isZero();
        assertThatThrownBy(() -> SurfaceCoordinates.validationCell(93, 93, 0, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SurfaceCoordinates.registrationCell(93, 93, 0, -1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName(
            "Placement enforces prerequisites, terrain bounds, and facility limits before debiting credits or drawing housing RNG")
    void placementEnforcesPrerequisitesAndLimitBeforePayment() {
        var catalogue = richCatalogue();
        var map = emptyMap(16, 16);
        byte[] mapTiles = map.tiles();
        mapTiles[(5 * 16) + 5] = 1; // Block cell (col=6, row=6) via TerrainPolicy binding 1.
        var blockedMap = SurfaceTerrain.fromGrid(16, 16, mapTiles);

        var personnel = PersonnelState.initial();
        var treasury = new Treasury(500_000L, 0);
        var forces = emptyForces().ensureLocalForceForBody(HOME);
        var manager = FacilityManager.empty();

        // Missing Builder refused without spend.
        var noBuilder = manager.placeFacility(
                context(
                        catalogue,
                        HOME,
                        WINDTRAP,
                        1,
                        1,
                        blockedMap,
                        true,
                        true,
                        true,
                        50,
                        Map.of(),
                        personnel,
                        treasury,
                        forces,
                        5_000,
                        0,
                        false,
                        false,
                        false),
                new DrawTapeRandom(List.of()));
        assertThat(noBuilder.outcome()).isEqualTo(PlacementOutcome.NO_BUILDER_HIRED);
        assertThat(treasury.credits()).isEqualTo(500_000L);

        // Zero-experience appointed Builder is also refused without spend or RNG.
        var zeroExpMemories = PersonnelCatalogue.allCandidates().stream()
                .map(c -> new PersonnelState.CandidateMemory(c.id(), c.startingExperience(), c.startingSkills()))
                .toList();
        var zeroExpBuilder = new PersonnelState(
                zeroExpMemories,
                Map.of(StaffRole.BUILDER, "arwen-nielson"),
                Map.of(StaffRole.BUILDER, 0),
                DisciplineLevels.ZERO,
                Map.of(),
                Optional.empty(),
                0);
        var zeroExpRefusal = manager.placeFacility(
                context(
                        catalogue,
                        HOME,
                        WINDTRAP,
                        1,
                        1,
                        blockedMap,
                        true,
                        true,
                        true,
                        50,
                        Map.of(),
                        zeroExpBuilder,
                        treasury,
                        forces,
                        5_000,
                        0,
                        false,
                        false,
                        false),
                new DrawTapeRandom(List.of()));
        assertThat(zeroExpRefusal.outcome()).isEqualTo(PlacementOutcome.NO_BUILDER_HIRED);
        assertThat(treasury.credits()).isEqualTo(500_000L);

        // Hire grade-1 builder Arwen Nielson (rank 1).
        personnel.hire("arwen-nielson", treasury);
        long creditsAfterBuilder = treasury.credits();

        // Missing required rank-2 builder or required invention for Ion Cannon refused cleanly.
        assertThat(manager.placeFacility(
                                context(
                                        catalogue,
                                        HOME,
                                        ION_CANNON,
                                        1,
                                        1,
                                        blockedMap,
                                        true,
                                        true,
                                        true,
                                        50,
                                        Map.of(),
                                        personnel,
                                        treasury,
                                        forces,
                                        5_000,
                                        0,
                                        false,
                                        false,
                                        false),
                                new DrawTapeRandom(List.of()))
                        .outcome())
                .isEqualTo(PlacementOutcome.PREREQUISITE_NOT_MET);
        assertThat(treasury.credits()).isEqualTo(creditsAfterBuilder);

        // Blocked terrain cell (6,6) refuses 2x2 Windtrap at (5,5) without payment or RNG.
        assertThat(manager.placeFacility(
                                context(
                                        catalogue,
                                        HOME,
                                        WINDTRAP,
                                        5,
                                        5,
                                        blockedMap,
                                        true,
                                        true,
                                        true,
                                        50,
                                        Map.of(),
                                        personnel,
                                        treasury,
                                        forces,
                                        5_000,
                                        0,
                                        false,
                                        false,
                                        false),
                                new DrawTapeRandom(List.of()))
                        .outcome())
                .isEqualTo(PlacementOutcome.TERRAIN_BLOCKED);
        assertThat(treasury.credits()).isEqualTo(creditsAfterBuilder);

        // Manual placement of Command Centre or Miner Station refused cleanly.
        assertThat(manager.placeFacility(
                                context(
                                        catalogue,
                                        HOME,
                                        COMMAND_CENTRE,
                                        1,
                                        1,
                                        blockedMap,
                                        true,
                                        true,
                                        true,
                                        50,
                                        Map.of(),
                                        personnel,
                                        treasury,
                                        forces,
                                        5_000,
                                        0,
                                        false,
                                        false,
                                        false),
                                new DrawTapeRandom(List.of()))
                        .outcome())
                .isEqualTo(PlacementOutcome.NOT_MANUALLY_BUILDABLE);
        assertThat(manager.placeFacility(
                                context(
                                        catalogue,
                                        HOME,
                                        MINER_STATION,
                                        1,
                                        1,
                                        blockedMap,
                                        true,
                                        true,
                                        true,
                                        50,
                                        Map.of(),
                                        personnel,
                                        treasury,
                                        forces,
                                        5_000,
                                        0,
                                        false,
                                        false,
                                        false),
                                new DrawTapeRandom(List.of()))
                        .outcome())
                .isEqualTo(PlacementOutcome.NOT_MANUALLY_BUILDABLE);

        // Derrick refused when detoxin richness < 10.
        assertThat(manager.placeFacility(
                                context(
                                        catalogue,
                                        HOME,
                                        DERRICK,
                                        1,
                                        1,
                                        blockedMap,
                                        true,
                                        true,
                                        true,
                                        9,
                                        Map.of(),
                                        personnel,
                                        treasury,
                                        forces,
                                        5_000,
                                        0,
                                        false,
                                        false,
                                        false),
                                new DrawTapeRandom(List.of()))
                        .outcome())
                .isEqualTo(PlacementOutcome.PREREQUISITE_NOT_MET);

        // Fill 1,000 facilities manually using synthetic limit -> 1,001st housing placement MUST fail BEFORE payment or
        // housing RNG.
        for (int i = 0; i < 1_000; i++) {
            manager.addSeeded(
                    WINDTRAP,
                    new FacilityInstallation.Site(HOME, 255, 255),
                    new FacilityInstallation.Work(0, 40),
                    new FacilityInstallation.Operation(true, 15, 0, 100));
        }
        var emptyDrawTape = new DrawTapeRandom(List.of());
        long beforeLimit = treasury.credits();
        var atStandardLimit = manager.placeFacility(
                context(
                        catalogue,
                        HOME,
                        HOUSING,
                        1,
                        1,
                        blockedMap,
                        true,
                        true,
                        true,
                        50,
                        Map.of(),
                        personnel,
                        treasury,
                        forces,
                        5_000,
                        0,
                        false,
                        true,
                        true),
                emptyDrawTape);
        assertThat(atStandardLimit.outcome()).isEqualTo(PlacementOutcome.BUILDING_LIMIT_REACHED);
        assertThat(atStandardLimit.populationDelta()).isZero();
        assertThat(atStandardLimit.continueBuildMode()).isFalse();
        assertThat(treasury.credits()).isEqualTo(beforeLimit);
        assertThat(emptyDrawTape.drawCount()).isZero();

        // Enabling EXTENDED_BUILDINGS lifts the standard cap and activates housing bonus + Shift-repeat check.
        var rng = new DrawTapeRandom(List.of(
                new DrawTapeEntry.Word(60, 10), new DrawTapeEntry.Word(80, 15), new DrawTapeEntry.Word(500, 200)));
        var extendedPlace = manager.placeFacility(
                context(
                        catalogue,
                        HOME,
                        HOUSING,
                        1,
                        1,
                        blockedMap,
                        true,
                        true,
                        true,
                        50,
                        Map.of(),
                        personnel,
                        treasury,
                        forces,
                        5_000,
                        0,
                        true,
                        true,
                        true),
                rng);
        assertThat(extendedPlace.outcome()).isEqualTo(PlacementOutcome.PLACED);
        assertThat(extendedPlace.populationDelta()).isEqualTo(1_000);
        assertThat(extendedPlace.continueBuildMode()).isTrue();
        assertThat(treasury.credits()).isEqualTo(beforeLimit - 5_000L);
    }

    @Test
    @DisplayName(
            "Balance retains storage capacity summed before brownouts, keeps unpowered samples, and matches two-stage working and 16-bit Builder Plant vectors")
    void balancePreservesPreSheddingStorageTwoStageWorkingAndNarrowing() {
        var catalogue = richCatalogue();
        var forces = emptyForces().ensureLocalForceForBody(HOME);
        var manager = FacilityManager.empty();

        // Storage capacity sums before low-priority shedding even when storage-bay is unpowered later.
        manager.addSeeded(
                WINDTRAP,
                new FacilityInstallation.Site(HOME, 1, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(false, 0, 0, 0)); // 1200 supply
        manager.addSeeded(
                STORAGE_BAY,
                new FacilityInstallation.Site(HOME, 3, 1),
                new FacilityInstallation.Work(0, 40),
                new FacilityInstallation.Operation(true, 99, 88, 77)); // priority 1, 20k storage
        manager.addSeeded(
                HOSPITAL,
                new FacilityInstallation.Site(HOME, 8, 1),
                new FacilityInstallation.Work(0, 40),
                new FacilityInstallation.Operation(true, 10, 10, 10)); // priority 4

        // With solar=0, windtrap produces S <= ~1200 while storage+hospital demand more than 2*S if workers/energy
        // exceed 2*S:
        // Verify storage capacity is 20 (20,000 t) regardless of whether storage-bay is shed!
        var forcesAfter = manager.balanceBody(HOME, catalogue, forces, 1_000, 0);
        assertThat(forcesAfter.localForceAt(HOME))
                .get()
                .satisfies(lf -> assertThat(lf.capacityThousands()).isEqualTo(20));

        // Exact two-stage working vector: S=2, E=3, P=2, D=7 -> working = 18 (not 19).
        // Build custom facility types for this exact arithmetic vector.
        var customWind = FacilityTypeDefinition.builder()
                .id(new FacilityTypeId("custom-gen"))
                .category(FacilityCategory.POWER)
                .footprint(new Footprint(2, 2))
                .workerDemand(4)
                .energyDemand(0)
                .cost(100)
                .powerPriority(255)
                .constructionDrawBound(10)
                .effects(List.of(new FacilityEffect.PowerGeneration(7))) // floor(7 * 2 / 7) * 100 / 100 = 2
                .build();
        var customConsumer = FacilityTypeDefinition.builder()
                .id(new FacilityTypeId("custom-load"))
                .category(FacilityCategory.INDUSTRY)
                .footprint(new Footprint(2, 2))
                .workerDemand(3) // total workerDemand = 4 + 3 = 7 = D
                .energyDemand(11) // floor(11 * 2 / 7) = 3 = E; 2*S = 4 >= 3 so stays powered!
                .cost(100)
                .powerPriority(5)
                .constructionDrawBound(10)
                .build();
        var customCat = customCatalogueWith(List.of(customWind, customConsumer));
        var twoStageMgr = FacilityManager.empty();
        var genId = twoStageMgr.addSeeded(
                customWind.id(),
                new FacilityInstallation.Site(HOME, 1, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(false, 0, 0, 0));
        var loadId = twoStageMgr.addSeeded(
                customConsumer.id(),
                new FacilityInstallation.Site(HOME, 5, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(false, 0, 0, 0));
        twoStageMgr.balanceBody(HOME, customCat, emptyForces().ensureLocalForceForBody(HOME), 2, 0);
        assertThat(twoStageMgr.find(genId).orElseThrow().operation().powered()).isTrue();
        assertThat(twoStageMgr.find(loadId).orElseThrow().operation().working()).isEqualTo(18);

        // Unpowered tie-breaking & retained sample preservation: shedding only the LAST tied priority-1 building
        // drops total energy demand from 8 to 4 <= 2*S(6), keeping the first priority-1 powered and preserving
        // the unpowered building's prior workers/energy/working values verbatim.
        var tieConsumer = FacilityTypeDefinition.builder()
                .id(new FacilityTypeId("tie-low"))
                .category(FacilityCategory.INDUSTRY)
                .footprint(new Footprint(2, 2))
                .workerDemand(0)
                .energyDemand(8)
                .cost(100)
                .powerPriority(1)
                .constructionDrawBound(10)
                .build();
        var tieCat = customCatalogueWith(List.of(customWind, tieConsumer));
        var tieMgr = FacilityManager.empty();
        var firstPriorityOne = tieMgr.addSeeded(
                tieConsumer.id(),
                new FacilityInstallation.Site(HOME, 1, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(false, 5, 6, 7));
        var lastPriorityOne = tieMgr.addSeeded(
                tieConsumer.id(),
                new FacilityInstallation.Site(HOME, 4, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(false, 8, 9, 10));
        tieMgr.addSeeded(
                customWind.id(),
                new FacilityInstallation.Site(HOME, 8, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(false, 0, 0, 0));
        tieMgr.balanceBody(HOME, tieCat, emptyForces().ensureLocalForceForBody(HOME), 2, 0);
        assertThat(tieMgr.find(firstPriorityOne).orElseThrow().operation().powered())
                .isTrue();
        assertThat(tieMgr.find(lastPriorityOne).orElseThrow().operation())
                .isEqualTo(new FacilityInstallation.Operation(false, 8, 9, 10));

        // Full watched surface retains unplaced (255, 255) record rather than dropping, then places later with 0
        // RNG/cost.
        var fullTiles = new byte[4 * 4];
        Arrays.fill(fullTiles, (byte) 1);
        var fullTerrain = SurfaceTerrain.fromGrid(4, 4, fullTiles);
        var autoRng = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(60, 0), new DrawTapeEntry.Word(80, 0)));
        EntityId unplacedId = tieMgr.placeAutoFacility(
                        HOME, tieConsumer.id(), tieCat, Optional.of(fullTerrain), 1_000, autoRng)
                .orElseThrow();
        assertThat(tieMgr.find(unplacedId).orElseThrow().site().column()).isEqualTo(255);
        var openTerrain = SurfaceTerrain.fromGrid(16, 16, new byte[16 * 16]);
        tieMgr.placeUnplacedOnSurface(HOME, tieCat, openTerrain);
        assertThat(tieMgr.find(unplacedId).orElseThrow().site().column()).isLessThan(255);

        // Exact Builder Plant 16-bit signed narrowing: baseOutput 780, output 50, working 100 -> -265; output 100 ->
        // 124.
        var bpCat = richCatalogue();
        var bpMgr50 = FacilityManager.empty();
        bpMgr50.addSeeded(
                WINDTRAP,
                new FacilityInstallation.Site(HOME, 1, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(false, 0, 0, 0));
        bpMgr50.addSeeded(
                BUILDER_PLANT,
                new FacilityInstallation.Site(HOME, 4, 1),
                new FacilityInstallation.Work(0, 50),
                new FacilityInstallation.Operation(false, 0, 0, 0));
        bpMgr50.balanceBody(HOME, bpCat, emptyForces().ensureLocalForceForBody(HOME), 10_000, 0);
        assertThat(bpMgr50.constructionPower(HOME)).isEqualTo(-265);

        var bpMgr100 = FacilityManager.empty();
        bpMgr100.addSeeded(
                WINDTRAP,
                new FacilityInstallation.Site(HOME, 1, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(false, 0, 0, 0));
        bpMgr100.addSeeded(
                BUILDER_PLANT,
                new FacilityInstallation.Site(HOME, 4, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(false, 0, 0, 0));
        bpMgr100.balanceBody(HOME, bpCat, emptyForces().ensureLocalForceForBody(HOME), 10_000, 0);
        assertThat(bpMgr100.constructionPower(HOME)).isEqualTo(124);
    }

    @Test
    @DisplayName(
            "Ordered hourly construction uses each building's actual moon or planet build power and refreshes balance at 80, 40, and 0")
    void orderedConstructionUsesActualBodyAndRefreshesAtThresholds() {
        var catalogue = richCatalogue();
        var forces = emptyForces().ensureLocalForceForBody(HOME).ensureLocalForceForBody(MOON);
        var personnel = PersonnelState.initial();
        var treasury = new Treasury(100_000L, 0);
        personnel.hire("arwen-nielson", treasury); // grade 1, exp 10

        var manager = FacilityManager.empty();
        manager.setConstructionPower(HOME, 15_000); // high buildPower on HOME
        manager.setConstructionPower(MOON, 0); // low buildPower on MOON

        // work(HOME) = ((15000 + 4000) + 10*100) / 1500 / 2 = 20000 / 1500 / 2 = 6
        // work(MOON) = (4000 + 1000) / 1500 / 2 = 1
        var homeBldg = manager.addSeeded(
                WINDTRAP,
                new FacilityInstallation.Site(HOME, 1, 1),
                new FacilityInstallation.Work(82, 50),
                new FacilityInstallation.Operation(false, 0, 0, 0));
        var moonBldg = manager.addSeeded(
                WINDTRAP,
                new FacilityInstallation.Site(MOON, 1, 1),
                new FacilityInstallation.Work(10, 50),
                new FacilityInstallation.Operation(false, 0, 0, 0));

        // 1 hour: HOME drops 82 -> 76 (crosses < 80 -> triggers balance!); MOON drops 10 -> 9.
        manager.advanceConstructionHour(
                catalogue,
                personnel,
                forces,
                _ -> 1_000,
                _ -> 0,
                new DrawTapeRandom(List.of(new DrawTapeEntry.Word(10, 0), new DrawTapeEntry.Word(10, 0))));
        assertThat(manager.find(homeBldg).orElseThrow().work().remaining()).isEqualTo(76);
        assertThat(manager.find(moonBldg).orElseThrow().work().remaining()).isEqualTo(9);
        assertThat(manager.constructionPower(HOME)).isZero(); // reset by balance triggered at < 80
    }

    @Test
    @DisplayName(
            "Negative construction power stalls work at zero decrement while consuming the hourly draw, and FacilityInstallation.Work enforces 0..255")
    void negativeConstructionPowerStallsWithoutExceedingByteBound() {
        var catalogue = richCatalogue();
        var forces = emptyForces().ensureLocalForceForBody(HOME);
        var personnel = PersonnelState.initial();
        var treasury = new Treasury(100_000L, 0);
        personnel.hire("elanor-brady", treasury); // grade 2, exp 20

        assertThatThrownBy(() -> new FacilityInstallation.Work(-1, 50)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new FacilityInstallation.Work(256, 50)).isInstanceOf(IllegalArgumentException.class);

        var manager = FacilityManager.empty();
        var bldg = manager.addSeeded(
                WINDTRAP,
                new FacilityInstallation.Site(HOME, 1, 1),
                new FacilityInstallation.Work(255, 50),
                new FacilityInstallation.Operation(false, 0, 0, 0));

        // P = -8000, rank 2, exp 20 -> (-4000 + 2000) / 1500 = -1 -> clamped to 0, still consumes draw!
        manager.setConstructionPower(HOME, -8_000);
        var negTape = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(10, 0)));
        manager.advanceConstructionHour(catalogue, personnel, forces, _ -> 1_000, _ -> 0, negTape);
        assertThat(negTape.drawCount()).isEqualTo(1L);
        assertThat(manager.find(bldg).orElseThrow().work().remaining()).isEqualTo(255);

        // P = 28768 wraps (short)(28768 + 4000) = -32768 -> negative work -> clamped to 0, still consumes draw!
        manager.setConstructionPower(HOME, 28_768);
        var wrapTape = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(10, 0)));
        manager.advanceConstructionHour(catalogue, personnel, forces, _ -> 1_000, _ -> 0, wrapTape);
        assertThat(wrapTape.drawCount()).isEqualTo(1L);
        assertThat(manager.find(bldg).orElseThrow().work().remaining()).isEqualTo(255);

        // Recover power to 0 -> rank 2 exp 20 advances by (4000 + 2000) / 1500 = 4 -> 255 -> 251.
        manager.setConstructionPower(HOME, 0);
        var recoverTape = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(10, 0)));
        manager.advanceConstructionHour(catalogue, personnel, forces, _ -> 1_000, _ -> 0, recoverTape);
        assertThat(manager.find(bldg).orElseThrow().work().remaining()).isEqualTo(251);
    }

    @Test
    @DisplayName(
            "Demolition refuses Command Centre and unfinished facilities, charges 2,000 signed Credits, and returns excess droids")
    void demolitionReturnsSpareDroidsAndChargesTwoThousandSignedCredits() {
        var catalogue = richCatalogue();
        var forces = emptyForces().ensureLocalForceForBody(HOME);
        var stores = new Stores(HOME, OreStock.ZERO, Map.of(), Map.of(), new StorageAlertState());
        var treasury = new Treasury(500L, 0); // < 2,000 still allowed as signed -2,000 deduction
        var manager = FacilityManager.empty();

        var cc = manager.addSeeded(
                COMMAND_CENTRE,
                new FacilityInstallation.Site(HOME, 1, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 900, 0, 100));
        var unfinished = manager.addSeeded(
                WINDTRAP,
                new FacilityInstallation.Site(HOME, 6, 1),
                new FacilityInstallation.Work(50, 100),
                new FacilityInstallation.Operation(false, 0, 0, 0));
        var finishedWind = manager.addSeeded(
                WINDTRAP,
                new FacilityInstallation.Site(HOME, 9, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 15, 0, 100));
        var finishedMine = manager.addSeeded(
                MINE,
                new FacilityInstallation.Site(HOME, 12, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 0, 0, 100));

        assertThat(manager.demolish(cc, HOME, catalogue, treasury, stores, forces, 1_000, 0, 2)
                        .outcome())
                .isEqualTo(DemolitionOutcome.CANNOT_DEMOLISH_COMMAND_CENTRE);
        assertThat(manager.demolish(unfinished, HOME, catalogue, treasury, stores, forces, 1_000, 0, 2)
                        .outcome())
                .isEqualTo(DemolitionOutcome.FACILITY_UNFINISHED);
        assertThat(treasury.credits()).isEqualTo(500L);

        // Body has 1 finished mine (capacity 1) and 2 deployed droids! Even demolishing Windtrap returns 1 excess
        // droid.
        var windResult = manager.demolish(finishedWind, HOME, catalogue, treasury, stores, forces, 1_000, 0, 2);
        assertThat(windResult.outcome()).isEqualTo(DemolitionOutcome.DEMOLISHED);
        assertThat(windResult.updatedBodyDroids()).isEqualTo(1);
        assertThat(stores.itemCount(new ItemId("miner-droid"))).isEqualTo(1);
        assertThat(treasury.credits()).isEqualTo(-1_500L);

        // Now body has 1 mine and 1 droid; demolishing the mine leaves 0 mines and returns that 1 droid too.
        var mineResult = manager.demolish(finishedMine, HOME, catalogue, treasury, stores, forces, 1_000, 0, 1);
        assertThat(mineResult.outcome()).isEqualTo(DemolitionOutcome.DEMOLISHED);
        assertThat(mineResult.updatedBodyDroids()).isZero();
        assertThat(stores.itemCount(new ItemId("miner-droid"))).isEqualTo(2);
        assertThat(treasury.credits()).isEqualTo(-3_500L);
    }

    @Test
    @DisplayName("Required invention gate accepts only DONE knowledge and rejects AVAILABLE and other states")
    void requiredInventionRequiresDoneKnowledge() {
        var catalogue = richCatalogue();
        var terrain = emptyMap(16, 16);
        var personnel = PersonnelState.initial();
        var treasury = new Treasury(300_000L, 0);
        var forces = emptyForces().ensureLocalForceForBody(HOME);
        var manager = FacilityManager.empty();

        // Grade-2 builder satisfies ION_CANNON rank gate so only requiredInvention is tested.
        personnel.hire("elanor-brady", treasury);
        long creditsBefore = treasury.credits();
        var satellite = new InventionId("satellite");

        var missingRng = new DrawTapeRandom(List.of());
        assertThat(manager.placeFacility(
                                context(
                                        catalogue,
                                        HOME,
                                        ION_CANNON,
                                        1,
                                        1,
                                        terrain,
                                        true,
                                        true,
                                        true,
                                        50,
                                        Map.of(),
                                        personnel,
                                        treasury,
                                        forces,
                                        5_000,
                                        0,
                                        false,
                                        false,
                                        false),
                                missingRng)
                        .outcome())
                .isEqualTo(PlacementOutcome.PREREQUISITE_NOT_MET);
        assertThat(missingRng.drawCount()).isZero();

        for (ResearchKnowledge state : ResearchKnowledge.values()) {
            if (state == ResearchKnowledge.DONE) {
                continue;
            }
            var rejectedRng = new DrawTapeRandom(List.of());
            var refused = manager.placeFacility(
                    context(
                            catalogue,
                            HOME,
                            ION_CANNON,
                            1,
                            1,
                            terrain,
                            true,
                            true,
                            true,
                            50,
                            Map.of(satellite, state),
                            personnel,
                            treasury,
                            forces,
                            5_000,
                            0,
                            false,
                            false,
                            false),
                    rejectedRng);
            assertThat(refused.outcome())
                    .as("Expected PREREQUISITE_NOT_MET for knowledge state %s", state)
                    .isEqualTo(PlacementOutcome.PREREQUISITE_NOT_MET);
            assertThat(treasury.credits()).isEqualTo(creditsBefore);
            assertThat(rejectedRng.drawCount()).isZero();
        }

        var placedRng = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(60, 10), new DrawTapeEntry.Word(80, 15)));
        var placed = manager.placeFacility(
                context(
                        catalogue,
                        HOME,
                        ION_CANNON,
                        1,
                        1,
                        terrain,
                        true,
                        true,
                        true,
                        50,
                        Map.of(satellite, ResearchKnowledge.DONE),
                        personnel,
                        treasury,
                        forces,
                        5_000,
                        0,
                        false,
                        false,
                        false),
                placedRng);
        assertThat(placed.outcome()).isEqualTo(PlacementOutcome.PLACED);
        assertThat(placed.facilityId()).isPresent();
        assertThat(treasury.credits()).isEqualTo(creditsBefore - 120_000L);
        assertThat(placedRng.drawCount()).isEqualTo(2L);
    }

    @Test
    @DisplayName(
            "SurfaceTerrain.findBuildSpot probes concentric rings in exact top/bottom then interior left/right order and respects centreColumn radius bound")
    void findBuildSpotFollowsExactRingOrderAndBounds() {
        boolean[] blocked = new boolean[TerrainPolicy.TILE_COUNT];
        blocked[1] = true;
        var policy = new TerrainPolicy(1, blocked);
        var unit = new Footprint(1, 1);

        // 5x5 map with 1x1 footprint -> centreColumn = 2, centreRow = 2; searches radius 0 and radius 1 only.
        var fiveByFive = emptyMap(5, 5);
        var occupied = new ArrayList<SurfaceTerrain.OccupiedFootprint>();
        occupied.add(new SurfaceTerrain.OccupiedFootprint(255, 255, unit)); // Unplaced sentinel is ignored.
        var discovered = new ArrayList<List<Integer>>();
        while (true) {
            Optional<int[]> spot = fiveByFive.findBuildSpot(policy, occupied, unit);
            if (spot.isEmpty()) {
                break;
            }
            int col = spot.get()[0];
            int row = spot.get()[1];
            discovered.add(List.of(col, row));
            occupied.add(new SurfaceTerrain.OccupiedFootprint(col, row, unit));
        }
        assertThat(discovered)
                .containsExactly(
                        List.of(2, 2),
                        List.of(1, 1),
                        List.of(1, 3),
                        List.of(2, 1),
                        List.of(2, 3),
                        List.of(3, 1),
                        List.of(3, 3),
                        List.of(1, 2),
                        List.of(3, 2));

        // 4x8 tall map with 1x1 footprint -> centreColumn = 2, centreRow = 4; stops at radius < 2.
        var tallMap = emptyMap(4, 8);
        var tallTiles = tallMap.tiles();
        for (int row = 3; row <= 5; row++) {
            for (int col = 1; col <= 3; col++) {
                tallTiles[((row - 1) * 4) + (col - 1)] = 1;
            }
        }
        var blockedCentreTall = SurfaceTerrain.fromGrid(4, 8, tallTiles);
        assertThat(blockedCentreTall.findBuildSpot(policy, List.of(), unit)).isEmpty();

        // 1x1 map and oversized footprint yield centreColumn <= 0 -> empty.
        assertThat(emptyMap(1, 1).findBuildSpot(policy, List.of(), unit)).isEmpty();
        assertThat(emptyMap(3, 3).findBuildSpot(policy, List.of(), new Footprint(4, 4)))
                .isEmpty();

        // Blocked terrain tiles are skipped without aborting the ring scan.
        var partialTiles = new byte[5 * 5];
        partialTiles[(1 * 5) + 1] = 1; // Block (2,2)
        partialTiles[(0 * 5) + 0] = 1; // Block (1,1)
        var partial = SurfaceTerrain.fromGrid(5, 5, partialTiles);
        assertThat(partial.findBuildSpot(policy, List.of(), unit)).contains(new int[] {1, 3});
    }

    @Test
    @DisplayName(
            "Extended buildings remove the 32,766 cap for manual and auto placement while standard mode remains capped at 1,000")
    void extendedBuildingsAllowPlacementPast32766WhileStandardCapsAt1000() {
        var catalogue = richCatalogue();
        var terrain = emptyMap(16, 16);
        var personnel = PersonnelState.initial();
        var treasury = new Treasury(500_000L, 0);
        personnel.hire("arwen-nielson", treasury);
        var forces = emptyForces().ensureLocalForceForBody(HOME);

        var standardMgr = FacilityManager.empty();
        for (int i = 0; i < FacilityManager.STANDARD_LIMIT; i++) {
            standardMgr.addSeeded(
                    WINDTRAP,
                    new FacilityInstallation.Site(HOME, 255, 255),
                    new FacilityInstallation.Work(0, 40),
                    new FacilityInstallation.Operation(true, 15, 0, 100));
        }
        assertThat(standardMgr.placeAutoFacility(
                        HOME,
                        WINDTRAP,
                        catalogue,
                        Optional.empty(),
                        FacilityManager.STANDARD_LIMIT,
                        new DrawTapeRandom(List.of())))
                .isEmpty();
        assertThat(standardMgr.count()).isEqualTo(FacilityManager.STANDARD_LIMIT);

        var extendedMgr = FacilityManager.empty();
        for (int i = 0; i < 32_766; i++) {
            extendedMgr.addSeeded(
                    WINDTRAP,
                    new FacilityInstallation.Site(HOME, 255, 255),
                    new FacilityInstallation.Work(0, 40),
                    new FacilityInstallation.Operation(true, 15, 0, 100));
        }
        long beforeExtended = treasury.credits();
        var rng = new DrawTapeRandom(List.of(
                new DrawTapeEntry.Word(60, 5),
                new DrawTapeEntry.Word(80, 10),
                new DrawTapeEntry.Word(500, 100),
                new DrawTapeEntry.Word(60, 7),
                new DrawTapeEntry.Word(80, 12),
                new DrawTapeEntry.Word(500, 200),
                new DrawTapeEntry.Word(60, 3),
                new DrawTapeEntry.Word(80, 9)));

        var placed32767 = extendedMgr.placeFacility(
                context(
                        catalogue, HOME, HOUSING, 1, 1, terrain, true, true, true, 50, Map.of(), personnel, treasury,
                        forces, 5_000, 0, true, true, true),
                rng);
        assertThat(placed32767.outcome()).isEqualTo(PlacementOutcome.PLACED);
        assertThat(placed32767.populationDelta()).isEqualTo(900);
        assertThat(placed32767.continueBuildMode()).isTrue();
        assertThat(extendedMgr.count()).isEqualTo(32_767);

        var placed32768 = extendedMgr.placeFacility(
                context(
                        catalogue, HOME, HOUSING, 5, 1, terrain, true, true, true, 50, Map.of(), personnel, treasury,
                        forces, 5_900, 0, true, true, true),
                rng);
        assertThat(placed32768.outcome()).isEqualTo(PlacementOutcome.PLACED);
        assertThat(placed32768.populationDelta()).isEqualTo(1_000);
        assertThat(placed32768.continueBuildMode()).isTrue();
        assertThat(extendedMgr.count()).isEqualTo(32_768);
        assertThat(treasury.credits()).isEqualTo(beforeExtended - 10_000L);

        assertThat(extendedMgr.placeAutoFacility(
                        HOME, WINDTRAP, catalogue, Optional.empty(), FacilityManager.UNBOUNDED_LIMIT, rng))
                .isPresent();
        assertThat(extendedMgr.count()).isEqualTo(32_769);
    }

    @Test
    @DisplayName(
            "balanceBody handles zero population, solar satellites, unfinished exclusions, empty bodies, multi-tier shedding, and multiple Builder Plants")
    void balanceBodyCoversPowerAndConstructionEdgeCases() {
        var catalogue = richCatalogue();
        var forces = emptyForces().ensureLocalForceForBody(HOME);

        // Empty body clears any stale retained construction power.
        var emptyMgr = FacilityManager.empty();
        emptyMgr.setConstructionPower(HOME, 555);
        emptyMgr.balanceBody(HOME, catalogue, forces, 0, 0);
        assertThat(emptyMgr.constructionPower(HOME)).isZero();

        // Unfinished facilities contribute neither power nor storage capacity.
        var unfinishedMgr = FacilityManager.empty();
        var unfinishedStorage = unfinishedMgr.addSeeded(
                STORAGE_BAY,
                new FacilityInstallation.Site(HOME, 1, 1),
                new FacilityInstallation.Work(10, 100),
                new FacilityInstallation.Operation(false, 0, 0, 0));
        Forces afterUnfinished = unfinishedMgr.balanceBody(HOME, catalogue, forces, 0, 0);
        assertThat(afterUnfinished.localForceAt(HOME).orElseThrow().capacityThousands())
                .isZero();
        assertThat(unfinishedMgr
                        .find(unfinishedStorage)
                        .orElseThrow()
                        .operation()
                        .powered())
                .isFalse();

        // Solar satellite adds 10,000 power, keeping high-demand loads powered with population 0 (-> 1).
        var solarMgr = FacilityManager.empty();
        var solarLoad = solarMgr.addSeeded(
                MINE,
                new FacilityInstallation.Site(HOME, 1, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(false, 0, 0, 0));
        solarMgr.balanceBody(HOME, catalogue, forces, 0, 1);
        assertThat(solarMgr.find(solarLoad).orElseThrow().operation()).satisfies(op -> {
            assertThat(op.powered()).isTrue();
            assertThat(op.energy()).isEqualTo(1_100);
            assertThat(op.working()).isEqualTo(100);
        });

        // Multi-tier shedding turns off priority 1 then priority 2 while keeping priority 4 powered.
        var shedGen = def(
                new FacilityTypeId("small-gen"),
                FacilityCategory.POWER,
                2,
                2,
                0,
                0,
                100,
                255,
                BuildPrerequisites.NONE,
                List.of(new FacilityEffect.PowerGeneration(100)));
        var p1 = def(
                new FacilityTypeId("load-p1"),
                FacilityCategory.INDUSTRY,
                2,
                2,
                0,
                120,
                100,
                1,
                BuildPrerequisites.NONE,
                List.of());
        var p2 = def(
                new FacilityTypeId("load-p2"),
                FacilityCategory.INDUSTRY,
                2,
                2,
                0,
                120,
                100,
                2,
                BuildPrerequisites.NONE,
                List.of());
        var p4 = def(
                new FacilityTypeId("load-p4"),
                FacilityCategory.INDUSTRY,
                2,
                2,
                0,
                120,
                100,
                4,
                BuildPrerequisites.NONE,
                List.of());
        var shedCat = customCatalogueWith(List.of(shedGen, p1, p2, p4));
        var shedMgr = FacilityManager.empty();
        shedMgr.addSeeded(
                shedGen.id(),
                new FacilityInstallation.Site(HOME, 1, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(false, 0, 0, 0));
        var idP4 = shedMgr.addSeeded(
                p4.id(),
                new FacilityInstallation.Site(HOME, 4, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(false, 0, 0, 0));
        var idP2 = shedMgr.addSeeded(
                p2.id(),
                new FacilityInstallation.Site(HOME, 7, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(false, 2, 3, 4));
        var idP1 = shedMgr.addSeeded(
                p1.id(),
                new FacilityInstallation.Site(HOME, 10, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(false, 5, 6, 7));
        shedMgr.balanceBody(HOME, shedCat, emptyForces().ensureLocalForceForBody(HOME), 100, 0);
        assertThat(shedMgr.find(idP1).orElseThrow().operation())
                .isEqualTo(new FacilityInstallation.Operation(false, 5, 6, 7));
        assertThat(shedMgr.find(idP2).orElseThrow().operation())
                .isEqualTo(new FacilityInstallation.Operation(false, 2, 3, 4));
        assertThat(shedMgr.find(idP4).orElseThrow().operation().powered()).isTrue();

        // Two Builder Plants on one Windtrap: energyPercent = 1200*100/1780 = 67 -> each contributes
        // (short)((short)(100*780)/100) * 67 / 100 = 83 -> accumulated total 166.
        var multiBpMgr = FacilityManager.empty();
        multiBpMgr.addSeeded(
                WINDTRAP,
                new FacilityInstallation.Site(HOME, 1, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(false, 0, 0, 0));
        multiBpMgr.addSeeded(
                BUILDER_PLANT,
                new FacilityInstallation.Site(HOME, 4, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(false, 0, 0, 0));
        multiBpMgr.addSeeded(
                BUILDER_PLANT,
                new FacilityInstallation.Site(HOME, 9, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(false, 0, 0, 0));
        multiBpMgr.balanceBody(HOME, catalogue, forces, 10_000, 0);
        assertThat(multiBpMgr.constructionPower(HOME)).isEqualTo(166);
    }

    @Test
    @DisplayName(
            "Starter setup activation consumes the initial delay draw even with no selected slots and hourly stepping compacts consecutive completions")
    void starterSetupActivationAndCompactionPreserveRngAndOrder() {
        var catalogue = richCatalogue();

        // All-unselected inactive task still consumes initial word(10) plus Command Centre draws (word(60), word(80)).
        var emptySlotMgr = FacilityManager.empty();
        emptySlotMgr.addStarterTask(ColonySetupTask.inactive(HOME, List.of(false, false, false, false, false, false)));
        var emptySlotRng = new DrawTapeRandom(
                List.of(new DrawTapeEntry.Word(10, 4), new DrawTapeEntry.Word(60, 10), new DrawTapeEntry.Word(80, 20)));
        emptySlotMgr.activateStarterTasksForBody(
                HOME, catalogue, Optional.empty(), FacilityManager.UNBOUNDED_LIMIT, emptySlotRng);
        assertThat(emptySlotRng.drawCount()).isEqualTo(3L);
        assertThat(emptySlotMgr.starterTasks()).hasSize(1);
        assertThat(emptySlotMgr.starterTasks().getFirst().active()).isTrue();
        assertThat(emptySlotMgr.starterTasks().getFirst().timers()).containsExactly(0, 0, 0, 0, 0, 0);
        assertThat(emptySlotMgr.count()).isEqualTo(1);

        // Mixed selected slots stagger timers monotonically while skipping other-body tasks.
        var mixedMgr = FacilityManager.empty();
        var otherBodyTask = ColonySetupTask.inactive(MOON, List.of(true, false, false, false, false, false));
        var activeHomeTask = new ColonySetupTask(HOME, true, List.of(10, 0, 0, 0, 0, 0));
        var pendingHomeTask = ColonySetupTask.inactive(HOME, List.of(true, false, true, false, false, true));
        mixedMgr.addStarterTask(otherBodyTask);
        mixedMgr.addStarterTask(pendingHomeTask);
        var mixedRng = new DrawTapeRandom(List.of(
                new DrawTapeEntry.Word(10, 3),
                new DrawTapeEntry.Word(5, 2),
                new DrawTapeEntry.Word(5, 4),
                new DrawTapeEntry.Word(5, 1),
                new DrawTapeEntry.Word(60, 5),
                new DrawTapeEntry.Word(80, 7)));
        mixedMgr.activateStarterTasksForBody(
                HOME, catalogue, Optional.empty(), FacilityManager.UNBOUNDED_LIMIT, mixedRng);
        assertThat(mixedMgr.starterTasks().get(0)).isEqualTo(otherBodyTask);
        assertThat(mixedMgr.starterTasks().get(1).active()).isTrue();
        assertThat(mixedMgr.starterTasks().get(1).timers()).containsExactly(53, 0, 60, 0, 0, 69);

        // Already-active task is skipped without consuming RNG.
        var activeOnlyMgr = FacilityManager.empty();
        activeOnlyMgr.addStarterTask(activeHomeTask);
        var noDrawRng = new DrawTapeRandom(List.of());
        activeOnlyMgr.activateStarterTasksForBody(
                HOME, catalogue, Optional.empty(), FacilityManager.UNBOUNDED_LIMIT, noDrawRng);
        assertThat(noDrawRng.drawCount()).isZero();
        assertThat(activeOnlyMgr.starterTasks()).containsExactly(activeHomeTask);

        // Hourly stepping compacts consecutive completed tasks while preserving inactive tasks and partial timers.
        var inactiveTask =
                ColonySetupTask.inactive(BodyRef.planet(AMNESTY, 1), List.of(true, false, false, false, false, false));
        var partialBody = BodyRef.planet(AMNESTY, 2);
        var stepMgr = FacilityManager.empty();
        stepMgr.addStarterTask(new ColonySetupTask(HOME, true, List.of(0, 1, 0, 0, 0, 0)));
        stepMgr.addStarterTask(new ColonySetupTask(MOON, true, List.of(0, 1, 0, 0, 0, 0)));
        stepMgr.addStarterTask(inactiveTask);
        stepMgr.addStarterTask(new ColonySetupTask(partialBody, true, List.of(0, 3, 0, 0, 0, 0)));
        var stepRng = new DrawTapeRandom(List.of(
                new DrawTapeEntry.Word(60, 1),
                new DrawTapeEntry.Word(80, 2),
                new DrawTapeEntry.Word(60, 3),
                new DrawTapeEntry.Word(80, 4)));
        stepMgr.advanceStarterSetupHour(catalogue, _ -> Optional.empty(), FacilityManager.UNBOUNDED_LIMIT, stepRng);
        assertThat(stepMgr.starterTasks())
                .containsExactly(inactiveTask, new ColonySetupTask(partialBody, true, List.of(0, 2, 0, 0, 0, 0)));
        assertThat(stepMgr.count()).isEqualTo(2);

        // STANDARD_LIMIT caps starter completion at 1,000 while still compacting the matured task.
        var stdLimitMgr = FacilityManager.empty();
        for (int i = 0; i < FacilityManager.STANDARD_LIMIT; i++) {
            stdLimitMgr.addSeeded(
                    WINDTRAP,
                    new FacilityInstallation.Site(HOME, 255, 255),
                    new FacilityInstallation.Work(0, 40),
                    new FacilityInstallation.Operation(true, 15, 0, 100));
        }
        stdLimitMgr.addStarterTask(new ColonySetupTask(HOME, true, List.of(0, 1, 0, 0, 0, 0)));
        stdLimitMgr.advanceStarterSetupHour(
                catalogue, _ -> Optional.empty(), FacilityManager.STANDARD_LIMIT, new DrawTapeRandom(List.of()));
        assertThat(stdLimitMgr.starterTasks()).isEmpty();
        assertThat(stdLimitMgr.count()).isEqualTo(FacilityManager.STANDARD_LIMIT);

        // UNBOUNDED_LIMIT permits starter completion past 32,766.
        var pastLimitMgr = FacilityManager.empty();
        for (int i = 0; i < 32_766; i++) {
            pastLimitMgr.addSeeded(
                    WINDTRAP,
                    new FacilityInstallation.Site(HOME, 255, 255),
                    new FacilityInstallation.Work(0, 40),
                    new FacilityInstallation.Operation(true, 15, 0, 100));
        }
        pastLimitMgr.addStarterTask(new ColonySetupTask(HOME, true, List.of(0, 1, 0, 0, 0, 0)));
        pastLimitMgr.advanceStarterSetupHour(
                catalogue,
                _ -> Optional.empty(),
                FacilityManager.UNBOUNDED_LIMIT,
                new DrawTapeRandom(List.of(new DrawTapeEntry.Word(60, 1), new DrawTapeEntry.Word(80, 2))));
        assertThat(pastLimitMgr.starterTasks()).isEmpty();
        assertThat(pastLimitMgr.count()).isEqualTo(32_767);
    }

    private static FacilityPlacementContext context(
            DefinitionCatalogue catalogue,
            BodyRef body,
            FacilityTypeId typeId,
            int column,
            int row,
            SurfaceTerrain terrain,
            boolean ownedByPlayer,
            boolean foundedColony,
            boolean mineable,
            int detoxinRichness,
            Map<InventionId, ResearchKnowledge> inventions,
            PersonnelState personnel,
            Treasury treasury,
            Forces forces,
            int population,
            int solarSatellites,
            boolean extendedBuildings,
            boolean repeatBuildEnabled,
            boolean shiftHeld) {
        return new FacilityPlacementContext(
                catalogue,
                body,
                typeId,
                column,
                row,
                terrain,
                ownedByPlayer,
                foundedColony,
                mineable,
                detoxinRichness,
                inventions,
                personnel,
                treasury,
                forces,
                population,
                solarSatellites,
                extendedBuildings,
                repeatBuildEnabled,
                shiftHeld);
    }

    private static Forces emptyForces() {
        return Forces.builder()
                .localForces(List.of())
                .garrisons(List.of())
                .foreignForces(List.of())
                .localAllocator(0L)
                .foreignAllocators(Map.of(new FactionId("jaanosian"), 0L))
                .fleetAccess(false)
                .groupKindPermissions(List.of(true, false, false, false))
                .build();
    }

    private static SurfaceTerrain emptyMap(int width, int height) {
        return SurfaceTerrain.fromGrid(width, height, new byte[width * height]);
    }

    private static DefinitionCatalogue richCatalogue() {
        var cc = def(
                COMMAND_CENTRE,
                FacilityCategory.COMMAND,
                4,
                4,
                900,
                0,
                100_000,
                255,
                BuildPrerequisites.NONE,
                List.of(new FacilityEffect.PowerGeneration(600)));
        var wind = def(
                WINDTRAP,
                FacilityCategory.POWER,
                2,
                2,
                15,
                0,
                10_000,
                255,
                BuildPrerequisites.NONE,
                List.of(new FacilityEffect.PowerGeneration(1200)));
        var bp = def(
                BUILDER_PLANT,
                FacilityCategory.INDUSTRY,
                4,
                3,
                120,
                890,
                21_000,
                3,
                BuildPrerequisites.NONE,
                List.of(new FacilityEffect.ConstructionOutput(780)));
        var hosp = def(
                HOSPITAL,
                FacilityCategory.CIVIC,
                4,
                4,
                156,
                330,
                7_000,
                4,
                BuildPrerequisites.of(0, Set.of(BUILDER_PLANT)),
                List.of());
        var house = def(HOUSING, FacilityCategory.HOUSING, 2, 2, 0, 345, 5_000, 5, BuildPrerequisites.NONE, List.of());
        var mine = def(
                MINE,
                FacilityCategory.MINING,
                3,
                3,
                0,
                1_100,
                6_000,
                5,
                BuildPrerequisites.NONE,
                List.of(new FacilityEffect.OreStorage(10)));
        var derrick = def(
                DERRICK,
                FacilityCategory.MINING,
                3,
                2,
                0,
                750,
                7_000,
                5,
                BuildPrerequisites.NONE,
                List.of(new FacilityEffect.OreStorage(5)));
        var storage = def(
                STORAGE_BAY,
                FacilityCategory.CIVIC,
                4,
                4,
                114,
                450,
                15_000,
                1,
                BuildPrerequisites.NONE,
                List.of(new FacilityEffect.OreStorage(20)));
        var ion = def(
                ION_CANNON,
                FacilityCategory.DEFENCE,
                2,
                2,
                0,
                730,
                120_000,
                2,
                BuildPrerequisites.requiringInvention(new InventionId("satellite"), 2, Set.of()),
                List.of());
        var minerStation = def(
                MINER_STATION,
                FacilityCategory.STATION,
                4,
                4,
                0,
                0,
                14_500,
                5,
                BuildPrerequisites.NONE,
                List.of(new FacilityEffect.OreStorage(10)));
        return customCatalogueWith(List.of(cc, wind, bp, hosp, house, mine, derrick, storage, ion, minerStation));
    }

    private static FacilityTypeDefinition def(
            FacilityTypeId id,
            FacilityCategory category,
            int cols,
            int rows,
            int workers,
            int energy,
            int cost,
            int priority,
            BuildPrerequisites prereq,
            List<FacilityEffect> effects) {
        return FacilityTypeDefinition.builder()
                .id(id)
                .category(category)
                .footprint(new Footprint(cols, rows))
                .workerDemand(workers)
                .energyDemand(energy)
                .cost(cost)
                .powerPriority(priority)
                .constructionDrawBound(10)
                .buildPrerequisites(prereq)
                .effects(effects)
                .build();
    }

    private static DefinitionCatalogue customCatalogueWith(List<FacilityTypeDefinition> types) {
        var base = CoreTestCatalogues.minimal();
        var factors = new LinkedHashMap<FacilityTypeId, Integer>();
        for (FacilityTypeDefinition t : types) {
            factors.put(t.id(), 1);
        }
        var earthLike = new SurfaceProfileId("earth-like");
        var desert = new SurfaceProfileId("desert");
        boolean[] blocked = new boolean[TerrainPolicy.TILE_COUNT];
        blocked[1] = true;
        return DefinitionCatalogue.builder()
                .systems(List.of(new SystemDefinition(
                        AMNESTY,
                        List.of(
                                BodyRef.planet(AMNESTY, 1),
                                BodyRef.planet(AMNESTY, 2),
                                BodyRef.planet(AMNESTY, 3),
                                BodyRef.planet(AMNESTY, 4),
                                HOME))))
                .bodies(List.of(
                        BodyDefinition.builder()
                                .location(BodyRef.planet(AMNESTY, 1))
                                .surfaceProfile(earthLike)
                                .mapBinding(MapBinding.ofSurface(1, 0))
                                .oreRichness(OreAmounts.ZERO)
                                .build(),
                        BodyDefinition.builder()
                                .location(BodyRef.planet(AMNESTY, 2))
                                .surfaceProfile(earthLike)
                                .mapBinding(MapBinding.ofSurface(1, 0))
                                .oreRichness(OreAmounts.ZERO)
                                .build(),
                        BodyDefinition.builder()
                                .location(BodyRef.planet(AMNESTY, 3))
                                .surfaceProfile(earthLike)
                                .mapBinding(MapBinding.ofSurface(1, 0))
                                .oreRichness(OreAmounts.ZERO)
                                .build(),
                        BodyDefinition.builder()
                                .location(BodyRef.planet(AMNESTY, 4))
                                .surfaceProfile(earthLike)
                                .mapBinding(MapBinding.ofSurface(1, 0))
                                .oreRichness(OreAmounts.ZERO)
                                .build(),
                        BodyDefinition.builder()
                                .location(HOME)
                                .surfaceProfile(earthLike)
                                .mapBinding(MapBinding.ofSurface(1, 0))
                                .oreRichness(new OreAmounts(70, 30, 20, 30, 0, 0))
                                .build(),
                        BodyDefinition.builder()
                                .location(MOON)
                                .surfaceProfile(desert)
                                .mapBinding(MapBinding.ofSurface(6, 0))
                                .oreRichness(new OreAmounts(50, 10, 30, 10, 90, 0))
                                .build()))
                .surfaceProfiles(List.of(
                        new SurfaceProfileDefinition(earthLike, 1, SurfaceClassification.CLASSIFIED, true, 1, factors),
                        new SurfaceProfileDefinition(desert, 6, SurfaceClassification.CLASSIFIED, true, 3, factors)))
                .terrainPolicies(List.of(new TerrainPolicy(1, blocked), new TerrainPolicy(3, blocked)))
                .inventions(base.inventions())
                .recipes(base.recipes())
                .facilityTypes(types)
                .factions(base.factions())
                .spaceClasses(base.spaceClasses())
                .groundClasses(base.groundClasses())
                .semanticFingerprint(CoreTestCatalogues.SYNTHETIC_FINGERPRINT)
                .build();
    }
}
