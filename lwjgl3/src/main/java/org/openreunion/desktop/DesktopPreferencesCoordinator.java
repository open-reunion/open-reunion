package org.openreunion.desktop;

import java.nio.file.Path;
import java.util.Objects;
import org.openreunion.diagnostics.OperationalFailure;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.io.i18n.TextCatalogueLoader;
import org.openreunion.io.preferences.PreferencesException;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.AudioPreferences;
import org.openreunion.preferences.MusicFormat;
import org.openreunion.preferences.ScalingMode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;

/**
 * Owns live desktop {@link ApplicationPreferences} state and guards all writes when the loaded preferences file was
 * unreadable or untrusted.
 */
final class DesktopPreferencesCoordinator {
    private static final Logger LOG = LoggerFactory.getLogger(DesktopPreferencesCoordinator.class);

    private final PreferencesPersistence persistence;
    private final boolean untrustedPreferencesFile;
    private final DesktopAudioController audioController;
    private final OriginalCanvasPresenter canvasPresenter;
    private ApplicationPreferences rememberedPreferences;

    DesktopPreferencesCoordinator(
            ApplicationPreferences initialPreferences,
            PreferencesPersistence persistence,
            boolean untrustedPreferencesFile,
            DesktopAudioController audioController,
            OriginalCanvasPresenter canvasPresenter) {
        this.rememberedPreferences = Objects.requireNonNull(initialPreferences, "initialPreferences");
        this.persistence = Objects.requireNonNull(persistence, "persistence");
        this.untrustedPreferencesFile = untrustedPreferencesFile;
        this.audioController = Objects.requireNonNull(audioController, "audioController");
        this.canvasPresenter = Objects.requireNonNull(canvasPresenter, "canvasPresenter");
    }

    ApplicationPreferences current() {
        return rememberedPreferences;
    }

    int preferredMusicTrack() {
        return rememberedPreferences.audio().musicTrack();
    }

    MusicFormat preferredMusicFormat() {
        return rememberedPreferences.audio().musicFormat();
    }

    boolean preferredMusicDspEnabled() {
        return rememberedPreferences.audio().musicDspEnabled();
    }

    void persistIntroSeen() {
        rememberedPreferences = rememberedPreferences.withIntroSeen(true);
        saveIfTrusted("introSeen", "Failed to persist introSeen preference");
    }

    void persistMediaDirectory(Path directory) {
        Objects.requireNonNull(directory, "directory");
        rememberedPreferences = rememberedPreferences.withMediaDirectory(directory);
        saveIfTrusted("mediaDirectory", "Failed to persist selected media directory preference");
    }

    void applyLiveScalingSelection(ScalingMode mode) {
        Objects.requireNonNull(mode, "mode");
        canvasPresenter.setScalingMode(mode);
        if (rememberedPreferences.window().scalingMode() == mode) {
            return;
        }
        rememberedPreferences =
                rememberedPreferences.withWindow(rememberedPreferences.window().withScalingMode(mode));
        saveIfTrusted("scalingMode", "Failed to persist selected scaling mode preference");
    }

    /** Loads the requested locale catalogue, updates {@code rememberedPreferences} if trusted, and returns it. */
    TextCatalogue updateLanguage(String localeCode) {
        TextCatalogue updated = TextCatalogueLoader.loadForLocaleOrFallback(localeCode);
        if (!rememberedPreferences.language().equals(updated.locale())) {
            rememberedPreferences = rememberedPreferences.withLanguage(updated.locale());
            saveIfTrusted("language", "Failed to persist selected language preference");
        }
        return updated;
    }

    void persistPreferredMusicTrack(int trackNumber) {
        AudioPreferences currentAudio = rememberedPreferences.audio();
        if (currentAudio.musicTrack() == trackNumber) {
            return;
        }
        applyAndOptionallySaveAudio(
                currentAudio.withMusicTrack(trackNumber),
                true,
                "music track",
                "Failed to persist selected music track preference");
    }

    void persistPreferredMusicFormat(MusicFormat format) {
        Objects.requireNonNull(format, "format");
        AudioPreferences currentAudio = rememberedPreferences.audio();
        if (currentAudio.musicFormat() == format) {
            return;
        }
        applyAndOptionallySaveAudio(
                currentAudio.withMusicFormat(format),
                true,
                "music format",
                "Failed to persist selected music format preference");
    }

    void setInMemoryMusicFormatForNoMedia(MusicFormat format) {
        Objects.requireNonNull(format, "format");
        applyAndOptionallySaveAudio(rememberedPreferences.audio().withMusicFormat(format), false, "", "");
    }

    void persistPreferredMusicDspEnabled(boolean enabled) {
        AudioPreferences currentAudio = rememberedPreferences.audio();
        if (currentAudio.musicDspEnabled() == enabled) {
            return;
        }
        applyAndOptionallySaveAudio(
                currentAudio.withMusicDspEnabled(enabled),
                true,
                "music DSP preference",
                "Failed to persist selected music DSP preference");
    }

    void setInMemoryMusicDspForNoMedia(boolean enabled) {
        applyAndOptionallySaveAudio(rememberedPreferences.audio().withMusicDspEnabled(enabled), false, "", "");
    }

    private void applyAndOptionallySaveAudio(
            AudioPreferences updatedAudio, boolean persist, String changeLabel, String failureMessage) {
        rememberedPreferences = rememberedPreferences.withAudio(updatedAudio);
        audioController.applyPreferences(updatedAudio);
        if (persist) {
            saveIfTrusted(changeLabel, failureMessage);
        }
    }

    private void saveIfTrusted(String changeLabel, String failureMessage) {
        if (untrustedPreferencesFile) {
            LOG.warn("Preserving unreadable existing preferences file instead of saving {} change", changeLabel);
            return;
        }
        try {
            persistence.save(rememberedPreferences);
        } catch (PreferencesException ex) {
            OperationalFailure.report(LOG, Level.WARN, failureMessage, ex);
        }
    }
}
