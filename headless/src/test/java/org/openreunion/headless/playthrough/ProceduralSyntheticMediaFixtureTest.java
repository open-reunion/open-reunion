package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.facilities.SurfaceTerrain;
import org.openreunion.headless.playthrough.PlaythroughSuiteRunner.ConcurrencyLimit;
import org.openreunion.headless.playthrough.PlaythroughSuiteRunner.MediaRoots;
import org.openreunion.headless.playthrough.ProceduralSyntheticMediaFixture.MaterialisedFixture;
import org.openreunion.initialisation.InitialFacilities;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaAdmissionResult;
import org.openreunion.media.asset.BinaryDataAsset;
import org.openreunion.media.asset.SurfaceMapAsset;
import org.openreunion.model.HeroId;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FacilityView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

class ProceduralSyntheticMediaFixtureTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final String ORIGINAL_SAVE_INIT_SHA256 =
            "a643823bf57c28de54a211079b9e0e6dc5725e9469e57439977ee579fcc8f069";

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Procedural-synthetic fixture generates bit-identical SAVE/INIT, 47 MAP files, and admittedMediaDigest across separate directories")
    void deterministicMaterialisationProducesIdenticalDigests() throws Exception {
        Path firstDir = tempDir.resolve("first");
        Path secondDir = tempDir.resolve("second");
        MaterialisedFixture first = ProceduralSyntheticMediaFixture.materialise(firstDir, CATALOGUE);
        MaterialisedFixture second = ProceduralSyntheticMediaFixture.materialise(secondDir, CATALOGUE);

        assertThat(first.admittedMediaDigest()).isEqualTo(second.admittedMediaDigest());
        assertThat(first.recipe()).isEqualTo(second.recipe());
        assertThat(first.recipe().recipeId()).isEqualTo(ProceduralSyntheticMediaFixture.RECIPE_ID);
        assertThat(first.recipe().recipeRevision()).isEqualTo(ProceduralSyntheticMediaFixture.FIXTURE_REVISION);
        assertThat(first.recipe().requiredMembers()).hasSize(48);

        byte[] initA = Files.readAllBytes(firstDir.resolve(BinaryDataAsset.INITIAL_FACILITIES.canonicalRelativePath()));
        byte[] initB =
                Files.readAllBytes(secondDir.resolve(BinaryDataAsset.INITIAL_FACILITIES.canonicalRelativePath()));
        assertThat(initA).hasSize(14_002).isEqualTo(initB);

        for (SurfaceMapAsset asset : SurfaceMapAsset.all()) {
            byte[] mapA = Files.readAllBytes(firstDir.resolve(asset.canonicalRelativePath()));
            byte[] mapB = Files.readAllBytes(secondDir.resolve(asset.canonicalRelativePath()));
            assertThat(mapA).hasSize(2 + 64 * 40).isEqualTo(mapB);
        }
    }

    @Test
    @DisplayName(
            "Procedural-synthetic SAVE/INIT passes real MediaAdmission and InitialFacilities.load with 23 clean-room New Earth facilities (514,500 cr) placed on verified unblocked non-overlapping footprints")
    void saveInitAndNewEarthMapCoGenerate23ValidNonOverlappingFacilities() {
        Path root = tempDir.resolve("co-gen");
        MaterialisedFixture fixture = ProceduralSyntheticMediaFixture.materialise(root, CATALOGUE);

        MediaAdmissionResult result = MediaAdmission.admit(root, fixture.recipe());
        assertThat(result).isInstanceOf(MediaAdmissionResult.Admitted.class);
        AdmittedMediaSet admitted = ((MediaAdmissionResult.Admitted) result).mediaSet();
        assertThat(admitted.membersByCanonicalPath()).hasSize(48);

        var initMember = admitted.findMember(BinaryDataAsset.INITIAL_FACILITIES).orElseThrow();
        assertThat(initMember.sha256())
                .as("Procedural SAVE/INIT must never match original game SAVE/INIT digest")
                .isNotEqualTo(ORIGINAL_SAVE_INIT_SHA256);

        var registry = InitialFacilities.load(CATALOGUE, admitted);
        assertThat(registry.size()).isEqualTo(23);

        var earthMapMember = admitted.findMember(SurfaceMapAsset.of(1, 0)).orElseThrow();
        SurfaceTerrain earthTerrain =
                SurfaceTerrain.fromMapBytes(MediaAdmission.readVerifiedBytes(admitted, earthMapMember));
        var earthPolicy = CATALOGUE.terrainPolicy(1);

        var occupied = new ArrayList<SurfaceTerrain.OccupiedFootprint>();
        long totalCost = 0L;
        boolean hasObservatory = false;
        boolean hasUniversity = false;
        for (var entry : registry.orderedEntries()) {
            var fac = entry.value();
            var def = CATALOGUE.facilityType(fac.type());
            assertThat(fac.site().body().taggedKey()).isEqualTo("amnesty.p5");
            assertThat(fac.work().remaining()).isZero();
            assertThat(fac.operation().powered()).isTrue();
            totalCost += def.cost();
            if ("observatory".equals(def.id().value())) {
                hasObservatory = true;
            }
            if ("university".equals(def.id().value())) {
                hasUniversity = true;
            }
            SurfaceTerrain.FitResult fit = earthTerrain.evaluateFit(
                    earthPolicy,
                    occupied,
                    def.footprint(),
                    fac.site().column(),
                    fac.site().row());
            assertThat(fit)
                    .as(
                            "Facility %s at (%d, %d) footprint %dx%d must fit unblocked and non-overlapping",
                            def.id().value(),
                            fac.site().column(),
                            fac.site().row(),
                            def.footprint().columns(),
                            def.footprint().rows())
                    .isEqualTo(SurfaceTerrain.FitResult.FITS);
            occupied.add(new SurfaceTerrain.OccupiedFootprint(
                    fac.site().column(), fac.site().row(), def.footprint()));
        }
        assertThat(totalCost).isEqualTo(514_500L);
        assertThat(hasObservatory).isTrue();
        assertThat(hasUniversity).isTrue();

        assertThat(ProceduralSyntheticMediaFixture.countFreeSlots(CATALOGUE, earthTerrain, 1, occupied, 2, 2, 42, 22))
                .as("New Earth must retain ample 2x2 build slots inside policy scan window")
                .isGreaterThanOrEqualTo(20);
        assertThat(ProceduralSyntheticMediaFixture.countFreeSlots(CATALOGUE, earthTerrain, 1, occupied, 3, 3, 42, 22))
                .as("New Earth must retain ample 3x3 build slots inside policy scan window")
                .isGreaterThanOrEqualTo(12);
        assertThat(ProceduralSyntheticMediaFixture.countFreeSlots(CATALOGUE, earthTerrain, 1, occupied, 4, 4, 42, 22))
                .as("New Earth must retain ample 4x4 build slots inside policy scan window")
                .isGreaterThanOrEqualTo(8);
    }

    @Test
    @DisplayName(
            "All 47 procedural 64x40 MAP files decode via SurfaceTerrain.fromMapBytes with matched blocked ratios, obstacle clustering, and contiguous 2x2/3x3/4x4 slot capacities")
    void all47MapsMatchClusteringAndMultiTileSlotCapacityTargets() {
        Path root = tempDir.resolve("maps");
        MaterialisedFixture fixture = ProceduralSyntheticMediaFixture.materialise(root, CATALOGUE);
        AdmittedMediaSet admitted =
                ((MediaAdmissionResult.Admitted) MediaAdmission.admit(root, fixture.recipe())).mediaSet();

        for (SurfaceMapAsset asset : SurfaceMapAsset.all()) {
            byte[] bytes = MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember(asset).orElseThrow());
            assertThat(bytes[0] & 0xFF).isEqualTo(64);
            assertThat(bytes[1] & 0xFF).isEqualTo(40);
            SurfaceTerrain terrain = SurfaceTerrain.fromMapBytes(bytes);

            var profile = ProceduralSyntheticMediaFixture.profileFor(asset);
            int binding = ProceduralSyntheticMediaFixture.terrainBindingFor(CATALOGUE, asset);
            double blockedRatio = ProceduralSyntheticMediaFixture.blockedRatio(CATALOGUE, terrain, binding);
            double clustering = ProceduralSyntheticMediaFixture.neighbourClustering(CATALOGUE, terrain, binding);

            assertThat(blockedRatio)
                    .as("Blocked ratio for %s", asset.canonicalRelativePath())
                    .isCloseTo(profile.targetBlockedRatio(), org.assertj.core.data.Offset.offset(0.08));
            assertThat(clustering)
                    .as("Obstacle clustering for %s", asset.canonicalRelativePath())
                    .isGreaterThanOrEqualTo(0.72);

            int slots2 = ProceduralSyntheticMediaFixture.countFreeSlots(
                    CATALOGUE, terrain, binding, List.of(), 2, 2, 64, 40);
            int slots3 = ProceduralSyntheticMediaFixture.countFreeSlots(
                    CATALOGUE, terrain, binding, List.of(), 3, 3, 64, 40);
            int slots4 = ProceduralSyntheticMediaFixture.countFreeSlots(
                    CATALOGUE, terrain, binding, List.of(), 4, 4, 64, 40);
            assertThat(slots2)
                    .as("2x2 slot capacity for %s", asset.canonicalRelativePath())
                    .isGreaterThanOrEqualTo(profile.minSlots2x2());
            assertThat(slots3)
                    .as("3x3 slot capacity for %s", asset.canonicalRelativePath())
                    .isGreaterThanOrEqualTo(profile.minSlots3x3());
            assertThat(slots4)
                    .as("4x4 slot capacity for %s", asset.canonicalRelativePath())
                    .isGreaterThanOrEqualTo(profile.minSlots4x4());
        }
    }

    @Test
    @DisplayName(
            "PlaySession.forMediaTesting admits procedural-synthetic fixture with 23 powered Hour-0 facilities and zero Hour-1 brownout")
    void liveMediaSessionStartsPoweredWithObservatoryAndUniversity() {
        Path root = tempDir.resolve("live");
        MaterialisedFixture fixture = ProceduralSyntheticMediaFixture.materialise(root, CATALOGUE);
        var seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOff())
                .withMediaDirectory(root);

        PlaySession session = PlaySession.forMediaTesting(
                CATALOGUE, seed, prefs, fixture.recipe(), 808L, SaveStorage.unavailable(), () -> 808L);
        assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_MENU);

        apply(session, new GameCommand.OpenNewGameSetup());
        apply(session, new GameCommand.AdvanceFromNewGameSetup());
        apply(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
        apply(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        apply(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));

        var active = (CampaignView.Active) session.gateway().readProjection().campaign();
        List<FacilityView> homeFacilities = active.economy().facilities().stream()
                .filter(f -> "amnesty.p5".equals(f.bodyId()))
                .toList();
        assertThat(homeFacilities).hasSize(23);
        assertThat(homeFacilities).allSatisfy(f -> {
            assertThat(f.remainingWork()).isZero();
            assertThat(f.powered())
                    .as("Starting facility %s must remain powered after Hour 1", f.typeId())
                    .isTrue();
        });
        assertThat(homeFacilities)
                .extracting(FacilityView::typeId)
                .contains("observatory", "university", "spaceport", "builder-plant", "radar");
    }

    @Test
    @DisplayName(
            "Concurrent PROCEDURAL_SYNTHETIC workers share one coordinator-materialised fixture without racing on disk writes")
    void concurrentFallbackMaterialisationDoesNotRace() {
        var seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        var barrier = new CountDownLatch(4);
        var scenarios = new ArrayList<PlaythroughScenario>();
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            scenarios.add(new PlaythroughScenario() {
                @Override
                public String scenarioId() {
                    return "proc-race-" + idx;
                }

                @Override
                public String description() {
                    return "Concurrent procedural-synthetic fallback worker " + idx;
                }

                @Override
                public PlaythroughMediaMode mediaMode() {
                    return PlaythroughMediaMode.PROCEDURAL_SYNTHETIC;
                }

                @Override
                public long seed() {
                    return 100L + idx;
                }

                @Override
                public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws Exception {
                    barrier.countDown();
                    assertThat(barrier.await(5, TimeUnit.SECONDS)).isTrue();
                    PlaySession session = context.createBoundSession(
                            ImprovementSelections.allOff(),
                            MediaManifestLoader.loadDefault(),
                            seed(),
                            SaveStorage.unavailable(),
                            this::seed);
                    assertThat(session.gateway().readProjection().activeScreen())
                            .isEqualTo(NavigationScreen.ENTRY_MENU);
                    return PlaythroughScenarioResult.verifiedVictory(this, 1L, 1, "admitted");
                }
            });
        }

        PlaythroughAssessmentReport report = PlaythroughSuiteRunner.run(
                scenarios,
                CATALOGUE,
                seed,
                tempDir.resolve("concurrent-proc"),
                MediaRoots.syntheticOnly(),
                new ConcurrencyLimit.Fixed(4));
        assertThat(report.allPassed()).as(report.toMarkdownSummary()).isTrue();
        assertThat(report.passedCount()).isEqualTo(4L);
    }

    private static CommandOutcome apply(PlaySession session, GameCommand command) {
        CommandOutcome outcome = CampaignPlaythroughStages.apply(session, command);
        assertThat(outcome.status()).isEqualTo(CommandStatus.APPLIED);
        return outcome;
    }
}
