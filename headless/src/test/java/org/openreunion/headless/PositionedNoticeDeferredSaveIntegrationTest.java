package org.openreunion.headless;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.model.HeroId;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.SessionHealth;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.testing.bundled.InMemorySaveStorage;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

class PositionedNoticeDeferredSaveIntegrationTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();

    @Test
    @DisplayName(
            "Positioned production notice defers manual save, rejects wrong ACK, writes on settlement, and recovers from fault")
    void integratedPositionedNoticeDeferredSaveAndFaultRecovery() {
        var storage = new InMemorySaveStorage();
        var session = PlaySession.forPositionedNoticeTesting(
                CATALOGUE, NewGameSeedLoader.loadStandard(CATALOGUE), ImprovementSelections.allOff(), 17L, storage);

        submit(session, new GameCommand.OpenNewGameSetup());
        submit(session, new GameCommand.AdvanceFromNewGameSetup());
        submit(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
        submit(session, new GameCommand.RequestSave(1, "clean-start"));
        submit(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));

        CommandOutcome hourOutcome = submit(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        var duringNotice = (CampaignView.Active) hourOutcome.projection().campaign();
        assertThat(duringNotice.pendingNotice()).isInstanceOf(PendingNoticeView.IdeaReady.class);
        var ideaNotice = (PendingNoticeView.IdeaReady) duringNotice.pendingNotice();
        assertThat(ideaNotice.inventionId()).isEqualTo("satellite-carrier");

        long noticeRevision = hourOutcome.revision();
        CommandOutcome deferred = submit(session, new GameCommand.RequestSave(2, "req-1"));
        assertThat(deferred.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(deferred.projection().saveRequestStatus())
                .isInstanceOfSatisfying(SaveRequestStatus.Deferred.class, d -> {
                    assertThat(d.requestId()).isEqualTo("req-1");
                    assertThat(d.slotIndex()).isEqualTo(2);
                    assertThat(d.requestedRevision()).isEqualTo(noticeRevision);
                });

        // Distinct request fails with SAVE_PENDING; repeated req-1 queries status without advancing time.
        assertThat(submit(session, new GameCommand.RequestSave(3, "req-2")).reason())
                .isEqualTo(RejectionReason.SAVE_PENDING);
        CommandOutcome polled = submit(session, new GameCommand.RequestSave(2, "req-1"));
        assertThat(polled.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);
        assertThat(((CampaignView.Active) polled.projection().campaign()).date())
                .isEqualTo(new GameDate(2927, 8, 14, 0));

        // Wrong ACK is rejected without settling or writing.
        assertThat(submit(session, new GameCommand.AcknowledgeNotice("notice#999"))
                        .reason())
                .isEqualTo(RejectionReason.INVALID_TARGET);

        // Matching ACK settles the notice and services the deferred save at the later revision.
        CommandOutcome acked = submit(session, new GameCommand.AcknowledgeNotice(ideaNotice.noticeId()));
        assertThat(acked.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(acked.projection().saveRequestStatus())
                .isInstanceOfSatisfying(SaveRequestStatus.Written.class, w -> {
                    assertThat(w.requestId()).isEqualTo("req-1");
                    assertThat(w.slotIndex()).isEqualTo(2);
                    assertThat(w.capturedRevision()).isGreaterThan(noticeRevision);
                });

        // Cancelling after write reports AlreadyWritten.
        CommandOutcome lateCancel = submit(session, new GameCommand.CancelSave("req-1"));
        assertThat(lateCancel.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.AlreadyWritten.class);

        // Fault containment and recovery from clean-start slot 1.
        session.latchSessionFault("Simulated partial write");
        assertThat(session.projection().health()).isEqualTo(SessionHealth.SESSION_FAULTED);
        CommandOutcome recovered = submit(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)));
        assertThat(recovered.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(recovered.projection().health()).isEqualTo(SessionHealth.HEALTHY);
        assertThat(recovered.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
    }

    private static CommandOutcome submit(PlaySession session, GameCommand command) {
        return session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, command));
    }
}
