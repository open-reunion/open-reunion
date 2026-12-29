package org.openreunion.media.admission;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import org.openreunion.media.asset.MediaAssetPath;

/** Immutable declaration of an admitted original-media recipe and its edition-bound semantic member sets. */
public final class MediaRecipe {
    public static final int MAX_TRAVERSAL_ENTRIES = 4096;
    public static final String ENGLISH_FLOPPY_EDITION = "english-floppy";
    public static final String ENGLISH_CD_EDITION = "english-cd";

    private final String recipeId;
    private final int recipeRevision;
    private final int maxTraversalEntries;
    private final List<EditionVariant> editionVariants;

    private record MemberIdentity(String normalisedKey, long expectedBytes, String expectedSha256) {}

    /** Declares an edition-labelled required member set accepted under a {@link MediaRecipe}. */
    public record EditionVariant(String editionLabel, List<RequiredMember> requiredMembers) {
        public EditionVariant {
            Objects.requireNonNull(editionLabel, "editionLabel");
            Objects.requireNonNull(requiredMembers, "requiredMembers");
            if (editionLabel.isBlank()) {
                throw new IllegalArgumentException("editionLabel must be non-blank");
            }
            if (requiredMembers.isEmpty()) {
                throw new IllegalArgumentException("requiredMembers must not be empty");
            }
            Set<String> seenKeys = new HashSet<>();
            for (RequiredMember member : requiredMembers) {
                Objects.requireNonNull(member, "requiredMember");
                if (!seenKeys.add(member.normalisedKey())) {
                    throw new IllegalArgumentException("Duplicate required member path in edition '"
                            + editionLabel
                            + "': "
                            + member.canonicalRelativePath());
                }
            }
            requiredMembers = List.copyOf(requiredMembers);
        }
    }

    /** Defines a required member specification inside a {@link MediaRecipe}. */
    public record RequiredMember(String role, String canonicalRelativePath, long expectedBytes, String expectedSha256) {
        private static final Pattern SHA256_HEX = Pattern.compile("[0-9a-f]{64}");

        public RequiredMember {
            Objects.requireNonNull(role, "role");
            Objects.requireNonNull(canonicalRelativePath, "canonicalRelativePath");
            Objects.requireNonNull(expectedSha256, "expectedSha256");
            if (role.isBlank()) {
                throw new IllegalArgumentException("role cannot be blank");
            }
            if (canonicalRelativePath.isBlank()) {
                throw new IllegalArgumentException("canonicalRelativePath cannot be blank");
            }
            if (expectedBytes <= 0L) {
                throw new IllegalArgumentException("expectedBytes must be positive: " + expectedBytes);
            }
            if (!SHA256_HEX.matcher(expectedSha256).matches()) {
                throw new IllegalArgumentException("expectedSha256 must be 64 lowercase hex digits");
            }
        }

        /** Returns the normalised uppercase lookup key using forward slashes. */
        public String normalisedKey() {
            return canonicalRelativePath.replace('\\', '/').toUpperCase(Locale.ROOT);
        }
    }

    /** Creates a single-edition media recipe validating positive bounds and non-empty member requirements. */
    public MediaRecipe(
            String recipeId,
            int recipeRevision,
            String editionLabel,
            int maxTraversalEntries,
            List<RequiredMember> requiredMembers) {
        this(recipeId, recipeRevision, maxTraversalEntries, List.of(new EditionVariant(editionLabel, requiredMembers)));
    }

    /** Creates a multi-edition media recipe with distinct edition labels and member sets. */
    public MediaRecipe(
            String recipeId, int recipeRevision, int maxTraversalEntries, List<EditionVariant> editionVariants) {
        Objects.requireNonNull(recipeId, "recipeId");
        Objects.requireNonNull(editionVariants, "editionVariants");
        if (recipeId.isBlank()) {
            throw new IllegalArgumentException("recipeId must be non-blank");
        }
        if (recipeRevision < 1) {
            throw new IllegalArgumentException("recipeRevision must be positive: " + recipeRevision);
        }
        if (maxTraversalEntries < 1) {
            throw new IllegalArgumentException("maxTraversalEntries must be positive: " + maxTraversalEntries);
        }
        if (editionVariants.isEmpty()) {
            throw new IllegalArgumentException("editionVariants must not be empty");
        }
        Set<String> seenLabels = new LinkedHashSet<>();
        Set<Set<MemberIdentity>> seenMemberSets = new HashSet<>();
        for (EditionVariant variant : editionVariants) {
            Objects.requireNonNull(variant, "editionVariant");
            if (!seenLabels.add(variant.editionLabel())) {
                throw new IllegalArgumentException("Duplicate editionLabel in MediaRecipe: " + variant.editionLabel());
            }
            Set<MemberIdentity> identitySet = new HashSet<>();
            for (RequiredMember member : variant.requiredMembers()) {
                identitySet.add(
                        new MemberIdentity(member.normalisedKey(), member.expectedBytes(), member.expectedSha256()));
            }
            if (!seenMemberSets.add(identitySet)) {
                throw new IllegalArgumentException(
                        "Unlabelled alias variant has identical member set to another variant: "
                                + variant.editionLabel());
            }
        }
        this.recipeId = recipeId;
        this.recipeRevision = recipeRevision;
        this.maxTraversalEntries = maxTraversalEntries;
        this.editionVariants = List.copyOf(editionVariants);
    }

