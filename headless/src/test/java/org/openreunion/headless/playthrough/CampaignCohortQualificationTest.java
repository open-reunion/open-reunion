package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.headless.LiberationLandmark;
import org.openreunion.headless.LiberationPolicy;
import org.openreunion.headless.LiberationPolicyConfig;
import org.openreunion.headless.LiberationPolicyConfig.EnhancedExerciseEvidence;
import org.openreunion.headless.playthrough.PairedSeedManifest.CohortRole;
import org.openreunion.headless.playthrough.PlaythroughSuiteRunner.ConcurrencyLimit;
import org.openreunion.headless.playthrough.PlaythroughSuiteRunner.MediaRoots;
import org.openreunion.headless.playthrough.PlaythroughSuiteRunner.RunOptions;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.model.HeroId;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.SessionHealth;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignDiagnostics;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.testing.bundled.InMemorySaveStorage;

/**
 * Opt-in Gate C paired-seed qualification cohort verifying canonical {@code CLASSIC} and {@code ENHANCED} campaigns
 * across unseen held-out seeds at full throughput.
 *
 * <p>Tagged {@code qualification-cohort} so routine {@code :headless:test} excludes it; run explicitly via
 * {@code :headless:qualifyCampaignCohort}.
 */
@Tag("qualification-cohort")
class CampaignCohortQualificationTest {

