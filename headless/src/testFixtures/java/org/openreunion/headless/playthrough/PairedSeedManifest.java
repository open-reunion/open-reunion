package org.openreunion.headless.playthrough;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.SplittableRandom;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.ParsedJsonObject;
import org.openreunion.io.json.StrictJson;

/**
 * Reproducible Schema v2 manifest of distinct unsigned 32-bit paired seeds in {@code [0, 0xFFFFFFFF]} sampled uniformly
 * without replacement outside {@link ExposedSeedsRegistry} (or a caller-supplied exclusion set).
 *
 * <p>Records {@code policySourceSha256} and {@code samplingProtocol} so frozen cohorts fail fast if policy sources
 * drift after generation.
 */
public final class PairedSeedManifest {
    public static final int MANIFEST_VERSION = 2;
    public static final long DEFAULT_GENERATOR_SEED = 0x4F50_454E_5245_554EL;
    public static final int DEFAULT_DEVELOPMENT_PREFIX_SIZE = 5;
    public static final String SAMPLING_PROTOCOL = "UNIFORM_WITHOUT_REPLACEMENT_UINT32_MINUS_EXPOSED";

    private static final long MAX_UNSIGNED_INT = 0xFFFF_FFFFL;
    private static final long TOTAL_UINT32_VALUES = 0x1_0000_0000L;
    private static final JsonBudget MANIFEST_JSON_BUDGET = new JsonBudget(8 * 1024 * 1024, 8, 250_000, 4_096, 10_000);
    private static final HexFormat HEX = HexFormat.of();

    private final int manifestVersion;
    private final String generatorSeedHex;
    private final String policyId;
    private final String policySourceSha256;
    private final String samplingProtocol;
    private final int exposedSeedsCount;
    private final String exposedSeedsSha256;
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
            if (seed < 0L || seed > MAX_UNSIGNED_INT) {
                throw new IllegalArgumentException("seed must be within [0, 0xFFFFFFFF], got " + seed);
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
            String policySourceSha256,
            String samplingProtocol,
            int exposedSeedsCount,
            String exposedSeedsSha256,
            int developmentPrefixSize,
            List<Entry> entries) {
        this.manifestVersion = manifestVersion;
        this.generatorSeedHex = generatorSeedHex;
        this.policyId = policyId;
        this.policySourceSha256 = policySourceSha256;
        this.samplingProtocol = samplingProtocol;
        this.exposedSeedsCount = exposedSeedsCount;
        this.exposedSeedsSha256 = exposedSeedsSha256;
        this.developmentPrefixSize = developmentPrefixSize;
        this.entries = List.copyOf(entries);
    }

    /**
     * Generates a v2 manifest using {@link #SAMPLING_PROTOCOL} and the live
     * {@link PolicySourceHasher#computeCurrentSha256()} fingerprint (prefer the explicit 6-arg overload when locking a
     * pre-computed digest).
     */
    public static PairedSeedManifest generate(
            int totalSeeds, int developmentPrefixSize, long generatorSeed, Set<Long> excludedSeeds, String policyId) {
        return generate(
                totalSeeds,
                developmentPrefixSize,
                generatorSeed,
                excludedSeeds,
                policyId,
                PolicySourceHasher.computeCurrentSha256());
    }

