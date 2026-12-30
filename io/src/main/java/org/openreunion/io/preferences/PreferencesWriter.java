package org.openreunion.io.preferences;

import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import org.openreunion.diagnostics.OperationalFailure;
import org.openreunion.preferences.ApplicationPreferences;
import org.slf4j.Logger;
import org.slf4j.event.Level;

/**
 * Write handle paired with a loaded {@link ApplicationPreferences} snapshot.
 *
 * <p>Writable handles persist updates through their backing {@link PreferencesPersistence} and report write failures
 * without throwing. Read-only preserved handles structurally block writes so callers never overwrite an unreadable,
 * symlinked, or non-regular preferences path.
 */
public sealed interface PreferencesWriter permits DirectPreferencesWriter, PreservedReadOnlyPreferencesWriter {

    /** Returns {@code true} when updates passed to {@link #saveIfWritable} are sent to persistent storage. */
    boolean isWritable();

    /**
     * Persists {@code preferences} when writable, returning {@code true} on success.
     *
     * <p>When locked read-only, logs a warning and returns {@code false} without touching disk. When a writable save
     * fails with {@link PreferencesException}, reports the failure via {@link OperationalFailure} and returns
     * {@code false}.
     */
    boolean saveIfWritable(ApplicationPreferences preferences, String changeLabel, Logger logger);

    /** Returns the resolved parent configuration directory when backed by a filesystem path. */
    Optional<Path> configDirectory();

    /** Creates a writable handle backed by {@code persistence}. */
    static PreferencesWriter direct(PreferencesPersistence persistence) {
        return new DirectPreferencesWriter(Objects.requireNonNull(persistence, "persistence"));
    }

    /** Creates a locked read-only handle with no associated configuration directory. */
    static PreferencesWriter preservedReadOnly() {
        return PreservedReadOnlyPreferencesWriter.WITHOUT_DIRECTORY;
    }

    /** Creates a locked read-only handle retaining {@code configDirectory} for sibling non-preferences files. */
    static PreferencesWriter preservedReadOnly(Path configDirectory) {
        return new PreservedReadOnlyPreferencesWriter(Objects.requireNonNull(configDirectory, "configDirectory"));
    }
}

final class DirectPreferencesWriter implements PreferencesWriter {
    private final PreferencesPersistence persistence;

    DirectPreferencesWriter(PreferencesPersistence persistence) {
        this.persistence = Objects.requireNonNull(persistence, "persistence");
    }

    @Override
    public boolean isWritable() {
        return true;
    }

    @Override
    public boolean saveIfWritable(ApplicationPreferences preferences, String changeLabel, Logger logger) {
        Objects.requireNonNull(preferences, "preferences");
        Objects.requireNonNull(changeLabel, "changeLabel");
        Objects.requireNonNull(logger, "logger");
        try {
            persistence.save(preferences);
            return true;
        } catch (PreferencesException ex) {
            OperationalFailure.report(logger, Level.WARN, "Failed to persist " + changeLabel + " preference", ex);
            return false;
        }
    }

    @Override
    public Optional<Path> configDirectory() {
        return persistence.configDirectory();
    }
}

final class PreservedReadOnlyPreferencesWriter implements PreferencesWriter {
    static final PreservedReadOnlyPreferencesWriter WITHOUT_DIRECTORY = new PreservedReadOnlyPreferencesWriter();

    private final Path configDirectory;

    private PreservedReadOnlyPreferencesWriter() {
        this.configDirectory = null;
    }

    PreservedReadOnlyPreferencesWriter(Path configDirectory) {
        this.configDirectory = Objects.requireNonNull(configDirectory, "configDirectory");
    }

    @Override
    public boolean isWritable() {
        return false;
    }

    @Override
    public boolean saveIfWritable(ApplicationPreferences preferences, String changeLabel, Logger logger) {
        Objects.requireNonNull(preferences, "preferences");
        Objects.requireNonNull(changeLabel, "changeLabel");
        Objects.requireNonNull(logger, "logger");
        logger.warn("Preserving unreadable existing preferences file instead of saving {} change", changeLabel);
        return false;
    }

    @Override
    public Optional<Path> configDirectory() {
        return Optional.ofNullable(configDirectory);
    }
}
