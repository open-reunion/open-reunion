package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.headless.LiberationLandmark;
import org.openreunion.headless.LiberationPolicy;
import org.openreunion.headless.LiberationPolicyConfig;
import org.openreunion.headless.PolicyRunHook;
import org.openreunion.headless.playthrough.CampaignDiagnosticCollector.DiagnosticSnapshot;
import org.openreunion.headless.playthrough.PlaythroughSuiteRunner.ConcurrencyLimit;
import org.openreunion.headless.playthrough.PlaythroughSuiteRunner.MediaRoots;
import org.openreunion.headless.playthrough.PlaythroughSuiteRunner.RunOptions;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.ParsedJsonObject;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.model.HeroId;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.SessionHealth;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.testing.bundled.InMemorySaveStorage;

/**
 * 30-seed paired Phase-0 mechanism experiment drawn strictly from the already-exposed {@code ce8127f} 500-seed manifest
 * across four arms to diagnose {@code H7} ({@code STATION_EXPANSION} survivorship vs credit drain) and {@code H8}
 * (legacy synthetic vs real Floppy vs procedural-synthetic proxy fidelity).
 *
 * <p>Diagnostic experiment only ({@code n = 30} yields {@code 9.50%} one-sided 95% UCB) — never a defect-clearance
 * gate.
 */
@Tag("qualification-cohort")
class PhaseZeroMechanismExperimentTest {
    private static final String EXPOSED_MANIFEST_RESOURCE =
            "/org/openreunion/headless/playthrough/exposed-cohort-ce8127f.json";
    private static final Path REPORT_DIR = Path.of("build/reports/phase0");
    private static final MediaRecipe REAL_MEDIA_RECIPE = MediaManifestLoader.loadDefault();
    private static final int MAX_STEP_BUDGET = 600_000;
    private static final int CLEAN_EXIT_STEP_BUDGET = 16;

