package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.forces.Forces;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.headless.MorgrulDefenceLandmark;
import org.openreunion.headless.MorgrulDefencePolicy;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.NoticePolicy.Decision;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.SaveCheckpoint;
import org.openreunion.headless.playthrough.PlaythroughScenarioContext.MediaBinding;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.HeroId;
import org.openreunion.model.LocalActor;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.ContinuationKind;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.persistence.StoryClockState;
import org.openreunion.persistence.StrategicState;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.SessionHealth;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignDiagnostics;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.MessageLogEntryView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.session.projection.SpaceCombatView.PendingSpaceEncounterView;
import org.openreunion.session.projection.SpaceCombatView.SpaceCombatResultView;
import org.openreunion.testing.bundled.InMemorySaveStorage;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

/**
 * Tier 0 headless playthroughs extending the funded Hero One campaign spine through Morgrul defence Waves 1-3, natural
 * Phoenix 1 discovery and Prisoner Talk 6 interrogation, Spy unlock, rolling Slot 0 re-encounter differential,
 * post-booking fault containment, conditional ground-handoff notice boundary, and policy observation isolation.
 */
class MorgrulDefencePlaythroughTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final String PHOENIX_1 = "phoenix.p1";
    private static final int BUDGET = 80_000;
    private static final long NATURAL_SEED = 808L;
    private static final long CONTROL_SEED = 971L;
    private static final long LOAD_ENTROPY = 404L;
    private static final MediaRecipe RECIPE = MediaManifestLoader.loadDefault();

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Continuing Hero One campaign defends Morgrul Waves 1-3 on funded forces, interrogates Phoenix Prisoner (Talk 6), unlocks Spy on line 19 ACK, and matches across Floppy, English CD, and synthetic control")
    void naturalFundedMorgrulDefenceThroughPrisonerTalkWave3SpyUnlockAndReload() {
        var report = PlaythroughSuiteRunner.run(
                List.of(
                        naturalScenario(PlaythroughMediaMode.SYNTHETIC),
                        naturalScenario(PlaythroughMediaMode.DUAL_EDITION)),
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                tempDir.resolve("morgrul-defence-natural"),
                MediaEditionSupport.mediaRoots());

        assertThat(report.allPassed()).as(report.toMarkdownSummary()).isTrue();
        long expectedPasses = MediaEditionSupport.isAvailable(PlaythroughMediaMode.DUAL_EDITION) ? 2 : 1;
        assertThat(report.passedCount()).isEqualTo(expectedPasses);
        assertThat(report.skippedCount()).isEqualTo(2 - expectedPasses);
    }

    @Test
    @DisplayName(
            "Bounded Morgrul defence controls verify Talk 6 Q1 vs Q2/Q5 branches, rolling Slot 0 re-encounter differential, fault containment, and conditional ground-handoff notice across Floppy, English CD, and synthetic control")
    void boundedTalk6BranchesRollingReEncounterFaultContainmentAndGroundBoundary() throws IOException {
        NewGameSeed baseSeed = NewGameSeedLoader.loadStandard(CATALOGUE);
        var report = PlaythroughSuiteRunner.run(
                List.of(
                        controlsScenario(PlaythroughMediaMode.SYNTHETIC),
                        controlsScenario(PlaythroughMediaMode.DUAL_EDITION)),
                CATALOGUE,
                baseSeed,
                tempDir.resolve("morgrul-defence-controls"),
                MediaEditionSupport.mediaRoots());

        assertThat(report.allPassed()).as(report.toMarkdownSummary()).isTrue();
        long expectedPasses = MediaEditionSupport.isAvailable(PlaythroughMediaMode.DUAL_EDITION) ? 2 : 1;
        assertThat(report.passedCount()).isEqualTo(expectedPasses);
        assertThat(report.skippedCount()).isEqualTo(2 - expectedPasses);
    }

    @Test
    @DisplayName(
            "MorgrulDefencePolicy emits identical commands across distinct privileged seeds for equal public projections and reports unmet landmark on step exhaustion")
    void morgrulDefencePolicyObservationIsolationAndBudgetReporting() {
        var seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        var first = PlaySession.forSyntheticTesting(
                CATALOGUE, seed, ImprovementSelections.allOff(), 211L, SaveStorage.unavailable());
        var second = PlaySession.forSyntheticTesting(
                CATALOGUE, seed, ImprovementSelections.allOff(), 733L, SaveStorage.unavailable());

        var policyA = new MorgrulDefencePolicy();
        var policyB = new MorgrulDefencePolicy();
        for (int step = 0; step < 9; step++) {
            assertThat(first.projection())
                    .usingRecursiveComparison()
                    .ignoringFields("sessionId", "campaign.campaignId")
                    .isEqualTo(second.projection());
            RunResult runA = policyA.advanceTo(first, MorgrulDefenceLandmark.WAVE_3_DEFENDED_SPY_UNLOCKED, 1);
            RunResult runB = policyB.advanceTo(second, MorgrulDefenceLandmark.WAVE_3_DEFENDED_SPY_UNLOCKED, 1);
            assertThat(runA.commands()).hasSize(1).containsExactlyElementsOf(runB.commands());
        }
        assertThat(first.campaignDiagnostics().orElseThrow().sampledDeadline())
                .isNotEqualTo(second.campaignDiagnostics().orElseThrow().sampledDeadline());

        var exhaustedSession = PlaySession.forSyntheticTesting(
                CATALOGUE, seed, ImprovementSelections.allOff(), NATURAL_SEED, SaveStorage.unavailable());
        var exhaustedPolicy = new MorgrulDefencePolicy();
        RunResult exhausted =
                exhaustedPolicy.advanceTo(exhaustedSession, MorgrulDefenceLandmark.WAVE_3_DEFENDED_SPY_UNLOCKED, 2);
        assertThat(exhausted.stopped()).isFalse();
        assertThat(exhausted.steps()).isEqualTo(2);
        assertThat(exhausted.detail()).contains("Step budget exhausted");
    }

    private static PlaythroughScenario naturalScenario(PlaythroughMediaMode mode) {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "morgrul-defence-natural-" + mode.name().toLowerCase(Locale.ROOT);
            }

            @Override
            public String description() {
                return "continuing Hero One from War Prep through Wave 2, Phoenix 1 Talk 6, Wave 3 Spy unlock, and matched reload ("
                        + MorgrulDefencePolicy.POLICY_ID
                        + ")";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return mode;
            }

            @Override
            public long seed() {
                return NATURAL_SEED;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws IOException {
                if (context.mediaBinding() instanceof MediaBinding.DualDirectories dual) {
                    var floppy = new NaturalJourney(edition(context, dual.floppyRoot(), PlaythroughMediaMode.FLOPPY));
                    var cd =
                            new NaturalJourney(edition(context, dual.englishCdRoot(), PlaythroughMediaMode.ENGLISH_CD));
                    floppy.run();
                    cd.run();
                    assertThat(cd.observations)
                            .usingRecursiveComparison()
                            .ignoringFieldsMatchingRegexes(
                                    ".*(sessionId|mediaState|campaignId|lastCommandElapsedHours|saveRequestStatus|commandRoomHologramCue|commandRoomHologramVecOrdinal)")
                            .isEqualTo(floppy.observations);
                    return PlaythroughScenarioResult.verifiedVictory(
                            this,
                            floppy.steps + cd.steps,
                            floppy.observations.size() + cd.observations.size(),
                            "Natural Morgrul defence spine matched public observations across Floppy and Official English CD");
                }
                var single = new NaturalJourney(context);
                single.run();
                return PlaythroughScenarioResult.verifiedVictory(
                        this,
                        single.steps,
                        single.observations.size(),
                        "Natural Morgrul defence spine reached Spy unlock and clean exit");
            }
        };
    }

    private static PlaythroughScenario controlsScenario(PlaythroughMediaMode mode) {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "morgrul-defence-controls-" + mode.name().toLowerCase(Locale.ROOT);
            }

            @Override
            public String description() {
                return "Talk 6 Q1 vs Q2/Q5 branch differential, rolling Slot 0 re-encounter differential, post-booking fault containment, and conditional ground handoff";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return mode;
            }

            @Override
            public long seed() {
                return CONTROL_SEED;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws IOException {
                if (context.mediaBinding() instanceof MediaBinding.DualDirectories dual) {
                    var floppy = new ControlsJourney(edition(context, dual.floppyRoot(), PlaythroughMediaMode.FLOPPY));
                    var cd = new ControlsJourney(
                            edition(context, dual.englishCdRoot(), PlaythroughMediaMode.ENGLISH_CD));
                    floppy.run();
                    cd.run();
                    assertThat(cd.observations)
                            .usingRecursiveComparison()
                            .ignoringFieldsMatchingRegexes(
                                    ".*(sessionId|mediaState|campaignId|lastCommandElapsedHours|saveRequestStatus|commandRoomHologramCue|commandRoomHologramVecOrdinal)")
                            .isEqualTo(floppy.observations);
                    return PlaythroughScenarioResult.verifiedVictory(
                            this,
                            floppy.steps + cd.steps,
                            floppy.observations.size() + cd.observations.size(),
                            "Bounded Morgrul defence controls matched across Floppy and Official English CD");
                }
                var single = new ControlsJourney(context);
                single.run();
                return PlaythroughScenarioResult.verifiedVictory(
                        this,
                        single.steps,
                        single.observations.size(),
                        "Bounded Morgrul defence controls passed cleanly");
            }
        };
    }

    private static PlaythroughScenarioContext edition(
            PlaythroughScenarioContext context, Path root, PlaythroughMediaMode mode) {
        Path work = context.createIsolatedDir(mode.name());
        return new PlaythroughScenarioContext(
                context.catalogue(),
                context.seed(),
                work,
                work.resolve("saves"),
                new MediaBinding.AdmittedDirectory(root, mode));
    }

    private static final class NaturalJourney {
        private final PlaythroughScenarioContext context;
        private final InMemorySaveStorage storage;
        private final ImprovementSelections improvements;
        private final PlaySession session;
        private final MorgrulDefencePolicy policy = new MorgrulDefencePolicy();
        private final List<SessionProjection> observations = new ArrayList<>();
        private int steps;

        NaturalJourney(PlaythroughScenarioContext context) {
            this.context = context;
            this.storage = new InMemorySaveStorage();
            this.improvements = ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true);
            this.session = createSession(context, improvements, NATURAL_SEED, storage);
        }

        void run() {
            // 1. Continue cleanly past WarPrep (Phoenix exploration + Wave 1 funded combat), recording early Wave 2
            // notice/scene if Wave 2 arrives before landmark handoff.
            boolean[] observedWave2 = new boolean[2]; // [0]=line16, [1]=scene3
            pauseAtRecordingWave2(MorgrulDefenceLandmark.WAR_PREP_COMPLETE, observedWave2);
            assertThat(active().economy().starMap().systemKnowledge().getOrDefault("phoenix", SystemKnowledge.HIDDEN))
                    .isEqualTo(SystemKnowledge.EXPLORED);
            assertThat(active().economy().spaceLocal().availability().getOrDefault(LocalActor.SPY, -1))
                    .isEqualTo(1);
            observations.add(projection());

            // 2. Complete Radio + Twin Laser Gun + Starfighter/Hunter defence readiness.
            pauseAtRecordingWave2(MorgrulDefenceLandmark.RADIO_AND_DEFENCE_FLEET_READY, observedWave2);
            assertThat(knowledge(active(), "radio")).isEqualTo(ResearchKnowledge.DONE);
            assertThat(knowledge(active(), "twin-laser-gun")).isEqualTo(ResearchKnowledge.DONE);
            observations.add(projection());

            // 3. Wave 2 victory: verify line 16 -> Scene 3 -> tractor-beam unlock -> firstBattleWon.
            pauseAtRecordingWave2(MorgrulDefenceLandmark.WAVE_2_DEFENDED, observedWave2);
            assertThat(observedWave2[0])
                    .as("Expected Story Message line 16 notice")
                    .isTrue();
            assertThat(observedWave2[1])
                    .as("Expected Alien Scene 3 after Wave 2 victory")
                    .isTrue();
            assertThat(active().storyGrade()).isGreaterThanOrEqualTo(3);
            assertThat(knowledge(active(), "tractor-beam")).isNotEqualTo(ResearchKnowledge.UNKNOWN);
            assertThat(active().economy().messages()).anyMatch(m -> line(m, 16));
            observations.add(projection());

            // 4. Natural Phoenix 1 discovery -> line 17 -> line 18 ACK -> Talk 6 (Q2->Q4->Q5) -> line 48 ACK.
            pauseAt(MorgrulDefenceLandmark.PHOENIX_PRISONER_INTERROGATED, a -> isLine(a, 18));
            assertThat(active().knownBodies()).anyMatch(b -> PHOENIX_1.equals(b.bodyId()));
            pauseAt(MorgrulDefenceLandmark.PHOENIX_PRISONER_INTERROGATED, a -> isTalk(a, 6));
            var talk6 = (ActiveInteractionView.AlienTalk)
                    active().economy().diplomacy().interaction();
            assertThat(talk6.talkId()).isEqualTo(6);
            assertThat(talk6.menuNumber()).isEqualTo(1);
            pauseAt(MorgrulDefenceLandmark.PHOENIX_PRISONER_INTERROGATED, a -> isLine(a, 48));
            runLandmark(MorgrulDefenceLandmark.PHOENIX_PRISONER_INTERROGATED);
            assertThat(active().economy().messages()).anyMatch(m -> line(m, 18));
            assertThat(active().economy().messages()).anyMatch(m -> line(m, 48));
            assertThat(knowledge(active(), "pirate-ship")).isEqualTo(ResearchKnowledge.FOR_ANALYSIS);
            observations.add(projection());

            // 5. Save/reload checkpoint at post-prisoner boundary -> verify Wave 3 Spy unlock matches across reload!
            pauseAt(MorgrulDefenceLandmark.WAVE_3_DEFENDED_SPY_UNLOCKED, a -> isLine(a, 19));
            // Pre-ACK guard: morgrulAttack3Open already cleared, while Spy availability stays 1 until line 19 ACK!
            assertThat(active().economy().spaceLocal().availability().getOrDefault(LocalActor.SPY, -1))
                    .isEqualTo(1);
            CampaignDiagnostics preWave3Ack = session.campaignDiagnostics().orElseThrow();
            assertThat(preWave3Ack.strategic().economy().storyClocks().morgrulAttack3Open())
                    .isFalse();
            assertThat(preWave3Ack.strategic().economy().storyClocks().morgrulAttack3Won())
                    .isFalse();

            // Verify post-line-19 ACK unlocks Spy, commits morgrulAttack3Won, and matches across native SaveCheckpoint
            // before CLEAN_EXIT!
            runLandmark(MorgrulDefenceLandmark.WAVE_3_DEFENDED_SPY_UNLOCKED);
            assertThat(active().storyGrade()).isEqualTo(4);
            assertThat(active().economy().spaceLocal().availability().get(LocalActor.SPY))
                    .isEqualTo(2);
            assertThat(active().economy().messages()).anyMatch(m -> line(m, 19));
            CampaignDiagnostics postWave3Ack = session.campaignDiagnostics().orElseThrow();
            assertThat(postWave3Ack.strategic().economy().storyClocks().morgrulAttack3Won())
                    .isTrue();
            observations.add(projection());

            var checkpointPolicy = policy.copy();
            SaveCheckpoint.on(session, storage, context, "post-wave3-spy-unlocked")
                    .slot(1)
                    .improvements(improvements)
                    .mediaRecipe(RECIPE)
                    .boundary(a -> {
                        assertThat(a.storyGrade()).isEqualTo(4);
                        assertThat(a.economy().spaceLocal().availability().get(LocalActor.SPY))
                                .isEqualTo(2);
                    })
                    .matchedContinuation((reference, restored) -> {
                        RunResult refExit = policy.advanceTo(reference, MorgrulDefenceLandmark.CLEAN_EXIT, BUDGET);
                        RunResult resExit =
                                checkpointPolicy.advanceTo(restored, MorgrulDefenceLandmark.CLEAN_EXIT, BUDGET);
                        assertThat(refExit.stopped()).as(refExit.detail()).isTrue();
                        assertThat(resExit.stopped()).as(resExit.detail()).isTrue();
                        assertThat(restored.gateway().readProjection())
                                .usingRecursiveComparison()
                                .ignoringFields(
                                        "sessionId",
                                        "revision",
                                        "saveRequestStatus",
                                        "campaign.lastCommandElapsedHours",
                                        "campaign.economy.research.commandRoomHologramCue",
                                        "campaign.economy.research.commandRoomHologramVecOrdinal")
                                .isEqualTo(reference.gateway().readProjection());
                    })
                    .verify();
            assertThat(projection().activeScreen()).isEqualTo(NavigationScreen.EXITED);
            observations.add(projection());
        }

        private void pauseAtRecordingWave2(MorgrulDefenceLandmark target, boolean[] observedWave2) {
            while (true) {
                RunResult run = policy.advanceUntil(
                        session,
                        target,
                        p -> (!observedWave2[0] && isLine(p, 16))
                                || (!observedWave2[1]
                                        && p.activeScreen() == NavigationScreen.ALIEN_SCENE
                                        && active().economy().diplomacy().activeAlienScene() == 3),
                        BUDGET);
                steps += run.steps();
                assertThat(run.stopped()).as(run.detail()).isTrue();
                assertThat(run.projection().health()).isEqualTo(SessionHealth.HEALTHY);
                if (isLine(run.projection(), 16) && !observedWave2[0]) {
                    observedWave2[0] = true;
                    CampaignPlaythroughStages.apply(
                            session, new GameCommand.AcknowledgeNotice(noticeIdOf(active().pendingNotice())));
                    steps++;
                    continue;
                }
                if (run.projection().activeScreen() == NavigationScreen.ALIEN_SCENE
                        && active().economy().diplomacy().activeAlienScene() == 3
                        && !observedWave2[1]) {
                    observedWave2[1] = true;
                    CampaignPlaythroughStages.apply(session, new GameCommand.DismissAlienScene());
                    steps++;
                    continue;
                }
                if (isLine(run.projection(), 16)) {
                    observedWave2[0] = true;
                }
                if (run.projection().activeScreen() == NavigationScreen.ALIEN_SCENE
                        && active().economy().diplomacy().activeAlienScene() == 3) {
                    observedWave2[1] = true;
                }
                return;
            }
        }

        private void runLandmark(MorgrulDefenceLandmark target) {
            pauseAt(target, _ -> false);
        }

        private void pauseAt(MorgrulDefenceLandmark target, java.util.function.Predicate<SessionProjection> pause) {
            RunResult run = policy.advanceUntil(session, target, pause, BUDGET);
            steps += run.steps();
            assertThat(run.stopped()).as(run.detail()).isTrue();
            assertThat(run.projection().health()).isEqualTo(SessionHealth.HEALTHY);
        }

        private CampaignView.Active active() {
            return CampaignPlaythroughStages.activeCampaign(session);
        }

        private SessionProjection projection() {
            return session.gateway().readProjection();
        }
    }

    private static final class ControlsJourney {
        private final PlaythroughScenarioContext context;
        private final InMemorySaveStorage storage;
        private final ImprovementSelections improvements;
        private final List<SessionProjection> observations = new ArrayList<>();
        private int steps;

        ControlsJourney(PlaythroughScenarioContext context) {
            this.context = context;
            this.storage = new InMemorySaveStorage();
            this.improvements = ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true);
        }

        void run() throws IOException {
            verifyRollingReEncounterDifferentialAndFaultContainment();
            verifyTalk6Q1VsQ2Q5Branches();
        }

        private void verifyRollingReEncounterDifferentialAndFaultContainment() throws IOException {
            NewGameSeed attackSeed = seedMorgrulAttackControl();
            PlaySession combatSession = createSessionWithSeed(context, attackSeed, improvements, CONTROL_SEED, storage);
            CampaignPlaythroughStages.startNewCampaign(combatSession, HeroId.HERO_ONE);
            steps += 3;

            steps += CampaignPlaythroughStages.advanceHoursUntil(
                    combatSession,
                    6,
                    a -> isForeignAttackAlert(a.pendingNotice()),
                    (n, _) -> isForeignAttackAlert(n) ? Decision.STOP_AT_NOTICE : Decision.ACKNOWLEDGE,
                    new ArrayList<>());
            PendingNoticeView attackNotice =
                    CampaignPlaythroughStages.activeCampaign(combatSession).pendingNotice();
            assertThat(isForeignAttackAlert(attackNotice)).isTrue();
            CampaignPlaythroughStages.apply(combatSession, new GameCommand.AcknowledgeNotice(noticeIdOf(attackNotice)));
            steps++;
            assertThat(combatSession.gateway().readProjection().activeScreen())
                    .isEqualTo(NavigationScreen.SPACE_COMBAT);

            // Capture rolling Slot 0 written on battle entry.
            SaveStorage.LoadResult rollingCheck = storage.read(new SaveSlot.RollingSlot(), context.catalogue());
            assertThat(rollingCheck).isInstanceOf(SaveStorage.LoadResult.Loaded.class);
            assertThat(((SaveStorage.LoadResult.Loaded) rollingCheck).snapshot().continuation())
                    .isEqualTo(ContinuationKind.HOUR_READY);

            // Session 1: defer manual Save Slot 2 across SPACE_COMBAT + SPACE_COMBAT_RESULT, step battle to victory!
            CampaignPlaythroughStages.apply(combatSession, new GameCommand.RequestSave(2, "defer-win"));
            steps++;
            assertThat(combatSession.gateway().readProjection().saveRequestStatus())
                    .isInstanceOf(SaveRequestStatus.Deferred.class);
            for (int t = 0;
                    t < 400 && combatSession.gateway().readProjection().activeScreen() == NavigationScreen.SPACE_COMBAT;
                    t++) {
                CampaignPlaythroughStages.apply(combatSession, new GameCommand.StepSpaceCombat(40));
                steps++;
            }
            assertThat(combatSession.gateway().readProjection().activeScreen())
                    .isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);
            SpaceCombatResultView winResult = CampaignPlaythroughStages.activeCampaign(combatSession)
                    .economy()
                    .spaceCombat()
                    .result();
            assertThat(winResult.active()).isTrue();
            assertThat(winResult.playerWon()).isTrue();
            assertThat(winResult.retreated()).isFalse();
            assertThat(storage.read(new SaveSlot.ManualSlot(2), context.catalogue()))
                    .isInstanceOf(SaveStorage.LoadResult.Failed.class);
            assertThat(CampaignPlaythroughStages.submitRaw(combatSession, new GameCommand.QuickSave())
                            .reason())
                    .isEqualTo(RejectionReason.WRONG_PHASE);

            // Mismatched EndSpaceBattle rejects without altering state; matching EndSpaceBattle flushes Slot 2.
            CommandOutcome badEnd = CampaignPlaythroughStages.submitRaw(
                    combatSession, new GameCommand.EndSpaceBattle(winResult.battleId(), winResult.resultId() + 17));
            assertThat(badEnd.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(badEnd.reason()).isEqualTo(RejectionReason.INVALID_TARGET);

            CommandOutcome goodEnd = CampaignPlaythroughStages.apply(
                    combatSession, new GameCommand.EndSpaceBattle(winResult.battleId(), winResult.resultId()));
            steps++;
            assertThat(goodEnd.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(goodEnd.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Written.class);
            observations.add(goodEnd.projection());

            // Session 2: reload Rolling Slot 0 on a fresh session -> re-enter same encounter -> RETREAT -> Ground
            // handoff!
            PlaySession retreatSession =
                    createSessionWithSeed(context, attackSeed, improvements, CONTROL_SEED + 1, storage);
            CampaignPlaythroughStages.apply(retreatSession, new GameCommand.OpenEntryDisk());
            CommandOutcome loadedRolling = CampaignPlaythroughStages.apply(
                    retreatSession, new GameCommand.LoadSave(new SaveSlot.RollingSlot()));
            steps += 2;
            assertThat(loadedRolling.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            if (CampaignPlaythroughStages.activeCampaign(retreatSession).owedHourPending()) {
                CampaignPlaythroughStages.apply(retreatSession, new GameCommand.AdvanceOpportunity(Phase.HELD));
                steps++;
            }
            // Complete the pending hour on the reloaded pre-combat HOUR_READY state to re-encounter Morgrul!
            steps += CampaignPlaythroughStages.advanceHoursUntil(
                    retreatSession,
                    4,
                    a -> isForeignAttackAlert(a.pendingNotice()),
                    (n, _) -> isForeignAttackAlert(n) ? Decision.STOP_AT_NOTICE : Decision.ACKNOWLEDGE,
                    new ArrayList<>());
            PendingNoticeView reNotice =
                    CampaignPlaythroughStages.activeCampaign(retreatSession).pendingNotice();
            assertThat(isForeignAttackAlert(reNotice)).isTrue();
            CampaignPlaythroughStages.apply(retreatSession, new GameCommand.AcknowledgeNotice(noticeIdOf(reNotice)));
            steps++;
            assertThat(retreatSession.gateway().readProjection().activeScreen())
                    .isEqualTo(NavigationScreen.SPACE_COMBAT);
            PendingSpaceEncounterView reEncounter = CampaignPlaythroughStages.activeCampaign(retreatSession)
                    .economy()
                    .spaceCombat()
                    .pendingEncounter();
            assertThat(reEncounter.attackerFactionId()).isEqualTo("morgrul");

            CampaignPlaythroughStages.apply(retreatSession, new GameCommand.RetreatFromSpaceCombat());
            steps++;
            SpaceCombatResultView retreatResult = CampaignPlaythroughStages.activeCampaign(retreatSession)
                    .economy()
                    .spaceCombat()
                    .result();
            assertThat(retreatResult.retreated()).isTrue();
            assertThat(retreatResult.playerWon()).isFalse();
            assertThat(retreatResult.groundHandoff()).isTrue();
            assertThat(retreatResult.hostileLosses()).isNotEqualTo(winResult.hostileLosses());

            CommandOutcome groundEnd = CampaignPlaythroughStages.apply(
                    retreatSession, new GameCommand.EndSpaceBattle(retreatResult.battleId(), retreatResult.resultId()));
            steps++;
            assertThat(groundEnd.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);
            assertThat(CampaignPlaythroughStages.activeCampaign(retreatSession)
                            .economy()
                            .groundCombat()
                            .pendingAssignment()
                            .active())
                    .isTrue();
            observations.add(groundEnd.projection());

            // Session 3 (synthetic test control): inject post-booking fault -> SESSION_FAULTED containment while
            // rolling Slot 0 stays reloadable!
            if (context.mediaBinding() instanceof MediaBinding.Synthetic) {
                PlaySession faultSession =
                        createSessionWithSeed(context, attackSeed, improvements, CONTROL_SEED + 2, storage);
                CampaignPlaythroughStages.apply(faultSession, new GameCommand.OpenEntryDisk());
                CampaignPlaythroughStages.apply(faultSession, new GameCommand.LoadSave(new SaveSlot.RollingSlot()));
                if (CampaignPlaythroughStages.activeCampaign(faultSession).owedHourPending()) {
                    CampaignPlaythroughStages.apply(faultSession, new GameCommand.AdvanceOpportunity(Phase.HELD));
                    steps++;
                }
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        faultSession,
                        4,
                        a -> isForeignAttackAlert(a.pendingNotice()),
                        (n, _) -> isForeignAttackAlert(n) ? Decision.STOP_AT_NOTICE : Decision.ACKNOWLEDGE,
                        new ArrayList<>());
                PendingNoticeView faultNotice =
                        CampaignPlaythroughStages.activeCampaign(faultSession).pendingNotice();
                assertThat(isForeignAttackAlert(faultNotice)).isTrue();
                CampaignPlaythroughStages.apply(
                        faultSession, new GameCommand.AcknowledgeNotice(noticeIdOf(faultNotice)));
                var slot2BeforeFault = ((SaveStorage.LoadResult.Loaded)
                                storage.read(new SaveSlot.ManualSlot(2), context.catalogue()))
                        .snapshot();
                CommandOutcome deferredSave = CampaignPlaythroughStages.submitRaw(
                        faultSession, new GameCommand.RequestSave(2, "deferred-over-slot2"));
                assertThat(deferredSave.status()).isEqualTo(CommandStatus.APPLIED);
                assertThat(deferredSave.projection().saveRequestStatus())
                        .isInstanceOf(SaveRequestStatus.Deferred.class);
                faultSession.injectFaultAfterSpaceCasualtyBookingForTesting();
                CommandOutcome faulted =
                        CampaignPlaythroughStages.submitRaw(faultSession, new GameCommand.RetreatFromSpaceCombat());
                assertThat(faulted.status()).isEqualTo(CommandStatus.SESSION_FAULTED);
                assertThat(faulted.reason()).isEqualTo(RejectionReason.SESSION_FAULTED);

                // Fresh sessions reload both rolling Slot 0 and prior manual Slot 2 cleanly despite Session 3 faulting!
                var slot2AfterFault = ((SaveStorage.LoadResult.Loaded)
                                storage.read(new SaveSlot.ManualSlot(2), context.catalogue()))
                        .snapshot();
                assertThat(slot2AfterFault).isEqualTo(slot2BeforeFault);
                PlaySession recoveredManual =
                        createSessionWithSeed(context, attackSeed, improvements, CONTROL_SEED + 4, storage);
                CampaignPlaythroughStages.apply(recoveredManual, new GameCommand.OpenEntryDisk());
                CommandOutcome manualLoad = CampaignPlaythroughStages.apply(
                        recoveredManual, new GameCommand.LoadSave(new SaveSlot.ManualSlot(2)));
                assertThat(manualLoad.status()).isEqualTo(CommandStatus.APPLIED);
                assertThat(manualLoad.projection().health()).isEqualTo(SessionHealth.HEALTHY);

                PlaySession recovered =
                        createSessionWithSeed(context, attackSeed, improvements, CONTROL_SEED + 3, storage);
                CampaignPlaythroughStages.apply(recovered, new GameCommand.OpenEntryDisk());
                CommandOutcome recLoad = CampaignPlaythroughStages.apply(
                        recovered, new GameCommand.LoadSave(new SaveSlot.RollingSlot()));
                assertThat(recLoad.status()).isEqualTo(CommandStatus.APPLIED);
                assertThat(recLoad.projection().health()).isEqualTo(SessionHealth.HEALTHY);
            }
        }

        private void verifyTalk6Q1VsQ2Q5Branches() throws IOException {
            NewGameSeed phoenixSeed = seedPhoenixApproachControl();
            PlaySession prepSession =
                    createSessionWithSeed(context, phoenixSeed, improvements, CONTROL_SEED + 10, storage);
            CampaignPlaythroughStages.startNewCampaign(prepSession, HeroId.HERO_ONE);
            steps += 3;

            // Unlock fleetAccess + army group creation cleanly via saved state reload (seed validates initial false).
            CampaignPlaythroughStages.apply(prepSession, new GameCommand.OpenCampaignDisk());
            CampaignPlaythroughStages.apply(prepSession, new GameCommand.RequestSave(4, "phoenix1-unlock"));
            steps += 2;
            CampaignSnapshot unlockedRaw =
                    ((SaveStorage.LoadResult.Loaded) storage.read(new SaveSlot.ManualSlot(4), CATALOGUE)).snapshot();
            Forces rawForces = unlockedRaw.strategic().forces();
            Forces unlockedForces = Forces.builder()
                    .localForces(rawForces.localForces())
                    .garrisons(rawForces.garrisons())
                    .foreignForces(rawForces.foreignForces())
                    .playerFleets(rawForces.playerFleets())
                    .localAllocator(rawForces.localAllocator())
                    .foreignAllocators(rawForces.foreignAllocators())
                    .playerFleetAllocator(rawForces.playerFleetAllocator())
                    .fleetAccess(true)
                    .groupKindPermissions(List.of(true, false, false, false))
                    .pendingLaunch(rawForces.pendingLaunch())
                    .build();
            CampaignSnapshot unlockedSnap = new CampaignSnapshot(
                    unlockedRaw.campaignId(),
                    unlockedRaw.capturedRevision(),
                    unlockedRaw.heroId(),
                    unlockedRaw.improvements(),
                    unlockedRaw.ruleSetId(),
                    unlockedRaw.ruleSetRevision(),
                    unlockedRaw.catalogueSetId(),
                    unlockedRaw.catalogueFingerprint(),
                    unlockedRaw.date(),
                    unlockedRaw.opportunityCounter(),
                    unlockedRaw.continuation(),
                    unlockedRaw.admittedPhase(),
                    unlockedRaw.admittedContext(),
                    unlockedRaw.activeScreen(),
                    unlockedRaw.credits(),
                    unlockedRaw.homeOres(),
                    unlockedRaw.productionRate(),
                    unlockedRaw.storyGrade(),
                    unlockedRaw.sampledDeadline(),
                    unlockedRaw.elapsedHours(),
                    unlockedRaw.universe(),
                    unlockedRaw.facilities(),
                    unlockedRaw.facilityAllocatorLastSequence(),
                    unlockedRaw.inventions(),
                    unlockedRaw.noticeAllocatorLastSequence(),
                    new StrategicState(
                            unlockedRaw.strategic().politics(),
                            unlockedForces,
                            unlockedRaw.strategic().records(),
                            unlockedRaw.strategic().economy()));
            storage.write(new SaveSlot.ManualSlot(4), SaveKind.MANUAL, unlockedSnap);
            CampaignPlaythroughStages.apply(prepSession, new GameCommand.OpenCampaignDisk());
            CampaignPlaythroughStages.apply(prepSession, new GameCommand.LoadSave(new SaveSlot.ManualSlot(4)));
            steps += 2;

            // Hire rank-2 Pilot, create and launch an Army fleet with Destroyer + Hunter to phoenix.p1, stopping 1
            // hour before arrival.
            CampaignPlaythroughStages.apply(prepSession, new GameCommand.OpenPersonnel());
            CampaignPlaythroughStages.apply(prepSession, new GameCommand.HireCandidate("jack-benson"));
            CampaignPlaythroughStages.apply(prepSession, new GameCommand.OpenShipInfo());
            CampaignPlaythroughStages.apply(prepSession, new GameCommand.OpenNewFleetEditor());
            CampaignPlaythroughStages.apply(prepSession, new GameCommand.SetNewFleetEditorName("Phoenix Scout"));
            CampaignPlaythroughStages.apply(prepSession, new GameCommand.CommitNewFleetGroup());
            String fleetId = CampaignPlaythroughStages.activeCampaign(prepSession)
                    .economy()
                    .fleets()
                    .selectedMobileFleetId();
            CampaignPlaythroughStages.apply(prepSession, new GameCommand.OpenFleetControl());
            CampaignPlaythroughStages.apply(prepSession, new GameCommand.SelectFleetListMode(FleetListMode.MOBILE));
            CampaignPlaythroughStages.apply(prepSession, new GameCommand.SelectFleetGroup(fleetId));
            CampaignPlaythroughStages.apply(prepSession, new GameCommand.OpenGroupComposition(false));
            CampaignPlaythroughStages.apply(
                    prepSession, new GameCommand.AdjustGroupUnit(fleetId, FleetEquipmentCategory.SPACE_SHIPS, 0, 1));
            CampaignPlaythroughStages.apply(
                    prepSession, new GameCommand.AdjustGroupUnit(fleetId, FleetEquipmentCategory.SPACE_SHIPS, 2, 1));
            CampaignPlaythroughStages.apply(prepSession, new GameCommand.OpenFleetControl());
            CampaignPlaythroughStages.apply(prepSession, new GameCommand.ToggleFleetLaunchOrDock(fleetId));
            CampaignPlaythroughStages.apply(prepSession, new GameCommand.OpenDestinationPicker());
            CampaignPlaythroughStages.apply(prepSession, new GameCommand.OrderFleetMove(fleetId, PHOENIX_1));
            CampaignPlaythroughStages.apply(prepSession, new GameCommand.ReturnToCommandRoom());
            steps += 17;

            steps += advanceHoursHandlingScenes(prepSession, 800, fleetId);
            CampaignPlaythroughStages.apply(prepSession, new GameCommand.OpenCampaignDisk());
            CampaignPlaythroughStages.apply(prepSession, new GameCommand.RequestSave(5, "phoenix1-branch-seed"));
            steps += 2;

            CampaignSnapshot rawSnap = ((SaveStorage.LoadResult.Loaded)
                            storage.read(new SaveSlot.ManualSlot(5), context.catalogue()))
                    .snapshot();
            StoryClockState armedClocks = rawSnap.strategic().economy().storyClocks().toBuilder()
                    .driftingShipDone(true)
                    .driftingShipArmed(true)
                    .kallFirstClockDone(true)
                    .kallTurnTimer(300)
                    .morgrulAttack3Timer(120)
                    .build();
            RetainedEconomyState baseEco = rawSnap.strategic().economy();
            RetainedEconomyState armedEco = baseEco.toBuilder()
                    .starterTasks(List.of())
                    .treasuryCarry(baseEco.treasuryCarry())
                    .remoteOres(baseEco.remoteOres())
                    .storageAlertState(baseEco.storageAlertState())
                    .colonyDetails(baseEco.colonyDetails())
                    .personnel(baseEco.personnel())
                    .spaceLocal(baseEco.spaceLocal())
                    .selectedBody(baseEco.selectedBody())
                    .activeResearchId(baseEco.activeResearchId())
                    .satelliteTheftDone(baseEco.satelliteTheftDone())
                    .satelliteTheftTimer(baseEco.satelliteTheftTimer())
                    .reconDetails(baseEco.reconDetails())
                    .messages(baseEco.messages())
                    .activeFleetListMode(baseEco.activeFleetListMode())
                    .selectedMobileFleetId(baseEco.selectedMobileFleetId())
                    .selectedPlanetForceId(baseEco.selectedPlanetForceId())
                    .storyClocks(armedClocks)
                    .interaction(baseEco.interaction())
                    .selectedStarMapSystemId(baseEco.selectedStarMapSystemId())
                    .build();
            CampaignSnapshot armedSnap = new CampaignSnapshot(
                    rawSnap.campaignId(),
                    rawSnap.capturedRevision(),
                    rawSnap.heroId(),
                    rawSnap.improvements(),
                    rawSnap.ruleSetId(),
                    rawSnap.ruleSetRevision(),
                    rawSnap.catalogueSetId(),
                    rawSnap.catalogueFingerprint(),
                    rawSnap.date(),
                    rawSnap.opportunityCounter(),
                    rawSnap.continuation(),
                    rawSnap.admittedPhase(),
                    rawSnap.admittedContext(),
                    rawSnap.activeScreen(),
                    rawSnap.credits(),
                    rawSnap.homeOres(),
                    rawSnap.productionRate(),
                    rawSnap.storyGrade(),
                    rawSnap.sampledDeadline(),
                    rawSnap.elapsedHours(),
                    rawSnap.universe(),
                    rawSnap.facilities(),
                    rawSnap.facilityAllocatorLastSequence(),
                    rawSnap.inventions(),
                    rawSnap.noticeAllocatorLastSequence(),
                    new StrategicState(
                            rawSnap.strategic().politics(),
                            rawSnap.strategic().forces(),
                            rawSnap.strategic().records(),
                            armedEco));
            storage.write(new SaveSlot.ManualSlot(5), SaveKind.MANUAL, armedSnap);

            // Branch A: Q1 immediate exit (still emits terminal exit line 48, but does NOT cancel Kall betrayal or
            // delay Attack 3).
            PlaySession branchA = createSessionWithSeed(context, phoenixSeed, improvements, CONTROL_SEED + 11, storage);
            CampaignPlaythroughStages.apply(branchA, new GameCommand.OpenEntryDisk());
            CampaignPlaythroughStages.apply(branchA, new GameCommand.LoadSave(new SaveSlot.ManualSlot(5)));
            steps += CampaignPlaythroughStages.advanceHoursUntil(
                    branchA,
                    4,
                    a -> isLine(a, 18),
                    (_, a) -> isLine(a, 18) ? Decision.STOP_AT_NOTICE : Decision.ACKNOWLEDGE,
                    new ArrayList<>());
            PendingNoticeView line18A =
                    CampaignPlaythroughStages.activeCampaign(branchA).pendingNotice();
            assertThat(line18A)
                    .isInstanceOfSatisfying(
                            PendingNoticeView.StoryMessageLine.class,
                            m -> assertThat(m.lineNumber()).isEqualTo(18));
            CampaignPlaythroughStages.apply(branchA, new GameCommand.AcknowledgeNotice(noticeIdOf(line18A)));
            CampaignPlaythroughStages.apply(branchA, new GameCommand.AnswerAlienTalk(1));
            CommandOutcome exitQ1 =
                    CampaignPlaythroughStages.apply(branchA, new GameCommand.AcknowledgeAlienTalkReply());
            assertThat(exitQ1.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            CampaignView.Active afterQ1 = CampaignPlaythroughStages.activeCampaign(branchA);
            assertThat(afterQ1.pendingNotice())
                    .isInstanceOfSatisfying(
                            PendingNoticeView.StoryMessageLine.class,
                            m -> assertThat(m.lineNumber()).isEqualTo(48));
            CampaignPlaythroughStages.apply(
                    branchA, new GameCommand.AcknowledgeNotice(noticeIdOf(afterQ1.pendingNotice())));
            StoryClockState clocksAfterQ1 = branchA.campaignDiagnostics()
                    .orElseThrow()
                    .strategic()
                    .economy()
                    .storyClocks();
            assertThat(clocksAfterQ1.kallTurnCancelled()).isFalse();
            assertThat(clocksAfterQ1.morgrulAttack3Timer()).isLessThan(150);
            observations.add(exitQ1.projection());

            // Branch B: Q2 -> Q4 -> Q5 cancels Kall betrayal, delays Attack 3 timer +250, and emits blocking line 48!
            PlaySession branchB = createSessionWithSeed(context, phoenixSeed, improvements, CONTROL_SEED + 12, storage);
            CampaignPlaythroughStages.apply(branchB, new GameCommand.OpenEntryDisk());
            CampaignPlaythroughStages.apply(branchB, new GameCommand.LoadSave(new SaveSlot.ManualSlot(5)));
            steps += CampaignPlaythroughStages.advanceHoursUntil(
                    branchB,
                    4,
                    a -> isLine(a, 18),
                    (_, a) -> isLine(a, 18) ? Decision.STOP_AT_NOTICE : Decision.ACKNOWLEDGE,
                    new ArrayList<>());
            PendingNoticeView line18B =
                    CampaignPlaythroughStages.activeCampaign(branchB).pendingNotice();
            assertThat(line18B)
                    .isInstanceOfSatisfying(
                            PendingNoticeView.StoryMessageLine.class,
                            m -> assertThat(m.lineNumber()).isEqualTo(18));
            CampaignPlaythroughStages.apply(branchB, new GameCommand.AcknowledgeNotice(noticeIdOf(line18B)));
            CampaignPlaythroughStages.apply(branchB, new GameCommand.AnswerAlienTalk(2));
            CampaignPlaythroughStages.apply(branchB, new GameCommand.AcknowledgeAlienTalkReply());
            CampaignPlaythroughStages.apply(branchB, new GameCommand.AnswerAlienTalk(4));
            CampaignPlaythroughStages.apply(branchB, new GameCommand.AcknowledgeAlienTalkReply());
            CampaignPlaythroughStages.apply(branchB, new GameCommand.AnswerAlienTalk(5));
            CommandOutcome exitQ5 =
                    CampaignPlaythroughStages.apply(branchB, new GameCommand.AcknowledgeAlienTalkReply());
            assertThat(exitQ5.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(CampaignPlaythroughStages.activeCampaign(branchB).pendingNotice())
                    .isInstanceOfSatisfying(
                            PendingNoticeView.StoryMessageLine.class,
                            m -> assertThat(m.lineNumber()).isEqualTo(48));
            StoryClockState clocksAfterQ5 = branchB.campaignDiagnostics()
                    .orElseThrow()
                    .strategic()
                    .economy()
                    .storyClocks();
            assertThat(clocksAfterQ5.kallTurnCancelled()).isTrue();
            assertThat(clocksAfterQ5.kallTurnTimer()).isZero();
            assertThat(clocksAfterQ5.morgrulAttack3Timer()).isGreaterThan(350);
            observations.add(exitQ5.projection());
        }
    }

    private static PlaySession createSession(
            PlaythroughScenarioContext context,
            ImprovementSelections improvements,
            long campaignSeed,
            SaveStorage storage) {
        if (context.mediaBinding() instanceof MediaBinding.Synthetic) {
            return PlaySession.forSyntheticTesting(
                    context.catalogue(), context.seed(), improvements, campaignSeed, storage);
        }
        return context.createMediaSession(improvements, RECIPE, campaignSeed, storage, () -> LOAD_ENTROPY);
    }

    private static PlaySession createSessionWithSeed(
            PlaythroughScenarioContext context,
            NewGameSeed customSeed,
            ImprovementSelections improvements,
            long campaignSeed,
            SaveStorage storage) {
        if (context.mediaBinding() instanceof MediaBinding.AdmittedDirectory(Path root, PlaythroughMediaMode _)) {
            return PlaySession.forMediaTesting(
                    context.catalogue(),
                    customSeed,
                    ApplicationPreferences.defaults()
                            .withDefaultImprovements(improvements)
                            .withMediaDirectory(root),
                    RECIPE,
                    campaignSeed,
                    storage,
                    () -> LOAD_ENTROPY);
        }
        return PlaySession.forSyntheticTesting(context.catalogue(), customSeed, improvements, campaignSeed, storage);
    }

    private static NewGameSeed seedMorgrulAttackControl() throws IOException {
        String raw = loadStandardJson();
        String patched = replaceRequired(
                raw,
                "(\"faction\": \"morgrul\",\\s*\"mission\": \"assault\",\\s*\"activity\": \"stationed\",\\s*\"nextMission\": )\"none\"(,[^\\}]*\"timer\": )0(,[^\\}]*\"units\": \\{[^\\}]*\\},\\s*\"location\": )\"mirach\\.p3\"",
                "$1\"assault\"$22$3\"amnesty.p5\"");
        String homeUnitsTarget = """
                          "body": "amnesty.p5",
                          "name": "New Earth forces",
                          "units": {
                            "hunter": 0,
                """;
        String homeUnitsReplacement = """
                          "body": "amnesty.p5",
                          "name": "New Earth forces",
                          "units": {
                            "hunter": 20,
                """;
        assertThat(patched).contains(homeUnitsTarget);
        patched = patched.replace(homeUnitsTarget, homeUnitsReplacement);
        String homeWeaponsTarget = """
                          "name": "New Earth forces",
                          "units": {
                            "hunter": 20,
                            "starfighter": 0,
                            "destroyer": 0,
                            "cruiser": 0,
                            "trooper": 0,
                            "battle-tank": 0,
                            "aircraft": 0,
                            "missile-launcher": 0
                          },
                          "weapons": {
                            "hunter": [0, 0, 0, 0],
                """;
        String homeWeaponsReplacement = """
                          "name": "New Earth forces",
                          "units": {
                            "hunter": 20,
                            "starfighter": 0,
                            "destroyer": 0,
                            "cruiser": 0,
                            "trooper": 0,
                            "battle-tank": 0,
                            "aircraft": 0,
                            "missile-launcher": 0
                          },
                          "weapons": {
                            "hunter": [40, 0, 0, 0],
                """;
        assertThat(patched).contains(homeWeaponsTarget);
        patched = patched.replace(homeWeaponsTarget, homeWeaponsReplacement);
        String morgrulRelTarget = """
                          "id": "morgrul",
                          "currentHome": "mirach.p3",
                          "alive": true,
                          "relation": "uncontacted",
                """;
        String morgrulRelReplacement = """
                          "id": "morgrul",
                          "currentHome": "mirach.p3",
                          "alive": true,
                          "relation": "hostile",
                """;
        assertThat(patched).contains(morgrulRelTarget);
        patched = patched.replace(morgrulRelTarget, morgrulRelReplacement);
        return NewGameSeedLoader.decode(patched.getBytes(StandardCharsets.UTF_8), CATALOGUE);
    }

    private static NewGameSeed seedPhoenixApproachControl() throws IOException {
        String raw = loadStandardJson();
        String patched = replaceRequired(
                raw,
                "\"phoenix\": \"discovered\",\\s*\"mirach\": \"hidden\",",
                "\"phoenix\": \"explored\",\n        \"mirach\": \"hidden\",");
        patched = replaceRequired(
                patched, "\"phoenix\\.p1\": \"discoverable-observatory-or-fleet\",", "\"phoenix.p1\": \"explored\",");
        patched = replaceRequired(patched, "(\"body\": \"phoenix\\.p1\",\\s*\"surveyed\": )false", "$1true");
        patched = replaceRequired(patched, "(\"id\": \"hunter\",\\s*\"knowledge\": \")unknown\"", "$1done\"");
        patched = replaceRequired(patched, "(\"id\": \"destroyer\",\\s*\"knowledge\": \")unknown\"", "$1done\"");
        patched = replaceRequired(patched, "(\"id\": \"hyperspace-drive\",\\s*\"knowledge\": \")unknown\"", "$1done\"");
        patched = replaceRequired(
                patched,
                "(\"stores\": \\{[^\\}]*\"homeOres\": \\{[^\\}]*\\},\\s*\"remoteOres\": \\[\\],\\s*\"items\": \\{[^\\}]*)\"hunter\": 0,",
                "$1\"hunter\": 2,");
        patched = replaceRequired(
                patched,
                "(\"stores\": \\{[^\\}]*\"homeOres\": \\{[^\\}]*\\},\\s*\"remoteOres\": \\[\\],\\s*\"items\": \\{[^\\}]*)\"destroyer\": 0,",
                "$1\"destroyer\": 1,");
        return NewGameSeedLoader.decode(patched.getBytes(StandardCharsets.UTF_8), CATALOGUE);
    }

    private static String loadStandardJson() throws IOException {
        try (InputStream in = NewGameSeedLoader.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            assertThat(in).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String replaceRequired(String input, String regex, String replacement) {
        String out = input.replaceFirst(regex, replacement);
        if (Objects.equals(input, out)) {
            throw new IllegalStateException("Expected regex to match seed JSON: " + regex);
        }
        return out;
    }

    private static int advanceHoursHandlingScenes(PlaySession session, int maxHours, String fleetId) {
        int count = 0;
        int hoursSeen = 0;
        for (int guard = 0; guard < maxHours * 8; guard++) {
            SessionProjection proj = session.gateway().readProjection();
            if (proj.activeScreen() == NavigationScreen.ALIEN_SCENE) {
                CampaignPlaythroughStages.apply(session, new GameCommand.DismissAlienScene());
                count++;
                continue;
            }
            CampaignView.Active cur = CampaignPlaythroughStages.activeCampaign(session);
            if (!(cur.pendingNotice() instanceof PendingNoticeView.None)) {
                if (cur.pendingNotice() instanceof PendingNoticeView.DiscoveryPrompt prompt) {
                    CampaignPlaythroughStages.apply(
                            session,
                            new GameCommand.AcknowledgeDiscoveryNaming(prompt.noticeId(), prompt.currentName()));
                } else {
                    CampaignPlaythroughStages.apply(
                            session, new GameCommand.AcknowledgeNotice(noticeIdOf(cur.pendingNotice())));
                }
                count++;
                continue;
            }
            if (proj.activeScreen() == NavigationScreen.SPACE_COMBAT) {
                CampaignPlaythroughStages.apply(session, new GameCommand.StepSpaceCombat(40));
                count++;
                continue;
            }
            if (proj.activeScreen() == NavigationScreen.SPACE_COMBAT_RESULT) {
                SpaceCombatResultView res = cur.economy().spaceCombat().result();
                CampaignPlaythroughStages.apply(
                        session, new GameCommand.EndSpaceBattle(res.battleId(), res.resultId()));
                count++;
                continue;
            }
            boolean arrivedNear = cur.economy().fleets().playerFleets().stream()
                    .filter(f -> fleetId.equals(f.id()))
                    .anyMatch(f -> f.estimatedRemainingHours() <= 1 && f.status() == FleetStatus.IN_TRANSIT);
            if (arrivedNear) {
                return count;
            }
            if (hoursSeen >= maxHours) {
                throw new AssertionError("Did not reach " + PHOENIX_1 + " -1h within " + maxHours + " hours");
            }
            if (cur.opportunityCounter() < 100 && !cur.owedHourPending()) {
                CampaignPlaythroughStages.apply(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
                count++;
            } else {
                CampaignPlaythroughStages.apply(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
                count++;
                hoursSeen++;
            }
        }
        throw new AssertionError("Exceeded guard advancing hours for fleet " + fleetId);
    }

    private static ResearchKnowledge knowledge(CampaignView.Active active, String inventionId) {
        return CampaignPlaythroughStages.findResearch(active, inventionId).knowledge();
    }

    private static boolean isForeignAttackAlert(PendingNoticeView notice) {
        return notice instanceof PendingNoticeView.CampaignAlert alert && "FOREIGN_ATTACK".equals(alert.kind());
    }

    private static boolean isLine(SessionProjection projection, int number) {
        return projection.campaign() instanceof CampaignView.Active active
                && active.pendingNotice() instanceof PendingNoticeView.StoryMessageLine line
                && line.lineNumber() == number;
    }

    private static boolean isLine(CampaignView.Active active, int number) {
        return active.pendingNotice() instanceof PendingNoticeView.StoryMessageLine line && line.lineNumber() == number;
    }

    private static boolean isTalk(SessionProjection projection, int talkId) {
        return projection.campaign() instanceof CampaignView.Active active && isTalk(active, talkId);
    }

    private static boolean isTalk(CampaignView.Active active, int talkId) {
        return active.economy().diplomacy().interaction() instanceof ActiveInteractionView.AlienTalk talk
                && talk.talkId() == talkId;
    }

    private static boolean line(MessageLogEntryView message, int number) {
        return "MESSAGE_LINE".equals(message.kind()) && message.messageLine() == number;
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