    private static final String SEEDS_PROPERTY = "openreunion.cohort.seeds";
    private static final String PROFILE_PROPERTY = "openreunion.cohort.profile";
    private static final String REPORT_DIR_PROPERTY = "openreunion.cohort.reportDir";
    private static final int DEFAULT_SEED_COUNT = 50;
    private static final String DEFAULT_REPORT_DIR = "build/reports/qualification";
    private static final String POLICY_ID = "LiberationPolicy-v1";
    private static final long EXPECTED_PRIMARY_SEED = 808L;
    private static final long GATE_A_ENHANCED_SEED = 3013L;
    private static final long GATE_A_ENGLISH_CD_ENHANCED_SEED = 3014L;
    private static final long MAX_UNSIGNED_SEED = 0xFFFF_FFFFL;
    private static final Set<Long> EXCLUDED_SEEDS =
            Set.of(LiberationPlaythroughTest.PRIMARY_SEED, GATE_A_ENHANCED_SEED, GATE_A_ENGLISH_CD_ENHANCED_SEED);
    private static final int MAX_STEP_BUDGET = 600_000;
    private static final int CLEAN_EXIT_STEP_BUDGET = 16;
    private static final int TRAILING_COMMAND_LIMIT = 32;
    private static final String HOME_BODY_ID = "amnesty.p5";

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Paired unseen cohort seeds execute CLASSIC and ENHANCED profiles at full throughput with zero game defects, zero infrastructure failures, zero skips, and structured Gate C artefacts")
    void pairedSeedCohortQualificationGateC() {
        assertThat(LiberationPlaythroughTest.PRIMARY_SEED)
                .as("Canonical Gate A/B primary seed constant must remain 808")
                .isEqualTo(EXPECTED_PRIMARY_SEED);
        for (long excludedSeed : EXCLUDED_SEEDS) {
            assertThat(excludedSeed)
                    .as("Excluded Gate A/B seed must be a valid unsigned 32-bit value")
                    .isBetween(1L, MAX_UNSIGNED_SEED);
        }

        int seedCount = parseSeedCount(System.getProperty(SEEDS_PROPERTY));
        CohortProfile requestedProfile = CohortProfile.parse(System.getProperty(PROFILE_PROPERTY));
        Path reportDir = parseReportDir(System.getProperty(REPORT_DIR_PROPERTY));

        int developmentPrefixSize = Math.min(PairedSeedManifest.DEFAULT_DEVELOPMENT_PREFIX_SIZE, seedCount);
        PairedSeedManifest manifest = PairedSeedManifest.generate(
                seedCount, developmentPrefixSize, PairedSeedManifest.DEFAULT_GENERATOR_SEED, EXCLUDED_SEEDS, POLICY_ID);

        Path manifestPath = reportDir.resolve("cohort-manifest.json");
        manifest.writeTo(manifestPath);

        List<PlaythroughScenario> scenarios = new ArrayList<>();
        Map<String, ScenarioMeta> metaById = new LinkedHashMap<>();
        for (PairedSeedManifest.Entry entry : manifest.entries()) {
            if (requestedProfile.includesClassic()) {
                String id = String.format(Locale.ROOT, "classic-%03d-%s", entry.index(), entry.seedHex());
                scenarios.add(new CohortScenario(id, ScenarioProfile.CLASSIC, entry));
                metaById.put(
                        id, new ScenarioMeta(ScenarioProfile.CLASSIC, entry.role(), entry.index(), entry.seedHex()));
            }
            if (requestedProfile.includesEnhanced()) {
                String id = String.format(Locale.ROOT, "enhanced-%03d-%s", entry.index(), entry.seedHex());
                scenarios.add(new CohortScenario(id, ScenarioProfile.ENHANCED, entry));
                metaById.put(
                        id, new ScenarioMeta(ScenarioProfile.ENHANCED, entry.role(), entry.index(), entry.seedHex()));
            }
        }

        int expectedTotal = scenarios.size();
        ConcurrencyLimit concurrencyLimit =
                PlaythroughSuiteRunner.resolveMaxConcurrencyFromSystemProperty(new ConcurrencyLimit.FullThroughput());
        Path failuresDir = reportDir.resolve("failures");
        var progress = new ProgressReporter(expectedTotal);

        RunOptions options = RunOptions.builder()
                .concurrencyLimit(concurrencyLimit)
                .orderByEstimatedCost(true)
                .failureDiagnosticsDir(failuresDir)
                .onScenarioComplete(progress::record)
                .build();

        PlaythroughAssessmentReport report = PlaythroughSuiteRunner.run(
                scenarios,
                LiberationPlaythroughTest.CATALOGUE,
                NewGameSeedLoader.loadStandard(LiberationPlaythroughTest.CATALOGUE),
                tempDir.resolve("cohort-runs"),
                MediaRoots.syntheticOnly(),
                options);

        report.writeReportFiles(reportDir, "cohort-report");
        String statisticalSummary = buildStatisticalSummary(
                manifest, requestedProfile, seedCount, report, metaById, reportDir, manifestPath, failuresDir);
        Path reportMdPath = reportDir.resolve("cohort-report.md");
        Path summaryMdPath = reportDir.resolve("cohort-summary.md");
        writeText(summaryMdPath, statisticalSummary);
        appendText(reportMdPath, "\n" + statisticalSummary);

        System.out.println(statisticalSummary);
        System.out.println("Artefacts written:");
        System.out.println("  manifest: " + manifestPath);
        System.out.println("  json:     " + reportDir.resolve("cohort-report.json"));
        System.out.println("  markdown: " + reportMdPath);
        System.out.println("  summary:  " + summaryMdPath);
        System.out.println("  failures: " + failuresDir);

        assertThat(report.results())
                .as("Every requested cohort scenario must emit a verdict")
                .hasSize(expectedTotal);
        assertThat(report.countByClassification(PlaythroughClassification.GAME_DEFECT))
                .as("Gate C requires zero GAME_DEFECT verdicts; inspect %s", failuresDir)
                .isZero();
        assertThat(report.countByClassification(PlaythroughClassification.INFRASTRUCTURE_ADMISSION_FAILURE))
                .as("Gate C requires zero INFRASTRUCTURE_ADMISSION_FAILURE verdicts")
                .isZero();
        assertThat(report.skippedCount()).as("Gate C forbids silent skips").isZero();
    }

    private static int parseSeedCount(String raw) {
        if (raw == null) {
            return DEFAULT_SEED_COUNT;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(SEEDS_PROPERTY + " must be a positive integer, got blank");
        }
        int parsed;
        try {
            parsed = Integer.parseInt(trimmed);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(SEEDS_PROPERTY + " must be a positive integer, got '" + raw + "'", ex);
        }
        if (parsed < 1) {
            throw new IllegalArgumentException(SEEDS_PROPERTY + " must be >= 1, got " + parsed);
        }
        return parsed;
    }

    private static Path parseReportDir(String raw) {
        if (raw == null) {
            return Path.of(DEFAULT_REPORT_DIR);
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(REPORT_DIR_PROPERTY + " must not be blank");
        }
        return Path.of(trimmed);
    }

