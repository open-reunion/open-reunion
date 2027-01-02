package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Assumptions;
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
import org.openreunion.headless.playthrough.FailureDiagnosticsStore.FailureBundleV2;
import org.openreunion.headless.playthrough.PairedSeedManifest.CohortRole;
import org.openreunion.headless.playthrough.PlaythroughSuiteRunner.ConcurrencyLimit;
import org.openreunion.headless.playthrough.PlaythroughSuiteRunner.MediaRoots;
import org.openreunion.headless.playthrough.PlaythroughSuiteRunner.RunOptions;
import org.openreunion.headless.playthrough.QualificationReportV2.DiagnosticSnapshotDto;
import org.openreunion.headless.playthrough.QualificationReportV2.ExecutionSummary;
import org.openreunion.headless.playthrough.QualificationReportV2.Provenance;
import org.openreunion.headless.playthrough.QualificationReportV2.ScenarioEntry;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaAdmissionResult;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.model.HeroId;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.SessionHealth;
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
    static final String MEDIA_MODE_PROPERTY = "openreunion.cohort.mediaMode";
    private static final String MANIFEST_PROPERTY = "openreunion.cohort.manifest";
    private static final String GENERATOR_SEED_PROPERTY = "openreunion.cohort.generatorSeed";
    private static final String DEV_PREFIX_PROPERTY = "openreunion.cohort.devPrefix";
    private static final int DEFAULT_SEED_COUNT = 50;
    private static final String DEFAULT_REPORT_DIR = "build/reports/qualification";
    private static final String POLICY_ID = "LiberationPolicy-v1.1-qual";
    private static final MediaRecipe REAL_MEDIA_RECIPE = MediaManifestLoader.loadDefault();
    private static final long EXPECTED_PRIMARY_SEED = 808L;
    private static final Set<Long> EXCLUDED_SEEDS = ExposedSeedsRegistry.allExposedSeeds();
    private static final int MAX_STEP_BUDGET = 600_000;
    private static final String HOME_BODY_ID = "amnesty.p5";

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Paired unseen cohort seeds execute CLASSIC and ENHANCED profiles at full throughput with zero engine defects, zero unadjudicated anomalies, zero skips, and Schema v2 Gate C artefacts")
    void pairedSeedCohortQualificationGateC() {
        assertThat(LiberationPlaythroughTest.PRIMARY_SEED)
                .as("Canonical Gate A/B primary seed constant must remain 808")
                .isEqualTo(EXPECTED_PRIMARY_SEED);
        assertThat(EXCLUDED_SEEDS)
                .as("ExposedSeedsRegistry must exclude canonical Gate A/B seeds")
                .contains(LiberationPlaythroughTest.PRIMARY_SEED, 3013L, 3014L);

        CohortProfile requestedProfile = CohortProfile.parse(System.getProperty(PROFILE_PROPERTY));
        PlaythroughMediaMode mediaMode = parseMediaMode(System.getProperty(MEDIA_MODE_PROPERTY));
        assumeMediaAvailable(mediaMode);
        Path reportDir = parseReportDir(System.getProperty(REPORT_DIR_PROPERTY));
        String livePolicySourceSha256 = PolicySourceHasher.computeCurrentSha256();

        PairedSeedManifest manifest;
        String manifestProp = System.getProperty(MANIFEST_PROPERTY);
        if (manifestProp != null && !manifestProp.isBlank()) {
            manifest = PairedSeedManifest.loadFrom(Path.of(manifestProp.trim()));
            manifest.verifyPolicySourceFreeze(livePolicySourceSha256);
            manifest.verifyHeldOutDisjointFromExposed(EXCLUDED_SEEDS);
        } else {
            int seedCount = parseSeedCount(System.getProperty(SEEDS_PROPERTY));
            String generatorSeedProp = System.getProperty(GENERATOR_SEED_PROPERTY);
            boolean customGeneratorSeed = generatorSeedProp != null && !generatorSeedProp.isBlank();
            long generatorSeed = parseGeneratorSeed(generatorSeedProp);
            int developmentPrefixSize =
                    parseDevelopmentPrefixSize(System.getProperty(DEV_PREFIX_PROPERTY), seedCount, customGeneratorSeed);
            manifest = PairedSeedManifest.generate(
                    seedCount, developmentPrefixSize, generatorSeed, EXCLUDED_SEEDS, POLICY_ID, livePolicySourceSha256);
        }
        int seedCount = manifest.entries().size();
        String manifestSha256 = manifest.sha256();

        Path manifestPath = reportDir.resolve("cohort-manifest.json");
        manifest.writeTo(manifestPath);

        Path failuresDir = reportDir.resolve("failures");
        if (requestedProfile.includesClassic()) {
            FailureDiagnosticsStore.prepareProfileDir(failuresDir, "classic", manifestSha256);
        }
        if (requestedProfile.includesEnhanced()) {
            FailureDiagnosticsStore.prepareProfileDir(failuresDir, "enhanced", manifestSha256);
        }

        var v2Entries = new ConcurrentHashMap<String, ScenarioEntry>();
        var enhancedMetrics = new ConcurrentHashMap<String, EnhancedCohortMetrics>();
        List<PlaythroughScenario> scenarios = new ArrayList<>();
        Map<String, ScenarioMeta> metaById = new LinkedHashMap<>();
        for (PairedSeedManifest.Entry entry : manifest.entries()) {
            if (requestedProfile.includesClassic()) {
                String id = String.format(Locale.ROOT, "classic-%03d-%s", entry.index(), entry.seedHex());
                scenarios.add(new CohortScenario(
                        id,
                        ScenarioProfile.CLASSIC,
                        entry,
                        mediaMode,
                        manifestSha256,
                        livePolicySourceSha256,
                        failuresDir,
                        v2Entries,
                        enhancedMetrics));
                metaById.put(
                        id, new ScenarioMeta(ScenarioProfile.CLASSIC, entry.role(), entry.index(), entry.seedHex()));
            }
            if (requestedProfile.includesEnhanced()) {
                String id = String.format(Locale.ROOT, "enhanced-%03d-%s", entry.index(), entry.seedHex());
                scenarios.add(new CohortScenario(
                        id,
                        ScenarioProfile.ENHANCED,
                        entry,
                        mediaMode,
                        manifestSha256,
                        livePolicySourceSha256,
                        failuresDir,
                        v2Entries,
                        enhancedMetrics));
                metaById.put(
                        id, new ScenarioMeta(ScenarioProfile.ENHANCED, entry.role(), entry.index(), entry.seedHex()));
            }
        }

        int expectedTotal = scenarios.size();
        ConcurrencyLimit concurrencyLimit =
                PlaythroughSuiteRunner.resolveMaxConcurrencyFromSystemProperty(new ConcurrencyLimit.FullThroughput());
        var progress = new ProgressReporter(expectedTotal);

        MediaRoots mediaRoots = MediaEditionSupport.mediaRoots();
        String admittedMediaDigest = "synthetic-no-media";
        if (mediaMode == PlaythroughMediaMode.PROCEDURAL_SYNTHETIC) {
            var fixture = ProceduralSyntheticMediaFixture.materialise(
                    tempDir.resolve("procedural-synthetic-media"), LiberationPlaythroughTest.CATALOGUE);
            mediaRoots = mediaRoots.withProceduralFixture(fixture);
            admittedMediaDigest = fixture.admittedMediaDigest();
        } else if (mediaMode == PlaythroughMediaMode.FLOPPY || mediaMode == PlaythroughMediaMode.ENGLISH_CD) {
            Path root = MediaEditionSupport.resolveMediaDir(mediaMode);
            MediaAdmissionResult admission = MediaAdmission.admit(root, REAL_MEDIA_RECIPE);
            if (!(admission instanceof MediaAdmissionResult.Admitted(AdmittedMediaSet admitted))) {
                throw new IllegalStateException("Media admission rejected for " + mediaMode + ": " + admission);
            }
            admittedMediaDigest = ProceduralSyntheticMediaFixture.computeAdmittedMediaDigest(admitted);
        }

        RunOptions options = RunOptions.builder()
                .concurrencyLimit(concurrencyLimit)
                .orderByEstimatedCost(true)
                .onScenarioComplete(progress::record)
                .build();

        PlaythroughAssessmentReport report = PlaythroughSuiteRunner.run(
                scenarios,
                LiberationPlaythroughTest.CATALOGUE,
                NewGameSeedLoader.loadStandard(LiberationPlaythroughTest.CATALOGUE),
                tempDir.resolve("cohort-runs"),
                mediaRoots,
                options);

        // Build and write structured Qualification Report Schema v2 (zero prose parsing, zero host paths).
        var gitInfo = readGitProvenance();
        var provenance = new Provenance(
                gitInfo.sha(),
                gitInfo.treeHash(),
                gitInfo.dirty(),
                System.getProperty("java.version", "unknown"),
                System.getProperty("os.name", "unknown"),
                System.getProperty("os.arch", "unknown"),
                System.getProperty("openreunion.buildVersion", "dev"),
                QualificationReportV2.SAVE_FORMAT_REVISION,
                QualificationReportV2.HARNESS_VERSION,
                POLICY_ID,
                livePolicySourceSha256,
                manifestSha256,
                manifest.samplingProtocol(),
                LiberationPlaythroughTest.CATALOGUE.semanticFingerprint(),
                QualificationReportV2.schemaMediaMode(mediaMode),
                QualificationReportV2.mediaDisclaimerFor(mediaMode),
                admittedMediaDigest);
        long speedupHundredths = Math.round(report.parallelSpeedupRatio() * 100.0);
        var execution = new ExecutionSummary(
                report.concurrencySetting(),
                report.effectiveWorkerCount(),
                report.wallClockMillis(),
                report.summedScenarioMillis(),
                speedupHundredths,
                ".",
                "cohort-manifest.json");
        List<ScenarioEntry> finalEntries = assembleScenarioEntries(report.results(), metaById, v2Entries);
        assertThat(finalEntries)
                .as("QualificationReportV2 must record every requested scenario verdict 1:1")
                .hasSize(expectedTotal);
        QualificationReportV2 reportV2 = QualificationReportV2.build(provenance, execution, finalEntries);
        reportV2.writeTo(reportDir, "cohort-report");

        String statisticalSummary = buildStatisticalSummary(
                manifest, requestedProfile, mediaMode, seedCount, report, metaById, reportDir, enhancedMetrics);
        Path reportMdPath = reportDir.resolve("cohort-report.md");
        Path summaryMdPath = reportDir.resolve("cohort-summary.md");
        writeText(summaryMdPath, statisticalSummary);
        appendText(reportMdPath, "\n" + statisticalSummary);

        System.out.println(statisticalSummary);
        System.out.println("Artefacts written (relative to reportDir):");
        System.out.println("  manifest: cohort-manifest.json");
        System.out.println("  json:     cohort-report.json (schema v2)");
        System.out.println("  markdown: cohort-report.md");
        System.out.println("  summary:  cohort-summary.md");
        System.out.println("  failures: failures/{classic,enhanced}/");

        assertThat(report.results())
                .as("Every requested cohort scenario must emit a verdict")
                .hasSize(expectedTotal);
        assertThat(report.countByAdjudication(RunAdjudication.ENGINE_DEFECT))
                .as("Gate C requires zero ENGINE_DEFECT verdicts; inspect %s", failuresDir)
                .isZero();
        assertThat(report.countByAdjudication(RunAdjudication.INFRASTRUCTURE_BLOCKED))
                .as("Gate C requires zero INFRASTRUCTURE_BLOCKED verdicts")
                .isZero();
        assertThat(report.countByAdjudication(RunAdjudication.UNADJUDICATED_ANOMALY))
                .as("Gate C requires zero UNADJUDICATED_ANOMALY verdicts; inspect %s", failuresDir)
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

    static long parseGeneratorSeed(String raw) {
        if (raw == null) {
            return PairedSeedManifest.DEFAULT_GENERATOR_SEED;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(GENERATOR_SEED_PROPERTY + " must be 'random' or hex, got blank");
        }
        if ("random".equalsIgnoreCase(trimmed)) {
            return new SecureRandom().nextLong();
        }
        String hexDigits = trimmed.startsWith("0x") || trimmed.startsWith("0X") ? trimmed.substring(2) : trimmed;
        String normalised = hexDigits.replace("_", "");
        if (normalised.isEmpty()) {
            throw new IllegalArgumentException(
                    GENERATOR_SEED_PROPERTY + " must be 'random' or a valid 64-bit hex seed, got '" + raw + "'");
        }
        try {
            return Long.parseUnsignedLong(normalised, 16);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(
                    GENERATOR_SEED_PROPERTY + " must be 'random' or a valid 64-bit hex seed, got '" + raw + "'", ex);
        }
    }

    static int parseDevelopmentPrefixSize(String raw, int seedCount, boolean customGeneratorSeed) {
        if (raw == null) {
            return customGeneratorSeed ? 0 : Math.min(PairedSeedManifest.DEFAULT_DEVELOPMENT_PREFIX_SIZE, seedCount);
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(DEV_PREFIX_PROPERTY + " must be a non-negative integer, got blank");
        }
        int parsed;
        try {
            parsed = Integer.parseInt(trimmed);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(
                    DEV_PREFIX_PROPERTY + " must be a non-negative integer, got '" + raw + "'", ex);
        }
        if (parsed < 0 || parsed > seedCount) {
            throw new IllegalArgumentException(
                    DEV_PREFIX_PROPERTY + " must be within [0, " + seedCount + "], got " + parsed);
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

    static void assumeMediaAvailable(PlaythroughMediaMode mediaMode) {
        if (mediaMode == PlaythroughMediaMode.FLOPPY || mediaMode == PlaythroughMediaMode.ENGLISH_CD) {
            Assumptions.assumeTrue(
                    MediaEditionSupport.isAvailable(mediaMode),
                    () -> "Skipping cohort run for mediaMode=" + mediaMode
                            + " because its original media directory system property is unset or missing");
        }
    }

    static PlaythroughMediaMode parseMediaMode(String raw) {
        if (raw == null) {
            return PlaythroughMediaMode.PROCEDURAL_SYNTHETIC;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(
                    MEDIA_MODE_PROPERTY + " must be floppy, cd, procedural, or synthetic, got blank");
        }
        return switch (trimmed.toLowerCase(Locale.ROOT)) {
            case "floppy" -> PlaythroughMediaMode.FLOPPY;
            case "cd", "english-cd", "english_cd" -> PlaythroughMediaMode.ENGLISH_CD;
            case "procedural", "procedural-synthetic", "procedural_synthetic" ->
                PlaythroughMediaMode.PROCEDURAL_SYNTHETIC;
            case "synthetic" -> PlaythroughMediaMode.SYNTHETIC;
            default ->
                throw new IllegalArgumentException(
                        MEDIA_MODE_PROPERTY + " must be floppy, cd, procedural, or synthetic, got '" + raw + "'");
        };
    }

    static String relativiseForReport(Path reportDir, Path target) {
        Path normBase = reportDir.toAbsolutePath().normalize();
        Path normTarget = target.toAbsolutePath().normalize();
        if (normBase.equals(normTarget)) {
            return ".";
        }
        if (normTarget.startsWith(normBase)) {
            return normBase.relativize(normTarget).toString().replace('\\', '/');
        }
        Path cwd = Path.of("").toAbsolutePath().normalize();
        if (normTarget.startsWith(cwd)) {
            return cwd.relativize(normTarget).toString().replace('\\', '/');
        }
        return normTarget.getFileName() != null ? normTarget.getFileName().toString() : ".";
    }

    static String buildStatisticalSummary(
            PairedSeedManifest manifest,
            CohortProfile requestedProfile,
            PlaythroughMediaMode mediaMode,
            int seedCount,
            PlaythroughAssessmentReport report,
            Map<String, ScenarioMeta> metaById,
            Path reportDir) {
        return buildStatisticalSummary(
                manifest, requestedProfile, mediaMode, seedCount, report, metaById, reportDir, Map.of());
    }

    static String buildStatisticalSummary(
            PairedSeedManifest manifest,
            CohortProfile requestedProfile,
            PlaythroughMediaMode mediaMode,
            int seedCount,
            PlaythroughAssessmentReport report,
            Map<String, ScenarioMeta> metaById,
            Path reportDir,
            Map<String, EnhancedCohortMetrics> enhancedMetrics) {
        var sb = new StringBuilder();
        sb.append("## Gate C Cohort Statistical Summary\n\n");
        sb.append("- Policy ID: `").append(POLICY_ID).append("`\n");
        sb.append("- Media mode: `").append(mediaMode.name()).append("`\n");
        sb.append("- Generator seed: `").append(manifest.generatorSeedHex()).append("`\n");
        sb.append("- Seeds requested: ").append(seedCount).append('\n');
        sb.append("- Development prefix size: ")
                .append(manifest.developmentPrefixSize())
                .append('\n');
        sb.append("- Profile selection: `").append(requestedProfile.name()).append("`\n");
        sb.append("- Excluded exposed seeds: ")
                .append(EXCLUDED_SEEDS.size())
                .append(" (sha256=")
                .append(ExposedSeedsRegistry.sha256().substring(0, 16))
                .append("...)\n");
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
        String displayReportDir = reportDir.isAbsolute()
                ? relativiseForReport(reportDir, reportDir)
                : reportDir.normalize().toString().replace('\\', '/');
        sb.append("- Report directory: `").append(displayReportDir).append("`\n");
        sb.append("- Manifest file: `cohort-manifest.json`\n");
        sb.append("- Failure diagnostics directory: `failures`\n\n");

        sb.append("### By-Profile and Paired Aggregate Results\n\n");
        sb.append(
                "| Group | Requested | Executed | Verified | Clean Defeat | Anomaly | Engine Defect | Infra Blocked | Skipped | Completion Rate | Mean (ms) | Throughput (/h) | Speedup |\n");
        sb.append("| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |\n");
        if (requestedProfile.includesClassic()) {
            appendStatsRow(
                    sb,
                    computeStats(
                            "CLASSIC",
                            seedCount,
                            filterByProfile(report.results(), metaById, ScenarioProfile.CLASSIC),
                            report.wallClockMillis(),
                            false));
        }
        if (requestedProfile.includesEnhanced()) {
            appendStatsRow(
                    sb,
                    computeStats(
                            "ENHANCED",
                            seedCount,
                            filterByProfile(report.results(), metaById, ScenarioProfile.ENHANCED),
                            report.wallClockMillis(),
                            false));
        }
        long pairedRequested = requestedProfile == CohortProfile.BOTH ? seedCount * 2L : seedCount;
        appendStatsRow(
                sb, computeStats("PAIRED_ALL", pairedRequested, report.results(), report.wallClockMillis(), false));

        sb.append("\n### Development vs Held-Out Breakdown\n\n");
        sb.append(
                "| Split | Requested | Executed | Verified | Clean Defeat | Anomaly | Engine Defect | Infra Blocked | Skipped | Completion Rate | Mean (ms) | One-sided 95% UCB |\n");
        sb.append("| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |\n");
        for (CohortRole role : CohortRole.values()) {
            long roleSeedCount = manifest.entries().stream()
                    .filter(entry -> entry.role() == role)
                    .count();
            long roleMultiplier = requestedProfile == CohortProfile.BOTH ? 2L : 1L;
            boolean heldOut = role == CohortRole.HELDOUT;
            if (requestedProfile.includesClassic()) {
                appendRoleRow(
                        sb,
                        computeStats(
                                role.name() + " / CLASSIC",
                                roleSeedCount,
                                filterByRoleAndProfile(report.results(), metaById, role, ScenarioProfile.CLASSIC),
                                report.wallClockMillis(),
                                heldOut));
            }
            if (requestedProfile.includesEnhanced()) {
                appendRoleRow(
                        sb,
                        computeStats(
                                role.name() + " / ENHANCED",
                                roleSeedCount,
                                filterByRoleAndProfile(report.results(), metaById, role, ScenarioProfile.ENHANCED),
                                report.wallClockMillis(),
                                heldOut));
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

        if (requestedProfile.includesEnhanced() && !enhancedMetrics.isEmpty()) {
            long totalEnh = enhancedMetrics.size();
            long autosaveEnabledCount = enhancedMetrics.values().stream()
                    .filter(m -> m.evidence().autosaveEnabled())
                    .count();
            long rollingDecodedCount = enhancedMetrics.values().stream()
                    .filter(EnhancedCohortMetrics::rollingAutosaveDecoded)
                    .count();
            long storageAlertCount = enhancedMetrics.values().stream()
                    .filter(m -> m.evidence().storageAlertObserved())
                    .count();
            long stationExpCount = enhancedMetrics.values().stream()
                    .filter(m -> m.evidence().maxMinerStationsOnOutpost() >= 2)
                    .count();
            long tradeRouteCount = enhancedMetrics.values().stream()
                    .filter(m -> m.evidence().automatedTradeRouteTransferred())
                    .count();
            long uniConcurrentCount = enhancedMetrics.values().stream()
                    .filter(m -> m.evidence().maxConcurrentUniversityCourses() >= 2)
                    .count();
            sb.append("\n### Enhanced Improvement Exposure Summary\n\n");
            sb.append("| Improvement | Hit Count | Enhanced Runs | Exposure Rate |\n");
            sb.append("| --- | --- | --- | --- |\n");
            appendExposureRow(sb, "AUTOSAVE (enabled)", autosaveEnabledCount, totalEnh);
            appendExposureRow(sb, "AUTOSAVE (rolling decoded)", rollingDecodedCount, totalEnh);
            appendExposureRow(sb, "STORAGE_ALERTS", storageAlertCount, totalEnh);
            appendExposureRow(sb, "STATION_EXPANSION (>=2 stations)", stationExpCount, totalEnh);
            appendExposureRow(sb, "TRADE_ROUTES (live transfer)", tradeRouteCount, totalEnh);
            appendExposureRow(sb, "UNIVERSITY_COURSES (>=2 concurrent)", uniConcurrentCount, totalEnh);
        }

        sb.append("\n### Statistical Qualification Notes\n\n");
        sb.append(
                "- When zero `ENGINE_DEFECT`, `UNADJUDICATED_ANOMALY`, `INFRASTRUCTURE_BLOCKED`, and `SKIPPED` verdicts are observed across a fixed single-profile `HELDOUT` split (`n = heldOutCount`, `executed == requested`), the unconditional one-sided 95% upper confidence bound on per-run failure probability is `1 - 0.05^(1/n)`. Combined rows and `DEVELOPMENT` rows report `n/a`.\n");
        if (requestedProfile == CohortProfile.BOTH) {
            sb.append(
                    "- When `profile=BOTH`, per-profile `Throughput (/h)` and `Speedup` share the combined suite `wallClockMillis`; `PAIRED_ALL` reports the true aggregate wall-clock throughput and speedup.\n");
        }
        sb.append(
                "- Paired `CLASSIC` and `ENHANCED` executions share identical seeds and are **not** independent observations; their counts are not pooled into a single binomial confidence bound.\n");
        sb.append(
                        "- Observing zero `ENGINE_DEFECT` verdicts does **not** prove a defect-free engine, does **not** bound human-play failure rates (all runs use the single automated policy `")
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
        long cleanDefeat = 0L;
        long anomaly = 0L;
        long engineDefect = 0L;
        long infraBlocked = 0L;
        long skipped = 0L;
        long totalElapsedMillis = 0L;
        for (PlaythroughScenarioResult result : subset) {
            if (result.outcome() == ExecutionOutcome.SKIPPED) {
                skipped++;
                continue;
            }
            totalElapsedMillis += result.elapsedMillis();
            switch (result.adjudication()) {
                case VERIFIED_VICTORY -> verified++;
                case INVARIANT_CLEAN_DEFEAT -> cleanDefeat++;
                case UNADJUDICATED_ANOMALY -> anomaly++;
                case ENGINE_DEFECT -> engineDefect++;
                case INFRASTRUCTURE_BLOCKED -> infraBlocked++;
            }
        }
        long executed = verified + cleanDefeat + anomaly + engineDefect + infraBlocked;
        double completionRate = executed > 0L ? (double) verified / executed : 0.0;
        double meanMillis = executed > 0L ? (double) totalElapsedMillis / executed : 0.0;
        double throughputPerHour = wallClockMillis > 0L ? (double) executed * 3_600_000.0 / wallClockMillis : 0.0;
        double parallelSpeedupRatio = wallClockMillis > 0L ? (double) totalElapsedMillis / wallClockMillis : 1.0;
        OptionalDouble upper95Bound = computeConfidenceBound
                        && engineDefect == 0L
                        && infraBlocked == 0L
                        && anomaly == 0L
                        && skipped == 0L
                        && executed == requested
                        && executed > 0L
                ? OptionalDouble.of(1.0 - Math.pow(0.05, 1.0 / executed))
                : OptionalDouble.empty();
        return new ProfileStats(
                label,
                requested,
                executed,
                verified,
                cleanDefeat,
                anomaly,
                engineDefect,
                infraBlocked,
                skipped,
                completionRate,
                meanMillis,
                throughputPerHour,
                parallelSpeedupRatio,
                upper95Bound);
    }

    private static void appendStatsRow(StringBuilder sb, ProfileStats stats) {
        sb.append(String.format(
                Locale.ROOT,
                "| %s | %d | %d | %d | %d | %d | %d | %d | %d | %.1f%% | %.1f | %.1f | %.2fx |\n",
                stats.label(),
                stats.requested(),
                stats.executed(),
                stats.verified(),
                stats.cleanDefeat(),
                stats.anomaly(),
                stats.engineDefect(),
                stats.infraBlocked(),
                stats.skipped(),
                stats.completionRate() * 100.0,
                stats.meanMillis(),
                stats.throughputPerHour(),
                stats.parallelSpeedupRatio()));
    }

    private static void appendRoleRow(StringBuilder sb, ProfileStats stats) {
        String ucb = stats.upper95FailureBound().isPresent()
                ? String.format(
                        Locale.ROOT, "%.2f%%", stats.upper95FailureBound().getAsDouble() * 100.0)
                : "n/a";
        sb.append(String.format(
                Locale.ROOT,
                "| %s | %d | %d | %d | %d | %d | %d | %d | %d | %.1f%% | %.1f | %s |\n",
                stats.label(),
                stats.requested(),
                stats.executed(),
                stats.verified(),
                stats.cleanDefeat(),
                stats.anomaly(),
                stats.engineDefect(),
                stats.infraBlocked(),
                stats.skipped(),
                stats.completionRate() * 100.0,
                stats.meanMillis(),
                ucb));
    }

    static List<ScenarioEntry> assembleScenarioEntries(
            List<PlaythroughScenarioResult> results,
            Map<String, ScenarioMeta> metaById,
            Map<String, ScenarioEntry> recordedById) {
        List<ScenarioEntry> finalEntries = new ArrayList<>(results.size());
        for (PlaythroughScenarioResult r : results) {
            ScenarioEntry recorded = recordedById.get(r.scenarioId());
            if (recorded != null) {
                finalEntries.add(new ScenarioEntry(
                        recorded.scenarioId(),
                        recorded.profile(),
                        recorded.cohortRole(),
                        recorded.entryIndex(),
                        recorded.seed(),
                        recorded.seedHex(),
                        r.outcome(),
                        r.adjudication(),
                        r.commandsExecuted(),
                        r.elapsedMillis(),
                        recorded.elapsedHours(),
                        recorded.highestStoryGrade(),
                        recorded.highestMilestone(),
                        recorded.terminalOutcome(),
                        recorded.invariantsChecked(),
                        recorded.invariantsVerified(),
                        recorded.invariantViolations(),
                        recorded.loadSaveRoundTripsVerified(),
                        recorded.unexpectedRejectionCount(),
                        recorded.rngStateHex(),
                        recorded.rngDraws(),
                        recorded.diagnostics(),
                        recorded.milestoneAndBattleEvents(),
                        recorded.trailingCommands()));
            } else {
                ScenarioMeta meta = Objects.requireNonNull(
                        metaById.get(r.scenarioId()), () -> "Missing ScenarioMeta for " + r.scenarioId());
                finalEntries.add(new ScenarioEntry(
                        r.scenarioId(),
                        meta.profile().name(),
                        meta.role().name(),
                        meta.entryIndex(),
                        r.seed(),
                        meta.seedHex(),
                        r.outcome(),
                        r.adjudication(),
                        r.commandsExecuted(),
                        r.elapsedMillis(),
                        -1,
                        0,
                        "UNRECORDED",
                        r.outcome().name(),
                        0L,
                        List.of(),
                        List.of(),
                        0,
                        0L,
                        "unavailable",
                        -1L,
                        null,
                        List.of(),
                        List.of()));
            }
        }
        return finalEntries;
    }

    enum CohortProfile {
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

    enum ScenarioProfile {
        CLASSIC,
        ENHANCED
    }

    private static void appendExposureRow(StringBuilder sb, String label, long hit, long total) {
        double pct = total > 0L ? (double) hit * 100.0 / total : 0.0;
        sb.append(String.format(Locale.ROOT, "| %s | %d | %d | %.1f%% |\n", label, hit, total, pct));
    }

    record EnhancedCohortMetrics(EnhancedExerciseEvidence evidence, boolean rollingAutosaveDecoded) {}

    record ScenarioMeta(ScenarioProfile profile, CohortRole role, int entryIndex, String seedHex) {}

    private record ProfileStats(
            String label,
            long requested,
            long executed,
            long verified,
            long cleanDefeat,
            long anomaly,
            long engineDefect,
            long infraBlocked,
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
        private final AtomicInteger cleanDefeat = new AtomicInteger();
        private final AtomicInteger anomaly = new AtomicInteger();
        private final AtomicInteger defected = new AtomicInteger();
        private final AtomicInteger infraBlocked = new AtomicInteger();
        private final AtomicInteger skipped = new AtomicInteger();

        private ProgressReporter(int total) {
            this.total = total;
            this.startNanos = System.nanoTime();
        }

        private void record(PlaythroughScenarioResult result) {
            int completed = done.incrementAndGet();
            if (result.outcome() == ExecutionOutcome.SKIPPED) {
                skipped.incrementAndGet();
            } else {
                switch (result.adjudication()) {
                    case VERIFIED_VICTORY -> passed.incrementAndGet();
                    case INVARIANT_CLEAN_DEFEAT -> cleanDefeat.incrementAndGet();
                    case UNADJUDICATED_ANOMALY -> anomaly.incrementAndGet();
                    case ENGINE_DEFECT -> defected.incrementAndGet();
                    case INFRASTRUCTURE_BLOCKED -> infraBlocked.incrementAndGet();
                }
            }
            double wallSeconds = (System.nanoTime() - startNanos) / 1_000_000_000.0;
            double etaSeconds = completed > 0 ? (wallSeconds / completed) * (total - completed) : 0.0;
            System.out.printf(
                    Locale.ROOT,
                    "[%d/%d] %s %s %s %dms (win=%d defeat=%d anomaly=%d defect=%d infra=%d skip=%d, wall=%.1fs, eta=%.1fs)%n",
                    completed,
                    total,
                    result.scenarioId(),
                    result.outcome(),
                    result.adjudication(),
                    result.elapsedMillis(),
                    passed.get(),
                    cleanDefeat.get(),
                    anomaly.get(),
                    defected.get(),
                    infraBlocked.get(),
                    skipped.get(),
                    wallSeconds,
                    etaSeconds);
        }
    }

    private record GitProvenance(String sha, String treeHash, boolean dirty) {}

    private static GitProvenance readGitProvenance() {
        String sha = runGitCommand("rev-parse", "HEAD");
        String tree = runGitCommand("rev-parse", "HEAD^{tree}");
        String dirtyOut = runGitCommand("status", "--porcelain", "--untracked-files=no");
        return new GitProvenance(sha, tree, !dirtyOut.isEmpty() && !"unknown".equals(dirtyOut));
    }

    private static String runGitCommand(String... args) {
        List<String> cmd = new ArrayList<>();
        cmd.add("git");
        cmd.addAll(List.of(args));
        try {
            Process proc = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            String output = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
            int exit = proc.waitFor();
            return exit == 0 ? output : "unknown";
        } catch (IOException _) {
            return "unknown";
        } catch (InterruptedException _) {
            Thread.currentThread().interrupt();
            return "unknown";
        }
    }

    private static final class CohortScenario implements PlaythroughScenario {
        private final String scenarioId;
        private final ScenarioProfile profile;
        private final PairedSeedManifest.Entry entry;
        private final PlaythroughMediaMode mediaMode;
        private final String manifestSha256;
        private final String policySourceSha256;
        private final Path failuresDir;
        private final Map<String, ScenarioEntry> v2Entries;
        private final Map<String, EnhancedCohortMetrics> enhancedMetrics;
        private final ImprovementSelections improvements;
        private final LiberationPolicyConfig policyConfig;

        private CohortScenario(
                String scenarioId,
                ScenarioProfile profile,
                PairedSeedManifest.Entry entry,
                PlaythroughMediaMode mediaMode,
                String manifestSha256,
                String policySourceSha256,
                Path failuresDir,
                Map<String, ScenarioEntry> v2Entries,
                Map<String, EnhancedCohortMetrics> enhancedMetrics) {
            this.scenarioId = scenarioId;
            this.profile = profile;
            this.entry = entry;
            this.mediaMode = mediaMode;
            this.manifestSha256 = manifestSha256;
            this.policySourceSha256 = policySourceSha256;
            this.failuresDir = failuresDir;
            this.v2Entries = v2Entries;
            this.enhancedMetrics = enhancedMetrics;
            if (profile == ScenarioProfile.CLASSIC) {
                this.improvements = ImprovementSelections.allOff();
                this.policyConfig = LiberationPolicyConfig.classicQualification(HeroId.HERO_ONE);
            } else {
                this.improvements = ImprovementSelections.allOn();
                this.policyConfig = LiberationPolicyConfig.enhancedQualification(HeroId.HERO_ONE);
            }
        }

        @Override
        public String scenarioId() {
            return scenarioId;
        }

        @Override
        public String description() {
            return profile + " " + entry.role() + " " + mediaMode + " cohort run seed " + entry.seedHex();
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
            return profile == ScenarioProfile.ENHANCED ? 2 : 1;
        }

        @Override
        public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) {
            boolean stratifiedLoadSave = CohortLoadSaveDriver.isStratifiedSeed(entry.index());
            SaveStorage saveStorage = stratifiedLoadSave
                    ? context.createIsolatedSaveStorage("cohort-loadsaves")
                    : (profile == ScenarioProfile.ENHANCED ? new InMemorySaveStorage() : SaveStorage.unavailable());
            PlaySession session = context.createBoundSession(
                    improvements, REAL_MEDIA_RECIPE, entry.seed(), saveStorage, () -> entry.seed());
            var policy = new LiberationPolicy(policyConfig);
            var collector = new CampaignDiagnosticCollector();
            var observer = new SessionInvariantObserver();
            var hook = PolicyRunHook.bounded(collector.andThen(observer));
            int loadSaveRoundTrips = 0;

            RunResult result;
            try {
                if (stratifiedLoadSave) {
                    CohortLoadSaveDriver.DriverResult driven = CohortLoadSaveDriver.runWithLoadSaves(
                            session,
                            policy,
                            context,
                            REAL_MEDIA_RECIPE,
                            improvements,
                            profile == ScenarioProfile.ENHANCED,
                            entry.seed(),
                            saveStorage,
                            hook,
                            observer,
                            MAX_STEP_BUDGET);
                    session = driven.session();
                    policy = driven.policy();
                    result = driven.finalRun();
                    loadSaveRoundTrips = driven.roundTripsVerified();
                } else {
                    // Do not pause on DEFEAT_ENDING: policies halt cleanly on defeat while collector retains pre-wipe
                    // state.
                    result = policy.advanceUntil(
                            session, LiberationLandmark.VICTORY_ENDING, _ -> false, MAX_STEP_BUDGET, hook);
                }
            } catch (AssertionError | RuntimeException error) {
                String detail = buildErrorDetail(error, session, hook, collector);
                return recordFailure(
                        ExecutionOutcome.FAULTED,
                        RunAdjudication.ENGINE_DEFECT,
                        0,
                        loadSaveRoundTrips,
                        session,
                        null,
                        hook,
                        collector,
                        observer,
                        "Unhandled error during " + profile + " cohort run: "
                                + error.getClass().getSimpleName(),
                        detail);
            }

            if (result.projection().health() == SessionHealth.SESSION_FAULTED) {
                String detail = buildFailureContext(
                        result.projection(), session, hook, collector, result.detail(), "SESSION_FAULTED");
                return recordFailure(
                        ExecutionOutcome.FAULTED,
                        RunAdjudication.ENGINE_DEFECT,
                        0,
                        loadSaveRoundTrips,
                        session,
                        result.projection(),
                        hook,
                        collector,
                        observer,
                        "Session faulted during " + profile + " cohort run",
                        detail);
            }

            boolean rollingAutosaveDecoded = false;
            if (profile == ScenarioProfile.ENHANCED) {
                observer.verifyRollingAutosaveDecodes(saveStorage, context.catalogue());
                rollingAutosaveDecoded = saveStorage.read(new SaveSlot.RollingSlot(), context.catalogue())
                        instanceof SaveStorage.LoadResult.Loaded;
                enhancedMetrics.put(
                        scenarioId, new EnhancedCohortMetrics(policy.enhancedEvidence(), rollingAutosaveDecoded));
            }

            boolean hasUnexpectedRejection = collector.totalUnexpectedRejections() > 0L;
            boolean reachedDefeat = result.projection().activeScreen() == NavigationScreen.DEFEAT_ENDING
                    || (result.detail() != null && result.detail().contains("Reached DEFEAT_ENDING"));

            if (reachedDefeat) {
                observer.verifyTerminalDefeat(session);
                RunAdjudication adj;
                if (!observer.isClean()) {
                    adj = RunAdjudication.ENGINE_DEFECT;
                } else if (hasUnexpectedRejection) {
                    adj = RunAdjudication.UNADJUDICATED_ANOMALY;
                } else {
                    adj = RunAdjudication.INVARIANT_CLEAN_DEFEAT;
                }
                String detail = buildFailureContext(
                        result.projection(), session, hook, collector, result.detail(), "DEFEAT_ENDING");
                return recordFailure(
                        ExecutionOutcome.DEFEAT,
                        adj,
                        0,
                        loadSaveRoundTrips,
                        session,
                        result.projection(),
                        hook,
                        collector,
                        observer,
                        "Reached DEFEAT_ENDING while HEALTHY (" + profile + ", " + entry.role() + ")",
                        detail);
            }

            if (!observer.isClean()) {
                return recordFailure(
                        ExecutionOutcome.FAULTED,
                        RunAdjudication.ENGINE_DEFECT,
                        0,
                        loadSaveRoundTrips,
                        session,
                        result.projection(),
                        hook,
                        collector,
                        observer,
                        "Invariant violation during " + profile + " cohort run",
                        observer.violations().toString());
            }

            if (!result.stopped()) {
                String detail = result.detail() != null ? result.detail() : "";
                if (result.projection().activeScreen() == NavigationScreen.EXITED
                        || detail.contains("Session exited unexpectedly")) {
                    return recordFailure(
                            ExecutionOutcome.PREMATURE_EXIT,
                            observer.isClean() ? RunAdjudication.UNADJUDICATED_ANOMALY : RunAdjudication.ENGINE_DEFECT,
                            0,
                            loadSaveRoundTrips,
                            session,
                            result.projection(),
                            hook,
                            collector,
                            observer,
                            "Unexpected premature exit before VICTORY_ENDING (" + profile + ", " + entry.role() + ")",
                            buildFailureContext(
                                    result.projection(), session, hook, collector, detail, "PREMATURE_EXIT"));
                }
                boolean commandRejected = isCommandRejection(detail) || hasUnexpectedRejection;
                ExecutionOutcome abortOutcome =
                        commandRejected ? ExecutionOutcome.PREMATURE_EXIT : ExecutionOutcome.BUDGET_EXHAUSTED;
                String reason = commandRejected ? "COMMAND_REJECTED" : "STEP_BUDGET_EXHAUSTED";
                return recordFailure(
                        abortOutcome,
                        observer.isClean() ? RunAdjudication.UNADJUDICATED_ANOMALY : RunAdjudication.ENGINE_DEFECT,
                        0,
                        loadSaveRoundTrips,
                        session,
                        result.projection(),
                        hook,
                        collector,
                        observer,
                        reason + " before VICTORY_ENDING (" + profile + ", " + entry.role() + ")",
                        buildFailureContext(result.projection(), session, hook, collector, detail, reason));
            }

            try {
                LiberationPlaythroughTest.assertSettledEarthVictory(session);
                observer.verifyTerminalVictory(session);
            } catch (AssertionError | RuntimeException defect) {
                return recordFailure(
                        ExecutionOutcome.FAULTED,
                        RunAdjudication.ENGINE_DEFECT,
                        1,
                        loadSaveRoundTrips,
                        session,
                        result.projection(),
                        hook,
                        collector,
                        observer,
                        "Victory settlement invariant failure (" + profile + "): "
                                + defect.getClass().getSimpleName(),
                        buildErrorDetail(defect, session, hook, collector));
            }

            if (!observer.isClean()) {
                return recordFailure(
                        ExecutionOutcome.VICTORY,
                        RunAdjudication.ENGINE_DEFECT,
                        1,
                        loadSaveRoundTrips,
                        session,
                        session.gateway().readProjection(),
                        hook,
                        collector,
                        observer,
                        "Invariant violation during " + profile + " victory run",
                        observer.violations().toString());
            }

            if (hasUnexpectedRejection) {
                return recordFailure(
                        ExecutionOutcome.VICTORY,
                        RunAdjudication.UNADJUDICATED_ANOMALY,
                        1,
                        loadSaveRoundTrips,
                        session,
                        session.gateway().readProjection(),
                        hook,
                        collector,
                        observer,
                        "Unexpected command rejection observed during " + profile + " victory run",
                        collector.unexpectedRejections().toString());
            }

            long totalCommands = hook.commandsExecuted();
            int elapsedHours =
                    result.projection().campaign() instanceof CampaignView.Active active ? active.elapsedHours() : -1;
            String summary = String.format(
                    Locale.ROOT,
                    "%s %s %s %s (%d cmds, hour=%d)",
                    profile,
                    entry.role(),
                    mediaMode,
                    policyConfig.policyId(),
                    totalCommands,
                    elapsedHours);
            if (loadSaveRoundTrips > 0) {
                summary += " [loadSaves=" + loadSaveRoundTrips + "]";
            }
            if (profile == ScenarioProfile.ENHANCED) {
                EnhancedExerciseEvidence evidence = policy.enhancedEvidence();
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
                        rollingAutosaveDecoded);
            }
            recordV2Entry(
                    ExecutionOutcome.VICTORY,
                    RunAdjudication.VERIFIED_VICTORY,
                    loadSaveRoundTrips,
                    session,
                    result.projection(),
                    hook,
                    collector,
                    observer);
            return PlaythroughScenarioResult.verifiedVictory(this, totalCommands, 2 + loadSaveRoundTrips, summary);
        }

        private PlaythroughScenarioResult recordFailure(
                ExecutionOutcome outcome,
                RunAdjudication adjudication,
                int checkpoints,
                int loadSaveRoundTrips,
                PlaySession session,
                SessionProjection projection,
                PolicyRunHook hook,
                CampaignDiagnosticCollector collector,
                SessionInvariantObserver observer,
                String summary,
                String detail) {
            ScenarioEntry v2 = recordV2Entry(
                    outcome, adjudication, loadSaveRoundTrips, session, projection, hook, collector, observer);
            String profileSegment = profile == ScenarioProfile.CLASSIC ? "classic" : "enhanced";
            FailureDiagnosticsStore.writeFailure(
                    failuresDir,
                    profileSegment,
                    manifestSha256,
                    new FailureBundleV2(
                            QualificationReportV2.SCHEMA_VERSION,
                            manifestSha256,
                            policySourceSha256,
                            profile.name(),
                            scenarioId,
                            entry.seed(),
                            entry.seedHex(),
                            outcome.name(),
                            adjudication.name(),
                            hook.commandsExecuted(),
                            v2.elapsedHours(),
                            v2.highestStoryGrade(),
                            v2.terminalOutcome(),
                            v2.rngStateHex(),
                            v2.rngDraws(),
                            summary,
                            detail,
                            v2.diagnostics(),
                            v2.invariantViolations(),
                            v2.milestoneAndBattleEvents(),
                            v2.trailingCommands()));
            return PlaythroughScenarioResult.adjudicated(
                    this, outcome, adjudication, hook.commandsExecuted(), checkpoints, summary, detail);
        }

        private ScenarioEntry recordV2Entry(
                ExecutionOutcome outcome,
                RunAdjudication adjudication,
                int loadSaveRoundTrips,
                PlaySession session,
                SessionProjection projection,
                PolicyRunHook hook,
                CampaignDiagnosticCollector collector,
                SessionInvariantObserver observer) {
            String rngHex = "unavailable";
            long rngDraws = -1L;
            try {
                var diagOpt = session.campaignDiagnostics();
                if (diagOpt.isPresent()) {
                    rngHex = String.format(Locale.ROOT, "0x%016X", diagOpt.get().randomState());
                    rngDraws = diagOpt.get().gameplayDraws();
                }
            } catch (RuntimeException _) {
                rngHex = "error";
            }
            String terminalStr = "NONE";
            if (projection != null && projection.campaign() instanceof CampaignView.Active active) {
                terminalStr = active.economy().terminalOutcome().toString();
            }
            CampaignDiagnosticCollector.DiagnosticSnapshot snap = collector.bestFailureSnapshot();
            DiagnosticSnapshotDto diagDto = snap != null ? DiagnosticSnapshotDto.fromSnapshot(snap) : null;
            List<String> trailing =
                    hook.trailingCommands().stream().map(Object::toString).toList();
            var v2 = new ScenarioEntry(
                    scenarioId,
                    profile.name(),
                    entry.role().name(),
                    entry.index(),
                    entry.seed(),
                    entry.seedHex(),
                    outcome,
                    adjudication,
                    hook.commandsExecuted(),
                    0L,
                    collector.highestElapsedHours(),
                    collector.highestStoryGrade(),
                    collector.highestMilestone(),
                    terminalStr,
                    observer.boundariesChecked(),
                    List.copyOf(observer.verifiedInvariants()),
                    observer.violations(),
                    loadSaveRoundTrips,
                    collector.totalUnexpectedRejections(),
                    rngHex,
                    rngDraws,
                    diagDto,
                    collector.milestoneAndBattleEvents(),
                    trailing);
            v2Entries.put(scenarioId, v2);
            return v2;
        }

        private static boolean isCommandRejection(String detail) {
            if (detail.contains("Rejected command") || detail.contains("Intro command rejected")) {
                return true;
            }
            return detail.startsWith("Prefix stalled before ")
                    && !detail.contains("Step budget")
                    && !detail.contains("DEFEAT_ENDING");
        }

        private String buildErrorDetail(
                Throwable error, PlaySession session, PolicyRunHook hook, CampaignDiagnosticCollector collector) {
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
            return buildFailureContext(projection, session, hook, collector, errorText.toString(), "THROWABLE");
        }

        private String buildFailureContext(
                SessionProjection projection,
                PlaySession session,
                PolicyRunHook hook,
                CampaignDiagnosticCollector collector,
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
            sb.append(", mediaMode=").append(mediaMode);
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
            CampaignDiagnosticCollector.DiagnosticSnapshot snap = collector.bestFailureSnapshot();
            if (snap != null) {
                sb.append(", preDefeatHour=").append(snap.elapsedHours());
                sb.append(", preDefeatGrade=").append(snap.storyGrade());
                sb.append(", preDefeatCredits=").append(snap.credits());
                sb.append(", homeOres=").append(snap.homeOres());
                sb.append(", apolloOres=").append(snap.apolloOres());
                sb.append(", observatory=").append(snap.observatory());
                sb.append(", university=").append(snap.university());
                sb.append(", vanguardShips=").append(snap.vanguardShips());
                sb.append(", strikeShips=").append(snap.strikeShips());
                sb.append(", homeGround=").append(snap.homeGroundUnits());
                sb.append(", battles=sb:")
                        .append(collector.spaceBattlesEntered())
                        .append("(W")
                        .append(collector.spaceBattlesWon())
                        .append("/L")
                        .append(collector.spaceBattlesLost())
                        .append(")/gb:")
                        .append(collector.groundBattlesEntered())
                        .append("(W")
                        .append(collector.groundBattlesWon())
                        .append("/L")
                        .append(collector.groundBattlesLost())
                        .append(')');
            }
            try {
                session.campaignDiagnostics().ifPresent(diag -> appendDiagnostics(sb, diag));
            } catch (RuntimeException diagError) {
                sb.append(", diagnosticsError=").append(diagError.getClass().getName());
            }
            sb.append(", totalCommands=").append(hook.commandsExecuted());
            sb.append(", trailingCommands=").append(hook.trailingCommands());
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
