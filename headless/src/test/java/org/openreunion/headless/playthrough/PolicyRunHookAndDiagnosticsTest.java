package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.collections.UnmodifiableEnumMap;
import org.openreunion.collections.UnmodifiableEnumSet;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.headless.LiberationLandmark;
import org.openreunion.headless.LiberationPolicy;
import org.openreunion.headless.LiberationPolicyConfig;
import org.openreunion.headless.PolicyRunHook;
import org.openreunion.headless.playthrough.PlaythroughSuiteRunner.ConcurrencyLimit;
import org.openreunion.headless.playthrough.PlaythroughSuiteRunner.MediaRoots;
import org.openreunion.headless.playthrough.PlaythroughSuiteRunner.RunOptions;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.HeroId;
import org.openreunion.model.OreKind;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.SessionHealth;
import org.openreunion.session.SessionId;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ColonyEconomyView;
import org.openreunion.session.projection.FacilityView;
import org.openreunion.session.projection.FleetRosterView;
import org.openreunion.session.projection.FleetRosterView.FleetSlotRowView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.GroundCombatView;
import org.openreunion.session.projection.GroundCombatView.GroundCombatResultView;
import org.openreunion.session.projection.LocalForceView;
import org.openreunion.session.projection.MediaStateProjection;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.session.projection.SpaceCombatView;
import org.openreunion.session.projection.SpaceCombatView.PendingSpaceEncounterView;
import org.openreunion.session.projection.TerminalOutcome;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.Phase;

class PolicyRunHookAndDiagnosticsTest {

    private static final long WAVE_1_DEFEAT_SEED = 2219165490L; // ce8127f index 1 (0x8445C732)

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Bounded PolicyRunHook returns exact 0 commands for empty nested segments and exact trailing slice for short nested segments after ring saturation")
    void boundedHookHandlesNestedZeroAndShortSegmentsAfterSaturation() {
        var hook = PolicyRunHook.bounded(PolicyRunHook.DEFAULT_TRAILING_CAPACITY, (_, _, _, _) -> {});
        SessionProjection dummy = activeProjection(
                NavigationScreen.COMMAND_ROOM,
                10,
                2,
                50_000L,
                new TerminalOutcome.None(),
                true,
                true,
                100,
                List.of(),
                List.of());
        for (int i = 1; i <= 100; i++) {
            var cmd = new GameCommand.StepSpaceCombat(i);
            var outcome = new CommandOutcome(
                    CommandStatus.APPLIED,
                    RejectionReason.NONE,
                    "ok",
                    dummy.sessionId(),
                    i,
                    List.of(),
                    dummy,
                    LocalisedText.NONE);
            hook.record(cmd, dummy, outcome, false);
        }

        long zeroStart = hook.commandsExecuted();
        RunResult emptySegment = hook.finish(true, zeroStart, "empty", dummy);
        assertThat(emptySegment.commandsExecuted()).isZero();
        assertThat(emptySegment.steps()).isZero();
        assertThat(emptySegment.commands()).isEmpty();

        long shortStart = hook.commandsExecuted();
        for (int i = 101; i <= 105; i++) {
            var cmd = new GameCommand.StepSpaceCombat(i);
            var outcome = new CommandOutcome(
                    CommandStatus.APPLIED,
                    RejectionReason.NONE,
                    "ok",
                    dummy.sessionId(),
                    i,
                    List.of(),
                    dummy,
                    LocalisedText.NONE);
            hook.record(cmd, dummy, outcome, false);
        }
        RunResult shortSegment = hook.finish(true, shortStart, "short", dummy);
        assertThat(shortSegment.commandsExecuted()).isEqualTo(5L);
        assertThat(shortSegment.steps()).isEqualTo(5);
        assertThat(shortSegment.commands())
                .containsExactly(
                        new GameCommand.StepSpaceCombat(101),
                        new GameCommand.StepSpaceCombat(102),
                        new GameCommand.StepSpaceCombat(103),
                        new GameCommand.StepSpaceCombat(104),
                        new GameCommand.StepSpaceCombat(105));
    }

