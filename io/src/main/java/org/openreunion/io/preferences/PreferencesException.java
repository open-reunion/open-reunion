package org.openreunion.io.preferences;

import java.util.Objects;
import org.openreunion.preferences.ApplicationPreferences;

/**
 * Thrown when loading or persisting {@link ApplicationPreferences} fails due to invalid format, unsupported schema
 * settings, non-regular paths, or file I/O errors.
 */
public final class PreferencesException extends RuntimeException {
    /** Categorises preference load failures so recovery only quarantines content- or schema-invalid regular files. */
    public enum FailureKind {
        CONTENT_OR_SCHEMA,
        NON_REGULAR_FILE,
        IO_ERROR
    }

    private final FailureKind failureKind;

    /** Creates a content/schema exception explaining the preference error. */
    public PreferencesException(String message) {
        this(message, FailureKind.CONTENT_OR_SCHEMA);
    }

    /** Creates a content/schema exception preserving the underlying parse or validation cause. */
    public PreferencesException(String message, Throwable cause) {
        this(message, cause, FailureKind.CONTENT_OR_SCHEMA);
    }

    PreferencesException(String message, FailureKind failureKind) {
        super(message);
        this.failureKind = Objects.requireNonNull(failureKind, "failureKind");
    }

    PreferencesException(String message, Throwable cause, FailureKind failureKind) {
        super(message, cause);
        this.failureKind = Objects.requireNonNull(failureKind, "failureKind");
    }

    /** Returns the classification of this preferences failure. */
    public FailureKind failureKind() {
        return failureKind;
    }
}
