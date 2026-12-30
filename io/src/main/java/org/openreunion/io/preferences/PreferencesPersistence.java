package org.openreunion.io.preferences;

import java.util.Objects;
import org.openreunion.preferences.ApplicationPreferences;

/**
 * Persistence boundary for loading and saving {@link ApplicationPreferences}.
 *
 * <p>Implementations either store preferences durably on disk ({@link PreferencesStore}) or operate strictly in memory
 * for ephemeral sessions ({@link #ephemeral()}).
 */
public interface PreferencesPersistence {

    /** Loads persisted application preferences, or returns defaults when none are stored. */
    ApplicationPreferences load();

    /**
     * Loads persisted preferences, applying storage-specific recovery (such as quarantining an invalid regular file)
     * when supported.
     */
    default PreferencesLoadOutcome loadWithRecovery() {
        try {
            return new PreferencesLoadOutcome.Loaded(load());
        } catch (PreferencesException ex) {
            return new PreferencesLoadOutcome.UnreadablePreserved(ApplicationPreferences.defaults(), ex);
        }
    }

    /** Persists {@code preferences}. */
    void save(ApplicationPreferences preferences);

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