    /**
     * Generates {@code totalSeeds} distinct unsigned 32-bit seeds in {@code [0, 0xFFFFFFFF]} via
     * {@link SplittableRandom} without replacement, excluding {@code excludedSeeds}, recording
     * {@code policySourceSha256} and {@link #SAMPLING_PROTOCOL}.
     */
    public static PairedSeedManifest generate(
            int totalSeeds,
            int developmentPrefixSize,
            long generatorSeed,
            Set<Long> excludedSeeds,
            String policyId,
            String policySourceSha256) {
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
            if (excludedSeed < 0L || excludedSeed > MAX_UNSIGNED_INT) {
                throw new IllegalArgumentException("excludedSeeds must be within [0, 0xFFFFFFFF], got " + excludedSeed);
            }
            excluded.add(excludedSeed);
        }
        long availableSeeds = TOTAL_UINT32_VALUES - excluded.size();
        if (totalSeeds > availableSeeds) {
            throw new IllegalArgumentException(
                    "totalSeeds (" + totalSeeds + ") exceeds available seed space (" + availableSeeds + ")");
        }
        Objects.requireNonNull(policyId, "policyId");
        if (policyId.isBlank()) {
            throw new IllegalArgumentException("policyId must not be blank");
        }
        Objects.requireNonNull(policySourceSha256, "policySourceSha256");
        if (policySourceSha256.isBlank()) {
            throw new IllegalArgumentException("policySourceSha256 must not be blank");
        }

        var random = new SplittableRandom(generatorSeed);
        Set<Long> seen = HashSet.newHashSet(totalSeeds);
        List<Entry> generated = new ArrayList<>(totalSeeds);
        while (generated.size() < totalSeeds) {
            long candidate = Integer.toUnsignedLong(random.nextInt());
            if (excluded.contains(candidate) || !seen.add(candidate)) {
                continue;
            }
            int index = generated.size();
            CohortRole role = index < developmentPrefixSize ? CohortRole.DEVELOPMENT : CohortRole.HELDOUT;
            String hex = String.format(Locale.ROOT, "0x%08X", candidate);
            generated.add(new Entry(index, candidate, hex, role));
        }

