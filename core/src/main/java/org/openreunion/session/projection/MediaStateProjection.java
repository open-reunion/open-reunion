package org.openreunion.session.projection;

import java.util.Map;
import java.util.Objects;
import org.openreunion.media.admission.MediaRejection;

/** Immutable read projection of the session's original-media admission state, omitting host filesystem paths. */
public sealed interface MediaStateProjection
        permits MediaStateProjection.NotSelected, MediaStateProjection.Rejected, MediaStateProjection.Admitted {

    /** No original media directory has been admitted yet. */
    record NotSelected(String expectedRecipeId, int expectedRecipeRevision) implements MediaStateProjection {
        public NotSelected {
            Objects.requireNonNull(expectedRecipeId, "expectedRecipeId");
            if (expectedRecipeRevision < 1) {
                throw new IllegalArgumentException(
                        "expectedRecipeRevision must be positive: " + expectedRecipeRevision);
            }
        }
    }

    /** Most recent media directory selection or decoding failed with actionable diagnostics. */
    record Rejected(MediaRejection rejection) implements MediaStateProjection {
        public Rejected {
            Objects.requireNonNull(rejection, "rejection");
        }
    }

    /** Required original media recipe (or explicit test admission) is active. */
    record Admitted(
            String recipeId,
            int recipeRevision,
            String editionLabel,
            Map<String, String> memberDigestsByPath,
            int walkedEntryCount,
            boolean syntheticTestAdmission)
            implements MediaStateProjection {
        public Admitted {
            Objects.requireNonNull(recipeId, "recipeId");
            if (recipeRevision < 1) {
                throw new IllegalArgumentException("recipeRevision must be positive: " + recipeRevision);
            }
            Objects.requireNonNull(editionLabel, "editionLabel");
            Objects.requireNonNull(memberDigestsByPath, "memberDigestsByPath");
            memberDigestsByPath = Map.copyOf(memberDigestsByPath);
        }
    }
}
