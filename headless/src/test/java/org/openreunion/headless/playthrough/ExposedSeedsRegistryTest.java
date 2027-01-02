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
                1L,
                211L,
                501L,
                502L,
                503L,
                504L,
                505L,
                506L,
                733L,
                777L,
                808L,
                824L,
                909L,
                919L,
                941L,
                942L,
                961L,
                962L,
                963L,
                971L,
                3013L,
                3014L,
                12_345L,
                53_109L,
                61_409L,
                5L,
                9_001L,
                0x246BA5C5L,
                0x858C183AL,
                0xAF60CD40L,
                0x0B595129L,
                0xD7CCB9ECL,
                0x65D47DDEL,
                0x6E9148EDL,
                0xCF8E79F7L,
                0xAF6ABD94L,
                0x2FB6BE82L,
                0x87D2D4FEL,
                0x811C0143L,
                0x67285159L,
                0xAB74E8FCL,
                0x95D9E9A8L,
                0x8151FB4AL,
                0xC23C25FEL,
                0x211AC1BFL));
        var rng = new SplittableRandom(0x5245_554E_494F_4E0FL);
        for (int i = 0; i < 5; i++) {
            required.add(rng.nextLong(0x1_0000_0000L));
        }

        assertThat(ExposedSeedsRegistry.allExposedSeeds()).containsAll(required);
        assertThat(ExposedSeedsRegistry.historicalCohortSeeds()).hasSize(500);
        assertThat(ExposedSeedsRegistry.heldOutV2CohortSeeds()).hasSize(500);
        assertThat(ExposedSeedsRegistry.allExposedSeeds()).containsAll(ExposedSeedsRegistry.historicalCohortSeeds());
        assertThat(ExposedSeedsRegistry.allExposedSeeds()).containsAll(ExposedSeedsRegistry.heldOutV2CohortSeeds());
        assertThat(ExposedSeedsRegistry.allExposedSeeds()).hasSize(1_430);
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

        // Held-out overlap check fails fast when any HELDOUT seed is exposed
        assertThatThrownBy(() -> loaded.verifyHeldOutDisjointFromExposed(
                        Set.of(loaded.entries().get(10).seed())))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Held-out seed overlap");

        // Structural validation rejects mismatched seedHex, mismatched role, and blank policySourceSha256
        String badRole = manifest.toJson().replaceFirst("\"HELDOUT\"", "\"DEVELOPMENT\"");
        assertThatThrownBy(() -> PairedSeedManifest.fromJson(badRole))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("role mismatch");
        String badHex =
                manifest.toJson().replaceFirst(manifest.entries().getFirst().seedHex(), "0x00000000");
        assertThatThrownBy(() -> PairedSeedManifest.fromJson(badHex))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("seedHex mismatch");
        String blankPolicy = manifest.toJson().replace(policySha, "   ");
        assertThatThrownBy(() -> PairedSeedManifest.fromJson(blankPolicy))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must not be blank");
    }

    @Test
    @DisplayName("PolicySourceHasher hashes policy subpackages recursively while ignoring playthrough harness sources")
    void policySourceHasherHashesSubpackagesRecursivelyIgnoringPlaythrough() throws Exception {
        Path dir = tempDir.resolve("policy-tree");
        Path sub = dir.resolve("policy");
        Path playthrough = dir.resolve("playthrough");
        Files.createDirectories(sub);
        Files.createDirectories(playthrough);
        Files.writeString(dir.resolve("RootPolicy.java"), "class RootPolicy {}\n");
        Files.writeString(sub.resolve("SubPolicy.java"), "class SubPolicy { int v = 1; }\n");
        Files.writeString(playthrough.resolve("Harness.java"), "class Harness { int h = 1; }\n");

        String baseline = PolicySourceHasher.computeSha256(dir);

        // Editing playthrough/ does not invalidate the policy freeze lock.
        Files.writeString(playthrough.resolve("Harness.java"), "class Harness { int h = 2; }\n");
        assertThat(PolicySourceHasher.computeSha256(dir)).isEqualTo(baseline);

        // Editing a policy subpackage file MUST flip the digest.
        Files.writeString(sub.resolve("SubPolicy.java"), "class SubPolicy { int v = 2; }\n");
        assertThat(PolicySourceHasher.computeSha256(dir)).isNotEqualTo(baseline);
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

    @Test
    @DisplayName(
            "CampaignCohortQualificationTest parses default, hex, and random generator seeds and defaults devPrefix to 0 for custom seeds")
    void parsesGeneratorSeedAndDevelopmentPrefixOptions() {
        assertThat(CampaignCohortQualificationTest.parseGeneratorSeed(null))
                .isEqualTo(PairedSeedManifest.DEFAULT_GENERATOR_SEED);
        assertThat(CampaignCohortQualificationTest.parseGeneratorSeed("0x4845_4C44_4F55_5402"))
                .isEqualTo(0x4845_4C44_4F55_5402L);
        long firstRandom = CampaignCohortQualificationTest.parseGeneratorSeed("random");
        long secondRandom = CampaignCohortQualificationTest.parseGeneratorSeed("RANDOM");
        assertThat(firstRandom)
                .as("Two consecutive SecureRandom generator seeds should differ")
                .isNotEqualTo(secondRandom);
        assertThatThrownBy(() -> CampaignCohortQualificationTest.parseGeneratorSeed("   "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CampaignCohortQualificationTest.parseGeneratorSeed("not-hex"))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(CampaignCohortQualificationTest.parseDevelopmentPrefixSize(null, 10, true))
                .isZero();
        assertThat(CampaignCohortQualificationTest.parseDevelopmentPrefixSize(null, 10, false))
                .isEqualTo(PairedSeedManifest.DEFAULT_DEVELOPMENT_PREFIX_SIZE);
        assertThat(CampaignCohortQualificationTest.parseDevelopmentPrefixSize("3", 10, true))
                .isEqualTo(3);
        assertThatThrownBy(() -> CampaignCohortQualificationTest.parseDevelopmentPrefixSize("-1", 10, true))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CampaignCohortQualificationTest.parseDevelopmentPrefixSize("11", 10, true))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CampaignCohortQualificationTest.parseDevelopmentPrefixSize("  ", 10, true))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
