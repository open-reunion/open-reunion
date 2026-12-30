package org.openreunion.desktop.settings;

import java.util.Objects;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.AudioPreferences;
import org.openreunion.preferences.MusicFormat;

/** Immutable snapshot of all user-local settings rendered on the {@code F12} Settings {@code Gameplay} tab. */
public record GameplaySettingsState(
        boolean classicHeroTransition,
        boolean playIntroOnLaunch,
        boolean muted,
        int musicVolume,
        int effectsVolume,
        MusicFormat musicFormat,
        boolean musicDspEnabled) {

    public static final GameplaySettingsState DEFAULTS = new GameplaySettingsState(
            false,
            false,
            AudioPreferences.DEFAULTS.muted(),
            AudioPreferences.DEFAULTS.musicVolume(),
            AudioPreferences.DEFAULTS.effectsVolume(),
            AudioPreferences.DEFAULTS.musicFormat(),
            AudioPreferences.DEFAULTS.musicDspEnabled());

    public GameplaySettingsState {
        if (musicVolume < 0 || musicVolume > 100) {
            throw new IllegalArgumentException("musicVolume must be in 0..100: " + musicVolume);
        }
        if (effectsVolume < 0 || effectsVolume > 100) {
            throw new IllegalArgumentException("effectsVolume must be in 0..100: " + effectsVolume);
        }
        Objects.requireNonNull(musicFormat, "musicFormat");
    }

    /** Builds overlay state matching the display values of {@code preferences}. */
    public static GameplaySettingsState from(ApplicationPreferences preferences) {
        Objects.requireNonNull(preferences, "preferences");
        AudioPreferences audio = preferences.audio();
        return new GameplaySettingsState(
                preferences.isClassicHeroTransitionEnabled(),
                preferences.isPlayIntroOnLaunchEnabled(),
                audio.muted(),
                audio.musicVolume(),
                audio.effectsVolume(),
                audio.musicFormat(),
                audio.musicDspEnabled());
    }

    public GameplaySettingsState withClassicHeroTransition(boolean enabled) {
        return new GameplaySettingsState(
                enabled, playIntroOnLaunch, muted, musicVolume, effectsVolume, musicFormat, musicDspEnabled);
    }

    public GameplaySettingsState withPlayIntroOnLaunch(boolean enabled) {
        return new GameplaySettingsState(
                classicHeroTransition, enabled, muted, musicVolume, effectsVolume, musicFormat, musicDspEnabled);
    }

    public GameplaySettingsState withMuted(boolean updatedMuted) {
        return new GameplaySettingsState(
                classicHeroTransition,
                playIntroOnLaunch,
                updatedMuted,
                musicVolume,
                effectsVolume,
                musicFormat,
                musicDspEnabled);
    }

    public GameplaySettingsState withMusicVolume(int updatedPercent) {
        return new GameplaySettingsState(
                classicHeroTransition,
                playIntroOnLaunch,
                muted,
                updatedPercent,
                effectsVolume,
                musicFormat,
                musicDspEnabled);
    }

    public GameplaySettingsState withEffectsVolume(int updatedPercent) {
        return new GameplaySettingsState(
                classicHeroTransition,
                playIntroOnLaunch,
                muted,
                musicVolume,
                updatedPercent,
                musicFormat,
                musicDspEnabled);
    }

    public GameplaySettingsState withMusicFormat(MusicFormat updatedFormat) {
        return new GameplaySettingsState(
                classicHeroTransition,
                playIntroOnLaunch,
                muted,
                musicVolume,
                effectsVolume,
                Objects.requireNonNull(updatedFormat, "updatedFormat"),
                musicDspEnabled);
    }

    public GameplaySettingsState withMusicDspEnabled(boolean enabled) {
        return new GameplaySettingsState(
                classicHeroTransition, playIntroOnLaunch, muted, musicVolume, effectsVolume, musicFormat, enabled);
    }
}
