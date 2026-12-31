package org.openreunion.desktop;

import java.nio.file.Path;
import java.util.Objects;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.io.i18n.TextCatalogueLoader;
import org.openreunion.io.preferences.PreferencesWriter;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.AudioPreferences;
import org.openreunion.preferences.MusicFormat;
import org.openreunion.preferences.ScalingMode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Owns live desktop {@link ApplicationPreferences} state and delegates persistence writes to {@link PreferencesWriter}.
 */
final class DesktopPreferencesCoordinator {
    private static final Logger LOG = LoggerFactory.getLogger(DesktopPreferencesCoordinator.class);

    private final PreferencesWriter writer;
    private final DesktopAudioController audioController;
    private final OriginalCanvasPresenter canvasPresenter;
    private ApplicationPreferences rememberedPreferences;

    DesktopPreferencesCoordinator(
            ApplicationPreferences initialPreferences,
            PreferencesWriter writer,
            DesktopAudioController audioController,
            OriginalCanvasPresenter canvasPresenter) {
        this.rememberedPreferences = Objects.requireNonNull(initialPreferences, "initialPreferences");
        this.writer = Objects.requireNonNull(writer, "writer");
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
        saveIfTrusted("introSeen");
    }

    void persistPlayIntroOnLaunch(boolean enabled) {
        rememberedPreferences = rememberedPreferences.withPlayIntroOnLaunch(enabled);
        saveIfTrusted("playIntroOnLaunch");
    }

    void persistClassicHeroTransition(boolean enabled) {
        rememberedPreferences = rememberedPreferences.withClassicHeroTransition(enabled);
        saveIfTrusted("classicHeroTransition");
    }

    void persistClassicHeroTransitionSeen() {
        rememberedPreferences = rememberedPreferences.withClassicHeroTransitionSeen();
        saveIfTrusted("classicHeroTransitionSeen");
    }

    void persistClassicToolbarInterlace(boolean enabled) {
        if (rememberedPreferences.isClassicToolbarInterlaceEnabled() == enabled) {
            return;
        }
        rememberedPreferences = rememberedPreferences.withClassicToolbarInterlace(enabled);
        saveIfTrusted("classicToolbarInterlace");
    }

    void persistClassicToolbarPageScroll(boolean enabled) {
        if (rememberedPreferences.isClassicToolbarPageScrollEnabled() == enabled) {
            return;
        }
        rememberedPreferences = rememberedPreferences.withClassicToolbarPageScroll(enabled);
        saveIfTrusted("classicToolbarPageScroll");
    }

    void persistClassicScreenFades(boolean enabled) {
        if (rememberedPreferences.isClassicScreenFadesEnabled() == enabled) {
            return;
        }
        rememberedPreferences = rememberedPreferences.withClassicScreenFades(enabled);
        saveIfTrusted("classicScreenFades");
    }

    void persistMediaDirectory(Path directory) {
        Objects.requireNonNull(directory, "directory");
        rememberedPreferences = rememberedPreferences.withMediaDirectory(directory);
        saveIfTrusted("mediaDirectory");
    }

    void applyLiveScalingSelection(ScalingMode mode) {
        Objects.requireNonNull(mode, "mode");
        canvasPresenter.setScalingMode(mode);
        if (rememberedPreferences.window().scalingMode() == mode) {
            return;
        }
        rememberedPreferences =
                rememberedPreferences.withWindow(rememberedPreferences.window().withScalingMode(mode));
        saveIfTrusted("scalingMode");
    }

    /** Loads the requested locale catalogue, updates {@code rememberedPreferences} if trusted, and returns it. */
    TextCatalogue updateLanguage(String localeCode) {
        TextCatalogue updated = TextCatalogueLoader.loadForLocaleOrFallback(localeCode);
        if (!rememberedPreferences.language().equals(updated.locale())) {
            rememberedPreferences = rememberedPreferences.withLanguage(updated.locale());
            saveIfTrusted("language");
        }
        return updated;
    }

    void persistAudioMuted(boolean muted) {
        AudioPreferences currentAudio = rememberedPreferences.audio();
        if (currentAudio.muted() == muted) {
            return;
        }
        applyAndOptionallySaveAudio(currentAudio.withMuted(muted), true, "audio mute");
    }

    void persistMusicVolume(int percent) {
        AudioPreferences currentAudio = rememberedPreferences.audio();
        if (currentAudio.musicVolume() == percent) {
            return;
        }
        applyAndOptionallySaveAudio(currentAudio.withMusicVolume(percent), true, "music volume");
    }

    void persistEffectsVolume(int percent) {
        AudioPreferences currentAudio = rememberedPreferences.audio();
        if (currentAudio.effectsVolume() == percent) {
            return;
        }
        applyAndOptionallySaveAudio(currentAudio.withEffectsVolume(percent), true, "effects volume");
    }

    void persistPreferredMusicTrack(int trackNumber) {
        AudioPreferences currentAudio = rememberedPreferences.audio();
        if (currentAudio.musicTrack() == trackNumber) {
            return;
        }
        applyAndOptionallySaveAudio(currentAudio.withMusicTrack(trackNumber), true, "music track");
    }

    void persistPreferredMusicFormat(MusicFormat format) {
        Objects.requireNonNull(format, "format");
        AudioPreferences currentAudio = rememberedPreferences.audio();
        if (currentAudio.musicFormat() == format) {
            return;
        }
        applyAndOptionallySaveAudio(currentAudio.withMusicFormat(format), true, "music format");
    }

    void setInMemoryMusicFormatForNoMedia(MusicFormat format) {
        Objects.requireNonNull(format, "format");
        applyAndOptionallySaveAudio(rememberedPreferences.audio().withMusicFormat(format), false, "");
    }

    void persistPreferredMusicDspEnabled(boolean enabled) {
        AudioPreferences currentAudio = rememberedPreferences.audio();
        if (currentAudio.musicDspEnabled() == enabled) {
            return;
        }
        applyAndOptionallySaveAudio(currentAudio.withMusicDspEnabled(enabled), true, "music DSP");
    }

    void setInMemoryMusicDspForNoMedia(boolean enabled) {
        applyAndOptionallySaveAudio(rememberedPreferences.audio().withMusicDspEnabled(enabled), false, "");
    }

    private void applyAndOptionallySaveAudio(AudioPreferences updatedAudio, boolean persist, String changeLabel) {
        rememberedPreferences = rememberedPreferences.withAudio(updatedAudio);
        audioController.applyPreferences(updatedAudio);
        if (persist) {
            saveIfTrusted(changeLabel);
        }
    }

    private void saveIfTrusted(String changeLabel) {
        writer.saveIfWritable(rememberedPreferences, changeLabel, LOG);
    }
}