    @Test
    @DisplayName(
            "Failed PlaythroughScenarioResult preserves exact non-zero commandsExecuted and checkpointsVerified through runner, report JSON, Markdown, and failure diagnostic bundle")
    void failedScenarioResultPreservesCommandsExecutedAndCheckpoints() throws Exception {
        Path diagnosticsDir = tempDir.resolve("diag");
        var scenario = new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "failed-with-counters";
            }

            @Override
            public String description() {
                return "Failed scenario carrying exact command and checkpoint counters";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return PlaythroughMediaMode.SYNTHETIC;
            }

            @Override
            public long seed() {
                return 42L;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) {
                return PlaythroughScenarioResult.failed(
                        this,
                        PlaythroughClassification.POLICY_FAILURE,
                        12_345L,
                        3,
                        "Defeat after checkpoints",
                        "detail");
            }
        };

        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var seed = NewGameSeedLoader.loadStandard(catalogue);
        PlaythroughAssessmentReport report = PlaythroughSuiteRunner.run(
                List.of(scenario),
                catalogue,
                seed,
                tempDir.resolve("runs"),
                MediaRoots.syntheticOnly(),
                RunOptions.builder()
                        .concurrencyLimit(new ConcurrencyLimit.Fixed(1))
                        .failureDiagnosticsDir(diagnosticsDir)
                        .build());

        assertThat(report.results()).hasSize(1);
        PlaythroughScenarioResult res = report.results().getFirst();
        assertThat(res.commandsExecuted()).isEqualTo(12_345L);
        assertThat(res.checkpointsVerified()).isEqualTo(3);

        var reportJson =
                StrictJson.parseObject(report.toJsonReport(), JsonBudget.COMMAND_RESPONSE, NullPolicy.FORBID_ALL);
        var scenarioJson = reportJson.requireObjectList("scenarios").getFirst();
        assertThat(scenarioJson.requireLong("commandsExecuted")).isEqualTo(12_345L);
        assertThat(scenarioJson.requireInt("stepsExecuted")).isEqualTo(12_345);
        assertThat(scenarioJson.requireInt("checkpointsVerified")).isEqualTo(3);

        assertThat(report.toMarkdownSummary()).contains("| 12345 | 3 |");

        var failureJson = StrictJson.parseObject(
                Files.readString(diagnosticsDir.resolve("failure-failed-with-counters.json")),
                JsonBudget.COMMAND_RESPONSE,
                NullPolicy.FORBID_ALL);
        assertThat(failureJson.requireLong("commandsExecuted")).isEqualTo(12_345L);
        assertThat(failureJson.requireInt("stepsExecuted")).isEqualTo(12_345);
        assertThat(failureJson.requireInt("checkpointsVerified")).isEqualTo(3);
    }

    @Test
    @DisplayName(
            "Bounded PolicyRunHook retains only the last 64 commands in FIFO order while counting exact total commands and notifying observer")
    void boundedHookRetainsTrailingRingBufferAndCountsExactTotal() {
        var observedCount = new AtomicInteger();
        var observedSpatialRetries = new AtomicInteger();
        var hook = PolicyRunHook.bounded(PolicyRunHook.DEFAULT_TRAILING_CAPACITY, (_, _, _, spatialRetry) -> {
            observedCount.incrementAndGet();
            if (spatialRetry) {
                observedSpatialRetries.incrementAndGet();
            }
        });

        SessionProjection dummy = activeProjection(
                NavigationScreen.COMMAND_ROOM,
                10,
                2,
                50_000L,
                new TerminalOutcome.None(),
                true,
                true,
                100,
                List.of(),
                List.of());
        long start = hook.commandsExecuted();
        for (int i = 1; i <= 250; i++) {
            var cmd = new GameCommand.StepSpaceCombat(i);
            var outcome = new CommandOutcome(
                    CommandStatus.APPLIED,
                    RejectionReason.NONE,
                    "ok",
                    dummy.sessionId(),
                    i,
                    List.of(),
                    dummy,
                    LocalisedText.NONE);
            hook.record(cmd, dummy, outcome, i % 50 == 0);
        }

        RunResult result = hook.finish(true, start, "done", dummy);
        assertThat(hook.commandsExecuted()).isEqualTo(250L);
        assertThat(result.commandsExecuted()).isEqualTo(250L);
        assertThat(result.steps()).isEqualTo(250);
        assertThat(result.commands()).hasSize(64);
        assertThat(result.commands().getFirst()).isEqualTo(new GameCommand.StepSpaceCombat(187));
        assertThat(result.commands().getLast()).isEqualTo(new GameCommand.StepSpaceCombat(250));
        assertThat(observedCount.get()).isEqualTo(250);
        assertThat(observedSpatialRetries.get()).isEqualTo(5);
    }

    @Test
    @DisplayName("Unbounded PolicyRunHook preserves complete command history and rejects non-positive capacities")
    void unboundedHookPreservesFullHistoryAndValidatesCapacity() {
        var hook = PolicyRunHook.unbounded();
        SessionProjection dummy = activeProjection(
                NavigationScreen.COMMAND_ROOM,
                1,
                1,
                120_000L,
                new TerminalOutcome.None(),
                false,
                false,
                0,
                List.of(),
                List.of());
        long start = hook.commandsExecuted();
        var expected = new ArrayList<GameCommand>();
        for (int i = 1; i <= 80; i++) {
            var cmd = new GameCommand.StepSpaceCombat(i);
            expected.add(cmd);
            hook.record(
                    cmd,
                    dummy,
                    new CommandOutcome(
                            CommandStatus.APPLIED,
                            RejectionReason.NONE,
                            "ok",
                            dummy.sessionId(),
                            i,
                            List.of(),
                            dummy,
                            LocalisedText.NONE),
                    false);
        }

        RunResult result = hook.finish(true, start, "ok", dummy);
        assertThat(result.commandsExecuted()).isEqualTo(80L);
        assertThat(result.commands()).containsExactlyElementsOf(expected);
        assertThatThrownBy(() -> PolicyRunHook.bounded(0, (_, _, _, _) -> {}))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PolicyRunHook.bounded(8, null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName(
            "CampaignDiagnosticCollector preserves pre-defeat ores, facilities, fleets, weapons, and battle counts even after DEFEAT_ENDING wipes Home")
    void diagnosticCollectorRetainsPreDefeatSnapshotAcrossHomeWipe() {
        var collector = new CampaignDiagnosticCollector();
        var hook = PolicyRunHook.bounded(collector);

        var vanguard = PlayerFleetView.builder(
                        "fleet-1",
                        "Vanguard",
                        FleetKind.ARMY,
                        FleetStatus.ORBITING,
                        new CampaignResources(0, 0, 0, 0, 0, 0, 0, 0))
                .targetBodyId("amnesty.p5")
                .slots(List.of(new FleetSlotRowView(0, 0, 12, List.of(24, 12, 0, 0))))
                .build();
        var homeForce = new LocalForceView(
                "local-1",
                "amnesty.p5",
                "Home",
                10,
                UnmodifiableEnumMap.<UnitClass, Integer>builder(UnitClass.class)
                        .put(UnitClass.TROOPER, 5)
                        .put(UnitClass.BATTLE_TANK, 3)
                        .build(),
                UnmodifiableEnumMap.empty(UnitClass.class),
                LocalForceView.ZERO_ITEMS);

        SessionProjection preBattle = activeProjection(
                NavigationScreen.STAR_MAP,
                4200,
                2,
                47_500L,
                new TerminalOutcome.None(),
                true,
                false,
                500,
                List.of(vanguard),
                List.of(homeForce));
        SessionProjection inSpaceBattle = activeProjectionWithSpaceBattle(preBattle, 1L, "morgrul", 9);
        SessionProjection wipedDefeat = activeProjection(
                NavigationScreen.DEFEAT_ENDING,
                4201,
                2,
                47_500L,
                new TerminalOutcome.Defeat("HOME_COLONY_LOST_GROUND"),
                false,
                false,
                0,
                List.of(),
                List.of());

        var enterBattleOutcome = new CommandOutcome(
                CommandStatus.APPLIED,
                RejectionReason.NONE,
                "battle",
                preBattle.sessionId(),
                1,
                List.of(),
                inSpaceBattle,
                LocalisedText.NONE);
        hook.record(new GameCommand.AdvanceOpportunity(Phase.WAITING), preBattle, enterBattleOutcome, false);

        SessionProjection groundResult = activeProjectionWithGroundResult(inSpaceBattle, 1L, 1L, false);
        // Rejected EndGroundBattle must NOT increment ground battle loss counters.
        var rejectedEndGround = new CommandOutcome(
                CommandStatus.REJECTED,
                RejectionReason.WRONG_PHASE,
                "stale",
                groundResult.sessionId(),
                2,
                List.of(),
                groundResult,
                LocalisedText.NONE);
        hook.record(new GameCommand.EndGroundBattle(1L, 1L), groundResult, rejectedEndGround, false);

        var defeatOutcome = new CommandOutcome(
                CommandStatus.APPLIED,
                RejectionReason.NONE,
                "defeat",
                groundResult.sessionId(),
                3,
                List.of(),
                wipedDefeat,
                LocalisedText.NONE);
        hook.record(new GameCommand.EndGroundBattle(1L, 1L), groundResult, defeatOutcome, false);

        var rejectedOutcome = new CommandOutcome(
                CommandStatus.REJECTED,
                RejectionReason.WRONG_PHASE,
                "rejected",
                wipedDefeat.sessionId(),
                4,
                List.of(),
                wipedDefeat,
                LocalisedText.NONE);
        hook.record(new GameCommand.RequestSave(1, "bad"), wipedDefeat, rejectedOutcome, false);

        CampaignDiagnosticCollector.DiagnosticSnapshot snapshot = collector.bestFailureSnapshot();
        assertThat(snapshot).isNotNull();
        assertThat(snapshot.credits()).isEqualTo(47_500L);
        assertThat(snapshot.elapsedHours()).isEqualTo(4200);
        assertThat(snapshot.storyGrade()).isEqualTo(2);
        assertThat(snapshot.homeOres().raenium()).isEqualTo(500L);
        assertThat(snapshot.apolloOres().raenium()).isEqualTo(1200L);
        assertThat(snapshot.observatory().present()).isTrue();
        assertThat(snapshot.observatory().finished()).isTrue();
        assertThat(snapshot.observatory().powered()).isTrue();
        assertThat(snapshot.university().present()).isFalse();
        assertThat(snapshot.homeGroundUnits())
                .containsEntry(UnitClass.TROOPER, 5)
                .containsEntry(UnitClass.BATTLE_TANK, 3);
        assertThat(snapshot.vanguardShips()).isNotEmpty();
        assertThat(snapshot.vanguardShips().getFirst().count()).isEqualTo(12);
        assertThat(snapshot.vanguardShips().getFirst().attachments()).containsExactly(24, 12, 0, 0);
        assertThat(snapshot.mergedFromPriorBattle()).isFalse();
        assertThat(collector.spaceBattlesEntered()).isEqualTo(1);
        assertThat(collector.groundBattlesLost()).isEqualTo(1);
        assertThat(collector.unexpectedRejections()).hasSize(2);
    }

    @Test
    @DisplayName(
            "Real Wave 1 defeat seed retains exact commandsExecuted, bounded <= 64 trailing commands, and populated pre-defeat diagnostics without pause blackout")
    void realWave1DefeatRetainsFullDiagnosticsAndBoundedCommands() {
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var seed = NewGameSeedLoader.loadStandard(catalogue);
        PlaySession session = PlaySession.forSyntheticTesting(
                catalogue, seed, ImprovementSelections.allOff(), WAVE_1_DEFEAT_SEED, SaveStorage.unavailable());

        var collector = new CampaignDiagnosticCollector();
        var hook = PolicyRunHook.bounded(collector);
        var policy = new LiberationPolicy(LiberationPolicyConfig.classic(HeroId.HERO_ONE));

        RunResult result = policy.advanceUntil(session, LiberationLandmark.VICTORY_ENDING, _ -> false, 600_000, hook);
        assertThat(result.stopped()).isFalse();
        assertThat(result.projection().activeScreen()).isEqualTo(NavigationScreen.DEFEAT_ENDING);
        assertThat(result.commandsExecuted()).isGreaterThan(1_000L);
        assertThat(result.commands().size()).isLessThanOrEqualTo(PolicyRunHook.DEFAULT_TRAILING_CAPACITY);
        assertThat(hook.commandsExecuted()).isEqualTo(result.commandsExecuted());

        CampaignDiagnosticCollector.DiagnosticSnapshot snapshot = collector.bestFailureSnapshot();
        assertThat(snapshot).isNotNull();
        assertThat(snapshot.elapsedHours()).isGreaterThan(1_000);
        assertThat(snapshot.credits()).isGreaterThanOrEqualTo(0L);
        assertThat(snapshot.homeOres()).isNotNull();
        assertThat(snapshot.apolloOres()).isNotNull();
        assertThat(collector.spaceBattlesEntered()).isGreaterThanOrEqualTo(1);
        assertThat(snapshot.vanguardShips()).isNotEmpty();
        assertThat(snapshot.observatory()).isNotNull();
        assertThat(snapshot.university()).isNotNull();
    }

    private static SessionProjection activeProjection(
            NavigationScreen screen,
            int elapsedHours,
            int storyGrade,
            long credits,
            TerminalOutcome terminalOutcome,
            boolean hasObservatory,
            boolean hasUniversity,
            long homeRaenium,
            List<PlayerFleetView> fleets,
            List<LocalForceView> localForces) {
        var homeOres = new CampaignResources(0, 100, 200, 300, 400, homeRaenium, 50, 0);
        var apolloOres = new CampaignResources(0, 10, 20, 30, 40, 1200, 5, 0);
        var homeBody = BodyEconomyView.builder("amnesty.p5", homeOres)
                .ownedByPlayer(true)
                .founded(homeRaenium > 0)
                .population(homeRaenium > 0 ? 30_000 : 0)
                .morale(homeRaenium > 0 ? 50.0 : 0.0)
                .satellite(SatelliteState.NONE)
                .hazard(ColonyHazardState.NONE)
                .storageFullOres(UnmodifiableEnumSet.of(OreKind.class.getEnumConstants()[0]))
                .build();
        var apolloBody = BodyEconomyView.builder("amnesty.p5.m1", apolloOres)
                .ownedByPlayer(false)
                .founded(false)
                .satellite(SatelliteState.REGULAR)
                .hazard(ColonyHazardState.NONE)
                .build();
        var facilities = new ArrayList<FacilityView>();
        if (hasObservatory) {
            facilities.add(new FacilityView("fac#1", "observatory", "amnesty.p5", 10, 10, 0, 100, true, 50, 750, 100));
        }
        if (hasUniversity) {
            facilities.add(new FacilityView("fac#2", "university", "amnesty.p5", 15, 10, 0, 100, true, 72, 234, 100));
        }
        var economy = ColonyEconomyView.builder()
                .selectedBodyId("amnesty.p5")
                .terminalHomeLoss(terminalOutcome instanceof TerminalOutcome.Defeat)
                .terminalOutcome(terminalOutcome)
                .bodies(List.of(homeBody, apolloBody))
                .facilities(facilities)
                .fleets(new FleetRosterView(
                        true,
                        List.of(true, true, true, true),
                        org.openreunion.model.FleetListMode.MOBILE,
                        "",
                        "",
                        fleets,
                        new FleetRosterView.NewFleetEditorView.None(),
                        new FleetRosterView.DestinationPickerView.None(),
                        false))
                .build();
        var active = new CampaignView.Active(
                "camp-1",
                HeroId.HERO_ONE,
                new GameDate(2928, 1, 1, 12),
                0,
                new CampaignResources(credits, 100, 200, 300, 400, homeRaenium, 50, 10),
                facilities.size(),
                storyGrade,
                elapsedHours,
                0,
                false,
                List.of(),
                localForces,
                new PendingNoticeView.None(),
                economy);
        return new SessionProjection(
                SessionId.generate(),
                1L,
                SessionHealth.HEALTHY,
                screen,
                true,
                new MediaStateProjection.Admitted("synthetic", 1, "synthetic", Map.of(), 1, true),
                ImprovementSelections.allOff(),
                active,
                new SaveRequestStatus.None(),
                List.of());
    }

    private static SessionProjection activeProjectionWithSpaceBattle(
            SessionProjection base, long battleId, String attacker, int hostileShips) {
        CampaignView.Active active = (CampaignView.Active) base.campaign();
        var pending = new PendingSpaceEncounterView(
                true,
                battleId,
                0,
                "amnesty.p5",
                "amnesty.p5",
                attacker,
                LocalisedText.NONE,
                1,
                false,
                false,
                1,
                hostileShips,
                12,
                hostileShips,
                12,
                List.of(),
                List.of());
        var economy = active.economy().toBuilder()
                .spaceCombat(new SpaceCombatView(pending, SpaceCombatView.SpaceCombatResultView.inactive()))
                .build();
        var nextActive = new CampaignView.Active(
                active.campaignId(),
                active.hero(),
                active.date(),
                active.opportunityCounter(),
                active.resources(),
                active.facilityCount(),
                active.storyGrade(),
                active.elapsedHours(),
                active.lastCommandElapsedHours(),
                active.owedHourPending(),
                active.knownBodies(),
                active.localForces(),
                active.pendingNotice(),
                economy);
        return new SessionProjection(
                base.sessionId(),
                base.revision() + 1,
                base.health(),
                NavigationScreen.SPACE_COMBAT,
                base.campaignCreated(),
                base.mediaState(),
                base.improvementSelections(),
                nextActive,
                base.saveRequestStatus(),
                base.legalNextCommands());
    }

    private static SessionProjection activeProjectionWithGroundResult(
            SessionProjection base, long battleId, long resultId, boolean playerWon) {
        CampaignView.Active active = (CampaignView.Active) base.campaign();
        var result = new GroundCombatResultView(
                true,
                battleId,
                resultId,
                false,
                playerWon,
                false,
                "amnesty.p5",
                "amnesty.p5",
                "morgrul",
                List.of(0, 0, 0, 0),
                List.of(0, 0, 0, 0));
        var economy = active.economy().toBuilder()
                .groundCombat(new GroundCombatView(
                        GroundCombatView.PendingGroundAssignmentView.inactive(),
                        GroundCombatView.PendingGroundEncounterView.inactive(),
                        result))
                .build();
        var nextActive = new CampaignView.Active(
                active.campaignId(),
                active.hero(),
                active.date(),
                active.opportunityCounter(),
                active.resources(),
                active.facilityCount(),
                active.storyGrade(),
                active.elapsedHours(),
                active.lastCommandElapsedHours(),
                active.owedHourPending(),
                active.knownBodies(),
                active.localForces(),
                active.pendingNotice(),
                economy);
        return new SessionProjection(
                base.sessionId(),
                base.revision() + 1,
                base.health(),
                NavigationScreen.GROUND_COMBAT_RESULT,
                base.campaignCreated(),
                base.mediaState(),
                base.improvementSelections(),
                nextActive,
                base.saveRequestStatus(),
                base.legalNextCommands());
    }
}
