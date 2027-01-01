package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.headless.LiberationLandmark;
import org.openreunion.headless.LiberationPolicy;
import org.openreunion.headless.LiberationPolicyConfig;
import org.openreunion.headless.PolicyRunHook;
import org.openreunion.headless.playthrough.CohortLoadSaveDriver.Act4AutosaveOutcome;
import org.openreunion.headless.playthrough.CohortLoadSaveDriver.DriverResult;
import org.openreunion.headless.playthrough.PlaythroughScenarioContext.MediaBinding;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.model.HeroId;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.SessionProjection;

class CohortLoadSaveIntegrationTest {
    private static final long CLASSIC_SEED = 808L;
    private static final long ENHANCED_SEED = 3013L;
    private static final MediaRecipe REAL_MEDIA_RECIPE = MediaManifestLoader.loadDefault();

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "CohortLoadSaveDriver performs stratified Classic Act 2 and Act 4 manual Save/Load round-trips with exact parity through victory")
    void classicManualLoadSaveRoundTripsMatchExactParity() {
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var seed = NewGameSeedLoader.loadStandard(catalogue);
        var context = new PlaythroughScenarioContext(
                catalogue,
                seed,
                tempDir.resolve("classic-work"),
                tempDir.resolve("classic-saves"),
                new MediaBinding.Synthetic());
        var storage = context.createIsolatedSaveStorage("cohort-loadsaves");
        var improvements = ImprovementSelections.allOff();
        PlaySession session =
                context.createBoundSession(improvements, REAL_MEDIA_RECIPE, CLASSIC_SEED, storage, () -> CLASSIC_SEED);
        var collector = new CampaignDiagnosticCollector();
        var observer = new SessionInvariantObserver();
        var hook = PolicyRunHook.bounded(collector.andThen(observer));
        var policy = new LiberationPolicy(LiberationPolicyConfig.classic(HeroId.HERO_ONE));

        DriverResult result = CohortLoadSaveDriver.runWithLoadSaves(
                session,
                policy,
                context,
                REAL_MEDIA_RECIPE,
                improvements,
                false,
                CLASSIC_SEED,
                storage,
                hook,
                observer,
                600_000);

        assertThat(result.roundTripsVerified()).isEqualTo(2);
        assertThat(result.finalRun().stopped()).as(result.finalRun().detail()).isTrue();
        assertThat(result.finalRun().projection().activeScreen()).isEqualTo(NavigationScreen.VICTORY_ENDING);
        assertThat(observer.isClean())
                .as("Violations: %s", observer.violations())
                .isTrue();
        assertThat(CohortLoadSaveDriver.isStratifiedSeed(0)).isTrue();
        assertThat(CohortLoadSaveDriver.isStratifiedSeed(10)).isTrue();
        assertThat(CohortLoadSaveDriver.isStratifiedSeed(9)).isFalse();
    }

    @Test
    @DisplayName(
            "CohortLoadSaveDriver performs Enhanced Act 2 QuickSave and Act 4 rolling AUTOSAVE pre-midnight HOUR_READY reload with exact parity")
    void enhancedQuickSaveAndAutosaveLoadSaveRoundTripsMatchExactParity() {
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var seed = NewGameSeedLoader.loadStandard(catalogue);
        var context = new PlaythroughScenarioContext(
                catalogue,
                seed,
                tempDir.resolve("enh-work"),
                tempDir.resolve("enh-saves"),
                new MediaBinding.Synthetic());
        var storage = context.createIsolatedSaveStorage("cohort-loadsaves");
        var improvements = ImprovementSelections.allOn();
        PlaySession session = context.createBoundSession(
                improvements, REAL_MEDIA_RECIPE, ENHANCED_SEED, storage, () -> ENHANCED_SEED);
        var collector = new CampaignDiagnosticCollector();
        var observer = new SessionInvariantObserver();
        var hook = PolicyRunHook.bounded(collector.andThen(observer));
        var policy = new LiberationPolicy(LiberationPolicyConfig.enhanced(HeroId.HERO_ONE));

        DriverResult result = CohortLoadSaveDriver.runWithLoadSaves(
                session,
                policy,
                context,
                REAL_MEDIA_RECIPE,
                improvements,
                true,
                ENHANCED_SEED,
                storage,
                hook,
                observer,
                600_000);

        assertThat(result.roundTripsVerified()).isEqualTo(2);
        assertThat(result.finalRun().stopped()).as(result.finalRun().detail()).isTrue();
        assertThat(result.finalRun().projection().activeScreen()).isEqualTo(NavigationScreen.VICTORY_ENDING);
        assertThat(observer.isClean())
                .as("Violations: %s", observer.violations())
                .isTrue();
    }

    @Test
    @DisplayName("CohortLoadSaveDriver detects tampered post-reload credit projection as LOAD_SAVE_PARITY_MISMATCH")
    void detectsTamperedProjectionParityMismatch() {
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var seed = NewGameSeedLoader.loadStandard(catalogue);
        var context = new PlaythroughScenarioContext(
                catalogue,
                seed,
                tempDir.resolve("tamper-work"),
                tempDir.resolve("tamper-saves"),
                new MediaBinding.Synthetic());
        var storage = context.createIsolatedSaveStorage("tamper");
        PlaySession session = context.createBoundSession(
                ImprovementSelections.allOff(), REAL_MEDIA_RECIPE, CLASSIC_SEED, storage, () -> CLASSIC_SEED);
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenNewGameSetup());
        CampaignPlaythroughStages.apply(session, new GameCommand.AdvanceFromNewGameSetup());
        CampaignPlaythroughStages.apply(session, new GameCommand.SelectHero(HeroId.HERO_ONE));

        SessionProjection expected = session.gateway().readProjection();
        CampaignView.Active a = (CampaignView.Active) expected.campaign();
        var tamperedResources = new CampaignResources(
                a.resources().credits() + 1L,
                a.resources().detoxin(),
                a.resources().energon(),
                a.resources().kremir(),
                a.resources().lepitium(),
                a.resources().raenium(),
                a.resources().texon(),
                a.resources().productionRate());
        var tamperedActive = new CampaignView.Active(
                a.campaignId(),
                a.hero(),
                a.date(),
                a.opportunityCounter(),
                tamperedResources,
                a.facilityCount(),
                a.storyGrade(),
                a.elapsedHours(),
                a.lastCommandElapsedHours(),
                a.owedHourPending(),
                a.knownBodies(),
                a.localForces(),
                a.pendingNotice(),
                a.economy());
        var tampered = new SessionProjection(
                expected.sessionId(),
                expected.revision(),
                expected.health(),
                expected.activeScreen(),
                expected.campaignCreated(),
                expected.mediaState(),
                expected.improvementSelections(),
                tamperedActive,
                expected.saveRequestStatus(),
                expected.legalNextCommands());

        var observer = new SessionInvariantObserver();
        assertThat(CohortLoadSaveDriver.compareProjectionParity("tamper", expected, tampered, observer, 0))
                .isFalse();
        assertThat(observer.violations())
                .extracting(SessionInvariantObserver.InvariantViolation::invariantId)
                .containsExactly("LOAD_SAVE_PARITY_MISMATCH");
    }

    @Test
    @DisplayName(
            "CohortLoadSaveDriver handles a non-midnight screen-entry rolling AUTOSAVE cleanly with exact HOUR_READY parity")
    void handlesNonMidnightScreenEntryRollingAutosave() {
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var seed = NewGameSeedLoader.loadStandard(catalogue);
        var context = new PlaythroughScenarioContext(
                catalogue,
                seed,
                tempDir.resolve("screen-work"),
                tempDir.resolve("screen-saves"),
                new MediaBinding.Synthetic());
        var storage = context.createIsolatedSaveStorage("screen-entry-autosave");
        var improvements = ImprovementSelections.allOn();
        PlaySession session = context.createBoundSession(
                improvements, REAL_MEDIA_RECIPE, ENHANCED_SEED, storage, () -> ENHANCED_SEED);
        var collector = new CampaignDiagnosticCollector();
        var observer = new SessionInvariantObserver();
        var hook = PolicyRunHook.bounded(collector.andThen(observer));
        var policy = new LiberationPolicy(LiberationPolicyConfig.enhanced(HeroId.HERO_ONE));

        // Advance into Act 1 (past storyGrade >= 1) and invoke performAct4AutosaveReload so it intercepts an early
        // screen-entry rolling AUTOSAVE (e.g., ALIEN_TALK or SPACE_COMBAT) at whatever hour it fires.
        var warmup = policy.advanceUntil(
                session,
                LiberationLandmark.VICTORY_ENDING,
                proj -> proj.campaign() instanceof CampaignView.Active a && a.elapsedHours() >= 100,
                5_000,
                hook);
        assertThat(warmup.stopped()).as(warmup.detail()).isTrue();

        Act4AutosaveOutcome outcome = CohortLoadSaveDriver.performAct4AutosaveReload(
                session,
                policy,
                context,
                REAL_MEDIA_RECIPE,
                improvements,
                ENHANCED_SEED,
                storage,
                hook,
                observer,
                25_000);
        assertThat(outcome.earlyStop()).isNull();
        assertThat(outcome.roundTripsAdded())
                .as("Violations: %s", observer.violations())
                .isEqualTo(1);
        assertThat(observer.isClean())
                .as("Violations: %s", observer.violations())
                .isTrue();
    }
}
