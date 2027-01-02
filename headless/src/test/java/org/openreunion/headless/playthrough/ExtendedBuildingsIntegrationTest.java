package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.headless.PolicyRunHook;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.model.HeroId;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.SessionHealth;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

/**
 * Integration verification exercising {@link Improvement#EXTENDED_BUILDINGS} with more than 100 live facilities on a
 * single colony, hourly simulation, and Native Save v1 save/reload continuity on procedural-synthetic terrain.
 */
class ExtendedBuildingsIntegrationTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final String HOME = "amnesty.p5";
    private static final long SEED = 12_345L;
    private static final int TARGET_HOME_FACILITIES = 110;
    private static final int HOURS_PER_SEGMENT = 24;

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "EXTENDED_BUILDINGS places >100 facilities on New Earth, advances cleanly under SessionInvariantObserver, and round-trips through FileSaveStorage")
    void extendedBuildingsOverHundredFacilitiesSaveReloadAndContinue() throws IOException {
        var fixture = ProceduralSyntheticMediaFixture.materialise(tempDir.resolve("media"), CATALOGUE);
        NewGameSeed richSeed = loadRichCreditsSeed(5_000_000L);
        ImprovementSelections extended = ImprovementSelections.allOff().with(Improvement.EXTENDED_BUILDINGS, true);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(extended)
                .withMediaDirectory(fixture.rootDir());
        var storage = new FileSaveStorage(tempDir.resolve("saves"));

        PlaySession session =
                PlaySession.forMediaTesting(CATALOGUE, richSeed, prefs, fixture.recipe(), SEED, storage, () -> SEED);
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenNewGameSetup());
        CampaignPlaythroughStages.apply(session, new GameCommand.AdvanceFromNewGameSetup());
        CampaignPlaythroughStages.apply(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
        assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(session.gateway().readProjection().improvementSelections()).isEqualTo(extended);

        var collector = new CampaignDiagnosticCollector();
        var observer = new SessionInvariantObserver();
        var hook = PolicyRunHook.bounded(collector.andThen(observer));

        // Facility placement requires a hired Builder.
        execute(session, new GameCommand.OpenPersonnel(), hook, false);
        assertThat(execute(session, new GameCommand.HireCandidate("arwen-nielson"), hook, false)
                        .status())
                .isEqualTo(CommandStatus.APPLIED);

        // Open colony surface on New Earth and build 2x2 facilities until > 100 facilities exist on amnesty.p5.
        execute(session, new GameCommand.OpenColonySurface(), hook, false);
        assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);

        int placed = 0;
        for (int row = 1; row <= 38 && homeFacilityCount(session) < TARGET_HOME_FACILITIES; row++) {
            for (int col = 1; col <= 62 && homeFacilityCount(session) < TARGET_HOME_FACILITIES; col++) {
                CommandOutcome out =
                        execute(session, new GameCommand.PlaceFacility("housing", HOME, col, row, false), hook, true);
                if (out.status() == CommandStatus.APPLIED) {
                    placed++;
                }
            }
        }
        int totalHome = homeFacilityCount(session);
        assertThat(placed).as("Must place dozens of facilities cleanly").isGreaterThan(80);
        assertThat(totalHome)
                .as("New Earth must hold > 100 facilities (%d placed)", placed)
                .isGreaterThan(100);

        execute(session, new GameCommand.ReturnToCommandRoom(), hook, false);
        advanceHours(session, HOURS_PER_SEGMENT, hook);
        assertThat(observer.isClean())
                .as("Violations: %s", observer.violations())
                .isTrue();
        assertThat(collector.totalUnexpectedRejections())
                .as("Unexpected rejections: %s", collector.unexpectedRejections())
                .isZero();

        // Save to ManualSlot(1), destroy session, reload into default allOn host, verify EXTENDED_BUILDINGS and >100.
        CommandOutcome saveReq = execute(session, new GameCommand.RequestSave(1, "extended-110"), hook, false);
        int guard = 0;
        while (saveReq.projection().saveRequestStatus() instanceof SaveRequestStatus.Deferred && guard < 128) {
            saveReq = execute(session, new GameCommand.AdvanceOpportunity(Phase.WAITING), hook, false);
            guard++;
        }
        assertThat(saveReq.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Written.class);

        ApplicationPreferences oppositePrefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOn())
                .withMediaDirectory(fixture.rootDir());
        PlaySession reloaded = PlaySession.forMediaTesting(
                CATALOGUE, richSeed, oppositePrefs, fixture.recipe(), SEED, storage, () -> SEED);
        assertThat(CampaignPlaythroughStages.apply(reloaded, new GameCommand.OpenEntryDisk())
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        CommandOutcome loadOut =
                CampaignPlaythroughStages.apply(reloaded, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)));
        assertThat(loadOut.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(loadOut.projection().health()).isEqualTo(SessionHealth.HEALTHY);
        assertThat(loadOut.projection().improvementSelections()).isEqualTo(extended);
        assertThat(homeFacilityCount(reloaded)).isEqualTo(totalHome).isGreaterThan(100);

        observer.onReload(loadOut.projection());
        advanceHours(reloaded, HOURS_PER_SEGMENT, hook);

        assertThat(reloaded.gateway().readProjection().health()).isEqualTo(SessionHealth.HEALTHY);
        assertThat(homeFacilityCount(reloaded)).isEqualTo(totalHome).isGreaterThan(100);
        assertThat(observer.isClean())
                .as("Violations: %s", observer.violations())
                .isTrue();
        assertThat(collector.totalUnexpectedRejections())
                .as("Unexpected rejections: %s", collector.unexpectedRejections())
                .isZero();
    }

    private static NewGameSeed loadRichCreditsSeed(long credits) throws IOException {
        try (InputStream in = NewGameSeedLoader.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            assertThat(in).isNotNull();
            String raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            String patched = raw.replaceFirst("\"credits\":\\s*120000", "\"credits\": " + credits);
            assertThat(patched).isNotEqualTo(raw);
            return NewGameSeedLoader.decode(patched.getBytes(StandardCharsets.UTF_8), CATALOGUE);
        }
    }

    private static int homeFacilityCount(PlaySession session) {
        return (int) CampaignPlaythroughStages.activeCampaign(session).economy().facilities().stream()
                .filter(f -> HOME.equals(f.bodyId()))
                .count();
    }

    private static CommandOutcome execute(
            PlaySession session, GameCommand command, PolicyRunHook hook, boolean spatialScan) {
        var before = session.gateway().readProjection();
        CommandOutcome out = CampaignPlaythroughStages.submitRaw(session, command);
        boolean whitelistedRetry = spatialScan && out.status() == CommandStatus.REJECTED;
        hook.record(command, before, out, whitelistedRetry);
        return out;
    }

    private static void advanceHours(PlaySession session, int hours, PolicyRunHook hook) {
        for (int h = 0; h < hours; h++) {
            execute(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED), hook, false);
            execute(session, new GameCommand.AdvanceOpportunity(Phase.WAITING), hook, false);
            for (int n = 0; n < 64; n++) {
                CampaignView.Active active = CampaignPlaythroughStages.activeCampaign(session);
                PendingNoticeView pn = active.pendingNotice();
                if (pn instanceof PendingNoticeView.None) {
                    break;
                }
                execute(session, new GameCommand.AcknowledgeNotice(noticeIdOf(pn)), hook, false);
            }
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
}