    public String recipeId() {
        return recipeId;
    }

    public int recipeRevision() {
        return recipeRevision;
    }

    public int maxTraversalEntries() {
        return maxTraversalEntries;
    }

    /** Returns the required members of the primary edition variant declared for this recipe. */
    public List<RequiredMember> requiredMembers() {
        return editionVariants.getFirst().requiredMembers();
    }

    /** Returns all admitted edition variants in declaration order. */
    public List<EditionVariant> editionVariants() {
        return editionVariants;
    }

    /**
     * Returns the required member in the primary edition variant ({@code editionVariants().getFirst()}) matching
     * {@code canonicalRelativePath}, case-insensitively across slashes.
     */
    public Optional<RequiredMember> findMember(String canonicalRelativePath) {
        Objects.requireNonNull(canonicalRelativePath, "canonicalRelativePath");
        String normalised = canonicalRelativePath.replace('\\', '/').toUpperCase(Locale.ROOT);
        for (RequiredMember member : requiredMembers()) {
            if (member.normalisedKey().equals(normalised)) {
                return Optional.of(member);
            }
        }
        return Optional.empty();
    }

    /** Returns the required member matching the format-typed {@link MediaAssetPath} handle. */
    public Optional<RequiredMember> findMember(MediaAssetPath asset) {
        Objects.requireNonNull(asset, "asset");
        return findMember(asset.canonicalRelativePath());
    }

    /**
     * Returns a derived immutable recipe omitting the specified asset paths across every edition variant.
     *
     * @throws NullPointerException if {@code omittedAssets} or any element is {@code null}
     * @throws IllegalArgumentException if omitting leaves any variant empty or makes distinct variants identical
     */
    public MediaRecipe without(MediaAssetPath... omittedAssets) {
        Objects.requireNonNull(omittedAssets, "omittedAssets");
        Set<String> omittedKeys = new HashSet<>(omittedAssets.length * 2);
        for (MediaAssetPath asset : omittedAssets) {
            Objects.requireNonNull(asset, "omittedAsset");
            omittedKeys.add(asset.canonicalRelativePath().replace('\\', '/').toUpperCase(Locale.ROOT));
        }
        if (omittedKeys.isEmpty()) {
            return this;
        }
        return without(member -> omittedKeys.contains(member.normalisedKey()));
    }

    /**
     * Returns a derived immutable recipe omitting every member matching {@code omitPredicate} across every edition
     * variant.
     *
     * @throws NullPointerException if {@code omitPredicate} is {@code null}
     * @throws IllegalArgumentException if omitting leaves any variant empty or makes distinct variants identical
     */
    public MediaRecipe without(Predicate<RequiredMember> omitPredicate) {
        Objects.requireNonNull(omitPredicate, "omitPredicate");
        var filteredVariants = new ArrayList<EditionVariant>(editionVariants.size());
        for (EditionVariant variant : editionVariants) {
            var kept = new ArrayList<RequiredMember>(variant.requiredMembers().size());
            for (RequiredMember member : variant.requiredMembers()) {
                if (!omitPredicate.test(member)) {
                    kept.add(member);
                }
            }
            filteredVariants.add(new EditionVariant(variant.editionLabel(), kept));
        }
        return new MediaRecipe(recipeId, recipeRevision, maxTraversalEntries, filteredVariants);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof MediaRecipe recipe
                && recipeRevision == recipe.recipeRevision
                && maxTraversalEntries == recipe.maxTraversalEntries
                && recipeId.equals(recipe.recipeId)
                && editionVariants.equals(recipe.editionVariants);
    }

    @Override
    public int hashCode() {
        return Objects.hash(recipeId, recipeRevision, maxTraversalEntries, editionVariants);
    }

    @Override
    public String toString() {
        return "MediaRecipe[recipeId="
                + recipeId
                + ", recipeRevision="
                + recipeRevision
                + ", maxTraversalEntries="
                + maxTraversalEntries
                + ", editionCount="
                + editionVariants.size()
                + "]";
    }
}
