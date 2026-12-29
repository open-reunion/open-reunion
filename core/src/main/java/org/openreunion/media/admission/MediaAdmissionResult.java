package org.openreunion.media.admission;

import java.util.Objects;

/** Outcome of validating a user-supplied original media directory against a {@link MediaRecipe}. */
public sealed interface MediaAdmissionResult permits MediaAdmissionResult.Admitted, MediaAdmissionResult.Rejected {

    /** Directory satisfies the recipe and all filesystem safety constraints. */
    record Admitted(AdmittedMediaSet mediaSet) implements MediaAdmissionResult {
        public Admitted {
            Objects.requireNonNull(mediaSet, "mediaSet");
        }
    }

    /** Directory failed admission with an actionable recovery diagnostic. */
    record Rejected(MediaRejection rejection) implements MediaAdmissionResult {
        public Rejected {
            Objects.requireNonNull(rejection, "rejection");
        }
    }
}
