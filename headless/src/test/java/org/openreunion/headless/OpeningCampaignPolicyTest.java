package org.openreunion.headless;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.ParsedJsonObject;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.KnownBodyView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;

class OpeningCampaignPolicyTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();

    @Test
    @DisplayName(
            "OpeningCampaignPolicy makes identical decisions for equal public history despite differing privileged seeds")
    void identicalPublicHistoryYieldsIdenticalDecisions() {
        var seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        var sessionA = PlaySession.forSyntheticTesting(
                CATALOGUE, seed, ImprovementSelections.allOff(), 111L, SaveStorage.unavailable());
        var sessionB = PlaySession.forSyntheticTesting(
                CATALOGUE, seed, ImprovementSelections.allOff(), 999L, SaveStorage.unavailable());

        var resultA = OpeningCampaignPolicy.runToFirstHour(sessionA, 10);
        var resultB = OpeningCampaignPolicy.runToFirstHour(sessionB, 10);

        assertThat(resultA.goalReached()).isTrue();
        assertThat(resultB.goalReached()).isTrue();
        assertThat(resultA.publicHistory()).isEqualTo(resultB.publicHistory());
        assertThat(resultA.stepsUsed()).isEqualTo(resultB.stepsUsed());
        var active = (CampaignView.Active) resultA.finalProjection().campaign();
        assertThat(active.elapsedHours()).isEqualTo(1);
        assertThat(active.knownBodies())
                .allSatisfy(body -> assertThat(body.systemId()).isEqualTo("amnesty"));
        assertThat(active.knownBodies())
                .filteredOn(KnownBodyView::surveyed)
                .extracting(KnownBodyView::bodyId)
                .containsExactly("amnesty.p4.m2", "amnesty.p4.m4", "amnesty.p5", "amnesty.p5.m1");
    }

    @Test
    @DisplayName("OpeningCampaignPolicy reports unmet visible goal when step budget is exhausted")
    void budgetExhaustionReportsUnmetGoal() {
        var session = PlaySession.forSyntheticTesting(
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                ImprovementSelections.allOff(),
                1L,
                SaveStorage.unavailable());
        var result = OpeningCampaignPolicy.runToFirstHour(session, 2);

        assertThat(result.goalReached()).isFalse();
        assertThat(result.stepsUsed()).isEqualTo(2);
        assertThat(result.summary()).contains("Budget exhausted");
        assertThat(result.finalProjection().activeScreen()).isEqualTo(NavigationScreen.HERO_SELECTION);
    }

    @Test
    @DisplayName(
            "OpeningCampaignPolicy drives headless JSONL from redacted observations identically across differing privileged deadlines")
    void drivesHeadlessRunnerFromRedactedObservationsAcrossDistinctSeeds() throws IOException {
        var standardSeed = NewGameSeedLoader.loadStandard(CATALOGUE);
        var sessionA = PlaySession.forSyntheticTesting(
                CATALOGUE, standardSeed, ImprovementSelections.allOff(), 111L, SaveStorage.unavailable());
        var sessionB = PlaySession.forSyntheticTesting(
                CATALOGUE, standardSeed, ImprovementSelections.allOff(), 999L, SaveStorage.unavailable());

        var traceA = runViaHeadlessJsonl(sessionA, 10);
        var traceB = runViaHeadlessJsonl(sessionB, 10);

        assertThat(traceA.commands()).isEqualTo(traceB.commands());
        assertThat(traceA.wireActions()).isEqualTo(traceB.wireActions());
        assertThat(sessionA.campaignDiagnostics().orElseThrow().sampledDeadline())
                .isNotEqualTo(sessionB.campaignDiagnostics().orElseThrow().sampledDeadline());
        assertThat(traceA.lastResponse().requireObject("campaign").requireInt("elapsedHours"))
                .isEqualTo(1);
        assertThat(traceB.lastResponse().requireObject("campaign").requireInt("elapsedHours"))
                .isEqualTo(1);
    }

    private record HeadlessPolicyTrace(
            List<String> commands, List<String> wireActions, ParsedJsonObject lastResponse) {}

    private static HeadlessPolicyTrace runViaHeadlessJsonl(PlaySession session, int maxSteps) throws IOException {
        var commands = new ArrayList<String>();
        var wireActions = new ArrayList<String>();
        ParsedJsonObject response = invokeLine(session, "{\"command\":\"inspect\"}");
        for (int step = 0; step < maxSteps && !isSettled(response); step++) {
            assertNoPrivilegedLeak(response);
            GameCommand decision =
                    OpeningCampaignPolicy.decideNext(toPublicObservation(response), List.copyOf(commands));
            commands.add(decision.getClass().getSimpleName());
            Map<String, Object> wire = toWireMap(decision);
            wireActions.add(StrictJson.writeCompactJson(wire));
            var attributed = new LinkedHashMap<String, Object>(wire);
            attributed.put("sessionId", response.requireString("sessionId"));
            attributed.put("expectedRevision", response.requireLong("revision"));
            response = invokeLine(session, StrictJson.writeCompactJson(attributed));
            assertThat(response.requireString("status")).isEqualTo("APPLIED");
        }
        assertThat(isSettled(response)).isTrue();
        assertNoPrivilegedLeak(response);
        return new HeadlessPolicyTrace(List.copyOf(commands), List.copyOf(wireActions), response);
    }

    private static ParsedJsonObject invokeLine(PlaySession session, String jsonLine) throws IOException {
        var out = new StringWriter();
        int exit = HeadlessCommandRunner.run(
                new BufferedReader(new StringReader(jsonLine + "\n")), new PrintWriter(out), session);
        assertThat(exit).isZero();
        return StrictJson.parseObject(out.toString().strip(), JsonBudget.COMMAND_RESPONSE, NullPolicy.FORBID_ALL);
    }

    private static boolean isSettled(ParsedJsonObject response) {
        if (!"COMMAND_ROOM".equals(response.requireString("activeScreen")) || !response.isObject("campaign")) {
            return false;
        }
        var campaign = response.requireObject("campaign");
        return campaign.requireInt("elapsedHours") >= 1 && !campaign.has("pendingNotice");
    }

    private static void assertNoPrivilegedLeak(ParsedJsonObject response) {
        if (response.isObject("campaign")) {
            var campaign = response.requireObject("campaign");
            assertThat(campaign.has("sampledDeadline")).isFalse();
            assertThat(campaign.has("gameplayDraws")).isFalse();
            assertThat(campaign.has("randomState")).isFalse();
        }
    }

    private static OpeningCampaignPolicy.PublicObservation toPublicObservation(ParsedJsonObject response) {
        String rawScreen = response.requireString("activeScreen");
        NavigationScreen screen =
                "COLONIZATION".equals(rawScreen) ? NavigationScreen.COLONISATION : NavigationScreen.valueOf(rawScreen);
        if (!response.isObject("campaign")) {
            return new OpeningCampaignPolicy.PublicObservation(screen, false, new PendingNoticeView.None(), 0, false);
        }
        var campaign = response.requireObject("campaign");
        PendingNoticeView notice = new PendingNoticeView.None();
        if (campaign.isObject("pendingNotice")) {
            var pending = campaign.requireObject("pendingNotice");
            notice = new PendingNoticeView.IdeaReady(
                    pending.requireString("noticeId"), pending.requireString("inventionId"));
        }
        return new OpeningCampaignPolicy.PublicObservation(
                screen,
                true,
                notice,
                campaign.requireInt("opportunityCounter"),
                campaign.requireBoolean("owedHourPending"));
    }

    private static Map<String, Object> toWireMap(GameCommand decision) {
        return switch (decision) {
            case GameCommand.OpenNewGameSetup _ -> Map.of("command", "openNewGameSetup");
            case GameCommand.AdvanceFromNewGameSetup _ -> Map.of("command", "advanceFromNewGameSetup");
            case GameCommand.SelectHero(var hero) -> Map.of("command", "selectHero", "hero", hero.stableId());
            case GameCommand.BoostClock(var gesture) -> Map.of("command", "boostClock", "gesture", gesture.name());
            case GameCommand.AdvanceOpportunity(var phase) ->
                Map.of("command", "advanceOpportunity", "phase", phase.name());
            case GameCommand.AcknowledgeNotice(var noticeId) ->
                Map.of("command", "acknowledgeNotice", "noticeId", noticeId);
            default -> throw new AssertionError("Unexpected policy command: " + decision);
        };
    }
}
