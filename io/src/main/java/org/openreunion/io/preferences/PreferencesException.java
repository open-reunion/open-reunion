package org.openreunion.io.preferences;

import org.openreunion.preferences.ApplicationPreferences;

/**
 * Thrown when loading or persisting {@link ApplicationPreferences} fails due to invalid format, unsupported schema
 * settings, or file I/O errors.
 */
public final class PreferencesException extends RuntimeException {
    /** Creates an exception explaining the preference error. */
    public PreferencesException(String message) {
        super(message);
    }

    /** Creates an exception preserving the underlying I/O or parse cause. */
    public PreferencesException(String message, Throwable cause) {
        super(message, cause);
    }
}
