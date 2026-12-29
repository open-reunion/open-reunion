package org.openreunion.media.admission;

import java.util.Objects;

/** Actionable diagnostic describing a rejected media root or member during admission or decoding. */
public record MediaRejection(
        MediaRejectionReason reason,
        String role,
        String relativePath,
        String expectedRecipeId,
        int expectedRecipeRevision,
        String detail) {
    public MediaRejection {
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(relativePath, "relativePath");
        Objects.requireNonNull(expectedRecipeId, "expectedRecipeId");
        if (expectedRecipeRevision < 1) {
            throw new IllegalArgumentException("expectedRecipeRevision must be positive: " + expectedRecipeRevision);
        }
        Objects.requireNonNull(detail, "detail");
    }
}
