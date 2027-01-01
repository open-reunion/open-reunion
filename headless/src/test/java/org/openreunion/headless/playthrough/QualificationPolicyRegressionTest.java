package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.headless.LiberationLandmark;
import org.openreunion.headless.LiberationPolicy;
import org.openreunion.headless.LiberationPolicyConfig;
import org.openreunion.headless.LiberationPolicyConfig.EnhancedExerciseEvidence;
import org.openreunion.headless.PolicyRunHook;
import org.openreunion.headless.playthrough.PlaythroughScenarioContext.MediaBinding;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.model.HeroId;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.testing.bundled.InMemorySaveStorage;

/**
 * Discriminating regression suite for {@code LiberationPolicy-v1.1-qual} ({@code qualificationMode = true}) using only
 * retired/exposed seeds and clean-room synthetic media.
 */
class QualificationPolicyRegressionTest {
    private static final MediaRecipe REAL_MEDIA_RECIPE = MediaManifestLoader.loadDefault();
    private static final long RETIRED_OUTCLASSED_SEED = 0xAF60CD40L;
    private static final long RETIRED_CARRIER_CAPACITY_SEED = 0x2FB6BE82L;
    private static final long RETIRED_DETERMINISM_SEED = 0x5E1F393AL;
    private static final long RETIRED_LOADSAVE_SEED = 0x246BA5C5L;
    private static final int DETERMINISM_STEP_BUDGET = 25_000;
    private static final int FULL_STEP_BUDGET = 600_000;

    @TempDir
    Path tempDir;

    private enum ProfileKind {
        CLASSIC,
        ENHANCED
    }

    @ParameterizedTest(name = "From-NewGame determinism under {0} qualification mode")
    @EnumSource(ProfileKind.class)
    @DisplayName(
            "LiberationPolicy-v1.1-qual reproduces bit-identical command sequences and RNG state from NewGame on retired seed")
    void deterministicFromNewGame(ProfileKind kind) {
        RunSnapshot first = runBounded(kind, RETIRED_DETERMINISM_SEED, DETERMINISM_STEP_BUDGET, true, "det-a");
        RunSnapshot second = runBounded(kind, RETIRED_DETERMINISM_SEED, DETERMINISM_STEP_BUDGET, true, "det-b");

        assertThat(first.unexpectedRejections()).isZero();
        assertThat(second.unexpectedRejections()).isZero();
        assertThat(first.observerClean()).isTrue();
        assertThat(second.observerClean()).isTrue();
        assertThat(second.commandsExecuted()).isEqualTo(first.commandsExecuted());
        assertThat(second.trailingCommands()).isEqualTo(first.trailingCommands());
        assertThat(second.randomState()).isEqualTo(first.randomState());
        assertThat(second.gameplayDraws()).isEqualTo(first.gameplayDraws());
    }

    @Test
    @DisplayName(
            "Enhanced qualification mode emits zero NO_UNIVERSITY rejections on legacy synthetic media without Hour-0 University")
    void zeroNoUniversityRejectionsOnLegacySynthetic() {
        RunSnapshot snapshot = runBounded(ProfileKind.ENHANCED, 808L, 12_000, false, "legacy-no-uni");

        assertThat(snapshot.unexpectedRejections())
                .as("Proactive NO_UNIVERSITY guard must eliminate unexpected rejections on legacy synthetic")
                .isZero();
        assertThat(snapshot.observerClean()).isTrue();
    }

    @Test
    @DisplayName(
            "Enhanced qualification mode eliminates candidate.bio.outclassed rejection on retired seed 0xAF60CD40 and keeps observer clean")
    void outclassedCandidateGuardHoldsOnRetiredSeed() {
        RunSnapshot snapshot = runBounded(ProfileKind.ENHANCED, RETIRED_OUTCLASSED_SEED, FULL_STEP_BUDGET, true, "out");

        assertThat(snapshot.unexpectedRejections())
                .as("Unexpected rejections on retired seed 0xAF60CD40: %s", snapshot.rejectionDetail())
                .isZero();
        assertThat(snapshot.observerClean())
                .as("SessionInvariantObserver violations: %s", snapshot.violations())
                .isTrue();
    }

