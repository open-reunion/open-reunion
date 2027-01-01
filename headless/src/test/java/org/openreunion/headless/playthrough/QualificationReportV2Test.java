package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Pattern;
import org.assertj.core.data.Offset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.headless.playthrough.CampaignCohortQualificationTest.ScenarioMeta;
import org.openreunion.headless.playthrough.CampaignCohortQualificationTest.ScenarioProfile;
import org.openreunion.headless.playthrough.FailureDiagnosticsStore.FailureBundleV2;
import org.openreunion.headless.playthrough.PairedSeedManifest.CohortRole;
import org.openreunion.headless.playthrough.QualificationReportV2.DiagnosticSnapshotDto;
import org.openreunion.headless.playthrough.QualificationReportV2.ExecutionSummary;
import org.openreunion.headless.playthrough.QualificationReportV2.Provenance;
import org.openreunion.headless.playthrough.QualificationReportV2.ScenarioEntry;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.StrictJson;

class QualificationReportV2Test {
    private static final Pattern ABSOLUTE_HOST_PATH =
            Pattern.compile("(?:/opt/|/home/|/tmp/|/var/|/Users/|[A-Za-z]:\\\\)");

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "QualificationReportV2 round-trips Schema v2 provenance, per-profile unconditional held-out UCB95, and survival-conditioned exposure label without prose parsing or host paths")
    void schemaV2RoundTripUcbAndZeroHostPaths() {
        var provenance = new Provenance(
                "0123456789abcdef0123456789abcdef01234567",
                "fedcba9876543210fedcba9876543210fedcba98",
                false,
                "25",
                "Linux",
                "amd64",
                "1.0.0-SNAPSHOT",
                1,
                QualificationReportV2.HARNESS_VERSION,
                "LiberationPolicy-v1",
                "a".repeat(64),
                "b".repeat(64),
                PairedSeedManifest.SAMPLING_PROTOCOL,
                "c".repeat(64),
                QualificationReportV2.schemaMediaMode(PlaythroughMediaMode.SYNTHETIC),
                QualificationReportV2.mediaDisclaimerFor(PlaythroughMediaMode.SYNTHETIC),
                "d".repeat(64));
        var execution = new ExecutionSummary("fixed(4)", 4, 1000L, 3500L, 350L, ".", "cohort-manifest.json");
        var entries = List.of(
                scenario(
                        "classic-000",
                        "CLASSIC",
                        "DEVELOPMENT",
                        0,
                        10L,
                        ExecutionOutcome.VICTORY,
                        RunAdjudication.VERIFIED_VICTORY,
                        6),
                scenario(
                        "classic-001",
                        "CLASSIC",
                        "HELDOUT",
                        1,
                        11L,
                        ExecutionOutcome.VICTORY,
                        RunAdjudication.VERIFIED_VICTORY,
                        6),
                scenario(
                        "classic-002",
                        "CLASSIC",
                        "HELDOUT",
                        2,
                        12L,
                        ExecutionOutcome.DEFEAT,
                        RunAdjudication.INVARIANT_CLEAN_DEFEAT,
                        4),
                scenario(
                        "enhanced-000",
                        "ENHANCED",
                        "HELDOUT",
                        0,
                        10L,
                        ExecutionOutcome.BUDGET_EXHAUSTED,
                        RunAdjudication.UNADJUDICATED_ANOMALY,
                        3));

        QualificationReportV2 report = QualificationReportV2.build(provenance, execution, entries);
        String json = report.toJson();
        String md = report.toMarkdown();

        assertThat(json).doesNotContain("triageDisposition");
        assertThat(ABSOLUTE_HOST_PATH.matcher(json).find()).isFalse();
        assertThat(ABSOLUTE_HOST_PATH.matcher(md).find()).isFalse();
        assertThat(md).contains(QualificationReportV2.LEGACY_SYNTHETIC_DISCLAIMER);
        assertThat(md).contains(QualificationReportV2.SURVIVAL_CONDITIONED_LABEL);

        QualificationReportV2 parsed = QualificationReportV2.fromJson(json);
        assertThat(parsed.qualificationReportSchemaVersion()).isEqualTo(2);
        assertThat(parsed.provenance()).isEqualTo(provenance);
        assertThat(parsed.execution()).isEqualTo(execution);
        assertThat(parsed.scenarios()).hasSize(4);

        var classic = parsed.profileSummaries().stream()
                .filter(p -> "CLASSIC".equals(p.profile()))
                .findFirst()
                .orElseThrow();
        // Fixed held-out n=2 on CLASSIC (DEVELOPMENT excluded, INVARIANT_CLEAN_DEFEAT is not a defect/anomaly)
        assertThat(classic.heldOutCount()).isEqualTo(2L);
        assertThat(classic.unconditionalHeldOutUcb95Value()).isCloseTo(1.0 - Math.pow(0.05, 0.5), Offset.offset(1e-6));
        assertThat(classic.survivalConditionedStageExposure().label())
                .isEqualTo(QualificationReportV2.SURVIVAL_CONDITIONED_LABEL);
        assertThat(classic.survivalConditionedStageExposure().reachedGrade4Plus())
                .isEqualTo(3L);
        assertThat(classic.survivalConditionedStageExposure().reachedGrade5Plus())
                .isEqualTo(2L);

        var enhanced = parsed.profileSummaries().stream()
                .filter(p -> "ENHANCED".equals(p.profile()))
                .findFirst()
                .orElseThrow();
        // UNADJUDICATED_ANOMALY on held-out invalidates zero-failure UCB95
        assertThat(enhanced.heldOutCount()).isEqualTo(1L);
        assertThat(enhanced.unconditionalHeldOutUcb95()).isNull();
    }

    @Test
    @DisplayName(
            "FailureDiagnosticsStore isolates classic/enhanced directories without cross-wiping and fails fast on stale manifestSha256 or unstamped orphaned files")
    void failureStoreIsolatesProfilesAndFailsFastOnStaleManifest() throws Exception {
        Path failuresRoot = tempDir.resolve("failures");
        String manifestA = "1".repeat(64);
        String manifestB = "2".repeat(64);

        Path classicFile = FailureDiagnosticsStore.writeFailure(
                failuresRoot, "classic", manifestA, bundle(manifestA, "CLASSIC", "classic-001"));
        Path enhancedFile = FailureDiagnosticsStore.writeFailure(
                failuresRoot, "enhanced", manifestA, bundle(manifestA, "ENHANCED", "enhanced-001"));

        assertThat(classicFile).isRegularFile();
        assertThat(enhancedFile).isRegularFile();
        assertThat(classicFile.getParent().getFileName().toString()).isEqualTo("classic");
        assertThat(enhancedFile.getParent().getFileName().toString()).isEqualTo("enhanced");

        // Re-preparing with same manifest keeps sibling files intact
        FailureDiagnosticsStore.prepareProfileDir(failuresRoot, "classic", manifestA);
        assertThat(classicFile).isRegularFile();
        assertThat(enhancedFile).isRegularFile();

        // Stale manifest fails fast
        assertThatThrownBy(() -> FailureDiagnosticsStore.prepareProfileDir(failuresRoot, "classic", manifestB))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Stale failure diagnostics");

        // Unstamped orphaned failure JSON fails fast
        Path orphanRoot = tempDir.resolve("orphan-failures");
        Path orphanClassic = orphanRoot.resolve("classic");
        Files.createDirectories(orphanClassic);
        Files.writeString(orphanClassic.resolve("failure-old.json"), "{}");
        assertThatThrownBy(() -> FailureDiagnosticsStore.prepareProfileDir(orphanRoot, "classic", manifestA))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Unstamped orphaned failure files");
    }

    @Test
    @DisplayName(
            "FailureDiagnosticsStore handles 12 concurrent workers writing 120 failure bundles to one profile dir without stamp races")
    void concurrentFailureWritesDoNotRaceOnManifestStamp() throws Exception {
        Path failuresRoot = tempDir.resolve("concurrent-failures");
        String manifestSha = "3".repeat(64);
        int workers = 12;
        int perWorker = 10;
        var startGate = new CountDownLatch(1);
        var futures = new ArrayList<Future<Path>>(workers * perWorker);
        try (var pool = Executors.newFixedThreadPool(workers)) {
            for (int w = 0; w < workers; w++) {
                int workerId = w;
                futures.add(pool.submit(() -> {
                    startGate.await();
                    Path last = null;
                    for (int i = 0; i < perWorker; i++) {
                        String id = "classic-" + workerId + "-" + i;
                        last = FailureDiagnosticsStore.writeFailure(
                                failuresRoot, "classic", manifestSha, bundle(manifestSha, "CLASSIC", id));
                    }
                    return last;
                }));
            }
            startGate.countDown();
            for (var f : futures) {
                assertThat(f.get()).isRegularFile();
            }
        }
        assertThat(Files.readString(failuresRoot.resolve("classic/.manifest-sha256"))
                        .strip())
                .isEqualTo(manifestSha);
        try (var stream = Files.list(failuresRoot.resolve("classic"))) {
            List<Path> jsonFiles = stream.filter(p -> p.getFileName().toString().endsWith(".json"))
                    .toList();
            assertThat(jsonFiles).hasSize(workers * perWorker);
            for (Path file : jsonFiles) {
                var parsed = StrictJson.parseObject(
                        Files.readString(file), JsonBudget.COMMAND_RESPONSE, NullPolicy.FORBID_ALL);
                assertThat(parsed.requireString("manifestSha256")).isEqualTo(manifestSha);
            }
        }
    }

    @Test
    @DisplayName(
            "QualificationReportV2 round-trips populated DiagnosticSnapshotDto, InvariantViolation list, and separate heldOutStageExposure")
    void roundTripsPopulatedDiagnosticsViolationsAndHeldOutExposure() {
        var provenance = new Provenance(
                "0123456789abcdef0123456789abcdef01234567",
                "fedcba9876543210fedcba9876543210fedcba98",
                false,
                "25",
                "Linux",
                "amd64",
                "1.0.0-SNAPSHOT",
                1,
                QualificationReportV2.HARNESS_VERSION,
                "LiberationPolicy-v1",
                "a".repeat(64),
                "b".repeat(64),
                PairedSeedManifest.SAMPLING_PROTOCOL,
                "c".repeat(64),
                QualificationReportV2.schemaMediaMode(PlaythroughMediaMode.PROCEDURAL_SYNTHETIC),
                "",
                "d".repeat(64));
        var execution = new ExecutionSummary("fixed(4)", 4, 1000L, 2000L, 200L, ".", "cohort-manifest.json");
        var diag = new DiagnosticSnapshotDto(
                14962,
                4,
                12_345L,
                25_000,
                "30.0000",
                100,
                200,
                300,
                400,
                500,
                600,
                10_008,
                true,
                true,
                true,
                true,
                false,
                false,
                List.of(),
                List.of(),
                List.of(),
                Map.of("BATTLE_TANK", 10),
                true,
                14960,
                "amnesty.p5");
        var violation = new SessionInvariantObserver.InvariantViolation(
                "SPACE_COMBAT_HOSTILE_LOSS_BOUNDS", 14962, "battle#5 hostileLoss=52 pre=40");
        var devWin = scenario(
                "classic-000",
                "CLASSIC",
                "DEVELOPMENT",
                0,
                1L,
                ExecutionOutcome.VICTORY,
                RunAdjudication.VERIFIED_VICTORY,
                6);
        var heldDefeat = new ScenarioEntry(
                "classic-001",
                "CLASSIC",
                "HELDOUT",
                1,
                2L,
                "0x00000002",
                ExecutionOutcome.DEFEAT,
                RunAdjudication.ENGINE_DEFECT,
                1000L,
                500L,
                14962,
                4,
                "GRADE_4",
                "Defeat[cause=HOME_COLONY_LOST_GROUND]",
                100L,
                List.of("ECONOMY_NON_NEGATIVE"),
                List.of(violation),
                0,
                0L,
                "0x0000000000000001",
                42L,
                diag,
                List.of("GRADE_4@10000"),
                List.of("EndSpaceBattle"));

        QualificationReportV2 parsed = QualificationReportV2.fromJson(
                QualificationReportV2.build(provenance, execution, List.of(devWin, heldDefeat))
                        .toJson());
        var classic = parsed.profileSummaries().getFirst();
        assertThat(classic.heldOutCount()).isEqualTo(1L);
        assertThat(classic.heldOutStageExposure().reachedGrade4Plus()).isEqualTo(1L);
        assertThat(classic.heldOutStageExposure().reachedGrade5Plus()).isZero();
        assertThat(classic.survivalConditionedStageExposure().reachedGrade5Plus())
                .isEqualTo(1L);
        assertThat(parsed.scenarios().get(1).diagnostics()).isEqualTo(diag);
        assertThat(parsed.scenarios().get(1).invariantViolations()).containsExactly(violation);
    }

    @Test
    @DisplayName(
            "assembleScenarioEntries synthesises fallback ScenarioEntry for unrecorded worker failures so held-out UCB95 is never fail-open")
    void assembleScenarioEntriesPreventsFailOpenUcb95OnUnrecordedWorkerFailure() {
        var metaById = Map.of(
                "classic-000", new ScenarioMeta(ScenarioProfile.CLASSIC, CohortRole.HELDOUT, 0, "0x00000001"),
                "classic-001", new ScenarioMeta(ScenarioProfile.CLASSIC, CohortRole.HELDOUT, 1, "0x00000002"));
        var stubOk = stubScenario("classic-000", 1L);
        var stubCrash = stubScenario("classic-001", 2L);
        var results = List.of(
                PlaythroughScenarioResult.verifiedVictory(stubOk, 50L, 2, "ok"),
                PlaythroughScenarioResult.adjudicated(
                        stubCrash,
                        ExecutionOutcome.FAULTED,
                        RunAdjudication.INFRASTRUCTURE_BLOCKED,
                        0L,
                        0,
                        "IO failure",
                        "disk full"));
        var recorded = Map.of(
                "classic-000",
                scenario(
                        "classic-000",
                        "CLASSIC",
                        "HELDOUT",
                        0,
                        1L,
                        ExecutionOutcome.VICTORY,
                        RunAdjudication.VERIFIED_VICTORY,
                        6));

        List<ScenarioEntry> assembled =
                CampaignCohortQualificationTest.assembleScenarioEntries(results, metaById, recorded);
        assertThat(assembled).hasSize(2);
        var report = QualificationReportV2.build(
                new Provenance(
                        "a",
                        "b",
                        false,
                        "25",
                        "Linux",
                        "amd64",
                        "dev",
                        1,
                        QualificationReportV2.HARNESS_VERSION,
                        "p",
                        "a".repeat(64),
                        "b".repeat(64),
                        PairedSeedManifest.SAMPLING_PROTOCOL,
                        "c".repeat(64),
                        "PROCEDURAL_SYNTHETIC",
                        "",
                        "d".repeat(64)),
                new ExecutionSummary("full", 1, 10L, 10L, 100L, ".", "cohort-manifest.json"),
                assembled);
        var summary = report.profileSummaries().getFirst();
        assertThat(summary.requested()).isEqualTo(2L);
        assertThat(summary.heldOutCount()).isEqualTo(2L);
        assertThat(summary.unconditionalHeldOutUcb95())
                .as("Unrecorded INFRASTRUCTURE_BLOCKED must invalidate unconditional held-out UCB95")
                .isNull();
    }

    private static PlaythroughScenario stubScenario(String id, long seed) {
        return new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return id;
            }

            @Override
            public String description() {
                return id;
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return PlaythroughMediaMode.PROCEDURAL_SYNTHETIC;
            }

            @Override
            public long seed() {
                return seed;
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) {
                throw new AssertionError("stub");
            }
        };
    }

    private static ScenarioEntry scenario(
            String id,
            String profile,
            String role,
            int index,
            long seed,
            ExecutionOutcome outcome,
            RunAdjudication adj,
            int grade) {
        return new ScenarioEntry(
                id,
                profile,
                role,
                index,
                seed,
                String.format("0x%08X", seed),
                outcome,
                adj,
                100L,
                500L,
                1000,
                grade,
                "GRADE_" + grade,
                "NONE",
                10L,
                List.of("ECONOMY_NON_NEGATIVE"),
                List.of(),
                0,
                0L,
                "0x0000000000000001",
                42L,
                null,
                List.of("GRADE_" + grade + "@1000"),
                List.of("AdvanceOpportunity"));
    }

    private static FailureBundleV2 bundle(String manifestSha, String profile, String scenarioId) {
        return new FailureBundleV2(
                QualificationReportV2.SCHEMA_VERSION,
                manifestSha,
                "a".repeat(64),
                profile,
                scenarioId,
                42L,
                "0x0000002A",
                "DEFEAT",
                "INVARIANT_CLEAN_DEFEAT",
                1234L,
                5000,
                3,
                "Defeat(HOME_COLONY_LOST_GROUND)",
                "0x0000000000000001",
                99L,
                "defeat",
                "clean",
                null,
                List.of(),
                List.of("DEFEAT_ENTERED@5000"),
                List.of("EndGroundBattle"));
    }
}