    private static void writeText(Path path, String content) {
        try {
            Path parent = path.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(path, content, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed writing cohort artefact to " + path, ex);
        }
    }

    private static void appendText(Path path, String content) {
        try {
            Files.writeString(
                    path, content, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed appending cohort summary to " + path, ex);
        }
    }

    private static String buildStatisticalSummary(
            PairedSeedManifest manifest,
            CohortProfile requestedProfile,
            int seedCount,
            PlaythroughAssessmentReport report,
            Map<String, ScenarioMeta> metaById,
            Path reportDir,
            Path manifestPath,
            Path failuresDir) {
        var sb = new StringBuilder();
        sb.append("## Gate C Cohort Statistical Summary\n\n");
        sb.append("- Policy ID: `").append(POLICY_ID).append("`\n");
        sb.append("- Generator seed: `").append(manifest.generatorSeedHex()).append("`\n");
        sb.append("- Seeds requested: ").append(seedCount).append('\n');
        sb.append("- Development prefix size: ")
                .append(manifest.developmentPrefixSize())
                .append('\n');
        sb.append("- Profile selection: `").append(requestedProfile.name()).append("`\n");
        sb.append("- Excluded Gate A/B seeds: `")
                .append(EXCLUDED_SEEDS.stream().sorted().toList())
                .append("`\n");
        sb.append("- Concurrency setting: `")
                .append(report.concurrencySetting())
                .append("` (workers=")
                .append(report.effectiveWorkerCount())
                .append(")\n");
        sb.append("- Wall clock: ").append(report.wallClockMillis()).append(" ms\n");
        sb.append("- Summed scenario time: ")
                .append(report.summedScenarioMillis())
                .append(" ms\n");
        sb.append("- Parallel speedup ratio: ")
                .append(String.format(Locale.ROOT, "%.2fx", report.parallelSpeedupRatio()))
                .append('\n');
        sb.append("- Report directory: `").append(reportDir).append("`\n");
        sb.append("- Manifest file: `").append(manifestPath).append("`\n");
        sb.append("- Failure diagnostics directory: `").append(failuresDir).append("`\n\n");

        sb.append("### By-Profile and Paired Aggregate Results\n\n");
        sb.append(
                "| Group | Requested | Executed | Verified | Policy Failure | Game Defect | Infra Failure | Skipped | Completion Rate | Mean (ms) | Throughput (/h) | Speedup | One-sided 95% UCB |\n");
        sb.append("| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |\n");
        if (requestedProfile.includesClassic()) {
            appendStatsRow(
                    sb,
                    computeStats(
                            "CLASSIC",
                            seedCount,
                            filterByProfile(report.results(), metaById, ScenarioProfile.CLASSIC),
                            report.wallClockMillis(),
                            true));
        }
        if (requestedProfile.includesEnhanced()) {
            appendStatsRow(
                    sb,
                    computeStats(
                            "ENHANCED",
                            seedCount,
                            filterByProfile(report.results(), metaById, ScenarioProfile.ENHANCED),
                            report.wallClockMillis(),
                            true));
        }
        long pairedRequested = requestedProfile == CohortProfile.BOTH ? seedCount * 2L : seedCount;
        appendStatsRow(
                sb,
                computeStats(
                        "PAIRED_ALL",
                        pairedRequested,
                        report.results(),
                        report.wallClockMillis(),
                        requestedProfile != CohortProfile.BOTH));

        sb.append("\n### Development vs Held-Out Breakdown\n\n");
        sb.append(
                "| Split | Requested | Executed | Verified | Policy Failure | Game Defect | Infra Failure | Skipped | Completion Rate | Mean (ms) |\n");
        sb.append("| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |\n");
        for (CohortRole role : CohortRole.values()) {
            long roleSeedCount = manifest.entries().stream()
                    .filter(entry -> entry.role() == role)
                    .count();
            long roleMultiplier = requestedProfile == CohortProfile.BOTH ? 2L : 1L;
            if (requestedProfile.includesClassic()) {
                appendRoleRow(
                        sb,
                        computeStats(
                                role.name() + " / CLASSIC",
                                roleSeedCount,
                                filterByRoleAndProfile(report.results(), metaById, role, ScenarioProfile.CLASSIC),
                                report.wallClockMillis(),
                                false));
            }
            if (requestedProfile.includesEnhanced()) {
                appendRoleRow(
                        sb,
                        computeStats(
                                role.name() + " / ENHANCED",
                                roleSeedCount,
                                filterByRoleAndProfile(report.results(), metaById, role, ScenarioProfile.ENHANCED),
                                report.wallClockMillis(),
                                false));
            }
            if (requestedProfile == CohortProfile.BOTH) {
                appendRoleRow(
                        sb,
                        computeStats(
                                role.name() + " / ALL",
                                roleSeedCount * roleMultiplier,
                                filterByRole(report.results(), metaById, role),
                                report.wallClockMillis(),
                                false));
            }
        }

        sb.append("\n### Statistical Qualification Notes\n\n");
        sb.append(
                "- When zero `GAME_DEFECT` and zero `INFRASTRUCTURE_ADMISSION_FAILURE` verdicts are observed across `n` executed runs of a single profile, the one-sided 95% upper confidence bound on per-run product failure probability is `1 - 0.05^(1/n)`.\n");
        if (requestedProfile == CohortProfile.BOTH) {
            sb.append(
                    "- When `profile=BOTH`, per-profile `Throughput (/h)` and `Speedup` share the combined suite `wallClockMillis`; `PAIRED_ALL` reports the true aggregate wall-clock throughput and speedup.\n");
        }
        sb.append(
                "- Paired `CLASSIC` and `ENHANCED` executions share identical seeds and are **not** independent observations; their counts are not pooled into a single binomial confidence bound.\n");
        sb.append(
                        "- Observing zero `GAME_DEFECT` verdicts does **not** prove a defect-free engine, does **not** bound human-play failure rates (all runs use the single automated policy `")
                .append(POLICY_ID)
                .append("`), and does **not** establish coverage across the 256-combination improvement matrix.\n");
        return sb.toString();
    }

    private static List<PlaythroughScenarioResult> filterByProfile(
            List<PlaythroughScenarioResult> results, Map<String, ScenarioMeta> metaById, ScenarioProfile profile) {
        return results.stream()
                .filter(result -> Objects.requireNonNull(metaById.get(result.scenarioId()))
                                .profile()
                        == profile)
                .toList();
    }

    private static List<PlaythroughScenarioResult> filterByRole(
            List<PlaythroughScenarioResult> results, Map<String, ScenarioMeta> metaById, CohortRole role) {
        return results.stream()
                .filter(result -> Objects.requireNonNull(metaById.get(result.scenarioId()))
                                .role()
                        == role)
                .toList();
    }

    private static List<PlaythroughScenarioResult> filterByRoleAndProfile(
            List<PlaythroughScenarioResult> results,
            Map<String, ScenarioMeta> metaById,
            CohortRole role,
            ScenarioProfile profile) {
        return results.stream()
                .filter(result -> {
                    ScenarioMeta meta = Objects.requireNonNull(metaById.get(result.scenarioId()));
                    return meta.role() == role && meta.profile() == profile;
                })
                .toList();
    }

    private static ProfileStats computeStats(
            String label,
            long requested,
            List<PlaythroughScenarioResult> subset,
            long wallClockMillis,
            boolean computeConfidenceBound) {
        long verified = 0L;
        long policyFailure = 0L;
        long gameDefect = 0L;
        long infraFailure = 0L;
        long skipped = 0L;
        long totalElapsedMillis = 0L;
        for (PlaythroughScenarioResult result : subset) {
            if (result.status() == PlaythroughStatus.SKIPPED) {
                skipped++;
                continue;
            }
            totalElapsedMillis += result.elapsedMillis();
            switch (result.classification()) {
                case VERIFIED -> verified++;
                case POLICY_FAILURE -> policyFailure++;
                case GAME_DEFECT -> gameDefect++;
                case INFRASTRUCTURE_ADMISSION_FAILURE -> infraFailure++;
            }
        }
        long executed = verified + policyFailure + gameDefect + infraFailure;
        double completionRate = executed > 0L ? (double) verified / executed : 0.0;
        double meanMillis = executed > 0L ? (double) totalElapsedMillis / executed : 0.0;
        double throughputPerHour = wallClockMillis > 0L ? (double) executed * 3_600_000.0 / wallClockMillis : 0.0;
        double parallelSpeedupRatio = wallClockMillis > 0L ? (double) totalElapsedMillis / wallClockMillis : 1.0;
        OptionalDouble upper95Bound = computeConfidenceBound && gameDefect == 0L && infraFailure == 0L && executed > 0L
                ? OptionalDouble.of(1.0 - Math.pow(0.05, 1.0 / executed))
                : OptionalDouble.empty();
        return new ProfileStats(
                label,
                requested,
                executed,
                verified,
                policyFailure,
                gameDefect,
                infraFailure,
                skipped,
                completionRate,
                meanMillis,
                throughputPerHour,
                parallelSpeedupRatio,
                upper95Bound);
    }

    private static void appendStatsRow(StringBuilder sb, ProfileStats stats) {
        String ucb = stats.upper95FailureBound().isPresent()
                ? String.format(
                        Locale.ROOT, "%.2f%%", stats.upper95FailureBound().getAsDouble() * 100.0)
                : "n/a";
        sb.append(String.format(
                Locale.ROOT,
                "| %s | %d | %d | %d | %d | %d | %d | %d | %.1f%% | %.1f | %.1f | %.2fx | %s |\n",
                stats.label(),
                stats.requested(),
                stats.executed(),
                stats.verified(),
                stats.policyFailure(),
                stats.gameDefect(),
                stats.infraFailure(),
                stats.skipped(),
                stats.completionRate() * 100.0,
                stats.meanMillis(),
                stats.throughputPerHour(),
                stats.parallelSpeedupRatio(),
                ucb));
    }

    private static void appendRoleRow(StringBuilder sb, ProfileStats stats) {
        sb.append(String.format(
                Locale.ROOT,
                "| %s | %d | %d | %d | %d | %d | %d | %d | %.1f%% | %.1f |\n",
                stats.label(),
                stats.requested(),
                stats.executed(),
                stats.verified(),
                stats.policyFailure(),
                stats.gameDefect(),
                stats.infraFailure(),
                stats.skipped(),
                stats.completionRate() * 100.0,
                stats.meanMillis()));
    }

    private enum CohortProfile {
        BOTH,
        CLASSIC,
        ENHANCED;

        boolean includesClassic() {
            return this == BOTH || this == CLASSIC;
        }

        boolean includesEnhanced() {
            return this == BOTH || this == ENHANCED;
        }

        static CohortProfile parse(String raw) {
            if (raw == null) {
                return BOTH;
            }
            String trimmed = raw.trim();
            if (trimmed.isEmpty()) {
                throw new IllegalArgumentException(PROFILE_PROPERTY + " must be BOTH, CLASSIC, or ENHANCED, got blank");
            }
            return switch (trimmed.toUpperCase(Locale.ROOT)) {
                case "BOTH" -> BOTH;
                case "CLASSIC" -> CLASSIC;
                case "ENHANCED" -> ENHANCED;
                default ->
                    throw new IllegalArgumentException(
                            PROFILE_PROPERTY + " must be BOTH, CLASSIC, or ENHANCED, got '" + raw + "'");
            };
        }
    }

    private enum ScenarioProfile {
        CLASSIC,
        ENHANCED
    }

    private record ScenarioMeta(ScenarioProfile profile, CohortRole role, int entryIndex, String seedHex) {}

    private record ProfileStats(
            String label,
            long requested,
            long executed,
            long verified,
            long policyFailure,
            long gameDefect,
            long infraFailure,
            long skipped,
            double completionRate,
            double meanMillis,
            double throughputPerHour,
            double parallelSpeedupRatio,
            OptionalDouble upper95FailureBound) {}

    private static final class ProgressReporter {
        private final int total;
        private final long startNanos;
        private final AtomicInteger done = new AtomicInteger();
        private final AtomicInteger passed = new AtomicInteger();
        private final AtomicInteger policyFailed = new AtomicInteger();
        private final AtomicInteger defected = new AtomicInteger();
        private final AtomicInteger infraFailed = new AtomicInteger();
        private final AtomicInteger skipped = new AtomicInteger();

        private ProgressReporter(int total) {
            this.total = total;
            this.startNanos = System.nanoTime();
        }

        private void record(PlaythroughScenarioResult result) {
            int completed = done.incrementAndGet();
            if (result.status() == PlaythroughStatus.PASSED) {
                passed.incrementAndGet();
            } else if (result.status() == PlaythroughStatus.SKIPPED) {
                skipped.incrementAndGet();
            } else if (result.classification() == PlaythroughClassification.POLICY_FAILURE) {
                policyFailed.incrementAndGet();
            } else if (result.classification() == PlaythroughClassification.INFRASTRUCTURE_ADMISSION_FAILURE) {
                infraFailed.incrementAndGet();
            } else {
                defected.incrementAndGet();
            }
            double wallSeconds = (System.nanoTime() - startNanos) / 1_000_000_000.0;
            double etaSeconds = completed > 0 ? (wallSeconds / completed) * (total - completed) : 0.0;
            System.out.printf(
                    Locale.ROOT,
                    "[%d/%d] %s %s %s %dms (passed=%d policyFail=%d defect=%d infra=%d skipped=%d, wall=%.1fs, eta=%.1fs)%n",
                    completed,
                    total,
                    result.scenarioId(),
                    result.status(),
                    result.classification(),
                    result.elapsedMillis(),
                    passed.get(),
                    policyFailed.get(),
                    defected.get(),
                    infraFailed.get(),
                    skipped.get(),
                    wallSeconds,
                    etaSeconds);
        }
    }

    private static final class CohortScenario implements PlaythroughScenario {
        private final String scenarioId;
        private final ScenarioProfile profile;
        private final PairedSeedManifest.Entry entry;
        private final ImprovementSelections improvements;
        private final LiberationPolicyConfig policyConfig;

        private CohortScenario(String scenarioId, ScenarioProfile profile, PairedSeedManifest.Entry entry) {
            this.scenarioId = scenarioId;
            this.profile = profile;
            this.entry = entry;
            if (profile == ScenarioProfile.CLASSIC) {
                this.improvements = ImprovementSelections.allOff();
                this.policyConfig = LiberationPolicyConfig.classic(HeroId.HERO_ONE);
            } else {
                this.improvements = ImprovementSelections.allOn();
                this.policyConfig = LiberationPolicyConfig.enhanced(HeroId.HERO_ONE);
            }
        }

        @Override
        public String scenarioId() {
            return scenarioId;
        }

        @Override
        public String description() {
            return profile + " " + entry.role() + " cohort run seed " + entry.seedHex();
        }

        @Override
        public PlaythroughMediaMode mediaMode() {
            return PlaythroughMediaMode.SYNTHETIC;
        }

        @Override
        public long seed() {
            return entry.seed();
        }

        @Override
        public int estimatedCostWeight() {
            return profile == ScenarioProfile.ENHANCED ? 2 : 1;
        }

        @Override
        public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) {
            SaveStorage saveStorage =
                    profile == ScenarioProfile.ENHANCED ? new InMemorySaveStorage() : SaveStorage.unavailable();
            PlaySession session = context.createSyntheticSession(improvements, entry.seed(), saveStorage);
            var policy = new LiberationPolicy(policyConfig);

            RunResult result;
            try {
                result = policy.advanceUntil(
                        session,
                        LiberationLandmark.VICTORY_ENDING,
                        proj -> proj.activeScreen() == NavigationScreen.DEFEAT_ENDING,
                        MAX_STEP_BUDGET);
            } catch (AssertionError | RuntimeException error) {
                return PlaythroughScenarioResult.failed(
                        this,
                        PlaythroughClassification.GAME_DEFECT,
                        "Unhandled error during " + profile + " cohort run: "
                                + error.getClass().getSimpleName(),
                        buildErrorDetail(error, session, List.of()));
            }

            if (result.projection().health() == SessionHealth.SESSION_FAULTED) {
                return PlaythroughScenarioResult.failed(
                        this,
                        PlaythroughClassification.GAME_DEFECT,
                        "Session faulted during " + profile + " cohort run",
                        buildFailureContext(
                                result.projection(), session, result.commands(), result.detail(), "SESSION_FAULTED"));
            }

            if (!result.stopped()) {
                String detail = result.detail() != null ? result.detail() : "";
                if (result.projection().activeScreen() == NavigationScreen.EXITED
                        || detail.contains("Session exited unexpectedly")) {
                    return PlaythroughScenarioResult.failed(
                            this,
                            PlaythroughClassification.GAME_DEFECT,
                            "Unexpected premature exit before VICTORY_ENDING (" + profile + ", " + entry.role() + ")",
                            buildFailureContext(
                                    result.projection(), session, result.commands(), detail, "UNEXPECTED_EXIT"));
                }
                if (result.projection().activeScreen() == NavigationScreen.DEFEAT_ENDING
                        || detail.contains("Reached DEFEAT_ENDING")) {
                    return PlaythroughScenarioResult.failed(
                            this,
                            PlaythroughClassification.POLICY_FAILURE,
                            "Reached DEFEAT_ENDING while HEALTHY (" + profile + ", " + entry.role() + ")",
                            buildFailureContext(
                                    result.projection(), session, result.commands(), detail, "DEFEAT_ENDING"));
                }
                if (isCommandRejection(detail)) {
                    return PlaythroughScenarioResult.failed(
                            this,
                            PlaythroughClassification.GAME_DEFECT,
                            "Command rejected during " + profile + " cohort run (" + entry.role() + ")",
                            buildFailureContext(
                                    result.projection(), session, result.commands(), detail, "COMMAND_REJECTED"));
                }
                return PlaythroughScenarioResult.failed(
                        this,
                        PlaythroughClassification.POLICY_FAILURE,
                        "Step budget exhausted before VICTORY_ENDING (" + profile + ", " + entry.role() + ")",
                        buildFailureContext(
                                result.projection(), session, result.commands(), detail, "STEP_BUDGET_EXHAUSTED"));
            }

            if (result.projection().activeScreen() == NavigationScreen.DEFEAT_ENDING) {
                return PlaythroughScenarioResult.failed(
                        this,
                        PlaythroughClassification.POLICY_FAILURE,
                        "Reached DEFEAT_ENDING while HEALTHY (" + profile + ", " + entry.role() + ")",
                        buildFailureContext(
                                result.projection(), session, result.commands(), result.detail(), "DEFEAT_ENDING"));
            }

            try {
                LiberationPlaythroughTest.assertSettledEarthVictory(session);
            } catch (AssertionError | RuntimeException defect) {
                return PlaythroughScenarioResult.failed(
                        this,
                        PlaythroughClassification.GAME_DEFECT,
                        "Victory settlement invariant failure (" + profile + "): "
                                + defect.getClass().getSimpleName(),
                        buildErrorDetail(defect, session, result.commands()));
            }

            RunResult exitResult;
            try {
                exitResult = policy.advanceTo(session, LiberationLandmark.CLEAN_EXIT, CLEAN_EXIT_STEP_BUDGET);
            } catch (AssertionError | RuntimeException defect) {
                return PlaythroughScenarioResult.failed(
                        this,
                        PlaythroughClassification.GAME_DEFECT,
                        "Unhandled error during clean exit (" + profile + "): "
                                + defect.getClass().getSimpleName(),
                        buildErrorDetail(defect, session, result.commands()));
            }

            var allCommands = new ArrayList<GameCommand>(
                    result.commands().size() + exitResult.commands().size());
            allCommands.addAll(result.commands());
            allCommands.addAll(exitResult.commands());

            if (exitResult.projection().health() == SessionHealth.SESSION_FAULTED
                    || !exitResult.stopped()
                    || exitResult.projection().activeScreen() != NavigationScreen.EXITED) {
                return PlaythroughScenarioResult.failed(
                        this,
                        PlaythroughClassification.GAME_DEFECT,
                        "Did not reach EXITED cleanly after settled victory (" + profile + ")",
                        buildFailureContext(
                                exitResult.projection(),
                                session,
                                allCommands,
                                exitResult.detail(),
                                "CLEAN_EXIT_FAILED"));
            }

            int elapsedHours =
                    result.projection().campaign() instanceof CampaignView.Active active ? active.elapsedHours() : -1;
            String summary = String.format(
                    Locale.ROOT,
                    "%s %s %s (%d cmds, hour=%d)",
                    profile,
                    entry.role(),
                    policyConfig.policyId(),
                    allCommands.size(),
                    elapsedHours);
            if (profile == ScenarioProfile.ENHANCED) {
                EnhancedExerciseEvidence evidence = policy.enhancedEvidence();
                boolean rollingSaved = saveStorage.read(new SaveSlot.RollingSlot(), context.catalogue())
                        instanceof SaveStorage.LoadResult.Loaded;
                String bodySuffix =
                        evidence.stationExpansionBodyId().isEmpty() ? "" : "@" + evidence.stationExpansionBodyId();
                summary += String.format(
                        Locale.ROOT,
                        " [uni=%d, miners=%d%s, trade=%s, alert=%s, autosave=%s, rollingSaved=%s]",
                        evidence.maxConcurrentUniversityCourses(),
                        evidence.maxMinerStationsOnOutpost(),
                        bodySuffix,
                        evidence.automatedTradeRouteTransferred(),
                        evidence.storageAlertObserved(),
                        evidence.autosaveEnabled(),
                        rollingSaved);
            }
            return PlaythroughScenarioResult.passed(this, allCommands.size(), 2, summary);
        }

        private static boolean isCommandRejection(String detail) {
            if (detail.contains("Rejected command") || detail.contains("Intro command rejected")) {
                return true;
            }
            return detail.startsWith("Prefix stalled before ")
                    && !detail.contains("Step budget")
                    && !detail.contains("DEFEAT_ENDING");
        }

        private String buildErrorDetail(Throwable error, PlaySession session, List<GameCommand> commands) {
            var errorText = new StringBuilder();
            Throwable current = error;
            int depth = 0;
            while (current != null && depth < 5) {
                if (depth > 0) {
                    errorText.append(" | causedBy=");
                }
                errorText.append(current.getClass().getName());
                String message = current.getMessage();
                if (message != null && !message.isBlank()) {
                    errorText.append(": ").append(message);
                }
                current = current.getCause();
                depth++;
            }
            SessionProjection projection = null;
            try {
                projection = session.gateway().readProjection();
            } catch (RuntimeException readoutError) {
                errorText
                        .append(" | projectionReadoutFailed=")
                        .append(readoutError.getClass().getName());
                if (readoutError.getMessage() != null
                        && !readoutError.getMessage().isBlank()) {
                    errorText.append(": ").append(readoutError.getMessage());
                }
            }
            return buildFailureContext(projection, session, commands, errorText.toString(), "THROWABLE");
        }

        private String buildFailureContext(
                SessionProjection projection,
                PlaySession session,
                List<GameCommand> commands,
                String detail,
                String reason) {
            var sb = new StringBuilder();
            sb.append("reason=").append(reason);
            sb.append(", seed=")
                    .append(entry.seed())
                    .append(" (")
                    .append(entry.seedHex())
                    .append(')');
            sb.append(", role=").append(entry.role());
            sb.append(", profile=").append(profile);
            sb.append(", manifestPolicy=").append(POLICY_ID);
            sb.append(", policyId=").append(policyConfig.policyId());
            if (projection != null) {
                sb.append(", health=").append(projection.health());
                sb.append(", activeScreen=").append(projection.activeScreen());
                if (projection.campaign() instanceof CampaignView.Active active) {
                    sb.append(", storyGrade=").append(active.storyGrade());
                    sb.append(", elapsedHours=").append(active.elapsedHours());
                    sb.append(", terminalOutcome=").append(active.economy().terminalOutcome());
                    sb.append(", credits=").append(active.resources().credits());
                    active.economy().body(HOME_BODY_ID).ifPresent(home -> appendHomeSummary(sb, home));
                }
            } else {
                sb.append(", projection=unavailable");
            }
            try {
                session.campaignDiagnostics().ifPresent(diag -> appendDiagnostics(sb, diag));
            } catch (RuntimeException diagError) {
                sb.append(", diagnosticsError=").append(diagError.getClass().getName());
            }
            int fromIndex = Math.max(0, commands.size() - TRAILING_COMMAND_LIMIT);
            sb.append(", totalCommands=").append(commands.size());
            sb.append(", trailingCommands=").append(commands.subList(fromIndex, commands.size()));
            if (detail != null && !detail.isBlank()) {
                sb.append(", detail=").append(detail);
            }
            return sb.toString();
        }

        private static void appendHomeSummary(StringBuilder sb, BodyEconomyView home) {
            sb.append(", homePop=").append(home.population());
            sb.append(", homeMorale=").append(String.format(Locale.ROOT, "%.2f", home.morale()));
            sb.append(", homeShortages=food:")
                    .append(home.foodShortage())
                    .append("/housing:")
                    .append(home.housingShortage())
                    .append("/hospital:")
                    .append(home.hospitalShortage())
                    .append("/medicine:")
                    .append(home.medicineShortage())
                    .append("/stadium:")
                    .append(home.stadiumShortage())
                    .append("/university:")
                    .append(home.universityShortage());
        }

        private static void appendDiagnostics(StringBuilder sb, CampaignDiagnostics diag) {
            sb.append(", rngState=").append(String.format(Locale.ROOT, "0x%016X", diag.randomState()));
            sb.append(", rngDraws=").append(diag.gameplayDraws());
        }
    }
}