        String generatorHex = String.format(Locale.ROOT, "0x%016X", generatorSeed);
        String exposedHash = hashSeedSet(excluded);
        return new PairedSeedManifest(
                MANIFEST_VERSION,
                generatorHex,
                policyId,
                policySourceSha256,
                SAMPLING_PROTOCOL,
                excluded.size(),
                exposedHash,
                developmentPrefixSize,
                generated);
    }

    /** Returns the manifest schema version ({@value #MANIFEST_VERSION}). */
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

    /** Returns the SHA-256 fingerprint of the policy source files locked to this manifest. */
    public String policySourceSha256() {
        return policySourceSha256;
    }

    /** Returns the declared sampling protocol identifier. */
    public String samplingProtocol() {
        return samplingProtocol;
    }

    /** Returns the number of excluded exposed seeds recorded at manifest generation time. */
    public int exposedSeedsCount() {
        return exposedSeedsCount;
    }

    /** Returns the SHA-256 digest of the sorted excluded exposed seeds set. */
    public String exposedSeedsSha256() {
        return exposedSeedsSha256;
    }

    /** Returns the number of leading entries assigned to {@link CohortRole#DEVELOPMENT}. */
    public int developmentPrefixSize() {
        return developmentPrefixSize;
    }

    /** Returns the immutable list of generated seed entries in generation order. */
    public List<Entry> entries() {
        return entries;
    }

    /** Returns the lowercase SHA-256 digest over {@link #toJson()}. */
    public String sha256() {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HEX.formatHex(digest.digest(toJson().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 MessageDigest unavailable", ex);
        }
    }

    /**
     * Enforces the one-shot freeze lock asserting that {@code livePolicySourceSha256} matches
     * {@link #policySourceSha256()}.
     *
     * @throws IllegalStateException when policy sources have drifted since the manifest was generated
     */
    public void verifyPolicySourceFreeze(String livePolicySourceSha256) {
        Objects.requireNonNull(livePolicySourceSha256, "livePolicySourceSha256");
        if (!policySourceSha256.equals(livePolicySourceSha256)) {
            throw new IllegalStateException("Policy source freeze mismatch: manifest locked policySourceSha256="
                    + policySourceSha256
                    + " but live workspace has policySourceSha256="
                    + livePolicySourceSha256
                    + ". Retire this cohort into ExposedSeedsRegistry and draw a fresh manifest.");
        }
    }

    /**
     * Verifies that no {@link CohortRole#HELDOUT} seed in this manifest overlaps {@code exposedSeeds}.
     *
     * @throws IllegalStateException if any held-out entry has already been exposed
     */
    public void verifyHeldOutDisjointFromExposed(Set<Long> exposedSeeds) {
        Objects.requireNonNull(exposedSeeds, "exposedSeeds");
        for (Entry entry : entries) {
            if (entry.role() == CohortRole.HELDOUT && exposedSeeds.contains(entry.seed())) {
                throw new IllegalStateException("Held-out seed overlap with ExposedSeedsRegistry: index="
                        + entry.index()
                        + " seedHex="
                        + entry.seedHex());
            }
        }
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
        var dto = new ManifestDto(
                manifestVersion,
                generatorSeedHex,
                policyId,
                policySourceSha256,
                samplingProtocol,
                exposedSeedsCount,
                exposedSeedsSha256,
                developmentPrefixSize,
                entryDtos);
        return StrictJson.writeCompactJson(dto);
    }

    /** Parses a Schema v2 manifest from strict JSON. */
    public static PairedSeedManifest fromJson(String json) {
        Objects.requireNonNull(json, "json");
        ParsedJsonObject obj = StrictJson.parseObject(json, MANIFEST_JSON_BUDGET, NullPolicy.FORBID_ALL);
        int version = obj.requireInt("manifestVersion");
        if (version != MANIFEST_VERSION) {
            throw new IllegalArgumentException("Expected manifestVersion=" + MANIFEST_VERSION + ", got " + version);
        }
        String generatorSeedHex = requireNonBlank(obj.requireString("generatorSeedHex"), "generatorSeedHex");
        String policyId = requireNonBlank(obj.requireString("policyId"), "policyId");
        String policySourceSha256 = requireNonBlank(obj.requireString("policySourceSha256"), "policySourceSha256");
        String samplingProtocol = requireNonBlank(obj.requireString("samplingProtocol"), "samplingProtocol");
        int exposedCount = obj.requireInt("exposedSeedsCount");
        if (exposedCount < 0) {
            throw new IllegalArgumentException("exposedSeedsCount must be >= 0, got " + exposedCount);
        }
        String exposedHash = requireNonBlank(obj.requireString("exposedSeedsSha256"), "exposedSeedsSha256");
        int devPrefix = obj.requireInt("developmentPrefixSize");
        List<ParsedJsonObject> rawEntries = obj.requireObjectList("entries");
        if (rawEntries.isEmpty()) {
            throw new IllegalArgumentException("Manifest entries must not be empty");
        }
        if (devPrefix < 0 || devPrefix > rawEntries.size()) {
            throw new IllegalArgumentException(
                    "developmentPrefixSize must be within [0, " + rawEntries.size() + "], got " + devPrefix);
        }
        List<Entry> entries = new ArrayList<>(rawEntries.size());
        Set<Long> seenSeeds = new HashSet<>();
        for (ParsedJsonObject e : rawEntries) {
            int idx = e.requireInt("index");
            if (idx != entries.size()) {
                throw new IllegalArgumentException(
                        "Manifest entry indices must be sequential 0..n-1, expected " + entries.size() + " got " + idx);
            }
            long seed = e.requireLong("seed");
            if (!seenSeeds.add(seed)) {
                throw new IllegalArgumentException("Duplicate seed in manifest: " + seed);
            }
            String expectedHex = String.format(Locale.ROOT, "0x%08X", seed);
            String actualHex = e.requireString("seedHex");
            if (!expectedHex.equals(actualHex)) {
                throw new IllegalArgumentException("Manifest entry seedHex mismatch at index " + idx + ": expected "
                        + expectedHex + ", got " + actualHex);
            }
            CohortRole expectedRole = idx < devPrefix ? CohortRole.DEVELOPMENT : CohortRole.HELDOUT;
            CohortRole actualRole = CohortRole.valueOf(e.requireString("role"));
            if (expectedRole != actualRole) {
                throw new IllegalArgumentException("Manifest entry role mismatch at index " + idx + ": expected "
                        + expectedRole + ", got " + actualRole);
            }
            entries.add(new Entry(idx, seed, actualHex, actualRole));
        }
        return new PairedSeedManifest(
                version,
                generatorSeedHex,
                policyId,
                policySourceSha256,
                samplingProtocol,
                exposedCount,
                exposedHash,
                devPrefix,
                entries);
    }

    private static String requireNonBlank(String value, String label) {
        Objects.requireNonNull(value, label);
        if (value.isBlank()) {
            throw new IllegalArgumentException(label + " must not be blank");
        }
        return value;
    }

    /** Loads and validates a Schema v2 manifest from {@code path}. */
    public static PairedSeedManifest loadFrom(Path path) {
        Objects.requireNonNull(path, "path");
        try {
            return fromJson(Files.readString(path, StandardCharsets.UTF_8));
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed reading paired-seed manifest from " + path, ex);
        }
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

    /**
     * Generates a Schema v2 manifest outside {@link ExposedSeedsRegistry} locked to live policy sources.
     *
     * <p>Arguments: {@code <totalSeeds> <developmentPrefixSize> <generatorSeedHex> <policyId> <outputPath>}
     */
    public static void main(String[] args) {
        if (args.length != 5) {
            throw new IllegalArgumentException(
                    "Usage: PairedSeedManifest <totalSeeds> <developmentPrefixSize> <generatorSeedHex> <policyId> <outputPath>");
        }
        int totalSeeds = Integer.parseInt(args[0].trim());
        int developmentPrefixSize = Integer.parseInt(args[1].trim());
        String rawSeed = args[2].trim();
        String hexDigits = rawSeed.startsWith("0x") || rawSeed.startsWith("0X") ? rawSeed.substring(2) : rawSeed;
        long generatorSeed = Long.parseUnsignedLong(hexDigits.replace("_", ""), 16);
        String policyId = args[3].trim();
        Path outputPath = Path.of(args[4].trim());
        Set<Long> exposed = ExposedSeedsRegistry.allExposedSeeds();
        String policySha = PolicySourceHasher.computeCurrentSha256();
        PairedSeedManifest manifest =
                generate(totalSeeds, developmentPrefixSize, generatorSeed, exposed, policyId, policySha);
        manifest.writeTo(outputPath);
        System.out.println("manifestPath=" + outputPath);
        System.out.println("totalSeeds=" + totalSeeds);
        System.out.println("developmentPrefixSize=" + developmentPrefixSize);
        System.out.println("generatorSeedHex=" + manifest.generatorSeedHex());
        System.out.println("exposedSeedsCount=" + manifest.exposedSeedsCount());
        System.out.println("exposedSeedsSha256=" + manifest.exposedSeedsSha256());
        System.out.println("policyId=" + manifest.policyId());
        System.out.println("policySourceSha256=" + manifest.policySourceSha256());
        System.out.println("manifestSha256=" + manifest.sha256());
    }

    private static String hashSeedSet(Set<Long> seeds) {
        List<Long> sorted = seeds.stream().sorted().toList();
        var canonical = new StringBuilder();
        for (long seed : sorted) {
            canonical.append(seed).append('\n');
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HEX.formatHex(digest.digest(canonical.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 MessageDigest unavailable", ex);
        }
    }

    private record ManifestDto(
            int manifestVersion,
            String generatorSeedHex,
            String policyId,
            String policySourceSha256,
            String samplingProtocol,
            int exposedSeedsCount,
            String exposedSeedsSha256,
            int developmentPrefixSize,
            List<EntryDto> entries) {}

    private record EntryDto(int index, long seed, String seedHex, String role) {}
}