    // Stratified 30-seed selection strictly from exposed ce8127f manifest indices (zero new seed contamination):
    // G2_W1 (5), G2_W2 (5), G3_W3 (6), G4 (5), G6 (4), C_PASS (3), E_PASS (2).
    private static final List<StratumPick> STRATIFIED_PICKS = List.of(
            new StratumPick(1, "G2_W1"),
            new StratumPick(4, "G2_W1"),
            new StratumPick(11, "G2_W1"),
            new StratumPick(16, "G2_W1"),
            new StratumPick(26, "G2_W1"),
            new StratumPick(34, "G2_W2"),
            new StratumPick(36, "G2_W2"),
            new StratumPick(37, "G2_W2"),
            new StratumPick(39, "G2_W2"),
            new StratumPick(45, "G2_W2"),
            new StratumPick(0, "G3_W3"),
            new StratumPick(2, "G3_W3"),
            new StratumPick(3, "G3_W3"),
            new StratumPick(5, "G3_W3"),
            new StratumPick(8, "G3_W3"),
            new StratumPick(9, "G3_W3"),
            new StratumPick(30, "G4"),
            new StratumPick(41, "G4"),
            new StratumPick(54, "G4"),
            new StratumPick(60, "G4"),
            new StratumPick(68, "G4"),
            new StratumPick(6, "G6"),
            new StratumPick(25, "G6"),
            new StratumPick(29, "G6"),
            new StratumPick(43, "G6"),
            new StratumPick(51, "C_PASS"),
            new StratumPick(82, "C_PASS"),
            new StratumPick(197, "C_PASS"),
            new StratumPick(7, "E_PASS"),
            new StratumPick(141, "E_PASS"));

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Phase-0 Arms A, C, and D run 30 stratified ce8127f seeds with full pre-defeat diagnostics and bounded ring buffers")
    void phaseZeroMechanismExperimentArmsACD() {
        List<SeedEntry> seeds = loadStratifiedSeeds();
        assertThat(seeds).hasSize(30);

        var fixture = ProceduralSyntheticMediaFixture.materialise(
                tempDir.resolve("procedural-synthetic-media"), LiberationPlaythroughTest.CATALOGUE);
        MediaRoots roots = MediaEditionSupport.mediaRoots().withProceduralFixture(fixture);

        var telemetry = new ConcurrentHashMap<String, RunTelemetry>();
        List<PlaythroughScenario> scenarios = new ArrayList<>();
        for (SeedEntry seed : seeds) {
            // Arm A: Legacy syntheticServiceBaseline (Classic vs Enhanced)
            scenarios.add(new ArmScenario(
                    "armA-classic-" + seed.index(),
                    "ARM_A_LEGACY_CLASSIC",
                    seed,
                    PlaythroughMediaMode.SYNTHETIC,
                    ImprovementSelections.allOff(),
                    LiberationPolicyConfig.classic(HeroId.HERO_ONE),
                    telemetry));
            scenarios.add(new ArmScenario(
                    "armA-enhanced-" + seed.index(),
                    "ARM_A_LEGACY_ENHANCED",
                    seed,
                    PlaythroughMediaMode.SYNTHETIC,
                    ImprovementSelections.allOn(),
                    LiberationPolicyConfig.enhanced(HeroId.HERO_ONE),
                    telemetry));

            // Arm C: Procedural-Synthetic MediaRecipe (Classic vs Enhanced)
            scenarios.add(new ArmScenario(
                    "armC-classic-" + seed.index(),
                    "ARM_C_PROC_CLASSIC",
                    seed,
                    PlaythroughMediaMode.PROCEDURAL_SYNTHETIC,
                    ImprovementSelections.allOff(),
                    LiberationPolicyConfig.classic(HeroId.HERO_ONE),
                    telemetry));
            scenarios.add(new ArmScenario(
                    "armC-enhanced-" + seed.index(),
                    "ARM_C_PROC_ENHANCED",
                    seed,
                    PlaythroughMediaMode.PROCEDURAL_SYNTHETIC,
                    ImprovementSelections.allOn(),
                    LiberationPolicyConfig.enhanced(HeroId.HERO_ONE),
                    telemetry));

            // Arm D: Legacy syntheticServiceBaseline STATION_EXPANSION-only ablation
            ImprovementSelections stationOnly =
                    ImprovementSelections.allOff().with(Improvement.STATION_EXPANSION, true);
            scenarios.add(new ArmScenario(
                    "armD-stationOnly-" + seed.index(),
                    "ARM_D_LEGACY_STATION_ONLY",
                    seed,
                    PlaythroughMediaMode.SYNTHETIC,
                    stationOnly,
                    LiberationPolicyConfig.classic(HeroId.HERO_ONE),
                    telemetry));
        }

        boolean floppyAvailable = MediaEditionSupport.isAvailable(PlaythroughMediaMode.FLOPPY);
        if (floppyAvailable) {
            for (SeedEntry seed : seeds) {
                scenarios.add(new ArmScenario(
                        "armB-classic-" + seed.index(),
                        "ARM_B_FLOPPY_CLASSIC",
                        seed,
                        PlaythroughMediaMode.FLOPPY,
                        ImprovementSelections.allOff(),
                        LiberationPolicyConfig.classic(HeroId.HERO_ONE),
                        telemetry));
                scenarios.add(new ArmScenario(
                        "armB-enhanced-" + seed.index(),
                        "ARM_B_FLOPPY_ENHANCED",
                        seed,
                        PlaythroughMediaMode.FLOPPY,
                        ImprovementSelections.allOn(),
                        LiberationPolicyConfig.enhanced(HeroId.HERO_ONE),
                        telemetry));
            }
        }

        ConcurrencyLimit limit =
                PlaythroughSuiteRunner.resolveMaxConcurrencyFromSystemProperty(new ConcurrencyLimit.FullThroughput());
        PlaythroughAssessmentReport report = PlaythroughSuiteRunner.run(
                scenarios,
                LiberationPlaythroughTest.CATALOGUE,
                NewGameSeedLoader.loadStandard(LiberationPlaythroughTest.CATALOGUE),
                tempDir.resolve("phase0-runs"),
                roots,
                RunOptions.builder()
                        .concurrencyLimit(limit)
                        .orderByEstimatedCost(true)
                        .onScenarioComplete(r -> System.out.printf(
                                Locale.ROOT,
                                "[Phase0] %s %s %s cmds=%d %dms%n",
                                r.scenarioId(),
                                r.outcome(),
                                r.adjudication(),
                                r.commandsExecuted(),
                                r.elapsedMillis()))
                        .build());

        List<RunTelemetry> ordered = telemetry.values().stream()
                .sorted((a, b) -> a.scenarioId().compareTo(b.scenarioId()))
                .toList();
        writePhaseZeroReports(report, ordered, fixture.admittedMediaDigest(), floppyAvailable);

        assertThat(report.countByAdjudication(RunAdjudication.ENGINE_DEFECT))
                .as("Phase-0 must record zero ENGINE_DEFECT verdicts; inspect build/reports/phase0/")
                .isZero();
        assertThat(report.countByAdjudication(RunAdjudication.INFRASTRUCTURE_BLOCKED))
                .as("Phase-0 must record zero INFRASTRUCTURE_BLOCKED verdicts")
                .isZero();
        assertThat(report.skippedCount()).isZero();
        assertThat(ordered).allSatisfy(t -> {
            assertThat(t.commandsExecuted())
                    .as("Scenario %s must record exact non-zero commandsExecuted", t.scenarioId())
                    .isPositive();
            assertThat(t.trailingCommandsSize())
                    .as("Scenario %s must retain <= 64 trailing commands", t.scenarioId())
                    .isLessThanOrEqualTo(PolicyRunHook.DEFAULT_TRAILING_CAPACITY);
            if (!t.victory()) {
                assertThat(t.hasPreDefeatDiagnostics())
                        .as("Defeat %s must retain populated pre-defeat diagnostics", t.scenarioId())
                        .isTrue();
            }
        });
    }

