package org.openreunion.media.admission;

import java.util.Objects;

/**
 * Thrown when a previously admitted original-media resource vanishes, becomes unreadable, or changes content before
 * decoding or presentation preparation.
 */
public final class MediaVerificationException extends RuntimeException {
    private final MediaRejection rejection;

    /** Creates an exception carrying the structured {@link MediaRejection} diagnostic. */
    public MediaVerificationException(MediaRejection rejection) {
        super(Objects.requireNonNull(rejection, "rejection").detail());
        this.rejection = rejection;
    }

    /** Creates an exception preserving the underlying I/O failure cause. */
    public MediaVerificationException(MediaRejection rejection, Throwable cause) {
        super(Objects.requireNonNull(rejection, "rejection").detail(), cause);
        this.rejection = rejection;
    }

    /** Returns the structured media failure diagnostic for recovery presentation. */
    public MediaRejection rejection() {
        return rejection;
    }
}
