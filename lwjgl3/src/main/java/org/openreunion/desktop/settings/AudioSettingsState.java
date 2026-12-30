package org.openreunion.desktop.settings;

import java.util.Objects;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.AudioPreferences;
import org.openreunion.preferences.MusicFormat;

/** Immutable snapshot of user-local preferences rendered on the {@code F12} Settings {@code Audio} tab. */
public record AudioSettingsState(
        boolean muted, int musicVolume, int effectsVolume, MusicFormat musicFormat, boolean musicDspEnabled) {

    public static final AudioSettingsState DEFAULTS = new AudioSettingsState(
            AudioPreferences.DEFAULTS.muted(),
            AudioPreferences.DEFAULTS.musicVolume(),
            AudioPreferences.DEFAULTS.effectsVolume(),
            AudioPreferences.DEFAULTS.musicFormat(),
            AudioPreferences.DEFAULTS.musicDspEnabled());

    public AudioSettingsState {
        if (musicVolume < 0 || musicVolume > 100) {
            throw new IllegalArgumentException("musicVolume must be in 0..100: " + musicVolume);
        }
        if (effectsVolume < 0 || effectsVolume > 100) {
            throw new IllegalArgumentException("effectsVolume must be in 0..100: " + effectsVolume);
        }
        Objects.requireNonNull(musicFormat, "musicFormat");
    }

    /** Builds overlay state matching the display values of {@code preferences}. */
    public static AudioSettingsState from(ApplicationPreferences preferences) {
        Objects.requireNonNull(preferences, "preferences");
        AudioPreferences audio = preferences.audio();
        return new AudioSettingsState(
                audio.muted(),
                audio.musicVolume(),
                audio.effectsVolume(),
                audio.musicFormat(),
                audio.musicDspEnabled());
    }

    public AudioSettingsState withMuted(boolean updatedMuted) {
        return new AudioSettingsState(updatedMuted, musicVolume, effectsVolume, musicFormat, musicDspEnabled);
    }

    public AudioSettingsState withMusicVolume(int updatedPercent) {
        return new AudioSettingsState(muted, updatedPercent, effectsVolume, musicFormat, musicDspEnabled);
    }

    public AudioSettingsState withEffectsVolume(int updatedPercent) {
        return new AudioSettingsState(muted, musicVolume, updatedPercent, musicFormat, musicDspEnabled);
    }

    public AudioSettingsState withMusicFormat(MusicFormat updatedFormat) {
        return new AudioSettingsState(
                muted,
                musicVolume,
                effectsVolume,
                Objects.requireNonNull(updatedFormat, "updatedFormat"),
                musicDspEnabled);
    }

    public AudioSettingsState withMusicDspEnabled(boolean enabled) {
        return new AudioSettingsState(muted, musicVolume, effectsVolume, musicFormat, enabled);
    }
}