    @Test
    @DisplayName("Phase-0 Arm B (Real Floppy) skips cleanly via JUnit Assumptions when openreunion.mediaDir is unset")
    void phaseZeroArmBRealFloppyAssumptionGate() {
        Assumptions.assumeTrue(
                MediaEditionSupport.isAvailable(PlaythroughMediaMode.FLOPPY),
                "Skipping Phase-0 Arm B (Real Floppy) because -Dopenreunion.mediaDir is unset or unavailable");
        assertThat(MediaEditionSupport.resolveFloppyDir()).isDirectory();
    }

    private static List<SeedEntry> loadStratifiedSeeds() {
        String raw;
        try (InputStream in = PhaseZeroMechanismExperimentTest.class.getResourceAsStream(EXPOSED_MANIFEST_RESOURCE)) {
            assertThat(in)
                    .as("Archived ce8127f manifest must exist on test classpath")
                    .isNotNull();
            raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed loading " + EXPOSED_MANIFEST_RESOURCE, ex);
        }
        ParsedJsonObject parsed = StrictJson.parseObject(raw, JsonBudget.COMMAND_RESPONSE, NullPolicy.FORBID_ALL);
        Map<Integer, SeedEntry> byIndex = new LinkedHashMap<>();
        for (ParsedJsonObject entry : parsed.requireObjectList("entries")) {
            int idx = entry.requireInt("index");
            byIndex.put(idx, new SeedEntry(idx, entry.requireLong("seed"), entry.requireString("seedHex"), ""));
        }
        List<SeedEntry> selected = new ArrayList<>(STRATIFIED_PICKS.size());
        for (StratumPick pick : STRATIFIED_PICKS) {
            SeedEntry found = byIndex.get(pick.manifestIndex());
            assertThat(found)
                    .as("Manifest must contain index %d", pick.manifestIndex())
                    .isNotNull();
            selected.add(new SeedEntry(found.index(), found.seed(), found.seedHex(), pick.stratum()));
        }
        return List.copyOf(selected);
    }

