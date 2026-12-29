package org.openreunion.media.admission;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Read-only admission validator for user-supplied original media directories.
 *
 * <p>Traverses at most {@link MediaRecipe#maxTraversalEntries()} entries including the root without following symlinks,
 * rejects unsafe special files and case-colliding relative paths, allows extra safe files, and verifies required member
 * sizes and SHA-256 digests without modifying the directory tree.
 */
public final class MediaAdmission {
    private static final HexFormat HEX = HexFormat.of();

    private MediaAdmission() {}

    /** Signals that a member grew past its declared byte length while reading. */
    private static final class OversizedReadException extends IOException {
        OversizedReadException(String message) {
            super(message);
        }
    }

    private record VerifiedMemberKey(String normalisedKey, long expectedBytes, String expectedSha256) {}

    private record VerifiedMember(Path resolvedPath, long sizeBytes, String sha256, AdmittedMember.Content content) {}

    private sealed interface VariantCheckResult {
        record Matched(AdmittedMediaSet mediaSet) implements VariantCheckResult {}

        record SecurityFailure(MediaAdmissionResult.Rejected rejection) implements VariantCheckResult {}

        record ContentMismatch(
                MediaRejection rejection,
                int matchedMemberCount,
                boolean sizeMatchedOnFailedMember,
                long expectedBytes,
                Long actualSize)
                implements VariantCheckResult {}
    }

    /** Validates {@code rootDirectory} against the supplied {@code recipe}. */
    public static MediaAdmissionResult admit(Path rootDirectory, MediaRecipe recipe) {
        Objects.requireNonNull(rootDirectory, "rootDirectory");
        Objects.requireNonNull(recipe, "recipe");

        Path normalisedRoot = rootDirectory.toAbsolutePath().normalize();
        if (!Files.exists(normalisedRoot, LinkOption.NOFOLLOW_LINKS)) {
            return rejected(
                    MediaRejectionReason.MISSING_DIRECTORY, "", "", recipe, "Selected media directory does not exist");
        }

        BasicFileAttributes rootAttrs;
        try {
            rootAttrs = Files.readAttributes(normalisedRoot, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (IOException | SecurityException ex) {
            return rejected(
                    MediaRejectionReason.UNREADABLE,
                    "",
                    "",
                    recipe,
                    "Cannot read media directory metadata: " + ex.getClass().getSimpleName());
        }
        if (rootAttrs.isSymbolicLink()) {
            return rejected(
                    MediaRejectionReason.SYMLINK_REJECTED,
                    "",
                    "",
                    recipe,
                    "Symbolic-link media roots are not permitted");
        }
        if (!rootAttrs.isDirectory()) {
            return rejected(
                    MediaRejectionReason.NOT_A_DIRECTORY, "", "", recipe, "Selected media path is not a directory");
        }

        var filesByNormalisedPath = new HashMap<String, Path>();
        var seenRelativeKeys = new HashMap<String, String>();
        var dirQueue = new ArrayDeque<Path>();
        dirQueue.add(normalisedRoot);
        int walkedCount = 1; // Root directory counts as entry 1.

        while (!dirQueue.isEmpty()) {
            Path currentDir = dirQueue.removeFirst();
            int remainingBudget = recipe.maxTraversalEntries() - walkedCount;
            var children = new ArrayList<Path>();
            try (var stream = Files.newDirectoryStream(currentDir)) {
                for (var entry : stream) {
                    if (children.size() >= remainingBudget) {
                        String relOver =
                                normalisedRoot.relativize(entry).toString().replace('\\', '/');
                        return rejected(
                                MediaRejectionReason.ENTRY_LIMIT_EXCEEDED,
                                "",
                                relOver,
                                recipe,
                                "Directory traversal exceeded maximum of " + recipe.maxTraversalEntries() + " entries");
                    }
                    children.add(entry);
                }
            } catch (IOException | DirectoryIteratorException | SecurityException ex) {
                String relDir = normalisedRoot.relativize(currentDir).toString().replace('\\', '/');
                return rejected(
                        MediaRejectionReason.UNREADABLE,
                        "",
                        relDir,
                        recipe,
                        "Cannot read directory entries: " + ex.getClass().getSimpleName());
            }

            children.sort(Comparator.comparing(path -> path.getFileName().toString()));
            for (var child : children) {
                walkedCount++;
                String relPath = normalisedRoot.relativize(child).toString().replace('\\', '/');
                BasicFileAttributes attrs;
                try {
                    attrs = Files.readAttributes(child, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                } catch (IOException | SecurityException ex) {
                    return rejected(
                            MediaRejectionReason.UNREADABLE,
                            "",
                            relPath,
                            recipe,
                            "Cannot inspect media entry: " + ex.getClass().getSimpleName());
                }

                if (attrs.isSymbolicLink()) {
                    return rejected(
                            MediaRejectionReason.SYMLINK_REJECTED,
                            "",
                            relPath,
                            recipe,
                            "Symbolic links inside the media directory are not permitted: " + relPath);
                }
                if (!attrs.isRegularFile() && !attrs.isDirectory()) {
                    return rejected(
                            MediaRejectionReason.UNSAFE_FILE_TYPE,
                            "",
                            relPath,
                            recipe,
                            "Unsupported filesystem object inside media directory: " + relPath);
                }

                String normalisedKey = relPath.toUpperCase(Locale.ROOT);
                String existing = seenRelativeKeys.putIfAbsent(normalisedKey, relPath);
                if (existing != null) {
                    return rejected(
                            MediaRejectionReason.CASE_COLLISION,
                            "",
                            relPath,
                            recipe,
                            "Case-colliding entries inside media directory: '" + existing + "' vs '" + relPath + "'");
                }

                if (attrs.isDirectory()) {
                    dirQueue.addLast(child);
                } else {
                    filesByNormalisedPath.put(normalisedKey, child);
                }
            }
        }

        var verifiedCache = new HashMap<VerifiedMemberKey, VerifiedMember>();
        var mismatches = new ArrayList<VariantCheckResult.ContentMismatch>(
                recipe.editionVariants().size());
        for (MediaRecipe.EditionVariant variant : recipe.editionVariants()) {
            VariantCheckResult result =
                    verifyVariant(recipe, variant, normalisedRoot, walkedCount, filesByNormalisedPath, verifiedCache);
            switch (result) {
                case VariantCheckResult.Matched matched -> {
                    return new MediaAdmissionResult.Admitted(matched.mediaSet());
                }
                case VariantCheckResult.SecurityFailure securityFailure -> {
                    return securityFailure.rejection();
                }
                case VariantCheckResult.ContentMismatch mismatch -> mismatches.add(mismatch);
            }
        }
        return new MediaAdmissionResult.Rejected(selectClosestRejection(mismatches));
    }

    private static VariantCheckResult verifyVariant(
            MediaRecipe recipe,
            MediaRecipe.EditionVariant variant,
            Path normalisedRoot,
            int walkedCount,
            Map<String, Path> filesByNormalisedPath,
            Map<VerifiedMemberKey, VerifiedMember> verifiedCache) {
        var admittedMembers = new LinkedHashMap<String, AdmittedMember>();
        int matchedCount = 0;
        for (var spec : variant.requiredMembers()) {
            Path resolved = filesByNormalisedPath.get(spec.normalisedKey());
            if (resolved == null) {
                return new VariantCheckResult.ContentMismatch(
                        new MediaRejection(
                                MediaRejectionReason.MISSING_REQUIRED_MEMBER,
                                spec.role(),
                                spec.canonicalRelativePath(),
                                recipe.recipeId(),
                                recipe.recipeRevision(),
                                "Missing required resource '"
                                        + spec.canonicalRelativePath()
                                        + "' for role '"
                                        + spec.role()
                                        + "'"),
                        matchedCount,
                        false,
                        spec.expectedBytes(),
                        null);
            }
            var cacheKey = new VerifiedMemberKey(spec.normalisedKey(), spec.expectedBytes(), spec.expectedSha256());
            VerifiedMember cached = verifiedCache.get(cacheKey);
            if (cached != null) {
                admittedMembers.put(
                        spec.canonicalRelativePath(),
                        new AdmittedMember(
                                spec.role(),
                                spec.canonicalRelativePath(),
                                cached.resolvedPath(),
                                cached.sizeBytes(),
                                cached.sha256(),
                                cached.content()));
                matchedCount++;
                continue;
            }
            BasicFileAttributes memberAttrs;
            try {
                memberAttrs = Files.readAttributes(resolved, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            } catch (IOException | SecurityException ex) {
                return new VariantCheckResult.SecurityFailure(rejected(
                        MediaRejectionReason.MEMBER_UNREADABLE,
                        spec.role(),
                        spec.canonicalRelativePath(),
                        recipe,
                        "Cannot inspect required resource '"
                                + spec.canonicalRelativePath()
                                + "': "
                                + ex.getClass().getSimpleName()));
            }
            if (memberAttrs.isSymbolicLink()) {
                return new VariantCheckResult.SecurityFailure(rejected(
                        MediaRejectionReason.SYMLINK_REJECTED,
                        spec.role(),
                        spec.canonicalRelativePath(),
                        recipe,
                        "Symbolic links inside the media directory are not permitted: "
                                + spec.canonicalRelativePath()));
            }
            if (!memberAttrs.isRegularFile()) {
                return new VariantCheckResult.SecurityFailure(rejected(
                        MediaRejectionReason.UNSAFE_FILE_TYPE,
                        spec.role(),
                        spec.canonicalRelativePath(),
                        recipe,
                        "Required resource is not a regular file: " + spec.canonicalRelativePath()));
            }
            long actualSize = memberAttrs.size();
            if (actualSize != spec.expectedBytes()) {
                return new VariantCheckResult.ContentMismatch(
                        new MediaRejection(
                                MediaRejectionReason.MEMBER_SIZE_MISMATCH,
                                spec.role(),
                                spec.canonicalRelativePath(),
                                recipe.recipeId(),
                                recipe.recipeRevision(),
                                "Size mismatch for '"
                                        + spec.canonicalRelativePath()
                                        + "': expected "
                                        + spec.expectedBytes()
                                        + " bytes, got "
                                        + actualSize),
                        matchedCount,
                        false,
                        spec.expectedBytes(),
                        actualSize);
            }
            byte[] content;
            try {
                content = readBoundedRegularFile(resolved, spec.expectedBytes());
            } catch (OversizedReadException _) {
                return new VariantCheckResult.ContentMismatch(
                        new MediaRejection(
                                MediaRejectionReason.MEMBER_SIZE_MISMATCH,
                                spec.role(),
                                spec.canonicalRelativePath(),
                                recipe.recipeId(),
                                recipe.recipeRevision(),
                                "Concurrent size increase reading '" + spec.canonicalRelativePath() + "'"),
                        matchedCount,
                        false,
                        spec.expectedBytes(),
                        null);
            } catch (IOException | SecurityException ex) {
                return new VariantCheckResult.SecurityFailure(rejected(
                        MediaRejectionReason.MEMBER_UNREADABLE,
                        spec.role(),
                        spec.canonicalRelativePath(),
                        recipe,
                        "Cannot read required resource '"
                                + spec.canonicalRelativePath()
                                + "': "
                                + ex.getClass().getSimpleName()));
            }
            if (content.length != spec.expectedBytes()) {
                return new VariantCheckResult.ContentMismatch(
                        new MediaRejection(
                                MediaRejectionReason.MEMBER_SIZE_MISMATCH,
                                spec.role(),
                                spec.canonicalRelativePath(),
                                recipe.recipeId(),
                                recipe.recipeRevision(),
                                "Concurrent size change reading '" + spec.canonicalRelativePath() + "'"),
                        matchedCount,
                        false,
                        spec.expectedBytes(),
                        (long) content.length);
            }
            String digest = sha256Hex(content);
            if (!spec.expectedSha256().equals(digest)) {
                return new VariantCheckResult.ContentMismatch(
                        new MediaRejection(
                                MediaRejectionReason.MEMBER_DIGEST_MISMATCH,
                                spec.role(),
                                spec.canonicalRelativePath(),
                                recipe.recipeId(),
                                recipe.recipeRevision(),
                                "SHA-256 mismatch for '"
                                        + spec.canonicalRelativePath()
                                        + "': expected "
                                        + spec.expectedSha256()
                                        + ", got "
                                        + digest),
                        matchedCount,
                        true,
                        spec.expectedBytes(),
                        actualSize);
            }
            var retained = new AdmittedMember.Content(content);
            verifiedCache.put(cacheKey, new VerifiedMember(resolved, actualSize, digest, retained));
            admittedMembers.put(
                    spec.canonicalRelativePath(),
                    new AdmittedMember(
                            spec.role(), spec.canonicalRelativePath(), resolved, actualSize, digest, retained));
            matchedCount++;
        }

        return new VariantCheckResult.Matched(new AdmittedMediaSet(
                recipe.recipeId(),
                recipe.recipeRevision(),
                variant.editionLabel(),
                normalisedRoot,
                admittedMembers,
                walkedCount));
    }

    private static MediaRejection selectClosestRejection(List<VariantCheckResult.ContentMismatch> mismatches) {
        if (mismatches.size() == 1) {
            return mismatches.getFirst().rejection();
        }
        VariantCheckResult.ContentMismatch best = mismatches.getFirst();
        for (int i = 1; i < mismatches.size(); i++) {
            VariantCheckResult.ContentMismatch candidate = mismatches.get(i);
            if (isCloserFailure(candidate, best)) {
                best = candidate;
            }
        }
        MediaRejection bestRejection = best.rejection();
        if (bestRejection.reason() == MediaRejectionReason.MEMBER_SIZE_MISMATCH && best.actualSize() != null) {
            Set<String> expectedSizes = new LinkedHashSet<>();
            for (VariantCheckResult.ContentMismatch candidate : mismatches) {
                MediaRejection rejection = candidate.rejection();
                if (candidate.matchedMemberCount() == best.matchedMemberCount()
                        && candidate.sizeMatchedOnFailedMember() == best.sizeMatchedOnFailedMember()
                        && rejection.reason() == MediaRejectionReason.MEMBER_SIZE_MISMATCH
                        && rejection.relativePath().equalsIgnoreCase(bestRejection.relativePath())
                        && Objects.equals(candidate.actualSize(), best.actualSize())) {
                    expectedSizes.add(Long.toString(candidate.expectedBytes()));
                }
            }
            if (expectedSizes.size() > 1) {
                return new MediaRejection(
                        MediaRejectionReason.MEMBER_SIZE_MISMATCH,
                        bestRejection.role(),
                        bestRejection.relativePath(),
                        bestRejection.expectedRecipeId(),
                        bestRejection.expectedRecipeRevision(),
                        "Size mismatch for '"
                                + bestRejection.relativePath()
                                + "': expected "
                                + String.join(" or ", expectedSizes)
                                + " bytes, got "
                                + best.actualSize());
            }
        }
        return bestRejection;
    }

    private static boolean isCloserFailure(
            VariantCheckResult.ContentMismatch candidate, VariantCheckResult.ContentMismatch best) {
        if (candidate.matchedMemberCount() != best.matchedMemberCount()) {
            return candidate.matchedMemberCount() > best.matchedMemberCount();
        }
        return candidate.sizeMatchedOnFailedMember() && !best.sizeMatchedOnFailedMember();
    }

    /** Returns a private copy of bytes verified at admission, even if the source has disappeared. */
    public static byte[] readVerifiedBytes(AdmittedMediaSet mediaSet, AdmittedMember member) {
        Objects.requireNonNull(mediaSet, "mediaSet");
        Objects.requireNonNull(member, "member");
        Path root = mediaSet.rootDirectory();
        Path path = member.resolvedPath();
        if (!member.equals(mediaSet.membersByCanonicalPath().get(member.canonicalRelativePath()))
                || !path.startsWith(root)
                || path.equals(root)
                || !path.equals(path.normalize())) {
            throw new IllegalArgumentException("Media member does not belong to this admitted binding");
        }
        return member.content().copy();
    }
    /** Copies retained bytes for a caller with an explicit recipe identifier and revision. */
    public static byte[] readVerifiedBytes(AdmittedMember member, String expectedRecipeId, int expectedRecipeRevision) {
        Objects.requireNonNull(member, "member");
        Objects.requireNonNull(expectedRecipeId, "expectedRecipeId");
        if (expectedRecipeId.isBlank()) {
            throw new IllegalArgumentException("expectedRecipeId cannot be blank");
        }
        if (expectedRecipeRevision < 1) {
            throw new IllegalArgumentException("expectedRecipeRevision must be positive: " + expectedRecipeRevision);
        }
        return member.content().copy();
    }

    /** Computes lowercase hexadecimal SHA-256 for the supplied byte array. */
    public static String sha256Hex(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            return HEX.formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable in JVM", ex);
        }
    }

    private static byte[] readBoundedRegularFile(Path file, long expectedBytes) throws IOException {
        int cap = Math.toIntExact(expectedBytes);
        byte[] result = new byte[cap];
        try (InputStream in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            int offset = 0;
            while (offset < cap) {
                int read = in.read(result, offset, cap - offset);
                if (read < 0) {
                    byte[] truncated = new byte[offset];
                    System.arraycopy(result, 0, truncated, 0, offset);
                    return truncated;
                }
                offset += read;
            }
            if (in.read() != -1) {
                throw new OversizedReadException("File exceeded expected size of " + expectedBytes + " bytes");
            }
        }
        return result;
    }

    private static MediaAdmissionResult.Rejected rejected(
            MediaRejectionReason reason, String role, String relativePath, MediaRecipe recipe, String detail) {
        return new MediaAdmissionResult.Rejected(
                new MediaRejection(reason, role, relativePath, recipe.recipeId(), recipe.recipeRevision(), detail));
    }
}
