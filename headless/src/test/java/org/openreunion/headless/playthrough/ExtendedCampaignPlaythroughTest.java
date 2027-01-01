package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.headless.HeadlessCommandRunner;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.NoticePolicy.Decision;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.SaveCheckpoint;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.StartingHomeOres;
import org.openreunion.headless.playthrough.PlaythroughSuiteRunner.ConcurrencyLimit;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.ParsedJsonObject;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.AdmittedMember;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaAdmissionResult;
import org.openreunion.media.admission.MediaRejection;
import org.openreunion.media.admission.MediaRejectionReason;
import org.openreunion.model.HeroId;
import org.openreunion.model.LocalActor;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveSlotSummary;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.SessionHealth;
import org.openreunion.session.SessionId;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.testing.bundled.InMemorySaveStorage;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

/**
 * Extended headless playthrough suites covering dual-edition parity, multi-seed survey robustness, rolling autosave /
 * quick-save lifecycles, home economy / Miner Droid mechanics, fault containment, deferred save boundaries, real JVM
 * subprocess CLI streaming, and deterministic multithreaded aggregation.
 */
class ExtendedCampaignPlaythroughTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final NewGameSeed STANDARD_SEED = NewGameSeedLoader.loadStandard(CATALOGUE);
    private static final StartingHomeOres STOCKED_ORES = new StartingHomeOres(100, 100, 100, 100, 10, 10);

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Extended headless playthrough suite verifies dual-edition parity, rolling autosave, economy, fault containment, deferred save boundaries, and subprocess CLI")
    void extendedCampaignPlaythroughSuitePassesAllScenarios() {
        List<PlaythroughScenario> scenarios = List.of(
                dualEditionHeadlessParityScenario(),
                rollingAutosaveAndQuickSaveLifecycleScenario(),
                homeColonyEconomyCivilAndMinerDroidScenario(),
                faultContainmentAndMediaRecoveryScenario(),
                crossScreenAndDeferredSaveBoundariesScenario(),
                subprocessCliScenario("subprocess-cli-floppy", PlaythroughMediaMode.FLOPPY, 8080L),
                subprocessCliScenario("subprocess-cli-english-cd", PlaythroughMediaMode.ENGLISH_CD, 8081L));

        PlaythroughAssessmentReport report = PlaythroughSuiteRunner.run(
                scenarios,
                CATALOGUE,
                STANDARD_SEED,
                tempDir.resolve("extended-suite"),
                MediaEditionSupport.mediaRoots());

        assertThat(report.allPassed()).as(report.toMarkdownSummary()).isTrue();
        assertThat(report.failedCount()).isZero();
        if (MediaEditionSupport.isAvailable(PlaythroughMediaMode.FLOPPY)
                && MediaEditionSupport.isAvailable(PlaythroughMediaMode.ENGLISH_CD)) {
            assertThat(report.skippedCount()).isZero();
        }
        assertThat(report.results())
                .extracting(PlaythroughScenarioResult::scenarioId)
                .containsExactly(
                        "cross-screen-state-and-deferred-save-boundaries",
                        "dual-edition-headless-parity",
                        "fault-containment-corrupt-save-and-media-recovery",
                        "home-colony-economy-civil-and-miner-droid",
                        "rolling-autosave-and-quicksave-lifecycle",
                        "subprocess-cli-english-cd",
                        "subprocess-cli-floppy");
    }

    @Test
    @DisplayName(
            "Multi-seed survey robustness: 20 deterministic uint32 seeds run concurrently through full Apollo satellite survey with zero privileged leakage")
    void multiSeedNaturalSurveyRobustnessSweepPassesAll20SeedsConcurrently() {
        long[] seeds = {
            1L,
            2L,
            17L,
            42L,
            59L,
            101L,
            313L,
            777L,
            1_001L,
            4_242L,
            65_535L,
            99_991L,
            1_048_576L,
            0x0102_0304L,
            0x1234_5678L,
            0x7FFF_FFFFL,
            0x8000_0001L,
            0xCAFE_BABEL,
            0xDEAD_BEEFL,
            0xFFFF_FFF0L
        };
        List<PlaythroughScenario> scenarios = new ArrayList<>(seeds.length);
        for (int i = 0; i < seeds.length; i++) {
            final int index = i + 1;
            final long seedValue = seeds[i];
            scenarios.add(createNaturalSurveySeedScenario(index, seedValue));
        }

        PlaythroughAssessmentReport report = PlaythroughSuiteRunner.run(
                scenarios,
                CATALOGUE,
                STANDARD_SEED,
                tempDir.resolve("multi-seed-survey"),
                MediaEditionSupport.mediaRoots());

        assertThat(report.allPassed()).as(report.toMarkdownSummary()).isTrue();
        assertThat(report.passedCount()).isEqualTo(20L);
        assertThat(report.failedCount()).isZero();
        assertThat(report.skippedCount()).isZero();
    }

    @Test
    @DisplayName(
            "Multithreaded determinism: Fixed(1) and Fixed(4) produce identical outcomes, canonical sorting, isolated dirs, and worker fault isolation")
    void concurrentVsSingleThreadDeterminismAndFaultIsolation() {
        List<PlaythroughScenario> scenarios = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            final int idx = i + 1;
            final long scenarioSeed = 500L + idx;
            scenarios.add(createConcurrentWorkerWorkloadScenario("worker-" + idx, scenarioSeed));
        }

        PlaythroughAssessmentReport singleReport = PlaythroughSuiteRunner.run(
                scenarios,
                CATALOGUE,
                STANDARD_SEED,
                tempDir.resolve("fixed-1"),
                MediaEditionSupport.mediaRoots(),
                new ConcurrencyLimit.Fixed(1));
        PlaythroughAssessmentReport quadReport = PlaythroughSuiteRunner.run(
                scenarios,
                CATALOGUE,
                STANDARD_SEED,
                tempDir.resolve("fixed-4"),
                MediaEditionSupport.mediaRoots(),
                new ConcurrencyLimit.Fixed(4));

        assertThat(singleReport.concurrencySetting()).isEqualTo("fixed(1)");
        assertThat(singleReport.effectiveWorkerCount()).isEqualTo(1);
        assertThat(quadReport.concurrencySetting()).isEqualTo("fixed(4)");
        assertThat(quadReport.effectiveWorkerCount()).isEqualTo(4);

        assertThat(singleReport.allPassed())
                .as(singleReport.toMarkdownSummary())
                .isTrue();
        assertThat(quadReport.allPassed()).as(quadReport.toMarkdownSummary()).isTrue();
        assertThat(quadReport.results())
                .extracting(PlaythroughScenarioResult::scenarioId)
                .containsExactlyElementsOf(singleReport.results().stream()
                        .map(PlaythroughScenarioResult::scenarioId)
                        .toList());
        for (int i = 0; i < singleReport.results().size(); i++) {
            PlaythroughScenarioResult s = singleReport.results().get(i);
            PlaythroughScenarioResult q = quadReport.results().get(i);
            assertThat(q.outcome()).isEqualTo(s.outcome());
            assertThat(q.adjudication()).isEqualTo(s.adjudication());
            assertThat(q.stepsExecuted()).isEqualTo(s.stepsExecuted());
            assertThat(q.checkpointsVerified()).isEqualTo(s.checkpointsVerified());
            assertThat(q.summary()).isEqualTo(s.summary());
        }

        // Fault isolation: one throwing scenario fails only itself while sibling workers still pass.
        List<PlaythroughScenario> faultSuite = List.of(
                createConcurrentWorkerWorkloadScenario("alpha-pass", 701L),
                new PlaythroughScenario() {
                    @Override
                    public String scenarioId() {
                        return "beta-fault";
                    }

                    @Override
                    public String description() {
                        return "Intentional exception verifying per-worker fault containment";
                    }

                    @Override
                    public PlaythroughMediaMode mediaMode() {
                        return PlaythroughMediaMode.SYNTHETIC;
                    }

                    @Override
                    public long seed() {
                        return 702L;
                    }

                    @Override
                    public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) {
                        throw new IllegalStateException("Injected worker failure");
                    }
                },
                createConcurrentWorkerWorkloadScenario("gamma-pass", 703L));

        PlaythroughAssessmentReport faultReport = PlaythroughSuiteRunner.run(
                faultSuite,
                CATALOGUE,
                STANDARD_SEED,
                tempDir.resolve("fault-isolation"),
                MediaEditionSupport.mediaRoots(),
                new ConcurrencyLimit.Fixed(3));

        assertThat(faultReport.allPassed()).isFalse();
        assertThat(faultReport.passedCount()).isEqualTo(2L);
        assertThat(faultReport.failedCount()).isEqualTo(1L);
        assertThat(faultReport.results())
                .extracting(PlaythroughScenarioResult::scenarioId, PlaythroughScenarioResult::outcome)
                .containsExactly(
                        tuple("alpha-pass", ExecutionOutcome.VICTORY),
                        tuple("beta-fault", ExecutionOutcome.FAULTED),
                        tuple("gamma-pass", ExecutionOutcome.VICTORY));
    }

    private static PlaythroughScenario createNaturalSurveySeedScenario(int index, long seedValue) {
        String id = String.format("multi-seed-survey-%02d", index);
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return id;
            }

            @Override
            public String description() {
                return "Natural satellite research, deploy, Info 10 survey completion, and redacted JSONL inspect for seed "
                        + seedValue;
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return PlaythroughMediaMode.SYNTHETIC;
            }

            @Override
            public long seed() {
                return seedValue;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws Exception {
                int steps = 0;
                NewGameSeed stocked =
                        CampaignPlaythroughStages.loadSeedWithStockedHome(context.catalogue(), 120_000, STOCKED_ORES);
                var ctx = new PlaythroughScenarioContext(
                        context.catalogue(),
                        stocked,
                        context.scenarioWorkDir(),
                        context.saveDir(),
                        context.mediaBinding());
                var storage = new InMemorySaveStorage();
                PlaySession session = ctx.createSyntheticSession(ImprovementSelections.allOff(), seedValue, storage);

                CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);
                steps += 3;
                steps += CampaignPlaythroughStages.hireCandidate(session, "thomas-dempsey");
                steps += CampaignPlaythroughStages.startResearch(session, "satellite");
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        30,
                        a -> CampaignPlaythroughStages.findResearch(a, "satellite")
                                                .knowledge()
                                        == ResearchKnowledge.DONE
                                && a.pendingNotice() instanceof PendingNoticeView.None,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        new ArrayList<>());
                steps += CampaignPlaythroughStages.orderManufacturing(session, "satellite", 1);
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        12,
                        a -> a.economy().homeItemStock().getOrDefault("satellite", 0) >= 1
                                && a.pendingNotice() instanceof PendingNoticeView.None,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        new ArrayList<>());
                steps += CampaignPlaythroughStages.deploySatellite(session, "amnesty.p5.m1");
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        200,
                        a -> CampaignPlaythroughStages.findKnownBody(a, "amnesty.p5.m1")
                                                .infoLevel()
                                        >= 10
                                && a.pendingNotice() instanceof PendingNoticeView.None,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        new ArrayList<>());

                List<ParsedJsonObject> inspected =
                        CampaignPlaythroughStages.runJsonl(session, "{\"command\":\"inspect\"}\n");
                steps++;
                assertThat(inspected).hasSize(1);
                String rawJson = inspected.getFirst().toString();
                assertThat(rawJson)
                        .doesNotContain("amnesty.p7")
                        .doesNotContain("phoenix.p1")
                        .doesNotContain("randomState");

                return PlaythroughScenarioResult.verifiedVictory(this, steps, 0, "Survey reached Info 10 cleanly");
            }
        };
    }

    private static PlaythroughScenario createConcurrentWorkerWorkloadScenario(String id, long seedValue) {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return id;
            }

            @Override
            public String description() {
                return "Concurrent worker scenario exercising ephemeral saves and HeadlessCommandRunner JSONL";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return PlaythroughMediaMode.SYNTHETIC;
            }

            @Override
            public long seed() {
                return seedValue;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws Exception {
                var storage = new InMemorySaveStorage();
                PlaySession session =
                        context.createSyntheticSession(ImprovementSelections.allOff(), seedValue, storage);
                String jsonl = """
                        {"command":"openNewGameSetup"}
                        {"command":"advanceFromNewGameSetup"}
                        {"command":"selectHero","hero":"hero-1"}
                        {"command":"openPersonnel"}
                        {"command":"hireCandidate","candidateId":"thomas-dempsey"}
                        {"command":"returnToCommandRoom"}
                        {"command":"openResearch"}
                        {"command":"toggleResearch","inventionId":"miner-droid"}
                        {"command":"returnToCommandRoom"}
                        {"command":"boostClock","gesture":"LEFT_RELEASED"}
                        {"command":"advanceHours","phase":"WAITING","hours":1,"opportunities":4}
                        {"command":"inspect"}
                        """;
                List<ParsedJsonObject> responses = CampaignPlaythroughStages.runJsonl(session, jsonl);
                assertThat(responses).hasSize(12);
                CampaignView.Active beforeSave = CampaignPlaythroughStages.activeCampaign(session);
                assertThat(CampaignPlaythroughStages.findResearch(beforeSave, "miner-droid")
                                .remainingWork())
                        .isLessThan(10_000);

                SaveCheckpoint.on(session, storage, context, id + "-checkpoint")
                        .slot(1)
                        .improvements(ImprovementSelections.allOff())
                        .mediaRecipe(MediaManifestLoader.loadDefault())
                        .boundary(loaded -> assertThat(loaded)
                                .usingRecursiveComparison()
                                .ignoringFields(
                                        "lastCommandElapsedHours",
                                        "economy.research.commandRoomHologramCue",
                                        "economy.research.commandRoomHologramVecOrdinal")
                                .isEqualTo(beforeSave))
                        .verify();

                return PlaythroughScenarioResult.verifiedVictory(this, 12, 1, "Concurrent worker workload verified");
            }
        };
    }

    private static PlaythroughScenario dualEditionHeadlessParityScenario() {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "dual-edition-headless-parity";
            }

            @Override
            public String description() {
                return "Floppy vs Official English CD SAVE/INIT parity, identical progression, and cross-edition Save/Load interoperability";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return PlaythroughMediaMode.DUAL_EDITION;
            }

            @Override
            public long seed() {
                return 808L;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws Exception {
                var dualBinding = (PlaythroughScenarioContext.MediaBinding.DualDirectories) context.mediaBinding();
                int steps = 0;
                Path floppyDir = dualBinding.floppyRoot();
                Path cdDir = dualBinding.englishCdRoot();

                var floppyStorage = new InMemorySaveStorage();
                var cdStorage = new InMemorySaveStorage();

                PlaySession floppy = context.createMediaSessionForRoot(
                        floppyDir,
                        ImprovementSelections.allOff(),
                        MediaManifestLoader.loadDefault(),
                        seed(),
                        floppyStorage,
                        () -> seed());
                PlaySession englishCd = context.createMediaSessionForRoot(
                        cdDir,
                        ImprovementSelections.allOff(),
                        MediaManifestLoader.loadDefault(),
                        seed(),
                        cdStorage,
                        () -> seed());

                CampaignPlaythroughStages.startNewCampaign(floppy, HeroId.HERO_ONE);
                CampaignPlaythroughStages.startNewCampaign(englishCd, HeroId.HERO_ONE);
                steps += 6;

                assertThat(CampaignPlaythroughStages.activeCampaign(floppy))
                        .usingRecursiveComparison()
                        .ignoringFields(
                                "campaignId",
                                "lastCommandElapsedHours",
                                "economy.research.commandRoomHologramCue",
                                "economy.research.commandRoomHologramVecOrdinal")
                        .isEqualTo(CampaignPlaythroughStages.activeCampaign(englishCd));
                assertThat(CampaignPlaythroughStages.activeCampaign(floppy).facilityCount())
                        .isEqualTo(23);

                steps += CampaignPlaythroughStages.hireCandidate(floppy, "thomas-dempsey");
                steps += CampaignPlaythroughStages.hireCandidate(englishCd, "thomas-dempsey");
                steps += CampaignPlaythroughStages.startResearch(floppy, "satellite");
                steps += CampaignPlaythroughStages.startResearch(englishCd, "satellite");

                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        floppy,
                        25,
                        a -> CampaignPlaythroughStages.findResearch(a, "satellite")
                                                .knowledge()
                                        == ResearchKnowledge.DONE
                                && a.pendingNotice() instanceof PendingNoticeView.None,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        new ArrayList<>());
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        englishCd,
                        25,
                        a -> CampaignPlaythroughStages.findResearch(a, "satellite")
                                                .knowledge()
                                        == ResearchKnowledge.DONE
                                && a.pendingNotice() instanceof PendingNoticeView.None,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        new ArrayList<>());

                CampaignView.Active floppyState = CampaignPlaythroughStages.activeCampaign(floppy);
                CampaignView.Active cdState = CampaignPlaythroughStages.activeCampaign(englishCd);
                assertThat(floppyState)
                        .usingRecursiveComparison()
                        .ignoringFields(
                                "campaignId",
                                "lastCommandElapsedHours",
                                "economy.research.commandRoomHologramCue",
                                "economy.research.commandRoomHologramVecOrdinal")
                        .isEqualTo(cdState);

                // Cross-edition Save/Load interoperability: save under Floppy -> load under English CD and vice versa.
                CampaignPlaythroughStages.apply(floppy, new GameCommand.OpenCampaignDisk());
                CampaignPlaythroughStages.apply(floppy, new GameCommand.RequestSave(1, "floppy-xload"));
                CampaignPlaythroughStages.apply(englishCd, new GameCommand.OpenCampaignDisk());
                CampaignPlaythroughStages.apply(englishCd, new GameCommand.RequestSave(2, "cd-xload"));

                PlaySession cdLoadedFromFloppy = context.createMediaSessionForRoot(
                        cdDir,
                        ImprovementSelections.allOff(),
                        MediaManifestLoader.loadDefault(),
                        901L,
                        floppyStorage,
                        () -> seed());
                CampaignPlaythroughStages.apply(cdLoadedFromFloppy, new GameCommand.OpenEntryDisk());
                CampaignPlaythroughStages.apply(
                        cdLoadedFromFloppy, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)));
                assertThat(CampaignPlaythroughStages.activeCampaign(cdLoadedFromFloppy))
                        .usingRecursiveComparison()
                        .ignoringFields(
                                "lastCommandElapsedHours",
                                "economy.research.commandRoomHologramCue",
                                "economy.research.commandRoomHologramVecOrdinal")
                        .isEqualTo(floppyState);

                PlaySession floppyLoadedFromCd = context.createMediaSessionForRoot(
                        floppyDir,
                        ImprovementSelections.allOff(),
                        MediaManifestLoader.loadDefault(),
                        902L,
                        cdStorage,
                        () -> seed());
                CampaignPlaythroughStages.apply(floppyLoadedFromCd, new GameCommand.OpenEntryDisk());
                CampaignPlaythroughStages.apply(
                        floppyLoadedFromCd, new GameCommand.LoadSave(new SaveSlot.ManualSlot(2)));
                assertThat(CampaignPlaythroughStages.activeCampaign(floppyLoadedFromCd))
                        .usingRecursiveComparison()
                        .ignoringFields(
                                "lastCommandElapsedHours",
                                "economy.research.commandRoomHologramCue",
                                "economy.research.commandRoomHologramVecOrdinal")
                        .isEqualTo(cdState);
                steps += 8;

                return PlaythroughScenarioResult.verifiedVictory(
                        this, steps, 2, "Dual-edition parity & cross-load verified");
            }
        };
    }

    private static PlaythroughScenario rollingAutosaveAndQuickSaveLifecycleScenario() {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "rolling-autosave-and-quicksave-lifecycle";
            }

            @Override
            public String description() {
                return "7-midnight rolling autosave, QuickSave reset, AUTOSAVE gating, and ENTRY_DISK / CAMPAIGN_DISK reload parity";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return PlaythroughMediaMode.SYNTHETIC;
            }

            @Override
            public long seed() {
                return 24L;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws Exception {
                int steps = 0;

                // 1. AUTOSAVE disabled rejects QuickSave and leaves rolling file absent across 7 midnights.
                FileSaveStorage disabledStorage = context.createIsolatedSaveStorage("autosave-off");
                PlaySession disabledSession =
                        context.createSyntheticSession(ImprovementSelections.allOff(), seed(), disabledStorage);
                CampaignPlaythroughStages.startNewCampaign(disabledSession, HeroId.HERO_ONE);
                steps += 3;
                CommandOutcome rejectedQuick =
                        CampaignPlaythroughStages.submitRaw(disabledSession, new GameCommand.QuickSave());
                assertThat(rejectedQuick.status()).isEqualTo(CommandStatus.REJECTED);
                assertThat(rejectedQuick.reason()).isEqualTo(RejectionReason.WRONG_PHASE);
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        disabledSession,
                        1 + 6 * 24,
                        a -> a.elapsedHours() >= 1 + 6 * 24,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        new ArrayList<>());
                assertThat(context.saveDir().resolve("autosave-off").resolve("autosave.json"))
                        .doesNotExist();

                // 2. AUTOSAVE enabled writes rolling autosave at 7th midnight (Phase.HELD -> HOUR_READY).
                var storage = new InMemorySaveStorage();
                ImprovementSelections autosaveOn =
                        ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true);
                PlaySession session = context.createSyntheticSession(autosaveOn, seed(), storage);
                CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);
                steps += 3;
                int hoursThroughSeventhMidnight = 1 + 6 * 24;
                for (int hour = 0; hour < hoursThroughSeventhMidnight; hour++) {
                    CampaignPlaythroughStages.apply(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
                    CampaignPlaythroughStages.apply(session, new GameCommand.AdvanceOpportunity(Phase.HELD));
                    steps += 2;
                    for (int n = 0;
                            n < 32
                                    && !(CampaignPlaythroughStages.activeCampaign(session)
                                                    .pendingNotice()
                                            instanceof PendingNoticeView.None);
                            n++) {
                        CampaignPlaythroughStages.acknowledgeNotice(
                                session,
                                CampaignPlaythroughStages.activeCampaign(session)
                                        .pendingNotice(),
                                (_, _) -> Decision.ACKNOWLEDGE);
                        steps++;
                    }
                }
                CampaignView.Active atSeventhMidnight = CampaignPlaythroughStages.activeCampaign(session);
                SaveSlotSummary rollingSummary =
                        storage.listSummaries(context.catalogue()).getLast();
                assertThat(rollingSummary)
                        .isInstanceOfSatisfying(
                                SaveSlotSummary.Occupied.class,
                                occ -> assertThat(occ.kind()).isEqualTo(SaveKind.AUTOSAVE));

                // Reload rolling autosave from ENTRY_DISK with matched entropy and verify owed-hour continuation.
                PlaySession entryLoaded = context.createSyntheticLoadSession(901L, storage, () -> 24L);
                CampaignPlaythroughStages.apply(entryLoaded, new GameCommand.OpenEntryDisk());
                CampaignPlaythroughStages.apply(entryLoaded, new GameCommand.LoadSave(new SaveSlot.RollingSlot()));
                assertThat(CampaignPlaythroughStages.activeCampaign(entryLoaded).owedHourPending())
                        .isTrue();
                assertThat(entryLoaded.campaignDiagnostics().orElseThrow().gameplayDraws())
                        .isZero();
                CampaignPlaythroughStages.apply(entryLoaded, new GameCommand.AdvanceOpportunity(Phase.WAITING));
                assertThat(CampaignPlaythroughStages.activeCampaign(entryLoaded).owedHourPending())
                        .isFalse();
                assertThat(CampaignPlaythroughStages.activeCampaign(entryLoaded).date())
                        .isEqualTo(atSeventhMidnight.date());

                // Trigger QuickSave on settled waiting state -> replaces rolling slot as SaveKind.QUICK_SAVE.
                CampaignPlaythroughStages.apply(entryLoaded, new GameCommand.QuickSave());
                SaveSlotSummary quickSummary =
                        storage.listSummaries(context.catalogue()).getLast();
                assertThat(quickSummary)
                        .isInstanceOfSatisfying(
                                SaveSlotSummary.Occupied.class,
                                occ -> assertThat(occ.kind()).isEqualTo(SaveKind.QUICK_SAVE));

                // Reload QUICK_SAVE from CAMPAIGN_DISK and confirm state parity.
                CampaignView.Active beforeCampaignLoad = CampaignPlaythroughStages.activeCampaign(entryLoaded);
                CampaignPlaythroughStages.apply(entryLoaded, new GameCommand.OpenCampaignDisk());
                CampaignPlaythroughStages.apply(entryLoaded, new GameCommand.LoadSave(new SaveSlot.RollingSlot()));
                steps += 6;
                assertThat(CampaignPlaythroughStages.activeCampaign(entryLoaded))
                        .usingRecursiveComparison()
                        .ignoringFields(
                                "lastCommandElapsedHours",
                                "economy.research.commandRoomHologramCue",
                                "economy.research.commandRoomHologramVecOrdinal")
                        .isEqualTo(beforeCampaignLoad);

                return PlaythroughScenarioResult.verifiedVictory(
                        this, steps, 2, "Rolling autosave & QuickSave verified");
            }
        };
    }

    private static PlaythroughScenario homeColonyEconomyCivilAndMinerDroidScenario() {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "home-colony-economy-civil-and-miner-droid";
            }

            @Override
            public String description() {
                return "Paid hiring, building/demolition, Miner Droid 0-RNG deploy, IEEE-754 morale/treasury Save/Load parity, UNIVERSITY_COURSES gating, and Space Local deal";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return PlaythroughMediaMode.SYNTHETIC;
            }

            @Override
            public long seed() {
                return 4_242L;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws Exception {
                int steps = 0;

                // 1. UNIVERSITY_COURSES ON rejects course without finished powered university & consumes 0 RNG.
                var univStorage = new InMemorySaveStorage();
                PlaySession univSession = context.createSyntheticSession(
                        ImprovementSelections.allOff().with(Improvement.UNIVERSITY_COURSES, true), seed(), univStorage);
                CampaignPlaythroughStages.startNewCampaign(univSession, HeroId.HERO_ONE);
                CampaignPlaythroughStages.apply(univSession, new GameCommand.OpenPersonnel());
                CampaignPlaythroughStages.apply(univSession, new GameCommand.HireCandidate("arwen-nielson"));
                steps += 5;
                long drawsBeforeQuote =
                        univSession.campaignDiagnostics().orElseThrow().gameplayDraws();
                CommandOutcome rejectedCourse = CampaignPlaythroughStages.submitRaw(
                        univSession, new GameCommand.RequestCourseQuote(StaffRole.BUILDER, 0));
                assertThat(rejectedCourse.status()).isEqualTo(CommandStatus.REJECTED);
                assertThat(univSession.campaignDiagnostics().orElseThrow().gameplayDraws())
                        .isEqualTo(drawsBeforeQuote);

                // 2. UNIVERSITY_COURSES OFF session: hiring, unaffordable refusal, mine build + Miner Droid deploy,
                // demolition, tax/morale IEEE-754 bits, and Space Local deferred save.
                var storage = new InMemorySaveStorage();
                PlaySession session = context.createSyntheticSession(ImprovementSelections.allOff(), seed(), storage);
                CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenPersonnel());
                CampaignPlaythroughStages.apply(session, new GameCommand.HireCandidate("william-forbs"));
                CommandOutcome unaffordable =
                        CampaignPlaythroughStages.submitRaw(session, new GameCommand.HireCandidate("klaatoo"));
                assertThat(unaffordable.status()).isEqualTo(CommandStatus.REJECTED);
                assertThat(unaffordable.projection().health()).isEqualTo(SessionHealth.HEALTHY);
                CampaignPlaythroughStages.apply(session, new GameCommand.ReturnToCommandRoom());
                steps += 6;

                CampaignView.Active preDeploy = CampaignPlaythroughStages.activeCampaign(session);
                int initialDroids =
                        preDeploy.economy().body("amnesty.p5").orElseThrow().deployedDroids();
                int initialStock = preDeploy.economy().homeItemStock().getOrDefault("miner-droid", 0);
                assertThat(initialStock).isEqualTo(1);

                CampaignPlaythroughStages.apply(session, new GameCommand.OpenColonySurface());
                assertThat(CampaignPlaythroughStages.submitRaw(session, new GameCommand.DeployMinerDroid("amnesty.p5"))
                                .status())
                        .isEqualTo(CommandStatus.REJECTED);

                CampaignPlaythroughStages.apply(
                        session, new GameCommand.PlaceFacility("mine", "amnesty.p5", 1, 15, false));
                CampaignPlaythroughStages.apply(
                        session, new GameCommand.PlaceFacility("mine", "amnesty.p5", 5, 15, false));
                CampaignPlaythroughStages.apply(
                        session, new GameCommand.PlaceFacility("mine", "amnesty.p5", 9, 15, false));
                steps += 4;

                long drawsBeforeDroid =
                        session.campaignDiagnostics().orElseThrow().gameplayDraws();
                CampaignPlaythroughStages.apply(session, new GameCommand.DeployMinerDroid("amnesty.p5"));
                steps++;
                assertThat(session.campaignDiagnostics().orElseThrow().gameplayDraws())
                        .isEqualTo(drawsBeforeDroid);
                BodyEconomyView afterDroid = CampaignPlaythroughStages.activeCampaign(session)
                        .economy()
                        .body("amnesty.p5")
                        .orElseThrow();
                assertThat(afterDroid.deployedDroids()).isEqualTo(initialDroids + 1);
                assertThat(CampaignPlaythroughStages.activeCampaign(session)
                                .economy()
                                .homeItemStock()
                                .getOrDefault("miner-droid", 0))
                        .isEqualTo(initialStock - 1);

                // Place & demolish an unstarted facility safely (command-centre cannot be demolished).
                String commandCentreId =
                        CampaignPlaythroughStages.activeCampaign(session).economy().facilities().stream()
                                .filter(f -> "command-centre".equals(f.typeId()))
                                .findFirst()
                                .orElseThrow()
                                .facilityId();
                assertThat(CampaignPlaythroughStages.submitRaw(
                                        session, new GameCommand.DemolishFacility(commandCentreId, "amnesty.p5"))
                                .status())
                        .isEqualTo(CommandStatus.REJECTED);
                CampaignPlaythroughStages.apply(
                        session, new GameCommand.PlaceFacility("housing", "amnesty.p5", 1, 20, false));
                String unfinishedHousingId =
                        CampaignPlaythroughStages.activeCampaign(session).economy().facilities().stream()
                                .filter(f -> "housing".equals(f.typeId()) && f.column() == 1 && f.row() == 20)
                                .findFirst()
                                .orElseThrow()
                                .facilityId();
                assertThat(CampaignPlaythroughStages.submitRaw(
                                        session, new GameCommand.DemolishFacility(unfinishedHousingId, "amnesty.p5"))
                                .status())
                        .isEqualTo(CommandStatus.REJECTED);
                int facilityCountAfterPlace = CampaignPlaythroughStages.activeCampaign(session)
                        .economy()
                        .facilities()
                        .size();
                String finishedFacilityId =
                        CampaignPlaythroughStages.activeCampaign(session).economy().facilities().stream()
                                .filter(f -> !"command-centre".equals(f.typeId()) && f.remainingWork() == 0)
                                .findFirst()
                                .orElseThrow()
                                .facilityId();
                CampaignPlaythroughStages.apply(
                        session, new GameCommand.DemolishFacility(finishedFacilityId, "amnesty.p5"));
                assertThat(CampaignPlaythroughStages.activeCampaign(session)
                                .economy()
                                .facilities())
                        .hasSize(facilityCountAfterPlace - 1);

                // Set colony tax and advance across midnight -> verify exact treasuryCarry & IEEE-754 morale bits.
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenColonyInfo());
                CampaignPlaythroughStages.apply(session, new GameCommand.SetColonyTax("amnesty.p5", 2));
                CampaignPlaythroughStages.apply(session, new GameCommand.ReturnToCommandRoom());
                steps += 5;
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session, 26, a -> a.elapsedHours() >= 26, (_, _) -> Decision.ACKNOWLEDGE, new ArrayList<>());

                CampaignView.Active postMidnight = CampaignPlaythroughStages.activeCampaign(session);
                int carryExpected = postMidnight.economy().treasuryCarry();
                long moraleBitsExpected = Double.doubleToLongBits(
                        postMidnight.economy().body("amnesty.p5").orElseThrow().morale());

                SaveCheckpoint.on(session, storage, context, "economy-ieee754")
                        .slot(1)
                        .improvements(ImprovementSelections.allOff())
                        .mediaRecipe(MediaManifestLoader.loadDefault())
                        .boundary(restored -> {
                            assertThat(restored.economy().treasuryCarry()).isEqualTo(carryExpected);
                            assertThat(Double.doubleToLongBits(restored.economy()
                                            .body("amnesty.p5")
                                            .orElseThrow()
                                            .morale()))
                                    .isEqualTo(moraleBitsExpected);
                        })
                        .matchedContinuation((ref, restored) -> {
                            int targetElapsed = CampaignPlaythroughStages.activeCampaign(ref)
                                            .elapsedHours()
                                    + 6;
                            CampaignPlaythroughStages.advanceHoursUntil(
                                    ref,
                                    8,
                                    a -> a.elapsedHours() >= targetElapsed,
                                    (_, _) -> Decision.ACKNOWLEDGE,
                                    new ArrayList<>());
                            CampaignPlaythroughStages.advanceHoursUntil(
                                    restored,
                                    8,
                                    a -> a.elapsedHours() >= targetElapsed,
                                    (_, _) -> Decision.ACKNOWLEDGE,
                                    new ArrayList<>());
                            assertThat(CampaignPlaythroughStages.activeCampaign(restored))
                                    .usingRecursiveComparison()
                                    .ignoringFields(
                                            "lastCommandElapsedHours",
                                            "economy.research.commandRoomHologramCue",
                                            "economy.research.commandRoomHologramVecOrdinal")
                                    .isEqualTo(CampaignPlaythroughStages.activeCampaign(ref));
                        })
                        .verify();

                // Space Local deal + deferred save flush on AcknowledgeLocalReply.
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenSpaceLocal());
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenLocalActor(LocalActor.BARTENDER));
                CampaignPlaythroughStages.apply(session, new GameCommand.ChooseLocalQuestion(1));
                CommandOutcome deferredLocal =
                        CampaignPlaythroughStages.apply(session, new GameCommand.RequestSave(2, "local-deferred"));
                assertThat(deferredLocal.projection().saveRequestStatus())
                        .isInstanceOf(SaveRequestStatus.Deferred.class);
                CommandOutcome ackedLocal =
                        CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeLocalReply());
                steps += 5;
                assertThat(ackedLocal.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Written.class);

                return PlaythroughScenarioResult.verifiedVictory(
                        this, steps, 1, "Economy, Droid 0-RNG, and IEEE-754 bits verified");
            }
        };
    }

    private static PlaythroughScenario faultContainmentAndMediaRecoveryScenario() {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "fault-containment-corrupt-save-and-media-recovery";
            }

            @Override
            public String description() {
                return "Corrupt/tampered/symlink/unsupported-field save rejections preserve live session health, runtime media recovery restores seamlessly, and SESSION_FAULTED recovers via valid slot";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return PlaythroughMediaMode.SYNTHETIC;
            }

            @Override
            public long seed() {
                return 606L;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws Exception {
                int steps = 0;
                Path saveRoot = context.saveDir().resolve("faults");
                FileSaveStorage storage = context.createIsolatedSaveStorage("faults");
                PlaySession session = context.createSyntheticSession(ImprovementSelections.allOff(), seed(), storage);
                CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);
                steps += 3;
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session, 2, a -> a.elapsedHours() >= 1, (_, _) -> Decision.ACKNOWLEDGE, new ArrayList<>());
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenCampaignDisk());
                CampaignPlaythroughStages.apply(session, new GameCommand.RequestSave(1, "clean-slot1"));
                steps += 2;
                byte[] cleanBytes = Files.readAllBytes(saveRoot.resolve("slot-01.json"));
                String cleanJson = new String(cleanBytes, StandardCharsets.UTF_8);

                // (a) Malformed JSON, (b) SHA-256 tamper, (c) symlink, (d) unsupported envelope field -> all
                // LOAD_FAILED, live session remains HEALTHY.
                Files.writeString(saveRoot.resolve("slot-02.json"), "{not-valid-json");
                long savedCredits = CampaignPlaythroughStages.activeCampaign(session)
                        .resources()
                        .credits();
                String tampered =
                        cleanJson.replace("\"credits\":" + savedCredits, "\"credits\":" + (savedCredits + 777_777L));
                assertThat(tampered).isNotEqualTo(cleanJson);
                Files.writeString(saveRoot.resolve("slot-03.json"), tampered);
                String withUnknownField = CampaignPlaythroughStages.recomputeSaveEnvelopeSha256(
                        cleanJson.replace("\"sha256\":\"", "\"unsupportedField\":true,\"sha256\":\""));
                assertThat(withUnknownField).contains("\"unsupportedField\":true");
                Files.writeString(saveRoot.resolve("slot-04.json"), withUnknownField);
                List<Integer> badSlots = new ArrayList<>(List.of(2, 3, 4));
                try {
                    Files.createSymbolicLink(saveRoot.resolve("slot-05.json"), saveRoot.resolve("slot-01.json"));
                    badSlots.add(5);
                } catch (UnsupportedOperationException | IOException _) {
                    // Symlink creation is skipped cleanly on filesystems that disallow symlinks.
                }

                CampaignView.Active expectedBeforeBadLoads = CampaignPlaythroughStages.activeCampaign(session);
                SessionId expectedSessionId = session.sessionId();
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenCampaignDisk());
                steps++;
                for (int badSlot : badSlots) {
                    CommandOutcome badLoad = CampaignPlaythroughStages.submitRaw(
                            session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(badSlot)));
                    assertThat(badLoad.status()).as("bad slot %d", badSlot).isEqualTo(CommandStatus.REJECTED);
                    assertThat(badLoad.reason()).isEqualTo(RejectionReason.LOAD_FAILED);
                    assertThat(badLoad.projection().health()).isEqualTo(SessionHealth.HEALTHY);
                    assertThat(session.sessionId()).isEqualTo(expectedSessionId);
                    assertThat(CampaignPlaythroughStages.activeCampaign(session))
                            .isEqualTo(expectedBeforeBadLoads);
                    steps++;
                }

                // Session fault containment -> commands rejected with SESSION_FAULTED -> LoadSave slot 1 recovers.
                session.latchSessionFault("Injected fault containment probe");
                CommandOutcome faultBlocked =
                        CampaignPlaythroughStages.submitRaw(session, new GameCommand.OpenCampaignDisk());
                assertThat(faultBlocked.status()).isEqualTo(CommandStatus.SESSION_FAULTED);
                assertThat(faultBlocked.projection().health()).isEqualTo(SessionHealth.SESSION_FAULTED);
                CommandOutcome recovered =
                        CampaignPlaythroughStages.apply(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)));
                assertThat(recovered.projection().health()).isEqualTo(SessionHealth.HEALTHY);
                assertThat(session.sessionId()).isNotEqualTo(expectedSessionId);
                steps += 2;

                // Temp copied media removal & RetryMedia / SelectMediaDirectory recovery (when Floppy is present).
                if (MediaEditionSupport.isAvailable(PlaythroughMediaMode.FLOPPY)) {
                    Path mediaSrc = MediaEditionSupport.resolveFloppyDir();
                    AdmittedMediaSet admittedSrc = ((MediaAdmissionResult.Admitted)
                                    MediaAdmission.admit(mediaSrc, MediaManifestLoader.loadDefault()))
                            .mediaSet();
                    Path copyA = context.scenarioWorkDir().resolve("media-copy-a");
                    Path copyB = context.scenarioWorkDir().resolve("media-copy-b");
                    for (AdmittedMember member :
                            admittedSrc.membersByCanonicalPath().values()) {
                        byte[] bytes = MediaAdmission.readVerifiedBytes(admittedSrc, member);
                        Path outA = copyA.resolve(member.canonicalRelativePath());
                        Path outB = copyB.resolve(member.canonicalRelativePath());
                        Files.createDirectories(outA.getParent());
                        Files.createDirectories(outB.getParent());
                        Files.write(outA, bytes);
                        Files.write(outB, bytes);
                    }

                    PlaythroughScenarioContext copyCtx = new PlaythroughScenarioContext(
                            context.catalogue(),
                            context.seed(),
                            context.scenarioWorkDir(),
                            context.saveDir(),
                            new PlaythroughScenarioContext.MediaBinding.AdmittedDirectory(
                                    copyA, PlaythroughMediaMode.FLOPPY));
                    PlaySession mediaSession = copyCtx.createMediaSession(
                            ImprovementSelections.allOff(),
                            MediaManifestLoader.loadDefault(),
                            607L,
                            new InMemorySaveStorage(),
                            () -> 607L);
                    CampaignPlaythroughStages.startNewCampaign(mediaSession, HeroId.HERO_ONE);
                    steps += 3;

                    AdmittedMediaSet liveBinding =
                            mediaSession.admittedMediaSet().orElseThrow();
                    AdmittedMember targetMember = liveBinding
                            .findMember("GRAFIKA/MAIN.PIC")
                            .orElseGet(() -> liveBinding
                                    .membersByCanonicalPath()
                                    .values()
                                    .iterator()
                                    .next());
                    Path removedFile = copyA.resolve(targetMember.canonicalRelativePath());
                    byte[] savedFileBytes = Files.readAllBytes(removedFile);
                    Files.delete(removedFile);
                    assertThat(MediaAdmission.readVerifiedBytes(liveBinding, targetMember))
                            .hasSize((int) targetMember.sizeBytes());
                    // A decoder failure remains recoverable independently of source availability.
                    var ex = new MediaRejection(
                            MediaRejectionReason.MEMBER_FORMAT_INVALID,
                            targetMember.role(),
                            targetMember.canonicalRelativePath(),
                            liveBinding.recipeId(),
                            liveBinding.recipeRevision(),
                            "Invalid decoded member");
                    mediaSession.reportMediaFailure(liveBinding, ex);
                    assertThat(mediaSession.gateway().readProjection().activeScreen())
                            .isEqualTo(NavigationScreen.MEDIA_BOOTSTRAP);
                    assertThat(CampaignPlaythroughStages.submitRaw(
                                            mediaSession, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED))
                                    .status())
                            .isEqualTo(CommandStatus.REJECTED);

                    Files.write(removedFile, savedFileBytes);
                    CampaignPlaythroughStages.apply(mediaSession, new GameCommand.RetryMedia());
                    assertThat(mediaSession.gateway().readProjection().activeScreen())
                            .isEqualTo(NavigationScreen.COMMAND_ROOM);

                    AdmittedMediaSet postRetryBinding =
                            mediaSession.admittedMediaSet().orElseThrow();
                    AdmittedMember postRetryMember = postRetryBinding
                            .findMember(targetMember.canonicalRelativePath())
                            .orElseThrow();
                    Files.delete(removedFile);
                    assertThat(MediaAdmission.readVerifiedBytes(postRetryBinding, postRetryMember))
                            .hasSize((int) postRetryMember.sizeBytes());
                    // A decoder failure remains recoverable independently of source availability.
                    var exSecond = new MediaRejection(
                            MediaRejectionReason.MEMBER_FORMAT_INVALID,
                            postRetryMember.role(),
                            postRetryMember.canonicalRelativePath(),
                            postRetryBinding.recipeId(),
                            postRetryBinding.recipeRevision(),
                            "Invalid decoded member");
                    mediaSession.reportMediaFailure(postRetryBinding, exSecond);
                    assertThat(mediaSession.gateway().readProjection().activeScreen())
                            .isEqualTo(NavigationScreen.MEDIA_BOOTSTRAP);
                    CampaignPlaythroughStages.apply(mediaSession, new GameCommand.SelectMediaDirectory(copyB));
                    assertThat(mediaSession.gateway().readProjection().activeScreen())
                            .isEqualTo(NavigationScreen.COMMAND_ROOM);
                    steps += 3;
                }

                return PlaythroughScenarioResult.verifiedVictory(
                        this, steps, 1, "Fault containment & recovery verified");
            }
        };
    }

    private static PlaythroughScenario crossScreenAndDeferredSaveBoundariesScenario() {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "cross-screen-state-and-deferred-save-boundaries";
            }

            @Override
            public String description() {
                return "Full 11-screen cycle, RequestSave deferral/auto-flush across all blocking boundaries, CancelSave, and selectedBodyId preservation";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return PlaythroughMediaMode.SYNTHETIC;
            }

            @Override
            public long seed() {
                return 707L;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws Exception {
                int steps = 0;
                NewGameSeed stocked =
                        CampaignPlaythroughStages.loadSeedWithStockedHome(context.catalogue(), 120_000, STOCKED_ORES);
                var ctx = new PlaythroughScenarioContext(
                        context.catalogue(),
                        stocked,
                        context.scenarioWorkDir(),
                        context.saveDir(),
                        context.mediaBinding());
                var storage = new InMemorySaveStorage();
                PlaySession session = ctx.createSyntheticSession(
                        ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true), seed(), storage);

                CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);
                steps += 3;

                // Traverse all 11 campaign navigation screens cleanly.
                List<GameCommand> openCycle = List.of(
                        new GameCommand.OpenPersonnel(),
                        new GameCommand.OpenColonySurface(),
                        new GameCommand.OpenColonyInfo(),
                        new GameCommand.OpenSpaceLocal(),
                        new GameCommand.OpenResearch(),
                        new GameCommand.OpenInfoBuy(),
                        new GameCommand.OpenStarMap(),
                        new GameCommand.OpenShipInfo(),
                        new GameCommand.OpenMessagesLog(),
                        new GameCommand.OpenCampaignDisk(),
                        new GameCommand.ReturnToCommandRoom());
                for (GameCommand nav : openCycle) {
                    CampaignPlaythroughStages.apply(session, nav);
                    steps++;
                }
                assertThat(session.gateway().readProjection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

                // SelectBody("amnesty.p5.m1") preserved across screens and Save/Load.
                CampaignPlaythroughStages.apply(session, new GameCommand.SelectBody("amnesty.p5.m1"));
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenColonyInfo());
                assertThat(CampaignPlaythroughStages.activeCampaign(session)
                                .economy()
                                .selectedBodyId())
                        .isEqualTo("amnesty.p5.m1");
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenCampaignDisk());
                CampaignPlaythroughStages.apply(session, new GameCommand.RequestSave(1, "selected-body"));
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenCampaignDisk());
                CampaignPlaythroughStages.apply(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)));
                assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
                assertThat(CampaignPlaythroughStages.activeCampaign(session)
                                .economy()
                                .selectedBodyId())
                        .isEqualTo("amnesty.p5.m1");
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenColonyInfo());
                assertThat(CampaignPlaythroughStages.activeCampaign(session)
                                .economy()
                                .selectedBodyId())
                        .isEqualTo("amnesty.p5.m1");
                CampaignPlaythroughStages.apply(session, new GameCommand.ReturnToCommandRoom());
                steps += 8;

                // Boundary 1: IdeaReady deferred save -> CancelSave -> RequestSave again -> AcknowledgeNotice flushes.
                PlaySession ideaSession = PlaySession.forPositionedNoticeTesting(
                        context.catalogue(),
                        stocked,
                        ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true),
                        seed(),
                        context.createIsolatedSaveStorage("idea-boundary"));
                CampaignPlaythroughStages.startNewCampaign(ideaSession, HeroId.HERO_ONE);
                steps += 3;
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        ideaSession,
                        4,
                        a -> a.pendingNotice() instanceof PendingNoticeView.IdeaReady,
                        (n, _) -> n instanceof PendingNoticeView.IdeaReady
                                ? Decision.STOP_AT_NOTICE
                                : Decision.ACKNOWLEDGE,
                        new ArrayList<>());
                String ideaId = ((PendingNoticeView.IdeaReady) CampaignPlaythroughStages.activeCampaign(ideaSession)
                                .pendingNotice())
                        .noticeId();
                CommandOutcome defIdea =
                        CampaignPlaythroughStages.apply(ideaSession, new GameCommand.RequestSave(2, "idea-defer"));
                assertThat(defIdea.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);
                CommandOutcome cancelledIdea =
                        CampaignPlaythroughStages.apply(ideaSession, new GameCommand.CancelSave("idea-defer"));
                assertThat(cancelledIdea.projection().saveRequestStatus())
                        .isInstanceOf(SaveRequestStatus.Cancelled.class);
                assertThat(context.saveDir().resolve("idea-boundary").resolve("slot-02.json"))
                        .doesNotExist();
                CampaignPlaythroughStages.apply(ideaSession, new GameCommand.RequestSave(2, "idea-flush"));
                CommandOutcome flushedIdea =
                        CampaignPlaythroughStages.apply(ideaSession, new GameCommand.AcknowledgeNotice(ideaId));
                steps += 4;
                assertThat(flushedIdea.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Written.class);
                assertThat(context.saveDir().resolve("idea-boundary").resolve("slot-02.json"))
                        .exists();

                // Boundary 2: Open Manufacturing Editor -> RequestSave defers -> CancelManufacturingOrder flushes.
                steps += CampaignPlaythroughStages.hireCandidate(session, "thomas-dempsey");
                steps += CampaignPlaythroughStages.startResearch(session, "satellite");
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        20,
                        a -> CampaignPlaythroughStages.findResearch(a, "satellite")
                                                .knowledge()
                                        == ResearchKnowledge.DONE
                                && a.pendingNotice() instanceof PendingNoticeView.None,
                        (_, _) -> Decision.ACKNOWLEDGE,
                        new ArrayList<>());
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenInfoBuy());
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenManufacturingEditor("satellite"));
                assertThat(CampaignPlaythroughStages.apply(session, new GameCommand.RequestSave(3, "editor-defer"))
                                .projection()
                                .saveRequestStatus())
                        .isInstanceOf(SaveRequestStatus.Deferred.class);
                assertThat(CampaignPlaythroughStages.apply(session, new GameCommand.CancelManufacturingOrder())
                                .projection()
                                .saveRequestStatus())
                        .isInstanceOf(SaveRequestStatus.Written.class);
                CampaignPlaythroughStages.apply(session, new GameCommand.ReturnToCommandRoom());
                steps += 5;

                // Boundary 3: Locked Space Local reply -> RequestSave defers -> AcknowledgeLocalReply flushes.
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenSpaceLocal());
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenLocalActor(LocalActor.BARTENDER));
                CampaignPlaythroughStages.apply(session, new GameCommand.ChooseLocalQuestion(1));
                assertThat(CampaignPlaythroughStages.apply(session, new GameCommand.RequestSave(4, "local-defer"))
                                .projection()
                                .saveRequestStatus())
                        .isInstanceOf(SaveRequestStatus.Deferred.class);
                assertThat(CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeLocalReply())
                                .projection()
                                .saveRequestStatus())
                        .isInstanceOf(SaveRequestStatus.Written.class);
                CampaignPlaythroughStages.apply(session, new GameCommand.CloseLocalDialogue());
                CampaignPlaythroughStages.apply(session, new GameCommand.ReturnToCommandRoom());
                steps += 7;

                // Boundary 4: OwedHourPending -> RequestSave defers -> AdvanceOpportunity(WAITING) flushes.
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        session,
                        200,
                        _ -> session.saveSlotSummaries().stream()
                                .anyMatch(summary -> summary instanceof SaveSlotSummary.Occupied
                                        && summary.slot() instanceof SaveSlot.RollingSlot),
                        (_, _) -> Decision.ACKNOWLEDGE,
                        new ArrayList<>());
                CampaignPlaythroughStages.apply(session, new GameCommand.OpenCampaignDisk());
                CampaignPlaythroughStages.apply(session, new GameCommand.LoadSave(new SaveSlot.RollingSlot()));
                assertThat(CampaignPlaythroughStages.activeCampaign(session).owedHourPending())
                        .isTrue();
                assertThat(CampaignPlaythroughStages.apply(session, new GameCommand.RequestSave(7, "owed-defer"))
                                .projection()
                                .saveRequestStatus())
                        .isInstanceOf(SaveRequestStatus.Deferred.class);
                assertThat(CampaignPlaythroughStages.apply(session, new GameCommand.AdvanceOpportunity(Phase.WAITING))
                                .projection()
                                .saveRequestStatus())
                        .isInstanceOf(SaveRequestStatus.Written.class);
                steps += 4;

                // Boundary 5: DiscoveryPrompt naming -> RequestSave defers -> AcknowledgeDiscoveryNaming flushes (seed
                // 59L).
                PlaySession discSession =
                        context.createSyntheticSession(ImprovementSelections.allOff(), 59L, new InMemorySaveStorage());
                CampaignPlaythroughStages.startNewCampaign(discSession, HeroId.HERO_ONE);
                steps += 3;
                steps += CampaignPlaythroughStages.advanceHoursUntil(
                        discSession,
                        7_000,
                        a -> a.pendingNotice() instanceof PendingNoticeView.DiscoveryPrompt,
                        (n, _) -> n instanceof PendingNoticeView.DiscoveryPrompt
                                ? Decision.STOP_AT_NOTICE
                                : Decision.ACKNOWLEDGE,
                        new ArrayList<>());
                PendingNoticeView.DiscoveryPrompt prompt = (PendingNoticeView.DiscoveryPrompt)
                        CampaignPlaythroughStages.activeCampaign(discSession).pendingNotice();
                assertThat(CampaignPlaythroughStages.apply(discSession, new GameCommand.RequestSave(1, "disc-defer"))
                                .projection()
                                .saveRequestStatus())
                        .isInstanceOf(SaveRequestStatus.Deferred.class);
                assertThat(CampaignPlaythroughStages.apply(
                                        discSession,
                                        new GameCommand.AcknowledgeDiscoveryNaming(
                                                prompt.noticeId(), "DiscoveryOutpost"))
                                .projection()
                                .saveRequestStatus())
                        .isInstanceOf(SaveRequestStatus.Written.class);
                steps += 2;

                return PlaythroughScenarioResult.verifiedVictory(
                        this, steps, 1, "All 11 screens & 5 deferred save boundaries verified");
            }
        };
    }

    private static PlaythroughScenario subprocessCliScenario(
            String scenarioId, PlaythroughMediaMode mediaMode, long scenarioSeed) {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return scenarioId;
            }

            @Override
            public String description() {
                return "Real JVM subprocess running HeadlessCommandRunner over stdin/stdout pipes for " + mediaMode;
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return mediaMode;
            }

            @Override
            public long seed() {
                return scenarioSeed;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) throws Exception {
                var binding = (PlaythroughScenarioContext.MediaBinding.AdmittedDirectory) context.mediaBinding();
                Path mediaDir = binding.root();
                Path saveDir = context.saveDir();
                Path stderrFile = context.scenarioWorkDir().resolve("cli-stderr.log");
                Files.createDirectories(saveDir);
                Files.createDirectories(stderrFile.getParent());
                List<String> forbiddenPaths = List.of(mediaDir.toString(), saveDir.toString());

                String javaBin =
                        Path.of(System.getProperty("java.home"), "bin", "java").toString();
                String cp = System.getProperty("openreunion.headlessRuntimeClasspath");
                if (cp == null || cp.isBlank()) {
                    cp = System.getProperty("java.class.path");
                }

                Process process = new ProcessBuilder(
                                javaBin,
                                "-cp",
                                cp,
                                HeadlessCommandRunner.class.getName(),
                                "--media-dir",
                                mediaDir.toString(),
                                "--ephemeral-preferences",
                                "--save-dir",
                                saveDir.toString())
                        .redirectError(stderrFile.toFile())
                        .start();

                int totalSteps = 0;
                String activeSessionId = "";
                long expectedRev = 0L;
                try (ExecutorService readerPool = Executors.newSingleThreadExecutor();
                        var stdin = new BufferedWriter(
                                new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
                        var stdout = new BufferedReader(
                                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                    List<String> setupCommands = List.of(
                            "{\"command\":\"inspect\"}",
                            "{\"command\":\"listSaveSlots\"}",
                            "{\"command\":\"openNewGameSetup\"}",
                            "{\"command\":\"advanceFromNewGameSetup\"}",
                            "{\"command\":\"selectHero\",\"hero\":\"hero-1\"}",
                            "{\"command\":\"openPersonnel\"}",
                            "{\"command\":\"hireCandidate\",\"candidateId\":\"thomas-dempsey\"}",
                            "{\"command\":\"returnToCommandRoom\"}",
                            "{\"command\":\"openResearch\"}",
                            "{\"command\":\"toggleResearch\",\"inventionId\":\"miner-droid\"}",
                            "{\"command\":\"returnToCommandRoom\"}",
                            "{\"command\":\"boostClock\",\"gesture\":\"LEFT_RELEASED\"}",
                            "{\"command\":\"advanceHours\",\"phase\":\"WAITING\",\"hours\":1,\"opportunities\":4}",
                            "{\"command\":\"openCampaignDisk\"}",
                            "{\"command\":\"requestSave\",\"slot\":1,\"requestId\":\"cli-slot-1\"}",
                            "{\"command\":\"openCampaignDisk\"}",
                            "{\"command\":\"loadSave\",\"slot\":1,\"slotKind\":\"manual\"}",
                            "{\"command\":\"listSaveSlots\"}");

                    for (int i = 0; i < setupCommands.size(); i++) {
                        String cmd = setupCommands.get(i);
                        ParsedJsonObject parsed =
                                sendCliCommand(process, stdout, stdin, readerPool, cmd, forbiddenPaths);
                        assertThat(parsed.requireString("status"))
                                .as("Unexpected status for %s: %s", cmd, parsed)
                                .isEqualTo("APPLIED");
                        activeSessionId = parsed.requireString("sessionId");
                        expectedRev = parsed.requireLong("revision");
                        totalSteps++;

                        if (i == 12 && parsed.has("campaign")) {
                            ParsedJsonObject camp = parsed.requireObject("campaign");
                            if (camp.has("pendingNotice")) {
                                ParsedJsonObject pn = camp.requireObject("pendingNotice");
                                if (pn.has("noticeId")) {
                                    String nid = pn.requireString("noticeId");
                                    ParsedJsonObject ack = sendCliCommand(
                                            process,
                                            stdout,
                                            stdin,
                                            readerPool,
                                            "{\"command\":\"acknowledgeNotice\",\"noticeId\":\"" + nid + "\"}",
                                            forbiddenPaths);
                                    assertThat(ack.requireString("status")).isEqualTo("APPLIED");
                                    activeSessionId = ack.requireString("sessionId");
                                    expectedRev = ack.requireLong("revision");
                                    totalSteps++;
                                }
                            }
                        }
                        if (i == 17) {
                            var slots = parsed.requireObjectList("saveSlotSummaries");
                            assertThat(slots.getFirst().requireString("status")).isEqualTo("OCCUPIED");
                        }
                    }

                    // Negative CLI paths: malformed JSON, wrong sessionId, stale revision, and corrupt save slot.
                    Files.writeString(saveDir.resolve("slot-02.json"), "{corrupt-cli", StandardCharsets.UTF_8);

                    ParsedJsonObject badJson =
                            sendCliCommand(process, stdout, stdin, readerPool, "{not-json", forbiddenPaths);
                    assertThat(badJson.requireString("status")).isEqualTo("REJECTED");
                    assertThat(badJson.requireString("reason")).isEqualTo("INVALID_TARGET");

                    ParsedJsonObject wrongSession = sendCliCommand(
                            process,
                            stdout,
                            stdin,
                            readerPool,
                            "{\"command\":\"inspect\",\"sessionId\":\"00000000-0000-0000-0000-000000000000\"}",
                            forbiddenPaths);
                    assertThat(wrongSession.requireString("status")).isEqualTo("REJECTED");
                    assertThat(wrongSession.requireString("reason")).isEqualTo("WRONG_SESSION");

                    ParsedJsonObject staleRev = sendCliCommand(
                            process,
                            stdout,
                            stdin,
                            readerPool,
                            "{\"command\":\"inspect\",\"sessionId\":\""
                                    + activeSessionId
                                    + "\",\"expectedRevision\":"
                                    + (expectedRev + 99)
                                    + "}",
                            forbiddenPaths);
                    assertThat(staleRev.requireString("status")).isEqualTo("REJECTED");
                    assertThat(staleRev.requireString("reason")).isEqualTo("STALE_REVISION");

                    ParsedJsonObject listedAfterCorrupt = sendCliCommand(
                            process, stdout, stdin, readerPool, "{\"command\":\"listSaveSlots\"}", forbiddenPaths);
                    assertThat(listedAfterCorrupt.requireString("status")).isEqualTo("APPLIED");
                    assertThat(listedAfterCorrupt
                                    .requireObjectList("saveSlotSummaries")
                                    .get(1)
                                    .requireString("status"))
                            .isEqualTo("CORRUPT");

                    ParsedJsonObject openDisk = sendCliCommand(
                            process, stdout, stdin, readerPool, "{\"command\":\"openCampaignDisk\"}", forbiddenPaths);
                    assertThat(openDisk.requireString("status")).isEqualTo("APPLIED");

                    ParsedJsonObject failedLoad = sendCliCommand(
                            process,
                            stdout,
                            stdin,
                            readerPool,
                            "{\"command\":\"loadSave\",\"slot\":2,\"slotKind\":\"manual\"}",
                            forbiddenPaths);
                    assertThat(failedLoad.requireString("status")).isEqualTo("REJECTED");
                    assertThat(failedLoad.requireString("reason")).isEqualTo("LOAD_FAILED");

                    ParsedJsonObject exitResp = sendCliCommand(
                            process, stdout, stdin, readerPool, "{\"command\":\"requestExit\"}", forbiddenPaths);
                    assertThat(exitResp.requireString("status")).isEqualTo("TERMINAL");
                    assertThat(exitResp.requireString("activeScreen")).isEqualTo("EXITED");
                    totalSteps += 7;

                    stdin.close();
                    boolean finished = process.waitFor(20, TimeUnit.SECONDS);
                    assertThat(finished).as("CLI subprocess timed out on exit").isTrue();
                    assertThat(process.exitValue()).isZero();
                } finally {
                    process.destroyForcibly();
                }

                String stderrText = Files.readString(stderrFile, StandardCharsets.UTF_8);
                assertThat(stderrText).as("Unexpected stderr for %s", mediaMode).isEmpty();

                return PlaythroughScenarioResult.verifiedVictory(
                        this, totalSteps, 1, "CLI subprocess pipe suite & negative paths passed for " + mediaMode);
            }
        };
    }

    private static ParsedJsonObject sendCliCommand(
            Process process,
            BufferedReader stdout,
            BufferedWriter stdin,
            ExecutorService readerPool,
            String cmd,
            List<String> forbiddenPaths)
            throws IOException {
        stdin.write(cmd);
        stdin.newLine();
        stdin.flush();
        CompletableFuture<String> lineFuture = CompletableFuture.supplyAsync(
                () -> {
                    try {
                        return stdout.readLine();
                    } catch (IOException ex) {
                        throw new IllegalStateException("Failed reading subprocess stdout", ex);
                    }
                },
                readerPool);
        String responseLine;
        try {
            responseLine = lineFuture.get(15, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            throw new IllegalStateException("Interrupted waiting for CLI response to: " + cmd, ex);
        } catch (TimeoutException ex) {
            process.destroyForcibly();
            throw new AssertionError("Timed out reading CLI response for: " + cmd, ex);
        } catch (ExecutionException ex) {
            process.destroyForcibly();
            throw new IllegalStateException("Error reading CLI response for: " + cmd, ex.getCause());
        }
        assertThat(responseLine).as("EOF reading response for: %s", cmd).isNotNull();
        assertNoHostLeakage(responseLine, forbiddenPaths);
        return StrictJson.parseObject(responseLine, JsonBudget.COMMAND_RESPONSE, NullPolicy.FORBID_ALL);
    }

    private static void assertNoHostLeakage(String jsonLine, List<String> forbiddenPaths) {
        assertThat(jsonLine)
                .doesNotContain("amnesty.p7")
                .doesNotContain("phoenix.p1")
                .doesNotContain("\"randomState\"");
        for (String path : forbiddenPaths) {
            assertThat(jsonLine).doesNotContain(path);
        }
    }
}
