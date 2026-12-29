package org.openreunion.session;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.initialisation.ProfileMatrixDomainProbes;
import org.openreunion.media.admission.MediaRejection;
import org.openreunion.media.admission.MediaRejectionReason;
import org.openreunion.model.HeroId;
import org.openreunion.model.MainComputerMode;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.CampaignSnapshot.InventionEntry;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.session.workflow.SessionWorkflowState;
import org.openreunion.testing.CoreTestCatalogues;
import org.openreunion.testing.SnapshotSaveStorage;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

class PlaySessionProjectionParityTest {
    private static final String HOME = "amnesty.p5";

    @Test
    @DisplayName(
            "Clock-only projection reuse matches fresh assembly across setup, ticks, facilities, notices, screens, saves, and media failure")
    void clockOnlyProjectionReuseMatchesFreshAssemblyAtEveryBoundary() {
        DefinitionCatalogue catalogue = ProfileMatrixDomainProbes.defaultCatalogue();
        String colonisedMoon = ProfileMatrixDomainProbes.pickDetoxinMoonId();
        String stationMoon = ProfileMatrixDomainProbes.pickMiningStationMoonId();
        CampaignSnapshot baseSnap = ProfileMatrixDomainProbes.buildMatrixSnapshot(
                catalogue, ImprovementSelections.allOff(), "COMMAND_ROOM", 0, 1, colonisedMoon, stationMoon);
        var patchedInventions = baseSnap.inventions().stream()
                .map(entry -> "satellite-carrier".equals(entry.id().value())
                        ? new InventionEntry(entry.id(), ResearchKnowledge.UNKNOWN, -1)
                        : entry)
                .toList();
        CampaignSnapshot patchedSnap = new CampaignSnapshot(
                baseSnap.campaignId(),
                baseSnap.capturedRevision(),
                baseSnap.heroId(),
                baseSnap.improvements(),
                baseSnap.ruleSetId(),
                baseSnap.ruleSetRevision(),
                baseSnap.catalogueSetId(),
                baseSnap.catalogueFingerprint(),
                baseSnap.date(),
                baseSnap.opportunityCounter(),
                baseSnap.continuation(),
                baseSnap.admittedPhase(),
                baseSnap.admittedContext(),
                baseSnap.activeScreen(),
                baseSnap.credits(),
                baseSnap.homeOres(),
                baseSnap.productionRate(),
                baseSnap.storyGrade(),
                baseSnap.sampledDeadline(),
                baseSnap.elapsedHours(),
                baseSnap.universe(),
                baseSnap.facilities(),
                baseSnap.facilityAllocatorLastSequence(),
                patchedInventions,
                baseSnap.noticeAllocatorLastSequence(),
                baseSnap.strategic());
        var seed = CoreTestCatalogues.seedFromSnapshot(catalogue, patchedSnap);
        var storage = new SnapshotSaveStorage();
        var improvements =
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true).with(Improvement.TRADE_ROUTES, true);
        var session = PlaySession.forPositionedNoticeTesting(catalogue, seed, improvements, 55L, storage);

        assertParity(session, session.projection());

        // Pre-campaign setup sequence.
        assertAppliedParity(session, new GameCommand.OpenNewGameSetup());
        assertAppliedParity(session, new GameCommand.SetImprovement(Improvement.KEYBOARD_INPUT, true));
        assertAppliedParity(session, new GameCommand.AdvanceFromNewGameSetup());
        assertAppliedParity(session, new GameCommand.SelectHero(HeroId.HERO_ONE));

