package org.openreunion.headless;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.model.FleetStatus;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.testing.bundled.BundledCampaignFixtures;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

class CampaignPlaythroughPolicyTest {
    @Test
    @DisplayName("Equal opening observations produce equal typed command streams despite different hidden seeds")
    void equalPublicHistoryProducesEqualCommands() {
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var seed = NewGameSeedLoader.loadStandard(catalogue);
        var first = PlaySession.forSyntheticTesting(
                catalogue, seed, ImprovementSelections.allOff(), 111L, SaveStorage.unavailable());
        var second = PlaySession.forSyntheticTesting(
                catalogue, seed, ImprovementSelections.allOff(), 999L, SaveStorage.unavailable());

        var policyA = new CampaignPlaythroughPolicy();
        var policyB = new CampaignPlaythroughPolicy();
        for (int step = 0; step < 9; step++) {
            assertThat(first.projection())
                    .usingRecursiveComparison()
                    .ignoringFields("sessionId", "campaign.campaignId")
                    .isEqualTo(second.projection());
            var runA = policyA.advanceTo(first, CampaignLandmark.PAID_HOME_ECONOMY, 1);
            var runB = policyB.advanceTo(second, CampaignLandmark.PAID_HOME_ECONOMY, 1);
            assertThat(runA.commands()).hasSize(1).containsExactlyElementsOf(runB.commands());
        }
        assertThat(first.campaignDiagnostics().orElseThrow().sampledDeadline())
                .isNotEqualTo(second.campaignDiagnostics().orElseThrow().sampledDeadline());
    }

    @Test
    @DisplayName(
            "Two command attempts exhaust the first-hour budget at hero selection with the unmet milestone reported")
    void reportsBudgetExhaustion() {
        var session = PlaySession.forSyntheticTesting(
                DefinitionCatalogueLoader.loadDefault(),
                BundledCampaignFixtures.standardSeed(),
                ImprovementSelections.allOff(),
                808L,
                SaveStorage.unavailable());
        var policy = new CampaignPlaythroughPolicy();

        var run = policy.advanceTo(session, CampaignLandmark.FIRST_HOUR, 2);

        assertThat(run.stopped()).isFalse();
        assertThat(run.steps()).isEqualTo(2);
        assertThat(run.detail()).contains("Step budget exhausted", "FIRST_HOUR", "HERO_SELECTION");
        assertThat(run.projection().activeScreen()).isEqualTo(NavigationScreen.HERO_SELECTION);
    }

    @Test
    @DisplayName("Acknowledging a notice during inspection preserves relaunch after returning from Command Room")
    void inspectionResumesRelaunchAfterNoticeAndScreenChange() {
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                808L,
                SaveStorage.unavailable());
        var policy = new CampaignPlaythroughPolicy();
        var arrival = policy.advanceTo(session, CampaignLandmark.JADE_FIRST_CONTACT, 30_000);
        assertThat(arrival.stopped()).as(arrival.detail()).isTrue();

        var inspection = CampaignLandmark.JADE_POST_CONTACT_INSPECTED;
        var dock = policy.advanceUntil(
                session,
                inspection,
                projection -> ((CampaignView.Active) projection.campaign())
                                .economy()
                                .fleets()
                                .playerFleets()
                                .getFirst()
                                .status()
                        == FleetStatus.DOCKED,
                5);
        assertThat(dock.stopped()).as(dock.detail()).isTrue();
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.FLEET_CONTROL);
        String fleetId = active(session).economy().fleets().selectedMobileFleetId();

        apply(session, new GameCommand.ReturnToCommandRoom());
        for (int hour = 0; hour < 40 && active(session).pendingNotice() instanceof PendingNoticeView.None; hour++) {
            apply(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            apply(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        }
        assertThat(active(session).pendingNotice()).isNotInstanceOf(PendingNoticeView.None.class);

        var resumed = policy.advanceTo(session, inspection, 20);
        assertThat(resumed.stopped()).as(resumed.detail()).isTrue();
        assertThat(resumed.commands().getFirst())
                .isInstanceOfAny(GameCommand.AcknowledgeNotice.class, GameCommand.AcknowledgeDiscoveryNaming.class);
        assertThat(resumed.commands())
                .containsSubsequence(
                        new GameCommand.OpenFleetControl(),
                        new GameCommand.ToggleFleetLaunchOrDock(fleetId),
                        new GameCommand.OpenStarMap());
        assertThat(active(session).economy().fleets().playerFleets())
                .singleElement()
                .satisfies(fleet -> {
                    assertThat(fleet.targetBodyId()).isEqualTo("amnesty.p7");
                    assertThat(fleet.status()).isEqualTo(FleetStatus.ORBITING);
                });
        assertThat(resumed.projection().activeScreen()).isEqualTo(NavigationScreen.MESSAGES_LOG);
    }

    private static CampaignView.Active active(PlaySession session) {
        return (CampaignView.Active) session.projection().campaign();
    }

    private static void apply(PlaySession session, GameCommand command) {
        var outcome =
                session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, command));
        assertThat(outcome.status()).as(outcome.detail()).isEqualTo(CommandStatus.APPLIED);
    }
}
