package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.SplittableRandom;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ExposedSeedsRegistryTest {

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "ExposedSeedsRegistry contains every required hardcoded test seed, LiberationCohort sampled seeds, and all 500 ce8127f cohort seeds")
    void containsAllHardcodedAndHistoricalSeeds() {
        List<Long> required = new ArrayList<>(List.of(
                1L, 501L, 502L, 503L, 504L, 505L, 506L, 777L, 808L, 824L, 909L, 919L, 941L, 942L, 961L, 962L, 963L,
                971L, 3013L, 3014L, 12_345L, 53_109L, 61_409L));
        var rng = new SplittableRandom(0x5245_554E_494F_4E0FL);
        for (int i = 0; i < 5; i++) {
            required.add(rng.nextLong(0x1_0000_0000L));
        }

        assertThat(ExposedSeedsRegistry.allExposedSeeds()).containsAll(required);
        assertThat(ExposedSeedsRegistry.historicalCohortSeeds()).hasSize(500);
        assertThat(ExposedSeedsRegistry.allExposedSeeds()).containsAll(ExposedSeedsRegistry.historicalCohortSeeds());
        assertThat(ExposedSeedsRegistry.sha256()).matches("[0-9a-f]{64}");
        for (long seed : required) {
            assertThat(ExposedSeedsRegistry.isExposed(seed)).isTrue();
        }
    }

    @Test
    @DisplayName(
            "PairedSeedManifest v2 samples disjointly from ExposedSeedsRegistry, accepts seed 0, round-trips with identical SHA-256, and enforces policy freeze lock")
    void manifestV2DisjointnessSeedZeroRoundTripAndFreezeLock() throws Exception {
        // Entry explicitly accepts seed 0 (fixes dropped seed 0 bug)
        var zeroEntry = new PairedSeedManifest.Entry(0, 0L, "0x00000000", PairedSeedManifest.CohortRole.DEVELOPMENT);
        assertThat(zeroEntry.seed()).isZero();

        String policySha = PolicySourceHasher.computeCurrentSha256();
        assertThat(policySha).matches("[0-9a-f]{64}");

        PairedSeedManifest manifest = PairedSeedManifest.generate(
                50,
                5,
                PairedSeedManifest.DEFAULT_GENERATOR_SEED,
                ExposedSeedsRegistry.allExposedSeeds(),
                "LiberationPolicy-v1",
                policySha);
        assertThat(manifest.manifestVersion()).isEqualTo(2);
        assertThat(manifest.samplingProtocol()).isEqualTo("UNIFORM_WITHOUT_REPLACEMENT_UINT32_MINUS_EXPOSED");
        assertThat(manifest.exposedSeedsCount())
                .isEqualTo(ExposedSeedsRegistry.allExposedSeeds().size());
        assertThat(manifest.exposedSeedsSha256()).isEqualTo(ExposedSeedsRegistry.sha256());
        assertThat(manifest.entries())
                .allSatisfy(entry -> assertThat(ExposedSeedsRegistry.isExposed(entry.seed()))
                        .as("Generated seed %d must not overlap ExposedSeedsRegistry", entry.seed())
                        .isFalse());

        // Excluding seed 0 is accepted (not rejected as out of range)
        PairedSeedManifest excludingZero = PairedSeedManifest.generate(3, 1, 1L, Set.of(0L), "policy", policySha);
        assertThat(excludingZero.entries()).hasSize(3);

        // Round-trip preserves exact SHA-256 and freeze lock
        Path file = tempDir.resolve("manifest-v2.json");
        manifest.writeTo(file);
        PairedSeedManifest loaded = PairedSeedManifest.loadFrom(file);
        assertThat(loaded.sha256()).isEqualTo(manifest.sha256());
        assertThat(loaded.entries()).isEqualTo(manifest.entries());
        assertThat(loaded.policySourceSha256()).isEqualTo(policySha);
        loaded.verifyPolicySourceFreeze(policySha);

        assertThatThrownBy(() -> loaded.verifyPolicySourceFreeze("deadbeef".repeat(8)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Policy source freeze mismatch");
    }

    @Test
    @DisplayName("PolicySourceHasher is deterministic and changes whenever a policy source file changes")
    void policySourceHasherDetectsEdits() throws Exception {
        Path dir = tempDir.resolve("policy-dir");
        Files.createDirectories(dir);
        Path policyFile = dir.resolve("SamplePolicy.java");
        Files.writeString(policyFile, "class SamplePolicy { int x = 1; }\n");
        String first = PolicySourceHasher.computeSha256(dir);
        String second = PolicySourceHasher.computeSha256(dir);
        assertThat(first).isEqualTo(second);

        // CRLF normalises identically to LF
        Files.writeString(policyFile, "class SamplePolicy { int x = 1; }\r\n");
        assertThat(PolicySourceHasher.computeSha256(dir)).isEqualTo(first);

        // Content change flips digest
        Files.writeString(policyFile, "class SamplePolicy { int x = 2; }\n");
        assertThat(PolicySourceHasher.computeSha256(dir)).isNotEqualTo(first);
    }
}
