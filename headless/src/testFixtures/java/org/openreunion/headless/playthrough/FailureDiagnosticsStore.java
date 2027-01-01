package org.openreunion.headless.playthrough;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Stream;
import org.openreunion.io.json.StrictJson;

/**
 * Manages profile-scoped {@code failures/classic/} and {@code failures/enhanced/} diagnostic bundles stamped with
 * {@code .manifest-sha256}, failing fast when stale or orphaned artefacts from a different manifest are detected.
 */
public final class FailureDiagnosticsStore {
    public static final String MANIFEST_STAMP_FILE = ".manifest-sha256";
    private static final Object STAMP_LOCK = new Object();

    private FailureDiagnosticsStore() {}

    /** Structured compact failure bundle persisted under {@code failures/<profile>/failure-<scenarioId>.json}. */
    public record FailureBundleV2(
            int schemaVersion,
            String manifestSha256,
            String policySourceSha256,
            String profile,
            String scenarioId,
            long seed,
            String seedHex,
            String outcome,
            String adjudication,
            long commandsExecuted,
            int elapsedHours,
            int highestStoryGrade,
            String terminalOutcome,
            String rngStateHex,
            long rngDraws,
            String summary,
            String detail,
            QualificationReportV2.DiagnosticSnapshotDto diagnostics,
            List<SessionInvariantObserver.InvariantViolation> invariantViolations,
            List<String> milestoneAndBattleEvents,
            List<String> trailingCommands) {
        public FailureBundleV2 {
            Objects.requireNonNull(manifestSha256, "manifestSha256");
            Objects.requireNonNull(policySourceSha256, "policySourceSha256");
            Objects.requireNonNull(profile, "profile");
            Objects.requireNonNull(scenarioId, "scenarioId");
            Objects.requireNonNull(seedHex, "seedHex");
            Objects.requireNonNull(outcome, "outcome");
            Objects.requireNonNull(adjudication, "adjudication");
            Objects.requireNonNull(terminalOutcome, "terminalOutcome");
            Objects.requireNonNull(rngStateHex, "rngStateHex");
            Objects.requireNonNull(summary, "summary");
            Objects.requireNonNull(detail, "detail");
            invariantViolations = List.copyOf(invariantViolations);
            milestoneAndBattleEvents = List.copyOf(milestoneAndBattleEvents);
            trailingCommands = List.copyOf(trailingCommands);
        }
    }

    /**
     * Ensures {@code failuresRoot/<profileSegment>} exists and is stamped with {@code manifestSha256}, failing fast if
     * an existing stamp mismatches or if orphaned {@code failure-*.json} files exist without a matching stamp.
     */
    public static Path prepareProfileDir(Path failuresRoot, String profileSegment, String manifestSha256) {
        Objects.requireNonNull(failuresRoot, "failuresRoot");
        String safeProfile = validateProfileSegment(profileSegment);
        requireNonBlank(manifestSha256, "manifestSha256");

        Path profileDir = failuresRoot.resolve(safeProfile);
        Path stampFile = profileDir.resolve(MANIFEST_STAMP_FILE);
        synchronized (STAMP_LOCK) {
            try {
                if (Files.isDirectory(profileDir)) {
                    if (Files.isRegularFile(stampFile)) {
                        String existing = Files.readString(stampFile, StandardCharsets.UTF_8)
                                .strip();
                        if (!manifestSha256.equals(existing)) {
                            throw new IllegalStateException("Stale failure diagnostics in failures/"
                                    + safeProfile
                                    + ": existing "
                                    + MANIFEST_STAMP_FILE
                                    + "="
                                    + existing
                                    + " does not match manifestSha256="
                                    + manifestSha256);
                        }
                        return profileDir;
                    }
                    if (hasOrphanedFailureFiles(profileDir)) {
                        throw new IllegalStateException("Unstamped orphaned failure files detected in failures/"
                                + safeProfile
                                + "; expected "
                                + MANIFEST_STAMP_FILE
                                + "="
                                + manifestSha256);
                    }
                }
                Files.createDirectories(profileDir);
                writeAtomically(stampFile, manifestSha256 + "\n");
                return profileDir;
            } catch (IOException ex) {
                throw new UncheckedIOException("Failed preparing profile failure dir " + profileDir, ex);
            }
        }
    }

    /** Writes one structured Schema v2 failure bundle inside the validated profile-scoped directory. */
    public static Path writeFailure(
            Path failuresRoot, String profileSegment, String manifestSha256, FailureBundleV2 bundle) {
        Objects.requireNonNull(bundle, "bundle");
        Path profileDir = prepareProfileDir(failuresRoot, profileSegment, manifestSha256);
        String fileName = "failure-" + PlaythroughScenarioContext.sanitiseSegment(bundle.scenarioId()) + ".json";
        Path target = profileDir.resolve(fileName);
        try {
            writeAtomically(target, StrictJson.writeCompactJson(bundle));
            return target;
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed writing failure bundle " + fileName, ex);
        }
    }

    private static void writeAtomically(Path target, String content) throws IOException {
        Path parent = target.getParent();
        Path tmp = parent.resolve("." + target.getFileName() + "-"
                + Thread.currentThread().threadId() + "-" + System.nanoTime() + ".tmp");
        try {
            Files.writeString(tmp, content, StandardCharsets.UTF_8);
            try {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException _) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private static boolean hasOrphanedFailureFiles(Path profileDir) throws IOException {
        try (Stream<Path> entries = Files.list(profileDir)) {
            return entries.anyMatch(p -> {
                String name = p.getFileName().toString();
                return name.startsWith("failure-") && name.endsWith(".json");
            });
        }
    }

    private static String validateProfileSegment(String profileSegment) {
        Objects.requireNonNull(profileSegment, "profileSegment");
        String normalised = profileSegment.trim().toLowerCase(Locale.ROOT);
        if (!"classic".equals(normalised) && !"enhanced".equals(normalised)) {
            throw new IllegalArgumentException(
                    "profileSegment must be 'classic' or 'enhanced', got '" + profileSegment + "'");
        }
        return normalised;
    }

    private static void requireNonBlank(String value, String label) {
        Objects.requireNonNull(value, label);
        if (value.isBlank()) {
            throw new IllegalArgumentException(label + " must not be blank");
        }
    }
}
