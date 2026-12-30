package org.openreunion.io.preferences;

import java.util.Objects;
import org.openreunion.preferences.ApplicationPreferences;

/**
 * Result of loading {@link ApplicationPreferences} with recovery for invalid regular files.
 *
 * <p>Callers handle clean loads, quarantined-and-reset regular files (which allow subsequent saves), and preserved
 * unreadable paths (which must remain untouched on disk) exhaustively.
 */
public sealed interface PreferencesLoadOutcome
        permits PreferencesLoadOutcome.Loaded,
                PreferencesLoadOutcome.QuarantinedAndReset,
                PreferencesLoadOutcome.UnreadablePreserved {

    /** Returns the active preferences to use for the session. */
    ApplicationPreferences preferences();

    /** Clean load from an existing valid file or defaults when no file exists yet. */
    record Loaded(ApplicationPreferences preferences) implements PreferencesLoadOutcome {
        public Loaded {
            Objects.requireNonNull(preferences, "preferences");
        }
    }

    /**
     * Regular file failed content/schema validation, was quarantined verbatim under {@code backupFileName} (a sibling
     * basename), and was replaced atomically with fresh defaults.
     */
    record QuarantinedAndReset(ApplicationPreferences preferences, String backupFileName, PreferencesException cause)
            implements PreferencesLoadOutcome {
        public QuarantinedAndReset {
            Objects.requireNonNull(preferences, "preferences");
            Objects.requireNonNull(backupFileName, "backupFileName");
            Objects.requireNonNull(cause, "cause");
            if (backupFileName.isBlank()) {
                throw new IllegalArgumentException("backupFileName must be non-blank");
            }
            if (backupFileName.indexOf('/') >= 0 || backupFileName.indexOf('\\') >= 0) {
                throw new IllegalArgumentException("backupFileName must be a basename without path separators");
            }
        }
    }

    /**
     * Existing path could not be safely read or quarantined (symlink, non-regular file, I/O error, or failed recovery)
     * and was left untouched; callers must avoid overwriting it.
     */
    record UnreadablePreserved(ApplicationPreferences preferences, PreferencesException cause)
            implements PreferencesLoadOutcome {
        public UnreadablePreserved {
            Objects.requireNonNull(preferences, "preferences");
            Objects.requireNonNull(cause, "cause");
        }
    }
}
