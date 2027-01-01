package org.openreunion.headless.playthrough;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Computes a deterministic SHA-256 fingerprint over the automated playthrough policy source files to enforce one-shot
 * cohort freeze locks.
 */
public final class PolicySourceHasher {
    private static final HexFormat HEX = HexFormat.of();
    private static final List<Path> DEFAULT_POLICY_DIRS = List.of(
            Path.of("src/testFixtures/java/org/openreunion/headless"),
            Path.of("headless/src/testFixtures/java/org/openreunion/headless"));

    private PolicySourceHasher() {}

    /**
     * Resolves the repository's {@code headless/src/testFixtures/java/org/openreunion/headless} directory from either
     * the module directory or repository root and returns its deterministic SHA-256 fingerprint.
     */
    public static String computeCurrentSha256() {
        for (Path candidate : DEFAULT_POLICY_DIRS) {
            if (Files.isDirectory(candidate)) {
                return computeSha256(candidate);
            }
        }
        throw new IllegalStateException(
                "Could not locate playthrough policy source directory from working directory " + Path.of(""));
    }

    /**
     * Computes a deterministic lowercase SHA-256 digest over all sorted {@code .java} files directly inside
     * {@code policyDir} (excluding subdirectories such as {@code playthrough/}), normalising CRLF to LF.
     */
    public static String computeSha256(Path policyDir) {
        Objects.requireNonNull(policyDir, "policyDir");
        if (!Files.isDirectory(policyDir)) {
            throw new IllegalArgumentException("policyDir is not a directory: " + policyDir);
        }
        List<Path> javaFiles;
        try (Stream<Path> entries = Files.walk(policyDir)) {
            javaFiles = entries.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".java"))
                    .filter(p -> {
                        String rel = policyDir.relativize(p).toString().replace('\\', '/');
                        return !rel.equals("playthrough") && !rel.startsWith("playthrough/");
                    })
                    .sorted(Comparator.comparing(
                            p -> policyDir.relativize(p).toString().replace('\\', '/')))
                    .toList();
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed listing policy sources in " + policyDir, ex);
        }
        if (javaFiles.isEmpty()) {
            throw new IllegalArgumentException("No .java files found in policyDir: " + policyDir);
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (Path file : javaFiles) {
                String name = policyDir.relativize(file).toString().replace('\\', '/');
                String content = Files.readString(file, StandardCharsets.UTF_8).replace("\r\n", "\n");
                digest.update(name.getBytes(StandardCharsets.UTF_8));
                digest.update((byte) '\0');
                digest.update(content.getBytes(StandardCharsets.UTF_8));
                digest.update((byte) '\n');
            }
            return HEX.formatHex(digest.digest());
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed hashing policy sources in " + policyDir, ex);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 MessageDigest unavailable", ex);
        }
    }
}