        // Sub-hour opportunity ticks (clock-only fast path), clock boost (clock-only fast path), and full hour
        // advance.
        assertAppliedParity(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        assertAppliedParity(session, new GameCommand.AdvanceOpportunity(Phase.HELD));
        assertAppliedParity(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        assertAppliedParity(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));

        // Positioned notice triggers on first hour -> defer manual save across notice, then acknowledge.
        SessionProjection atNotice = session.projection();
        CampaignView.Active noticeActive = (CampaignView.Active) atNotice.campaign();
        assertThat(noticeActive.pendingNotice()).isNotInstanceOf(PendingNoticeView.None.class);
        String noticeId = noticeIdOf(noticeActive.pendingNotice());

        CommandOutcome deferredSave = assertAppliedParity(session, new GameCommand.RequestSave(1, "defer-at-notice"));
        assertThat(deferredSave.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);

        // Sub-hour / rejected command while deferred save & notice pending still preserves parity.
        CommandOutcome rejectedBoost =
                submitAndVerifyParity(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        assertThat(rejectedBoost.status()).isEqualTo(CommandStatus.REJECTED);

        CommandOutcome acked = assertAppliedParity(session, new GameCommand.AcknowledgeNotice(noticeId));
        assertThat(acked.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Written.class);

        // Repeated clock boosts and sub-hour opportunities after campaign actions.
        assertAppliedParity(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        assertAppliedParity(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        assertAppliedParity(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));

        // Hire builder, then screen switches, facility placement, Main Computer mode switches, and Star Map selection.
        assertAppliedParity(session, new GameCommand.OpenPersonnel());
        assertAppliedParity(session, new GameCommand.HireCandidate("arwen-nielson"));
        assertAppliedParity(session, new GameCommand.OpenColonySurface());
        boolean placed = false;
        for (int row = 20; row <= 30 && !placed; row += 4) {
            for (int col = 20; col <= 60 && !placed; col += 4) {
                CommandOutcome attempt =
                        submitAndVerifyParity(session, new GameCommand.PlaceFacility("housing", HOME, col, row, false));
                if (attempt.status() == CommandStatus.APPLIED) {
                    placed = true;
                }
            }
        }
        assertThat(placed).isTrue();
        assertAppliedParity(session, new GameCommand.AdvanceOpportunity(Phase.HELD));
        assertAppliedParity(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        assertAppliedParity(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        assertAppliedParity(session, new GameCommand.OpenMainComputer());
        assertAppliedParity(session, new GameCommand.SelectMainComputerMode(MainComputerMode.USEFUL));
        assertAppliedParity(session, new GameCommand.SelectMainComputerMode(MainComputerMode.ALIEN));
        assertAppliedParity(session, new GameCommand.OpenStarMap());
        assertAppliedParity(session, new GameCommand.SwitchStarMapSystem("amnesty"));
        assertAppliedParity(session, new GameCommand.ReturnToCommandRoom());

        // Disk save/load parity.
        assertAppliedParity(session, new GameCommand.OpenCampaignDisk());
        assertAppliedParity(session, new GameCommand.RequestSave(2, "slot-2-parity"));
        assertAppliedParity(session, new GameCommand.OpenCampaignDisk());
        assertAppliedParity(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(2)));

        // Runtime media failure returns to MEDIA_BOOTSTRAP cleanly with identical projection.
        session.reportMediaFailure(new MediaRejection(
                MediaRejectionReason.MEMBER_FORMAT_INVALID,
                "parity-test",
                "TEST.PIC",
                SessionWorkflowState.SYNTHETIC_TEST_RECIPE.recipeId(),
                SessionWorkflowState.SYNTHETIC_TEST_RECIPE.recipeRevision(),
                "Simulated media failure"));
        assertParity(session, session.projection());
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.MEDIA_BOOTSTRAP);
    }

    private static CommandOutcome assertAppliedParity(PlaySession session, GameCommand command) {
        CommandOutcome outcome = submitAndVerifyParity(session, command);
        assertThat(outcome.status())
                .as("Expected APPLIED for %s (%s)", command, outcome.detail())
                .isEqualTo(CommandStatus.APPLIED);
        return outcome;
    }

    private static CommandOutcome submitAndVerifyParity(PlaySession session, GameCommand command) {
        CommandOutcome outcome =
                session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, command));
        assertParity(session, outcome.projection());
        return outcome;
    }

    private static void assertParity(PlaySession session, SessionProjection observed) {
        SessionProjection fresh = session.assembleFreshProjectionForTesting();
        assertThat(observed).isEqualTo(fresh);
        assertThat(session.projection()).isEqualTo(fresh);
    }

    private static String noticeIdOf(PendingNoticeView pendingNotice) {
        return switch (pendingNotice) {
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
            case PendingNoticeView.None _ -> throw new AssertionError("Expected active notice");
        };
    }
}
