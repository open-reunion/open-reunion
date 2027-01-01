package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.NoticePolicy.Decision;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.SaveCheckpoint;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.StartingHomeOres;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.model.HeroId;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.StaffRole;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ManufacturingView.ActiveManufacturingEditorView;
import org.openreunion.session.projection.ManufacturingView.ManufacturingEntryView;
import org.openreunion.session.projection.MessageLogEntryView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.testing.bundled.InMemorySaveStorage;

/**
 * Headless semantic playthrough scenarios covering core research, manufacturing, satellite deployment, messages log,
 * and two-stage planet discovery workflows via {@link PlaythroughSuiteRunner}.
 */
class CampaignWorkflowPlaythroughTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final NewGameSeed STANDARD_SEED = NewGameSeedLoader.loadStandard(CATALOGUE);
    private static final StartingHomeOres STOCKED_ORES = new StartingHomeOres(100, 100, 100, 100, 10, 10);

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Headless campaign workflow suite runs concurrently via PlaythroughSuiteRunner with clean ephemeral Save/Load parity")
    void coreWorkflowPlaythroughSuitePassesAllScenarios() {
        List<PlaythroughScenario> scenarios = List.of(
                researchDesignLifecycleScenario(),
                infoBuyAndManufacturingScenario(),
                starMapAndApolloSatelliteLaunchScenario(),
                messagesLogLifecycleScenario(),
                twoStagePlanetDiscoveryScenario());

        PlaythroughAssessmentReport report = PlaythroughSuiteRunner.run(
                scenarios, CATALOGUE, STANDARD_SEED, tempDir.resolve("suite"), MediaEditionSupport.mediaRoots());

        assertThat(report.allPassed()).as(report.toMarkdownSummary()).isTrue();
        assertThat(report.passedCount()).isEqualTo(5L);
        assertThat(report.failedCount()).isZero();
        assertThat(report.skippedCount()).isZero();
        assertThat(report.results())
                .extracting(PlaythroughScenarioResult::scenarioId)
                .containsExactly(
                        "info-buy-and-manufacturing",
                        "messages-log-lifecycle",
                        "research-design-lifecycle",
                        "star-map-and-apollo-satellite-launch",
                        "two-stage-planet-discovery");
    }

    private static PlaythroughScenario researchDesignLifecycleScenario() {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "research-design-lifecycle";
            }

            @Override
            public String description() {
                return "Hire developer, research Miner Droid and Satellite, verify course pause, and check ephemeral Save/Load";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return PlaythroughMediaMode.SYNTHETIC;
            }

            @Override
            public long seed() {
                return 101L;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws Exception {
                int steps = 0;
                var storage = new InMemorySaveStorage();
                PlaySession session = context.createSyntheticSession(ImprovementSelections.allOff(), seed(), storage);

                CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);
                steps += 3;
                steps += CampaignPlaythroughStages.hireCandidate(session, "thomas-dempsey");
                steps += CampaignPlaythroughStages.startResearch(session, "miner-droid");

                assertThat(CampaignPlaythroughStages.findResearch(
                                        CampaignPlaythroughStages.activeCampaign(session), "miner-droid")
                                .knowledge())
                        .isEqualTo(ResearchKnowledge.ANALYSING);

                var seenNotices = new ArrayList<PendingNoticeView>();
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        24,
                        active -> active.pendingNotice() instanceof PendingNoticeView.ResearchCompleted rc
                                && "miner-droid".equals(rc.inventionId()),
                        (notice, _) -> notice instanceof PendingNoticeView.ResearchCompleted rc
                                        && "miner-droid".equals(rc.inventionId())
                                ? Decision.STOP_AT_NOTICE
                                : Decision.ACKNOWLEDGE,
                        seenNotices);
                PendingNoticeView minerDone =
                        CampaignPlaythroughStages.activeCampaign(session).pendingNotice();
                assertThat(minerDone).isInstanceOf(PendingNoticeView.ResearchCompleted.class);
                CampaignPlaythroughStages.acknowledgeNotice(session, minerDone, (_, _) -> Decision.ACKNOWLEDGE);
                steps++;

                assertThat(CampaignPlaythroughStages.findResearch(
                                        CampaignPlaythroughStages.activeCampaign(session), "miner-droid")
                                .knowledge())
                        .isEqualTo(ResearchKnowledge.DONE);
                assertThat(CampaignPlaythroughStages.activeCampaign(session)
                                .economy()
                                .messages())
                        .anySatisfy(m -> {
                            assertThat(m.kind()).isEqualTo("RESEARCH_COMPLETED");
                            assertThat(m.subjectId()).isEqualTo("miner-droid");
                        });

                // Start Satellite and verify 10000 -> 8572 (14%), then pause via Developer course 1.
                steps += CampaignPlaythroughStages.startResearch(session, "satellite");
                int satBefore = CampaignPlaythroughStages.findResearch(
                                CampaignPlaythroughStages.activeCampaign(session), "satellite")
                        .remainingWork();
                assertThat(satBefore).isEqualTo(10_000);

                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        4,
                        active -> CampaignPlaythroughStages.findResearch(active, "satellite")
                                        .remainingWork()
                                < 10_000,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        seenNotices);
                ResearchProjectView satAfter1h = CampaignPlaythroughStages.findResearch(
                        CampaignPlaythroughStages.activeCampaign(session), "satellite");
                assertThat(satAfter1h.remainingWork()).isEqualTo(8_572);
                assertThat(satAfter1h.completedPercent()).isEqualTo(14);
                assertThat(satAfter1h.knowledge()).isEqualTo(ResearchKnowledge.DEVELOPING);

                CampaignPlaythroughStages.apply(session, new GameCommand.OpenPersonnel());
                CampaignPlaythroughStages.apply(session, new GameCommand.RequestCourseQuote(StaffRole.DEVELOPER, 1));
                CampaignPlaythroughStages.apply(session, new GameCommand.ConfirmCourseQuote());
                CampaignPlaythroughStages.apply(session, new GameCommand.ReturnToCommandRoom());
                steps += 4;

                CampaignView.Active awayStart = CampaignPlaythroughStages.activeCampaign(session);
                assertThat(awayStart.economy().research().developerHiredWithExperience())
                        .isTrue();
                assertThat(awayStart.economy().research().developerAvailable()).isFalse();

                // Ephemeral Save/Load differential while developer is away on course.
                SaveCheckpoint.on(session, storage, context, "mid-course-pause")
                        .slot(1)
                        .improvements(ImprovementSelections.allOff())
                        .mediaRecipe(MediaManifestLoader.loadDefault())
                        .boundary(active -> {
                            assertThat(active.economy().research().developerHiredWithExperience())
                                    .isTrue();
                            assertThat(active.economy().research().developerAvailable())
                                    .isFalse();
                            assertThat(CampaignPlaythroughStages.findResearch(active, "satellite")
                                            .remainingWork())
                                    .isEqualTo(8_572);
                        })
                        .matchedContinuation((ref, restored) -> {
                            int targetElapsed = CampaignPlaythroughStages.activeCampaign(ref)
                                            .elapsedHours()
                                    + 1;
                            var refNotices = new ArrayList<PendingNoticeView>();
                            var resNotices = new ArrayList<PendingNoticeView>();
                            CampaignPlaythroughStages.advanceHoursUntil(
                                    ref,
                                    2,
                                    a -> a.elapsedHours() >= targetElapsed,
                                    (_, _) -> Decision.ACKNOWLEDGE,
                                    refNotices);
                            CampaignPlaythroughStages.advanceHoursUntil(
                                    restored,
                                    2,
                                    a -> a.elapsedHours() >= targetElapsed,
                                    (_, _) -> Decision.ACKNOWLEDGE,
                                    resNotices);
                            assertThat(CampaignPlaythroughStages.findResearch(
                                                    CampaignPlaythroughStages.activeCampaign(ref), "satellite")
                                            .remainingWork())
                                    .isEqualTo(8_572);
                            assertThat(CampaignPlaythroughStages.activeCampaign(restored))
                                    .usingRecursiveComparison()
                                    .ignoringFields(
                                            "lastCommandElapsedHours",
                                            "economy.research.commandRoomHologramCue",
                                            "economy.research.commandRoomHologramVecOrdinal")
                                    .isEqualTo(CampaignPlaythroughStages.activeCampaign(ref));
                        })
                        .freshEntropy(divergent -> assertThat(CampaignPlaythroughStages.activeCampaign(divergent)
                                        .economy()
                                        .research()
                                        .developerAvailable())
                                .isFalse())
                        .verify();

                // Continue until CourseCompleted and Satellite ResearchCompleted; verify IdeaReady ACK-gating.
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        400,
                        active -> CampaignPlaythroughStages.findResearch(active, "satellite")
                                                .knowledge()
                                        == ResearchKnowledge.DONE
                                && active.pendingNotice() instanceof PendingNoticeView.None,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        seenNotices);
                assertThat(CampaignPlaythroughStages.findResearch(
                                        CampaignPlaythroughStages.activeCampaign(session), "satellite")
                                .completedPercent())
                        .isEqualTo(100);
                assertThat(seenNotices)
                        .anySatisfy(n -> assertThat(n).isInstanceOf(PendingNoticeView.CourseCompleted.class))
                        .anySatisfy(n -> assertThat(n)
                                .isInstanceOfSatisfying(
                                        PendingNoticeView.ResearchCompleted.class,
                                        rc -> assertThat(rc.inventionId()).isEqualTo("satellite")));

                return PlaythroughScenarioResult.verifiedVictory(
                        this, steps, 1, "Miner Droid & Satellite + course pause verified");
            }
        };
    }

    private static PlaythroughScenario infoBuyAndManufacturingScenario() {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "info-buy-and-manufacturing";
            }

            @Override
            public String description() {
                return "Info-Buy quantity clamping, deferred save flush on cancel, 10/11 build boundary, and mid-production Save/Load";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return PlaythroughMediaMode.SYNTHETIC;
            }

            @Override
            public long seed() {
                return 202L;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws Exception {
                int steps = 0;
                var storage = new InMemorySaveStorage();
                NewGameSeed oreSeed =
                        CampaignPlaythroughStages.loadSeedWithStockedHome(context.catalogue(), 120_000, STOCKED_ORES);
                var contextWithOres = new PlaythroughScenarioContext(
                        context.catalogue(),
                        oreSeed,
                        context.scenarioWorkDir(),
                        context.saveDir(),
                        context.mediaBinding());
                PlaySession session =
                        contextWithOres.createSyntheticSession(ImprovementSelections.allOff(), seed(), storage);

                CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);
                steps += 3;
                steps += CampaignPlaythroughStages.hireCandidate(session, "thomas-dempsey");
                steps += CampaignPlaythroughStages.startResearch(session, "satellite");
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        20,
                        active -> CampaignPlaythroughStages.findResearch(active, "satellite")
                                                .knowledge()
                                        == ResearchKnowledge.DONE
                                && active.pendingNotice() instanceof PendingNoticeView.None,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        new ArrayList<>());

                CampaignPlaythroughStages.apply(session, new GameCommand.OpenInfoBuy());
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenManufacturingEditor("satellite"));
                assertThat(CampaignPlaythroughStages.activeCampaign(session)
                                .economy()
                                .manufacturing()
                                .editor())
                        .isInstanceOfSatisfying(ActiveManufacturingEditorView.Open.class, open -> {
                            assertThat(open.minQuantity()).isZero();
                            assertThat(open.unitPrice()).isEqualTo(780L);
                        });

                CampaignPlaythroughStages.apply(session, new GameCommand.AdjustManufacturingQuantity(1));
                assertThat(CampaignPlaythroughStages.activeCampaign(session)
                                .economy()
                                .manufacturing()
                                .editor())
                        .isInstanceOfSatisfying(ActiveManufacturingEditorView.Open.class, open -> {
                            assertThat(open.stagedQuantity()).isEqualTo(1);
                            assertThat(open.netCreditDelta()).isEqualTo(-780L);
                        });

                CommandOutcome deferred =
                        CampaignPlaythroughStages.apply(session, new GameCommand.RequestSave(1, "editor-deferred"));
                assertThat(deferred.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);
                CommandOutcome cancelled =
                        CampaignPlaythroughStages.apply(session, new GameCommand.CancelManufacturingOrder());
                assertThat(cancelled.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Written.class);

                CampaignPlaythroughStages.apply(session, new GameCommand.OpenManufacturingEditor("satellite"));
                CampaignPlaythroughStages.apply(session, new GameCommand.AdjustManufacturingQuantity(1));
                CampaignView.Active beforeOrder = CampaignPlaythroughStages.activeCampaign(session);
                CampaignPlaythroughStages.apply(session, new GameCommand.ConfirmManufacturingOrder());
                CampaignPlaythroughStages.apply(session, new GameCommand.ReturnToCommandRoom());
                steps += 9;

                CampaignView.Active afterConfirm = CampaignPlaythroughStages.activeCampaign(session);
                assertThat(afterConfirm.resources().credits())
                        .isEqualTo(beforeOrder.resources().credits() - 780L);
                assertThat(afterConfirm.resources().detoxin())
                        .isEqualTo(beforeOrder.resources().detoxin() - 37L);
                assertThat(afterConfirm.resources().energon())
                        .isEqualTo(beforeOrder.resources().energon() - 31L);
                assertThat(afterConfirm.resources().kremir())
                        .isEqualTo(beforeOrder.resources().kremir() - 12L);
                assertThat(afterConfirm.resources().lepitium())
                        .isEqualTo(beforeOrder.resources().lepitium() - 5L);

                // Advance 1 hour -> pieceWork drops 50 -> 40; run ephemeral Save/Load differential mid-production.
                int startElapsed = afterConfirm.elapsedHours();
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        3,
                        a -> a.elapsedHours() >= startElapsed + 1,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        new ArrayList<>());

                SaveCheckpoint.on(session, storage, contextWithOres, "mid-production")
                        .slot(2)
                        .improvements(ImprovementSelections.allOff())
                        .mediaRecipe(MediaManifestLoader.loadDefault())
                        .boundary(active -> {
                            ManufacturingEntryView sat = findMfg(active, "satellite");
                            assertThat(sat.queue()).isEqualTo(1);
                            assertThat(sat.pieceWork()).isEqualTo(40);
                        })
                        .matchedContinuation((ref, restored) -> {
                            int refElapsed = CampaignPlaythroughStages.activeCampaign(ref)
                                    .elapsedHours();
                            CampaignPlaythroughStages.advanceHoursUntil(
                                    ref,
                                    8,
                                    a -> a.elapsedHours() >= refElapsed + 3,
                                    (_, _) -> Decision.ACKNOWLEDGE,
                                    new ArrayList<>());
                            CampaignPlaythroughStages.advanceHoursUntil(
                                    restored,
                                    8,
                                    a -> a.elapsedHours() >= refElapsed + 3,
                                    (_, _) -> Decision.ACKNOWLEDGE,
                                    new ArrayList<>());
                            ManufacturingEntryView satBeforeFinish =
                                    findMfg(CampaignPlaythroughStages.activeCampaign(restored), "satellite");
                            assertThat(satBeforeFinish.pieceWork()).isEqualTo(10);
                            assertThat(satBeforeFinish.stock()).isZero();
                            assertThat(CampaignPlaythroughStages.activeCampaign(restored))
                                    .usingRecursiveComparison()
                                    .ignoringFields(
                                            "lastCommandElapsedHours",
                                            "economy.research.commandRoomHologramCue",
                                            "economy.research.commandRoomHologramVecOrdinal")
                                    .isEqualTo(CampaignPlaythroughStages.activeCampaign(ref));
                        })
                        .verify();

                // Advance 1 final hour past pieceWork=10 -> satellite stock becomes 1.
                int beforeFinish =
                        CampaignPlaythroughStages.activeCampaign(session).elapsedHours();
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        4,
                        a -> a.elapsedHours() >= beforeFinish + 1,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        new ArrayList<>());
                CampaignView.Active finished = CampaignPlaythroughStages.activeCampaign(session);
                assertThat(finished.economy().homeItemStock()).containsEntry("satellite", 1);
                assertThat(findMfg(finished, "satellite").queue()).isZero();
                assertThat(findMfg(finished, "satellite").pieceWork()).isZero();

                return PlaythroughScenarioResult.verifiedVictory(this, steps, 1, "Info-Buy editor + 5h build verified");
            }
        };
    }

    private static PlaythroughScenario starMapAndApolloSatelliteLaunchScenario() {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "star-map-and-apollo-satellite-launch";
            }

            @Override
            public String description() {
                return "Invalid-target deploy refusal, direct Apollo satellite deploy, Info 6/10 crossings, and post-deploy Save/Load";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return PlaythroughMediaMode.SYNTHETIC;
            }

            @Override
            public long seed() {
                return 303L;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws Exception {
                int steps = 0;
                var storage = new InMemorySaveStorage();
                NewGameSeed oreSeed =
                        CampaignPlaythroughStages.loadSeedWithStockedHome(context.catalogue(), 120_000, STOCKED_ORES);
                var contextWithOres = new PlaythroughScenarioContext(
                        context.catalogue(),
                        oreSeed,
                        context.scenarioWorkDir(),
                        context.saveDir(),
                        context.mediaBinding());
                PlaySession session =
                        contextWithOres.createSyntheticSession(ImprovementSelections.allOff(), seed(), storage);

                CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);
                steps += 3;
                steps += CampaignPlaythroughStages.hireCandidate(session, "thomas-dempsey");
                steps += CampaignPlaythroughStages.startResearch(session, "satellite");
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        20,
                        active -> CampaignPlaythroughStages.findResearch(active, "satellite")
                                                .knowledge()
                                        == ResearchKnowledge.DONE
                                && active.pendingNotice() instanceof PendingNoticeView.None,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        new ArrayList<>());
                steps += CampaignPlaythroughStages.orderManufacturing(session, "satellite", 1);
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        10,
                        active -> active.economy().homeItemStock().getOrDefault("satellite", 0) >= 1,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        new ArrayList<>());

                CampaignPlaythroughStages.apply(session, new GameCommand.OpenStarMap());
                CommandOutcome unknownRefusal = CampaignPlaythroughStages.submitRaw(
                        session, new GameCommand.DeployStockSatellite("amnesty.p99"));
                assertThat(unknownRefusal.status()).isEqualTo(CommandStatus.REJECTED);
                assertThat(unknownRefusal.reason()).isEqualTo(RejectionReason.INVALID_TARGET);

                CommandOutcome homeRefusal = CampaignPlaythroughStages.submitRaw(
                        session, new GameCommand.DeployStockSatellite("amnesty.p5"));
                assertThat(homeRefusal.status()).isEqualTo(CommandStatus.REJECTED);
                assertThat(homeRefusal.reason()).isEqualTo(RejectionReason.WRONG_PHASE);

                CampaignPlaythroughStages.apply(session, new GameCommand.DeployStockSatellite("amnesty.p5.m1"));
                CommandOutcome dupRefusal = CampaignPlaythroughStages.submitRaw(
                        session, new GameCommand.DeployStockSatellite("amnesty.p5.m1"));
                assertThat(dupRefusal.status()).isEqualTo(CommandStatus.REJECTED);

                CampaignView.Active postDeploy = CampaignPlaythroughStages.activeCampaign(session);
                assertThat(postDeploy.economy().homeItemStock().getOrDefault("satellite", 0))
                        .isZero();
                assertThat(postDeploy.economy().recon().bodySatellites())
                        .containsEntry("amnesty.p5.m1", SatelliteState.REGULAR);

                // SelectBody -> COLONY_INFO body selection check
                CampaignPlaythroughStages.apply(session, new GameCommand.ReturnToCommandRoom());
                CampaignPlaythroughStages.apply(session, new GameCommand.SelectBody("amnesty.p5.m1"));
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenColonyInfo());
                steps += 8;
                assertThat(CampaignPlaythroughStages.activeCampaign(session)
                                .economy()
                                .selectedBodyId())
                        .isEqualTo("amnesty.p5.m1");

                // Advance until 1 <= infoLevel < 10, verify ephemeral Save/Load & matched continuation past Info 10.
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        80,
                        active -> CampaignPlaythroughStages.findKnownBody(active, "amnesty.p5.m1")
                                        .infoLevel()
                                >= 1,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        new ArrayList<>());
                assertThat(CampaignPlaythroughStages.findKnownBody(
                                        CampaignPlaythroughStages.activeCampaign(session), "amnesty.p5.m1")
                                .infoLevel())
                        .isBetween(1, 9);

                SaveCheckpoint.on(session, storage, contextWithOres, "post-deploy")
                        .slot(1)
                        .improvements(ImprovementSelections.allOff())
                        .mediaRecipe(MediaManifestLoader.loadDefault())
                        .boundary(active -> {
                            assertThat(active.economy().recon().bodySatellites())
                                    .containsEntry("amnesty.p5.m1", SatelliteState.REGULAR);
                            assertThat(CampaignPlaythroughStages.findKnownBody(active, "amnesty.p5.m1")
                                            .infoLevel())
                                    .isBetween(1, 9);
                        })
                        .matchedContinuation((ref, restored) -> {
                            var refNotices = new ArrayList<PendingNoticeView>();
                            var resNotices = new ArrayList<PendingNoticeView>();
                            CampaignPlaythroughStages.advanceHoursUntil(
                                    ref,
                                    160,
                                    active -> CampaignPlaythroughStages.findKnownBody(active, "amnesty.p5.m1")
                                                            .infoLevel()
                                                    >= 10
                                            && active.pendingNotice() instanceof PendingNoticeView.None,
                                    (_, _) -> Decision.ACKNOWLEDGE,
                                    refNotices);
                            CampaignPlaythroughStages.advanceHoursUntil(
                                    restored,
                                    160,
                                    active -> CampaignPlaythroughStages.findKnownBody(active, "amnesty.p5.m1")
                                                            .infoLevel()
                                                    >= 10
                                            && active.pendingNotice() instanceof PendingNoticeView.None,
                                    (_, _) -> Decision.ACKNOWLEDGE,
                                    resNotices);
                            assertThat(CampaignPlaythroughStages.findKnownBody(
                                                    CampaignPlaythroughStages.activeCampaign(restored), "amnesty.p5.m1")
                                            .infoLevel())
                                    .isEqualTo(10);
                            assertThat(CampaignPlaythroughStages.activeCampaign(restored))
                                    .usingRecursiveComparison()
                                    .ignoringFields(
                                            "lastCommandElapsedHours",
                                            "economy.research.commandRoomHologramCue",
                                            "economy.research.commandRoomHologramVecOrdinal")
                                    .isEqualTo(CampaignPlaythroughStages.activeCampaign(ref));
                        })
                        .verify();

                return PlaythroughScenarioResult.verifiedVictory(
                        this, steps, 1, "Apollo deploy & survey differential verified");
            }
        };
    }

    private static PlaythroughScenario messagesLogLifecycleScenario() {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "messages-log-lifecycle";
            }

            @Override
            public String description() {
                return "Messages log chronological entries across research, manufacturing, mining readiness, and Save/Load";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return PlaythroughMediaMode.SYNTHETIC;
            }

            @Override
            public long seed() {
                return 404L;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws Exception {
                int steps = 0;
                var storage = new InMemorySaveStorage();
                NewGameSeed oreSeed =
                        CampaignPlaythroughStages.loadSeedWithStockedHome(context.catalogue(), 120_000, STOCKED_ORES);
                var contextWithOres = new PlaythroughScenarioContext(
                        context.catalogue(),
                        oreSeed,
                        context.scenarioWorkDir(),
                        context.saveDir(),
                        context.mediaBinding());
                PlaySession session =
                        contextWithOres.createSyntheticSession(ImprovementSelections.allOff(), seed(), storage);

                CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);
                steps += 3;
                steps += CampaignPlaythroughStages.hireCandidate(session, "thomas-dempsey");
                steps += CampaignPlaythroughStages.startResearch(session, "satellite");
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        20,
                        active -> CampaignPlaythroughStages.findResearch(active, "satellite")
                                                .knowledge()
                                        == ResearchKnowledge.DONE
                                && active.pendingNotice() instanceof PendingNoticeView.None,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        new ArrayList<>());
                steps += CampaignPlaythroughStages.orderManufacturing(session, "satellite", 1);
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        10,
                        active -> active.economy().homeItemStock().getOrDefault("satellite", 0) >= 1,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        new ArrayList<>());
                steps += CampaignPlaythroughStages.deploySatellite(session, "amnesty.p5.m1");
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        160,
                        active -> CampaignPlaythroughStages.findKnownBody(active, "amnesty.p5.m1")
                                                .infoLevel()
                                        >= 10
                                && active.pendingNotice() instanceof PendingNoticeView.None,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        new ArrayList<>());

                CampaignPlaythroughStages.apply(session, new GameCommand.OpenMessagesLog());
                steps++;
                assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.MESSAGES_LOG);

                List<MessageLogEntryView> expectedMessages = CampaignPlaythroughStages.activeCampaign(session)
                        .economy()
                        .messages();
                assertThat(expectedMessages)
                        .anySatisfy(m -> assertThat(m.kind()).isEqualTo("RESEARCH_COMPLETED"))
                        .anySatisfy(m -> assertThat(m.kind()).isEqualTo("MANUFACTURING_COMPLETED"))
                        .anySatisfy(m -> assertThat(m.kind()).isEqualTo("MINING_READY"))
                        .anySatisfy(m -> {
                            assertThat(m.kind()).isEqualTo("MESSAGE_LINE");
                            assertThat(m.messageLine()).isEqualTo(2);
                        });
                int researchIdx = indexOfMessageKind(expectedMessages, "RESEARCH_COMPLETED");
                int mfgIdx = indexOfMessageKind(expectedMessages, "MANUFACTURING_COMPLETED");
                int miningReadyIdx = indexOfMessageKind(expectedMessages, "MINING_READY");
                assertThat(researchIdx).isNotNegative().isLessThan(mfgIdx);
                assertThat(mfgIdx).isLessThan(miningReadyIdx);

                SaveCheckpoint.on(session, storage, contextWithOres, "messages-settled")
                        .slot(1)
                        .improvements(ImprovementSelections.allOff())
                        .mediaRecipe(MediaManifestLoader.loadDefault())
                        .boundary(active ->
                                assertThat(active.economy().messages()).isEqualTo(expectedMessages))
                        .verify();

                // Verify 100-entry FIFO cap eviction via an in-memory save containing 99 baseline messages.
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenCampaignDisk());
                CampaignPlaythroughStages.apply(session, new GameCommand.RequestSave(2, "fifo-base"));
                var fifoSlot = new SaveSlot.ManualSlot(2);
                String rawSlot = storage.rawJson(fifoSlot).orElseThrow();
                var injected = new ArrayList<String>(99);
                for (int i = 1; i <= 99; i++) {
                    injected.add(
                            "{\"bodyId\":\"\",\"day\":1,\"detail\":{\"kind\":\"plain\",\"text\":\"fifo-"
                                    + i
                                    + "\"},\"hour\":1,\"kind\":\"EVENT\",\"messageLine\":0,\"month\":1,\"subjectId\":\"\",\"year\":2927}");
                }
                int msgStart = rawSlot.indexOf("\"messages\":[");
                int msgArrayOpen = msgStart + "\"messages\":[".length() - 1;
                int msgEnd = findMatchingBracket(rawSlot, msgArrayOpen);
                assertThat(msgStart).isNotNegative();
                assertThat(msgEnd).isGreaterThan(msgArrayOpen);
                String replaced = rawSlot.substring(0, msgStart)
                        + "\"messages\":["
                        + String.join(",", injected)
                        + rawSlot.substring(msgEnd);
                storage.putRawJson(fifoSlot, CampaignPlaythroughStages.recomputeSaveEnvelopeSha256(replaced));
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenCampaignDisk());
                CampaignPlaythroughStages.apply(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(2)));
                steps += 4;
                assertThat(CampaignPlaythroughStages.activeCampaign(session)
                                .economy()
                                .messages())
                        .hasSize(99);
                steps += CampaignPlaythroughStages.startResearch(session, "miner-droid");
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        24,
                        active -> CampaignPlaythroughStages.findResearch(active, "miner-droid")
                                                .knowledge()
                                        == ResearchKnowledge.DONE
                                && active.pendingNotice() instanceof PendingNoticeView.None,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        new ArrayList<>());
                steps += CampaignPlaythroughStages.orderManufacturing(session, "satellite", 1);
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        10,
                        active -> active.economy().homeItemStock().getOrDefault("satellite", 0) >= 1
                                && active.pendingNotice() instanceof PendingNoticeView.None,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        new ArrayList<>());
                List<MessageLogEntryView> capped = CampaignPlaythroughStages.activeCampaign(session)
                        .economy()
                        .messages();
                assertThat(capped).hasSize(100);
                assertThat(capped).noneMatch(m -> LocalisedText.plain("fifo-1").equals(m.detail()));
                assertThat(capped.getFirst().detail())
                        .isIn(LocalisedText.plain("fifo-2"), LocalisedText.plain("fifo-3"));
                assertThat(capped.getLast().kind()).isEqualTo("MANUFACTURING_COMPLETED");

                return PlaythroughScenarioResult.verifiedVictory(this, steps, 1, "Messages log & persistence verified");
            }
        };
    }

    private static PlaythroughScenario twoStagePlanetDiscoveryScenario() {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "two-stage-planet-discovery";
            }

            @Override
            public String description() {
                return "Advance to deterministic DiscoveryPrompt, defer save during naming, settle custom name, and persist";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return PlaythroughMediaMode.SYNTHETIC;
            }

            @Override
            public long seed() {
                return 59L;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws Exception {
                int steps = 0;
                var storage = new InMemorySaveStorage();
                PlaySession session = context.createSyntheticSession(ImprovementSelections.allOff(), seed(), storage);
                CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);
                steps += 3;

                var seen = new ArrayList<PendingNoticeView>();
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        7_000,
                        active -> active.pendingNotice() instanceof PendingNoticeView.DiscoveryPrompt,
                        (notice, _) -> notice instanceof PendingNoticeView.DiscoveryPrompt
                                ? Decision.STOP_AT_NOTICE
                                : Decision.ACKNOWLEDGE,
                        seen);
                PendingNoticeView.DiscoveryPrompt prompt = (PendingNoticeView.DiscoveryPrompt)
                        CampaignPlaythroughStages.activeCampaign(session).pendingNotice();
                String discoveredBodyId = prompt.bodyId();

                // Defer save while DiscoveryPrompt is awaiting naming.
                CommandOutcome deferred =
                        CampaignPlaythroughStages.apply(session, new GameCommand.RequestSave(1, "disc-save"));
                assertThat(deferred.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);

                CommandOutcome renamed = CampaignPlaythroughStages.apply(
                        session, new GameCommand.AcknowledgeDiscoveryNaming(prompt.noticeId(), "NewApollo"));
                steps += 2;
                assertThat(renamed.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Written.class);
                assertThat(CampaignPlaythroughStages.findKnownBody(
                                        CampaignPlaythroughStages.activeCampaign(session), discoveredBodyId)
                                .displayName())
                        .isEqualTo("NewApollo");

                // Ephemeral Save/Load confirms custom planet name persists across reload.
                SaveCheckpoint.on(session, storage, context, "post-discovery")
                        .slot(2)
                        .improvements(ImprovementSelections.allOff())
                        .mediaRecipe(MediaManifestLoader.loadDefault())
                        .boundary(active -> assertThat(CampaignPlaythroughStages.findKnownBody(active, discoveredBodyId)
                                        .displayName())
                                .isEqualTo("NewApollo"))
                        .verify();

                return PlaythroughScenarioResult.verifiedVictory(
                        this, steps, 1, "Discovery deferral & custom naming verified");
            }
        };
    }

    private static ManufacturingEntryView findMfg(CampaignView.Active active, String recipeId) {
        return active.economy().manufacturing().entries().stream()
                .filter(e -> recipeId.equals(e.recipeId()))
                .findFirst()
                .orElseThrow();
    }

    private static int indexOfMessageKind(List<MessageLogEntryView> messages, String kind) {
        for (int i = 0; i < messages.size(); i++) {
            if (kind.equals(messages.get(i).kind())) {
                return i;
            }
        }
        return -1;
    }

    private static int findMatchingBracket(String json, int openIndex) {
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = openIndex; i < json.length(); i++) {
            char c = json.charAt(i);
            if (escaped) {
                escaped = false;
                continue;
            }
            if (c == '\\' && inString) {
                escaped = true;
                continue;
            }
            if (c == '"') {
                inString = !inString;
                continue;
            }
            if (inString) {
                continue;
            }
            if (c == '[') {
                depth++;
            } else if (c == ']') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }
}
