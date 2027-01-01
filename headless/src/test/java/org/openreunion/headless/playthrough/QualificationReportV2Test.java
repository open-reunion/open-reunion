package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import org.assertj.core.data.Offset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.headless.playthrough.FailureDiagnosticsStore.FailureBundleV2;
import org.openreunion.headless.playthrough.QualificationReportV2.ExecutionSummary;
import org.openreunion.headless.playthrough.QualificationReportV2.Provenance;
import org.openreunion.headless.playthrough.QualificationReportV2.ScenarioEntry;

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
