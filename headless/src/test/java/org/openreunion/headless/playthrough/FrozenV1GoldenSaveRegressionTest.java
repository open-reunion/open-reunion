package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.headless.LiberationLandmark;
import org.openreunion.headless.LiberationPolicy;
import org.openreunion.headless.LiberationPolicyConfig;
import org.openreunion.headless.PolicyRunHook;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NativeSaveCodec;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.model.HeroId;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.SessionHealth;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FleetRosterView.TradeRouteAssignment;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

/**
 * Media-free regression suite verifying lossless loading and clean continuation of two clean-room frozen {@code v1.0.0}
 * ({@code d4e59fa}) Native Save v1 fixtures captured against the pinned {@link ProceduralSyntheticMediaFixture} recipe.
 */
class FrozenV1GoldenSaveRegressionTest {
    private static final String CLASSIC_FIXTURE =
            "/org/openreunion/headless/playthrough/v1-0-0-classic-midgame-slot-01.json";
    private static final String ENHANCED_FIXTURE =
            "/org/openreunion/headless/playthrough/v1-0-0-enhanced-lategame-autosave.json";
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final int CONTINUATION_STEP_BUDGET = 3_500;
    private static final int MIN_CONTINUATION_HOURS = 50;

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Clean-room frozen v1.0.0 CLASSIC mid-game manual save decodes losslessly, passes invariants, continues cleanly, and re-saves on HEAD")
    void classicMidGameFrozenV1GoldenSaveLoadsAndContinuesCleanly() throws IOException {
        byte[] raw = readFixture(CLASSIC_FIXTURE);
        NativeSaveCodec.DecodedSave decoded = NativeSaveCodec.decode(raw, CATALOGUE);
        CampaignSnapshot snap = decoded.snapshot();
        assertThat(decoded.kind()).isEqualTo(SaveKind.MANUAL);
        assertThat(snap.improvements()).isEqualTo(ImprovementSelections.allOff());
        assertThat(snap.storyGrade()).isGreaterThanOrEqualTo(3);

        var fixture = ProceduralSyntheticMediaFixture.materialise(tempDir.resolve("media-classic"), CATALOGUE);
        Path saveDir = tempDir.resolve("saves-classic");
        Files.createDirectories(saveDir);
        Files.write(saveDir.resolve("slot-01.json"), raw);
        var storage = new FileSaveStorage(saveDir);
        var seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOn())
                .withMediaDirectory(fixture.rootDir());