    private static void writePhaseZeroReports(
            PlaythroughAssessmentReport report,
            List<RunTelemetry> telemetry,
            String proceduralDigest,
            boolean floppyAvailable) {
        Map<String, List<RunTelemetry>> byArm = new LinkedHashMap<>();
        for (RunTelemetry t : telemetry) {
            byArm.computeIfAbsent(t.arm(), _ -> new ArrayList<>()).add(t);
        }

        List<ArmSummaryDto> armSummaries = new ArrayList<>();
        var md = new StringBuilder();
        md.append("# Phase-0 30-Seed Mechanism Experiment Report\n\n");
        md.append(
                "- Source manifest: `exposed-cohort-ce8127f.json` (30 stratified seeds; zero new seed contamination)\n");
        md.append("- Procedural-Synthetic `admittedMediaDigest`: `")
                .append(proceduralDigest)
                .append("`\n");
        md.append("- Arm B (Real Floppy) status: `")
                .append(floppyAvailable ? "EXECUTED" : "SKIPPED_MEDIA_UNAVAILABLE")
                .append("`\n");
        md.append("- Wall clock: ")
                .append(report.wallClockMillis())
                .append(" ms (workers=")
                .append(report.effectiveWorkerCount())
                .append(")\n");
        md.append(
                "- Statistical note: `n = 30` yields `9.50%` UCB95 — mechanism-identification experiment only, not a defect-clearance gate.\n\n");
        md.append(
                "| Arm | N | Wins | Defeats | Faults | G2 Deaths | G3 Deaths | G4 Deaths | G5-6 Deaths | Med Defeat Hr | Med Defeat Cr | Obs Pwr@Def | Uni Pwr@Def | Unexpected Rejections |\n");
        md.append("| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |\n");

        for (Map.Entry<String, List<RunTelemetry>> entry : byArm.entrySet()) {
            String arm = entry.getKey();
            List<RunTelemetry> runs = entry.getValue();
            int wins = 0;
            int defeats = 0;
            int faults = 0;
            int g2 = 0;
            int g3 = 0;
            int g4 = 0;
            int g56 = 0;
            int obsPowered = 0;
            int uniPowered = 0;
            long unexpectedRejections = 0L;
            List<Integer> defeatHours = new ArrayList<>();
            List<Long> defeatCredits = new ArrayList<>();

            for (RunTelemetry r : runs) {
                unexpectedRejections += r.unexpectedRejections();
                if (r.faulted()) {
                    faults++;
                    continue;
                }
                if (r.victory()) {
                    wins++;
                    continue;
                }
                defeats++;
                defeatHours.add(r.terminalSnapshotHour());
                defeatCredits.add(r.terminalSnapshotCredits());
                if (r.observatoryPowered()) {
                    obsPowered++;
                }
                if (r.universityPowered()) {
                    uniPowered++;
                }
                if (r.terminalSnapshotGrade() <= 2) {
                    g2++;
                } else if (r.terminalSnapshotGrade() == 3) {
                    g3++;
                } else if (r.terminalSnapshotGrade() == 4) {
                    g4++;
                } else {
                    g56++;
                }
            }
            defeatHours.sort(Integer::compareTo);
            defeatCredits.sort(Long::compareTo);
            int medHour = defeatHours.isEmpty() ? -1 : defeatHours.get(defeatHours.size() / 2);
            long medCredits = defeatCredits.isEmpty() ? -1L : defeatCredits.get(defeatCredits.size() / 2);

            armSummaries.add(new ArmSummaryDto(
                    arm,
                    runs.size(),
                    wins,
                    defeats,
                    faults,
                    g2,
                    g3,
                    g4,
                    g56,
                    medHour,
                    medCredits,
                    obsPowered,
                    uniPowered,
                    unexpectedRejections));
            md.append(String.format(
                    Locale.ROOT,
                    "| %s | %d | %d | %d | %d | %d | %d | %d | %d | %d | %d | %d/%d | %d/%d | %d |\n",
                    arm,
                    runs.size(),
                    wins,
                    defeats,
                    faults,
                    g2,
                    g3,
                    g4,
                    g56,
                    medHour,
                    medCredits,
                    obsPowered,
                    defeats,
                    uniPowered,
                    defeats,
                    unexpectedRejections));
        }

        var reportDto = new PhaseZeroReportDto(
                "exposed-cohort-ce8127f.json",
                proceduralDigest,
                floppyAvailable ? "EXECUTED" : "SKIPPED_MEDIA_UNAVAILABLE",
                report.wallClockMillis(),
                report.effectiveWorkerCount(),
                armSummaries,
                telemetry);
        try {
            Files.createDirectories(REPORT_DIR);
            Files.writeString(
                    REPORT_DIR.resolve("phase0-report.json"),
                    StrictJson.writeCompactJson(reportDto),
                    StandardCharsets.UTF_8);
            Files.writeString(REPORT_DIR.resolve("phase0-report.md"), md.toString(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed writing Phase-0 reports", ex);
        }
        System.out.println(md);
    }

    private record StratumPick(int manifestIndex, String stratum) {}

    private record SeedEntry(int index, long seed, String seedHex, String stratum) {}

    private record RunTelemetry(
            String scenarioId,
            String arm,
            int manifestIndex,
            long seed,
            String seedHex,
            String stratum,
            boolean victory,
            boolean faulted,
            long commandsExecuted,
            int trailingCommandsSize,
            boolean hasPreDefeatDiagnostics,
            int terminalSnapshotHour,
            int terminalSnapshotGrade,
            long terminalSnapshotCredits,
            boolean observatoryPowered,
            boolean universityPowered,
            int spaceBattlesEntered,
            int groundBattlesEntered,
            long unexpectedRejections,
            List<CampaignDiagnosticCollector.UnexpectedRejection> unexpectedRejectionDetails,
            String detail) {}

    private record ArmSummaryDto(
            String arm,
            int runs,
            int wins,
            int defeats,
            int faults,
            int g2Deaths,
            int g3Deaths,
            int g4Deaths,
            int g56Deaths,
            int medianDefeatHour,
            long medianDefeatCredits,
            int defeatsWithObservatoryPowered,
            int defeatsWithUniversityPowered,
            long unexpectedRejections) {}

    private record PhaseZeroReportDto(
            String sourceManifest,
            String proceduralMediaDigest,
            String armBStatus,
            long wallClockMillis,
            int effectiveWorkers,
            List<ArmSummaryDto> arms,
            List<RunTelemetry> runs) {}

    private static final class ArmScenario implements PlaythroughScenario {
        private final String scenarioId;
        private final String arm;
        private final SeedEntry seedEntry;
        private final PlaythroughMediaMode mediaMode;
        private final ImprovementSelections improvements;
        private final LiberationPolicyConfig policyConfig;
        private final Map<String, RunTelemetry> sink;

        private ArmScenario(
                String scenarioId,
                String arm,
                SeedEntry seedEntry,
                PlaythroughMediaMode mediaMode,
                ImprovementSelections improvements,
                LiberationPolicyConfig policyConfig,
                Map<String, RunTelemetry> sink) {
            this.scenarioId = scenarioId;
            this.arm = arm;
            this.seedEntry = seedEntry;
            this.mediaMode = mediaMode;
            this.improvements = improvements;
            this.policyConfig = policyConfig;
            this.sink = sink;
        }

        @Override
        public String scenarioId() {
            return scenarioId;
        }

        @Override
        public String description() {
            return arm + " seed " + seedEntry.seedHex() + " (" + seedEntry.stratum() + ")";
        }

        @Override
        public PlaythroughMediaMode mediaMode() {
            return mediaMode;
        }

        @Override
        public long seed() {
            return seedEntry.seed();
        }

        @Override
        public int estimatedCostWeight() {
            return improvements.isEnabled(Improvement.STATION_EXPANSION) ? 2 : 1;
        }

        @Override
        public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) {
            SaveStorage saveStorage = improvements.isEnabled(Improvement.AUTOSAVE)
                    ? new InMemorySaveStorage()
                    : SaveStorage.unavailable();
            PlaySession session = context.createBoundSession(
                    improvements, REAL_MEDIA_RECIPE, seedEntry.seed(), saveStorage, () -> seedEntry.seed());
            var policy = new LiberationPolicy(policyConfig);
            var collector = new CampaignDiagnosticCollector();
            var hook = PolicyRunHook.bounded(collector);

            RunResult result;
            try {
                result = policy.advanceUntil(
                        session, LiberationLandmark.VICTORY_ENDING, _ -> false, MAX_STEP_BUDGET, hook);
            } catch (AssertionError | RuntimeException ex) {
                sink.put(
                        scenarioId,
                        telemetryFrom(
                                false, true, hook, collector, ex.getClass().getSimpleName() + ": " + ex.getMessage()));
                return PlaythroughScenarioResult.adjudicated(
                        this,
                        ExecutionOutcome.FAULTED,
                        RunAdjudication.ENGINE_DEFECT,
                        hook.commandsExecuted(),
                        0,
                        "Unhandled error",
                        ex.toString());
            }

            boolean faulted = result.projection().health() == SessionHealth.SESSION_FAULTED;
            if (faulted) {
                sink.put(scenarioId, telemetryFrom(false, true, hook, collector, "SESSION_FAULTED"));
                return PlaythroughScenarioResult.adjudicated(
                        this,
                        ExecutionOutcome.FAULTED,
                        RunAdjudication.ENGINE_DEFECT,
                        hook.commandsExecuted(),
                        0,
                        "SESSION_FAULTED",
                        result.detail());
            }

            if (result.stopped() && result.projection().activeScreen() == NavigationScreen.VICTORY_ENDING) {
                try {
                    LiberationPlaythroughTest.assertSettledEarthVictory(session);
                } catch (AssertionError | RuntimeException ex) {
                    sink.put(
                            scenarioId,
                            telemetryFrom(
                                    false,
                                    true,
                                    hook,
                                    collector,
                                    "VICTORY_INVARIANT_FAILED: " + ex.getClass().getSimpleName() + ": "
                                            + ex.getMessage()));
                    return PlaythroughScenarioResult.adjudicated(
                            this,
                            ExecutionOutcome.FAULTED,
                            RunAdjudication.ENGINE_DEFECT,
                            hook.commandsExecuted(),
                            0,
                            "VICTORY_INVARIANT_FAILED",
                            ex.toString());
                }
                RunResult exit = policy.advanceTo(session, LiberationLandmark.CLEAN_EXIT, CLEAN_EXIT_STEP_BUDGET, hook);
                if (exit.projection().health() == SessionHealth.SESSION_FAULTED
                        || !exit.stopped()
                        || exit.projection().activeScreen() != NavigationScreen.EXITED) {
                    sink.put(scenarioId, telemetryFrom(false, true, hook, collector, "CLEAN_EXIT_FAILED"));
                    return PlaythroughScenarioResult.adjudicated(
                            this,
                            ExecutionOutcome.FAULTED,
                            RunAdjudication.ENGINE_DEFECT,
                            hook.commandsExecuted(),
                            1,
                            "CLEAN_EXIT_FAILED",
                            exit.detail());
                }
                sink.put(scenarioId, telemetryFrom(true, false, hook, collector, "VICTORY"));
                return PlaythroughScenarioResult.verifiedVictory(this, hook.commandsExecuted(), 2, arm + " VICTORY");
            }

            if (result.projection().activeScreen() == NavigationScreen.DEFEAT_ENDING) {
                sink.put(scenarioId, telemetryFrom(false, false, hook, collector, "DEFEAT_ENDING"));
                RunAdjudication defeatAdj = collector.totalUnexpectedRejections() > 0L
                        ? RunAdjudication.UNADJUDICATED_ANOMALY
                        : RunAdjudication.INVARIANT_CLEAN_DEFEAT;
                return PlaythroughScenarioResult.adjudicated(
                        this,
                        ExecutionOutcome.DEFEAT,
                        defeatAdj,
                        hook.commandsExecuted(),
                        0,
                        "DEFEAT_ENDING",
                        result.detail());
            }

            String detail = result.detail() != null ? result.detail() : "";
            boolean unexpectedExit = result.projection().activeScreen() == NavigationScreen.EXITED;
            if (unexpectedExit) {
                sink.put(scenarioId, telemetryFrom(false, false, hook, collector, detail));
                return PlaythroughScenarioResult.adjudicated(
                        this,
                        ExecutionOutcome.PREMATURE_EXIT,
                        RunAdjudication.UNADJUDICATED_ANOMALY,
                        hook.commandsExecuted(),
                        0,
                        "PREMATURE_EXIT",
                        detail);
            }
            sink.put(scenarioId, telemetryFrom(false, false, hook, collector, "STEP_BUDGET_EXHAUSTED"));
            return PlaythroughScenarioResult.adjudicated(
                    this,
                    ExecutionOutcome.BUDGET_EXHAUSTED,
                    RunAdjudication.UNADJUDICATED_ANOMALY,
                    hook.commandsExecuted(),
                    0,
                    "BUDGET_EXHAUSTED",
                    detail);
        }

        private RunTelemetry telemetryFrom(
                boolean victory,
                boolean faulted,
                PolicyRunHook hook,
                CampaignDiagnosticCollector collector,
                String detail) {
            DiagnosticSnapshot snap = collector.bestFailureSnapshot();
            return new RunTelemetry(
                    scenarioId,
                    arm,
                    seedEntry.index(),
                    seedEntry.seed(),
                    seedEntry.seedHex(),
                    seedEntry.stratum(),
                    victory,
                    faulted,
                    hook.commandsExecuted(),
                    hook.trailingCommands().size(),
                    snap != null,
                    snap != null ? snap.elapsedHours() : -1,
                    snap != null ? snap.storyGrade() : collector.highestStoryGrade(),
                    snap != null ? snap.credits() : -1L,
                    snap != null && snap.observatory().powered(),
                    snap != null && snap.university().powered(),
                    collector.spaceBattlesEntered(),
                    collector.groundBattlesEntered(),
                    collector.totalUnexpectedRejections(),
                    collector.unexpectedRejections(),
                    detail);
        }
    }
}
