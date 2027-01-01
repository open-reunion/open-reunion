package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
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
import org.openreunion.headless.playthrough.PlaythroughSuiteRunner.ConcurrencyLimit;
import org.openreunion.headless.playthrough.PlaythroughSuiteRunner.RunOptions;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.model.HeroId;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.SessionHealth;
import org.openreunion.session.projection.CampaignDiagnostics;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.ResearchView;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.testing.bundled.InMemorySaveStorage;
import org.openreunion.time.GameDate;

/**
 * Paired Floppy vs Official English CD bit-identical headless parity verification over the first {@code N} seeds
 * (default {@code 10}) from a frozen {@link PairedSeedManifest}.
 *
 * <p>Tagged {@code qualification-cohort} so routine {@code :headless:test} excludes it. Skips cleanly via JUnit
 * {@link Assumptions} when either original media directory is unset.
 */
@Tag("qualification-cohort")
class DualEditionCohortParityTest {
    private static final String MANIFEST_PROPERTY = "openreunion.cohort.manifest";
    private static final String SEEDS_PROPERTY = "openreunion.cohort.seeds";
    private static final String REPORT_DIR_PROPERTY = "openreunion.cohort.reportDir";
    private static final int DEFAULT_PARITY_SEEDS = 10;
    private static final String DEFAULT_REPORT_DIR = "build/reports/wp4-floppy-cd-parity";
    private static final String POLICY_ID = "LiberationPolicy-v1.1-qual";
    private static final MediaRecipe REAL_MEDIA_RECIPE = MediaManifestLoader.loadDefault();
    private static final int MAX_STEP_BUDGET = 600_000;

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Paired English Floppy and Official English CD cohort runs produce bit-identical commands, RNG state, draws, and final projections")
    void floppyAndEnglishCdProduceBitIdenticalHeadlessTrajectories() {
        Assumptions.assumeTrue(
                MediaEditionSupport.isAvailable(PlaythroughMediaMode.DUAL_EDITION),
                "Skipping dual-edition parity because -Dopenreunion.mediaDir and/or -Dopenreunion.cdMediaDir are unset");

        String manifestProp = System.getProperty(MANIFEST_PROPERTY);
        assertThat(manifestProp)
                .as("System property %s must point to the frozen cohort manifest", MANIFEST_PROPERTY)
                .isNotBlank();
        PairedSeedManifest manifest = PairedSeedManifest.loadFrom(Path.of(manifestProp.trim()));
        String livePolicySha = PolicySourceHasher.computeCurrentSha256();
        manifest.verifyPolicySourceFreeze(livePolicySha);

        int requestedSeeds = parsePositiveInt(System.getProperty(SEEDS_PROPERTY), DEFAULT_PARITY_SEEDS);
        assertThat(manifest.entries().size())
                .as("Manifest must contain at least %d entries for parity check", requestedSeeds)
                .isGreaterThanOrEqualTo(requestedSeeds);
        Path reportDir = parseReportDir(System.getProperty(REPORT_DIR_PROPERTY));

        List<PairedSeedManifest.Entry> subset = manifest.entries().subList(0, requestedSeeds);
        var records = new ConcurrentHashMap<String, EditionRunRecord>();
        List<PlaythroughScenario> scenarios = new ArrayList<>(requestedSeeds * 4);
        for (PairedSeedManifest.Entry entry : subset) {
            for (String profile : List.of("CLASSIC", "ENHANCED")) {
                for (PlaythroughMediaMode mode :
                        List.of(PlaythroughMediaMode.FLOPPY, PlaythroughMediaMode.ENGLISH_CD)) {
                    String id = String.format(
                            Locale.ROOT,
                            "%s-%s-%03d-%s",
                            profile.toLowerCase(Locale.ROOT),
                            mode == PlaythroughMediaMode.FLOPPY ? "floppy" : "cd",
                            entry.index(),
                            entry.seedHex());
                    scenarios.add(new ParityScenario(id, profile, mode, entry, records));
                }
            }
        }

        ConcurrencyLimit limit =
                PlaythroughSuiteRunner.resolveMaxConcurrencyFromSystemProperty(new ConcurrencyLimit.FullThroughput());
        PlaythroughAssessmentReport report = PlaythroughSuiteRunner.run(
                scenarios,
                LiberationPlaythroughTest.CATALOGUE,
                NewGameSeedLoader.loadStandard(LiberationPlaythroughTest.CATALOGUE),
                tempDir.resolve("dual-edition-parity"),
                MediaEditionSupport.mediaRoots(),
                RunOptions.builder()
                        .concurrencyLimit(limit)
                        .orderByEstimatedCost(true)
                        .onScenarioComplete(r -> System.out.printf(
                                Locale.ROOT,
                                "[Parity] %s %s %s cmds=%d %dms%n",
                                r.scenarioId(),
                                r.outcome(),
                                r.adjudication(),
                                r.commandsExecuted(),
                                r.elapsedMillis()))
                        .build());

        List<PairComparison> comparisons = new ArrayList<>(requestedSeeds * 2);
        List<String> mismatches = new ArrayList<>();
        for (PairedSeedManifest.Entry entry : subset) {
            for (String profile : List.of("CLASSIC", "ENHANCED")) {
                String pfx = profile.toLowerCase(Locale.ROOT);
                String floppyId = String.format(Locale.ROOT, "%s-floppy-%03d-%s", pfx, entry.index(), entry.seedHex());
                String cdId = String.format(Locale.ROOT, "%s-cd-%03d-%s", pfx, entry.index(), entry.seedHex());
                EditionRunRecord floppy = records.get(floppyId);
                EditionRunRecord cd = records.get(cdId);
                assertThat(floppy).as("Missing Floppy record %s", floppyId).isNotNull();
                assertThat(cd).as("Missing CD record %s", cdId).isNotNull();

                boolean bitIdentical = floppy.outcome().equals(cd.outcome())
                        && floppy.adjudication().equals(cd.adjudication())
                        && floppy.commandsExecuted() == cd.commandsExecuted()
                        && floppy.rngStateHex().equals(cd.rngStateHex())
                        && floppy.rngDraws() == cd.rngDraws()
                        && floppy.projectionDigest().equals(cd.projectionDigest())
                        && floppy.trailingCommands().equals(cd.trailingCommands());
                if (!bitIdentical) {
                    mismatches.add(String.format(
                            Locale.ROOT,
                            "%s seed=%s: floppy(outcome=%s,adj=%s,cmds=%d,rng=%s,draws=%d,proj=%s) vs cd(outcome=%s,adj=%s,cmds=%d,rng=%s,draws=%d,proj=%s)",
                            profile,
                            entry.seedHex(),
                            floppy.outcome(),
                            floppy.adjudication(),
                            floppy.commandsExecuted(),
                            floppy.rngStateHex(),
                            floppy.rngDraws(),
                            floppy.projectionDigest().equals(cd.projectionDigest()) ? "match" : "DIFF",
                            cd.outcome(),
                            cd.adjudication(),
                            cd.commandsExecuted(),
                            cd.rngStateHex(),
                            cd.rngDraws(),
                            floppy.projectionDigest().equals(cd.projectionDigest()) ? "match" : "DIFF"));
                }
                comparisons.add(new PairComparison(
                        entry.index(), entry.seed(), entry.seedHex(), profile, bitIdentical, floppy, cd));
            }
        }

        List<EditionRunRecord> orderedRuns = records.values().stream()
                .sorted(Comparator.comparing(EditionRunRecord::scenarioId))
                .toList();
        writeReports(reportDir, manifest, livePolicySha, requestedSeeds, report, comparisons, orderedRuns);

        assertThat(report.countByAdjudication(RunAdjudication.ENGINE_DEFECT)).isZero();
        assertThat(report.countByAdjudication(RunAdjudication.UNADJUDICATED_ANOMALY))
                .isZero();
        assertThat(report.countByAdjudication(RunAdjudication.INFRASTRUCTURE_BLOCKED))
                .isZero();
        assertThat(report.skippedCount()).isZero();
        assertThat(mismatches)
                .as("Floppy vs Official English CD parity mismatches across %d paired seeds", requestedSeeds)
                .isEmpty();
    }

