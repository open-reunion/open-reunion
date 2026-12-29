package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.headless.CampaignPlaythroughPolicy.RunResult;
import org.openreunion.headless.LiberationLandmark;
import org.openreunion.headless.LiberationPolicy;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.GameCommand;
import org.openreunion.testing.bundled.InMemorySaveStorage;

/**
 * Policy observation isolation, seed determinism, and step-budget exhaustion verification for Earth liberation,
 * separated from {@link LiberationPlaythroughTest} and {@link LiberationCohortPlaythroughTest} so Gradle runs these
 * controls in their own test fork without contending for memory or workers with the full natural campaign suite.
 */
class LiberationControlsPlaythroughTest {

    @Test
    @DisplayName("LiberationPolicy and LiberationLandmark inspect only public SessionProjection and headless packages")
    void liberationPolicyUsesOnlyPublicObservations() throws IOException {
        for (String fileName : List.of("LiberationPolicy.java", "LiberationLandmark.java")) {
            Path path = Path.of("src/testFixtures/java/org/openreunion/headless", fileName);
            assertThat(path).isRegularFile();
            String source = Files.readString(path);
            assertThat(source)
                    .as("%s must never inspect campaignDiagnostics()", fileName)
                    .doesNotContain("campaignDiagnostics");
            List<String> imports = Files.readAllLines(path).stream()
                    .map(String::trim)
                    .filter(line -> line.startsWith("import "))
                    .toList();
            for (String imp : imports) {
                String target = imp.substring("import ".length())
                        .replace("static ", "")
                        .replace(";", "")
                        .trim();
                assertThat(target)
                        .as("Unexpected internal import %s in %s", target, fileName)
                        .satisfiesAnyOf(
                                t -> assertThat(t).startsWith("java."),
                                t -> assertThat(t).startsWith("org.openreunion.headless."),
                                t -> assertThat(t).startsWith("org.openreunion.model."),
                                t -> assertThat(t).isEqualTo("org.openreunion.preferences.Improvement"),
                                t -> assertThat(t).isEqualTo("org.openreunion.preferences.ImprovementSelections"),
                                t -> assertThat(t).isEqualTo("org.openreunion.session.PlaySession"),
                                t -> assertThat(t).startsWith("org.openreunion.session.command."),
                                t -> assertThat(t).startsWith("org.openreunion.session.projection."),
                                t -> assertThat(t).startsWith("org.openreunion.time."));
            }
        }
    }

    @Test
    @DisplayName("LiberationPolicy is deterministic on identical seed and stops cleanly when step budget is exhausted")
    void liberationPolicyDeterminismAndStepBudgetExhaustion() {
        var improvements = LiberationPlaythroughTest.defaultImprovements();
        var setupStorage = new InMemorySaveStorage();
        PlaySession setup = PlaySession.forSyntheticTesting(
                LiberationPlaythroughTest.CATALOGUE,
                NewGameSeedLoader.loadStandard(LiberationPlaythroughTest.CATALOGUE),
                improvements,
                LiberationPlaythroughTest.PRIMARY_SEED,
                setupStorage);
        RunResult setupPre =
                new LiberationPolicy().advanceTo(setup, LiberationLandmark.EARTH_FIRST_LOSS_SETTLED, 300_000);
        assertThat(setupPre.stopped()).as(setupPre.detail()).isTrue();
        LiberationPlaythroughTest.saveOrdinaryManualSlot(setup, 1, "earth-first-loss-settled");

        var slot = new SaveSlot.ManualSlot(1);
        byte[] checkpointBytes = setupStorage.rawBytes(slot).orElseThrow();
        var storageA = new InMemorySaveStorage();
        var storageB = new InMemorySaveStorage();
        storageA.putRawBytes(slot, checkpointBytes);
        storageB.putRawBytes(slot, checkpointBytes);

        PlaySession first = PlaySession.forRandomTesting(
                LiberationPlaythroughTest.CATALOGUE,
                NewGameSeedLoader.loadStandard(LiberationPlaythroughTest.CATALOGUE),
                LiberationPlaythroughTest.PRIMARY_SEED,
                storageA,
                () -> LiberationPlaythroughTest.PRIMARY_SEED);
        PlaySession second = PlaySession.forRandomTesting(
                LiberationPlaythroughTest.CATALOGUE,
                NewGameSeedLoader.loadStandard(LiberationPlaythroughTest.CATALOGUE),
                LiberationPlaythroughTest.PRIMARY_SEED,
                storageB,
                () -> LiberationPlaythroughTest.PRIMARY_SEED);
        for (PlaySession forked : List.of(first, second)) {
            CampaignPlaythroughStages.apply(forked, new GameCommand.OpenEntryDisk());
            CampaignPlaythroughStages.apply(forked, new GameCommand.LoadSave(slot));
        }

        RunResult firstRun = new LiberationPolicy().advanceTo(first, LiberationLandmark.VICTORY_ENDING, 250_000);
        RunResult secondRun = new LiberationPolicy().advanceTo(second, LiberationLandmark.VICTORY_ENDING, 250_000);
        assertThat(firstRun.stopped()).as(firstRun.detail()).isTrue();
        assertThat(secondRun.stopped()).as(secondRun.detail()).isTrue();
        assertThat(firstRun.commands()).isNotEmpty();
        assertThat(firstRun.commands()).isEqualTo(secondRun.commands());
        assertThat(second.campaignDiagnostics().orElseThrow().randomState())
                .isEqualTo(first.campaignDiagnostics().orElseThrow().randomState());

        PlaySession tight = PlaySession.forSyntheticTesting(
                LiberationPlaythroughTest.CATALOGUE,
                NewGameSeedLoader.loadStandard(LiberationPlaythroughTest.CATALOGUE),
                improvements,
                LiberationPlaythroughTest.PRIMARY_SEED,
                SaveStorage.unavailable());
        RunResult exhausted = new LiberationPolicy().advanceTo(tight, LiberationLandmark.CLEAN_EXIT, 10);
        assertThat(exhausted.stopped()).isFalse();
        assertThat(exhausted.commands()).hasSize(10);
    }
}
