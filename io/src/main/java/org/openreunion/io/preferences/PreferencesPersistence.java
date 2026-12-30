package org.openreunion.io.preferences;

import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import org.openreunion.io.platform.UserDirectories;
import org.openreunion.preferences.ApplicationPreferences;

/**
 * Persistence boundary for loading and saving {@link ApplicationPreferences}.
 *
 * <p>Callers obtain file-backed or ephemeral instances through the static factories and typically start with
 * {@link #open()} so recovery, guarded writing, warning banner selection, and diagnostic logging stay centralised.
 */
public interface PreferencesPersistence {
    /** Standard filename used inside a resolved configuration directory. */
    String DEFAULT_FILE_NAME = "preferences.json";

    /** Loads persisted application preferences strictly without modifying disk. */
    ApplicationPreferences load();

    /** Persists {@code preferences}. */
    void save(ApplicationPreferences preferences);

    /**
     * Opens preferences with recovery, pairing the active snapshot with a matching {@link PreferencesWriter}.
     *
     * <p>File-backed stores quarantine content- or schema-invalid regular files and reset atomically to defaults;
     * non-regular paths, I/O errors, and custom failing implementations return a locked read-only writer.
     */
    default PreferencesLoadReport open() {
        try {
            return new PreferencesLoadReport.Loaded(load(), PreferencesWriter.direct(this));
        } catch (PreferencesException ex) {
            PreferencesWriter locked = configDirectory()
                    .map(PreferencesWriter::preservedReadOnly)
                    .orElseGet(PreferencesWriter::preservedReadOnly);
            return new PreferencesLoadReport.UnreadablePreserved(ApplicationPreferences.defaults(), locked, ex);
        }
    }

    /** Returns the resolved parent configuration directory when backed by a filesystem path. */
    default Optional<Path> configDirectory() {
        return Optional.empty();
    }

    /** Resolves the OS-appropriate user configuration directory via {@link UserDirectories#configDirectory()}. */
    static Path defaultPreferencesDirectory() {
        return UserDirectories.configDirectory();
    }

    /** Creates a file-backed store at the default user configuration directory. */
    static PreferencesPersistence defaultStore() {
        return forConfigDirectory(defaultPreferencesDirectory());
    }

    /** Creates a file-backed store for {@code preferences.json} inside {@code configDirectory}. */
    static PreferencesPersistence forConfigDirectory(Path configDirectory) {
        Objects.requireNonNull(configDirectory, "configDirectory");
        return forFile(configDirectory.resolve(DEFAULT_FILE_NAME));
    }

    /** Creates a file-backed store bound to an explicit {@code preferencesFile} path. */
    static PreferencesPersistence forFile(Path preferencesFile) {
        return PreferencesStore.create(preferencesFile);
    }

    /** Returns an in-memory no-op persistence boundary whose {@link #load()} always returns defaults. */
    static PreferencesPersistence ephemeral() {
        return EphemeralPreferencesPersistence.INSTANCE;
    }
}

enum EphemeralPreferencesPersistence implements PreferencesPersistence {
    INSTANCE;

    @Override
    public ApplicationPreferences load() {
        return ApplicationPreferences.defaults();
    }

    @Override
    public void save(ApplicationPreferences preferences) {
        Objects.requireNonNull(preferences, "preferences");
    }
}
