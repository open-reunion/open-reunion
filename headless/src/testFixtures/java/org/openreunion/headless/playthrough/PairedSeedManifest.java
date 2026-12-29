package org.openreunion.headless.playthrough;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.SplittableRandom;
import org.openreunion.io.json.StrictJson;

/**
 * Reproducible manifest of distinct unsigned 32-bit paired seeds partitioned into development and held-out cohort
 * roles.
 */
public final class PairedSeedManifest {
    public static final int MANIFEST_VERSION = 1;
    public static final long DEFAULT_GENERATOR_SEED = 0x4F50_454E_5245_554EL;
    public static final int DEFAULT_DEVELOPMENT_PREFIX_SIZE = 5;
    public static final long EXCLUDED_PRIMARY_SEED = 777L;

    private static final long MAX_UNSIGNED_INT = 0xFFFF_FFFFL;

    private final int manifestVersion;
    private final String generatorSeedHex;
    private final String policyId;
    private final int developmentPrefixSize;
    private final List<Entry> entries;

    /** Cohort split assigned to a generated paired seed entry. */
    public enum CohortRole {
        DEVELOPMENT,
        HELDOUT
    }

    /** Single deterministic unsigned 32-bit seed entry within a {@link PairedSeedManifest}. */
    public record Entry(int index, long seed, String seedHex, CohortRole role) {
        public Entry {
            if (index < 0) {
                throw new IllegalArgumentException("index must be >= 0, got " + index);
            }
            if (seed < 1L || seed > MAX_UNSIGNED_INT) {
                throw new IllegalArgumentException("seed must be within [1, 0xFFFFFFFF], got " + seed);
            }
            Objects.requireNonNull(seedHex, "seedHex");
            if (seedHex.isBlank()) {
                throw new IllegalArgumentException("seedHex must not be blank");
            }
            Objects.requireNonNull(role, "role");
        }
    }

    private PairedSeedManifest(
            int manifestVersion,
            String generatorSeedHex,
            String policyId,
            int developmentPrefixSize,
            List<Entry> entries) {
        this.manifestVersion = manifestVersion;
        this.generatorSeedHex = generatorSeedHex;
        this.policyId = policyId;
        this.developmentPrefixSize = developmentPrefixSize;
        this.entries = List.copyOf(entries);
    }

    /**
     * Generates {@code totalSeeds} distinct unsigned 32-bit seeds in {@code [1, 0xFFFFFFFF]} via
     * {@link SplittableRandom}, skipping {@code excludedSeeds}, tagging indices {@code 0..developmentPrefixSize-1} as
     * {@link CohortRole#DEVELOPMENT} and remaining entries as {@link CohortRole#HELDOUT}.
     */
    public static PairedSeedManifest generate(
            int totalSeeds, int developmentPrefixSize, long generatorSeed, Set<Long> excludedSeeds, String policyId) {
        if (totalSeeds < 1) {
            throw new IllegalArgumentException("totalSeeds must be >= 1, got " + totalSeeds);
        }
        if (developmentPrefixSize < 0 || developmentPrefixSize > totalSeeds) {
            throw new IllegalArgumentException(
                    "developmentPrefixSize must be within [0, " + totalSeeds + "], got " + developmentPrefixSize);
        }
        Objects.requireNonNull(excludedSeeds, "excludedSeeds");
        Set<Long> excluded = HashSet.newHashSet(excludedSeeds.size());
        for (Long excludedSeed : excludedSeeds) {
            Objects.requireNonNull(excludedSeed, "excludedSeeds element");
            if (excludedSeed < 1L || excludedSeed > MAX_UNSIGNED_INT) {
                throw new IllegalArgumentException("excludedSeeds must be within [1, 0xFFFFFFFF], got " + excludedSeed);
            }
            excluded.add(excludedSeed);
        }
        long availableSeeds = MAX_UNSIGNED_INT - excluded.size();
        if (totalSeeds > availableSeeds) {
            throw new IllegalArgumentException(
                    "totalSeeds (" + totalSeeds + ") exceeds available seed space (" + availableSeeds + ")");
        }
        Objects.requireNonNull(policyId, "policyId");
        if (policyId.isBlank()) {
            throw new IllegalArgumentException("policyId must not be blank");
        }

        var random = new SplittableRandom(generatorSeed);
        Set<Long> seen = HashSet.newHashSet(totalSeeds);
        List<Entry> generated = new ArrayList<>(totalSeeds);
        while (generated.size() < totalSeeds) {
            long candidate = Integer.toUnsignedLong(random.nextInt());
            if (candidate == 0L || excluded.contains(candidate) || !seen.add(candidate)) {
                continue;
            }
            int index = generated.size();
            CohortRole role = index < developmentPrefixSize ? CohortRole.DEVELOPMENT : CohortRole.HELDOUT;
            String hex = String.format(Locale.ROOT, "0x%08X", candidate);
            generated.add(new Entry(index, candidate, hex, role));
        }

        String generatorHex = String.format(Locale.ROOT, "0x%016X", generatorSeed);
        return new PairedSeedManifest(MANIFEST_VERSION, generatorHex, policyId, developmentPrefixSize, generated);
    }

    /** Returns the manifest schema version. */
    public int manifestVersion() {
        return manifestVersion;
    }

    /** Returns the generator seed formatted as a 16-digit hexadecimal literal. */
    public String generatorSeedHex() {
        return generatorSeedHex;
    }

    /** Returns the policy identifier associated with this paired-seed cohort. */
    public String policyId() {
        return policyId;
    }

    /** Returns the number of leading entries assigned to {@link CohortRole#DEVELOPMENT}. */
    public int developmentPrefixSize() {
        return developmentPrefixSize;
    }

    /** Returns the immutable list of generated seed entries in generation order. */
    public List<Entry> entries() {
        return entries;
    }

    /** Encodes this manifest as compact canonical JSON via {@link StrictJson}. */
    public String toJson() {
        var entryDtos = entries.stream()
                .map(entry -> new EntryDto(
                        entry.index(),
                        entry.seed(),
                        entry.seedHex(),
                        entry.role().name()))
                .toList();
        var dto = new ManifestDto(manifestVersion, generatorSeedHex, policyId, developmentPrefixSize, entryDtos);
        return StrictJson.writeCompactJson(dto);
    }

    /** Writes the compact JSON representation of this manifest as UTF-8 to {@code path}. */
    public void writeTo(Path path) {
        Objects.requireNonNull(path, "path");
        try {
            Path parent = path.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(path, toJson(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed writing paired-seed manifest to " + path, ex);
        }
    }

    private record ManifestDto(
            int manifestVersion,
            String generatorSeedHex,
            String policyId,
            int developmentPrefixSize,
            List<EntryDto> entries) {}

    private record EntryDto(int index, long seed, String seedHex, String role) {}
}
