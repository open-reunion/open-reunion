package org.openreunion.preferences;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Immutable user-local application preferences stored outside campaign state.
 *
 * <p>Stores the remembered media directory, window/audio/language preferences, and the default pre-New-Game Improvement
 * toggle state. Accepted campaigns snapshot their own immutable {@link ImprovementSelections} independently of later
 * preference edits.
 */
public record ApplicationPreferences(
        MediaDirectoryPreference mediaDirectory,
        WindowPreferences window,
        AudioPreferences audio,
        String language,
        ImprovementSelections defaultImprovements,
        boolean introSeen) {

    public static final String DEFAULT_LANGUAGE = "en";
    public static final boolean DEFAULT_INTRO_SEEN = false;

    public ApplicationPreferences {
        Objects.requireNonNull(mediaDirectory, "mediaDirectory");
        Objects.requireNonNull(window, "window");
        Objects.requireNonNull(audio, "audio");
        Objects.requireNonNull(language, "language");
        if (language.isBlank()) {
            throw new IllegalArgumentException("language cannot be blank");
        }
        Objects.requireNonNull(defaultImprovements, "defaultImprovements");
    }

    /**
     * Returns clean default preferences with no remembered media directory, all Improvements enabled, and intro unseen.
     */
    public static ApplicationPreferences defaults() {
        return new ApplicationPreferences(
                new MediaDirectoryPreference.Unset(),
                WindowPreferences.DEFAULTS,
                AudioPreferences.DEFAULTS,
                DEFAULT_LANGUAGE,
                ImprovementSelections.allOn(),
                DEFAULT_INTRO_SEEN);
    }

    /** Returns a copy remembering {@code directory} as the preferred original media root. */
    public ApplicationPreferences withMediaDirectory(Path directory) {
        return new ApplicationPreferences(
                new MediaDirectoryPreference.Remembered(Objects.requireNonNull(directory, "directory")),
                window,
                audio,
                language,
                defaultImprovements,
                introSeen);
    }

    /** Returns a copy with updated {@link #defaultImprovements()}. */
    public ApplicationPreferences withDefaultImprovements(ImprovementSelections selections) {
        return new ApplicationPreferences(
                mediaDirectory, window, audio, language, Objects.requireNonNull(selections, "selections"), introSeen);
    }

    /** Returns a copy with updated audio settings. */
    public ApplicationPreferences withAudio(AudioPreferences audioPreferences) {
        return new ApplicationPreferences(
                mediaDirectory,
                window,
                Objects.requireNonNull(audioPreferences, "audioPreferences"),
                language,
                defaultImprovements,
                introSeen);
    }

    /** Returns a copy with updated window settings. */
    public ApplicationPreferences withWindow(WindowPreferences windowPreferences) {
        return new ApplicationPreferences(
                mediaDirectory,
                Objects.requireNonNull(windowPreferences, "windowPreferences"),
                audio,
                language,
                defaultImprovements,
                introSeen);
    }

    /** Returns a copy with updated {@link #language()} tag. */
    public ApplicationPreferences withLanguage(String updatedLanguage) {
        return new ApplicationPreferences(
                mediaDirectory, window, audio, updatedLanguage, defaultImprovements, introSeen);
    }

    /** Returns a copy with updated {@link #introSeen()} state. */
    public ApplicationPreferences withIntroSeen(boolean introSeen) {
        return new ApplicationPreferences(mediaDirectory, window, audio, language, defaultImprovements, introSeen);
    }
}
