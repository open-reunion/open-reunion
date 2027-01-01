package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.headless.playthrough.CampaignCohortQualificationTest.CohortProfile;
import org.openreunion.headless.playthrough.CampaignCohortQualificationTest.ScenarioMeta;
import org.openreunion.headless.playthrough.PairedSeedManifest.CohortRole;
import org.openreunion.headless.playthrough.PlaythroughSuiteRunner.MediaRoots;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.save.NewGameSeedLoader;
import org.opentest4j.TestAbortedException;

class CampaignCohortMediaAndPathTest {
    private static final Pattern ABSOLUTE_HOST_PATH =
            Pattern.compile("(?:/opt/|/home/|/tmp/|/var/|/Users/|[A-Za-z]:\\\\)");

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("CampaignCohortQualificationTest parses floppy, cd, procedural, and synthetic media modes strictly")
    void parsesMediaModeValuesStrictly() {
        assertThat(CampaignCohortQualificationTest.parseMediaMode(null))
                .isEqualTo(PlaythroughMediaMode.PROCEDURAL_SYNTHETIC);
        assertThat(CampaignCohortQualificationTest.parseMediaMode("floppy")).isEqualTo(PlaythroughMediaMode.FLOPPY);
        assertThat(CampaignCohortQualificationTest.parseMediaMode("  FLOPPY  ")).isEqualTo(PlaythroughMediaMode.FLOPPY);
        assertThat(CampaignCohortQualificationTest.parseMediaMode("cd")).isEqualTo(PlaythroughMediaMode.ENGLISH_CD);
        assertThat(CampaignCohortQualificationTest.parseMediaMode("english-cd"))
                .isEqualTo(PlaythroughMediaMode.ENGLISH_CD);
        assertThat(CampaignCohortQualificationTest.parseMediaMode("procedural"))
                .isEqualTo(PlaythroughMediaMode.PROCEDURAL_SYNTHETIC);
        assertThat(CampaignCohortQualificationTest.parseMediaMode("procedural-synthetic"))
                .isEqualTo(PlaythroughMediaMode.PROCEDURAL_SYNTHETIC);
        assertThat(CampaignCohortQualificationTest.parseMediaMode("synthetic"))
                .isEqualTo(PlaythroughMediaMode.SYNTHETIC);

        assertThatThrownBy(() -> CampaignCohortQualificationTest.parseMediaMode("   "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CampaignCohortQualificationTest.parseMediaMode("amiga"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName(
            "Emitted cohort summary Markdown and JSON reports contain zero absolute host filesystem paths even when reportDir is absolute")
    void emittedReportsContainZeroAbsoluteHostPaths() {
        Path absReportDir = tempDir.toAbsolutePath().resolve("nested/qualification");
        var manifest = PairedSeedManifest.generate(1, 1, 99L, Set.of(), "LiberationPolicy-v1");
        var scenario = new PlaythroughScenario() {
            @Override
            public String scenarioId() {
                return "classic-000-TEST";
            }

            @Override
            public String description() {
                return "Synthetic test";
            }

            @Override
            public PlaythroughMediaMode mediaMode() {
                return PlaythroughMediaMode.PROCEDURAL_SYNTHETIC;
            }

            @Override
            public long seed() {
                return manifest.entries().getFirst().seed();
            }

            @Override
            public PlaythroughScenarioResult execute(PlaythroughScenarioContext context) {
                return PlaythroughScenarioResult.verifiedVictory(this, 42L, 1, "ok");
            }
        };
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var report = PlaythroughSuiteRunner.run(
                List.of(scenario),
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                tempDir.resolve("runs"),
                MediaRoots.syntheticOnly());

        String summary = CampaignCohortQualificationTest.buildStatisticalSummary(
                manifest,
                CohortProfile.CLASSIC,
                PlaythroughMediaMode.PROCEDURAL_SYNTHETIC,
                1,
                report,
                Map.of(
                        scenario.scenarioId(),
                        new ScenarioMeta(
                                CampaignCohortQualificationTest.ScenarioProfile.CLASSIC,
                                CohortRole.DEVELOPMENT,
                                0,
                                manifest.entries().getFirst().seedHex())),
                absReportDir);
        String json = report.toJsonReport();

        assertThat(ABSOLUTE_HOST_PATH.matcher(summary).find())
                .as("Summary Markdown must not leak absolute host paths:\n%s", summary)
                .isFalse();
        assertThat(ABSOLUTE_HOST_PATH.matcher(json).find())
                .as("Report JSON must not leak absolute host paths:\n%s", json)
                .isFalse();
        assertThat(summary)
                .contains("cohort-manifest.json")
                .contains("`failures`")
                .contains("`.`");
        assertThat(CampaignCohortQualificationTest.relativiseForReport(absReportDir, absReportDir.resolve("failures")))
                .isEqualTo("failures");
    }

    @Test
    @DisplayName(
            "buildStatisticalSummary computes unconditional 95% UCB strictly on fixed single-profile HELDOUT rows and reports n/a on DEVELOPMENT or pooled rows")
    void statisticalSummaryComputesUcb95StrictlyOnHeldOutSingleProfileRows() {
        var manifest =
                PairedSeedManifest.generate(3, 1, 77L, ExposedSeedsRegistry.allExposedSeeds(), "LiberationPolicy-v1");
        var scenarios = new ArrayList<PlaythroughScenario>();
        var metaById = new LinkedHashMap<String, ScenarioMeta>();
        for (var entry : manifest.entries()) {
            String cId = String.format("classic-%03d-%s", entry.index(), entry.seedHex());
            String eId = String.format("enhanced-%03d-%s", entry.index(), entry.seedHex());
            scenarios.add(stub(cId, entry.seed()));
            scenarios.add(stub(eId, entry.seed()));
            metaById.put(
                    cId,
                    new ScenarioMeta(
                            CampaignCohortQualificationTest.ScenarioProfile.CLASSIC,
                            entry.role(),
                            entry.index(),
                            entry.seedHex()));
            metaById.put(
                    eId,
                    new ScenarioMeta(
                            CampaignCohortQualificationTest.ScenarioProfile.ENHANCED,
                            entry.role(),
                            entry.index(),
                            entry.seedHex()));
        }
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var report = PlaythroughSuiteRunner.run(
                scenarios,
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                tempDir.resolve("ucb-runs"),
                MediaRoots.syntheticOnly());

        String summary = CampaignCohortQualificationTest.buildStatisticalSummary(
                manifest, CohortProfile.BOTH, PlaythroughMediaMode.PROCEDURAL_SYNTHETIC, 3, report, metaById, tempDir);
        String expectedUcb = String.format(Locale.ROOT, "%.2f%%", (1.0 - Math.pow(0.05, 0.5)) * 100.0);
        assertThat(summary)
                .contains("| DEVELOPMENT / CLASSIC | 1 | 1 | 1 | 0 | 0 | 0 | 0 | 0 | 100.0% |")
                .contains("| HELDOUT / CLASSIC | 2 | 2 | 2 | 0 | 0 | 0 | 0 | 0 | 100.0% |")
                .contains("| HELDOUT / ENHANCED | 2 | 2 | 2 | 0 | 0 | 0 | 0 | 0 | 100.0% |")
                .contains(expectedUcb + " |")
                .doesNotContain("GAME_DEFECT")
                .doesNotContain("INFRASTRUCTURE_ADMISSION_FAILURE");
        assertThat(summary.lines()
                        .filter(l -> l.startsWith("| DEVELOPMENT / CLASSIC |"))
                        .findFirst()
                        .orElseThrow())
                .endsWith("| n/a |");
        assertThat(summary.lines()
                        .filter(l -> l.startsWith("| HELDOUT / ALL |"))
                        .findFirst()
                        .orElseThrow())
                .endsWith("| n/a |");
    }

    private static PlaythroughScenario stub(String id, long seed) {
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
                return PlaythroughScenarioResult.verifiedVictory(this, 10L, 1, "ok");
            }
        };
    }

    @Test
    @DisplayName(
            "CampaignCohortQualificationTest skips cleanly via JUnit Assumptions when real floppy or cd media root is unset")
    void skipsCleanlyWhenRealMediaRootIsUnset() {
        String prevMode = System.getProperty(CampaignCohortQualificationTest.MEDIA_MODE_PROPERTY);
        String prevFloppy = System.getProperty("openreunion.mediaDir");
        String prevCd = System.getProperty("openreunion.cdMediaDir");
        try {
            System.setProperty(CampaignCohortQualificationTest.MEDIA_MODE_PROPERTY, "floppy");
            System.clearProperty("openreunion.mediaDir");
            assertThatThrownBy(() -> CampaignCohortQualificationTest.assumeMediaAvailable(PlaythroughMediaMode.FLOPPY))
                    .isInstanceOf(TestAbortedException.class);

            System.setProperty(CampaignCohortQualificationTest.MEDIA_MODE_PROPERTY, "cd");
            System.clearProperty("openreunion.cdMediaDir");
            assertThatThrownBy(
                            () -> CampaignCohortQualificationTest.assumeMediaAvailable(PlaythroughMediaMode.ENGLISH_CD))
                    .isInstanceOf(TestAbortedException.class);

            CampaignCohortQualificationTest.assumeMediaAvailable(PlaythroughMediaMode.PROCEDURAL_SYNTHETIC);
            CampaignCohortQualificationTest.assumeMediaAvailable(PlaythroughMediaMode.SYNTHETIC);
        } finally {
            restoreProp(CampaignCohortQualificationTest.MEDIA_MODE_PROPERTY, prevMode);
            restoreProp("openreunion.mediaDir", prevFloppy);
            restoreProp("openreunion.cdMediaDir", prevCd);
        }
    }

    private static void restoreProp(String key, String value) {
        if (value == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, value);
        }
    }
}
