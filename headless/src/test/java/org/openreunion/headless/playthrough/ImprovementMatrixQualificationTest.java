package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.headless.LiberationLandmark;
import org.openreunion.headless.LiberationPolicy;
import org.openreunion.headless.LiberationPolicyConfig;
import org.openreunion.headless.LiberationPolicyConfig.EnhancedExerciseEvidence;
import org.openreunion.headless.PolicyRunHook;
import org.openreunion.headless.playthrough.PlaythroughSuiteRunner.ConcurrencyLimit;
import org.openreunion.headless.playthrough.PlaythroughSuiteRunner.MediaRoots;
import org.openreunion.headless.playthrough.PlaythroughSuiteRunner.RunOptions;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaAdmissionResult;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.model.HeroId;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.SessionHealth;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.testing.bundled.InMemorySaveStorage;

/**
 * Consolidated 3-profile headless-active Improvement interaction matrix across {@value #SEED_COUNT} fresh seeds drawn
 * from generator seed {@code 0x5750_344D_4154_5801L} (disjoint from both {@link ExposedSeedsRegistry} and the reserved
 * {@code HELDOUT-v2} generator seed {@code 0x4845_4C44_4F55_5402L}).
 *
 * <p>UI-only toggles ({@code REPEAT_PLACEMENT}, {@code KEYBOARD_INPUT}) stay in existing desktop/matrix suites;
 * {@code EXTENDED_BUILDINGS} ({@code > 100} facilities) is verified in {@code ExtendedBuildingsIntegrationTest}.
 */
@Tag("qualification-cohort")
class ImprovementMatrixQualificationTest {
    static final long MATRIX_GENERATOR_SEED = 0x5750_344D_4154_5801L;
    static final long RESERVED_HELDOUT_V2_GENERATOR_SEED = 0x4845_4C44_4F55_5402L;
    static final int SEED_COUNT = 16;