    @Test
    @DisplayName(
            "Classic qualification mode eliminates Carrier payload capacity exceeded rejection on retired seed 0x2FB6BE82")
    void carrierPayloadCapacityGuardOnRetiredSeed() {
        RunSnapshot snapshot =
                runBounded(ProfileKind.CLASSIC, RETIRED_CARRIER_CAPACITY_SEED, 60_000, true, "carrier-cap");

        assertThat(snapshot.unexpectedRejections())
                .as("Unexpected rejections on retired seed 0x2FB6BE82: %s", snapshot.rejectionDetail())
                .isZero();
        assertThat(snapshot.observerClean())
                .as("SessionInvariantObserver violations: %s", snapshot.violations())
                .isTrue();
    }

    @Test
    @DisplayName(
            "Enhanced qualification mode organically exercises Improvements with zero rejections on procedural-synthetic media")
    void organicEnhancedExposureAndCleanObserver() {
        RunSnapshot snapshot = runBounded(ProfileKind.ENHANCED, RETIRED_DETERMINISM_SEED, FULL_STEP_BUDGET, true, "ex");

        assertThat(snapshot.unexpectedRejections())
                .as("Unexpected rejections: %s", snapshot.rejectionDetail())
                .isZero();
        assertThat(snapshot.observerClean())
                .as("SessionInvariantObserver violations: %s", snapshot.violations())
                .isTrue();
        assertThat(snapshot.reachedVictory())
                .as(
                        "Expected victory on 0x5E1F393A: grade=%d, hour=%d, cmds=%d, evidence=%s, detail=%s",
                        snapshot.highestStoryGrade(),
                        snapshot.elapsedHours(),
                        snapshot.commandsExecuted(),
                        snapshot.evidence(),
                        snapshot.detail())
                .isTrue();
        EnhancedExerciseEvidence ev = snapshot.evidence();
        assertThat(ev.autosaveEnabled()).isTrue();
        assertThat(ev.storageAlertObserved()).isTrue();
        assertThat(ev.maxMinerStationsOnOutpost()).isGreaterThanOrEqualTo(2);
        assertThat(ev.automatedTradeRouteTransferred()).isTrue();
        assertThat(ev.maxConcurrentUniversityCourses()).isGreaterThanOrEqualTo(2);
    }

    @ParameterizedTest(name = "Stratified LoadSave parity under {0} qualification mode")
    @EnumSource(ProfileKind.class)
    @DisplayName(
            "CohortLoadSaveDriver preserves exact parity and deep-copied EnhancedExerciseTracker state across two live round-trips")
    void stratifiedLoadSaveParityUnderQualificationMode(ProfileKind kind) {
        var catalogue = LiberationPlaythroughTest.CATALOGUE;
        var fixture = ProceduralSyntheticMediaFixture.materialise(tempDir.resolve("media-" + kind), catalogue);
        var seed = NewGameSeedLoader.loadStandard(catalogue);
        var context = new PlaythroughScenarioContext(
                catalogue,
                seed,
                tempDir.resolve("ls-" + kind),
                tempDir.resolve("saves-" + kind),
                new MediaBinding.ProceduralSynthetic(
                        fixture.rootDir(), fixture.recipe(), fixture.admittedMediaDigest()));
        ImprovementSelections improvements =
                kind == ProfileKind.CLASSIC ? ImprovementSelections.allOff() : ImprovementSelections.allOn();
        LiberationPolicyConfig config = kind == ProfileKind.CLASSIC
                ? LiberationPolicyConfig.classicQualification(HeroId.HERO_ONE)
                : LiberationPolicyConfig.enhancedQualification(HeroId.HERO_ONE);
        SaveStorage saveStorage = context.createIsolatedSaveStorage("qual-loadsaves");
        PlaySession session = context.createBoundSession(
                improvements, REAL_MEDIA_RECIPE, RETIRED_LOADSAVE_SEED, saveStorage, () -> RETIRED_LOADSAVE_SEED);
        var policy = new LiberationPolicy(config);
        var collector = new CampaignDiagnosticCollector();
        var observer = new SessionInvariantObserver();
        var hook = PolicyRunHook.bounded(collector.andThen(observer));

        CohortLoadSaveDriver.DriverResult driven = CohortLoadSaveDriver.runWithLoadSaves(
                session,
                policy,
                context,
                REAL_MEDIA_RECIPE,
                improvements,
                kind == ProfileKind.ENHANCED,
                RETIRED_LOADSAVE_SEED,
                saveStorage,
                hook,
                observer,
                FULL_STEP_BUDGET);

        assertThat(collector.totalUnexpectedRejections())
                .as("Unexpected rejections: %s", collector.unexpectedRejections())
                .isZero();
        assertThat(observer.isClean())
                .as("Invariant violations: %s", observer.violations())
                .isTrue();
        assertThat(driven.roundTripsVerified())
                .as(
                        "Expected 2 LoadSave round-trips on %s 0x246BA5C5: stopped=%s, grade=%d, hour=%d, cmds=%d, evidence=%s, detail=%s",
                        kind,
                        driven.finalRun().stopped(),
                        collector.highestStoryGrade(),
                        collector.highestElapsedHours(),
                        hook.commandsExecuted(),
                        driven.policy().enhancedEvidence(),
                        driven.finalRun().detail())
                .isEqualTo(2);
        if (driven.finalRun().stopped()
                && driven.finalRun().projection().activeScreen() != NavigationScreen.DEFEAT_ENDING) {
            LiberationPlaythroughTest.assertSettledEarthVictory(driven.session());
        }
    }

