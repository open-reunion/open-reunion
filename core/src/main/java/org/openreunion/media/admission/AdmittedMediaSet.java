package org.openreunion.media.admission;

import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.openreunion.media.asset.MediaAssetPath;

/** Validated read-only original media directory bound to a specific recipe, revision, and edition label. */
public record AdmittedMediaSet(
        String recipeId,
        int recipeRevision,
        String editionLabel,
        Path rootDirectory,
        Map<String, AdmittedMember> membersByCanonicalPath,
        int walkedEntryCount) {

    public AdmittedMediaSet {
        Objects.requireNonNull(recipeId, "recipeId");
        if (recipeId.isBlank()) {
            throw new IllegalArgumentException("recipeId cannot be blank");
        }
        if (recipeRevision < 1) {
            throw new IllegalArgumentException("recipeRevision must be positive: " + recipeRevision);
        }
        Objects.requireNonNull(editionLabel, "editionLabel");
        Objects.requireNonNull(rootDirectory, "rootDirectory");
        Objects.requireNonNull(membersByCanonicalPath, "membersByCanonicalPath");
        membersByCanonicalPath = Map.copyOf(membersByCanonicalPath);
        if (walkedEntryCount < 1) {
            throw new IllegalArgumentException("walkedEntryCount must be positive: " + walkedEntryCount);
        }
    }

    /** Looks up an admitted member by its canonical relative path such as {@code GRAFIKA/OPTIONS.PIC}. */
    public Optional<AdmittedMember> findMember(String canonicalRelativePath) {
        Objects.requireNonNull(canonicalRelativePath, "canonicalRelativePath");
        return Optional.ofNullable(membersByCanonicalPath.get(canonicalRelativePath));
    }

    /** Looks up an admitted member using its format-typed {@link MediaAssetPath} handle. */
    public Optional<AdmittedMember> findMember(MediaAssetPath asset) {
        Objects.requireNonNull(asset, "asset");
        return Optional.ofNullable(membersByCanonicalPath.get(asset.canonicalRelativePath()));
    }
}