    private static final String REPORT_DIR_PROPERTY = "openreunion.cohort.reportDir";
    private static final String DEFAULT_REPORT_DIR = "build/reports/wp4-improvement-matrix";
    private static final String POLICY_ID = "LiberationPolicy-v1.1-qual";
    private static final MediaRecipe REAL_MEDIA_RECIPE = MediaManifestLoader.loadDefault();
    private static final int MAX_STEP_BUDGET = 600_000;

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "3-profile headless-active Improvement matrix passes 48 runs with zero defects/anomalies/skips and expected per-profile feature exposure")
    void threeProfileHeadlessActiveImprovementMatrix() {
        PlaythroughMediaMode mediaMode = CampaignCohortQualificationTest.parseMediaMode(
                System.getProperty(CampaignCohortQualificationTest.MEDIA_MODE_PROPERTY));
        CampaignCohortQualificationTest.assumeMediaAvailable(mediaMode);
        String livePolicySha = PolicySourceHasher.computeCurrentSha256();
        Set<Long> exposed = ExposedSeedsRegistry.allExposedSeeds();

        PairedSeedManifest manifest =
                PairedSeedManifest.generate(SEED_COUNT, 0, MATRIX_GENERATOR_SEED, exposed, POLICY_ID, livePolicySha);
        PairedSeedManifest heldOutReserve = PairedSeedManifest.generate(
                500, 0, RESERVED_HELDOUT_V2_GENERATOR_SEED, exposed, POLICY_ID, livePolicySha);
        Set<Long> heldOutSeeds = new HashSet<>();
        for (PairedSeedManifest.Entry e : heldOutReserve.entries()) {
            heldOutSeeds.add(e.seed());
        }
        assertThat(manifest.entries())
                .as("Matrix seeds must never overlap reserved HELDOUT-v2 cohort seeds")
                .noneMatch(e -> heldOutSeeds.contains(e.seed()));

        Path reportDir = Path.of(
                System.getProperty(REPORT_DIR_PROPERTY, DEFAULT_REPORT_DIR).trim());
        manifest.writeTo(reportDir.resolve("matrix-manifest.json"));

        List<MatrixProfile> profiles = List.of(
                new MatrixProfile(
                        "STATION_EXPANSION_ONLY",
                        ImprovementSelections.allOff().with(Improvement.STATION_EXPANSION, true)),
                new MatrixProfile(
                        "ACTIVE_NON_STATION",
                        ImprovementSelections.allOff()
                                .with(Improvement.TRADE_ROUTES, true)
                                .with(Improvement.UNIVERSITY_COURSES, true)
                                .with(Improvement.AUTOSAVE, true)
                                .with(Improvement.STORAGE_ALERTS, true)),
                new MatrixProfile("ALL_ON", ImprovementSelections.allOn()));

        MediaRoots roots = MediaEditionSupport.mediaRoots();
        String admittedDigest = "synthetic-no-media";
        if (mediaMode == PlaythroughMediaMode.PROCEDURAL_SYNTHETIC) {
            var fixture = ProceduralSyntheticMediaFixture.materialise(
                    tempDir.resolve("procedural-media"), LiberationPlaythroughTest.CATALOGUE);
            roots = roots.withProceduralFixture(fixture);
            admittedDigest = fixture.admittedMediaDigest();
        } else if (mediaMode == PlaythroughMediaMode.FLOPPY || mediaMode == PlaythroughMediaMode.ENGLISH_CD) {
            Path root = MediaEditionSupport.resolveMediaDir(mediaMode);
            MediaAdmissionResult admission = MediaAdmission.admit(root, REAL_MEDIA_RECIPE);
            if (!(admission instanceof MediaAdmissionResult.Admitted(AdmittedMediaSet admitted))) {
                throw new IllegalStateException("Media admission rejected for " + mediaMode + ": " + admission);
            }
            admittedDigest = ProceduralSyntheticMediaFixture.computeAdmittedMediaDigest(admitted);
        }

        var records = new ConcurrentHashMap<String, MatrixRunRecord>();
        List<PlaythroughScenario> scenarios = new ArrayList<>(profiles.size() * SEED_COUNT);
        for (MatrixProfile profile : profiles) {
            for (PairedSeedManifest.Entry entry : manifest.entries()) {
                String id = String.format(
                        Locale.ROOT,
                        "%s-%02d-%s",
                        profile.label().toLowerCase(Locale.ROOT),
                        entry.index(),
                        entry.seedHex());
                scenarios.add(new MatrixScenario(id, profile, entry, mediaMode, records));
            }
        }

        ConcurrencyLimit limit =
                PlaythroughSuiteRunner.resolveMaxConcurrencyFromSystemProperty(new ConcurrencyLimit.FullThroughput());
        PlaythroughAssessmentReport report = PlaythroughSuiteRunner.run(
                scenarios,
                LiberationPlaythroughTest.CATALOGUE,
                NewGameSeedLoader.loadStandard(LiberationPlaythroughTest.CATALOGUE),
                tempDir.resolve("matrix-runs"),
                roots,
                RunOptions.builder()
                        .concurrencyLimit(limit)
                        .orderByEstimatedCost(true)
                        .onScenarioComplete(r -> System.out.printf(
                                Locale.ROOT,
                                "[Matrix] %s %s %s cmds=%d %dms%n",
                                r.scenarioId(),
                                r.outcome(),
                                r.adjudication(),
                                r.commandsExecuted(),
                                r.elapsedMillis()))
                        .build());

        Map<String, List<MatrixRunRecord>> byProfile = new LinkedHashMap<>();
        for (MatrixProfile profile : profiles) {
            byProfile.put(profile.label(), new ArrayList<>());
        }
        for (MatrixRunRecord rec : records.values()) {
            byProfile.get(rec.profile()).add(rec);
        }
        List<ProfileSummaryDto> summaries = new ArrayList<>();
        for (MatrixProfile profile : profiles) {
            List<MatrixRunRecord> runs = byProfile.get(profile.label());
            long wins = runs.stream()
                    .filter(r -> "VERIFIED_VICTORY".equals(r.adjudication()))
                    .count();
            long defeats = runs.stream()
                    .filter(r -> "INVARIANT_CLEAN_DEFEAT".equals(r.adjudication()))
                    .count();
            long defects = runs.stream()
                    .filter(r -> "ENGINE_DEFECT".equals(r.adjudication()))
                    .count();
            long anomalies = runs.stream()
                    .filter(r -> "UNADJUDICATED_ANOMALY".equals(r.adjudication()))
                    .count();
            long stationHits =
                    runs.stream().filter(r -> r.maxMinerStations() >= 2).count();
            long tradeHits =
                    runs.stream().filter(MatrixRunRecord::tradeRouteTransferred).count();
            long uniHits =
                    runs.stream().filter(r -> r.maxConcurrentCourses() >= 2).count();
            long alertHits =
                    runs.stream().filter(MatrixRunRecord::storageAlertObserved).count();
            long autosaveHits = runs.stream()
                    .filter(MatrixRunRecord::rollingAutosaveDecoded)
                    .count();
            summaries.add(new ProfileSummaryDto(
                    profile.label(),
                    runs.size(),
                    wins,
                    defeats,
                    defects,
                    anomalies,
                    stationHits,
                    tradeHits,
                    uniHits,
                    alertHits,
                    autosaveHits));
        }
        writeReports(reportDir, manifest, mediaMode, admittedDigest, report, summaries, records);

        assertThat(report.countByAdjudication(RunAdjudication.ENGINE_DEFECT))
                .as("Improvement matrix must record zero ENGINE_DEFECT verdicts")
                .isZero();
        assertThat(report.countByAdjudication(RunAdjudication.UNADJUDICATED_ANOMALY))
                .as("Improvement matrix must record zero UNADJUDICATED_ANOMALY verdicts")
                .isZero();
        assertThat(report.countByAdjudication(RunAdjudication.INFRASTRUCTURE_BLOCKED))
                .as("Improvement matrix must record zero INFRASTRUCTURE_BLOCKED verdicts")
                .isZero();
        assertThat(report.skippedCount()).isZero();

        ProfileSummaryDto stationOnly = summaries.get(0);
        assertThat(stationOnly.stationExpansionHits()).isPositive();
        assertThat(stationOnly.autosaveDecodedHits()).isZero();
        assertThat(stationOnly.tradeRouteHits()).isZero();
        assertThat(stationOnly.storageAlertHits()).isZero();
        assertThat(stationOnly.universityConcurrentHits()).isZero();

        ProfileSummaryDto activeNonStation = summaries.get(1);
        assertThat(activeNonStation.stationExpansionHits()).isZero();
        assertThat(activeNonStation.autosaveDecodedHits()).isPositive();
        assertThat(activeNonStation.tradeRouteHits()).isPositive();
        assertThat(activeNonStation.universityConcurrentHits()).isPositive();
        assertThat(activeNonStation.storageAlertHits()).isPositive();

        ProfileSummaryDto allOn = summaries.get(2);
        assertThat(allOn.stationExpansionHits()).isPositive();
        assertThat(allOn.autosaveDecodedHits()).isPositive();
        assertThat(allOn.tradeRouteHits()).isPositive();
        assertThat(allOn.universityConcurrentHits()).isPositive();
        assertThat(allOn.storageAlertHits()).isPositive();
    }

    private static void writeReports(
            Path reportDir,
            PairedSeedManifest manifest,
            PlaythroughMediaMode mediaMode,
            String admittedDigest,
            PlaythroughAssessmentReport report,
            List<ProfileSummaryDto> summaries,
            Map<String, MatrixRunRecord> records) {
        List<MatrixRunRecord> ordered = records.values().stream()
                .sorted((a, b) -> a.scenarioId().compareTo(b.scenarioId()))
                .toList();
        var dto = new MatrixReportDto(
                POLICY_ID,
                manifest.policySourceSha256(),
                manifest.sha256(),
                manifest.generatorSeedHex(),
                mediaMode.name(),
                admittedDigest,
                report.wallClockMillis(),
                report.effectiveWorkerCount(),
                summaries,
                ordered);
        var md = new StringBuilder();
        md.append("# WP-4 3-Profile Headless-Active Improvement Matrix Report\n\n");
        md.append("- Policy ID: `").append(POLICY_ID).append("`\n");
        md.append("- `policySourceSha256`: `")
                .append(manifest.policySourceSha256())
                .append("`\n");
        md.append("- `manifestSha256`: `").append(manifest.sha256()).append("`\n");
        md.append("- Generator seed: `").append(manifest.generatorSeedHex()).append("`\n");
        md.append("- Media mode: `").append(mediaMode.name()).append("`\n");
        md.append("- `admittedMediaDigest`: `").append(admittedDigest).append("`\n");
        md.append("- Wall clock: ")
                .append(report.wallClockMillis())
                .append(" ms (workers=")
                .append(report.effectiveWorkerCount())
                .append(")\n\n");
        md.append(
                "| Profile | Runs | Wins | Clean Defeat | Defect | Anomaly | Station>=2 | Trade | Uni>=2 | Alert | Autosave Decoded |\n");
        md.append("| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |\n");
        for (ProfileSummaryDto s : summaries) {
            md.append(String.format(
                    Locale.ROOT,
                    "| %s | %d | %d | %d | %d | %d | %d | %d | %d | %d | %d |\n",
                    s.profile(),
                    s.runs(),
                    s.wins(),
                    s.cleanDefeats(),
                    s.defects(),
                    s.anomalies(),
                    s.stationExpansionHits(),
                    s.tradeRouteHits(),
                    s.universityConcurrentHits(),
                    s.storageAlertHits(),
                    s.autosaveDecodedHits()));
        }
        try {
            Files.createDirectories(reportDir);
            Files.writeString(
                    reportDir.resolve("matrix-report.json"), StrictJson.writeCompactJson(dto), StandardCharsets.UTF_8);
            Files.writeString(reportDir.resolve("matrix-report.md"), md.toString(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed writing improvement matrix reports", ex);
        }
    }

    private record MatrixProfile(String label, ImprovementSelections selections) {}

    private record MatrixRunRecord(
            String scenarioId,
            String profile,
            int index,
            long seed,
            String seedHex,
            String outcome,
            String adjudication,
            long commandsExecuted,
            int maxMinerStations,
            boolean tradeRouteTransferred,
            int maxConcurrentCourses,
            boolean storageAlertObserved,
            boolean autosaveEnabled,
            boolean rollingAutosaveDecoded) {}

    private record ProfileSummaryDto(
            String profile,
            int runs,
            long wins,
            long cleanDefeats,
            long defects,
            long anomalies,
            long stationExpansionHits,
            long tradeRouteHits,
            long universityConcurrentHits,
            long storageAlertHits,
            long autosaveDecodedHits) {}

    private record MatrixReportDto(
            String policyId,
            String policySourceSha256,
            String manifestSha256,
            String generatorSeedHex,
            String mediaMode,
            String admittedMediaDigest,
            long wallClockMillis,
            int effectiveWorkers,
            List<ProfileSummaryDto> profiles,
            List<MatrixRunRecord> runs) {}

    private static final class MatrixScenario implements PlaythroughScenario {
        private final String scenarioId;
        private final MatrixProfile profile;
        private final PairedSeedManifest.Entry entry;
        private final PlaythroughMediaMode mediaMode;
        private final Map<String, MatrixRunRecord> sink;

        private MatrixScenario(
                String scenarioId,
                MatrixProfile profile,
                PairedSeedManifest.Entry entry,
                PlaythroughMediaMode mediaMode,
                Map<String, MatrixRunRecord> sink) {
            this.scenarioId = scenarioId;
            this.profile = profile;
            this.entry = entry;
            this.mediaMode = mediaMode;
            this.sink = sink;
        }

        @Override
        public String scenarioId() {
            return scenarioId;
        }

        @Override
        public String description() {
            return profile.label() + " " + mediaMode + " seed " + entry.seedHex();
        }

        @Override
        public PlaythroughMediaMode mediaMode() {
            return mediaMode;
        }

        @Override
        public long seed() {
            return entry.seed();
        }

        @Override
        public int estimatedCostWeight() {
            return profile.selections().isEnabled(Improvement.STATION_EXPANSION) ? 2 : 1;
        }

        @Override
        public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) {
            boolean autosaveOn = profile.selections().isEnabled(Improvement.AUTOSAVE);
            SaveStorage saveStorage = autosaveOn ? new InMemorySaveStorage() : SaveStorage.unavailable();
            PlaySession session = context.createBoundSession(
                    profile.selections(), REAL_MEDIA_RECIPE, entry.seed(), saveStorage, () -> entry.seed());
            boolean exerciseAny = profile.selections().isEnabled(Improvement.STATION_EXPANSION)
                    || profile.selections().isEnabled(Improvement.TRADE_ROUTES)
                    || profile.selections().isEnabled(Improvement.UNIVERSITY_COURSES)
                    || profile.selections().isEnabled(Improvement.STORAGE_ALERTS)
                    || autosaveOn;
            LiberationPolicyConfig config = LiberationPolicyConfig.builder()
                    .hero(HeroId.HERO_ONE)
                    .exerciseEnhancedImprovements(exerciseAny)
                    .qualificationMode(true)
                    .policyId("matrix-" + profile.label().toLowerCase(Locale.ROOT))
                    .build();
            var policy = new LiberationPolicy(config);
            var collector = new CampaignDiagnosticCollector();
            var observer = new SessionInvariantObserver();
            var hook = PolicyRunHook.bounded(collector.andThen(observer));

            RunResult result;
            try {
                result = policy.advanceUntil(
                        session, LiberationLandmark.VICTORY_ENDING, _ -> false, MAX_STEP_BUDGET, hook);
            } catch (AssertionError | RuntimeException ex) {
                sink.put(
                        scenarioId,
                        recordOf(
                                ExecutionOutcome.FAULTED,
                                RunAdjudication.ENGINE_DEFECT,
                                hook,
                                policy.enhancedEvidence(),
                                false));
                return PlaythroughScenarioResult.adjudicated(
                        this,
                        ExecutionOutcome.FAULTED,
                        RunAdjudication.ENGINE_DEFECT,
                        hook.commandsExecuted(),
                        0,
                        "Unhandled error",
                        ex.toString());
            }

            boolean rollingDecoded = false;
            if (autosaveOn) {
                observer.verifyRollingAutosaveDecodes(saveStorage, context.catalogue());
                rollingDecoded = saveStorage.read(new SaveSlot.RollingSlot(), context.catalogue())
                        instanceof SaveStorage.LoadResult.Loaded;
            }
            EnhancedExerciseEvidence ev = policy.enhancedEvidence();
            if (result.projection().health() == SessionHealth.SESSION_FAULTED || !observer.isClean()) {
                sink.put(
                        scenarioId,
                        recordOf(ExecutionOutcome.FAULTED, RunAdjudication.ENGINE_DEFECT, hook, ev, rollingDecoded));
                return PlaythroughScenarioResult.adjudicated(
                        this,
                        ExecutionOutcome.FAULTED,
                        RunAdjudication.ENGINE_DEFECT,
                        hook.commandsExecuted(),
                        0,
                        "Fault or invariant violation",
                        observer.violations().toString());
            }
            boolean hasUnexpectedRej = collector.totalUnexpectedRejections() > 0L;
            boolean defeat = result.projection().activeScreen() == NavigationScreen.DEFEAT_ENDING
                    || (result.detail() != null && result.detail().contains("Reached DEFEAT_ENDING"));
            if (defeat) {
                observer.verifyTerminalDefeat(session);
                RunAdjudication adj = !observer.isClean()
                        ? RunAdjudication.ENGINE_DEFECT
                        : (hasUnexpectedRej
                                ? RunAdjudication.UNADJUDICATED_ANOMALY
                                : RunAdjudication.INVARIANT_CLEAN_DEFEAT);
                sink.put(scenarioId, recordOf(ExecutionOutcome.DEFEAT, adj, hook, ev, rollingDecoded));
                return PlaythroughScenarioResult.adjudicated(
                        this,
                        ExecutionOutcome.DEFEAT,
                        adj,
                        hook.commandsExecuted(),
                        0,
                        "DEFEAT_ENDING",
                        result.detail());
            }
            if (!result.stopped()) {
                sink.put(
                        scenarioId,
                        recordOf(
                                ExecutionOutcome.BUDGET_EXHAUSTED,
                                RunAdjudication.UNADJUDICATED_ANOMALY,
                                hook,
                                ev,
                                rollingDecoded));
                return PlaythroughScenarioResult.adjudicated(
                        this,
                        ExecutionOutcome.BUDGET_EXHAUSTED,
                        RunAdjudication.UNADJUDICATED_ANOMALY,
                        hook.commandsExecuted(),
                        0,
                        "BUDGET_EXHAUSTED",
                        result.detail());
            }
            LiberationPlaythroughTest.assertSettledEarthVictory(session);
            observer.verifyTerminalVictory(session);
            RunAdjudication adj = !observer.isClean()
                    ? RunAdjudication.ENGINE_DEFECT
                    : (hasUnexpectedRej ? RunAdjudication.UNADJUDICATED_ANOMALY : RunAdjudication.VERIFIED_VICTORY);
            sink.put(scenarioId, recordOf(ExecutionOutcome.VICTORY, adj, hook, ev, rollingDecoded));
            return adj == RunAdjudication.VERIFIED_VICTORY
                    ? PlaythroughScenarioResult.verifiedVictory(this, hook.commandsExecuted(), 2, "VICTORY")
                    : PlaythroughScenarioResult.adjudicated(
                            this,
                            ExecutionOutcome.VICTORY,
                            adj,
                            hook.commandsExecuted(),
                            1,
                            "VICTORY_ANOMALY",
                            observer.violations().toString());
        }

        private MatrixRunRecord recordOf(
                ExecutionOutcome outcome,
                RunAdjudication adjudication,
                PolicyRunHook hook,
                EnhancedExerciseEvidence ev,
                boolean rollingDecoded) {
            return new MatrixRunRecord(
                    scenarioId,
                    profile.label(),
                    entry.index(),
                    entry.seed(),
                    entry.seedHex(),
                    outcome.name(),
                    adjudication.name(),
                    hook.commandsExecuted(),
                    ev.maxMinerStationsOnOutpost(),
                    ev.automatedTradeRouteTransferred(),
                    ev.maxConcurrentUniversityCourses(),
                    ev.storageAlertObserved(),
                    ev.autosaveEnabled(),
                    rollingDecoded);
        }
    }
}