        PlaySession session =
                PlaySession.forMediaTesting(CATALOGUE, seed, prefs, fixture.recipe(), 808L, storage, () -> 808L);
        assertThat(CampaignPlaythroughStages.apply(session, new GameCommand.OpenEntryDisk())
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        CommandOutcome loaded =
                CampaignPlaythroughStages.apply(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)));
        assertThat(loaded.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(loaded.projection().health()).isEqualTo(SessionHealth.HEALTHY);
        assertThat(loaded.projection().improvementSelections()).isEqualTo(ImprovementSelections.allOff());

        var collector = new CampaignDiagnosticCollector();
        var observer = new SessionInvariantObserver();
        observer.onReload(loaded.projection());
        var hook = PolicyRunHook.bounded(collector.andThen(observer));
        int startHour = ((CampaignView.Active) loaded.projection().campaign()).elapsedHours();
        int targetHour = startHour + MIN_CONTINUATION_HOURS;

        var policy = new LiberationPolicy(LiberationPolicyConfig.classicQualification(HeroId.HERO_ONE));
        RunResult continued = policy.advanceUntil(
                session,
                LiberationLandmark.VICTORY_ENDING,
                proj -> elapsedHoursAtLeast(proj, targetHour),
                CONTINUATION_STEP_BUDGET,
                hook);

        assertThat(continued.projection().health()).isEqualTo(SessionHealth.HEALTHY);
        assertThat(elapsedHoursOf(continued.projection())).isGreaterThan(startHour);
        assertThat(collector.totalUnexpectedRejections())
                .as("Unexpected rejections after v1.0.0 CLASSIC load: %s", collector.unexpectedRejections())
                .isZero();
        assertThat(observer.isClean())
                .as("Invariant violations after v1.0.0 CLASSIC load: %s", observer.violations())
                .isTrue();

        // Re-save to manual slot 2 and reload cleanly on HEAD.
        CommandOutcome saveReq =
                CampaignPlaythroughStages.submitRaw(session, new GameCommand.RequestSave(2, "head-classic-resave"));
        int guard = 0;
        while (saveReq.projection().saveRequestStatus() instanceof SaveRequestStatus.Deferred && guard < 128) {
            saveReq = CampaignPlaythroughStages.submitRaw(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
            guard++;
        }
        assertThat(saveReq.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Written.class);

        PlaySession reloaded =
                PlaySession.forMediaTesting(CATALOGUE, seed, prefs, fixture.recipe(), 808L, storage, () -> 808L);
        CampaignPlaythroughStages.apply(reloaded, new GameCommand.OpenEntryDisk());
        CommandOutcome reloadOut =
                CampaignPlaythroughStages.apply(reloaded, new GameCommand.LoadSave(new SaveSlot.ManualSlot(2)));
        assertThat(reloadOut.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(reloadOut.projection().health()).isEqualTo(SessionHealth.HEALTHY);
        assertThat(reloadOut.projection().improvementSelections()).isEqualTo(ImprovementSelections.allOff());
        observer.onReload(reloadOut.projection());
        assertThat(observer.isClean())
                .as("Violations: %s", observer.violations())
                .isTrue();
    }

    @Test
    @DisplayName(
            "Clean-room frozen v1.0.0 ENHANCED late-game rolling AUTOSAVE preserves active trade route and concurrent university courses across load and continuation")
    void enhancedLateGameFrozenV1GoldenAutosaveLoadsAndContinuesCleanly() throws IOException {
        byte[] raw = readFixture(ENHANCED_FIXTURE);
        NativeSaveCodec.DecodedSave decoded = NativeSaveCodec.decode(raw, CATALOGUE);
        CampaignSnapshot snap = decoded.snapshot();
        assertThat(decoded.kind()).isEqualTo(SaveKind.AUTOSAVE);
        assertThat(snap.improvements()).isEqualTo(ImprovementSelections.allOn());
        assertThat(snap.storyGrade()).isGreaterThanOrEqualTo(5);
        assertThat(snap.strategic().forces().tradeRoutes()).isNotEmpty();
        assertThat(snap.strategic().economy().personnel().courses()).hasSizeGreaterThanOrEqualTo(2);

        var fixture = ProceduralSyntheticMediaFixture.materialise(tempDir.resolve("media-enhanced"), CATALOGUE);
        Path saveDir = tempDir.resolve("saves-enhanced");
        Files.createDirectories(saveDir);
        Files.write(saveDir.resolve("autosave.json"), raw);
        var storage = new FileSaveStorage(saveDir);
        var seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOff())
                .withMediaDirectory(fixture.rootDir());

        PlaySession session =
                PlaySession.forMediaTesting(CATALOGUE, seed, prefs, fixture.recipe(), 3014L, storage, () -> 3014L);
        assertThat(CampaignPlaythroughStages.apply(session, new GameCommand.OpenEntryDisk())
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        CommandOutcome loaded =
                CampaignPlaythroughStages.apply(session, new GameCommand.LoadSave(new SaveSlot.RollingSlot()));
        assertThat(loaded.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(loaded.projection().health()).isEqualTo(SessionHealth.HEALTHY);
        assertThat(loaded.projection().improvementSelections()).isEqualTo(ImprovementSelections.allOn());

        CampaignView.Active active = (CampaignView.Active) loaded.projection().campaign();
        assertThat(active.economy().personnel().courses()).hasSizeGreaterThanOrEqualTo(2);
        assertThat(active.economy().fleets().playerFleets())
                .anyMatch(f -> f.tradeRoute() instanceof TradeRouteAssignment.Active);

        var collector = new CampaignDiagnosticCollector();
        var observer = new SessionInvariantObserver();
        observer.onReload(loaded.projection());
        var hook = PolicyRunHook.bounded(collector.andThen(observer));
        int startHour = active.elapsedHours();
        int initialCourses = active.economy().personnel().courses().size();
        // Rolling AUTOSAVE captures ContinuationKind.HOUR_READY, so complete the owed hour before calling BoostClock.
        if (active.owedHourPending()) {
            exec(session, new GameCommand.AdvanceOpportunity(Phase.WAITING), hook);
            drainNotices(session, hook);
        }
        for (int h = 0; h < MIN_CONTINUATION_HOURS; h++) {
            exec(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED), hook);
            exec(session, new GameCommand.AdvanceOpportunity(Phase.WAITING), hook);
            drainNotices(session, hook);
        }

        SessionProjection finalProj = session.gateway().readProjection();
        assertThat(finalProj.health()).isEqualTo(SessionHealth.HEALTHY);
        assertThat(elapsedHoursOf(finalProj))
                .as("ENHANCED golden autosave must advance cleanly past hour %d", startHour)
                .isGreaterThanOrEqualTo(startHour + MIN_CONTINUATION_HOURS);
        assertThat(initialCourses).isGreaterThanOrEqualTo(2);
        assertThat(collector.totalUnexpectedRejections())
                .as("Unexpected rejections after v1.0.0 ENHANCED load: %s", collector.unexpectedRejections())
                .isZero();
        assertThat(observer.isClean())
                .as("Invariant violations after v1.0.0 ENHANCED load: %s", observer.violations())
                .isTrue();
        observer.verifyRollingAutosaveDecodes(storage, CATALOGUE);
        assertThat(observer.isClean())
                .as("Violations: %s", observer.violations())
                .isTrue();
        assertThat(storage.read(new SaveSlot.RollingSlot(), CATALOGUE))
                .isInstanceOf(SaveStorage.LoadResult.Loaded.class);
    }

    private static void exec(PlaySession session, GameCommand command, PolicyRunHook hook) {
        SessionProjection before = session.gateway().readProjection();
        CommandOutcome out = CampaignPlaythroughStages.submitRaw(session, command);
        hook.record(command, before, out, false);
    }

    private static void drainNotices(PlaySession session, PolicyRunHook hook) {
        for (int i = 0; i < 64; i++) {
            SessionProjection proj = session.gateway().readProjection();
            if (proj.activeScreen() == NavigationScreen.ALIEN_SCENE) {
                exec(session, new GameCommand.DismissAlienScene(), hook);
                continue;
            }
            if (!(proj.campaign() instanceof CampaignView.Active active)) {
                return;
            }
            PendingNoticeView pn = active.pendingNotice();
            if (pn instanceof PendingNoticeView.None) {
                return;
            }
            exec(session, new GameCommand.AcknowledgeNotice(noticeIdOf(pn)), hook);
        }
    }

    private static String noticeIdOf(PendingNoticeView pn) {
        return switch (pn) {
            case PendingNoticeView.IdeaReady n -> n.noticeId();
            case PendingNoticeView.CourseCompleted n -> n.noticeId();
            case PendingNoticeView.CivilNotice n -> n.noticeId();
            case PendingNoticeView.DiscoveryPrompt n -> n.noticeId();
            case PendingNoticeView.LocalJobReturned n -> n.noticeId();
            case PendingNoticeView.ResearchCompleted n -> n.noticeId();
            case PendingNoticeView.ResearchAdvisory n -> n.noticeId();
            case PendingNoticeView.MoonExploration n -> n.noticeId();
            case PendingNoticeView.ReconNotice n -> n.noticeId();
            case PendingNoticeView.SatelliteTheft n -> n.noticeId();
            case PendingNoticeView.FirstContact n -> n.noticeId();
            case PendingNoticeView.StoryMessageLine n -> n.noticeId();
            case PendingNoticeView.ColonyFounded n -> n.noticeId();
            case PendingNoticeView.CampaignAlert n -> n.noticeId();
            case PendingNoticeView.None _ -> "";
        };
    }

    private static byte[] readFixture(String resourcePath) throws IOException {
        try (InputStream in = FrozenV1GoldenSaveRegressionTest.class.getResourceAsStream(resourcePath)) {
            assertThat(in)
                    .as("Missing golden-save fixture resource: %s", resourcePath)
                    .isNotNull();
            return in.readAllBytes();
        }
    }

    private static int elapsedHoursOf(SessionProjection proj) {
        return proj.campaign() instanceof CampaignView.Active active ? active.elapsedHours() : -1;
    }

    private static boolean elapsedHoursAtLeast(SessionProjection proj, int minHour) {
        return elapsedHoursOf(proj) >= minHour;
    }
}