    private RunSnapshot runBounded(
            ProfileKind kind, long seedValue, int maxSteps, boolean proceduralMedia, String label) {
        var catalogue = LiberationPlaythroughTest.CATALOGUE;
        var seed = NewGameSeedLoader.loadStandard(catalogue);
        MediaBinding binding;
        if (proceduralMedia) {
            var fixture = ProceduralSyntheticMediaFixture.materialise(tempDir.resolve("media-" + label), catalogue);
            binding = new MediaBinding.ProceduralSynthetic(
                    fixture.rootDir(), fixture.recipe(), fixture.admittedMediaDigest());
        } else {
            binding = new MediaBinding.Synthetic();
        }
        var context = new PlaythroughScenarioContext(
                catalogue, seed, tempDir.resolve("run-" + label), tempDir.resolve("saves-" + label), binding);
        ImprovementSelections improvements =
                kind == ProfileKind.CLASSIC ? ImprovementSelections.allOff() : ImprovementSelections.allOn();
        LiberationPolicyConfig config = kind == ProfileKind.CLASSIC
                ? LiberationPolicyConfig.classicQualification(HeroId.HERO_ONE)
                : LiberationPolicyConfig.enhancedQualification(HeroId.HERO_ONE);
        SaveStorage saveStorage = kind == ProfileKind.ENHANCED ? new InMemorySaveStorage() : SaveStorage.unavailable();
        PlaySession session =
                context.createBoundSession(improvements, REAL_MEDIA_RECIPE, seedValue, saveStorage, () -> seedValue);
        var policy = new LiberationPolicy(config);
        var collector = new CampaignDiagnosticCollector();
        var observer = new SessionInvariantObserver();
        var hook = PolicyRunHook.bounded(collector.andThen(observer));

        RunResult result = policy.advanceUntil(session, LiberationLandmark.VICTORY_ENDING, _ -> false, maxSteps, hook);
        if (kind == ProfileKind.ENHANCED && result.stopped()) {
            observer.verifyRollingAutosaveDecodes(saveStorage, catalogue);
        }
        var diag = session.campaignDiagnostics().orElseThrow();
        boolean victory = result.stopped()
                && result.projection().activeScreen() != NavigationScreen.DEFEAT_ENDING
                && result.projection().campaign() instanceof CampaignView.Active;
        return new RunSnapshot(
                hook.commandsExecuted(),
                hook.trailingCommands(),
                diag.randomState(),
                diag.gameplayDraws(),
                collector.totalUnexpectedRejections(),
                collector.unexpectedRejections().toString(),
                observer.isClean(),
                observer.violations().toString(),
                victory,
                collector.highestStoryGrade(),
                collector.highestElapsedHours(),
                result.detail(),
                policy.enhancedEvidence());
    }

    private record RunSnapshot(
            long commandsExecuted,
            List<GameCommand> trailingCommands,
            long randomState,
            long gameplayDraws,
            long unexpectedRejections,
            String rejectionDetail,
            boolean observerClean,
            String violations,
            boolean reachedVictory,
            int highestStoryGrade,
            int elapsedHours,
            String detail,
            EnhancedExerciseEvidence evidence) {}
}