    private static void writeReports(
            Path reportDir,
            PairedSeedManifest manifest,
            String policySourceSha256,
            int seedCount,
            PlaythroughAssessmentReport report,
            List<PairComparison> comparisons,
            List<EditionRunRecord> orderedRuns) {
        long matched = comparisons.stream().filter(PairComparison::bitIdentical).count();
        var dto = new ParityReportDto(
                POLICY_ID,
                policySourceSha256,
                manifest.sha256(),
                manifest.generatorSeedHex(),
                seedCount,
                comparisons.size(),
                matched,
                report.wallClockMillis(),
                report.effectiveWorkerCount(),
                comparisons.stream()
                        .map(c -> new PairSummaryDto(
                                c.index(),
                                c.seed(),
                                c.seedHex(),
                                c.profile(),
                                c.bitIdentical(),
                                c.floppy().outcome(),
                                c.floppy().adjudication(),
                                c.floppy().commandsExecuted(),
                                c.floppy().rngStateHex(),
                                c.floppy().rngDraws(),
                                c.cd().outcome(),
                                c.cd().adjudication(),
                                c.cd().commandsExecuted(),
                                c.cd().rngStateHex(),
                                c.cd().rngDraws()))
                        .toList(),
                orderedRuns);

        var md = new StringBuilder();
        md.append("# Floppy vs Official English CD Bit-Identical Parity Report\n\n");
        md.append("- Policy ID: `").append(POLICY_ID).append("`\n");
        md.append("- `policySourceSha256`: `").append(policySourceSha256).append("`\n");
        md.append("- `manifestSha256`: `").append(manifest.sha256()).append("`\n");
        md.append("- Paired seeds: ")
                .append(seedCount)
                .append(" (")
                .append(comparisons.size())
                .append(" profile pairs)\n");
        md.append("- Bit-identical pairs: ")
                .append(matched)
                .append('/')
                .append(comparisons.size())
                .append('\n');
        md.append("- Wall clock: ")
                .append(report.wallClockMillis())
                .append(" ms (workers=")
                .append(report.effectiveWorkerCount())
                .append(")\n\n");
        md.append("| Index | Seed | Profile | Identical | Outcome | Adjudication | Commands | RNG State | Draws |\n");
        md.append("| --- | --- | --- | --- | --- | --- | --- | --- | --- |\n");
        for (PairComparison c : comparisons) {
            md.append(String.format(
                    Locale.ROOT,
                    "| %d | %s | %s | %s | %s | %s | %d | %s | %d |\n",
                    c.index(),
                    c.seedHex(),
                    c.profile(),
                    c.bitIdentical() ? "PASS" : "MISMATCH",
                    c.cd().outcome(),
                    c.cd().adjudication(),
                    c.cd().commandsExecuted(),
                    c.cd().rngStateHex(),
                    c.cd().rngDraws()));
        }
        try {
            Files.createDirectories(reportDir);
            Files.writeString(
                    reportDir.resolve("parity-report.json"), StrictJson.writeCompactJson(dto), StandardCharsets.UTF_8);
            Files.writeString(reportDir.resolve("parity-report.md"), md.toString(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed writing dual-edition parity reports", ex);
        }
    }

    private static int parsePositiveInt(String raw, int defaultValue) {
        if (raw == null || raw.isBlank()) {
            return defaultValue;
        }
        int parsed = Integer.parseInt(raw.trim());
        if (parsed < 1) {
            throw new IllegalArgumentException("Expected positive integer, got " + parsed);
        }
        return parsed;
    }

    private static Path parseReportDir(String raw) {
        if (raw == null || raw.isBlank()) {
            return Path.of(DEFAULT_REPORT_DIR);
        }
        return Path.of(raw.trim());
    }

    private record ParityDigest(
            NavigationScreen activeScreen,
            ImprovementSelections improvementSelections,
            HeroId hero,
            GameDate date,
            int opportunityCounter,
            boolean owedHourPending,
            int storyGrade,
            int elapsedHours,
            CampaignResources resources,
            int facilityCount,
            int treasuryCarry,
            Object terminalOutcome,
            Object bodies,
            Object facilities,
            Object knownBodies,
            Object localForces,
            Object contactedFactions,
            String activeInventionId,
            int developerAwayTimer,
            boolean developerAvailable,
            boolean developerHiredWithExperience,
            boolean deviceRevealed,
            Object researchProjects,
            Object personnel,
            Object manufacturing,
            Object spaceLocal,
            Object homeItemStock,
            Object starterTasks,
            Object playerFleets) {
        static ParityDigest capture(SessionProjection proj) {
            if (!(proj.campaign() instanceof CampaignView.Active a)) {
                return null;
            }
            ResearchView research = a.economy().research();
            return new ParityDigest(
                    proj.activeScreen(),
                    proj.improvementSelections(),
                    a.hero(),
                    a.date(),
                    a.opportunityCounter(),
                    a.owedHourPending(),
                    a.storyGrade(),
                    a.elapsedHours(),
                    a.resources(),
                    a.facilityCount(),
                    a.economy().treasuryCarry(),
                    a.economy().terminalOutcome(),
                    a.economy().bodies(),
                    a.economy().facilities(),
                    a.knownBodies(),
                    a.localForces(),
                    a.economy().diplomacy().contactedFactions(),
                    research.activeInventionId(),
                    research.developerAwayTimer(),
                    research.developerAvailable(),
                    research.developerHiredWithExperience(),
                    research.deviceRevealed(),
                    research.projects(),
                    a.economy().personnel(),
                    a.economy().manufacturing(),
                    a.economy().spaceLocal(),
                    a.economy().homeItemStock(),
                    a.economy().starterTasks(),
                    a.economy().fleets().playerFleets());
        }
    }

    private record EditionRunRecord(
            String scenarioId,
            int index,
            long seed,
            String seedHex,
            String profile,
            String edition,
            String outcome,
            String adjudication,
            long commandsExecuted,
            String rngStateHex,
            long rngDraws,
            String projectionDigest,
            List<String> trailingCommands) {}

    private record PairComparison(
            int index,
            long seed,
            String seedHex,
            String profile,
            boolean bitIdentical,
            EditionRunRecord floppy,
            EditionRunRecord cd) {}

    private record PairSummaryDto(
            int index,
            long seed,
            String seedHex,
            String profile,
            boolean bitIdentical,
            String floppyOutcome,
            String floppyAdjudication,
            long floppyCommandsExecuted,
            String floppyRngStateHex,
            long floppyRngDraws,
            String cdOutcome,
            String cdAdjudication,
            long cdCommandsExecuted,
            String cdRngStateHex,
            long cdRngDraws) {}

    private record ParityReportDto(
            String policyId,
            String policySourceSha256,
            String manifestSha256,
            String generatorSeedHex,
            int seedCount,
            int totalPairs,
            long bitIdenticalPairs,
            long wallClockMillis,
            int effectiveWorkers,
            List<PairSummaryDto> pairs,
            List<EditionRunRecord> runs) {}

    private static final class ParityScenario implements PlaythroughScenario {
        private final String scenarioId;
        private final String profile;
        private final PlaythroughMediaMode mediaMode;
        private final PairedSeedManifest.Entry entry;
        private final Map<String, EditionRunRecord> sink;

        private ParityScenario(
                String scenarioId,
                String profile,
                PlaythroughMediaMode mediaMode,
                PairedSeedManifest.Entry entry,
                Map<String, EditionRunRecord> sink) {
            this.scenarioId = scenarioId;
            this.profile = profile;
            this.mediaMode = mediaMode;
            this.entry = entry;
            this.sink = sink;
        }

        @Override
        public String scenarioId() {
            return scenarioId;
        }

        @Override
        public String description() {
            return profile + " " + mediaMode + " parity run seed " + entry.seedHex();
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
            return "ENHANCED".equals(profile) ? 2 : 1;
        }

        @Override
        public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) {
            boolean enhanced = "ENHANCED".equals(profile);
            boolean stratifiedLoadSave = CohortLoadSaveDriver.isStratifiedSeed(entry.index());
            SaveStorage saveStorage = stratifiedLoadSave
                    ? context.createIsolatedSaveStorage("parity-loadsaves")
                    : (enhanced ? new InMemorySaveStorage() : SaveStorage.unavailable());
            ImprovementSelections improvements =
                    enhanced ? ImprovementSelections.allOn() : ImprovementSelections.allOff();
            LiberationPolicyConfig config = enhanced
                    ? LiberationPolicyConfig.enhancedQualification(HeroId.HERO_ONE)
                    : LiberationPolicyConfig.classicQualification(HeroId.HERO_ONE);
            PlaySession session = context.createBoundSession(
                    improvements, REAL_MEDIA_RECIPE, entry.seed(), saveStorage, () -> entry.seed());
            var policy = new LiberationPolicy(config);
            var collector = new CampaignDiagnosticCollector();
            var observer = new SessionInvariantObserver();
            var hook = PolicyRunHook.bounded(collector.andThen(observer));

            RunResult result;
            try {
                if (stratifiedLoadSave) {
                    CohortLoadSaveDriver.DriverResult driven = CohortLoadSaveDriver.runWithLoadSaves(
                            session,
                            policy,
                            context,
                            REAL_MEDIA_RECIPE,
                            improvements,
                            enhanced,
                            entry.seed(),
                            saveStorage,
                            hook,
                            observer,
                            MAX_STEP_BUDGET);
                    session = driven.session();
                    result = driven.finalRun();
                } else {
                    result = policy.advanceUntil(
                            session, LiberationLandmark.VICTORY_ENDING, _ -> false, MAX_STEP_BUDGET, hook);
                }
            } catch (AssertionError | RuntimeException ex) {
                record(ExecutionOutcome.FAULTED, RunAdjudication.ENGINE_DEFECT, session, hook, null);
                return PlaythroughScenarioResult.adjudicated(
                        this,
                        ExecutionOutcome.FAULTED,
                        RunAdjudication.ENGINE_DEFECT,
                        hook.commandsExecuted(),
                        0,
                        "Unhandled error",
                        ex.toString());
            }

            if (result.projection().health() == SessionHealth.SESSION_FAULTED || !observer.isClean()) {
                record(ExecutionOutcome.FAULTED, RunAdjudication.ENGINE_DEFECT, session, hook, result.projection());
                return PlaythroughScenarioResult.adjudicated(
                        this,
                        ExecutionOutcome.FAULTED,
                        RunAdjudication.ENGINE_DEFECT,
                        hook.commandsExecuted(),
                        0,
                        "Fault or invariant violation",
                        observer.violations().toString());
            }

            boolean reachedDefeat = result.projection().activeScreen() == NavigationScreen.DEFEAT_ENDING
                    || (result.detail() != null && result.detail().contains("Reached DEFEAT_ENDING"));
            if (reachedDefeat) {
                observer.verifyTerminalDefeat(session);
                RunAdjudication adj = !observer.isClean()
                        ? RunAdjudication.ENGINE_DEFECT
                        : (collector.totalUnexpectedRejections() > 0L
                                ? RunAdjudication.UNADJUDICATED_ANOMALY
                                : RunAdjudication.INVARIANT_CLEAN_DEFEAT);
                record(ExecutionOutcome.DEFEAT, adj, session, hook, result.projection());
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
                record(
                        ExecutionOutcome.BUDGET_EXHAUSTED,
                        RunAdjudication.UNADJUDICATED_ANOMALY,
                        session,
                        hook,
                        result.projection());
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
                    : (collector.totalUnexpectedRejections() > 0L
                            ? RunAdjudication.UNADJUDICATED_ANOMALY
                            : RunAdjudication.VERIFIED_VICTORY);
            record(ExecutionOutcome.VICTORY, adj, session, hook, result.projection());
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

        private void record(
                ExecutionOutcome outcome,
                RunAdjudication adjudication,
                PlaySession session,
                PolicyRunHook hook,
                SessionProjection proj) {
            CampaignDiagnostics diag = session.campaignDiagnostics().orElse(null);
            String rngHex = diag != null ? String.format(Locale.ROOT, "0x%016X", diag.randomState()) : "unavailable";
            long draws = diag != null ? diag.gameplayDraws() : -1L;
            ParityDigest digest = proj != null ? ParityDigest.capture(proj) : null;
            String digestText = digest != null ? digest.toString() : "null";
            List<String> trailing =
                    hook.trailingCommands().stream().map(Object::toString).toList();
            sink.put(
                    scenarioId,
                    new EditionRunRecord(
                            scenarioId,
                            entry.index(),
                            entry.seed(),
                            entry.seedHex(),
                            profile,
                            mediaMode.name(),
                            outcome.name(),
                            adjudication.name(),
                            hook.commandsExecuted(),
                            rngHex,
                            draws,
                            digestText,
                            trailing));
        }
    }
}
