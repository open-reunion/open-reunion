package org.openreunion.io.preferences;

import java.util.Objects;
import java.util.Optional;
import org.openreunion.diagnostics.OperationalFailure;
import org.openreunion.i18n.TextKey;
import org.openreunion.preferences.ApplicationPreferences;
import org.slf4j.Logger;
import org.slf4j.event.Level;

/**
 * Self-describing result of opening {@link PreferencesPersistence} with recovery.
 *
 * <p>Pairs the active {@link ApplicationPreferences} snapshot with a matching {@link PreferencesWriter} (writable on
 * clean load or successful quarantine/reset, locked read-only when an existing path had to be preserved), an optional
 * user-facing warning {@link TextKey}, and standardised diagnostic logging via {@link #logTo(Logger)}.
 */
public sealed interface PreferencesLoadReport
        permits PreferencesLoadReport.Loaded,
                PreferencesLoadReport.QuarantinedAndReset,
                PreferencesLoadReport.UnreadablePreserved {

    /** Returns the active preferences snapshot for the session. */
    ApplicationPreferences preferences();

    /** Returns the guarded write handle matched to this load outcome. */
    PreferencesWriter writer();

    /** Returns the localised startup warning key when recovery or read-only preservation occurred. */
    Optional<TextKey> warningBannerKey();

    /**
     * Logs the outcome using the canonical preferences diagnostic policy.
     *
     * <p>Clean loads emit nothing. Quarantined resets log a single-line {@code WARN} summary (suitable for stderr)
     * alongside the full cause chain at {@code INFO} for application log files. Preserved unreadable paths report the
     * full warning and stack trace via {@link OperationalFailure}.
     */
    void logTo(Logger logger);

    /** Clean load from a valid file or defaults when no file exists yet. */
    record Loaded(ApplicationPreferences preferences, PreferencesWriter writer) implements PreferencesLoadReport {
        public Loaded {
            Objects.requireNonNull(preferences, "preferences");
            Objects.requireNonNull(writer, "writer");
        }

        @Override
        public Optional<TextKey> warningBannerKey() {
            return Optional.empty();
        }

        @Override
        public void logTo(Logger logger) {
            Objects.requireNonNull(logger, "logger");
        }
    }

    /**
     * Regular file failed content/schema validation, was quarantined verbatim under {@code backupFileName} (a sibling
     * basename), and was replaced atomically with fresh defaults.
     */
    record QuarantinedAndReset(
            ApplicationPreferences preferences,
            PreferencesWriter writer,
            String backupFileName,
            String summaryReason,
            PreferencesException cause)
            implements PreferencesLoadReport {
        public QuarantinedAndReset {
            Objects.requireNonNull(preferences, "preferences");
            Objects.requireNonNull(writer, "writer");
            Objects.requireNonNull(backupFileName, "backupFileName");
            Objects.requireNonNull(summaryReason, "summaryReason");
            Objects.requireNonNull(cause, "cause");
            if (backupFileName.isBlank()) {
                throw new IllegalArgumentException("backupFileName must be non-blank");
            }
            if (backupFileName.indexOf('/') >= 0 || backupFileName.indexOf('\\') >= 0) {
                throw new IllegalArgumentException("backupFileName must be a basename without path separators");
            }
            if (summaryReason.isBlank()) {
                throw new IllegalArgumentException("summaryReason must be non-blank");
            }
            if (!writer.isWritable()) {
                throw new IllegalArgumentException("QuarantinedAndReset requires a writable PreferencesWriter");
            }
        }

        @Override
        public Optional<TextKey> warningBannerKey() {
            return Optional.of(TextKey.PLATFORM_PREFS_QUARANTINED_WARNING);
        }

        @Override
        public void logTo(Logger logger) {
            Objects.requireNonNull(logger, "logger");
            logger.warn(
                    "Preferences file could not be loaded ({}); backed up to {} and reset to defaults",
                    summaryReason,
                    backupFileName);
            logger.info("Preferences load failure details", cause);
        }
    }

    /**
     * Existing path could not be safely read or quarantined (symlink, non-regular file, I/O error, or failed recovery)
     * and was left untouched behind a non-writable {@link PreferencesWriter}.
     */
    record UnreadablePreserved(ApplicationPreferences preferences, PreferencesWriter writer, PreferencesException cause)
            implements PreferencesLoadReport {
        public UnreadablePreserved {
            Objects.requireNonNull(preferences, "preferences");
            Objects.requireNonNull(writer, "writer");
            Objects.requireNonNull(cause, "cause");
            if (writer.isWritable()) {
                throw new IllegalArgumentException("UnreadablePreserved requires a non-writable PreferencesWriter");
            }
        }

        @Override
        public Optional<TextKey> warningBannerKey() {
            return Optional.of(TextKey.PLATFORM_PREFS_LOAD_WARNING);
        }

        @Override
        public void logTo(Logger logger) {
            Objects.requireNonNull(logger, "logger");
            OperationalFailure.report(logger, Level.WARN, "Failed to load preferences; starting with defaults", cause);
        }
    }
}
